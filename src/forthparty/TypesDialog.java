package forthparty;

import javax.swing.*;
import javax.swing.table.*;
import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;

/**
 * Per-game marker type editor.
 * Add, delete and reorder types; change name, color and shape; import types from another game; reset to defaults.
 */
final class TypesDialog {
    private TypesDialog() {}

    /**
     * @param usage type id -> number of markers using that type (for the delete warning)
     * @return the new type list if OK was pressed
     */
    static Optional<List<MarkerType>> edit(Component parent, Game game, List<Game> others, Map<String, Integer> usage, Store store) {
        List<MarkerType> rows = new ArrayList<>(game.types());
        String[] cols = {"Shape", "Name", "Color", "Choose shape", "In use"};
        AbstractTableModel model = new AbstractTableModel() {
            public int getRowCount() { return rows.size(); }
            public int getColumnCount() { return cols.length; }
            @Override public String getColumnName(int c) { return cols[c]; }
            public Object getValueAt(int r, int c) {
                MarkerType t = rows.get(r);
                return switch (c) {
                    case 0 -> t;
                    case 1 -> t.label();
                    case 2 -> t.color();
                    case 3 -> t.form();
                    default -> String.valueOf(usage.getOrDefault(t.id(), 0));
                };
            }
            @Override public boolean isCellEditable(int r, int c) { return c == 1 || c == 3; }
            @Override public void setValueAt(Object v, int r, int c) {
                if (c == 1 && !v.toString().isBlank()) rows.set(r, rows.get(r).withLabel(v.toString().trim()));
                if (c == 3) rows.set(r, rows.get(r).withForm((MarkerType.Form) v));
                fireTableRowsUpdated(r, r);
            }
        };
        JTable table = new JTable(model);
        table.setRowHeight(28);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        // 0: preview icon
        table.getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                super.getTableCellRendererComponent(t, "", s, f, r, c);
                setIcon(new MapView.TypeIcon((MarkerType) v));
                setHorizontalAlignment(CENTER);
                return this;
            }
        });
        // 2: color (click to open the color chooser)
        table.getColumnModel().getColumn(2).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean s, boolean f, int r, int c) {
                Color col = (Color) v;
                super.getTableCellRendererComponent(t, String.format("#%06X  (click to change)", col.getRGB() & 0xFFFFFF), s, f, r, c);
                setIcon(new Icon() {
                    public void paintIcon(Component cc, Graphics g, int x, int y) { g.setColor(col); g.fillRect(x, y, 16, 16); g.setColor(Color.DARK_GRAY); g.drawRect(x, y, 16, 16); }
                    public int getIconWidth() { return 18; }
                    public int getIconHeight() { return 17; }
                });
                return this;
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                int r = table.rowAtPoint(e.getPoint()), c = table.columnAtPoint(e.getPoint());
                if (r < 0 || c != 2) return;
                Color picked = JColorChooser.showDialog(table, "Choose color", rows.get(r).color());
                if (picked != null) { rows.set(r, rows.get(r).withColor(picked)); model.fireTableRowsUpdated(r, r); }
            }
        });
        // 3: shape (combo box)
        JComboBox<MarkerType.Form> forms = new JComboBox<>(MarkerType.Form.values());
        table.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(forms));
        int[] widths = {50, 170, 190, 100, 70};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);

        Runnable stopEditing = () -> { if (table.isEditing()) table.getCellEditor().stopCellEditing(); };

        JButton add = new JButton("Add"), del = new JButton("Delete"), up = new JButton("Up"), down = new JButton("Down");
        JButton fromOther = new JButton("Import from another game..."), reset = new JButton("Reset to defaults");
        add.addActionListener(e -> {
            stopEditing.run();
            String name = JOptionPane.showInputDialog(table, "New type name (e.g. Supply crate)");
            if (name == null || name.isBlank()) return;
            MarkerType.Form[] f = MarkerType.Form.values();
            Color[] palette = {new Color(0x4DC3FF), new Color(0xFF6FB5), new Color(0x9BE15D), new Color(0xFFB347), new Color(0x7FD1C7)};
            rows.add(new MarkerType(store.newId("t_"), name.trim(), palette[rows.size() % palette.length], f[rows.size() % f.length]));
            model.fireTableDataChanged();
            table.setRowSelectionInterval(rows.size() - 1, rows.size() - 1);
        });
        del.addActionListener(e -> {
            stopEditing.run();
            int r = table.getSelectedRow();
            if (r < 0) return;
            if (rows.size() == 1) { JOptionPane.showMessageDialog(table, "There must be at least one type."); return; }
            int used = usage.getOrDefault(rows.get(r).id(), 0);
            if (used > 0 && JOptionPane.showConfirmDialog(table,
                    "" + used + " marker(s) use the type '" + rows.get(r).label() + "'.\nAfter deleting, they will show as a gray 'Unknown type'. Delete?",
                    "Delete type", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            rows.remove(r);
            model.fireTableDataChanged();
        });
        up.addActionListener(e -> move(table, rows, model, -1, stopEditing));
        down.addActionListener(e -> move(table, rows, model, 1, stopEditing));
        fromOther.addActionListener(e -> {
            stopEditing.run();
            if (others.isEmpty()) { JOptionPane.showMessageDialog(table, "There are no other games."); return; }
            Game src = (Game) JOptionPane.showInputDialog(table, "Import marker types from which game?\n(Types that already exist are skipped)",
                    "Import types", JOptionPane.PLAIN_MESSAGE, null, others.toArray(), others.get(0));
            if (src == null) return;
            int n = 0;
            for (MarkerType t : src.types()) {
                boolean exists = rows.stream().anyMatch(x -> x.id().equals(t.id()) || x.label().equals(t.label()));
                if (!exists) { rows.add(t); n++; }
            }
            model.fireTableDataChanged();
            JOptionPane.showMessageDialog(table, "Imported " + n + " type(s).");
        });
        reset.addActionListener(e -> {
            stopEditing.run();
            if (JOptionPane.showConfirmDialog(table, "Reset to the 7 default types?\nMarkers using types you added will show in gray.", "Reset to defaults",
                    JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
            rows.clear();
            rows.addAll(MarkerType.defaults());
            model.fireTableDataChanged();
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        for (JButton b : new JButton[]{add, del, up, down, fromOther, reset}) buttons.add(b);
        JLabel hint = new JLabel("Double-click a name to edit it. Click a color to change it.");
        hint.setForeground(UIManager.getColor("textInactiveText"));

        JPanel panel = new JPanel(new BorderLayout(0, 8));
        panel.add(hint, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(table);
        sp.setPreferredSize(new Dimension(640, 300));
        panel.add(sp, BorderLayout.CENTER);
        panel.add(buttons, BorderLayout.SOUTH);

        int r = JOptionPane.showConfirmDialog(parent, panel, game.name() + " - Marker types", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        stopEditing.run();
        return r == JOptionPane.OK_OPTION ? Optional.of(List.copyOf(rows)) : Optional.empty();
    }

    private static void move(JTable table, List<MarkerType> rows, AbstractTableModel model, int dir, Runnable stopEditing) {
        stopEditing.run();
        int r = table.getSelectedRow(), to = r + dir;
        if (r < 0 || to < 0 || to >= rows.size()) return;
        Collections.swap(rows, r, to);
        model.fireTableDataChanged();
        table.setRowSelectionInterval(to, to);
    }
}
