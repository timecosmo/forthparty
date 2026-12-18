package forthparty;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 게임 위 구석에 띄우는 작은 반투명 지도 (오버레이).
 * 게임 프로그램에는 전혀 관여하지 않는 별도의 창이다. 항상 위에 있고, 눌러도 게임에서 포커스를 뺏지 않는다.
 * 보기 전용: 휠 확대·드래그 이동·마우스 오버 메모만 되고, 편집은 메인 창에서 한다.
 * 마우스를 올리면 위쪽에 막대(위치 고정, 투명도, 닫기)와 오른쪽 아래 크기 조절 손잡이가 나타난다.
 */
final class OverlayWindow extends JWindow {
    static final Dimension DEFAULT_SIZE = new Dimension(360, 240);
    private static final Dimension MIN_SIZE = new Dimension(200, 140);
    private static final int BAR_H = 26, GRIP = 14, MARGIN = 24;

    private final Store store;
    private final MapView view = new MapView();
    private final JPanel bar = new JPanel(new BorderLayout(6, 0));
    private final JLabel title = new JLabel();
    private final JToggleButton lock = new JToggleButton("고정");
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
        setFocusableWindowState(false);   // 오버레이를 눌러도 게임 창의 포커스(키 입력)를 그대로 둔다

        view.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        view.setReadOnly(true);

        // 위쪽 막대: 맵 이름 · 고정 · 투명도 · 닫기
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
        lock.setToolTipText("켜면 실수로 끌어서 옮기거나 크기를 바꾸지 않습니다");
        lock.addActionListener(e -> grip.setVisible(!lock.isSelected()));
        JButton close = new JButton("×");
        close.setFocusable(false);
        close.setMargin(new Insets(0, 6, 0, 6));
        close.setToolTipText("오버레이 닫기");
        close.addActionListener(e -> closeAndSave());
        // 좁은 막대에 맞게 Nimbus의 작은 크기 버튼을 쓴다
        for (JComponent c : new JComponent[]{lock, close, opacity, percent, title}) {
            c.putClientProperty("JComponent.sizeVariant", "mini");
            c.updateUI();   // 크기 변경은 화면 부품을 다시 만들 때 적용된다
        }
        title.setForeground(Color.WHITE);
        percent.setForeground(new Color(0xC9CDD3));
        for (AbstractButton btn : new AbstractButton[]{lock, close}) {
            btn.setMargin(new Insets(0, 6, 0, 6));
            Dimension d = btn.getPreferredSize();
            btn.setPreferredSize(new Dimension(d.width, BAR_H - 6));   // 막대 높이에 맞춤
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

        // 막대를 끌면 창 이동, 손잡이를 끌면 크기 조절 (고정 상태면 둘 다 안 됨)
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

        // 저장된 위치·크기·투명도·고정 불러오기
        setBounds(fitOnScreen(parseBounds(store.setting("overlay.bounds", "")), screens(), DEFAULT_SIZE));
        try { opacity.setValue((int) Math.round(Double.parseDouble(store.setting("overlay.opacity", "0.75")) * 100)); }
        catch (NumberFormatException e) { opacity.setValue(75); }
        percent.setText(opacity.getValue() + "%");
        lock.setSelected(Boolean.parseBoolean(store.setting("overlay.locked", "false")));
        applyOpacity();

        // 마우스가 창 안에 있을 때만 막대와 손잡이를 보인다 (포커스를 받지 않는 창이라 위치를 직접 확인)
        hoverCheck = new Timer(150, e -> {
            PointerInfo pi = MouseInfo.getPointerInfo();
            boolean inside = dragOffset != null || (pi != null && isShowing() && getBounds().contains(pi.getLocation()));
            if (bar.isVisible() != inside) { bar.setVisible(inside); grip.setVisible(inside && !lock.isSelected()); repaint(); }
        });
        hoverCheck.start();
    }

    void setOnClose(Runnable r) { onClose = r; }

    /** 다른 맵이거나 지도 이미지가 바뀌면 화면을 새로 맞추고, 같은 지도면 데이터만 바꾼다 */
    void showMap(Game game, GameMap map, BufferedImage img) {
        boolean sameMap = map.id().equals(mapId) && map.gameId().equals(gameId);
        gameId = map.gameId();
        mapId = map.id();
        title.setText(map.name());
        view.setTypes(game.types(), game::type);
        if (!sameMap || img != image) {
            image = img;
            view.setContent(img, map.markers(), true, "지도 이미지가 없습니다");
        } else {
            view.setMarkers(map.markers());
        }
        view.setRoutes(map.routes());
    }

    /** 마커·루트·종류만 바꾼다. 확대·위치는 그대로 */
    void updateData(Game game, GameMap map) {
        view.setTypes(game.types(), game::type);
        view.setMarkers(map.markers());
        view.setRoutes(map.routes());
    }

    boolean shows(GameMap map) { return map != null && map.id().equals(mapId) && map.gameId().equals(gameId); }
    String mapId() { return mapId; }
    MapView view() { return view; }
    JSlider opacitySlider() { return opacity; }

    /** 위치·크기·투명도·고정을 저장하고 닫는다 */
    void closeAndSave() {
        if (saved) return;
        saved = true;
        hoverCheck.stop();
        try {
            store.putSetting("overlay.bounds", getX() + "," + getY() + "," + getWidth() + "," + getHeight());
            store.putSetting("overlay.opacity", String.format(Locale.ROOT, "%.2f", opacity.getValue() / 100.0));
            store.putSetting("overlay.locked", String.valueOf(lock.isSelected()));
        } catch (Exception ignored) { /* 설정을 못 저장해도 닫기는 한다 */ }
        dispose();
        onClose.run();
    }

    /**
     * 저장된 위치가 지금 화면에서 절반 넘게 벗어나 있으면(모니터를 뺀 경우 등) 기본 위치(오른쪽 위)로.
     */
    static Rectangle fitOnScreen(Rectangle saved, Rectangle screen, Dimension def) {
        return fitOnScreen(saved, List.of(screen), def);
    }

    /**
     * 모니터가 여러 대일 때: 어느 한 모니터에라도 절반 넘게 보이면 그 자리 그대로,
     * 아니면 첫 번째(주) 모니터의 오른쪽 위.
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

    /** 연결된 모니터들의 영역. 첫 번째는 주 모니터의 작업 영역(작업 표시줄 제외) */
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

    /** 반투명을 지원하는 환경에서만 투명도를 적용 (지원 안 하면 불투명으로 보임) */
    private void applyOpacity() {
        GraphicsDevice gd = getGraphicsConfiguration().getDevice();
        if (gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT)) setOpacity(opacity.getValue() / 100f);
    }

    /** 오른쪽 아래 크기 조절 손잡이 (빗금 세 줄) */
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
