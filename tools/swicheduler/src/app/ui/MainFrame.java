package app.ui;

import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.KeyStroke;

/**
 * メインウィンドウ。メニューは「機能」(画面の切り替え)、「ファイル」(開く/保存/終了)、
 * 「操作」(表示中の画面ごとに中身が変わる)の 3 つ。画面領域はほぼ全部を中身の表示に使う。
 */
public class MainFrame extends JFrame {

    private static final String APP_NAME = "My Swing App";
    // ウィンドウ位置・サイズの保存先 (JRE標準の java.util.prefs。追加ライブラリ不要)
    private final Preferences prefs = Preferences.userNodeForPackage(MainFrame.class);

    private final CsvPanel csvPanel = new CsvPanel();
    private final GanttPanel ganttPanel = new GanttPanel();
    // 折れ線グラフは CSV 画面のテーブルモデルを共有する(CSV を編集すると即座に反映される)
    private final LineChartPanel chartPanel = new LineChartPanel(csvPanel.getTableModel());

    private final List<Screen> screens = List.of(csvPanel, ganttPanel, chartPanel);
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);

    private final List<JRadioButtonMenuItem> screenItems = new ArrayList<>();
    private final List<JMenuItem> fileItems = new ArrayList<>(); // 開く/保存/名前を付けて保存
    private final JMenu operationMenu = new JMenu("操作");
    private Screen current;

    public MainFrame() {
        super(APP_NAME);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE); // 終了確認を自前で制御する

        for (Screen s : screens) {
            content.add(s.component(), s.title());
            s.setStateListener(this::updateTitle); // ファイル名や未保存状態が変わったらタイトルを更新
        }
        setContentPane(content);
        setJMenuBar(createMenuBar());
        restoreBounds();
        showScreen(csvPanel);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
    }

    // ---- メニュー ----

    private JMenuBar createMenuBar() {
        int mask = getToolkit().getMenuShortcutKeyMaskEx();
        JMenuBar bar = new JMenuBar();

        // 機能: 画面の切り替え (Ctrl+1, Ctrl+2, ...)
        JMenu functionMenu = new JMenu("機能");
        ButtonGroup group = new ButtonGroup();
        for (int i = 0; i < screens.size(); i++) {
            Screen s = screens.get(i);
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(s.title());
            item.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_1 + i, mask));
            item.addActionListener(e -> showScreen(s));
            group.add(item);
            functionMenu.add(item);
            screenItems.add(item);
        }

        // ファイル: 表示中の画面に対して実行する
        JMenu fileMenu = new JMenu("ファイル");
        fileMenu.add(fileItem("開く...", KeyEvent.VK_O, mask, () -> current.open()));
        fileMenu.add(fileItem("保存", KeyEvent.VK_S, mask, () -> current.save()));
        fileMenu.add(fileItem("名前を付けて保存...", KeyEvent.VK_S, mask | InputEvent.SHIFT_DOWN_MASK,
                () -> current.saveAs()));
        fileMenu.addSeparator();
        JMenuItem exit = new JMenuItem("終了");
        exit.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q, mask));
        exit.addActionListener(e -> exit());
        fileMenu.add(exit);

        bar.add(functionMenu);
        bar.add(fileMenu);
        bar.add(operationMenu); // 中身は showScreen で入れ替える
        return bar;
    }

    private JMenuItem fileItem(String text, int key, int modifiers, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(KeyStroke.getKeyStroke(key, modifiers));
        item.addActionListener(e -> action.run());
        fileItems.add(item);
        return item;
    }

    // ---- 画面の切り替え ----

    private void showScreen(Screen screen) {
        current = screen;
        cards.show(content, screen.title());
        screenItems.get(screens.indexOf(screen)).setSelected(true);

        // ファイル系は、ファイルを扱う画面でだけ有効にする
        for (JMenuItem item : fileItems) {
            item.setEnabled(screen.supportsFile());
        }

        // 操作メニューは画面ごとに作り直す
        operationMenu.removeAll();
        List<Action> operations = screen.operations();
        if (operations.isEmpty()) {
            JMenuItem none = new JMenuItem("(この画面で使える操作はありません)");
            none.setEnabled(false);
            operationMenu.add(none);
        } else {
            for (Action a : operations) {
                operationMenu.add(a);
            }
        }
        updateTitle();
    }

    private void updateTitle() {
        StringBuilder title = new StringBuilder(APP_NAME).append(" - ").append(current.title());
        if (current.supportsFile()) {
            title.append(" - ").append(current.documentName());
            if (current.isDirty()) {
                title.append(" *");
            }
        }
        setTitle(title.toString());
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
        boolean dirty = screens.stream().anyMatch(Screen::isDirty);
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
