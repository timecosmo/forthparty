package forthparty;

import java.util.List;

/** 게임 안의 맵 하나 + 내가 찍은 마커들 + 파밍 루트들 */
record GameMap(String gameId, String id, String name, List<Marker> markers, List<Route> routes) {
    /** 루트 없이 만드는 경우 (예전 코드·새 맵) */
    GameMap(String gameId, String id, String name, List<Marker> markers) { this(gameId, id, name, markers, List.of()); }

    GameMap withName(String n) { return new GameMap(gameId, id, n, markers, routes); }
    GameMap withMarkers(List<Marker> m) { return new GameMap(gameId, id, name, List.copyOf(m), routes); }
    GameMap withRoutes(List<Route> r) { return new GameMap(gameId, id, name, markers, List.copyOf(r)); }
    @Override public String toString() { return name; }
}
