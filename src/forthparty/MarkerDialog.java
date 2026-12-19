package forthparty;

import javax.swing.*;
import java.awt.*;
import java.util.List;
import java.util.Optional;

/** Add / edit marker dialog: type, name, memo */
final class MarkerDialog {
    private MarkerDialog() {}

    static Optional<Marker> show(Component parent, String title, Marker m, List<MarkerType> types, MarkerType current) {
        JComboBox<MarkerType> type = new JComboBox<>(types.toArray(MarkerType[]::new));
        type.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                super.getListCellRendererComponent(l, v, i, s, f);
                if (v instanceof MarkerType t) setIcon(new MapView.TypeIcon(t));
                return this;
            }
        });
        // If the marker uses a type that was removed from the list, keep that type selectable
        if (!types.contains(current)) type.addItem(current);
        type.setSelectedItem(current);

        JTextField name = new JTextField(m.label(), 24);
        JTextArea memo = new JTextArea(m.memo(), 6, 24);
        memo.setLineWrap(true);
        memo.setWrapStyleWord(true);

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 4, 4, 4);
        c.anchor = GridBagConstraints.NORTHWEST;
        c.gridx = 0; c.gridy = 0; form.add(new JLabel("Type"), c);
        c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; form.add(type, c);
        c.gridx = 0; c.gridy = 1; c.fill = GridBagConstraints.NONE; c.weightx = 0; form.add(new JLabel("Name"), c);
        c.gridx = 1; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1; form.add(name, c);
        c.gridx = 0; c.gridy = 2; c.fill = GridBagConstraints.NONE; c.weightx = 0; form.add(new JLabel("Memo"), c);
        c.gridx = 1; c.fill = GridBagConstraints.BOTH; c.weighty = 1; form.add(new JScrollPane(memo), c);
        c.gridx = 1; c.gridy = 3; c.weighty = 0; c.fill = GridBagConstraints.HORIZONTAL;
        JLabel hint = new JLabel("e.g. The key is in the desk drawer on 2F");
        hint.setFont(hint.getFont().deriveFont(hint.getFont().getSize2D() - 2f));
        hint.setForeground(UIManager.getColor("textInactiveText"));
        form.add(hint, c);

        // Let the user type the name right away when the dialog opens
        SwingUtilities.invokeLater(name::requestFocusInWindow);
        int r = JOptionPane.showConfirmDialog(parent, form, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return Optional.empty();
        MarkerType t = (MarkerType) type.getSelectedItem();
        return Optional.of(m.withContent(t.id(), name.getText().trim(), memo.getText().strip()));
    }
}
