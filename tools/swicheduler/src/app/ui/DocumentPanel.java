package app.ui;

import java.awt.BorderLayout;
import java.io.IOException;
import java.nio.file.Path;
import javax.swing.JComponent;
import javax.swing.JPanel;

/**
 * 「ファイルを開く・保存する」画面の共通部分(現在のファイル、未保存フラグ、開く/保存の流れ)。
 * サブクラスは loadFrom / writeTo だけ実装すればよい。
 */
abstract class DocumentPanel extends JPanel implements Screen {

    private Path currentFile; // null = まだ保存していない新規データ
    private boolean dirty;
    private Runnable stateListener = () -> { };

    DocumentPanel() {
        super(new BorderLayout());
    }

    /** ファイルの内容を画面に読み込む。失敗は IOException で知らせる。 */
    protected abstract void loadFrom(Path path) throws IOException;

    /** 画面の内容をファイルに書き出す。 */
    protected abstract void writeTo(Path path) throws IOException;

    /** 保存前に、編集中のセルを確定するなどの後始末をする。 */
    protected void commitEdits() { }

    /** 編集があったことを記録する(モデルのリスナーなどから呼ぶ)。 */
    protected final void markDirty() {
        if (!dirty) {
            dirty = true;
            stateListener.run();
        }
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public boolean supportsFile() {
        return true;
    }

    @Override
    public boolean isDirty() {
        return dirty;
    }

    @Override
    public String documentName() {
        return currentFile == null ? "(新規)" : currentFile.getFileName().toString();
    }

    @Override
    public void setStateListener(Runnable listener) {
        this.stateListener = listener;
    }

    @Override
    public void open() {
        Path path = Dialogs.chooseCsv(this, false);
        if (path == null) {
            return;
        }
        try {
            loadFrom(path);
            currentFile = path;
            dirty = false; // 読み込み中にモデルが発した更新イベントを打ち消す
            stateListener.run();
        } catch (IOException e) {
            Dialogs.error(this, "読み込みに失敗しました: " + e.getMessage());
        }
    }

    @Override
    public void save() {
        if (currentFile == null) {
            saveAs();
        } else {
            write(currentFile);
        }
    }

    @Override
    public void saveAs() {
        Path path = Dialogs.chooseCsv(this, true);
        if (path != null) {
            write(path);
        }
    }

    private void write(Path path) {
        commitEdits();
        try {
            writeTo(path);
            currentFile = path;
            dirty = false;
            stateListener.run();
        } catch (IOException e) {
            Dialogs.error(this, "保存に失敗しました: " + e.getMessage());
        }
    }
}
