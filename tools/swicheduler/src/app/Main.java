package app;

import app.ui.MainFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

public final class Main {

    private Main() {}

    public static void main(String[] args) {
        // OS標準の見た目にする(失敗してもデフォルトの見た目で続行)
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception e) {
            e.printStackTrace();
            return;
        }
        // Swing の UI は必ず EDT (Event Dispatch Thread) 上で作る
        SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
