package forthparty;

import java.nio.file.Path;

/** The data folder is found through the relative path "data" when run from the project folder */
public class DataDirTest {
    public static void main(String[] args) throws Exception {
        var m = App.class.getDeclaredMethod("defaultDataDir");
        m.setAccessible(true);
        Path p = (Path) m.invoke(null);
        Check.that("data dir is the relative path 'data'", !p.isAbsolute() && p.equals(Path.of("data")));
        Check.that("data dir has the sample game", p.resolve("games/arc_raiders/game.properties").toFile().exists());
        Check.done();
    }
}
