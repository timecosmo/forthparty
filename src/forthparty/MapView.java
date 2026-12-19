package forthparty;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.Function;

/**
 * Map image + marker viewer.
 * Wheel: smooth zoom around the cursor. Drag empty space: pan (glides to a stop on release). Drag a marker: move it.
 * Dropping an image file sets it as the map image.
 * Double-click a marker: edit. Double-click empty space: fit. Right-click: add / edit / delete menu.
 *
 * The real changes (saving, undo history, edit dialogs) are done by App; this class only handles drawing and the mouse.
 */
final class MapView extends JComponent {
    private static final Color BG = new Color(0x1E1F22);
    private static final int R = 8;
    // Drawing objects created once instead of every frame
    private static final Color OUTLINE = new Color(0, 0, 0, 200);
    private static final Stroke OUTLINE_STROKE = new BasicStroke(1.6f), RING_STROKE = new BasicStroke(3f);
    private static final Composite DIM = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.3f);
    private static final Shape RING = new Ellipse2D.Double(-R - 7, -R - 7, 2 * (R + 7), 2 * (R + 7));
    /** Shape for each form, centered on the origin. Reused by translating when drawing */
    private static final Map<MarkerType.Form, Shape> SHAPES = new EnumMap<>(MarkerType.Form.class);
    static { for (MarkerType.Form f : MarkerType.Form.values()) SHAPES.put(f, MarkerType.outline(f, 0, 0, R)); }

    /** User actions handled by App */
    interface Actions {
        void moved(List<Marker> markers);                 // a marker was dragged to a new position
        void add(MarkerType type, double x, double y);    // add from the right-click menu
        void edit(int index);                             // edit (double-click or menu)
        void delete(int index);                           // delete (menu)
        void imageDropped(java.io.File file);             // an image file was dropped
        void routesChanged(List<Route> routes, String message); // waypoint moved / deleted / inserted, route deleted
        void finishRoute(List<Waypoint> waypoints);       // route drawing finished (2+ waypoints)
        void editRoute(int route);                        // change route name / color
        void editWaypoint(int route, int waypoint);       // edit waypoint memo
        void draftChanged(int points);                    // waypoints in the route being drawn (-1 when drawing ends)
    }

    private BufferedImage img;
    private List<Marker> markers = List.of();
    private List<Route> routes = List.of();
    private boolean showRoutes = true;
    private List<Waypoint> draft;          // route being drawn (null when not drawing)
    private double mouseX = -1, mouseY = -1;
    private int[] dragWp;                  // waypoint being dragged {route, waypoint}
    private int[] hoverWp;                 // waypoint under the mouse
    private boolean movedFar;              // moved more than 4px since press (click vs drag)
    private boolean readOnly;              // for the overlay: view, zoom and pan only, no editing
    private List<MarkerType> menuTypes = List.of();
    private Function<String, MarkerType> types = MarkerType::unknown;
    private boolean markersEnabled;
    private String emptyText = "";
    private String highlight = "";
    private boolean showLabels;
    private final Set<String> hidden = new HashSet<>();
    private int hovered = -1;
    private Actions actions;
    /** Search match per marker. Recomputed only when the query, markers or types change (too slow per frame) */
    private boolean[] hits = new boolean[0];

    // View state (zoom, pan) moves a little toward its target (tZoom, tPan) every frame -> smooth zoom and pan
    private static final double MAX_ZOOM = 24, OVERSCROLL = 80;
    private double zoom = 1, panX, panY;
    private double tZoom = 1, tPanX, tPanY;
    private long lastStep;
    private final javax.swing.Timer anim = new javax.swing.Timer(1000 / 60, e -> step());
    // Speed of the map when a drag ends (px/ms) -> it glides a bit further
    private double velX, velY;
    private long lastDragTime;
    private Point lastDragPoint;
    // 1/2, 1/4, ... size copies so zoomed-out views look sharp and draw fast
    private final List<BufferedImage> levels = new ArrayList<>();
    private Point dragStart;
    private double dragPanX, dragPanY;
    private int dragIndex = -1;      // marker being dragged
    private boolean dragMoved;

    MapView() {
        setPreferredSize(new Dimension(480, 320));
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger()) { popup(e); return; }
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                dragIndex = -1;
                dragWp = null;
                if (draft == null && !readOnly) {
                    dragIndex = markerAt(e.getPoint());
                    if (dragIndex < 0) dragWp = waypointAt(e.getX(), e.getY());
                }
                dragMoved = false;
                movedFar = false;
                dragStart = e.getPoint();
                dragPanX = panX;
                dragPanY = panY;
                velX = velY = 0;
                lastDragPoint = e.getPoint();
                lastDragTime = System.nanoTime();
                if (dragIndex < 0 && dragWp == null) stopAnimation(); // grabbing a gliding map stops it in place
            }
            @Override public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) popup(e);
                if (dragIndex >= 0 && dragMoved && actions != null) actions.moved(markers);
                if (dragWp != null && dragMoved && actions != null) actions.routesChanged(routes, "Moved a waypoint");
                if (draft != null && dragStart != null && !movedFar && SwingUtilities.isLeftMouseButton(e)) {
                    addDraftPoint(e.getX(), e.getY());   // click while drawing = add a waypoint
                } else {
                    // A quick drag-and-release lets the map glide a bit further in that direction
                    boolean flick = dragIndex < 0 && dragWp == null && dragStart != null && img != null
                            && (System.nanoTime() - lastDragTime) < 80_000_000L && Math.hypot(velX, velY) > 0.2;
                    if (flick) {
                        tPanX = limitPan(panX + velX * 220, img.getWidth() * scale(), getWidth());
                        tPanY = limitPan(panY + velY * 220, img.getHeight() * scale(), getHeight());
                        animate();
                    }
                }
                dragIndex = -1;
                dragWp = null;
                dragStart = null;
                setCursor(draft != null ? Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) : Cursor.getDefaultCursor());
            }
            @Override public void mouseDragged(MouseEvent e) {
                if (dragStart == null || img == null) return;
                if (Math.hypot(e.getX() - dragStart.x, e.getY() - dragStart.y) > 4) movedFar = true;
                if (dragIndex >= 0) {
                    // Move the marker: screen coordinates -> image ratio coordinates (clamped to 0..1)
                    double s = scale();
                    double nx = clamp((e.getX() - originX()) / s / img.getWidth());
                    double ny = clamp((e.getY() - originY()) / s / img.getHeight());
                    List<Marker> next = new ArrayList<>(markers);
                    next.set(dragIndex, next.get(dragIndex).moveTo(nx, ny));
                    markers = next;
                    dragMoved = true;
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                } else if (dragWp != null) {
                    // Move the waypoint
                    double s = scale();
                    double nx = clamp((e.getX() - originX()) / s / img.getWidth());
                    double ny = clamp((e.getY() - originY()) / s / img.getHeight());
                    routes = replaceWaypoint(routes, dragWp[0], dragWp[1], routes.get(dragWp[0]).waypoints().get(dragWp[1]).moveTo(nx, ny));
                    dragMoved = true;
                    setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                } else {
                    panX = tPanX = limitPan(dragPanX + e.getX() - dragStart.x, img.getWidth() * scale(), getWidth());
                    panY = tPanY = limitPan(dragPanY + e.getY() - dragStart.y, img.getHeight() * scale(), getHeight());
                    long now = System.nanoTime();
                    double dt = Math.max(1, (now - lastDragTime) / 1e6);
                    velX = velX * 0.5 + (e.getX() - lastDragPoint.x) / dt * 0.5;
                    velY = velY * 0.5 + (e.getY() - lastDragPoint.y) / dt * 0.5;
                    lastDragTime = now;
                    lastDragPoint = e.getPoint();
                }
                repaint();
            }
            @Override public void mouseMoved(MouseEvent e) {
                mouseX = e.getX();
                mouseY = e.getY();
                if (draft != null) { repaint(); return; }
                int m = markerAt(e.getPoint());
                int[] w = m < 0 ? waypointAt(e.getX(), e.getY()) : null;
                if (m != hovered || !Arrays.equals(w, hoverWp)) {
                    hovered = m;
                    hoverWp = w;
                    setCursor(m >= 0 || w != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
                    repaint();
                }
            }
            @Override public void mouseExited(MouseEvent e) {
                mouseX = mouseY = -1;
                if (hovered >= 0 || hoverWp != null || draft != null) { hovered = -1; hoverWp = null; repaint(); }
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 2 || draft != null) return;
                if (readOnly) { fit(); return; }
                int m = markerAt(e.getPoint());
                int[] w = m < 0 ? waypointAt(e.getX(), e.getY()) : null;
                if (m >= 0 && actions != null) actions.edit(m);
                else if (w != null && actions != null) actions.editWaypoint(w[0], w[1]);
                else fit();
            }
            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                // Use the precise rotation so small touchpad scrolls zoom only a little
                zoomAt(e.getX(), e.getY(), Math.pow(1.25, -e.getPreciseWheelRotation()));
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
        addMouseWheelListener(mouse);

        // After a resize, clamp the view so the map stays within the pan limits
        addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                if (img == null || getWidth() == 0 || getHeight() == 0) return;
                double fit = scale() / zoom;
                panX = limitPan(panX, img.getWidth() * fit * zoom, getWidth());
                panY = limitPan(panY, img.getHeight() * fit * zoom, getHeight());
                tPanX = limitPan(tPanX, img.getWidth() * fit * tZoom, getWidth());
                tPanY = limitPan(tPanY, img.getHeight() * fit * tZoom, getHeight());
                repaint();
            }
        });

        // Dropping an image file from the file explorer sets it as the map image
        setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport t) { return !readOnly && t.isDataFlavorSupported(DataFlavor.javaFileListFlavor); }
            @Override public boolean importData(TransferSupport t) {
                if (!canImport(t) || actions == null) return false;
                try {
                    List<?> files = (List<?>) t.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    if (files.isEmpty()) return false;
                    java.io.File f = (java.io.File) files.get(0);
                    SwingUtilities.invokeLater(() -> actions.imageDropped(f));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        });
    }

    // ------------------------------------------------------------ called by App

    void setContent(BufferedImage img, List<Marker> markers, boolean markersEnabled, String emptyText) {
        this.img = img;
        this.markers = markers;
        this.markersEnabled = markersEnabled;
        this.emptyText = emptyText;
        hovered = -1;
        dragIndex = -1;
        dragWp = null;
        hoverWp = null;
        if (draft != null) cancelRouteDrawing();
        refreshHits();
        buildLevels(img);
        stopAnimation();
        zoom = tZoom = 1;
        panX = panY = tPanX = tPanY = 0;
        repaint();
    }

    /** Zoom around the center of the view (keyboard shortcuts) */
    void zoomIn() { zoomAt(getWidth() / 2.0, getHeight() / 2.0, 1.5); }
    void zoomOut() { zoomAt(getWidth() / 2.0, getHeight() / 2.0, 1 / 1.5); }

    /** Smoothly return to the view that fits the whole map */
    void fit() { tZoom = 1; tPanX = tPanY = 0; animate(); }

    /** When the game changes, take its type list (right-click menu) and the id -> type lookup */
    void setTypes(List<MarkerType> menuTypes, Function<String, MarkerType> resolver) {
        this.menuTypes = menuTypes;
        this.types = resolver;
        refreshHits();
        repaint();
    }

    void setRoutes(List<Route> routes) {
        this.routes = routes;
        hoverWp = null;
        dragWp = null;   // if the list changes mid-drag (e.g. Ctrl+Z), drop that drag so stale indices never touch the wrong waypoint
        repaint();
    }

    // ------------------------------------------------------------ route drawing

    /** When on, only zoom, pan and hover work; marker/route editing and the right-click menu are off (overlay) */
    void setReadOnly(boolean v) {
        readOnly = v;
        if (v) cancelRouteDrawing();
    }

    void startRouteDrawing() {
        if (img == null || readOnly) return;
        draft = new ArrayList<>();
        hovered = -1;          // clear the label of the previously hovered marker / waypoint
        hoverWp = null;
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        if (actions != null) actions.draftChanged(0);
        repaint();
    }

    boolean isDrawingRoute() { return draft != null; }

    /** Return to drawing with the given waypoints, e.g. after the name dialog was cancelled */
    void resumeRouteDrawing(List<Waypoint> waypoints) {
        startRouteDrawing();
        if (draft == null) return;
        draft.addAll(waypoints);
        if (actions != null) actions.draftChanged(draft.size());
        repaint();
    }

    List<Waypoint> draft() { return draft == null ? List.of() : List.copyOf(draft); }

    void cancelRouteDrawing() {
        if (draft == null) return;
        draft = null;
        setCursor(Cursor.getDefaultCursor());
        if (actions != null) actions.draftChanged(-1);
        repaint();
    }

    /** Remove the last waypoint while drawing. true if one was removed */
    boolean undoDraftPoint() {
        if (draft == null || draft.isEmpty()) return false;
        draft.remove(draft.size() - 1);
        if (actions != null) actions.draftChanged(draft.size());
        repaint();
        return true;
    }

    /** With 2+ waypoints hand the route to App and stop drawing; with fewer keep drawing */
    void finishRouteDrawing() {
        if (draft == null) return;
        if (draft.size() < 2) { if (actions != null) actions.draftChanged(draft.size()); return; }
        List<Waypoint> done = List.copyOf(draft);
        draft = null;
        setCursor(Cursor.getDefaultCursor());
        if (actions != null) { actions.draftChanged(-1); actions.finishRoute(done); }
        repaint();
    }

    private void addDraftPoint(double x, double y) {
        double[] n = toNorm(x, y);
        if (n == null) return;
        draft.add(new Waypoint(n[0], n[1], ""));
        if (actions != null) actions.draftChanged(draft.size());
        repaint();
    }

    /** Screen coordinates -> ratio coordinates (0..1). null outside the map */
    private double[] toNorm(double x, double y) {
        if (img == null) return null;
        double s = scale();
        double nx = (x - originX()) / s / img.getWidth(), ny = (y - originY()) / s / img.getHeight();
        return nx < 0 || nx > 1 || ny < 0 || ny > 1 ? null : new double[]{nx, ny};
    }

    private int[] waypointAt(double x, double y) {
        if (img == null || !showRoutes || routes.isEmpty()) return null;
        return RouteLayer.hitWaypoint(routes, projection(), x, y, RouteLayer.WP_R + 4);
    }

    private static List<Route> replaceWaypoint(List<Route> routes, int r, int i, Waypoint w) {
        List<Waypoint> wps = new ArrayList<>(routes.get(r).waypoints());
        wps.set(i, w);
        return replaceRoute(routes, r, routes.get(r).withWaypoints(wps));
    }

    private static List<Route> replaceRoute(List<Route> routes, int r, Route route) {
        List<Route> next = new ArrayList<>(routes);
        if (route == null) next.remove(r); else next.set(r, route);
        return List.copyOf(next);
    }
    void setShowRoutes(boolean v) { showRoutes = v; repaint(); }
    void setMarkers(List<Marker> markers) {
        this.markers = markers;
        hovered = -1;
        dragIndex = -1;  // if the list changes mid-drag, drop that drag
        refreshHits();
        repaint();
    }
    void setActions(Actions a) { actions = a; }
    void setShowLabels(boolean v) { showLabels = v; repaint(); }
    void setHighlight(String q) { highlight = q == null ? "" : q.trim(); refreshHits(); repaint(); }

    private void refreshHits() {
        hits = new boolean[markers.size()];
        if (highlight.isEmpty()) return;
        for (int i = 0; i < hits.length; i++) hits[i] = hit(markers.get(i), types.apply(markers.get(i).typeId()), highlight);
    }
    void setTypeVisible(String typeId, boolean v) { if (v) hidden.remove(typeId); else hidden.add(typeId); repaint(); }

    /** Whether the query matches the marker's name, memo or type name */
    static boolean hit(Marker m, MarkerType t, String q) {
        return Search.matches(m.label() + " " + m.memo() + " " + t.label(), q);
    }

    // ------------------------------------------------------------ coordinates

    /** Set the zoom target so the map point under (px, py) stays in place */
    private void zoomAt(double px, double py, double factor) {
        if (img == null || getWidth() == 0 || getHeight() == 0) return;
        double s0 = scale();
        double ix = (px - originX()) / s0, iy = (py - originY()) / s0;   // image coordinates under the cursor
        tZoom = Math.max(1, Math.min(MAX_ZOOM, tZoom * factor));
        double s1 = scale() / zoom * tZoom;                               // target scale
        tPanX = limitPan(px - ix * s1 - (getWidth() - img.getWidth() * s1) / 2, img.getWidth() * s1, getWidth());
        tPanY = limitPan(py - iy * s1 - (getHeight() - img.getHeight() * s1) / 2, img.getHeight() * s1, getHeight());
        animate();
    }

    /** Limit panning so the map never leaves the view. A map smaller than the view stays centered */
    private static double limitPan(double pan, double imageSize, double viewSize) {
        double extra = imageSize - viewSize;
        if (extra <= 0) return 0;
        double max = extra / 2 + OVERSCROLL;
        return Math.max(-max, Math.min(max, pan));
    }

    private void animate() {
        if (!anim.isRunning()) { lastStep = System.nanoTime(); anim.start(); }
    }

    private void stopAnimation() {
        anim.stop();
        tZoom = zoom; tPanX = panX; tPanY = panY;
    }

    /** One frame: move current values a fixed fraction toward the targets (fast at first, slow at the end) */
    private void step() {
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - lastStep) / 1e9);
        lastStep = now;
        double f = 1 - Math.exp(-dt * 14);
        // All three move by the same fraction, so the point under the cursor stays still while zooming
        zoom += (tZoom - zoom) * f;
        panX += (tPanX - panX) * f;
        panY += (tPanY - panY) * f;
        if (Math.abs(tZoom - zoom) < 0.001 * zoom && Math.abs(tPanX - panX) < 0.4 && Math.abs(tPanY - panY) < 0.4) {
            zoom = tZoom; panX = tPanX; panY = tPanY;
            anim.stop();
        }
        repaint();
    }

    /** Prepare the original plus 1/2, 1/4 ... copies; when zoomed out the closest size is drawn */
    private void buildLevels(BufferedImage src) {
        if (src != null && src == source) return;   // same image: nothing to rebuild
        levels.clear();
        source = src;
        if (src == null) return;
        BufferedImage cur = toFastFormat(src);
        int type = cur.getType();
        levels.add(cur);
        while (cur.getWidth() > 600 && cur.getHeight() > 600 && levels.size() < 6) {
            BufferedImage half = new BufferedImage((cur.getWidth() + 1) / 2, (cur.getHeight() + 1) / 2, type);
            Graphics2D hg = half.createGraphics();
            hg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            hg.drawImage(cur, 0, 0, half.getWidth(), half.getHeight(), null);
            hg.dispose();
            levels.add(half);
            cur = half;
        }
    }
    private BufferedImage source;

    /** Convert to a fast-to-draw format (INT_RGB / INT_ARGB). Images already in that format are used as is */
    static BufferedImage toFastFormat(BufferedImage src) {
        int type = src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
        if (src.getType() == type) return src;
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), type);
        Graphics2D g = out.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return out;
    }
    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }

    private double scale() {
        return Math.min(getWidth() / (double) img.getWidth(), getHeight() / (double) img.getHeight()) * zoom;
    }
    private double originX() { return (getWidth() - img.getWidth() * scale()) / 2 + panX; }
    private double originY() { return (getHeight() - img.getHeight() * scale()) / 2 + panY; }
    private double sx(Marker m) { return originX() + m.x() * img.getWidth() * scale(); }
    private double sy(Marker m) { return originY() + m.y() * img.getHeight() * scale(); }

    /** Current screen projection used to draw and hit-test routes */
    private RouteLayer.Projection projection() {
        double ox = originX(), oy = originY(), iw = img.getWidth() * scale(), ih = img.getHeight() * scale();
        return new RouteLayer.Projection() {
            public double sx(double nx) { return ox + nx * iw; }
            public double sy(double ny) { return oy + ny * ih; }
        };
    }

    private boolean visible(Marker m) { return !hidden.contains(m.typeId()); }

    /** Index of the marker under the mouse (-1 if none). On overlap the later (topmost) marker wins */
    private int markerAt(Point p) {
        if (img == null || !markersEnabled) return -1;
        double best = (R + 5) * (R + 5);
        int found = -1;
        for (int i = 0; i < markers.size(); i++) {
            Marker m = markers.get(i);
            if (!visible(m)) continue;
            double dx = sx(m) - p.x, dy = sy(m) - p.y, d = dx * dx + dy * dy;
            if (d <= best) { best = d; found = i; }
        }
        return found;
    }

    // ------------------------------------------------------------ right-click menu

    private void popup(MouseEvent e) {
        JPopupMenu menu = buildPopup(e.getX(), e.getY());
        if (menu != null) menu.show(this, e.getX(), e.getY());
    }

    /** Menu for the right-clicked spot. null if there is nothing to show */
    JPopupMenu buildPopup(int x, int y) {
        if (img == null || !markersEnabled || actions == null || readOnly) return null;
        JPopupMenu menu = new JPopupMenu();
        if (draft != null) {
            JMenuItem done = item("Finish (Enter)", () -> finishRouteDrawing());
            done.setEnabled(draft.size() >= 2);
            JMenuItem undoLast = item("Remove last waypoint (Ctrl+Z)", () -> undoDraftPoint());
            undoLast.setEnabled(!draft.isEmpty());
            menu.add(done);
            menu.add(undoLast);
            menu.add(item("Cancel (Esc)", this::cancelRouteDrawing));
            return menu;
        }
        int hit = markerAt(new Point(x, y));
        if (hit >= 0) {
            Marker m = markers.get(hit);
            String name = m.label().isEmpty() ? types.apply(m.typeId()).label() : m.label();
            menu.add(item("Edit: " + name, () -> actions.edit(hit)));
            menu.add(item("Delete: " + name, () -> actions.delete(hit)));
            return menu;
        }
        int[] wp = waypointAt(x, y);
        if (wp != null) {
            Route r = routes.get(wp[0]);
            menu.add(item("Edit memo", () -> actions.editWaypoint(wp[0], wp[1])));
            JMenuItem del = item("Delete waypoint", () -> {
                List<Waypoint> wps = new ArrayList<>(r.waypoints());
                wps.remove(wp[1]);
                actions.routesChanged(replaceRoute(routes, wp[0], r.withWaypoints(wps)), "Deleted a waypoint (Ctrl+Z to undo)");
            });
            del.setEnabled(r.waypoints().size() > 2);   // a route needs at least 2 waypoints
            if (!del.isEnabled()) del.setToolTipText("This route has only 2 waypoints. Use 'Delete route' to remove it");
            menu.add(del);
            addRouteItems(menu, wp[0]);
            return menu;
        }
        int[] seg = showRoutes && !routes.isEmpty() ? RouteLayer.hitSegment(routes, projection(), x, y, 6) : null;
        double[] n = toNorm(x, y);
        if (seg != null && n != null) {
            Route r = routes.get(seg[0]);
            menu.add(item("Insert waypoint here", () -> {
                List<Waypoint> wps = new ArrayList<>(r.waypoints());
                wps.add(seg[1] + 1, new Waypoint(n[0], n[1], ""));
                actions.routesChanged(replaceRoute(routes, seg[0], r.withWaypoints(wps)), "Inserted a waypoint");
            }));
            addRouteItems(menu, seg[0]);
            return menu;
        }
        if (n == null) return null;
        JMenu add = new JMenu("Add marker here");
        for (MarkerType t : menuTypes) {
            JMenuItem it = new JMenuItem(t.label(), new TypeIcon(t));
            it.addActionListener(a -> actions.add(t, n[0], n[1]));
            add.add(it);
        }
        menu.add(add);
        menu.add(item("Start a new route here", () -> { startRouteDrawing(); addDraftPoint(x, y); }));
        return menu;
    }

    private void addRouteItems(JPopupMenu menu, int r) {
        menu.addSeparator();
        menu.add(item("Rename / recolor route: " + routes.get(r).name(), () -> actions.editRoute(r)));
        menu.add(item("Delete route: " + routes.get(r).name(), () ->
                actions.routesChanged(replaceRoute(routes, r, null), "Deleted a route (Ctrl+Z to undo)")));
    }

    private static JMenuItem item(String text, Runnable action) {
        JMenuItem it = new JMenuItem(text);
        it.addActionListener(a -> action.run());
        return it;
    }

    // ------------------------------------------------------------ painting

    @Override protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setColor(BG);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(getFont());
        if (img == null) {
            g.setColor(new Color(0x9A9DA3));
            FontMetrics fm = g.getFontMetrics();
            String[] lines = emptyText.split("\n");
            int y = getHeight() / 2 - lines.length * fm.getHeight() / 2 + fm.getAscent();
            for (String l : lines) { g.drawString(l, (getWidth() - fm.stringWidth(l)) / 2, y); y += fm.getHeight(); }
            g.dispose();
            return;
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        double s = scale();
        // Draw the copy closest to the current scale (sharp and fast when zoomed out)
        int k = 0;
        while (k + 1 < levels.size() && s * (1 << (k + 1)) <= 1.0) k++;
        BufferedImage level = levels.get(k);
        AffineTransform at = new AffineTransform();
        at.translate(originX(), originY());   // keep sub-pixel offsets so the map does not jitter while moving
        at.scale(img.getWidth() * s / level.getWidth(), img.getHeight() * s / level.getHeight());
        g.drawImage(level, at, null);
        if (zoom > 1.01) drawZoomChip(g);
        if (!markersEnabled) { g.dispose(); return; }

        // Routes go under the markers so they never hide a marker
        RouteLayer.Projection proj = projection();
        if (showRoutes && !routes.isEmpty())
            RouteLayer.paint(g, routes, proj, hoverWp == null ? -1 : hoverWp[0], hoverWp == null ? -1 : hoverWp[1]);
        if (draft != null) RouteLayer.paintDraft(g, draft, proj, mouseX, mouseY);

        List<Integer> labelled = new ArrayList<>();
        boolean searching = !highlight.isEmpty();
        // Compute the coordinate values once
        double ox = originX(), oy = originY(), iw = img.getWidth() * s, ih = img.getHeight() * s;
        int w = getWidth(), h = getHeight(), margin = R + 12;
        AffineTransform base = g.getTransform();
        for (int i = 0; i < markers.size(); i++) {
            Marker m = markers.get(i);
            if (!visible(m)) continue;
            double x = ox + m.x() * iw, y = oy + m.y() * ih;
            if (x < -margin || y < -margin || x > w + margin || y > h + margin) continue;   // skip markers outside the view
            MarkerType t = types.apply(m.typeId());
            boolean hl = searching && i < hits.length && hits[i];
            if (showLabels || hl) labelled.add(i);
            // While searching, draw matches clearly and dim the rest
            g.setComposite(searching && !hl ? DIM : AlphaComposite.SrcOver);
            g.translate(x, y);
            if (hl || i == dragIndex) {
                g.setColor(Color.WHITE);
                g.setStroke(RING_STROKE);
                g.draw(RING);
            }
            Shape shape = SHAPES.get(t.form());
            g.setColor(t.color());
            g.fill(shape);
            g.setColor(OUTLINE);
            g.setStroke(OUTLINE_STROKE);
            g.draw(shape);
            g.setTransform(base);
        }
        g.setComposite(AlphaComposite.SrcOver);
        if (hovered >= 0 && hovered < markers.size() && visible(markers.get(hovered)) && !labelled.contains(hovered)) labelled.add(hovered);
        for (int i : labelled) drawLabel(g, markers.get(i), i == hovered);
        g.dispose();
    }

    /** Current zoom level in the bottom-right corner */
    private void drawZoomChip(Graphics2D g) {
        String text = Math.round(zoom * 100) + "%";
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text) + 14, h = fm.getHeight() + 4;
        int x = getWidth() - w - 10, y = getHeight() - h - 10;
        g.setColor(new Color(0, 0, 0, 150));
        g.fillRoundRect(x, y, w, h, h, h);
        g.setColor(Color.WHITE);
        g.drawString(text, x + 7, y + 2 + fm.getAscent());
    }

    /** Marker label. The hovered marker also shows its memo */
    private void drawLabel(Graphics2D g, Marker m, boolean withMemo) {
        MarkerType t = types.apply(m.typeId());
        List<String> lines = new ArrayList<>();
        lines.add(t.label() + (m.label().isEmpty() ? "" : " - " + m.label()));
        if (withMemo && !m.memo().isBlank()) {
            String[] memo = m.memo().strip().split("\n");
            for (int i = 0; i < Math.min(memo.length, 6); i++) lines.add(memo[i].length() > 40 ? memo[i].substring(0, 40) + "..." : memo[i]);
            if (memo.length > 6) lines.add("...");
        }
        FontMetrics fm = g.getFontMetrics();
        int w = 0;
        for (String l : lines) w = Math.max(w, fm.stringWidth(l));
        w += 12;
        int h = fm.getHeight() * lines.size() + 6;
        int x = (int) sx(m) + R + 8, y = (int) sy(m) - fm.getHeight() / 2 - 3;
        // If it would leave the view on the right / top / bottom, move it to the left of / inside the view
        if (x + w > getWidth() - 4) x = (int) sx(m) - R - 8 - w;
        y = Math.max(4, Math.min(y, getHeight() - h - 4));
        g.setColor(new Color(0, 0, 0, 210));
        g.fillRoundRect(x, y, w, h, 8, 8);
        for (int i = 0; i < lines.size(); i++) {
            g.setColor(i == 0 ? Color.WHITE : new Color(0xC9CDD3));
            g.drawString(lines.get(i), x + 6, y + 3 + fm.getAscent() + i * fm.getHeight());
        }
    }

    /** Type icon (shape + color) for menus, check boxes and lists */
    static final class TypeIcon implements Icon {
        private final MarkerType t;
        TypeIcon(MarkerType t) { this.t = t; }
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Shape s = MarkerType.outline(t.form(), x + 7, y + 7, 5);
            g.setColor(c != null && !c.isEnabled() ? Color.GRAY : t.color());
            g.fill(s);
            g.setColor(new Color(0, 0, 0, 160));
            g.draw(s);
            g.dispose();
        }
        public int getIconWidth() { return 14; }
        public int getIconHeight() { return 14; }
    }

    /** Gray icon for the check box of a hidden type */
    static Icon dimIcon(MarkerType t) { return new TypeIcon(t.withColor(new Color(0x555555))); }
}
