package app.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * バーンアップチャートのデータ。葉タスクだけを数える(親は子の集計なので二重になる)。
 * 予定 = 予定終了日までに完了する予定の累計、実績 = 実績終了日までに完了した累計(今日まで)。
 */
public final class BurnUp {

    public enum Metric { COUNT, EFFORT }

    /**
     * @param dates  x 軸の日付(1 日刻み)
     * @param plan   日ごとの予定の累計
     * @param actual 日ごとの実績の累計(今日より後は NaN)
     * @param total  全体の量(完了数なら葉タスクの数、工数なら合計時間)
     */
    public record Series(List<LocalDate> dates, double[] plan, double[] actual, double total, int todayIndex) { }

    private static final int MAX_DAYS = 1500;

    private BurnUp() {}

    public static Series compute(Project project, Metric metric, LocalDate today) {
        WbsTree tree = WbsTree.of(project.tasks);
        List<Task> leaves = new ArrayList<>();
        for (Task t : tree.all()) {
            if (tree.isLeaf(t)) {
                leaves.add(t);
            }
        }
        LocalDate from = today;
        LocalDate to = today;
        for (Task t : leaves) {
            for (LocalDate d : new LocalDate[] {t.planStart, t.planEnd, t.actualStart, t.actualEnd}) {
                if (d != null) {
                    from = d.isBefore(from) ? d : from;
                    to = d.isAfter(to) ? d : to;
                }
            }
        }
        int n = (int) Math.min(MAX_DAYS, ChronoUnit.DAYS.between(from, to) + 1);
        List<LocalDate> dates = new ArrayList<>();
        double[] plan = new double[n];
        double[] actual = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            dates.add(from.plusDays(i));
        }
        int todayIndex = (int) ChronoUnit.DAYS.between(from, today);
        for (Task t : leaves) {
            double v = metric == Metric.COUNT ? 1 : (t.effort == null ? 0 : t.effort);
            total += v;
            if (t.planEnd != null) {
                addFrom(plan, (int) ChronoUnit.DAYS.between(from, t.planEnd), v);
            }
            LocalDate done = t.actualEnd != null ? t.actualEnd : (t.progress >= 100 ? today : null);
            if (done != null) {
                addFrom(actual, (int) ChronoUnit.DAYS.between(from, done), v);
            }
        }
        for (int i = todayIndex + 1; i < n; i++) {
            actual[i] = Double.NaN; // 未来の実績はない
        }
        return new Series(dates, plan, actual, total, todayIndex);
    }

    /** index 以降のすべての日に v を足す(累計)。 */
    private static void addFrom(double[] a, int index, double v) {
        for (int i = Math.max(index, 0); i < a.length; i++) {
            a[i] += v;
        }
    }
}
