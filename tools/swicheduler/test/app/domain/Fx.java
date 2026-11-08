package app.domain;

import java.time.LocalDate;

/** テスト用の部品。日付は 2026 年 11 月(2 日が月曜、8 日が日曜、9 日が次の月曜)。 */
final class Fx {
    private Fx() {}

    static LocalDate d(int day) {
        return LocalDate.of(2026, 11, day);
    }

    /** 月〜金・8 時間の担当者を指定の人数分(名前順)持つプロジェクト。 */
    static Project project(String... members) {
        Project p = new Project();
        for (String m : members) {
            p.members.add(new Member(m));
        }
        return p;
    }

    static Task leaf(Project p, String id, double effort, String assignee, LocalDate start, String... deps) {
        Task t = new Task(id, "タスク" + id);
        t.effort = effort;
        t.assignee = assignee;
        t.planStart = start;
        t.deps.addAll(java.util.List.of(deps));
        p.tasks.add(t);
        return t;
    }

    static Task parent(Project p, String id, String... deps) {
        Task t = new Task(id, "親" + id);
        t.deps.addAll(java.util.List.of(deps));
        p.tasks.add(t);
        return t;
    }

    static WbsEditor editor(Project p) {
        return new WbsEditor(p, () -> d(9));
    }
}
