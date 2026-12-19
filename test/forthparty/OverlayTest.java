package forthparty;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

/** Corner minimap overlay tests */
public class OverlayTest {
    public static void main(String[] args) throws Exception {
        Rectangle screen = new Rectangle(0, 0, 1920, 1080);
        Dimension def = new Dimension(360, 240);
        Rectangle home = new Rectangle(1920 - 360 - 24, 24, 360, 240);
        Check.that("fitOnScreen null -> default", OverlayWindow.fitOnScreen(null, screen, def).equals(home));
        Check.that("fitOnScreen off screen -> default", OverlayWindow.fitOnScreen(new Rectangle(3000, 100, 360, 240), screen, def).equals(home));
        Check.that("fitOnScreen mostly outside -> default", OverlayWindow.fitOnScreen(new Rectangle(1800, 100, 360, 240), screen, def).equals(home));
        Rectangle mostlyIn = new Rectangle(1700, 100, 360, 240);   // 61% visible -> kept
        Check.that("fitOnScreen mostly inside -> kept", OverlayWindow.fitOnScreen(mostlyIn, screen, def).equals(mostlyIn));
        List<Rectangle> twoScreens = List.of(screen, new Rectangle(1920, 0, 1920, 1080));
        Rectangle onSecond = new Rectangle(2500, 100, 360, 240);
        Check.that("fitOnScreen second monitor -> kept", OverlayWindow.fitOnScreen(onSecond, twoScreens, def).equals(onSecond));
        Check.that("fitOnScreen beyond all monitors -> primary default", OverlayWindow.fitOnScreen(new Rectangle(5000, 100, 360, 240), twoScreens, def).equals(home));
        Rectangle inside = new Rectangle(100, 600, 400, 300);
        Check.that("fitOnScreen inside -> kept", OverlayWindow.fitOnScreen(inside, screen, def).equals(inside));

        SwingUtilities.invokeAndWait(OverlayTest::readOnlyTests);
        appTests();
        Check.done();
    }

    static void readOnlyTests() {
        RouteEditTest.Recorder rec = new RouteEditTest.Recorder();
        MapView v = RouteEditTest.view(rec, List.of(new Route("r", Route.nextColor(0), List.of(new Waypoint(0.2, 0.2, ""), new Waypoint(0.6, 0.2, "")))));
        v.setMarkers(List.of(new Marker("EXTRACT", 0.5, 0.5, "a", "")));
        v.setReadOnly(true);
        RouteEditTest.press(v, 150, 150);
        RouteEditTest.drag(v, 180, 180);
        RouteEditTest.release(v, 180, 180);
        Check.that("readOnly: marker drag blocked", rec.markerMoves == 0);
        RouteEditTest.press(v, 60, 60);
        RouteEditTest.drag(v, 90, 120);
        RouteEditTest.release(v, 90, 120);
        Check.that("readOnly: waypoint drag blocked", rec.routesChangedCalls == 0);
        Check.that("readOnly: no popup", v.buildPopup(150, 250) == null);
        v.startRouteDrawing();
        Check.that("readOnly: no route drawing", !v.isDrawingRoute());
        v.dispatchEvent(new MouseWheelEvent(v, MouseEvent.MOUSE_WHEEL, 0, 0, 150, 150, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1));
        Check.that("readOnly: wheel still zooms", targetZoom(v) > 1.01);
    }

    static double targetZoom(MapView v) {
        try { var f = MapView.class.getDeclaredField("tZoom"); f.setAccessible(true); return (double) f.get(v); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    static void appTests() throws Exception {
        Path dir = Files.createTempDirectory("fp-ov");
        Store store = new Store(dir);
        Game game = new Game("g", "Game", MarkerType.defaults());
        store.saveGame(game);
        GameMap map = new GameMap("g", "m", "Map", List.of());
        store.saveMap(map);
        store.setImage(map, new BufferedImage(1000, 800, BufferedImage.TYPE_INT_RGB));
        App[] app = new App[1];
        SwingUtilities.invokeAndWait(() -> { Theme.apply(true, null); app[0] = new App(store); });
        RouteEditTest.call(app[0], "openMaps", Game.class, game);
        RouteEditTest.call(app[0], "openView", GameMap.class, map);
        Thread.sleep(800);
        RouteEditTest.call(app[0], "setOverlay", boolean.class, true);
        OverlayWindow ov = (OverlayWindow) RouteEditTest.field(app[0], "overlay");
        Check.that("overlay opens", ov != null && ov.isVisible() && "m".equals(ov.mapId()));
        Check.that("overlay default size", ov.getWidth() == 360 && ov.getHeight() == 240);
        Check.that("overlay always on top", ov.isAlwaysOnTop());
        Check.that("overlay does not take focus", !ov.getFocusableWindowState());
        long t0 = System.currentTimeMillis();
        while (ov.view().getWidth() == 0 && System.currentTimeMillis() - t0 < 3000) Thread.sleep(30);
        Thread.sleep(800);   // map image loading

        SwingUtilities.invokeAndWait(() -> ov.view().zoomIn());
        Thread.sleep(600);
        var commit = App.class.getDeclaredMethod("commit", GameMap.class, String.class);
        commit.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> {
            try {
                GameMap cur = (GameMap) RouteEditTest.field(app[0], "map");
                commit.invoke(app[0], cur.withMarkers(List.of(new Marker("KEY", 0.3, 0.3, "k", ""))), "t");
            } catch (Exception e) { throw new RuntimeException(e); }
        });
        Check.that("overlayFollowsEdits: marker shown", markerCount(ov.view()) == 1);
        Check.that("overlayFollowsEdits: zoom kept", targetZoom(ov.view()) > 1.01);

        SwingUtilities.invokeAndWait(() -> { ov.opacitySlider().setValue(50); ov.setLocation(200, 300); ov.closeAndSave(); });
        Check.that("settingsSaved: opacity", "0.50".equals(store.setting("overlay.opacity", "")));
        Check.that("settingsSaved: bounds", store.setting("overlay.bounds", "").startsWith("200,300,"));
        SwingUtilities.invokeAndWait(() -> { try { ((JFrame) RouteEditTest.field(app[0], "frame")).dispose(); } catch (Exception ignored) { } });
    }

    @SuppressWarnings("unchecked")
    static int markerCount(MapView v) {
        try { var f = MapView.class.getDeclaredField("markers"); f.setAccessible(true); return ((List<Marker>) f.get(v)).size(); }
        catch (Exception e) { throw new RuntimeException(e); }
    }
}
