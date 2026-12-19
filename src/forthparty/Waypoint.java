package forthparty;

/** One waypoint of a farming route. Like markers, x and y are ratios (0..1) of the image size */
record Waypoint(double x, double y, String memo) {

    Waypoint moveTo(double nx, double ny) { return new Waypoint(nx, ny, memo); }
    Waypoint withMemo(String m) { return new Waypoint(x, y, m); }

    /** Saved as x|y|memo. The memo is the last field, so it may contain '|' or line breaks */
    String serialize() { return x + "|" + y + "|" + memo; }

    static Waypoint parse(String s) {
        String[] p = s.split("\\|", 3);
        return new Waypoint(Double.parseDouble(p[0]), Double.parseDouble(p[1]), p.length > 2 ? p[2] : "");
    }
}
