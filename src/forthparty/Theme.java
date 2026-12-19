package forthparty;

import javax.swing.*;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Light theme / dark theme.
 * Built only by changing the base colors of Nimbus, which ships with Java (no external library).
 * Looks the same on Windows, macOS and Linux.
 */
final class Theme {
    private Theme() {}

    private static boolean dark;

    private static final Map<String, Color> LIGHT = new LinkedHashMap<>();
    private static final Map<String, Color> DARK = new LinkedHashMap<>();
    static {
        // Nimbus defaults
        LIGHT.put("control", new Color(214, 217, 223));
        LIGHT.put("info", new Color(242, 242, 189));
        LIGHT.put("nimbusBase", new Color(51, 98, 140));
        LIGHT.put("nimbusBlueGrey", new Color(169, 176, 190));
        LIGHT.put("nimbusDisabledText", new Color(142, 143, 145));
        LIGHT.put("nimbusFocus", new Color(115, 164, 209));
        LIGHT.put("nimbusLightBackground", new Color(255, 255, 255));
        LIGHT.put("nimbusSelectedText", new Color(255, 255, 255));
        LIGHT.put("nimbusSelectionBackground", new Color(57, 105, 138));
        LIGHT.put("text", new Color(0, 0, 0));
        LIGHT.put("textInactiveText", new Color(110, 112, 118));
        // Dark colors that sit well next to a game
        DARK.put("control", new Color(43, 45, 49));
        DARK.put("info", new Color(43, 45, 49));
        DARK.put("nimbusBase", new Color(30, 34, 40));
        DARK.put("nimbusBlueGrey", new Color(70, 74, 82));
        DARK.put("nimbusDisabledText", new Color(120, 122, 128));
        DARK.put("nimbusFocus", new Color(88, 140, 200));
        DARK.put("nimbusLightBackground", new Color(30, 31, 34));
        DARK.put("nimbusSelectedText", new Color(255, 255, 255));
        DARK.put("nimbusSelectionBackground", new Color(53, 96, 160));
        DARK.put("text", new Color(228, 230, 234));
        DARK.put("textInactiveText", new Color(150, 154, 162));
    }

    static boolean isDark() { return dark; }

    /** Apply a theme. If root is given, already built screens are repainted with the new colors */
    static void apply(boolean darkMode, Component root) {
        dark = darkMode;
        (darkMode ? DARK : LIGHT).forEach(UIManager::put);
        try {
            UIManager.setLookAndFeel(new NimbusLookAndFeel());
        } catch (UnsupportedLookAndFeelException e) {
            return; // without Nimbus keep the default look
        }
        UIManager.getLookAndFeelDefaults().put("defaultFont", new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        // Dialog button labels
        UIManager.put("OptionPane.okButtonText", "OK");
        UIManager.put("OptionPane.cancelButtonText", "Cancel");
        UIManager.put("OptionPane.yesButtonText", "Yes");
        UIManager.put("OptionPane.noButtonText", "No");
        if (root != null) {
            SwingUtilities.updateComponentTreeUI(root);
            root.repaint();
        }
    }
}
