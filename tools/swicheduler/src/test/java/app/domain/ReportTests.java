package app.domain;

import static app.T.check;
import static app.T.eq;
import static app.T.near;
import static app.T.run;
import static app.domain.Fx.d;
import static app.domain.Fx.leaf;
import static app.domain.Fx.parent;
import static app.domain.Fx.project;

final class ReportTests {
    private ReportTests() {}

    static void all() {
        System.out.println("[予実: PlanActual / BurnUp]");
        run("遅れ日数", () -> {
            Task t = new Task("1", "t");
            eq(null, PlanActual.delayDays(t, d(9)), "予定なし");
            t.planEnd = d(5);
            eq(4, PlanActual.delayDays(t, d(9)), "未完了で期限超過: 今日 − 予定終了");
            eq(0, PlanActual.delayDays(t, d(4)), "期限前は 0");
            t.progress = 100;
            eq(null, PlanActual.delayDays(t, d(9)), "完了だが実績終了日なし");
            t.actualEnd = d(7);
            eq(2, PlanActual.delayDays(t, d(9)), "遅れて完了");
            t.actualEnd = d(4);
            eq(-1, PlanActual.delayDays(t, d(9)), "前倒しで完了");
        });
        run("バーンアップ(完了数): 予定と実績の累計", () -> {
            Project p = project("A");
            Task a = leaf(p, "1", 8, "A", d(2));
            Task b = leaf(p, "2", 8, "A", d(3));
            Task c = leaf(p, "3", 8, "A", d(4));
            Rescheduler.recalc(p);
            a.progress = 100;
            a.actualStart = d(2);
            a.actualEnd = d(2);
            b.progress = 50;
            b.actualStart = d(3);
            BurnUp.Series s = BurnUp.compute(p, BurnUp.Metric.COUNT, d(4));
            eq(d(2), s.dates().get(0), "開始");
            eq(3, s.dates().size(), "11/2〜11/4");
            near(3, s.total(), "全体 3 件");
            near(1, s.plan()[0], "予定: 11/2 までに 1 件");
            near(2, s.plan()[1], "予定: 11/3 までに 2 件");
            near(3, s.plan()[2], "予定: 11/4 までに 3 件");
            near(1, s.actual()[0], "実績: 11/2 までに 1 件");
            near(1, s.actual()[2], "実績: 11/4 までに 1 件");
            eq(2, s.todayIndex(), "今日の位置");
            BurnUp.Series later = BurnUp.compute(p, BurnUp.Metric.COUNT, d(2));
            check(Double.isNaN(later.actual()[later.actual().length - 1]), "今日より後の実績は NaN");
        });
        run("バーンアップ(工数)と、親タスクを数えないこと", () -> {
            Project p = project("A");
            parent(p, "1");
            leaf(p, "1.1", 8, "A", d(2));
            leaf(p, "1.2", 16, "A", d(3));
            Rescheduler.recalc(p);
            BurnUp.Series s = BurnUp.compute(p, BurnUp.Metric.EFFORT, d(2));
            near(24, s.total(), "工数の合計(親は二重に数えない)");
            near(8, s.plan()[0], "予定の累計");
            BurnUp.Series c = BurnUp.compute(p, BurnUp.Metric.COUNT, d(2));
            near(2, c.total(), "葉タスクの数");
        });
        run("サンプルは整合している(終了日は計算どおり、実績は今日以前、依存は循環しない)", () -> {
            java.time.LocalDate today = d(11); // 水曜
            Project p = SampleData.sample(today);
            check(!Dependencies.hasCycle(p), "循環なし");
            Project copy = p.copy();
            Rescheduler.recalc(copy);
            for (Task t : p.tasks) {
                eq(t.planEnd, copy.task(t.id).planEnd, "タスク " + t.id + " の終了日は再計算しても同じ");
                check(t.actualStart == null || !t.actualStart.isAfter(today), t.id + " の実績開始は今日以前");
                check(t.actualEnd == null || !t.actualEnd.isAfter(today), t.id + " の実績終了は今日以前");
            }
            AutoPlanner.Result r = AutoPlanner.fill(p, today);
            check(r.skipped().isEmpty(), "自動割当で読み飛ばしなし: " + r.skipped());
            for (Task t : p.tasks) {
                if (!t.isComplete() && WbsTree.of(p.tasks).isLeaf(t)) {
                    check(t.assignee != null && t.planStart != null && t.planEnd != null, t.id + " が埋まる");
                }
            }
            Project again = p.copy();
            Rescheduler.recalc(again);
            for (Task t : p.tasks) {
                eq(t.planEnd, again.task(t.id).planEnd, "自動割当後の " + t.id + " の終了日は再計算しても同じ");
            }
        });
        run("進捗 100% で実績終了日がなければ、今日完了したものとして数える", () -> {
            Project p = project("A");
            Task a = leaf(p, "1", 8, "A", d(2));
            a.progress = 100;
            Rescheduler.recalc(p);
            BurnUp.Series s = BurnUp.compute(p, BurnUp.Metric.COUNT, d(3));
            near(0, s.actual()[0], "11/2 時点はまだ");
            near(1, s.actual()[1], "今日(11/3)に完了");
        });
    }
}