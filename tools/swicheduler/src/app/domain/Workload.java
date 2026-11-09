package app.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * 担当者別の稼働(タスク × 日の時間)と、稼働超過の検出。
 * 超過 = その日の担当者のタスクの合計時間が、その日の稼働時間(祝日・個別調整を反映)を超えていること。
 */
public final class Workload {

    /** @param hours 日ごとの時間(Grid の dates と同じ順) */
    public record TaskRow(Task task, double[] hours) { }

    /**
     * @param member     担当者名(未割当のグループは null)
     * @param capacity   日ごとの稼働時間
     * @param load       日ごとの割り当て合計
     * @param totalEffort 担当するタスクの工数の合計
     */
    public record Group(String member, double[] capacity, double[] load, double totalEffort, List<TaskRow> tasks) {
        public boolean isOver(int day) {
            return Workload.isOver(load[day], capacity[day]);
        }

        public int overDays() {
            int n = 0;
            for (int i = 0; i < load.length; i++) {
                if (isOver(i)) {
                    n++;
                }
            }
            return n;
        }
    }

    public record Grid(List<LocalDate> dates, List<Group> groups) { }

    private static final int MAX_DAYS = 730;

    private Workload() {}

    public static boolean isOver(double load, double capacity) {
        return load > capacity + ResourceAllocator.EPS;
    }

    /**
     * 担当者ごとに、担当しているタスク(工数のある葉)の日ごとの稼働時間を並べる。
     * 日付の範囲は、割り当てのある日と今日を含む(前後に少し余白)。最後に「未割当」の未完了タスクを置く。
     */
    public static Grid compute(Project p, LocalDate today) {
        ResourceAllocator.Result r = ResourceAllocator.allocate(p);
        WbsTree tree = WbsTree.of(p.tasks);

        LocalDate from = today;
        LocalDate to = today;
        for (TreeMap<LocalDate, Double> profile : r.profiles().values()) {
            if (!profile.isEmpty()) {
                from = profile.firstKey().isBefore(from) ? profile.firstKey() : from;
                to = profile.lastKey().isAfter(to) ? profile.lastKey() : to;
            }
        }
        from = from.minusDays(1);
        to = to.plusDays(7);
        int n = (int) Math.min(MAX_DAYS, ChronoUnit.DAYS.between(from, to) + 1);
        List<LocalDate> dates = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            dates.add(from.plusDays(i));
        }

        List<Group> groups = new ArrayList<>();
        for (Member m : p.members) {
            double[] capacity = new double[n];
            double[] load = new double[n];
            Map<LocalDate, Double> memberLoad = r.memberLoad().getOrDefault(m.name, new TreeMap<>());
            for (int i = 0; i < n; i++) {
                capacity[i] = p.capacity(m, dates.get(i));
                load[i] = memberLoad.getOrDefault(dates.get(i), 0.0);
            }
            List<Task> tasks = new ArrayList<>();
            double total = 0;
            for (Task t : tree.all()) {
                if (tree.isLeaf(t) && m.name.equals(t.assignee) && t.effort != null) {
                    tasks.add(t);
                    total += t.effort;
                }
            }
            tasks.sort(Comparator.comparing((Task t) -> t.planStart == null ? LocalDate.MAX : t.planStart));
            List<TaskRow> rows = new ArrayList<>();
            for (Task t : tasks) {
                rows.add(new TaskRow(t, hoursOf(r.profiles().get(t.id), dates)));
            }
            groups.add(new Group(m.name, capacity, load, total, rows));
        }

        List<TaskRow> unassigned = new ArrayList<>();
        double unassignedTotal = 0;
        for (Task t : tree.all()) {
            if (tree.isLeaf(t) && t.assignee == null && t.effort != null && t.effort > 0 && !t.isComplete()) {
                unassigned.add(new TaskRow(t, new double[n]));
                unassignedTotal += t.effort;
            }
        }
        if (!unassigned.isEmpty()) {
            groups.add(new Group(null, new double[n], new double[n], unassignedTotal, unassigned));
        }
        return new Grid(dates, groups);
    }

    private static double[] hoursOf(Map<LocalDate, Double> profile, List<LocalDate> dates) {
        double[] h = new double[dates.size()];
        if (profile != null) {
            for (int i = 0; i < h.length; i++) {
                h[i] = profile.getOrDefault(dates.get(i), 0.0);
            }
        }
        return h;
    }

    /** 稼働超過の日に作業時間が割り当てられているタスクの ID(WBS で担当者を赤くするのに使う)。 */
    public static Set<String> overloadedTaskIds(Project p) {
        ResourceAllocator.Result r = ResourceAllocator.allocate(p);
        Set<String> ids = new HashSet<>();
        for (Task t : p.tasks) {
            Member m = p.member(t.assignee);
            Map<LocalDate, Double> profile = r.profiles().get(t.id);
            if (m == null || profile == null) {
                continue;
            }
            Map<LocalDate, Double> load = r.memberLoad().get(m.name);
            for (LocalDate d : profile.keySet()) {
                if (isOver(load.getOrDefault(d, 0.0), p.capacity(m, d))) {
                    ids.add(t.id);
                    break;
                }
            }
        }
        return ids;
    }
}
