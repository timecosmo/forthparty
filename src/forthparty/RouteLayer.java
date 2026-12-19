package forthparty;

import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.List;

/**
 * Draws farming routes and works out whether the mouse is on a waypoint or a line.
 * It only needs a screen projection, so it can be tested apart from the map view (MapView).
 */
final class RouteLayer {
    private RouteLayer() {}

    /** Ratio coordinates (0..1) to screen coordinates */
    interface Projection {
        double sx(double nx);
        double sy(double ny);
    }

    static final double WP_R = 9;
    private static final Stroke LINE = new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final Stroke LINE_EDGE = new BasicStroke(5.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    private static final Stroke DRAFT = new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6f, 6f}, 0f);
    private static final Stroke THIN = new BasicStroke(1.5f), RING = new BasicStroke(2f);
    private static final Color EDGE = new Color(0, 0, 0, 170);

    /** All routes: lines, then numbered waypoint circles, then the memo of the hovered waypoint */
    static void paint(Graphics2D g, List<Route> routes, Projection p, int hoverRoute, int hoverWaypoint) {
        Object aa = g.getRenderingHint(RenderingHints.KEY_ANTIALIASING);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (Route r : routes) drawLine(g, r.waypoints(), p, r.color());
        for (Route r : routes) {
            List<Waypoint> w = r.waypoints();
            for (int i = 0; i < w.size(); i++) drawWaypoint(g, p.sx(w.get(i).x()), p.sy(w.get(i).y()), i + 1, r.color(), i == 0, i == w.size() - 1);
        }
        if (hoverRoute >= 0 && hoverRoute < routes.size()) {
            Route r = routes.get(hoverRoute);
            if (hoverWaypoint >= 0 && hoverWaypoint < r.waypoints().size()) drawMemo(g, r, hoverWaypoint, p);
        }
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa);
    }

    /** Route being drawn: placed waypoints plus a dashed line from the last one to the cursor */
    static void paintDraft(Graphics2D g, List<Waypoint> draft, Projection p, double mouseX, double mouseY) {
        if (draft.isEmpty()) return;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Color c = Color.WHITE;
        drawLine(g, draft, p, c);
        Waypoint last = draft.get(draft.size() - 1);
        if (mouseX >= 0) {
            g.setColor(c);
            g.setStroke(DRAFT);
            g.draw(new Line2D.Double(p.sx(last.x()), p.sy(last.y()), mouseX, mouseY));
        }
        for (int i = 0; i < draft.size(); i++) drawWaypoint(g, p.sx(draft.get(i).x()), p.sy(draft.get(i).y()), i + 1, c, i == 0, false);
    }

    /** Waypoint under the mouse as {route index, waypoint index}. Later (topmost) wins on overlap. null if none */
    static int[] hitWaypoint(List<Route> routes, Projection p, double x, double y, double radius) {
        int[] found = null;
        double best = radius * radius;
        for (int r = 0; r < routes.size(); r++) {
            List<Waypoint> w = routes.get(r).waypoints();
            for (int i = 0; i < w.size(); i++) {
                double dx = p.sx(w.get(i).x()) - x, dy = p.sy(w.get(i).y()) - y, d = dx * dx + dy * dy;
                if (d <= best) { best = d; found = new int[]{r, i}; }
            }
        }
        return found;
    }

    /** Line segment under the mouse as {route index, index of the segment's first waypoint}. null if none */
    static int[] hitSegment(List<Route> routes, Projection p, double x, double y, double tolerance) {
        int[] found = null;
        double best = tolerance;
        for (int r = 0; r < routes.size(); r++) {
            List<Waypoint> w = routes.get(r).waypoints();
            for (int i = 0; i + 1 < w.size(); i++) {
                double d = distToSegment(x, y, p.sx(w.get(i).x()), p.sy(w.get(i).y()), p.sx(w.get(i + 1).x()), p.sy(w.get(i + 1).y()));
                if (d <= best) { best = d; found = new int[]{r, i}; }
            }
        }
        return found;
    }

    /** Distance from point (px,py) to the segment a-b */
    static double distToSegment(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len2));
        return Math.hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    // ------------------------------------------------------------ internals

    private static void drawLine(Graphics2D g, List<Waypoint> w, Projection p, Color color) {
        if (w.size() < 2) return;
        Path2D path = new Path2D.Double();
        path.moveTo(p.sx(w.get(0).x()), p.sy(w.get(0).y()));
        for (int i = 1; i < w.size(); i++) path.lineTo(p.sx(w.get(i).x()), p.sy(w.get(i).y()));
        g.setColor(EDGE);
        g.setStroke(LINE_EDGE);
        g.draw(path);
        g.setColor(color);
        g.setStroke(LINE);
        g.draw(path);
    }

    /** Numbered circle. The first waypoint (start) gets a white ring, the last (end) a double ring */
    private static void drawWaypoint(Graphics2D g, double x, double y, int number, Color color, boolean first, boolean last) {
        g.setStroke(RING);
        g.setColor(Color.WHITE);
        if (first) g.draw(circle(x, y, WP_R + 3));
        if (last) { g.draw(circle(x, y, WP_R + 3)); g.draw(circle(x, y, WP_R + 6)); }
        g.setColor(color);
        g.fill(circle(x, y, WP_R));
        g.setColor(EDGE);
        g.setStroke(THIN);
        g.draw(circle(x, y, WP_R));
        String s = String.valueOf(number);
        Font old = g.getFont();
        g.setFont(old.deriveFont(Font.BOLD, 11f));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(brightness(color) > 140 ? Color.BLACK : Color.WHITE);
        g.drawString(s, (float) (x - fm.stringWidth(s) / 2.0), (float) (y + (fm.getAscent() - fm.getDescent()) / 2.0));
        g.setFont(old);
    }

    private static void drawMemo(Graphics2D g, Route r, int i, Projection p) {
        Waypoint w = r.waypoints().get(i);
        String head = r.name() + " - #" + (i + 1) + (i == 0 ? " (start)" : i == r.waypoints().size() - 1 ? " (end)" : "");
        String[] memo = w.memo().isBlank() ? new String[0] : w.memo().strip().split("\n");
        int lines = 1 + Math.min(memo.length, 6);
        FontMetrics fm = g.getFontMetrics();
        int width = fm.stringWidth(head);
        for (int k = 0; k < lines - 1; k++) width = Math.max(width, fm.stringWidth(cut(memo[k])));
        width += 12;
        int height = fm.getHeight() * lines + 6;
        Rectangle clip = g.getClipBounds();
        int maxX = clip == null ? Integer.MAX_VALUE : clip.x + clip.width;
        int bx = (int) (p.sx(w.x()) + WP_R + 8), by = (int) (p.sy(w.y()) - fm.getHeight() / 2 - 3);
        if (bx + width > maxX - 4) bx = (int) (p.sx(w.x()) - WP_R - 8 - width);
        g.setColor(new Color(0, 0, 0, 210));
        g.fillRoundRect(bx, by, width, height, 8, 8);
        g.setColor(Color.WHITE);
        g.drawString(head, bx + 6, by + 3 + fm.getAscent());
        g.setColor(new Color(0xC9CDD3));
        for (int k = 0; k < lines - 1; k++) g.drawString(cut(memo[k]), bx + 6, by + 3 + fm.getAscent() + (k + 1) * fm.getHeight());
    }

    private static String cut(String s) { return s.length() > 40 ? s.substring(0, 40) + "..." : s; }
    private static Shape circle(double x, double y, double r) { return new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r); }
    private static int brightness(Color c) { return (c.getRed() * 299 + c.getGreen() * 587 + c.getBlue() * 114) / 1000; }
}
