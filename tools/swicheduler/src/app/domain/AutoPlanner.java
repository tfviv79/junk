package app.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 空いている項目(担当・予定開始日・予定終了日)を自動で埋める。
 *
 * <p>対象は「タスク名と工数があり、未完了(進捗 100% でなく実績終了日もない)」の葉タスク。
 * 担当者の日ごとの稼働時間(祝日・個別調整を含む)から、すでに割り当て済みのタスクが使っている分を引いた
 * 残りの範囲で工数を割り当てる。1 日の稼働時間は超えない。
 *
 * <p>稼働は細切れにしない: タスクは、稼働日が途切れずに続く(別のタスクで埋まった稼働日をまたがない)
 * 最も早い開始日に置く。担当が空なら、終了が最も早くなる担当者を選ぶ(同じなら、同じ親の別タスクや
 * 先行タスクの担当者を優先し、次に割り当て工数が少ない人)。依存関係があれば先行タスクの終了後に置く。
 */
public final class AutoPlanner {

    /** @param filled 埋めたタスクの ID  @param skipped 埋められなかったタスクの ID → 理由 */
    public record Result(List<String> filled, Map<String, String> skipped) { }

    private record Placement(LocalDate start, LocalDate end, TreeMap<LocalDate, Double> alloc) { }

    private record Candidate(Member member, Placement placement, boolean preferred, double load, int index) { }

    private AutoPlanner() {}

    public static Result fill(Project p, LocalDate baseDate) {
        Rescheduler.recalc(p);
        WbsTree tree = WbsTree.of(p.tasks);

        List<Task> targets = new ArrayList<>();
        for (Task t : tree.all()) {
            boolean named = t.name != null && !t.name.isBlank();
            boolean hasEffort = t.effort != null && t.effort > ResourceAllocator.EPS;
            if (tree.isLeaf(t) && named && hasEffort && !t.isComplete()
                    && (t.assignee == null || t.planStart == null)) { // 終了日は工数から決まる
                targets.add(t);
            }
        }

        // すでに割り当て済みのタスクが使っている稼働時間
        Map<String, TreeMap<LocalDate, Double>> used = new HashMap<>();
        for (Map.Entry<String, TreeMap<LocalDate, Double>> e : ResourceAllocator.allocate(p).memberLoad().entrySet()) {
            used.put(e.getKey(), new TreeMap<>(e.getValue()));
        }
        Map<String, Double> assigned = new HashMap<>();
        for (Task t : tree.all()) {
            if (tree.isLeaf(t) && t.assignee != null && t.effort != null && !t.isComplete()) {
                assigned.merge(t.assignee, t.effort, Double::sum);
            }
        }

        List<String> filled = new ArrayList<>();
        Map<String, String> skipped = new LinkedHashMap<>();
        LocalDate limit = baseDate.plusDays(ResourceAllocator.HORIZON_DAYS);
        List<Task> remaining = new ArrayList<>(targets);

        while (!remaining.isEmpty()) {
            Task t = nextReady(tree, remaining);
            remaining.remove(t);

            List<Member> candidates = new ArrayList<>();
            if (t.assignee != null) {
                Member m = p.member(t.assignee);
                if (m == null) {
                    skipped.put(t.id, "担当者「" + t.assignee + "」が登録されていません");
                    continue;
                }
                candidates.add(m);
            } else {
                candidates.addAll(p.members);
                if (candidates.isEmpty()) {
                    skipped.put(t.id, "担当者が登録されていません");
                    continue;
                }
            }

            boolean fixedStart = t.planStart != null;
            LocalDate earliest = baseDate;
            Set<String> preferred = new HashSet<>();
            for (Task pr : Dependencies.effectivePreds(tree, t)) {
                if (pr.planEnd != null && pr.planEnd.plusDays(1).isAfter(earliest)) {
                    earliest = pr.planEnd.plusDays(1);
                }
                if (pr.assignee != null) {
                    preferred.add(pr.assignee);
                }
            }
            Task parent = tree.parent(t);
            if (parent != null) {
                for (Task sib : tree.children(parent)) {
                    if (sib != t && sib.assignee != null) {
                        preferred.add(sib.assignee);
                    }
                }
            }
            if (fixedStart) {
                earliest = t.planStart;
            }

            List<Candidate> options = new ArrayList<>();
            for (int i = 0; i < candidates.size(); i++) {
                Member m = candidates.get(i);
                TreeMap<LocalDate, Double> u = used.computeIfAbsent(m.name, k -> new TreeMap<>());
                Placement pl = place(p, m, t.effort, earliest, fixedStart, u, limit);
                if (pl != null) {
                    options.add(new Candidate(m, pl, preferred.contains(m.name),
                            assigned.getOrDefault(m.name, 0.0), i));
                }
            }
            if (options.isEmpty()) {
                skipped.put(t.id, "稼働できる日が見つかりません(担当者の勤務曜日・稼働時間を確認してください)");
                continue;
            }
            Candidate best = options.stream().min(Comparator
                    .comparing((Candidate c) -> c.placement().end())
                    .thenComparing(c -> !c.preferred())
                    .thenComparingDouble(Candidate::load)
                    .thenComparingInt(Candidate::index)).get();

            t.assignee = best.member().name;
            t.planStart = best.placement().start();
            t.planEnd = best.placement().end();
            TreeMap<LocalDate, Double> u = used.get(best.member().name);
            for (Map.Entry<LocalDate, Double> e : best.placement().alloc().entrySet()) {
                u.merge(e.getKey(), e.getValue(), Double::sum);
            }
            assigned.merge(best.member().name, t.effort, Double::sum);
            Rollup.apply(p); // 親が先行タスクになっていても、確定した終了日で判断できるように
            filled.add(t.id);
        }
        Rescheduler.recalc(p);
        return new Result(filled, skipped);
    }

    /** 先行タスク(の子孫を含む)がまだ未配置のものを後回しにして、次に置くタスクを選ぶ。 */
    private static Task nextReady(WbsTree tree, List<Task> remaining) {
        for (Task t : remaining) {
            boolean ready = true;
            for (Task pr : Dependencies.effectivePreds(tree, t)) {
                if (remaining.contains(pr) || tree.descendants(pr).stream().anyMatch(remaining::contains)) {
                    ready = false;
                    break;
                }
            }
            if (ready) {
                return t;
            }
        }
        return remaining.get(0); // 循環などで決まらないときは先頭
    }

    private static Placement place(Project p, Member m, double effort, LocalDate earliest, boolean fixedStart,
            TreeMap<LocalDate, Double> used, LocalDate limit) {
        double eps = ResourceAllocator.EPS;
        if (fixedStart) { // 開始日が決まっている: その日から、空いている稼働を順に使う(途切れても仕方ない)
            TreeMap<LocalDate, Double> alloc = new TreeMap<>();
            double remaining = effort;
            LocalDate end = earliest;
            for (LocalDate d = earliest; remaining > eps && d.isBefore(limit); d = d.plusDays(1)) {
                double free = p.capacity(m, d) - used.getOrDefault(d, 0.0);
                if (free > eps) {
                    double take = Math.min(free, remaining);
                    alloc.put(d, take);
                    remaining -= take;
                    end = d;
                }
            }
            return remaining > eps ? null : new Placement(earliest, end, alloc);
        }
        LocalDate s = earliest;
        while (s.isBefore(limit)) {
            LocalDate start = s; // 空きのある最初の日
            while (start.isBefore(limit) && p.capacity(m, start) - used.getOrDefault(start, 0.0) <= eps) {
                start = start.plusDays(1);
            }
            if (!start.isBefore(limit)) {
                return null;
            }
            TreeMap<LocalDate, Double> alloc = new TreeMap<>();
            double remaining = effort;
            LocalDate end = start;
            LocalDate gap = null;
            for (LocalDate d = start; remaining > eps && d.isBefore(limit); d = d.plusDays(1)) {
                double cap = p.capacity(m, d);
                if (cap <= eps) {
                    continue; // 休みの日はまたいでよい
                }
                double free = cap - used.getOrDefault(d, 0.0);
                if (free <= eps) {
                    gap = d; // 稼働日なのに他のタスクで埋まっている = 途切れる
                    break;
                }
                double take = Math.min(free, remaining);
                alloc.put(d, take);
                remaining -= take;
                end = d;
            }
            if (gap == null) {
                return remaining > eps ? null : new Placement(start, end, alloc);
            }
            s = gap.plusDays(1); // この開始日では途切れるので、埋まっている日の後ろから探し直す
        }
        return null;
    }
}
