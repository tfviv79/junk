package app.domain;

import static app.T.check;
import static app.T.eq;
import static app.T.near;
import static app.T.run;
import static app.domain.Fx.d;
import static app.domain.Fx.leaf;
import static app.domain.Fx.parent;
import static app.domain.Fx.project;

import java.util.List;
import java.util.Set;

final class WorkloadTests {
    private WorkloadTests() {}

    static void all() {
        System.out.println("[担当者別の稼働: Workload]");
        run("タスクごとの日別の稼働時間と、担当者ごとの合計・上限", () -> {
            Project p = project("A");
            Task t1 = leaf(p, "1", 12, "A", d(2));  // 月 8 + 火 4
            Task t2 = leaf(p, "2", 4, "A", d(3));   // 火 4
            Rescheduler.recalc(p);
            Workload.Grid g = Workload.compute(p, d(2));
            eq(1, g.groups().size(), "グループは担当者 1 人");
            Workload.Group a = g.groups().get(0);
            eq("A", a.member(), "担当者名");
            eq(2, a.tasks().size(), "タスク 2 件");
            near(16, a.totalEffort(), "工数の合計");
            int mon = g.dates().indexOf(d(2));
            int tue = g.dates().indexOf(d(3));
            int sat = g.dates().indexOf(d(7));
            near(8, a.tasks().get(0).hours()[mon], "1 の月曜");
            near(4, a.tasks().get(0).hours()[tue], "1 の火曜");
            near(4, a.tasks().get(1).hours()[tue], "2 の火曜");
            near(8, a.load()[tue], "火曜の合計 4 + 4");
            near(8, a.capacity()[tue], "火曜の上限");
            near(0, a.capacity()[sat], "土曜の上限は 0");
            check(!a.isOver(mon) && !a.isOver(tue), "超過なし");
            eq(0, a.overDays(), "超過日数");
            check(Workload.overloadedTaskIds(p).isEmpty(), "超過タスクなし");
        });
        run("稼働超過: 合計が上限を超えた日を検出し、その日に稼働しているタスクを挙げる", () -> {
            Project p = project("A");
            leaf(p, "1", 8, "A", d(2));
            leaf(p, "2", 12, "A", d(2));   // 月 8 + 火 4。月曜は 16h
            leaf(p, "3", 8, "A", d(5));    // 木曜: 超過なし
            Rescheduler.recalc(p);
            Workload.Grid g = Workload.compute(p, d(2));
            Workload.Group a = g.groups().get(0);
            int mon = g.dates().indexOf(d(2));
            int tue = g.dates().indexOf(d(3));
            check(a.isOver(mon), "月曜は超過(16h > 8h)");
            check(!a.isOver(tue), "火曜は超過でない(4h)");
            eq(1, a.overDays(), "超過日数");
            Set<String> over = Workload.overloadedTaskIds(p);
            eq(Set.of("1", "2"), over, "月曜に稼働している 1 と 2 が超過");
            check(Workload.isOver(8.5, 8) && !Workload.isOver(8, 8), "ちょうど上限は超過でない");
        });
        run("祝日・個別調整で上限が下がると超過になる", () -> {
            Project p = project("A");
            leaf(p, "1", 8, "A", d(2));
            leaf(p, "2", 8, "A", d(3));
            Rescheduler.recalc(p);
            check(Workload.overloadedTaskIds(p).isEmpty(), "最初は超過なし");
            p.member("A").adjustments.put(d(2), new Member.Adjustment(4, "半休"));
            Rescheduler.recalc(p);
            Workload.Group a = Workload.compute(p, d(2)).groups().get(0);
            // 月曜は上限 4h で、1 は(上限 4h を使って)月 4 + 火 4 になる。火曜は 1 の 4h + 2 の 8h = 12h
            check(a.isOver(Workload.compute(p, d(2)).dates().indexOf(d(3))), "火曜が超過になる");
        });
        run("上限 0 の日(休日)にはタスクの時間が入らない", () -> {
            Project p = project("A");
            leaf(p, "1", 16, "A", d(6));  // 金曜から。土日を飛ばして月曜
            Rescheduler.recalc(p);
            Workload.Grid g = Workload.compute(p, d(6));
            double[] h = g.groups().get(0).tasks().get(0).hours();
            near(8, h[g.dates().indexOf(d(6))], "金曜");
            near(0, h[g.dates().indexOf(d(7))], "土曜");
            near(8, h[g.dates().indexOf(d(9))], "月曜");
        });
        run("未割当の未完了タスクは、最後の『未割当』グループに入る", () -> {
            Project p = project("A");
            leaf(p, "1", 8, "A", d(2));
            Task u = leaf(p, "2", 6, null, null);
            Task done = leaf(p, "3", 6, null, null);
            done.progress = 100;
            Task noEffort = leaf(p, "4", 0, null, null);
            noEffort.effort = null;
            parent(p, "5");
            leaf(p, "5.1", 2, null, null);
            Rescheduler.recalc(p);
            Workload.Grid g = Workload.compute(p, d(2));
            eq(2, g.groups().size(), "A さん + 未割当");
            Workload.Group un = g.groups().get(1);
            eq(null, un.member(), "未割当");
            eq(List.of("2", "5.1"), un.tasks().stream().map(r -> r.task().id).toList(), "未完了で工数のある葉");
            near(8, un.totalEffort(), "工数の合計");
        });
        run("日付の範囲は、割り当てのある日と今日を含む", () -> {
            Project p = project("A");
            leaf(p, "1", 8, "A", d(4));
            Rescheduler.recalc(p);
            Workload.Grid g = Workload.compute(p, d(10));
            check(g.dates().contains(d(4)) && g.dates().contains(d(10)), "割り当て日と今日");
            check(g.dates().get(0).isBefore(d(4)), "割り当て日より前に余白");
            check(g.dates().get(g.dates().size() - 1).isAfter(d(10)), "今日より後に余白");
        });
    }
}
