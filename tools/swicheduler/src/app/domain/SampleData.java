package app.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;

/** 起動時のサンプルと、新規作成時の空のプロジェクト。 */
public final class SampleData {

    private SampleData() {}

    /** 担当者 1 人と、今年・来年の祝日だけが入った空のプロジェクト。 */
    public static Project empty(LocalDate today) {
        Project p = new Project();
        p.members.add(new Member("担当者A"));
        addHolidays(p, today);
        return p;
    }

    /** 予定・実績・担当の有無が混ざったサンプル(自動割当を試せるように、未割当のタスクも入れてある)。 */
    public static Project sample(LocalDate today) {
        Project p = new Project();
        LocalDate base = today.with(DayOfWeek.MONDAY).minusWeeks(1); // 先週の月曜から始まった想定
        addHolidays(p, today);

        Member tanaka = new Member("田中");
        Member sato = new Member("佐藤");
        sato.hoursPerDay = 6;
        Member suzuki = new Member("鈴木");
        suzuki.workDays.remove(DayOfWeek.TUESDAY);
        suzuki.workDays.remove(DayOfWeek.THURSDAY);
        p.members.add(tanaka);
        p.members.add(sato);
        p.members.add(suzuki);

        LocalDate d11 = ResourceAllocator.nextWorkday(p, "田中", base);
        LocalDate d12 = ResourceAllocator.nextWorkday(p, "田中", base.plusDays(1));
        LocalDate lateEnd = today.with(DayOfWeek.MONDAY); // 今週の月曜に終わった(予定より遅れた)

        p.tasks.add(task("1", "要件定義", null, null, null, 0));
        Task t11 = task("1.1", "ヒアリング", 8.0, "田中", d11, 100);
        t11.actualStart = d11;
        t11.actualEnd = d11;
        t11.actualEffort = 6.0;
        p.tasks.add(t11);
        Task t12 = task("1.2", "要件まとめ", 16.0, "田中", d12, 100);
        t12.deps.add("1.1");
        t12.actualStart = d12;
        t12.actualEnd = lateEnd;
        t12.actualEffort = 20.0; // 見積(16h)より多くかかった
        p.tasks.add(t12);

        Task t2 = task("2", "設計", null, null, null, 0);
        t2.deps.add("1");
        p.tasks.add(t2);
        Task t21 = task("2.1", "基本設計", 24.0, "田中", base.plusDays(4), 60);
        t21.actualStart = lateEnd; // 今週着手
        t21.actualEffort = 10.0;
        p.tasks.add(t21);
        Task t22 = task("2.2", "詳細設計", 24.0, "佐藤", null, 0);
        t22.deps.add("2.1");
        p.tasks.add(t22);

        p.tasks.add(task("3", "実装", null, null, null, 0));
        Task t31 = task("3.1", "バックエンド", 40.0, null, null, 0);
        t31.deps.add("2");
        p.tasks.add(t31);
        Task t32 = task("3.2", "フロントエンド", 32.0, null, null, 0);
        t32.deps.add("2");
        p.tasks.add(t32);
        Task t4 = task("4", "テスト", 24.0, null, null, 0);
        t4.deps.add("3");
        p.tasks.add(t4);
        Task t5 = task("5", "リリース", 4.0, null, null, 0);
        t5.deps.add("4");
        p.tasks.add(t5);

        // 開始日が決まっているものは、先行タスクの終了後に置く
        Rescheduler.recalc(p);
        Rescheduler.enforce(p, t12);
        Rescheduler.enforce(p, t21);
        return p;
    }

    private static Task task(String id, String name, Double effort, String assignee, LocalDate start, int progress) {
        Task t = new Task(id, name);
        t.effort = effort;
        t.assignee = assignee;
        t.planStart = start;
        t.progress = progress;
        return t;
    }

    private static void addHolidays(Project p, LocalDate today) {
        for (int y = today.getYear(); y <= today.getYear() + 1; y++) {
            if (y >= JapaneseHolidays.MIN_YEAR && y <= JapaneseHolidays.MAX_YEAR) {
                p.holidays.putAll(JapaneseHolidays.forYear(y));
            }
        }
    }
}
