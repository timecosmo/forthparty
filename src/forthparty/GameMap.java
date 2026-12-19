package forthparty;

import java.util.List;

/** One map in a game, with the user's markers and farming routes */
record GameMap(String gameId, String id, String name, List<Marker> markers, List<Route> routes) {
    /** Without routes (older code, new maps) */
    GameMap(String gameId, String id, String name, List<Marker> markers) { this(gameId, id, name, markers, List.of()); }

    GameMap withName(String n) { return new GameMap(gameId, id, n, markers, routes); }
    GameMap withMarkers(List<Marker> m) { return new GameMap(gameId, id, name, List.copyOf(m), routes); }
    GameMap withRoutes(List<Route> r) { return new GameMap(gameId, id, name, markers, List.copyOf(r)); }
    @Override public String toString() { return name; }
}
