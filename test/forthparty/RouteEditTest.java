package forthparty;

import javax.swing.*;
import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Creating, editing and undoing routes in the map view */
public class RouteEditTest {
    /** Fake that records the actions the map view reports to App */
    static final class Recorder implements MapView.Actions {
        List<Waypoint> finished;
        int routesChangedCalls;
        List<Route> lastRoutes;
        int markerMoves;
        public void moved(List<Marker> m) { markerMoves++; }
        public void add(MarkerType t, double x, double y) { }
        public void edit(int i) { }
        public void delete(int i) { }
        public void imageDropped(java.io.File f) { }
        public void routesChanged(List<Route> r, String msg) { routesChangedCalls++; lastRoutes = r; }
        public void finishRoute(List<Waypoint> w) { finished = w; }
        public void editRoute(int r) { }
        public void editWaypoint(int r, int w) { }
        public void draftChanged(int points) { }
    }

    static MapView view(Recorder rec, List<Route> routes) {
        MapView v = new MapView();
        v.setSize(300, 300);
        v.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        v.setContent(new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB), List.of(), true, "");
        v.setRoutes(routes);
        v.setActions(rec);
        return v;
    }

    static void press(MapView v, int x, int y) { v.dispatchEvent(new MouseEvent(v, MouseEvent.MOUSE_PRESSED, 0, InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1)); }
    static void drag(MapView v, int x, int y) { v.dispatchEvent(new MouseEvent(v, MouseEvent.MOUSE_DRAGGED, 0, InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1)); }
    static void release(MapView v, int x, int y) { v.dispatchEvent(new MouseEvent(v, MouseEvent.MOUSE_RELEASED, 0, 0, x, y, 1, false, MouseEvent.BUTTON1)); }
    static void click(MapView v, int x, int y) { press(v, x, y); release(v, x, y); }

    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(RouteEditTest::viewTests);
        appUndoTests();
        Check.done();
    }

    static void viewTests() {
        // Place 2 waypoints and finish
        Recorder rec = new Recorder();
        MapView v = view(rec, List.of());
        v.startRouteDrawing();
        click(v, 100, 100);
        click(v, 200, 200);
        v.finishRouteDrawing();
        Check.that("drawTwoAndFinish: 2 waypoints", rec.finished != null && rec.finished.size() == 2);
        Check.that("drawTwoAndFinish: position", rec.finished != null && Math.abs(rec.finished.get(0).x() - 1 / 3.0) < 0.01);
        Check.that("drawTwoAndFinish: mode ends", !v.isDrawingRoute());

        // 1 waypoint is not enough to finish
        rec = new Recorder();
        v = view(rec, List.of());
        v.startRouteDrawing();
        click(v, 100, 100);
        v.finishRouteDrawing();
        Check.that("oneWaypointNotSaved: no route", rec.finished == null);
        Check.that("oneWaypointNotSaved: still drawing", v.isDrawingRoute());

        // Undo while drawing removes only the last draft waypoint
        rec = new Recorder();
        v = view(rec, List.of());
        v.startRouteDrawing();
        click(v, 100, 100);
        click(v, 150, 100);
        Check.that("undoDraft: removed", v.undoDraftPoint() && v.draft().size() == 1);
        Check.that("undoDraft: no history change", rec.routesChangedCalls == 0);
        v.cancelRouteDrawing();
        Check.that("cancel ends drawing", !v.isDrawingRoute() && rec.finished == null);

        // Dragging while drawing pans the map, it does not add a waypoint
        rec = new Recorder();
        v = view(rec, List.of());
        v.startRouteDrawing();
        press(v, 100, 100);
        drag(v, 130, 120);
        drag(v, 150, 140);
        release(v, 150, 140);
        Check.that("dragDuringDrawPans", v.draft().isEmpty());

        // Drag a waypoint
        Route r = new Route("r", Route.nextColor(0), List.of(new Waypoint(0.2, 0.2, ""), new Waypoint(0.6, 0.2, "")));
        rec = new Recorder();
        v = view(rec, List.of(r));
        press(v, 60, 60);
        drag(v, 80, 90);
        drag(v, 90, 120);
        release(v, 90, 120);
        Check.that("dragWaypoint: one change", rec.routesChangedCalls == 1);
        Check.that("dragWaypoint: moved", rec.lastRoutes != null && Math.abs(rec.lastRoutes.get(0).waypoints().get(0).y() - 0.4) < 0.01);

        // If the route list changes mid-drag (e.g. undo), that drag is dropped
        rec = new Recorder();
        v = view(rec, List.of(r));
        press(v, 60, 60);
        drag(v, 70, 80);
        v.setRoutes(List.of());   // e.g. the route disappeared via Ctrl+Z
        boolean threw = false;
        try { drag(v, 90, 120); release(v, 90, 120); } catch (RuntimeException ex) { threw = true; }
        Check.that("staleDragIgnored: no exception", !threw);
        Check.that("staleDragIgnored: no commit", rec.routesChangedCalls == 0);
        rec = new Recorder();
        v = view(rec, List.of());
        v.setMarkers(List.of(new Marker("EXTRACT", 0.5, 0.5, "a", "")));
        press(v, 150, 150);
        drag(v, 170, 170);
        v.setMarkers(List.of());
        threw = false;
        try { drag(v, 180, 180); release(v, 180, 180); } catch (RuntimeException ex) { threw = true; }
        Check.that("staleMarkerDragIgnored", !threw && rec.markerMoves == 0);

        // Cancelling the name dialog returns to drawing with the same waypoints
        rec = new Recorder();
        v = view(rec, List.of());
        List<Waypoint> wps = List.of(new Waypoint(0.1, 0.1, ""), new Waypoint(0.2, 0.2, ""), new Waypoint(0.3, 0.3, ""));
        v.resumeRouteDrawing(wps);
        Check.that("resumeRouteDrawing restores draft", v.isDrawingRoute() && v.draft().equals(wps));

        // A 2-waypoint route cannot lose a waypoint
        rec = new Recorder();
        v = view(rec, List.of(r));
        JPopupMenu menu = v.buildPopup(60, 60);
        JMenuItem del = item(menu, "Delete waypoint");
        Check.that("cannotDeleteBelowTwo", del != null && !del.isEnabled());
        Check.that("waypoint menu has route delete", item(menu, "Delete route") != null);
        Check.that("segment menu offers insert", item(v.buildPopup(120, 61), "Insert waypoint here") != null);
        Check.that("empty spot offers new route", item(v.buildPopup(150, 250), "Start a new route here") != null);
    }

    static JMenuItem item(JPopupMenu m, String prefix) {
        if (m == null) return null;
        for (Component c : m.getComponents()) if (c instanceof JMenuItem it && it.getText().startsWith(prefix)) return it;
        return null;
    }

    /** App: undo treats markers + routes as one, and undo while drawing leaves the history alone */
    static void appUndoTests() throws Exception {
        Path dir = Files.createTempDirectory("fp-undo");
        Store store = new Store(dir);
        Game game = new Game("g", "Game", MarkerType.defaults());
        store.saveGame(game);
        GameMap map = new GameMap("g", "m", "Map", List.of());
        store.saveMap(map);
        store.setImage(map, new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB));   // routes need a map image
        App[] app = new App[1];
        SwingUtilities.invokeAndWait(() -> { Theme.apply(false, null); app[0] = new App(store); });
        call(app[0], "openMaps", Game.class, game);
        call(app[0], "openView", GameMap.class, map);
        var commit = App.class.getDeclaredMethod("commit", GameMap.class, String.class);
        commit.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            try {
                GameMap cur = (GameMap) field(app[0], "map");
                commit.invoke(app[0], cur.withMarkers(List.of(new Marker("EXTRACT", 0.5, 0.5, "a", ""))), "t");
                cur = (GameMap) field(app[0], "map");
                commit.invoke(app[0], cur.withRoutes(List.of(new Route("r", Route.nextColor(0), List.of(new Waypoint(0.1, 0.1, ""), new Waypoint(0.2, 0.2, ""))))), "t");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        GameMap saved = store.listMaps(game).get(0);
        Check.that("app: commit saved both", saved.markers().size() == 1 && saved.routes().size() == 1);

        // Ctrl+Z while drawing
        MapView mv = (MapView) field(app[0], "mapView");
        var img = MapView.class.getDeclaredField("img");
        img.setAccessible(true);
        long t0 = System.currentTimeMillis();
        while (img.get(mv) == null && System.currentTimeMillis() - t0 < 10000) Thread.sleep(30);   // the map image loads in the background
        Check.that("app: map image loaded", img.get(mv) != null);
        SwingUtilities.invokeAndWait(() -> { mv.setSize(300, 300); mv.startRouteDrawing(); click(mv, 100, 100); click(mv, 150, 150); });
        call0(app[0], "undo");
        Check.that("app: undo while drawing removes draft point", mv.draft().size() == 1);
        Check.that("app: undo while drawing keeps history", store.listMaps(game).get(0).routes().size() == 1);
        SwingUtilities.invokeAndWait(mv::cancelRouteDrawing);

        // Name dialog cancelled -> the waypoints stay and drawing continues
        List<Waypoint> drawn = List.of(new Waypoint(0.1, 0.1, ""), new Waypoint(0.4, 0.4, ""));
        var after0 = App.class.getDeclaredMethod("afterRouteDialog", Optional.class, List.class);
        after0.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { after0.invoke(app[0], Optional.empty(), drawn); } catch (Exception e) { throw new RuntimeException(e); } });
        Check.that("app: cancelled name dialog keeps the drawing", mv.isDrawingRoute() && mv.draft().equals(drawn));
        Check.that("app: cancelled name dialog saves nothing", store.listMaps(game).get(0).routes().size() == 1);
        SwingUtilities.invokeAndWait(mv::cancelRouteDrawing);

        // Starting a route while routes are hidden shows routes again (so the finished route does not seem to vanish)
        JCheckBox routeBox = (JCheckBox) field(app[0], "routeBox");
        SwingUtilities.invokeAndWait(() -> { routeBox.doClick(); });
        Check.that("app: routes hidden", !routeBox.isSelected());
        SwingUtilities.invokeAndWait(mv::startRouteDrawing);
        Check.that("app: starting a route shows routes again", routeBox.isSelected());
        SwingUtilities.invokeAndWait(mv::cancelRouteDrawing);

        call0(app[0], "undo");
        call0(app[0], "undo");
        GameMap after = store.listMaps(game).get(0);
        Check.that("undoRestoresMarkersAndRoutes", after.markers().isEmpty() && after.routes().isEmpty());
        call0(app[0], "redo");
        call0(app[0], "redo");
        after = store.listMaps(game).get(0);
        Check.that("redo restores both", after.markers().size() == 1 && after.routes().size() == 1);
        SwingUtilities.invokeAndWait(() -> { try { ((JFrame) field(app[0], "frame")).dispose(); } catch (Exception ignored) { } });
    }

    static Object field(Object o, String n) throws Exception { var f = App.class.getDeclaredField(n); f.setAccessible(true); return f.get(o); }
    static void call(Object o, String m, Class<?> t, Object a) throws Exception {
        var me = App.class.getDeclaredMethod(m, t); me.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { me.invoke(o, a); } catch (Exception e) { throw new RuntimeException(e); } });
    }
    static void call0(Object o, String m) throws Exception {
        var me = App.class.getDeclaredMethod(m); me.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { me.invoke(o); } catch (Exception e) { throw new RuntimeException(e); } });
    }
}
