package forthparty;

import java.awt.Color;
import java.util.List;

/** 파밍 루트: 이름, 선 색, 순서대로 이어지는 경유지 */
record Route(String name, Color color, List<Waypoint> waypoints) {

    private static final int[] PALETTE = {0xFFB020, 0x34C3FF, 0xFF5C8A, 0x7CDB5A, 0xB07CFF, 0xFFFFFF};

    Route withName(String n) { return new Route(n, color, waypoints); }
    Route withColor(Color c) { return new Route(name, c, waypoints); }
    Route withWaypoints(List<Waypoint> w) { return new Route(name, color, List.copyOf(w)); }

    /** 새 루트에 차례로 쓸 기본 색 */
    static Color nextColor(int index) { return new Color(PALETTE[Math.floorMod(index, PALETTE.length)]); }

    /** 저장 형식(머리줄): 이름|#RRGGBB. 경유지는 따로 저장한다 */
    String serializeHeader() {
        return name.replace('|', '/') + "|" + String.format("#%06X", color.getRGB() & 0xFFFFFF);
    }

    static Route parseHeader(String s) {
        String[] p = s.split("\\|", 2);
        return new Route(p[0], new Color(Integer.decode(p[1]) & 0xFFFFFF), List.of());
    }
}
