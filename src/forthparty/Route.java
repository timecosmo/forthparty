package forthparty;

import java.awt.Color;
import java.util.List;

/** A farming route: name, line color and waypoints in order */
record Route(String name, Color color, List<Waypoint> waypoints) {

    private static final int[] PALETTE = {0xFFB020, 0x34C3FF, 0xFF5C8A, 0x7CDB5A, 0xB07CFF, 0xFFFFFF};

    Route withName(String n) { return new Route(n, color, waypoints); }
    Route withColor(Color c) { return new Route(name, c, waypoints); }
    Route withWaypoints(List<Waypoint> w) { return new Route(name, color, List.copyOf(w)); }

    /** Default color for the n-th new route */
    static Color nextColor(int index) { return new Color(PALETTE[Math.floorMod(index, PALETTE.length)]); }

    /** Header saved as name|#RRGGBB. Waypoints are saved separately */
    String serializeHeader() {
        return name.replace('|', '/') + "|" + String.format("#%06X", color.getRGB() & 0xFFFFFF);
    }

    static Route parseHeader(String s) {
        String[] p = s.split("\\|", 2);
        return new Route(p[0], new Color(Integer.decode(p[1]) & 0xFFFFFF), List.of());
    }
}
