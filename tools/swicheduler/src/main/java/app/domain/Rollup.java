package app.domain;

import java.time.LocalDate;
import java.util.List;

/** 親タスクの値を、子タスクから自動計算する。 */
public final class Rollup {

    private Rollup() {}

    public static void apply(Project project) {
        WbsTree tree = WbsTree.of(project.tasks);
        List<Task> all = tree.all();
        for (int i = all.size() - 1; i >= 0; i--) { // 子孫は親より後ろに並ぶので、後ろから処理すれば子が先に確定する
            Task t = all.get(i);
            List<Task> kids = tree.children(t);
            if (kids.isEmpty()) {
                continue;
            }
            double effort = 0;
            boolean anyEffort = false;
            double actualEffort = 0;
            boolean anyActualEffort = false;
            LocalDate planStart = null;
            LocalDate planEnd = null;
            LocalDate actualStart = null;
            LocalDate actualEnd = null;
            boolean allDone = true;
            double weighted = 0;
            double plain = 0;
            for (Task c : kids) {
                double w = c.effort == null ? 0 : c.effort;
                int prog = c.isComplete() ? 100 : c.progress;
                if (c.effort != null) {
                    effort += c.effort;
                    anyEffort = true;
                }
                if (c.actualEffort != null) {
                    actualEffort += c.actualEffort;
                    anyActualEffort = true;
                }
                weighted += w * prog;
                plain += prog;
                planStart = min(planStart, c.planStart);
                planEnd = max(planEnd, c.planEnd);
                actualStart = min(actualStart, c.actualStart);
                actualEnd = max(actualEnd, c.actualEnd);
                if (!c.isComplete()) {
                    allDone = false;
                }
            }
            t.assignee = null;
            t.effort = anyEffort ? effort : null;
            t.actualEffort = anyActualEffort ? actualEffort : null;
            t.planStart = planStart;
            t.planEnd = planEnd;
            t.actualStart = actualStart;
            t.actualEnd = allDone ? actualEnd : null;
            if (allDone) {
                t.progress = 100;
            } else if (effort > 0) {
                t.progress = (int) Math.round(weighted / effort);
            } else {
                t.progress = (int) Math.round(plain / kids.size());
            }
        }
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        if (a == null) {
            return b;
        }
        return b == null || a.isBefore(b) ? a : b;
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        if (a == null) {
            return b;
        }
        return b == null || a.isAfter(b) ? a : b;
    }
}
