package ui;

import com.formdev.flatlaf.FlatLightLaf;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public final class MainApp {
    
    private MainApp() {
    }
    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                System.setProperty("flatlaf.useNativeLibrary", "false");
                UIManager.setLookAndFeel(new FlatLightLaf());

            } catch (Exception ex) {
                System.err.println("Failed to initialize FlatLaf: " + ex.getMessage());
            }
            SearchFrame frame = new SearchFrame();
            frame.setVisible(true);
        });
    }
}