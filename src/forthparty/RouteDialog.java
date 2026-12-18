package forthparty;

import javax.swing.*;
import java.awt.*;
import java.util.Optional;

/** 파밍 루트 이름·선 색 정하기 창 (경유지는 그대로 둔다) */
final class RouteDialog {
    private RouteDialog() {}

    static Optional<Route> show(Component parent, String title, Route route) {
        JTextField name = new JTextField(route.name(), 20);
        Color[] color = {route.color()};
        JButton colorBtn = new JButton("선 색 바꾸기…", swatch(color[0]));
        colorBtn.addActionListener(e -> {
            Color picked = JColorChooser.showDialog(colorBtn, "선 색", color[0]);
            if (picked != null) { color[0] = picked; colorBtn.setIcon(swatch(picked)); }
        });

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0; c.gridy = 0; form.add(new JLabel("이름"), c);
        c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; form.add(name, c);
        c.gridx = 0; c.gridy = 1; c.fill = GridBagConstraints.NONE; c.weightx = 0; form.add(new JLabel("선 색"), c);
        c.gridx = 1; form.add(colorBtn, c);
        c.gridx = 1; c.gridy = 2;
        form.add(new JLabel("경유지 " + route.waypoints().size() + "개"), c);

        SwingUtilities.invokeLater(() -> { name.requestFocusInWindow(); name.selectAll(); });
        int r = JOptionPane.showConfirmDialog(parent, form, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return Optional.empty();
        String n = name.getText().trim();
        return Optional.of(route.withName(n.isEmpty() ? "이름 없는 루트" : n).withColor(color[0]));
    }

    private static Icon swatch(Color c) {
        return new Icon() {
            public void paintIcon(Component comp, Graphics g, int x, int y) {
                g.setColor(c);
                g.fillRoundRect(x, y + 2, 28, 10, 6, 6);
                g.setColor(Color.DARK_GRAY);
                g.drawRoundRect(x, y + 2, 28, 10, 6, 6);
            }
            public int getIconWidth() { return 30; }
            public int getIconHeight() { return 14; }
        };
    }
}
