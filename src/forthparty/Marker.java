package forthparty;

/**
 * A point on the map image. x and y are ratios (0..1) of the image size, so positions survive a change of image resolution.
 * typeId refers to the id of one of the game's marker types (MarkerType).
 */
public record Marker(String typeId, double x, double y, String label, String memo) {

    Marker moveTo(double nx, double ny) { return new Marker(typeId, nx, ny, label, memo); }
    Marker withContent(String type, String l, String m) { return new Marker(type, x, y, l, m); }

    /** Saved as type|x|y|label|memo. The memo is the last field, so it may contain '|' or line breaks (line breaks are handled by Properties) */
    public String serialize() {
        return typeId + "|" + x + "|" + y + "|" + label.replace('|', '/') + "|" + memo;
    }

    /** The old format (type|x|y|label) still loads */
    public static Marker parse(String s) {
        String[] p = s.split("\\|", 5);
        return new Marker(p[0], Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                p.length > 3 ? p[3] : "", p.length > 4 ? p[4] : "");
    }
}
