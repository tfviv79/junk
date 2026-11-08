package app.domain;

import static app.T.check;
import static app.T.eq;
import static app.T.near;
import static app.T.run;
import static app.domain.Fx.d;
import static app.domain.Fx.editor;
import static app.domain.Fx.leaf;
import static app.domain.Fx.parent;
import static app.domain.Fx.project;

import java.time.DayOfWeek;

final class ScheduleTests {
    private ScheduleTests() {}

    static void all() {
        System.out.println("[日程計算: 稼働カレンダー / 終了日の自動計算]");
        run("工数と稼働時間から終了日が決まる", () -> {
            Project p = project("A");
            Task t = leaf(p, "1", 16, "A", d(2));
            Rescheduler.recalc(p);
            eq(d(3), t.planEnd, "16h は 8h × 2 日");
            t.effort = 24.0;
            t.planStart = d(5); // 木曜
            Rescheduler.recalc(p);
            eq(d(9), t.planEnd, "木・金・(土日を飛ばして)月");
        });
        run("祝日と個別調整が稼働に効く", () -> {
            Project p = project("A");
            Task t = leaf(p, "1", 16, "A", d(2));
            p.holidays.put(d(3), "祝日");
            Rescheduler.recalc(p);
            eq(d(4), t.planEnd, "火曜が祝日なので水曜まで");
            p.holidays.clear();
            p.member("A").adjustments.put(d(3), new Member.Adjustment(4, "半休"));
            Rescheduler.recalc(p);
            eq(d(4), t.planEnd, "火曜が 4h なので水曜まで(8+4+4)");
            p.member("A").adjustments.clear();
            p.member("A").adjustments.put(d(3), new Member.Adjustment(0, "休み"));
            p.member("A").adjustments.put(d(7), new Member.Adjustment(8, "休日出勤"));
            p.holidays.put(d(4), "祝日");
            t.effort = 24.0;
            Rescheduler.recalc(p);
            // 月 8h、火 休み、水 祝日、木 8h、金 8h → 月・木・金で 24h
            eq(d(6), t.planEnd, "月 + 木 + 金");
            check(p.capacity(p.member("A"), d(7)) == 8, "個別調整は祝日・曜日より優先(土曜の休日出勤)");
        });
        run("勤務曜日と時間はデフォルト設定どおり", () -> {
            Project p = project("A");
            Member m = p.member("A");
            m.hoursPerDay = 6;
            m.workDays.remove(DayOfWeek.WEDNESDAY);
            Task t = leaf(p, "1", 18, "A", d(2));
            Rescheduler.recalc(p);
            eq(d(5), t.planEnd, "月 6 + 火 6 + (水は休み) + 木 6");
        });
        run("同じ担当者のタスクは 1 日の稼働時間を超えない(稼働を共有する)", () -> {
            Project p = project("A");
            Task t1 = leaf(p, "1", 8, "A", d(2));
            Task t2 = leaf(p, "2", 8, "A", d(2)); // 同じ日に開始
            Rescheduler.recalc(p);
            eq(d(2), t1.planEnd, "先に処理した 1 は月曜に終わる");
            eq(d(3), t2.planEnd, "2 は月曜が埋まっているので火曜に終わる");
            ResourceAllocator.Result r = ResourceAllocator.allocate(p);
            for (double h : r.memberLoad().get("A").values()) {
                check(h <= 8 + 1e-9, "1 日 8h を超えない: " + h);
            }
        });
        run("工数 0、担当者不明、担当なしの扱い", () -> {
            Project p = project("A");
            Task zero = leaf(p, "1", 0, "A", d(4));
            Task ghost = leaf(p, "2", 8, "X", d(4));
            Task none = leaf(p, "3", 8, null, d(4));
            none.planEnd = d(6);
            Rescheduler.recalc(p);
            eq(d(4), zero.planEnd, "工数 0 は開始日に終わる");
            eq(null, ghost.planEnd, "登録されていない担当者は計算できない");
            eq(d(6), none.planEnd, "担当なしの終了日は手入力のまま");
        });

        System.out.println("[依存元の移動に合わせた依存先の連動]");
        run("先行を延ばすと後続が後ろへずれ、連鎖する", () -> {
            Project p = chain();
            eq(null, editor(p).setEffort("1", "24"), "工数変更");
            eq(d(4), p.task("1").planEnd, "1 は水曜まで");
            eq(d(5), p.task("2").planStart, "2 は 1 日後ろへ");
            eq(d(6), p.task("3").planStart, "3 も連鎖して 1 日後ろへ");
            eq(d(6), p.task("3").planEnd, "3 の終了");
        });
        run("先行を前倒しすると後続も前へ寄る(間隔は保つ)", () -> {
            Project p = chain();
            p.task("1").planStart = d(3);
            p.task("2").planStart = d(5);
            p.task("3").planStart = d(6);
            Rescheduler.recalc(p);
            eq(null, editor(p).setPlanStart("1", "2026-11-02"), "1 を月曜へ前倒し");
            eq(d(3), p.task("1").planEnd, "1 の終了");
            eq(d(4), p.task("2").planStart, "2 は 1 日前へ");
            eq(d(5), p.task("3").planStart, "3 も 1 日前へ");
        });
        run("どの先行タスクの終了よりも前には始まらない", () -> {
            Project p = project("A", "B");
            leaf(p, "1", 16, "A", d(2));
            leaf(p, "5", 8, "B", d(6));
            leaf(p, "4", 8, "A", d(9), "1", "5"); // 5 は金曜に終わる
            Rescheduler.recalc(p);
            eq(null, editor(p).setEffort("1", "8"), "1 を短縮");
            eq(d(9), p.task("4").planStart, "5 が金曜まで続くので 4 は月曜のまま");
        });
        run("終了日が手入力のタスクは期間を保って動く", () -> {
            Project p = project("A");
            leaf(p, "1", 16, "A", d(2));
            Task manual = leaf(p, "9", 0, null, d(4), "1");
            manual.effort = null;
            manual.planEnd = d(6);
            Rescheduler.recalc(p);
            eq(null, editor(p).setEffort("1", "24"), "1 を延長");
            eq(d(5), manual.planStart, "開始が 1 日後ろへ");
            eq(d(7), manual.planEnd, "終了も 1 日後ろへ(期間は保つ)");
        });
        run("親に付けた依存は子にも連動する", () -> {
            Project p = project("A", "B");
            leaf(p, "1", 16, "A", d(2));
            parent(p, "10", "1");
            leaf(p, "10.1", 8, "B", d(4));
            Rescheduler.recalc(p);
            eq(null, editor(p).setEffort("1", "24"), "1 を延長");
            eq(d(5), p.task("10.1").planStart, "10.1 は 1 日後ろへ");
            eq(d(5), p.task("10").planStart, "親は子から集計");
        });
        run("祝日を追加すると終了日が延び、後続もずれる", () -> {
            Project p = chain();
            Rescheduler.recalc(p);
            eq(null, new ResourceEditor(p).addHoliday("2026-11-03", "臨時休業"), "祝日追加");
            eq(d(4), p.task("1").planEnd, "1 は火曜が休みで水曜まで");
            eq(d(5), p.task("2").planStart, "2 は後ろへ");
            eq(d(6), p.task("3").planStart, "3 も後ろへ");
        });
        run("無関係なタスクの変更では動かない", () -> {
            Project p = chain();
            leaf(p, "20", 8, "B", d(2));
            Rescheduler.recalc(p);
            eq(null, editor(p).setEffort("20", "40"), "別の人のタスクを延長");
            eq(d(4), p.task("2").planStart, "2 は動かない");
            near(8, p.task("2").effort, "工数も不変");
        });
    }

    /** A さん: 1 (月〜火 16h) → 2 (水 8h) → 3 (木 8h)。B さんもいる。 */
    static Project chain() {
        Project p = project("A", "B");
        leaf(p, "1", 16, "A", d(2));
        leaf(p, "2", 8, "A", d(4), "1");
        leaf(p, "3", 8, "A", d(5), "2");
        Rescheduler.recalc(p);
        return p;
    }
}
