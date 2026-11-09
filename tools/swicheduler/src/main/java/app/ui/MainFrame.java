package app.ui;

import app.domain.SampleData;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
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
 * メインウィンドウ。メニューは「機能」(画面の切り替え)、「ファイル」(新規・開く・保存・終了)、
 * 「操作」(表示中の画面ごとに中身が変わる)の 3 つ。画面領域はほぼ全部を中身の表示に使う。
 * ファイルはプロジェクト全体(タスク・担当者・祝日)を 1 つの CSV に保存する。
 */
public class MainFrame extends JFrame {

    private static final String APP_NAME = "WBS スケジューラ";
    // ウィンドウ位置・サイズの保存先 (JRE標準の java.util.prefs。追加ライブラリ不要)
    private final Preferences prefs = Preferences.userNodeForPackage(MainFrame.class);

    private final ProjectSession session = new ProjectSession(SampleData.sample(LocalDate.now()), LocalDate::now);
    private final List<Screen> screens = List.of(
            new WbsPanel(session),
            new GanttPanel(session),
            new WorkloadPanel(session),
            new BurnUpPanel(session),
            new MembersPanel(session),
            new HolidaysPanel(session));
    private final CardLayout cards = new CardLayout();
    private final JPanel content = new JPanel(cards);

    private final List<JRadioButtonMenuItem> screenItems = new ArrayList<>();
    private final JMenu operationMenu = new JMenu("操作");
    private Screen current;

    public MainFrame() {
        super(APP_NAME);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE); // 終了確認を自前で制御する

        for (Screen s : screens) {
            content.add(s.component(), s.title());
        }
        setContentPane(content);
        setJMenuBar(createMenuBar());
        restoreBounds();
        session.addListener(this::updateTitle); // ファイル名や未保存状態が変わったらタイトルを更新
        showScreen(screens.get(0));

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
    }

    // ---- メニュー ----

    private JMenuBar createMenuBar() {
        int mask = Screen.shortcutMask();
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

        // ファイル: プロジェクト全体に対する操作
        JMenu fileMenu = new JMenu("ファイル");
        fileMenu.add(menuItem("新規作成", KeyEvent.VK_N, mask, this::newProject));
        fileMenu.add(menuItem("開く...", KeyEvent.VK_O, mask, this::open));
        fileMenu.add(menuItem("保存", KeyEvent.VK_S, mask, this::save));
        fileMenu.add(menuItem("名前を付けて保存...", KeyEvent.VK_S, mask | InputEvent.SHIFT_DOWN_MASK, this::saveAs));
        fileMenu.addSeparator();
        fileMenu.add(menuItem("終了", KeyEvent.VK_Q, mask, this::exit));

        bar.add(functionMenu);
        bar.add(fileMenu);
        bar.add(operationMenu); // 中身は showScreen で入れ替える
        return bar;
    }

    private JMenuItem menuItem(String text, int key, int modifiers, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(KeyStroke.getKeyStroke(key, modifiers));
        item.addActionListener(e -> action.run());
        return item;
    }

    // ---- 画面の切り替え ----

    private void showScreen(Screen screen) {
        if (current != null) {
            current.commitEdits(); // 編集中のセルを確定してから切り替える
        }
        current = screen;
        cards.show(content, screen.title());
        screenItems.get(screens.indexOf(screen)).setSelected(true);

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
        Path file = session.file();
        String name = file == null ? "(新規)" : file.getFileName().toString();
        setTitle(APP_NAME + " - " + current.title() + " - " + name + (session.isDirty() ? " *" : ""));
    }

    // ---- ファイル ----

    private void commitAll() {
        screens.forEach(Screen::commitEdits);
    }

    /** 未保存の変更があれば、破棄してよいか確認する。続けてよければ true。 */
    private boolean confirmDiscard() {
        commitAll();
        return !session.isDirty() || Dialogs.confirm(this, "未保存の変更があります。破棄しますか?", "確認");
    }

    private void newProject() {
        if (confirmDiscard()) {
            session.startNew(SampleData.empty(LocalDate.now()));
        }
    }

    private void open() {
        if (!confirmDiscard()) {
            return;
        }
        Path path = Dialogs.chooseCsv(this, false);
        if (path == null) {
            return;
        }
        try {
            int skipped = session.open(path);
            if (skipped > 0) {
                Dialogs.error(this, skipped + " 行は読み取れなかったため、読み飛ばしました。");
            }
        } catch (IOException e) {
            Dialogs.error(this, "読み込みに失敗しました: " + e.getMessage());
        }
    }

    private void save() {
        commitAll();
        if (session.file() == null) {
            saveAs();
        } else {
            write(session.file());
        }
    }

    private void saveAs() {
        commitAll();
        Path path = Dialogs.chooseCsv(this, true);
        if (path != null) {
            write(path);
        }
    }

    private void write(Path path) {
        try {
            session.save(path);
        } catch (IOException e) {
            Dialogs.error(this, "保存に失敗しました: " + e.getMessage());
        }
    }

    // ---- ウィンドウ位置・サイズの保存と復元 ----

    private void restoreBounds() {
        int w = prefs.getInt("w", 1200);
        int h = prefs.getInt("h", 720);
        setMinimumSize(new Dimension(760, 460));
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
        commitAll();
        String message = session.isDirty() ? "未保存の変更があります。破棄して終了しますか?" : "終了しますか?";
        int answer = JOptionPane.showConfirmDialog(
                this, message, APP_NAME, JOptionPane.YES_NO_OPTION,
                session.isDirty() ? JOptionPane.WARNING_MESSAGE : JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.YES_OPTION) {
            saveBounds();
            dispose();
        }
    }
}
