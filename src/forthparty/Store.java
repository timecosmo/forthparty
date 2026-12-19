package forthparty;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/**
 * Local file storage. No server: the folder layout is the database.
 *
 * data/settings.properties                    program settings (theme, overlay)
 * data/games/<gameId>/game.properties        game name + marker type list
 * data/games/<gameId>/maps/<mapId>.properties  map name + markers + routes
 * data/games/<gameId>/maps/<mapId>.png         map image
 */
final class Store {
    private static final String[] IMAGE_EXTS = {"png", "jpg", "jpeg", "gif"};
    static final String SHARE_EXT = "fpmap";
    private static final String SHARE_FORMAT = "forthparty-map-1";

    private final Path dataDir;
    private final Path gamesDir;

    Store(Path dataDir) throws IOException {
        this.dataDir = dataDir;
        gamesDir = dataDir.resolve("games");
        Files.createDirectories(gamesDir);
    }

    // ------------------------------------------------------------ settings

    String setting(String key, String def) {
        try { return read(dataDir.resolve("settings.properties")).getProperty(key, def); }
        catch (IOException e) { return def; }
    }

    void putSetting(String key, String value) throws IOException {
        Path f = dataDir.resolve("settings.properties");
        Properties p = read(f);
        p.setProperty(key, value);
        write(f, p);
    }

    // ------------------------------------------------------------ games

    List<Game> listGames() throws IOException {
        List<Game> out = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(gamesDir)) {
            for (Path d : dirs.filter(Files::isDirectory).toList()) out.add(loadGame(d.getFileName().toString()));
        }
        out.sort(Comparator.comparing(Game::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    Game loadGame(String id) throws IOException {
        Properties p = read(gamesDir.resolve(id).resolve("game.properties"));
        List<MarkerType> types = new ArrayList<>();
        for (int i = 0; p.containsKey("kind." + i); i++) {
            try { types.add(MarkerType.parse(p.getProperty("kind." + i))); }
            catch (RuntimeException ignored) { /* skip broken lines */ }
        }
        // Games without a type list (made by older versions) use the default types
        return new Game(id, p.getProperty("name", id), types.isEmpty() ? MarkerType.defaults() : List.copyOf(types));
    }

    void saveGame(Game g) throws IOException {
        Path dir = gamesDir.resolve(g.id());
        Files.createDirectories(dir.resolve("maps"));
        Properties p = new Properties();
        p.setProperty("name", g.name());
        for (int i = 0; i < g.types().size(); i++) p.setProperty("kind." + i, g.types().get(i).serialize());
        write(dir.resolve("game.properties"), p);
    }

    void deleteGame(Game g) throws IOException {
        deleteRecursive(gamesDir.resolve(g.id()));
    }

    // ------------------------------------------------------------ maps

    List<GameMap> listMaps(Game g) throws IOException {
        Path dir = mapsDir(g.id());
        Files.createDirectories(dir);
        List<GameMap> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(x -> x.toString().endsWith(".properties")).toList()) {
                String fn = f.getFileName().toString();
                String id = fn.substring(0, fn.length() - ".properties".length());
                Properties p = read(f);
                out.add(new GameMap(g.id(), id, p.getProperty("name", id), readMarkers(p), readRoutes(p)));
            }
        }
        out.sort(Comparator.comparing(GameMap::name, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    void saveMap(GameMap m) throws IOException {
        Properties p = new Properties();
        p.setProperty("name", m.name());
        writeMarkers(p, m.markers());
        writeRoutes(p, m.routes());
        write(mapsDir(m.gameId()).resolve(m.id() + ".properties"), p);
    }

    void deleteMap(GameMap m) throws IOException {
        Files.deleteIfExists(mapsDir(m.gameId()).resolve(m.id() + ".properties"));
        for (String e : IMAGE_EXTS) Files.deleteIfExists(mapsDir(m.gameId()).resolve(m.id() + "." + e));
    }

    Optional<Path> imageFor(GameMap m) {
        for (String ext : IMAGE_EXTS) {
            Path p = mapsDir(m.gameId()).resolve(m.id() + "." + ext);
            if (Files.exists(p)) return Optional.of(p);
        }
        return Optional.empty();
    }

    /** Copy the chosen image into the map folder (replacing the old image) */
    void setImage(GameMap m, Path source) throws IOException {
        String fn = source.getFileName().toString();
        String ext = fn.substring(fn.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        Path target = mapsDir(m.gameId()).resolve(m.id() + "." + ext);
        // The same file that is already this map's image: deleting then copying would lose it, so do nothing
        if (Files.exists(target) && Files.isSameFile(source, target)) return;
        // Copy to a temporary name first, then swap, so the old image survives if copying fails
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.copy(source, tmp, StandardCopyOption.REPLACE_EXISTING);
        replaceImage(m, tmp, target);
    }

    private void replaceImage(GameMap m, Path tmp, Path target) throws IOException {
        for (String e : IMAGE_EXTS) {
            Path old = mapsDir(m.gameId()).resolve(m.id() + "." + e);
            if (!old.equals(target)) Files.deleteIfExists(old);
        }
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Save an image pasted from the clipboard as PNG (replacing the old image) */
    void setImage(GameMap m, java.awt.image.BufferedImage image) throws IOException {
        Path target = mapsDir(m.gameId()).resolve(m.id() + ".png");
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        if (!javax.imageio.ImageIO.write(image, "png", tmp.toFile())) throw new IOException("Could not save the image");
        replaceImage(m, tmp, target);
    }

    static boolean isImageFile(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return Arrays.stream(IMAGE_EXTS).anyMatch(e -> n.endsWith("." + e));
    }

    // ------------------------------------------------------------ sharing (a file instead of a server)

    /** Export one map (name + markers + routes + the marker types it uses + image) as a single .fpmap file */
    void exportMap(Game g, GameMap m, Path out) throws IOException {
        Properties p = new Properties();
        p.setProperty("format", SHARE_FORMAT);
        p.setProperty("name", m.name());
        writeMarkers(p, m.markers());
        writeRoutes(p, m.routes());
        // Include the types this map uses so they look the same in the receiver's game even if it lacks them
        Set<String> used = new LinkedHashSet<>();
        m.markers().forEach(x -> used.add(x.typeId()));
        int i = 0;
        for (String id : used) {
            MarkerType t = g.type(id);
            if (!t.label().equals(MarkerType.unknown(id).label())) p.setProperty("kind." + i++, t.serialize());
        }
        Optional<Path> img = imageFor(m);
        if (img.isPresent()) {
            String fn = img.get().getFileName().toString();
            p.setProperty("imageExt", fn.substring(fn.lastIndexOf('.') + 1));
            p.setProperty("image", Base64.getEncoder().encodeToString(Files.readAllBytes(img.get())));
        }
        write(out, p);
    }

    /**
     * Add a .fpmap file to the game as a new map. " (imported)" is appended if the name already exists.
     * Marker types in the file that this game lacks are added to the game's type list.
     */
    GameMap importMap(Game g, Path in) throws IOException {
        Properties p = read(in);
        if (!SHARE_FORMAT.equals(p.getProperty("format"))) throw new IOException("Not a forthparty map file");
        List<MarkerType> types = new ArrayList<>(g.types());
        boolean added = false;
        for (int i = 0; p.containsKey("kind." + i); i++) {
            try {
                MarkerType t = MarkerType.parse(p.getProperty("kind." + i));
                if (types.stream().noneMatch(x -> x.id().equals(t.id()))) { types.add(t); added = true; }
            } catch (RuntimeException ignored) { }
        }
        if (added) saveGame(g.withTypes(types));

        String name = p.getProperty("name", "Imported map");
        String base = name;
        if (listMaps(g).stream().anyMatch(x -> x.name().equals(base))) name += " (imported)";
        GameMap m = new GameMap(g.id(), newId("m_"), name, readMarkers(p), readRoutes(p));
        saveMap(m);
        String ext = p.getProperty("imageExt", "").toLowerCase(Locale.ROOT);
        if (p.containsKey("image") && Arrays.asList(IMAGE_EXTS).contains(ext)) {
            Files.write(mapsDir(g.id()).resolve(m.id() + "." + ext), Base64.getDecoder().decode(p.getProperty("image")));
        }
        return m;
    }

    String newId(String prefix) {
        return prefix + Long.toString(System.currentTimeMillis(), 36) + Integer.toString((int) (Math.random() * 1296), 36);
    }

    // ------------------------------------------------------------ internals

    private Path mapsDir(String gameId) { return gamesDir.resolve(gameId).resolve("maps"); }

    private static List<Marker> readMarkers(Properties p) {
        List<Marker> markers = new ArrayList<>();
        for (int i = 0; p.containsKey("marker." + i); i++) {
            try { markers.add(Marker.parse(p.getProperty("marker." + i))); }
            catch (RuntimeException ignored) { /* skip broken lines */ }
        }
        return List.copyOf(markers);
    }

    /** route.N = name|color, route.N.wp.M = x|y|memo. Routes with fewer than 2 waypoints or broken lines are dropped */
    private static List<Route> readRoutes(Properties p) {
        List<Route> routes = new ArrayList<>();
        for (int i = 0; p.containsKey("route." + i); i++) {
            try {
                Route r = Route.parseHeader(p.getProperty("route." + i));
                List<Waypoint> wps = new ArrayList<>();
                for (int j = 0; p.containsKey("route." + i + ".wp." + j); j++) wps.add(Waypoint.parse(p.getProperty("route." + i + ".wp." + j)));
                if (wps.size() >= 2) routes.add(r.withWaypoints(wps));
            } catch (RuntimeException ignored) { /* skip broken routes */ }
        }
        return List.copyOf(routes);
    }

    private static void writeRoutes(Properties p, List<Route> routes) {
        for (int i = 0; i < routes.size(); i++) {
            Route r = routes.get(i);
            p.setProperty("route." + i, r.serializeHeader());
            for (int j = 0; j < r.waypoints().size(); j++) p.setProperty("route." + i + ".wp." + j, r.waypoints().get(j).serialize());
        }
    }

    private static void writeMarkers(Properties p, List<Marker> markers) {
        for (int i = 0; i < markers.size(); i++) p.setProperty("marker." + i, markers.get(i).serialize());
    }

    private static Properties read(Path f) throws IOException {
        Properties p = new Properties();
        if (Files.exists(f)) try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) { p.load(r); }
        return p;
    }

    /** Write to a temporary file, then swap, so a crash while saving never corrupts the existing file */
    private static void write(Path f, Properties p) throws IOException {
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) { p.store(w, null); }
        Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static void deleteRecursive(Path p) throws IOException {
        if (!Files.exists(p)) return;
        try (Stream<Path> s = Files.walk(p)) {
            for (Path x : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(x);
        }
    }
}
