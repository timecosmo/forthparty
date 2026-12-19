package forthparty;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A small translucent map shown in a corner above the game (overlay).
 * It is a separate window that never touches the game process. Always on top, and clicking it does not take focus from the game.
 * View only: wheel zoom, drag to pan and hover memos. Editing is done in the main window.
 * On mouse hover a top bar (lock position, opacity, close) and a resize grip in the bottom-right corner appear.
 */
final class OverlayWindow extends JWindow {
    static final Dimension DEFAULT_SIZE = new Dimension(360, 240);
    private static final Dimension MIN_SIZE = new Dimension(200, 140);
    private static final int BAR_H = 26, GRIP = 14, MARGIN = 24;

    private final Store store;
    private final MapView view = new MapView();
    private final JPanel bar = new JPanel(new BorderLayout(6, 0));
    private final JLabel title = new JLabel();
    private final JToggleButton lock = new JToggleButton("Lock");
    private final JSlider opacity = new JSlider(30, 100, 75);
    private final JComponent grip = new Grip();
    private final Timer hoverCheck;
    private Runnable onClose = () -> {};
    private String gameId, mapId;
    private BufferedImage image;
    private Point dragOffset;
    private boolean saved;

    OverlayWindow(Store store) {
        this.store = store;
        setAlwaysOnTop(true);
        setFocusableWindowState(false);   // clicking the overlay keeps keyboard focus on the game window

        view.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        view.setReadOnly(true);

        // Top bar: map name, lock, opacity, close
        title.setForeground(Color.WHITE);
        title.setFont(title.getFont().deriveFont(Font.BOLD, 12f));
        JLabel percent = new JLabel();
        percent.setForeground(new Color(0xC9CDD3));
        opacity.setOpaque(false);
        opacity.setFocusable(false);
        opacity.setPreferredSize(new Dimension(80, 18));
        opacity.addChangeListener(e -> { percent.setText(opacity.getValue() + "%"); applyOpacity(); });
        lock.setFocusable(false);
        lock.setMargin(new Insets(0, 6, 0, 6));
        lock.setToolTipText("When on, the overlay cannot be moved or resized by accident");
        lock.addActionListener(e -> grip.setVisible(!lock.isSelected()));
        JButton close = new JButton("X");
        close.setFocusable(false);
        close.setMargin(new Insets(0, 6, 0, 6));
        close.setToolTipText("Close overlay");
        close.addActionListener(e -> closeAndSave());
        // Use Nimbus' small control size so the controls fit the thin bar
        for (JComponent c : new JComponent[]{lock, close, opacity, percent, title}) {
            c.putClientProperty("JComponent.sizeVariant", "mini");
            c.updateUI();   // the size variant is applied when the UI delegate is recreated
        }
        title.setForeground(Color.WHITE);
        percent.setForeground(new Color(0xC9CDD3));
        for (AbstractButton btn : new AbstractButton[]{lock, close}) {
            btn.setMargin(new Insets(0, 6, 0, 6));
            Dimension d = btn.getPreferredSize();
            btn.setPreferredSize(new Dimension(d.width, BAR_H - 6));   // fit the bar height
        }
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 3));
        right.setOpaque(false);
        right.add(lock);
        right.add(opacity);
        right.add(percent);
        right.add(close);
        bar.setBackground(new Color(20, 21, 24));
        bar.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 2));
        bar.add(title, BorderLayout.CENTER);
        bar.add(right, BorderLayout.EAST);

        // Drag the bar to move, drag the grip to resize (neither works while locked)
        MouseAdapter move = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { dragOffset = lock.isSelected() ? null : e.getPoint(); }
            @Override public void mouseDragged(MouseEvent e) {
                if (dragOffset == null) return;
                Point p = e.getLocationOnScreen();
                setLocation(p.x - dragOffset.x, p.y - dragOffset.y);
            }
            @Override public void mouseReleased(MouseEvent e) { dragOffset = null; }
        };
        bar.addMouseListener(move);
        bar.addMouseMotionListener(move);
        MouseAdapter resize = new MouseAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                if (lock.isSelected()) return;
                Point p = e.getLocationOnScreen();
                setSize(Math.max(MIN_SIZE.width, p.x - getX() + GRIP / 2), Math.max(MIN_SIZE.height, p.y - getY() + GRIP / 2));
                validate();
            }
        };
        grip.addMouseListener(resize);
        grip.addMouseMotionListener(resize);

        JLayeredPane layers = new JLayeredPane() {
            @Override public void doLayout() {
                view.setBounds(0, 0, getWidth(), getHeight());
                bar.setBounds(0, 0, getWidth(), BAR_H);
                grip.setBounds(getWidth() - GRIP, getHeight() - GRIP, GRIP, GRIP);
            }
        };
        layers.add(view, JLayeredPane.DEFAULT_LAYER);
        layers.add(bar, JLayeredPane.PALETTE_LAYER);
        layers.add(grip, JLayeredPane.PALETTE_LAYER);
        setContentPane(layers);
        bar.setVisible(false);
        grip.setVisible(false);

        // Restore saved position, size, opacity and lock
        setBounds(fitOnScreen(parseBounds(store.setting("overlay.bounds", "")), screens(), DEFAULT_SIZE));
        try { opacity.setValue((int) Math.round(Double.parseDouble(store.setting("overlay.opacity", "0.75")) * 100)); }
        catch (NumberFormatException e) { opacity.setValue(75); }
        percent.setText(opacity.getValue() + "%");
        lock.setSelected(Boolean.parseBoolean(store.setting("overlay.locked", "false")));
        applyOpacity();

        // Show the bar and grip only while the mouse is inside (the window never gets focus, so poll the pointer)
        hoverCheck = new Timer(150, e -> {
            PointerInfo pi = MouseInfo.getPointerInfo();
            boolean inside = dragOffset != null || (pi != null && isShowing() && getBounds().contains(pi.getLocation()));
            if (bar.isVisible() != inside) { bar.setVisible(inside); grip.setVisible(inside && !lock.isSelected()); repaint(); }
        });
        hoverCheck.start();
    }

    void setOnClose(Runnable r) { onClose = r; }

    /** Refit the view for another map or a new image; for the same map only update the data */
    void showMap(Game game, GameMap map, BufferedImage img) {
        boolean sameMap = map.id().equals(mapId) && map.gameId().equals(gameId);
        gameId = map.gameId();
        mapId = map.id();
        title.setText(map.name());
        view.setTypes(game.types(), game::type);
        if (!sameMap || img != image) {
            image = img;
            view.setContent(img, map.markers(), true, "No map image");
        } else {
            view.setMarkers(map.markers());
        }
        view.setRoutes(map.routes());
    }

    /** Update markers, routes and types only. Zoom and position stay */
    void updateData(Game game, GameMap map) {
        view.setTypes(game.types(), game::type);
        view.setMarkers(map.markers());
        view.setRoutes(map.routes());
    }

    boolean shows(GameMap map) { return map != null && map.id().equals(mapId) && map.gameId().equals(gameId); }
    String mapId() { return mapId; }
    MapView view() { return view; }
    JSlider opacitySlider() { return opacity; }

    /** Save position, size, opacity and lock, then close */
    void closeAndSave() {
        if (saved) return;
        saved = true;
        hoverCheck.stop();
        try {
            store.putSetting("overlay.bounds", getX() + "," + getY() + "," + getWidth() + "," + getHeight());
            store.putSetting("overlay.opacity", String.format(Locale.ROOT, "%.2f", opacity.getValue() / 100.0));
            store.putSetting("overlay.locked", String.valueOf(lock.isSelected()));
        } catch (Exception ignored) { /* close even if the settings cannot be saved */ }
        dispose();
        onClose.run();
    }

    /**
     * If the saved bounds are more than half off the screen (e.g. a monitor was unplugged), use the default top-right position.
     */
    static Rectangle fitOnScreen(Rectangle saved, Rectangle screen, Dimension def) {
        return fitOnScreen(saved, List.of(screen), def);
    }

    /**
     * With several monitors: keep the saved bounds if at least half of them is visible on any monitor,
     * otherwise use the top-right corner of the first (primary) monitor.
     */
    static Rectangle fitOnScreen(Rectangle saved, List<Rectangle> screens, Dimension def) {
        Rectangle primary = screens.get(0);
        Rectangle home = new Rectangle(primary.x + primary.width - def.width - MARGIN, primary.y + MARGIN, def.width, def.height);
        if (saved == null || saved.width <= 0 || saved.height <= 0) return home;
        for (Rectangle screen : screens) {
            Rectangle visible = saved.intersection(screen);
            double visibleArea = visible.isEmpty() ? 0 : (double) visible.width * visible.height;
            if (visibleArea >= 0.5 * saved.width * saved.height) return saved;
        }
        return home;
    }

    /** Areas of the connected monitors. The first is the primary monitor's work area (without the taskbar) */
    private static List<Rectangle> screens() {
        GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
        List<Rectangle> out = new ArrayList<>();
        out.add(ge.getMaximumWindowBounds());
        for (GraphicsDevice d : ge.getScreenDevices()) out.add(d.getDefaultConfiguration().getBounds());
        return out;
    }

    private static Rectangle parseBounds(String s) {
        String[] p = s.split(",");
        if (p.length != 4) return null;
        try { return new Rectangle(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()), Integer.parseInt(p[3].trim())); }
        catch (NumberFormatException e) { return null; }
    }

    /** Apply opacity only where translucent windows are supported (otherwise the overlay is opaque) */
    private void applyOpacity() {
        GraphicsDevice gd = getGraphicsConfiguration().getDevice();
        if (gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) setOpacity(opacity.getValue() / 100f);
    }

    /** Resize grip in the bottom-right corner (three diagonal lines) */
    private static final class Grip extends JComponent {
        Grip() { setCursor(Cursor.getPredefinedCursor(Cursor.SE_RESIZE_CURSOR)); }
        @Override protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(255, 255, 255, 200));
            for (int i = 4; i <= 12; i += 4) g.drawLine(GRIP - i, GRIP - 2, GRIP - 2, GRIP - i);
            g.dispose();
        }
    }
}
