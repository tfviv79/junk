package app.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 担当者の稼働時間に基づいて、タスクの工数を日ごとに割り当てる。
 *
 * <p>担当者ごとに、開始日の早い順(同じなら ID 順)にタスクを 1 つずつ処理する。各タスクは開始日から、
 * その日の稼働時間のうち「先に処理したタスクが使った残り」を使って工数を消化し、最後に稼働した日が終了日になる。
 * したがって、担当者の 1 日の稼働時間を超えて割り当てることはない。
 */
public final class ResourceAllocator {

    public static final double EPS = 1e-9;
    public static final int HORIZON_DAYS = 3660;

    /**
     * @param profiles   タスク ID → (日付 → その日に割り当てた時間)
     * @param memberLoad 担当者名 → (日付 → その日の割り当て合計)
     * @param ends       タスク ID → 最後に稼働する日(終了日)
     */
    public record Result(Map<String, TreeMap<LocalDate, Double>> profiles,
                         Map<String, TreeMap<LocalDate, Double>> memberLoad,
                         Map<String, LocalDate> ends) { }

    private ResourceAllocator() {}

    public static Result allocate(Project p) {
        WbsTree tree = WbsTree.of(p.tasks);
        Map<String, List<Task>> byMember = new LinkedHashMap<>();
        for (Task t : tree.all()) {
            if (tree.isLeaf(t) && t.assignee != null && t.effort != null && t.planStart != null
                    && p.member(t.assignee) != null) {
                byMember.computeIfAbsent(t.assignee, k -> new ArrayList<>()).add(t);
            }
        }
        Map<String, TreeMap<LocalDate, Double>> profiles = new HashMap<>();
        Map<String, TreeMap<LocalDate, Double>> loads = new HashMap<>();
        Map<String, LocalDate> ends = new HashMap<>();

        for (Map.Entry<String, List<Task>> e : byMember.entrySet()) {
            Member m = p.member(e.getKey());
            TreeMap<LocalDate, Double> load = new TreeMap<>();
            loads.put(m.name, load);
            List<Task> list = e.getValue();
            list.sort(Comparator.comparing((Task t) -> t.planStart)); // 安定ソート: 同じ開始日は ID 順のまま
            for (Task t : list) {
                TreeMap<LocalDate, Double> profile = new TreeMap<>();
                profiles.put(t.id, profile);
                if (t.effort <= EPS) {
                    ends.put(t.id, t.planStart); // 工数 0 は開始日に終わる
                    continue;
                }
                double remaining = t.effort;
                LocalDate day = t.planStart;
                for (int i = 0; i < HORIZON_DAYS && remaining > EPS; i++) {
                    double free = p.capacity(m, day) - load.getOrDefault(day, 0.0);
                    if (free > EPS) {
                        double take = Math.min(free, remaining);
                        profile.put(day, take);
                        load.merge(day, take, Double::sum);
                        remaining -= take;
                        if (remaining <= EPS) {
                            ends.put(t.id, day);
                        }
                    }
                    day = day.plusDays(1);
                }
            }
        }
        return new Result(profiles, loads, ends);
    }

    /** from〜to(両端を含む)の稼働時間の合計(他のタスクの割り当ては考慮しない)。 */
    public static double capacityBetween(Project p, Member m, LocalDate from, LocalDate to) {
        double sum = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            sum += p.capacity(m, d);
        }
        return sum;
    }

    /** date 以降で、担当者の稼働がある最初の日(なければ date のまま)。 */
    public static LocalDate nextWorkday(Project p, String assignee, LocalDate date) {
        Member m = p.member(assignee);
        if (m == null) {
            return date;
        }
        LocalDate d = date;
        for (int i = 0; i < HORIZON_DAYS; i++) {
            if (p.capacity(m, d) > EPS) {
                return d;
            }
            d = d.plusDays(1);
        }
        return date;
    }

    static long days(LocalDate from, LocalDate to) {
        return ChronoUnit.DAYS.between(from, to);
    }
}
