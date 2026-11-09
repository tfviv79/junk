package app.domain;

import static app.T.check;
import static app.T.eq;
import static app.T.run;
import static app.domain.Fx.d;
import static app.domain.Fx.leaf;
import static app.domain.Fx.parent;
import static app.domain.Fx.project;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;

final class PlannerTests {
    private PlannerTests() {}

    static void all() {
        System.out.println("[自動割当: AutoPlanner]");
        run("担当・開始・終了を埋める。終了が早くなる担当者を選ぶ", () -> {
            Project p = project("A", "B");
            Task t1 = leaf(p, "1", 16, null, null);
            Task t2 = leaf(p, "2", 16, null, null);
            AutoPlanner.Result r = AutoPlanner.fill(p, d(2));
            eq(2, r.filled().size(), "2 件埋まる");
            eq("A", t1.assignee, "1 は先頭の担当者(同点)");
            eq(d(2), t1.planStart, "1 の開始");
            eq(d(3), t1.planEnd, "1 の終了");
            eq("B", t2.assignee, "2 は A が埋まっているので、早く終わる B");
            eq(d(2), t2.planStart, "2 の開始");
            eq(d(3), t2.planEnd, "2 の終了");
        });
        run("担当者の 1 日の稼働時間を超えない(超えるタスクは別の日に置く)", () -> {
            Project p = project("A");
            for (int i = 1; i <= 6; i++) {
                leaf(p, String.valueOf(i), 5, null, null); // 5h は 2 つ並べると 8h を超えるので、1 日 1 つ
            }
            AutoPlanner.fill(p, d(2));
            for (Map.Entry<String, TreeMap<LocalDate, Double>> e : ResourceAllocator.allocate(p).memberLoad().entrySet()) {
                for (Map.Entry<LocalDate, Double> day : e.getValue().entrySet()) {
                    check(day.getValue() <= p.capacity(p.member(e.getKey()), day.getKey()) + 1e-9,
                            e.getKey() + " " + day.getKey() + " の割り当て " + day.getValue() + "h");
                }
            }
            LocalDate last = p.tasks.stream().map(t -> t.planEnd).max(LocalDate::compareTo).get();
            eq(d(9), last, "月・火・水・木・金・翌月曜に 1 つずつ");
            check(Workload.overloadedTaskIds(p).isEmpty(), "稼働超過のタスクはない");
        });
        run("稼働を細切れにしない(途切れる空きは使わず、続けて取れる日から始める)", () -> {
            Project p = project("A");
            leaf(p, "X", 4, "A", d(2));   // 月曜 4h を使用
            leaf(p, "Z", 8, "A", d(3));   // 火曜は満杯
            Task y = leaf(p, "Y", 16, "A", null);
            Rescheduler.recalc(p);
            AutoPlanner.fill(p, d(2));
            eq("A", y.assignee, "担当");
            eq(d(4), y.planStart, "月曜の空き 4h は、火曜が埋まっていて途切れるので使わない");
            eq(d(5), y.planEnd, "水・木で 16h");
        });
        run("半分だけ空いた日からは始めない(その日の稼働を超えてしまうため)", () -> {
            Project p = project("A");
            leaf(p, "X", 4, "A", d(2));   // 月曜の半分だけ使用
            Task y = leaf(p, "Y", 16, "A", null);
            Rescheduler.recalc(p);
            AutoPlanner.fill(p, d(2));
            eq(d(3), y.planStart, "月曜は 4h しか空いておらず、Y は初日に 8h 使うので、火曜から");
            eq(d(4), y.planEnd, "火・水");
        });
        run("小さなタスクは、合計が稼働時間に収まる限り同じ日に並べる", () -> {
            Project p = project("A");
            Task a = leaf(p, "1", 4, null, null);
            Task b = leaf(p, "2", 4, null, null);
            Task c = leaf(p, "3", 4, null, null);
            AutoPlanner.fill(p, d(2));
            eq(d(2), a.planStart, "1");
            eq(d(2), b.planStart, "2 は同じ日(4 + 4 = 8h)");
            eq(d(3), c.planStart, "3 は満杯なので翌日");
            check(Workload.overloadedTaskIds(p).isEmpty(), "稼働超過なし");
        });
        run("依存関係があれば先行タスクの終了後に置く", () -> {
            Project p = project("A", "B");
            leaf(p, "1", 16, null, null);
            Task t2 = leaf(p, "2", 8, null, null, "1");
            AutoPlanner.fill(p, d(2));
            check(!t2.planStart.isBefore(d(4)), "2 は 1 の終了(火曜)の翌日以降: " + t2.planStart);
        });
        run("同じ親の兄弟や先行タスクの担当者を優先する", () -> {
            Project p = project("A", "B");
            parent(p, "1");
            leaf(p, "1.1", 8, "B", d(2));
            Task t = leaf(p, "1.2", 8, null, null, "1.1");
            AutoPlanner.fill(p, d(2));
            eq("B", t.assignee, "終了日が同じなら、兄弟・先行の担当者(B)を優先");
        });
        run("対象外: 完了済み・工数なし・名前なし。親は触らない", () -> {
            Project p = project("A");
            Task done = leaf(p, "1", 8, null, null);
            done.progress = 100;
            Task noEffort = leaf(p, "2", 8, null, null);
            noEffort.effort = null;
            Task noName = leaf(p, "3", 8, null, null);
            noName.name = "";
            parent(p, "4");
            Task child = leaf(p, "4.1", 8, null, null);
            AutoPlanner.Result r = AutoPlanner.fill(p, d(2));
            eq(java.util.List.of("4.1"), r.filled(), "埋まるのは 4.1 だけ");
            eq(null, done.assignee, "完了済みは触らない");
            eq(null, noEffort.assignee, "工数なしは触らない");
            eq(null, noName.assignee, "名前なしは触らない");
            eq("A", child.assignee, "子には担当が付く");
            eq(null, p.task("4").assignee, "親には付かない");
            eq(d(2), p.task("4").planStart, "親は子から集計");
        });
        run("開始日が決まっているタスクは、その日から担当者を決めて終了日を埋める", () -> {
            Project p = project("A", "B");
            leaf(p, "X", 8, "A", d(5));
            Task t = leaf(p, "1", 8, null, d(5));
            AutoPlanner.fill(p, d(2));
            eq(d(5), t.planStart, "開始日は変えない");
            eq("B", t.assignee, "A は木曜が埋まっているので B");
            eq(d(5), t.planEnd, "終了");
        });
        run("担当者がいない・稼働日がない場合は理由つきで読み飛ばす", () -> {
            Project p = project();
            leaf(p, "1", 8, null, null);
            AutoPlanner.Result r = AutoPlanner.fill(p, d(2));
            check(r.filled().isEmpty() && r.skipped().containsKey("1"), "担当者なし: " + r.skipped());
            Project q = project("A");
            q.member("A").workDays.clear();
            leaf(q, "1", 8, null, null);
            AutoPlanner.Result r2 = AutoPlanner.fill(q, d(2));
            check(r2.skipped().containsKey("1"), "稼働日なし: " + r2.skipped());
        });
        run("結果は再計算しても変わらない(整合している)", () -> {
            Project p = project("A", "B");
            for (int i = 1; i <= 5; i++) {
                leaf(p, String.valueOf(i), 12, null, null, i > 1 ? new String[] {String.valueOf(i - 1)} : new String[0]);
            }
            AutoPlanner.fill(p, d(2));
            Project copy = p.copy();
            Rescheduler.recalc(copy);
            for (Task t : p.tasks) {
                eq(t.planEnd, copy.task(t.id).planEnd, "タスク " + t.id + " の終了日");
            }
        });
    }
}
