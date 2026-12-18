package forthparty;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;

/** 파밍 루트 저장·불러오기·공유 테스트 */
public class RouteStoreTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("fp-route");
        Store store = new Store(dir);
        Game game = new Game("g1", "게임", MarkerType.defaults());
        store.saveGame(game);
        Path mapsDir = dir.resolve("games/g1/maps");

        // 루트가 없는 예전 맵 파일
        Files.writeString(mapsDir.resolve("old.properties"),
                "name=Old\nmarker.0=EXTRACT|0.1|0.2|a|\n", StandardCharsets.UTF_8);
        GameMap old = find(store, game, "old");
        Check.that("oldFileLoads: no routes", old.routes().isEmpty());
        Check.that("oldFileLoads: marker kept", old.markers().size() == 1);

        // 저장 후 다시 읽기
        Route r1 = new Route("동쪽 루트", new Color(0x34C3FF), List.of(
                new Waypoint(0.1, 0.2, ""), new Waypoint(0.3, 0.4, "열쇠\n2층 | 조심"), new Waypoint(0.5, 0.6, "끝")));
        Route r2 = new Route("짧은 루트", new Color(0xFFB020), List.of(new Waypoint(0.7, 0.7, ""), new Waypoint(0.8, 0.9, "")));
        GameMap m = new GameMap("g1", "m1", "맵", List.of(new Marker("EXTRACT", 0.5, 0.5, "x", "")), List.of(r1, r2));
        store.saveMap(m);
        GameMap back = find(store, game, "m1");
        Check.that("roundTrip: routes equal", back.routes().equals(m.routes()));
        Check.that("roundTrip: markers equal", back.markers().equals(m.markers()));

        // 경유지 2개 미만인 루트는 버림
        Files.writeString(mapsDir.resolve("short.properties"),
                "name=Short\nroute.0=단일|#FFFFFF\nroute.0.wp.0=0.5|0.5|\n", StandardCharsets.UTF_8);
        Check.that("dropsShortRoutes", find(store, game, "short").routes().isEmpty());

        // 이름의 | 는 / 로
        store.saveMap(m.withRoutes(List.of(r2.withName("A|B"))));
        Check.that("nameWithPipe", find(store, game, "m1").routes().get(0).name().equals("A/B"));

        // 공유 파일로 다른 게임에 가져오기
        store.saveMap(m);
        Game other = new Game("g2", "다른 게임", MarkerType.defaults());
        store.saveGame(other);
        Path share = dir.resolve("share.fpmap");
        store.exportMap(game, m, share);
        GameMap imported = store.importMap(other, share);
        Check.that("exportImportKeepsRoutes: count", imported.routes().size() == 2);
        Check.that("exportImportKeepsRoutes: memo", imported.routes().get(0).waypoints().get(1).memo().equals("열쇠\n2층 | 조심"));
        Check.that("exportImportKeepsRoutes: equal", imported.routes().equals(m.routes()));

        // withMarkers 는 루트를 유지
        Check.that("withMarkersKeepsRoutes", m.withMarkers(List.of()).routes().equals(m.routes()));
        Check.done();
    }

    private static GameMap find(Store store, Game game, String id) throws Exception {
        return store.listMaps(game).stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }
}
