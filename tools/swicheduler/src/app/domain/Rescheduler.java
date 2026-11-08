package app.domain;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 日付の再計算と、依存元の移動に合わせた依存先の連動。
 *
 * <ul>
 *   <li>{@link #recalc}: 担当・工数・開始日がそろったタスクの終了日を計算し、親を子から集計し直す。</li>
 *   <li>{@link #edit}: 変更を実行し、先行タスクの終了日が動いた分だけ後続タスクの開始日をずらす。
 *       ずらした結果が先行タスクの終了より前にならないよう、先行の終了の翌日を下限にする。</li>
 * </ul>
 */
public final class Rescheduler {

    private static final int MAX_PASSES = 200;

    private Rescheduler() {}

    /** 終了日が「開始日・担当・工数」から自動計算されるタスクか。 */
    public static boolean isEndDerived(Project p, WbsTree tree, Task t) {
        return tree.isLeaf(t) && t.assignee != null && p.member(t.assignee) != null
                && t.effort != null && t.planStart != null;
    }

    public static void recalc(Project p) {
        ResourceAllocator.Result r = ResourceAllocator.allocate(p);
        WbsTree tree = WbsTree.of(p.tasks);
        for (Task t : tree.all()) {
            if (isEndDerived(p, tree, t)) {
                LocalDate end = r.ends().get(t.id);
                if (end != null) {
                    t.planEnd = end;
                }
            }
        }
        Rollup.apply(p);
    }

    /** 変更前の日付を記録しておき、変更後に先行タスクの動きを後続タスクへ伝える。 */
    public static void edit(Project p, Runnable mutation) {
        recalc(p);
        Snapshot before = new Snapshot(starts(p), ends(p));
        mutation.run();
        settle(p, before);
    }

    private record Snapshot(Map<String, LocalDate> starts, Map<String, LocalDate> ends) { }

    private static Map<String, LocalDate> starts(Project p) {
        Map<String, LocalDate> m = new HashMap<>();
        for (Task t : p.tasks) {
            m.put(t.id, t.planStart);
        }
        return m;
    }

    private static Map<String, LocalDate> ends(Project p) {
        Map<String, LocalDate> m = new HashMap<>();
        for (Task t : p.tasks) {
            m.put(t.id, t.planEnd);
        }
        return m;
    }

    private static void settle(Project p, Snapshot before) {
        Set<String> shifted = new HashSet<>();
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            recalc(p);
            if (!shiftOnce(p, before, shifted)) {
                return;
            }
        }
    }

    private static boolean shiftOnce(Project p, Snapshot before, Set<String> shifted) {
        WbsTree tree = WbsTree.of(p.tasks);
        boolean moved = false;
        for (Task s : tree.all()) {
            if (tree.isLeaf(s) && s.planStart != null && tryShift(p, tree, s, before, shifted)) {
                moved = true;
                recalc(p);
            }
        }
        return moved;
    }

    private static boolean tryShift(Project p, WbsTree tree, Task s, Snapshot before, Set<String> shifted) {
        boolean wasShifted = shifted.contains(s.id);
        // 何度計算しても同じ結果になるよう、すでにずらしたタスクは「変更前」の日付を基準にする
        LocalDate baseStart = wasShifted ? before.starts().get(s.id) : s.planStart;
        LocalDate baseEnd = wasShifted ? before.ends().get(s.id) : s.planEnd;
        if (baseStart == null) {
            return false;
        }
        List<Task> preds = Dependencies.effectivePreds(tree, s);
        LocalDate candidate = null;
        for (Task pr : preds) {
            LocalDate was = before.ends().get(pr.id);
            LocalDate now = pr.planEnd;
            if (was == null || now == null || was.equals(now)) {
                continue;
            }
            LocalDate c = baseStart.plusDays(ResourceAllocator.days(was, now));
            if (candidate == null || c.isAfter(candidate)) {
                candidate = c;
            }
        }
        if (candidate == null) {
            return false;
        }
        for (Task pr : preds) { // どの先行タスクの終了よりも前には始めない
            if (pr.planEnd != null && pr.planEnd.plusDays(1).isAfter(candidate)) {
                candidate = pr.planEnd.plusDays(1);
            }
        }
        candidate = ResourceAllocator.nextWorkday(p, s.assignee, candidate);
        if (candidate.equals(s.planStart)) {
            return false;
        }
        long delta = ResourceAllocator.days(baseStart, candidate);
        boolean derived = isEndDerived(p, tree, s);
        s.planStart = candidate;
        if (!derived && baseEnd != null) {
            s.planEnd = baseEnd.plusDays(delta); // 終了日が手入力のタスクは、期間を保ったまま動かす
        }
        shifted.add(s.id);
        return true;
    }

    /**
     * target(親なら、その子孫の葉すべて)が、先行タスクの終了より前に始まっていたら後ろへずらす。
     * 依存を新しく作ったときに使う。
     */
    public static void enforce(Project p, Task target) {
        recalc(p);
        WbsTree tree = WbsTree.of(p.tasks);
        for (Task leaf : tree.leavesUnder(target)) {
            if (leaf.planStart == null) {
                continue;
            }
            LocalDate earliest = null;
            for (Task pr : Dependencies.effectivePreds(tree, leaf)) {
                if (pr.planEnd != null && (earliest == null || pr.planEnd.plusDays(1).isAfter(earliest))) {
                    earliest = pr.planEnd.plusDays(1);
                }
            }
            if (earliest != null && leaf.planStart.isBefore(earliest)) {
                LocalDate start = ResourceAllocator.nextWorkday(p, leaf.assignee, earliest);
                long delta = ResourceAllocator.days(leaf.planStart, start);
                boolean derived = isEndDerived(p, tree, leaf);
                leaf.planStart = start;
                if (!derived && leaf.planEnd != null) {
                    leaf.planEnd = leaf.planEnd.plusDays(delta);
                }
                recalc(p);
            }
        }
    }
}
