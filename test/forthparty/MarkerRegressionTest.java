package forthparty;

import javax.swing.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;

/** Existing marker features still work after routes were added (drag, pan, undo, delete, search) */
public class MarkerRegressionTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("fp-reg");
        Store store = new Store(dir);
        Game game = new Game("g", "Game", MarkerType.defaults());
        store.saveGame(game);
        Marker m0 = new Marker("KEY", 0.5, 0.5, "Control room", "The key is in the desk drawer on 2F");
        GameMap map = new GameMap("g", "m", "Map", List.of(m0, new Marker("EXTRACT", 0.2, 0.2, "\uC5D8\uB9AC\uBCA0\uC774\uD130", "")));
        store.saveMap(map);
        store.setImage(map, new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB));

        Check.that("search hits memo", MapView.hit(m0, game.type("KEY"), "drawer"));
        Check.that("search chosung", MapView.hit(map.markers().get(1), game.type("EXTRACT"), "\u3147\u3139\u3142\u3147\u314C"));

        App[] app = new App[1];
        SwingUtilities.invokeAndWait(() -> { Theme.apply(false, null); app[0] = new App(store); });
        RouteEditTest.call(app[0], "openMaps", Game.class, game);
        RouteEditTest.call(app[0], "openView", GameMap.class, map);
        MapView mv = (MapView) RouteEditTest.field(app[0], "mapView");
        var img = MapView.class.getDeclaredField("img");
        img.setAccessible(true);
        long t0 = System.currentTimeMillis();
        while (img.get(mv) == null && System.currentTimeMillis() - t0 < 10000) Thread.sleep(30);
        SwingUtilities.invokeAndWait(() -> mv.setSize(400, 400));   // 1000px map -> scale 0.4, (0.5,0.5) = screen (200,200)

        // Drag a marker
        SwingUtilities.invokeAndWait(() -> {
            RouteEditTest.press(mv, 200, 200);
            RouteEditTest.drag(mv, 230, 220);
            RouteEditTest.drag(mv, 240, 240);
            RouteEditTest.release(mv, 240, 240);
        });
        GameMap cur = (GameMap) RouteEditTest.field(app[0], "map");
        Marker moved = cur.markers().get(0);
        Check.that("drag moved marker", Math.abs(moved.x() - 0.6) < 0.01 && Math.abs(moved.y() - 0.6) < 0.01);
        Check.that("drag saved to disk", store.listMaps(game).get(0).markers().get(0).equals(moved));

        // Dragging empty space only pans the map
        SwingUtilities.invokeAndWait(() -> {
            RouteEditTest.press(mv, 350, 50);
            RouteEditTest.drag(mv, 360, 70);
            RouteEditTest.release(mv, 360, 70);
        });
        Check.that("pan does not change markers", ((GameMap) RouteEditTest.field(app[0], "map")).markers().get(0).equals(moved));

        RouteEditTest.call0(app[0], "undo");
        Check.that("undo restores position", ((GameMap) RouteEditTest.field(app[0], "map")).markers().get(0).equals(m0));
        RouteEditTest.call0(app[0], "redo");
        Check.that("redo reapplies move", ((GameMap) RouteEditTest.field(app[0], "map")).markers().get(0).equals(moved));

        RouteEditTest.call(app[0], "deleteMarker", int.class, 0);
        Check.that("delete removes", store.listMaps(game).get(0).markers().size() == 1);
        RouteEditTest.call0(app[0], "undo");
        Check.that("undo delete", store.listMaps(game).get(0).markers().size() == 2);
        Check.done();
    }
}
