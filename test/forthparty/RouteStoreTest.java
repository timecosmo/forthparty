package forthparty;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;

/** Saving, loading and sharing farming routes */
public class RouteStoreTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("fp-route");
        Store store = new Store(dir);
        Game game = new Game("g1", "Game", MarkerType.defaults());
        store.saveGame(game);
        Path mapsDir = dir.resolve("games/g1/maps");

        // An old map file without routes
        Files.writeString(mapsDir.resolve("old.properties"),
                "name=Old\nmarker.0=EXTRACT|0.1|0.2|a|\n", StandardCharsets.UTF_8);
        GameMap old = find(store, game, "old");
        Check.that("oldFileLoads: no routes", old.routes().isEmpty());
        Check.that("oldFileLoads: marker kept", old.markers().size() == 1);

        // Save and read back (the memo has Hangul, a line break and '|')
        Route r1 = new Route("East route", new Color(0x34C3FF), List.of(
                new Waypoint(0.1, 0.2, ""), new Waypoint(0.3, 0.4, "\uC5F4\uC1E0\n2F | careful"), new Waypoint(0.5, 0.6, "end")));
        Route r2 = new Route("Short route", new Color(0xFFB020), List.of(new Waypoint(0.7, 0.7, ""), new Waypoint(0.8, 0.9, "")));
        GameMap m = new GameMap("g1", "m1", "Map", List.of(new Marker("EXTRACT", 0.5, 0.5, "x", "")), List.of(r1, r2));
        store.saveMap(m);
        GameMap back = find(store, game, "m1");
        Check.that("roundTrip: routes equal", back.routes().equals(m.routes()));
        Check.that("roundTrip: markers equal", back.markers().equals(m.markers()));

        // Routes with fewer than 2 waypoints are dropped
        Files.writeString(mapsDir.resolve("short.properties"),
                "name=Short\nroute.0=Single|#FFFFFF\nroute.0.wp.0=0.5|0.5|\n", StandardCharsets.UTF_8);
        Check.that("dropsShortRoutes", find(store, game, "short").routes().isEmpty());

        // '|' in a name becomes '/'
        store.saveMap(m.withRoutes(List.of(r2.withName("A|B"))));
        Check.that("nameWithPipe", find(store, game, "m1").routes().get(0).name().equals("A/B"));

        // Import into another game through a share file
        store.saveMap(m);
        Game other = new Game("g2", "Other game", MarkerType.defaults());
        store.saveGame(other);
        Path share = dir.resolve("share.fpmap");
        store.exportMap(game, m, share);
        GameMap imported = store.importMap(other, share);
        Check.that("exportImportKeepsRoutes: count", imported.routes().size() == 2);
        Check.that("exportImportKeepsRoutes: memo", imported.routes().get(0).waypoints().get(1).memo().equals("\uC5F4\uC1E0\n2F | careful"));
        Check.that("exportImportKeepsRoutes: equal", imported.routes().equals(m.routes()));

        // withMarkers keeps the routes
        Check.that("withMarkersKeepsRoutes", m.withMarkers(List.of()).routes().equals(m.routes()));
        Check.done();
    }

    private static GameMap find(Store store, Game game, String id) throws Exception {
        return store.listMaps(game).stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }
}
