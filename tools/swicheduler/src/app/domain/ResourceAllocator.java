package app.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 担当者の稼働時間に基づいて、タスクの工数を日ごとの時間に割り当てる。
 *
 * <p>各タスクは「単独で」処理する: 開始日から、担当者のその日の稼働時間いっぱいを使って工数を消化し、
 * 最後に稼働した日が終了日になる(休日・個別調整の休みの日は飛ばす)。他のタスクの影響は受けないので、
 * 同じ担当者のタスクが重なれば、その日の合計が稼働時間を超える(= 稼働超過。{@link Workload} が検出する)。
 */
public final class ResourceAllocator {

    public static final double EPS = 1e-9;
    public static final int HORIZON_DAYS = 3660;

    /**
     * @param hours    日付 → その日に割り当てた時間
     * @param end      最後に稼働する日(工数 0 なら開始日)
     * @param complete 工数をすべて割り当てられたか(稼働日がなければ false)
     */
    public record Profile(TreeMap<LocalDate, Double> hours, LocalDate end, boolean complete) { }

    /**
     * @param profiles   タスク ID → (日付 → その日に割り当てた時間)
     * @param memberLoad 担当者名 → (日付 → その日の割り当て合計)
     * @param ends       タスク ID → 最後に稼働する日(終了日)
     */
    public record Result(Map<String, TreeMap<LocalDate, Double>> profiles,
                         Map<String, TreeMap<LocalDate, Double>> memberLoad,
                         Map<String, LocalDate> ends) { }

    private ResourceAllocator() {}

    /** start から、担当者の稼働時間いっぱいを使って effort を消化したときの、日ごとの時間。 */
    public static Profile soloProfile(Project p, Member m, LocalDate start, double effort) {
        TreeMap<LocalDate, Double> hours = new TreeMap<>();
        if (effort <= EPS) {
            return new Profile(hours, start, true);
        }
        double remaining = effort;
        LocalDate day = start;
        LocalDate end = start;
        for (int i = 0; i < HORIZON_DAYS && remaining > EPS; i++) {
            double cap = p.capacity(m, day);
            if (cap > EPS) {
                double take = Math.min(cap, remaining);
                hours.put(day, take);
                remaining -= take;
                end = day;
            }
            day = day.plusDays(1);
        }
        return new Profile(hours, end, remaining <= EPS);
    }

    public static Result allocate(Project p) {
        WbsTree tree = WbsTree.of(p.tasks);
        Map<String, TreeMap<LocalDate, Double>> profiles = new HashMap<>();
        Map<String, TreeMap<LocalDate, Double>> loads = new HashMap<>();
        Map<String, LocalDate> ends = new HashMap<>();
        for (Task t : tree.all()) {
            Member m = p.member(t.assignee);
            if (!tree.isLeaf(t) || m == null || t.effort == null || t.planStart == null) {
                continue;
            }
            Profile pr = soloProfile(p, m, t.planStart, t.effort);
            profiles.put(t.id, pr.hours());
            TreeMap<LocalDate, Double> load = loads.computeIfAbsent(m.name, k -> new TreeMap<>());
            pr.hours().forEach((d, h) -> load.merge(d, h, Double::sum));
            if (pr.complete()) {
                ends.put(t.id, pr.end());
            }
        }
        return new Result(profiles, loads, ends);
    }

    /** from〜to(両端を含む)の稼働時間の合計。 */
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
