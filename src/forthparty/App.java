package forthparty;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * forthparty - game list -> map list -> map marking.
 * Shortcuts: Enter open, Esc back, Ctrl+Z undo, Ctrl+Y redo, Ctrl+F search, Ctrl+L show all labels, Ctrl+T always on top
 */
public final class App {
    private static final String GAMES = "games", MAPS = "maps", VIEW = "view";
    private static final int UNDO_LIMIT = 100;

    private final Store store;
    // Keep only the image of the map being viewed in memory (large images must not pile up per map)
    private String loadedKey;
    private BufferedImage loadedImage;
    private SwingWorker<BufferedImage, Void> imageLoader;
    /** Which maps have an image, for the "no image" note in the map list. Checked on disk once when the list opens */
    private final Set<String> mapsWithImage = new HashSet<>();
    private static final String NO_IMAGE_HINT = "No map image yet\n\nCapture the in-game map and press Ctrl+V here,\nor drop an image file onto this area\n(you can also pick a file with 'Set map image...' at the top right)";

    private final JFrame frame = new JFrame("forthparty");
    private final CardLayout cards = new CardLayout();
    private final JPanel root = new JPanel(cards);
    private String screen = GAMES;

    private final ListScreen<Game> gamesScreen = new ListScreen<>();
    private final ListScreen<GameMap> mapsScreen = new ListScreen<>();

    private final JLabel viewTitle = new JLabel();
    private final MapView mapView = new MapView();
    private final JLabel viewStatus = new JLabel(" ");
    private final JTextField markerSearch = new JTextField(14);
    private final JPanel typeFilters = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    private final Map<String, JCheckBox> typeBoxes = new LinkedHashMap<>();

    // Undo / redo: keep the whole map state (markers + routes) before each change. Immutable, so copies are cheap
    private final Deque<GameMap> undo = new ArrayDeque<>();
    private final Deque<GameMap> redo = new ArrayDeque<>();
    private final JCheckBox routeBox = new JCheckBox("Routes", true);
    private final JToggleButton overlayBtn = new JToggleButton("Overlay");
    private OverlayWindow overlay;   // only while it is open

    private Game game;      // current game
    private GameMap map;    // current map

    App(Store store) {
        this.store = store;
        buildGamesScreen();
        buildMapsScreen();
        root.add(gamesScreen.panel, GAMES);
        root.add(mapsScreen.panel, MAPS);
        root.add(buildViewScreen(), VIEW);

        JToggleButton darkBtn = new JToggleButton("Dark theme", Theme.isDark());
        darkBtn.setFocusable(false);
        darkBtn.addActionListener(e -> {
            Theme.apply(darkBtn.isSelected(), frame);
            save(() -> store.putSetting("theme", darkBtn.isSelected() ? "dark" : "light"));
        });
        JToggleButton onTop = new JToggleButton("Always on top");
        onTop.setFocusable(false);
        onTop.addActionListener(e -> frame.setAlwaysOnTop(onTop.isSelected()));
        JPanel top = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        top.add(darkBtn);
        top.add(onTop);

        JPanel content = new JPanel(new BorderLayout());
        content.add(top, BorderLayout.NORTH);
        content.add(root, BorderLayout.CENTER);
        bind(content, "ESCAPE", this::back);
        bind(content, "ctrl T", onTop::doClick);

        frame.setContentPane(content);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { if (overlay != null) overlay.closeAndSave(); }
        });
        frame.setSize(1180, 780);
        frame.setLocationByPlatform(true);
        showGames();
    }

    // ================================================================ 1. game list

    private void buildGamesScreen() {
        gamesScreen.init("Games", null, "Add game", this::openMaps);
        gamesScreen.list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                Game g = (Game) v;
                super.getListCellRendererComponent(l, g.name() + "   - " + g.types().size() + " marker types", i, s, f);
                setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
                return this;
            }
        });
        gamesScreen.onAdd = () -> {
            String name = ask("Game name", "");
            if (name == null) return;
            Game g = new Game(store.newId("g_"), name, MarkerType.defaults());
            save(() -> store.saveGame(g));
            showGames();
            gamesScreen.list.setSelectedValue(g, true);
        };
        gamesScreen.onRename = g -> {
            String name = ask("Rename game", g.name());
            if (name != null) { save(() -> store.saveGame(g.withName(name))); showGames(); }
        };
        gamesScreen.onDelete = g -> {
            if (confirm("Delete the game '" + g.name() + "' with all its maps and markers?")) {
                save(() -> store.deleteGame(g));
                showGames();
            }
        };
        gamesScreen.extraButton("Marker types...", () -> {
            Game g = gamesScreen.list.getSelectedValue();
            if (g != null) editTypes(g);
        });
    }

    private void showGames() {
        try { gamesScreen.setItems(store.listGames()); } catch (Exception e) { error(e); }
        gamesScreen.hint.setText("Enter or double-click to open");
        switchTo(GAMES);
        gamesScreen.list.requestFocusInWindow();
    }

    // ================================================================ 2. map list

    private void buildMapsScreen() {
        mapsScreen.init("", "< Games", "Add map", this::openView);
        mapsScreen.onBack = this::showGames;
        mapsScreen.list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                GameMap m = (GameMap) v;
                String extra = (mapsWithImage.contains(m.id()) ? "" : "  - no image")
                        + (m.markers().isEmpty() ? "" : "  - " + m.markers().size() + " markers");
                super.getListCellRendererComponent(l, m.name() + extra, i, s, f);
                setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
                return this;
            }
        });
        mapsScreen.onAdd = () -> {
            String name = ask("Map name", "");
            if (name == null) return;
            GameMap m = new GameMap(game.id(), store.newId("m_"), name, List.of());
            save(() -> store.saveMap(m));
            openMaps(game);
            mapsScreen.list.setSelectedValue(m, true);
        };
        mapsScreen.onRename = m -> {
            String name = ask("Rename map", m.name());
            if (name != null) { save(() -> store.saveMap(m.withName(name))); openMaps(game); }
        };
        mapsScreen.onDelete = m -> {
            if (confirm("Delete the map '" + m.name() + "' and its " + m.markers().size() + " markers?")) {
                save(() -> store.deleteMap(m));
                if (key(m).equals(loadedKey)) { loadedKey = null; loadedImage = null; }
                openMaps(game);
            }
        };
        mapsScreen.extraButton("Import...", this::importMap);
        mapsScreen.extraButton("Export...", this::exportMap);
    }

    private void openMaps(Game g) {
        try { game = store.loadGame(g.id()); } catch (Exception e) { game = g; }
        mapsScreen.title.setText(game.name());
        try {
            List<GameMap> maps = store.listMaps(game);
            mapsWithImage.clear();
            for (GameMap m : maps) if (store.imageFor(m).isPresent()) mapsWithImage.add(m.id());
            mapsScreen.setItems(maps);
        } catch (Exception e) { error(e); }
        mapsScreen.hint.setText("Enter or double-click to open - Esc to go back");
        switchTo(MAPS);
        mapsScreen.list.requestFocusInWindow();
    }

    /** Save the selected map as one .fpmap file to give to a friend */
    private void exportMap() {
        GameMap m = mapsScreen.list.getSelectedValue();
        if (m == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("forthparty map (." + Store.SHARE_EXT + ")", Store.SHARE_EXT));
        fc.setSelectedFile(new java.io.File(m.name().replaceAll("[\\\\/:*?\"<>|]", "_") + "." + Store.SHARE_EXT));
        if (fc.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        Path out = fc.getSelectedFile().toPath();
        if (!out.toString().endsWith("." + Store.SHARE_EXT)) out = out.resolveSibling(out.getFileName() + "." + Store.SHARE_EXT);
        Path target = out;
        save(() -> store.exportMap(game, m, target));
        mapsScreen.hint.setText("Exported: " + target.getFileName() + " (" + m.markers().size() + " markers)");
    }

    /** Add a received .fpmap file to the current game as a new map (missing marker types are added too) */
    private void importMap() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("forthparty map (." + Store.SHARE_EXT + ")", Store.SHARE_EXT));
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        try {
            GameMap m = store.importMap(game, fc.getSelectedFile().toPath());
            openMaps(game);
            mapsScreen.list.setSelectedValue(m, true);
            mapsScreen.hint.setText("Imported: " + m.name() + " (" + m.markers().size() + " markers)");
        } catch (Exception e) { error(e); }
    }

    // ================================================================ 3. map view (marking)

    private JPanel buildViewScreen() {
        JButton back = new JButton("< Maps");
        back.setFocusable(false);
        back.addActionListener(e -> back());
        viewTitle.setFont(viewTitle.getFont().deriveFont(Font.BOLD, 20f));

        JButton typesBtn = new JButton("Marker types...");
        typesBtn.setFocusable(false);
        typesBtn.addActionListener(e -> editTypes(game));
        JButton imgBtn = new JButton("Set map image...");
        imgBtn.setFocusable(false);
        imgBtn.addActionListener(e -> chooseImage());
        JToggleButton labels = new JToggleButton("Show all labels");
        labels.setFocusable(false);
        labels.addActionListener(e -> mapView.setShowLabels(labels.isSelected()));

        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.add(back, BorderLayout.WEST);
        head.add(viewTitle, BorderLayout.CENTER);
        JPanel headRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        JButton routeBtn = new JButton("New route");
        routeBtn.setFocusable(false);
        routeBtn.setToolTipText("Click the map to add waypoints - Enter to finish - Esc to cancel");
        routeBtn.addActionListener(e -> mapView.startRouteDrawing());
        overlayBtn.setFocusable(false);
        overlayBtn.setToolTipText("Show this map in a small translucent window above the game (game must be windowed or borderless)");
        overlayBtn.addActionListener(e -> setOverlay(overlayBtn.isSelected()));
        headRight.add(overlayBtn);
        headRight.add(routeBtn);
        headRight.add(labels);
        headRight.add(typesBtn);
        headRight.add(imgBtn);
        head.add(headRight, BorderLayout.EAST);

        // Marker search: highlights matching markers as you type (name, memo, type; Hangul initials work too)
        markerSearch.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { searchChanged(); }
            public void removeUpdate(DocumentEvent e) { searchChanged(); }
            public void changedUpdate(DocumentEvent e) { searchChanged(); }
        });
        JPanel searchBox = new JPanel(new BorderLayout(6, 0));
        searchBox.add(new JLabel("Search"), BorderLayout.WEST);
        searchBox.add(markerSearch, BorderLayout.CENTER);

        JPanel filterRow = new JPanel(new BorderLayout(8, 0));
        filterRow.add(typeFilters, BorderLayout.CENTER);
        filterRow.add(searchBox, BorderLayout.EAST);

        JPanel north = new JPanel(new GridLayout(0, 1, 0, 6));
        north.add(head);
        north.add(filterRow);

        mapView.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        mapView.setActions(new MapView.Actions() {
            public void moved(List<Marker> markers) { commit(map.withMarkers(markers), "Moved a marker"); }
            public void routesChanged(List<Route> routes, String message) { commit(map.withRoutes(routes), message); }
            public void finishRoute(List<Waypoint> waypoints) { saveNewRoute(waypoints); }
            public void editRoute(int route) { editRouteInfo(route); }
            public void editWaypoint(int route, int waypoint) { editWaypointMemo(route, waypoint); }
            public void draftChanged(int points) { showDraftStatus(points); }
            public void add(MarkerType type, double x, double y) { addMarker(type, x, y); }
            public void edit(int index) { editMarker(index); }
            public void delete(int index) { deleteMarker(index); }
            public void imageDropped(java.io.File file) { setImageFromFile(file.toPath()); }
        });

        JPanel p = new JPanel(new BorderLayout(0, 6));
        p.setBorder(BorderFactory.createEmptyBorder(4, 10, 10, 10));
        p.add(north, BorderLayout.NORTH);
        p.add(mapView, BorderLayout.CENTER);
        p.add(viewStatus, BorderLayout.SOUTH);
        bind(p, "ctrl L", labels::doClick);
        bind(p, "ctrl F", () -> { markerSearch.requestFocusInWindow(); markerSearch.selectAll(); });
        bind(p, "ctrl Z", this::undo);
        bind(p, "ctrl Y", this::redo);
        bind(p, "ctrl shift Z", this::redo);
        bind(p, "ctrl V", this::pasteImage);
        bind(p, "ENTER", mapView::finishRouteDrawing);
        for (String k : new String[]{"ctrl EQUALS", "ctrl ADD", "ctrl shift EQUALS"}) bind(p, k, mapView::zoomIn);
        for (String k : new String[]{"ctrl MINUS", "ctrl SUBTRACT"}) bind(p, k, mapView::zoomOut);
        for (String k : new String[]{"ctrl 0", "ctrl NUMPAD0"}) bind(p, k, mapView::fit);
        return p;
    }

    private void openView(GameMap m) {
        map = m;
        viewTitle.setText(game.name() + "  >  " + m.name());
        applyGameTypes();
        loadImage(null);
        mapView.setRoutes(m.routes());
        if (overlay != null) overlay.showMap(game, m, currentImage());   // the overlay follows the map being viewed
        undo.clear();
        redo.clear();
        markerSearch.setText("");
        updateKindCounts();
        updateViewStatus(null);
        switchTo(VIEW);
        mapView.requestFocusInWindow();
    }

    /** Rebuild the filter check boxes and the right-click menu from the current game's marker types */
    private void applyGameTypes() {
        mapView.setTypes(game.types(), game::type);
        typeFilters.removeAll();
        typeBoxes.clear();
        // First: show / hide routes
        if (routeBox.getActionListeners().length == 0) {
            routeBox.setFocusable(false);
            routeBox.addActionListener(e -> mapView.setShowRoutes(routeBox.isSelected()));
        }
        typeFilters.add(routeBox);
        for (MarkerType t : game.types()) {
            JCheckBox cb = new JCheckBox(t.label(), new MapView.TypeIcon(t), true);
            cb.setFocusable(false);
            cb.addActionListener(e -> setTypeVisible(t, cb.isSelected()));
            typeBoxes.put(t.id(), cb);
            typeFilters.add(cb);
            mapView.setTypeVisible(t.id(), true);
        }
        JButton showAll = new JButton("Show all"), hideAll = new JButton("Hide all");
        for (JButton b : new JButton[]{showAll, hideAll}) { b.setFocusable(false); b.setMargin(new Insets(2, 8, 2, 8)); typeFilters.add(b); }
        showAll.addActionListener(e -> game.types().forEach(t -> setTypeVisible(t, true)));
        hideAll.addActionListener(e -> game.types().forEach(t -> setTypeVisible(t, false)));
        typeFilters.revalidate();
        typeFilters.repaint();
    }

    private void setTypeVisible(MarkerType t, boolean on) {
        JCheckBox cb = typeBoxes.get(t.id());
        cb.setSelected(on);
        cb.setIcon(on ? new MapView.TypeIcon(t) : MapView.dimIcon(t));
        mapView.setTypeVisible(t.id(), on);
    }

    /** Update the count next to each type's check box (e.g. "Extraction 2") */
    private void updateKindCounts() {
        Map<String, Integer> n = new HashMap<>();
        for (Marker m : map.markers()) n.merge(m.typeId(), 1, Integer::sum);
        routeBox.setText("Routes " + map.routes().size());
        for (MarkerType t : game.types()) {
            JCheckBox cb = typeBoxes.get(t.id());
            if (cb != null) cb.setText(t.label() + " " + n.getOrDefault(t.id(), 0));
        }
    }

    private void searchChanged() {
        mapView.setHighlight(markerSearch.getText());
        updateViewStatus(null);
    }

    private void updateViewStatus(String message) {
        String q = markerSearch.getText().trim();
        StringBuilder sb = new StringBuilder();
        if (message != null) sb.append(message).append("   -   ");
        if (!q.isEmpty()) sb.append("'").append(q).append("' matches ")
                .append(map.markers().stream().filter(m -> MapView.hit(m, game.type(m.typeId()), q)).count()).append("   -   ");
        sb.append(map.markers().size()).append(" markers   -   Right-click: add   -   Drag: move   -   Double-click: edit   -   Wheel: zoom   -   ")
                .append("Ctrl+Z: undo").append(undo.isEmpty() ? "" : " (" + undo.size() + ")").append("   -   Ctrl+F: search");
        viewStatus.setText(sb.toString());
    }

    // ---------------------------------------------------------------- marker changes (all go through commit: save + undo history)

    private void addMarker(MarkerType type, double x, double y) {
        MarkerDialog.show(frame, "Add marker", new Marker(type.id(), x, y, "", ""), game.types(), type).ifPresent(m -> {
            List<Marker> next = new ArrayList<>(map.markers());
            next.add(m);
            commit(map.withMarkers(next), "Added a marker");
        });
    }

    private void editMarker(int index) {
        Marker old = map.markers().get(index);
        MarkerDialog.show(frame, "Edit marker", old, game.types(), game.type(old.typeId())).ifPresent(m -> {
            if (m.equals(old)) return;
            List<Marker> next = new ArrayList<>(map.markers());
            next.set(index, m);
            commit(map.withMarkers(next), "Edited a marker");
        });
    }

    private void deleteMarker(int index) {
        List<Marker> next = new ArrayList<>(map.markers());
        next.remove(index);
        commit(map.withMarkers(next), "Deleted a marker (Ctrl+Z to undo)");
    }

    /** Change the map state (markers, routes) and save at once. The previous state goes on the undo stack */
    private void commit(GameMap next, String message) {
        undo.push(map);
        if (undo.size() > UNDO_LIMIT) undo.removeLast();
        redo.clear();
        persist(next, message);
    }

    private void undo() {
        if (!VIEW.equals(screen)) return;
        // While drawing a route, only remove the last draft waypoint (saved history stays)
        if (mapView.isDrawingRoute()) { mapView.undoDraftPoint(); return; }
        if (undo.isEmpty()) return;
        redo.push(map);
        persist(undo.pop(), "Undone");
    }

    private void redo() {
        if (!VIEW.equals(screen) || mapView.isDrawingRoute() || redo.isEmpty()) return;
        undo.push(map);
        persist(redo.pop(), "Redone");
    }

    private void persist(GameMap next, String message) {
        try {
            store.saveMap(next);
        } catch (Exception e) {
            error(e);
            mapView.setMarkers(map.markers()); // if saving fails, restore the view
            mapView.setRoutes(map.routes());
            return;
        }
        map = next;
        mapView.setMarkers(map.markers());
        mapView.setRoutes(map.routes());
        if (overlay != null && overlay.shows(map)) overlay.updateData(game, map);
        updateKindCounts();
        updateViewStatus(message);
    }

    // ---------------------------------------------------------------- farming routes

    private void saveNewRoute(List<Waypoint> waypoints) {
        int n = map.routes().size();
        afterRouteDialog(RouteDialog.show(frame, "Save route", new Route("Route " + (n + 1), Route.nextColor(n), waypoints)), waypoints);
    }

    /** Handle the name dialog. On cancel, keep the waypoints and return to drawing instead of throwing them away */
    private void afterRouteDialog(Optional<Route> result, List<Waypoint> waypoints) {
        if (result.isPresent()) {
            List<Route> next = new ArrayList<>(map.routes());
            next.add(result.get());
            commit(map.withRoutes(next), "Saved route '" + result.get().name() + "'");
        } else {
            mapView.resumeRouteDrawing(waypoints);
            viewStatus.setText("Save cancelled - your " + waypoints.size() + " waypoints are kept, keep drawing - Enter: save again - Esc: discard route");
        }
    }

    private void editRouteInfo(int index) {
        Route old = map.routes().get(index);
        RouteDialog.show(frame, "Route name and color", old).ifPresent(r -> {
            if (r.equals(old)) return;
            List<Route> next = new ArrayList<>(map.routes());
            next.set(index, r);
            commit(map.withRoutes(next), "Edited a route");
        });
    }

    private void editWaypointMemo(int routeIndex, int wpIndex) {
        Route r = map.routes().get(routeIndex);
        Waypoint w = r.waypoints().get(wpIndex);
        JTextArea memo = new JTextArea(w.memo(), 6, 24);
        memo.setLineWrap(true);
        memo.setWrapStyleWord(true);
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.add(new JLabel(r.name() + " - waypoint #" + (wpIndex + 1) + " memo"), BorderLayout.NORTH);
        panel.add(new JScrollPane(memo), BorderLayout.CENTER);
        SwingUtilities.invokeLater(memo::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(frame, panel, "Waypoint memo", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        String text = memo.getText().strip();
        if (text.equals(w.memo())) return;
        List<Waypoint> wps = new ArrayList<>(r.waypoints());
        wps.set(wpIndex, w.withMemo(text));
        List<Route> next = new ArrayList<>(map.routes());
        next.set(routeIndex, r.withWaypoints(wps));
        commit(map.withRoutes(next), "Saved the waypoint memo");
    }

    // ---------------------------------------------------------------- overlay

    private void setOverlay(boolean on) {
        if (on && overlay == null && map != null) {
            overlay = new OverlayWindow(store);
            overlay.setOnClose(() -> { overlay = null; overlayBtn.setSelected(false); });
            overlay.showMap(game, map, currentImage());
            overlay.setVisible(true);
            updateViewStatus("Overlay opened - the game must be windowed or borderless for it to show on top");
        } else if (!on && overlay != null) {
            overlay.closeAndSave();
        }
        overlayBtn.setSelected(overlay != null);
    }

    /** The current map's image if it is already in memory (null while still loading) */
    private BufferedImage currentImage() { return map != null && key(map).equals(loadedKey) ? loadedImage : null; }

    private void showDraftStatus(int points) {
        if (points < 0) { updateViewStatus(null); return; }
        // Starting a route while routes are hidden would make the finished route seem to vanish, so show routes again
        if (points == 0 && !routeBox.isSelected()) routeBox.doClick();
        viewStatus.setText("Drawing a route   -   " + points + " waypoints   -   Click: add   -   Enter: finish"
                + (points < 2 ? " (needs 2 or more)" : "") + "   -   Esc: cancel   -   Ctrl+Z: remove last");
    }

    // ---------------------------------------------------------------- marker type editing

    private void editTypes(Game g) {
        try {
            Game fresh = store.loadGame(g.id());
            Map<String, Integer> usage = new HashMap<>();
            for (GameMap m : store.listMaps(fresh)) for (Marker mk : m.markers()) usage.merge(mk.typeId(), 1, Integer::sum);
            List<Game> others = store.listGames().stream().filter(x -> !x.id().equals(fresh.id())).toList();
            Optional<List<MarkerType>> result = TypesDialog.edit(frame, fresh, others, usage, store);
            if (result.isEmpty()) return;
            Game updated = fresh.withTypes(result.get());
            store.saveGame(updated);
            if (game != null && game.id().equals(updated.id())) game = updated;
            switch (screen) {
                case VIEW -> {
                    applyGameTypes();
                    updateKindCounts();
                    if (overlay != null && overlay.shows(map)) overlay.updateData(game, map);
                    updateViewStatus("Saved the marker types");
                }
                case MAPS -> openMaps(updated);
                default -> { showGames(); gamesScreen.list.setSelectedValue(updated, true); }
            }
        } catch (Exception e) { error(e); }
    }

    private void chooseImage() {
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(new FileNameExtensionFilter("Images (png, jpg, gif)", "png", "jpg", "jpeg", "gif"));
        if (fc.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return;
        setImageFromFile(fc.getSelectedFile().toPath());
    }

    /** Use an image file from the file chooser or a drop as the map image */
    private void setImageFromFile(Path file) {
        if (!VIEW.equals(screen)) return;
        if (!Store.isImageFile(file)) { error(new Exception("Only png, jpg and gif images can be used")); return; }
        if (!confirmReplaceImage()) return;
        try { store.setImage(map, file); } catch (Exception e) { error(e); return; }
        loadedKey = null;
        loadImage("Map image set");
    }

    /** Ctrl+V: use the captured image (or a copied image file) on the clipboard as the map image */
    private void pasteImage() {
        if (!VIEW.equals(screen)) return;
        try {
            var clip = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (clip.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor)) {
                Image img = (Image) clip.getData(java.awt.datatransfer.DataFlavor.imageFlavor);
                BufferedImage copy = new BufferedImage(img.getWidth(null), img.getHeight(null), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = copy.createGraphics();
                g.drawImage(img, 0, 0, null);
                g.dispose();
                if (img.getWidth(null) <= 0 || !confirmReplaceImage()) return;
                store.setImage(map, copy);
                // Use the pasted image directly (no need to read back the saved file)
                loadedKey = key(map);
                loadedImage = copy;
                loadImage("Pasted image set as the map image");
            } else if (clip.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                List<?> files = (List<?>) clip.getData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                if (!files.isEmpty()) setImageFromFile(((java.io.File) files.get(0)).toPath());
            } else {
                updateViewStatus("No image on the clipboard (capture the map, then Ctrl+V)");
            }
        } catch (Exception e) { error(e); }
    }

    /** If the map already has an image and markers, ask once so it is not replaced by accident */
    private boolean confirmReplaceImage() {
        if (store.imageFor(map).isEmpty() || map.markers().isEmpty()) return true;
        return JOptionPane.showConfirmDialog(frame,
                "This map already has an image and " + map.markers().size() + " markers.\n"
                        + "An image with a different framing can misalign the markers. Replace it?",
                "Replace map image", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }

    /**
     * Put the current map's image on screen.
     * Large images take time to read, so they are read on a background thread while "Loading" is shown.
     */
    private void loadImage(String message) {
        if (imageLoader != null) imageLoader.cancel(false);
        GameMap target = map;
        String k = key(target);
        if (k.equals(loadedKey)) {                       // image already in memory
            mapView.setContent(loadedImage, target.markers(), true, "Could not read the image");
            mapView.setRoutes(target.routes());
            if (overlay != null && overlay.shows(target)) overlay.showMap(game, target, loadedImage);
            if (message != null) updateViewStatus(message);
            return;
        }
        loadedKey = null;
        loadedImage = null;                              // release the previous map's image
        Optional<Path> file = store.imageFor(target);
        if (file.isEmpty()) { mapView.setContent(null, target.markers(), true, NO_IMAGE_HINT); return; }
        mapView.setContent(null, target.markers(), true, "Loading the map...");
        imageLoader = new SwingWorker<>() {
            @Override protected BufferedImage doInBackground() throws Exception {
                BufferedImage raw = ImageIO.read(file.get().toFile());
                return raw == null ? null : MapView.toFastFormat(raw);
            }
            @Override protected void done() {
                // Ignore the result if the user moved to another map meanwhile
                if (isCancelled() || map == null || !k.equals(key(map))) return;
                BufferedImage img = null;
                try { img = get(); } catch (Exception ignored) { }
                loadedKey = k;
                loadedImage = img;
                mapView.setContent(img, map.markers(), true, "Could not read the image");
                mapView.setRoutes(map.routes());
                if (overlay != null && overlay.shows(map)) overlay.showMap(game, map, img);
                if (message != null) updateViewStatus(message);
            }
        };
        imageLoader.execute();
    }

    private static String key(GameMap m) { return m.gameId() + "/" + m.id(); }

    // ================================================================ common

    private void back() {
        switch (screen) {
            case VIEW -> {
                if (mapView.isDrawingRoute()) { mapView.cancelRouteDrawing(); return; }
                if (!markerSearch.getText().isEmpty()) { markerSearch.setText(""); return; }
                openMaps(game);
                mapsScreen.list.setSelectedValue(map, true);
            }
            case MAPS -> showGames();
            default -> { }
        }
    }

    private void switchTo(String s) { screen = s; cards.show(root, s); }

    private String ask(String msg, String initial) {
        Object r = JOptionPane.showInputDialog(frame, msg, "forthparty", JOptionPane.PLAIN_MESSAGE, null, null, initial);
        if (r == null || r.toString().isBlank()) return null;
        return r.toString().trim();
    }

    private boolean confirm(String msg) {
        return JOptionPane.showConfirmDialog(frame, msg, "Delete", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION;
    }

    private interface IoAction { void run() throws Exception; }

    private void save(IoAction a) {
        try { a.run(); } catch (Exception e) { error(e); }
    }

    private void error(Exception e) {
        JOptionPane.showMessageDialog(frame, "Error: " + e.getMessage(), "forthparty", JOptionPane.ERROR_MESSAGE);
    }

    private static void bind(JComponent c, String key, Runnable action) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), key);
        c.getActionMap().put(key, new AbstractAction() {
            public void actionPerformed(ActionEvent e) { action.run(); }
        });
    }

    /** Screen shared by the game list and map list: title + list + buttons */
    private static final class ListScreen<T> {
        final JPanel panel = new JPanel(new BorderLayout(0, 8));
        final JLabel title = new JLabel();
        final JLabel hint = new JLabel(" ");
        final DefaultListModel<T> model = new DefaultListModel<>();
        final JList<T> list = new JList<>(model);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        Runnable onBack = () -> {}, onAdd = () -> {};
        Consumer<T> onRename = t -> {}, onDelete = t -> {};

        void init(String titleText, String backText, String addText, Consumer<T> onOpen) {
            title.setText(titleText);
            title.setFont(title.getFont().deriveFont(Font.BOLD, 22f));
            list.setFont(list.getFont().deriveFont(17f));
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.addMouseListener(new MouseAdapter() {
                @Override public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && list.getSelectedValue() != null) onOpen.accept(list.getSelectedValue());
                }
            });
            list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "open");
            list.getActionMap().put("open", new AbstractAction() {
                public void actionPerformed(ActionEvent e) { if (list.getSelectedValue() != null) onOpen.accept(list.getSelectedValue()); }
            });
            list.getInputMap().put(KeyStroke.getKeyStroke("DELETE"), "del");
            list.getActionMap().put("del", new AbstractAction() {
                public void actionPerformed(ActionEvent e) { if (list.getSelectedValue() != null) onDelete.accept(list.getSelectedValue()); }
            });

            JPanel head = new JPanel(new BorderLayout(10, 0));
            if (backText != null) {
                JButton back = new JButton(backText);
                back.setFocusable(false);
                back.addActionListener(e -> onBack.run());
                head.add(back, BorderLayout.WEST);
            }
            head.add(title, BorderLayout.CENTER);

            JButton add = new JButton(addText), rename = new JButton("Rename"), del = new JButton("Delete");
            add.addActionListener(e -> onAdd.run());
            rename.addActionListener(e -> { if (list.getSelectedValue() != null) onRename.accept(list.getSelectedValue()); });
            del.addActionListener(e -> { if (list.getSelectedValue() != null) onDelete.accept(list.getSelectedValue()); });
            for (JButton b : new JButton[]{add, rename, del}) { b.setFocusable(false); buttons.add(b); }
            JPanel bottom = new JPanel(new BorderLayout());
            bottom.add(hint, BorderLayout.WEST);
            bottom.add(buttons, BorderLayout.EAST);

            hint.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 12));   // room so the last letter is never clipped
            panel.setBorder(BorderFactory.createEmptyBorder(4, 10, 10, 10));
            panel.add(head, BorderLayout.NORTH);
            panel.add(new JScrollPane(list), BorderLayout.CENTER);
            panel.add(bottom, BorderLayout.SOUTH);
        }

        /** Add a button before the default buttons (add / rename / delete) */
        void extraButton(String text, Runnable action) {
            JButton b = new JButton(text);
            b.setFocusable(false);
            b.addActionListener(e -> action.run());
            buttons.add(b, 0);
        }

        void setItems(List<T> items) {
            model.clear();
            model.addAll(items);
            if (!items.isEmpty()) list.setSelectedIndex(0);
        }
    }

    public static void main(String[] args) {
        Path dataDir = args.length > 0 ? Path.of(args[0]) : defaultDataDir();
        SwingUtilities.invokeLater(() -> {
            try {
                Store store = new Store(dataDir);
                Theme.apply("dark".equals(store.setting("theme", "light")), null);
                new App(store).frame.setVisible(true);
            } catch (Exception e) {
                // Started by double-clicking the jar there is no console, so show errors in a dialog
                JOptionPane.showMessageDialog(null, "forthparty could not start.\n" + e + "\n\nData folder: " + dataDir,
                        "forthparty", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    /**
     * Data folder: the relative path "data" in the current (project) folder.
     * If that does not exist (e.g. the jar was double-clicked from elsewhere), the data folder next to the jar is used.
     * Nothing is ever an absolute path written in the code.
     */
    private static Path defaultDataDir() {
        Path relative = Path.of("data");
        if (Files.isDirectory(relative)) return relative;
        try {
            Path location = Path.of(App.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path besideJar = location.getParent().resolve("data");
            if (Files.isDirectory(besideJar)) return besideJar;
        } catch (Exception ignored) {
            // fall through to the relative path
        }
        return relative;
    }
}
