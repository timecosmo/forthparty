package forthparty;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.List;

/** Route drawing and hit-testing (screen coordinate = ratio * 1000) */
public class RouteLayerTest {
    public static void main(String[] args) {
        RouteLayer.Projection p = new RouteLayer.Projection() {
            public double sx(double nx) { return nx * 1000; }
            public double sy(double ny) { return ny * 1000; }
        };
        Check.that("distToSegment perpendicular", RouteLayer.distToSegment(5, 5, 0, 0, 10, 0) == 5);
        Check.that("distToSegment past end", RouteLayer.distToSegment(15, 0, 0, 0, 10, 0) == 5);
        Check.that("distToSegment zero length", RouteLayer.distToSegment(3, 4, 0, 0, 0, 0) == 5);

        Route r = new Route("r", new Color(0xFFB020), List.of(new Waypoint(0.1, 0.1, ""), new Waypoint(0.5, 0.1, "memo")));
        List<Route> one = List.of(r);
        Check.that("hitWaypoint near first", Arrays.equals(RouteLayer.hitWaypoint(one, p, 102, 99, 10), new int[]{0, 0}));
        Check.that("hitWaypoint miss on segment", RouteLayer.hitWaypoint(one, p, 300, 101, 10) == null);
        Check.that("hitSegment on line", Arrays.equals(RouteLayer.hitSegment(one, p, 300, 103, 6), new int[]{0, 0}));
        Check.that("hitSegment far away", RouteLayer.hitSegment(one, p, 300, 300, 6) == null);
        Check.that("hitWaypoint later route wins", RouteLayer.hitWaypoint(List.of(r, r), p, 100, 100, 10)[0] == 1);

        BufferedImage img = new BufferedImage(1000, 300, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        RouteLayer.paint(g, one, p, -1, -1);
        g.dispose();
        Check.that("paint draws the line", (img.getRGB(300, 100) & 0xFFFFFF) != 0);
        Check.that("paint leaves other pixels", (img.getRGB(300, 250) & 0xFFFFFF) == 0);
        Check.done();
    }
}
