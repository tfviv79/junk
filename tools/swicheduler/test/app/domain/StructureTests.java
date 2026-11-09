package app.domain;

import static app.T.check;
import static app.T.eq;
import static app.T.near;
import static app.T.run;
import static app.domain.Fx.d;
import static app.domain.Fx.leaf;
import static app.domain.Fx.parent;
import static app.domain.Fx.project;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class StructureTests {
    private StructureTests() {}

    static void all() {
        System.out.println("[構造: WbsTree / Rollup / Dependencies]");
        run("ID は数字を数として比べ、親が先に並ぶ", () -> {
            List<String> ids = new ArrayList<>(List.of("2", "1.10", "1.2", "1", "1.2.1", "10", "1.1"));
            ids.sort(WbsTree::compareIds);
            eq(List.of("1", "1.1", "1.2", "1.2.1", "1.10", "2", "10"), ids, "並び順");
        });
        run("親は実在する最も近い祖先", () -> {
            Project p = project();
            Task a = parent(p, "1");
            Task b = leaf(p, "1.2.3", 1, null, null); // 1.2 は存在しない
            Task c = leaf(p, "1.1", 1, null, null);
            WbsTree tree = WbsTree.of(p.tasks);
            eq(a, tree.parent(b), "1.2.3 の親は 1");
            eq(1, tree.depth(b), "深さ");
            check(!tree.isLeaf(a) && tree.isLeaf(b) && tree.isLeaf(c), "葉の判定");
            eq(2, tree.descendants(a).size(), "子孫");
        });
        run("折りたたむと子孫が表示から消える", () -> {
            Project p = project();
            parent(p, "1");
            leaf(p, "1.1", 1, null, null);
            leaf(p, "1.1.1", 1, null, null);
            leaf(p, "2", 1, null, null);
            WbsTree tree = WbsTree.of(p.tasks);
            eq(4, tree.visible(Set.of()).size(), "すべて展開");
            eq(2, tree.visible(Set.of("1")).size(), "1 を折りたたむ");
            eq(3, tree.visible(Set.of("1.1")).size(), "1.1 を折りたたむ");
        });
        run("ID の採番と検証", () -> {
            Project p = project();
            leaf(p, "1", 1, null, null);
            leaf(p, "3", 1, null, null);
            leaf(p, "1.1", 1, null, null);
            eq("4", WbsTree.nextRootId(p.tasks), "次のルート");
            eq("1.2", WbsTree.nextChildId("1", p.tasks), "1 の次の子");
            eq("3.1", WbsTree.nextChildId("3", p.tasks), "3 の最初の子");
            check(WbsTree.isValidId("1.2.a") && !WbsTree.isValidId("1..2") && !WbsTree.isValidId("") && !WbsTree.isValidId("a b"),
                    "ID の形式");
        });
        run("親は子から自動計算される", () -> {
            Project p = project("A");
            Task par = parent(p, "1");
            Task c1 = leaf(p, "1.1", 8, "A", d(2));
            Task c2 = leaf(p, "1.2", 16, "A", d(3));
            c1.progress = 100;
            c1.actualStart = d(2);
            c1.actualEnd = d(2);
            c2.progress = 50;
            c2.actualStart = d(3);
            par.assignee = "A"; // 親に入れても計算で消える
            Rescheduler.recalc(p);
            near(24, par.effort, "工数の合計");
            eq(d(2), par.planStart, "最も早い開始");
            eq(d(4), par.planEnd, "最も遅い終了(1.2 は 3 日と 4 日)");
            eq((int) Math.round((8 * 100 + 16 * 50) / 24.0), par.progress, "工数で重みづけした進捗(四捨五入)");
            eq(null, par.assignee, "親に担当は付かない");
            eq(d(2), par.actualStart, "実績開始");
            eq(null, par.actualEnd, "未完了の子があれば実績終了なし");
            c2.progress = 100;
            c2.actualEnd = d(5);
            Rescheduler.recalc(p);
            eq(100, par.progress, "全部完了なら 100%");
            eq(d(5), par.actualEnd, "実績終了は最も遅い子");
        });
        run("親の実工数は子の合計。入力のない子は数えない", () -> {
            Project p = project("A");
            Task par = parent(p, "1");
            Task c1 = leaf(p, "1.1", 8, "A", d(2));
            Task c2 = leaf(p, "1.2", 8, "A", d(3));
            Rollup.apply(p);
            eq(null, par.actualEffort, "どの子も未入力なら未入力");
            c1.actualEffort = 6.5;
            Rollup.apply(p);
            near(6.5, par.actualEffort, "入力のある子だけ");
            c2.actualEffort = 10.0;
            Rollup.apply(p);
            near(16.5, par.actualEffort, "合計");
        });
        run("担当者での絞り込み: 条件に合う葉と、その親だけ残す", () -> {
            Project p = project("A", "B");
            parent(p, "1");
            leaf(p, "1.1", 8, "A", d(2));
            leaf(p, "1.2", 8, "B", d(2));
            parent(p, "2");
            leaf(p, "2.1", 8, "B", d(2));
            leaf(p, "3", 8, null, null);
            WbsTree tree = WbsTree.of(p.tasks);
            Set<Task> a = tree.withAncestors(t -> "A".equals(t.assignee));
            eq(List.of("1", "1.1"), tree.all().stream().filter(a::contains).map(t -> t.id).toList(), "A さん");
            Set<Task> b = tree.withAncestors(t -> "B".equals(t.assignee));
            eq(List.of("1", "1.2", "2", "2.1"), tree.all().stream().filter(b::contains).map(t -> t.id).toList(), "B さん");
            Set<Task> none = tree.withAncestors(t -> t.assignee == null);
            eq(List.of("3"), tree.all().stream().filter(none::contains).map(t -> t.id).toList(), "未割当");
            eq(List.of("1", "1.2"), tree.visible(Set.of()).stream().filter(b::contains).filter(t -> t.id.startsWith("1")).map(t -> t.id).toList(),
                    "表示行との組み合わせ");
        });
        run("依存: 親の依存は子孫に効き、循環は検出される", () -> {
            Project p = project("A");
            parent(p, "1");
            leaf(p, "1.1", 1, "A", d(2));
            parent(p, "2", "1");
            leaf(p, "2.1", 1, "A", d(5));
            WbsTree tree = WbsTree.of(p.tasks);
            eq(List.of("1"), Dependencies.effectivePreds(tree, p.task("2.1")).stream().map(t -> t.id).toList(),
                    "2.1 は親 2 の依存を引き継ぐ");
            check(!Dependencies.hasCycle(p), "循環なし");
            p.task("1.1").deps.add("2.1"); // 2.1 → 1 → 1.1 → 2.1
            check(Dependencies.hasCycle(p), "循環あり");
        });
    }
}
