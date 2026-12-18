package forthparty;

import javax.swing.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.List;

/** 기존 마커 기능이 루트 추가 후에도 그대로인지 (드래그, 지도 이동, 되돌리기, 삭제, 검색) */
public class MarkerRegressionTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("fp-reg");
        Store store = new Store(dir);
        Game game = new Game("g", "게임", MarkerType.defaults());
        store.saveGame(game);
        Marker m0 = new Marker("KEY", 0.5, 0.5, "관제실", "열쇠는 2층 책상 서랍");
        GameMap map = new GameMap("g", "m", "맵", List.of(m0, new Marker("EXTRACT", 0.2, 0.2, "북서 엘리베이터", "")));
        store.saveMap(map);
        store.setImage(map, new BufferedImage(1000, 1000, BufferedImage.TYPE_INT_RGB));

        Check.that("search hits memo", MapView.hit(m0, game.type("KEY"), "서랍"));
        Check.that("search chosung", MapView.hit(map.markers().get(1), game.type("EXTRACT"), "ㅇㄹㅂㅇㅌ"));

        App[] app = new App[1];
        SwingUtilities.invokeAndWait(() -> { Theme.apply(false, null); app[0] = new App(store); });
        RouteEditTest.call(app[0], "openMaps", Game.class, game);
        RouteEditTest.call(app[0], "openView", GameMap.class, map);
        MapView mv = (MapView) RouteEditTest.field(app[0], "mapView");
        var img = MapView.class.getDeclaredField("img");
        img.setAccessible(true);
        long t0 = System.currentTimeMillis();
        while (img.get(mv) == null && System.currentTimeMillis() - t0 < 10000) Thread.sleep(30);
        SwingUtilities.invokeAndWait(() -> mv.setSize(400, 400));   // 1000px 지도 → 배율 0.4, (0.5,0.5) = 화면 (200,200)

        // 마커 끌기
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

        // 빈 곳 끌기는 지도만 이동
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
