package app.ui;

import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

/**
 * メニューから切り替える 1 画面分の契約。
 * MainFrame はこのインターフェースだけを見て、メニュー(ファイル・操作)の中身を組み立てる。
 */
interface Screen {

    /** 「機能」メニューとタイトルバーに出す画面名。 */
    String title();

    /** 画面本体。 */
    JComponent component();

    /** この画面が「ファイル」メニュー(開く/保存)に対応するか。 */
    default boolean supportsFile() {
        return false;
    }

    default boolean isDirty() {
        return false;
    }

    /** タイトルバーに出すファイル名。 */
    default String documentName() {
        return "";
    }

    default void open() { }

    default void save() { }

    default void saveAs() { }

    /** 「操作」メニューに並べる項目。画面ごとに異なる。 */
    default List<Action> operations() {
        return List.of();
    }

    /** ファイル名や未保存状態が変わったときに呼ぶコールバックを登録する。 */
    default void setStateListener(Runnable listener) { }

    /** メニュー項目用の Action を作る小さなヘルパー。 */
    static Action action(String name, Runnable body) {
        return new AbstractAction(name) {
            @Override
            public void actionPerformed(ActionEvent e) {
                body.run();
            }
        };
    }

    /** ショートカット付きの Action を作る。 */
    static Action action(String name, KeyStroke accelerator, Runnable body) {
        Action a = action(name, body);
        a.putValue(Action.ACCELERATOR_KEY, accelerator);
        return a;
    }

    /** OS 標準のショートカット修飾キー(Windows/Linux は Ctrl、Mac は Cmd)。 */
    static int shortcutMask() {
        try {
            return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        } catch (HeadlessException e) {
            return InputEvent.CTRL_DOWN_MASK;
        }
    }
}
