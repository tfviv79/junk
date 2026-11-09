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

import java.util.List;

final class EditorTests {
    private EditorTests() {}

    static void all() {
        System.out.println("[編集操作: WbsEditor]");
        run("親タスクの値は編集できない", () -> {
            Project p = project("A");
            parent(p, "1");
            leaf(p, "1.1", 8, "A", d(2));
            WbsEditor e = editor(p);
            check(e.setEffort("1", "5") != null, "工数");
            check(e.setAssignee("1", "A") != null, "担当");
            check(e.setPlanStart("1", "2026-11-02") != null, "開始");
            check(e.setPlanEnd("1", "2026-11-02") != null, "終了");
            check(e.setProgress("1", "50") != null, "進捗");
            eq(null, e.setName("1", "名前だけは変えられる"), "名前");
        });
        run("子のないタスクに子を追加すると、担当・工数・予定・進捗が子へ移る", () -> {
            Project p = project("A");
            Task t = leaf(p, "1", 16, "A", d(2));
            t.progress = 50;
            t.actualStart = d(2);
            Task child = editor(p).addChild("1");
            eq("1.1", child.id, "子の ID");
            eq("A", child.assignee, "担当が子へ移る");
            eq(null, p.task("1").assignee, "親の担当は外れる");
            near(16, child.effort, "工数も子へ");
            eq(d(2), child.planStart, "予定開始も子へ");
            eq(d(3), child.planEnd, "予定終了も子へ");
            eq(50, child.progress, "進捗も子へ");
            near(16, p.task("1").effort, "親の工数は子の合計");
            eq(d(3), p.task("1").planEnd, "親の終了は子から集計");
            Task second = editor(p).addChild("1");
            eq("1.2", second.id, "2 つ目の子");
            eq(null, second.assignee, "2 つ目は空");
            eq(null, second.effort, "工数なし");
            near(16, p.task("1").effort, "親の工数は変わらない");
        });
        run("タスクを分割する(工数・担当・進捗・日程)", () -> {
            Project p = project("A");
            Task t = leaf(p, "1", 20, "A", d(2));
            t.progress = 50;
            t.actualStart = d(2);
            eq(null, editor(p).splitTask("1", 2), "分割");
            Task c1 = p.task("1.1");
            Task c2 = p.task("1.2");
            eq("タスク1 (1/2)", c1.name, "子の名前");
            near(10, c1.effort, "工数を均等に");
            near(10, c2.effort, "工数を均等に");
            eq("A", c1.assignee, "担当を引き継ぐ");
            eq("A", c2.assignee, "担当を引き継ぐ");
            eq(100, c1.progress, "完了済みの 10h は前の子へ");
            eq(0, c2.progress, "後の子は未着手");
            eq(d(2), c1.actualStart, "実績開始は着手済みの子へ");
            eq(d(3), c1.planEnd, "1.1: 月 8h + 火 2h");
            eq(d(4), c2.planStart, "1.2 は前の子の終了後(水曜)から");
            eq(d(5), c2.planEnd, "1.2: 水 8h + 木 2h");
            near(20, p.task("1").effort, "親の工数は元のまま");
            eq(50, p.task("1").progress, "親の進捗は 50%");
            eq(null, p.task("1").assignee, "親に担当はない");
            check(editor(p).splitTask("1", 2) != null, "親は分割できない");
            check(editor(p).splitTask("1.1", 1) != null, "分割数は 2 以上");
        });
        run("3 分割は端数を最後の子に寄せて合計を保つ", () -> {
            Project p = project("A");
            leaf(p, "1", 10, "A", d(2));
            editor(p).splitTask("1", 3);
            double sum = p.task("1.1").effort + p.task("1.2").effort + p.task("1.3").effort;
            near(10, sum, "合計");
            near(3.33, p.task("1.1").effort, "1 つ目");
            near(3.34, p.task("1.3").effort, "最後");
        });
        run("実工数: 葉だけ入力でき、親は合計。日程には影響しない", () -> {
            Project p = project("A");
            leaf(p, "1", 16, "A", d(2));
            WbsEditor e = editor(p);
            eq(null, e.setActualEffort("1", "20"), "入力");
            near(20, p.task("1").actualEffort, "反映");
            eq(d(3), p.task("1").planEnd, "予定終了は変わらない");
            check(e.setActualEffort("1", "abc") != null && e.setActualEffort("1", "-1") != null, "文字と負の値は拒否");
            eq(null, e.setActualEffort("1", ""), "空にすると未入力");
            eq(null, p.task("1").actualEffort, "未入力");
            e.setActualEffort("1", "20");
            Task child = e.addChild("1");
            near(20, child.actualEffort, "子へ移る");
            near(20, p.task("1").actualEffort, "親は子の合計");
            check(e.setActualEffort("1", "5") != null, "親は編集不可");
        });
        run("分割すると実工数は工数の比率で配られ、合計が保たれる", () -> {
            Project p = project("A");
            Task t = leaf(p, "1", 30, "A", d(2));
            t.actualEffort = 10.0;
            eq(null, editor(p).splitTask("1", 3), "3 分割");
            double sum = p.task("1.1").actualEffort + p.task("1.2").actualEffort + p.task("1.3").actualEffort;
            near(10, sum, "合計");
            near(3.33, p.task("1.1").actualEffort, "1 つ目");
        });
        run("進捗と実績が連動する", () -> {
            Project p = project("A");
            leaf(p, "1", 8, "A", d(2));
            WbsEditor e = editor(p); // 今日 = 11/9
            eq(null, e.setProgress("1", "30%"), "30%");
            eq(d(9), p.task("1").actualStart, "進捗が付くと実績開始が今日で入る");
            eq(null, p.task("1").actualEnd, "終了はまだ");
            eq(null, e.setProgress("1", "100"), "100%");
            eq(d(9), p.task("1").actualEnd, "100% で実績終了が今日で入る");
            check(p.task("1").isComplete(), "完了");
            eq(null, e.setProgress("1", "80"), "80% に戻す");
            eq(null, p.task("1").actualEnd, "実績終了は消える");
            check(e.setActualEnd("1", "2026-11-06") != null, "実績開始(11/9)より前の実績終了は拒否");
            eq(null, e.setActualEnd("1", "2026-11-10"), "実績終了を入れる");
            eq(100, p.task("1").progress, "進捗は 100%");
            eq(null, e.setActualEnd("1", ""), "実績終了を消す");
            eq(99, p.task("1").progress, "100% だった進捗は 99% に戻る");
            check(e.setProgress("1", "150") != null && e.setProgress("1", "abc") != null, "範囲外と文字は拒否");
            check(e.setActualStart("1", "2026-13-01") != null, "不正な日付は拒否");
        });
        run("予定終了日: 自動計算のタスクは編集不可、手入力のタスクは編集できる", () -> {
            Project p = project("A");
            leaf(p, "1", 8, "A", d(2));
            Task m = leaf(p, "2", 8, null, d(2));
            m.effort = null;
            check(editor(p).setPlanEnd("1", "2026-11-05") != null, "自動計算のタスク");
            eq(null, editor(p).setPlanEnd("2", "2026-11-05"), "手入力のタスク");
            eq(d(5), p.task("2").planEnd, "反映");
            check(editor(p).setPlanEnd("2", "2026-11-01") != null, "開始より前は拒否");
        });
        run("依存の検証と、依存を作ったときの後ろへのずらし", () -> {
            Project p = project("A", "B");
            leaf(p, "1", 16, "A", d(2));
            leaf(p, "2", 8, "B", d(2));
            parent(p, "3");
            leaf(p, "3.1", 8, "B", d(9));
            WbsEditor e = editor(p);
            check(e.setDeps("2", "2") != null, "自分自身");
            check(e.setDeps("2", "99") != null, "存在しない ID");
            check(e.setDeps("3", "3.1") != null, "親子間");
            eq(null, e.setDeps("2", "1"), "正常な依存");
            eq(d(4), p.task("2").planStart, "1 の終了(火曜)の後ろ = 水曜へずれる");
            check(e.setDeps("1", "2") != null, "循環");
            eq(List.of(), p.task("1").deps, "循環した依存は設定されない");
        });
        run("バー間のドラッグで依存を作る(addDependency)", () -> {
            Project p = project("A", "B");
            leaf(p, "1", 16, "A", d(2));
            leaf(p, "2", 8, "B", d(2));
            eq(null, editor(p).addDependency("1", "2"), "1 → 2");
            eq(List.of("1"), p.task("2").deps, "2 は 1 に依存");
            eq(d(4), p.task("2").planStart, "2 は 1 の後ろへ");
            eq(null, editor(p).addDependency("1", "2"), "同じ依存を重ねても何も起きない");
            eq(1, p.task("2").deps.size(), "重複しない");
            check(editor(p).addDependency("2", "1") != null, "逆向きは循環で拒否");
        });
        run("ID を変更すると子孫と依存が追随する。重複は拒否", () -> {
            Project p = project("A");
            parent(p, "1");
            leaf(p, "1.1", 8, "A", d(2));
            leaf(p, "2", 8, "A", d(3), "1.1");
            WbsEditor e = editor(p);
            eq(null, e.setId("1", "7"), "1 → 7");
            check(p.task("7") != null && p.task("7.1") != null && p.task("1") == null, "子の ID も変わる");
            eq(List.of("7.1"), p.task("2").deps, "依存先も付け替わる");
            check(e.setId("2", "7") != null, "重複");
            check(e.setId("2", "a..b") != null, "不正な形式");
        });
        run("バーの移動・伸縮(ガント上の操作)", () -> {
            Project p = project("A");
            leaf(p, "1", 8, "A", d(2));
            WbsEditor e = editor(p);
            eq(null, e.resizeEnd("1", d(4)), "右端を水曜へ");
            near(24, p.task("1").effort, "工数 = 月〜水の稼働時間");
            eq(d(4), p.task("1").planEnd, "終了");
            eq(null, e.resizeStart("1", d(3)), "左端を火曜へ");
            near(16, p.task("1").effort, "工数 = 火〜水");
            eq(d(3), p.task("1").planStart, "開始");
            eq(d(4), p.task("1").planEnd, "終了は動かない");
            eq(null, e.moveTask("1", d(7)), "土曜へ移動");
            eq(d(9), p.task("1").planStart, "稼働日(月曜)に寄せる");
            eq(d(10), p.task("1").planEnd, "終了は計算し直し");
            Task m = leaf(p, "2", 0, null, d(2));
            m.effort = null;
            m.planEnd = d(3);
            eq(null, e.resizeEnd("2", d(6)), "担当なしの右端");
            eq(d(6), m.planEnd, "終了日がそのまま変わる");
        });
        run("削除は子孫も消し、依存を外す", () -> {
            Project p = project("A");
            parent(p, "1");
            leaf(p, "1.1", 8, "A", d(2));
            leaf(p, "2", 8, "A", d(3), "1.1");
            eq(1, editor(p).countCollateral(List.of("1")), "巻き込まれる子孫");
            editor(p).removeTasks(List.of("1"));
            eq(1, p.tasks.size(), "残るのは 2 だけ");
            eq(List.of(), p.task("2").deps, "依存も外れる");
        });
    }
}
