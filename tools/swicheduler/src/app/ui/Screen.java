package app.ui;

import java.awt.event.ActionEvent;
import java.util.List;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;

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
}
