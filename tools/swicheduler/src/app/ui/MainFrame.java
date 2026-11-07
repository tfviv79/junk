package app.ui;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.prefs.Preferences;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.KeyStroke;

public class MainFrame extends JFrame {

    private static final String APP_NAME = "My Swing App";
    // ウィンドウ位置・サイズの保存先 (JRE標準の java.util.prefs。追加ライブラリ不要)
    private final Preferences prefs = Preferences.userNodeForPackage(MainFrame.class);

    private final CsvPanel csvPanel = new CsvPanel();
    private final GanttPanel ganttPanel = new GanttPanel();
    // 折れ線グラフは CSV タブのテーブルモデルを共有する(CSV を編集すると即座に反映される)
    private final LineChartPanel chartPanel = new LineChartPanel(csvPanel.getTableModel());

    public MainFrame() {
        super(APP_NAME);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE); // 終了確認を自前で制御する
        setJMenuBar(createMenuBar());

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("CSV 編集", csvPanel);
        tabs.addTab("ガントチャート", ganttPanel);
        tabs.addTab("折れ線グラフ (CSV の内容)", chartPanel);
        setContentPane(tabs);

        restoreBounds();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
    }

    private JMenuBar createMenuBar() {
        JMenuBar bar = new JMenuBar();

        JMenu file = new JMenu("ファイル");
        JMenuItem exit = new JMenuItem("終了");
        exit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q,
                getToolkit().getMenuShortcutKeyMaskEx()));
        exit.addActionListener(e -> exit());
        file.add(exit);

        JMenu help = new JMenu("ヘルプ");
        JMenuItem about = new JMenuItem("バージョン情報");
        about.addActionListener(e -> JOptionPane.showMessageDialog(
                this, APP_NAME + "\nJava " + System.getProperty("java.version"),
                "バージョン情報", JOptionPane.INFORMATION_MESSAGE));
        help.add(about);

        bar.add(file);
        bar.add(help);
        return bar;
    }

    // ---- ウィンドウ位置・サイズの保存と復元 ----

    private void restoreBounds() {
        int w = prefs.getInt("w", 960);
        int h = prefs.getInt("h", 640);
        setMinimumSize(new Dimension(640, 400));
        if (prefs.getInt("x", Integer.MIN_VALUE) == Integer.MIN_VALUE) {
            setSize(w, h);
            setLocationRelativeTo(null); // 初回は画面中央
        } else {
            setBounds(prefs.getInt("x", 0), prefs.getInt("y", 0), w, h);
        }
    }

    private void saveBounds() {
        Rectangle b = getBounds();
        prefs.putInt("x", b.x);
        prefs.putInt("y", b.y);
        prefs.putInt("w", b.width);
        prefs.putInt("h", b.height);
    }

    private void exit() {
        boolean dirty = csvPanel.isDirty() || ganttPanel.isDirty();
        String message = dirty ? "未保存の変更があります。破棄して終了しますか?" : "終了しますか?";
        int answer = JOptionPane.showConfirmDialog(
                this, message, APP_NAME, JOptionPane.YES_NO_OPTION,
                dirty ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.YES_OPTION) {
            saveBounds();
            dispose();
        }
    }
}
