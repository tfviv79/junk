package app.ui;

import app.domain.Project;
import app.domain.ResourceEditor;
import app.domain.WbsEditor;
import app.io.CsvIO;
import app.io.ProjectCsv;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * いま編集しているプロジェクト、保存先ファイル、未保存フラグ、折りたたみ状態をまとめた共有の状態。
 * すべての画面が同じ ProjectSession を見て、変更があると登録された画面が再描画される。
 * Swing には依存しない(画面側のロジックはここまでで終わり)。
 */
public final class ProjectSession {

    private Project project;
    private Path file;
    private boolean dirty;
    private final Set<String> collapsed = new HashSet<>(); // 折りたたみ中のタスク ID(表示だけの状態。保存しない)
    private final List<Runnable> listeners = new ArrayList<>();
    private final Supplier<LocalDate> today;

    public ProjectSession(Project project, Supplier<LocalDate> today) {
        this.project = project;
        this.today = today;
    }

    public Project project() {
        return project;
    }

    public LocalDate today() {
        return today.get();
    }

    public Path file() {
        return file;
    }

    public boolean isDirty() {
        return dirty;
    }

    public Set<String> collapsed() {
        return collapsed;
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    private void fire(boolean markDirty) {
        if (markDirty) {
            dirty = true;
        }
        for (Runnable l : new ArrayList<>(listeners)) {
            l.run();
        }
    }

    // ---- 編集 ----

    /** タスクの編集。エラーメッセージを返す(成功なら null)。 */
    public String edit(Function<WbsEditor, String> action) {
        String error = action.apply(new WbsEditor(project, today));
        if (error == null) {
            fire(true);
        }
        return error;
    }

    /** 結果を返すタスク編集(追加など)。 */
    public <R> R apply(Function<WbsEditor, R> action) {
        R result = action.apply(new WbsEditor(project, today));
        fire(true);
        return result;
    }

    /** 担当者・祝日の編集。エラーメッセージを返す(成功なら null)。 */
    public String editResources(Function<ResourceEditor, String> action) {
        String error = action.apply(new ResourceEditor(project));
        if (error == null) {
            fire(true);
        }
        return error;
    }

    /** プロジェクトを直接加工する(自動割当など)。 */
    public <R> R modify(Function<Project, R> action) {
        R result = action.apply(project);
        fire(true);
        return result;
    }

    /** プロジェクトごと差し替える(ドラッグ中の途中経過の表示に使う)。 */
    public void replaceProject(Project p) {
        this.project = p;
        fire(true);
    }

    // ---- 折りたたみ(未保存扱いにしない) ----

    public void toggleCollapsed(String id) {
        if (!collapsed.remove(id)) {
            collapsed.add(id);
        }
        fire(false);
    }

    public void expand(String id) {
        if (collapsed.remove(id)) {
            fire(false);
        }
    }

    public void expandAll() {
        collapsed.clear();
        fire(false);
    }

    public void collapseAll(Set<String> parentIds) {
        collapsed.addAll(parentIds);
        fire(false);
    }

    // ---- ファイル ----

    /** 新しいプロジェクトに置き換える(保存先なし)。 */
    public void startNew(Project p) {
        this.project = p;
        this.file = null;
        this.collapsed.clear();
        this.dirty = false;
        fire(false);
    }

    /** ファイルを読み込む。読み取れずに読み飛ばした行数を返す。 */
    public int open(Path path) throws IOException {
        ProjectCsv.Loaded loaded = ProjectCsv.fromRows(CsvIO.read(path));
        this.project = loaded.project();
        this.file = path;
        this.collapsed.clear();
        this.dirty = false;
        fire(false);
        return loaded.skipped();
    }

    public void save(Path path) throws IOException {
        CsvIO.write(path, ProjectCsv.toRows(project));
        this.file = path;
        this.dirty = false;
        fire(false);
    }
}
