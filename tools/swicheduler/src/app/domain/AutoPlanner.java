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
 * 各タスクは開始日から担当者の稼働時間いっぱいを使うので({@link ResourceAllocator#soloProfile})、
 * すでに割り当て済みのタスクと合わせて、どの日も担当者の稼働時間を超えない最も早い開始日に置く。
 * タスクは稼働日が途切れずに続く(別のタスクで埋まった日をまたがない)。小さなタスクは、
 * 合計が稼働時間に収まる限り同じ日に並べる。
 *
 * <p>担当が空なら、終了が最も早くなる担当者を選ぶ(同じなら、同じ親の別タスクや先行タスクの担当者を優先し、
 * 次に割り当て工数が少ない人)。依存関係があれば先行タスクの終了後に置く。開始日が決まっているタスクは
 * 開始日を動かさず、その日に超過しない担当者を優先する。
 */
public final class AutoPlanner {

    /** @param filled 埋めたタスクの ID  @param skipped 埋められなかったタスクの ID → 理由 */
    public record Result(List<String> filled, Map<String, String> skipped) { }

    private record Placement(LocalDate start, LocalDate end, TreeMap<LocalDate, Double> alloc, boolean fits) { }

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
                    .comparing((Candidate c) -> !c.placement().fits()) // 稼働超過にならない配置を優先
                    .thenComparing(c -> c.placement().end())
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

    /**
     * m さんに effort を置く場所を探す。開始日が決まっていれば(fixedStart)その日から、そうでなければ
     * earliest 以降で、どの日も稼働時間を超えない最も早い稼働日から。置けなければ null。
     */
    private static Placement place(Project p, Member m, double effort, LocalDate earliest, boolean fixedStart,
            TreeMap<LocalDate, Double> used, LocalDate limit) {
        if (fixedStart) {
            ResourceAllocator.Profile pr = ResourceAllocator.soloProfile(p, m, earliest, effort);
            return pr.complete() ? new Placement(earliest, pr.end(), pr.hours(), fits(p, m, pr.hours(), used)) : null;
        }
        for (LocalDate s = earliest; s.isBefore(limit); s = s.plusDays(1)) {
            if (p.capacity(m, s) <= ResourceAllocator.EPS) {
                continue; // 休みの日からは始めない
            }
            ResourceAllocator.Profile pr = ResourceAllocator.soloProfile(p, m, s, effort);
            if (!pr.complete()) {
                return null;
            }
            if (fits(p, m, pr.hours(), used)) {
                return new Placement(s, pr.end(), pr.hours(), true);
            }
        }
        return null;
    }

    /** すでに割り当て済みの時間(used)に加えても、どの日も稼働時間を超えないか。 */
    private static boolean fits(Project p, Member m, TreeMap<LocalDate, Double> hours, TreeMap<LocalDate, Double> used) {
        for (Map.Entry<LocalDate, Double> e : hours.entrySet()) {
            double total = used.getOrDefault(e.getKey(), 0.0) + e.getValue();
            if (Workload.isOver(total, p.capacity(m, e.getKey()))) {
                return false;
            }
        }
        return true;
    }
}
