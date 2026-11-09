package app.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * WBS の 1 タスク。親タスク(子を持つタスク)の工数・日付・進捗・実績は、子から自動計算される。
 * 担当者は子を持たないタスク(葉)にだけ割り当てられる。
 */
public final class Task {
    public String id;
    public String name;
    public Double effort;           // 工数(時間)。未設定は null
    public Double actualEffort;     // 実工数(時間)。未入力は null。親は子の合計
    public String assignee;         // 担当者名。未設定は null
    public LocalDate planStart;     // 予定開始日
    public LocalDate planEnd;       // 予定終了日(その日を含む)
    public int progress;            // 進捗 0〜100(%)
    public LocalDate actualStart;   // 実績開始日
    public LocalDate actualEnd;     // 実績終了日
    public final List<String> deps = new ArrayList<>(); // 先行タスク(先に終わらせるタスク)の ID

    public Task(String id, String name) {
        this.id = id;
        this.name = name;
    }

    /** 完了 = 進捗が 100% か、実績終了日が入っている。 */
    public boolean isComplete() {
        return progress >= 100 || actualEnd != null;
    }

    public Task copy() {
        Task t = new Task(id, name);
        t.effort = effort;
        t.actualEffort = actualEffort;
        t.assignee = assignee;
        t.planStart = planStart;
        t.planEnd = planEnd;
        t.progress = progress;
        t.actualStart = actualStart;
        t.actualEnd = actualEnd;
        t.deps.addAll(deps);
        return t;
    }
}
