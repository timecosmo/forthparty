package forthparty;

import java.util.List;

/** One game and the marker types used in it */
record Game(String id, String name, List<MarkerType> types) {
    Game withName(String n) { return new Game(id, n, types); }
    Game withTypes(List<MarkerType> t) { return new Game(id, name, List.copyOf(t)); }

    /** Find a type by id. A type removed from the list shows as a gray 'Unknown type' */
    MarkerType type(String typeId) {
        for (MarkerType t : types) if (t.id().equals(typeId)) return t;
        return MarkerType.unknown(typeId);
    }

    @Override public String toString() { return name; }
}
