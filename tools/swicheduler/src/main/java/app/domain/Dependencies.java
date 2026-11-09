package app.domain;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 依存関係(先行タスク)の計算。親タスクに付けた依存は、その子孫すべてに適用される。 */
public final class Dependencies {

    private Dependencies() {}

    /** t が待つべき先行タスク: t 自身の依存 + 祖先の依存。 */
    public static List<Task> effectivePreds(WbsTree tree, Task t) {
        Set<Task> result = new LinkedHashSet<>();
        for (Task x = t; x != null; x = tree.parent(x)) {
            for (String id : x.deps) {
                Task p = tree.byId(id);
                if (p != null && p != t) {
                    result.add(p);
                }
            }
        }
        return new ArrayList<>(result);
    }

    /** 依存関係(と、親が子から決まる関係)に循環があるか。 */
    public static boolean hasCycle(Project project) {
        WbsTree tree = WbsTree.of(project.tasks);
        Map<Task, List<Task>> next = new HashMap<>(); // 先行 → 後続
        for (Task x : tree.all()) {
            for (Task pred : effectivePreds(tree, x)) {
                next.computeIfAbsent(pred, k -> new ArrayList<>()).add(x);
            }
            for (Task c : tree.children(x)) {
                next.computeIfAbsent(c, k -> new ArrayList<>()).add(x);
            }
        }
        Set<Task> done = new HashSet<>();
        Set<Task> onPath = new HashSet<>();
        for (Task t : tree.all()) {
            if (visit(t, next, done, onPath)) {
                return true;
            }
        }
        return false;
    }

    private static boolean visit(Task t, Map<Task, List<Task>> next, Set<Task> done, Set<Task> onPath) {
        if (onPath.contains(t)) {
            return true;
        }
        if (!done.add(t)) {
            return false;
        }
        onPath.add(t);
        for (Task n : next.getOrDefault(t, List.of())) {
            if (visit(n, next, done, onPath)) {
                return true;
            }
        }
        onPath.remove(t);
        return false;
    }
}
