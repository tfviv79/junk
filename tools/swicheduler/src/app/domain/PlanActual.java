package app.domain;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** 予定と実績のズレの計算。 */
public final class PlanActual {

    private PlanActual() {}

    /**
     * 終了の遅れ(日数)。正 = 遅れ、負 = 前倒し。
     * 完了済みは「実績終了 − 予定終了」、未完了で予定終了を過ぎていれば「今日 − 予定終了」、まだ期限前なら 0。
     * 予定終了が未設定、または完了済みで実績終了日がなければ null。
     */
    public static Integer delayDays(Task t, LocalDate today) {
        if (t.planEnd == null) {
            return null;
        }
        if (t.isComplete()) {
            return t.actualEnd == null ? null : (int) ChronoUnit.DAYS.between(t.planEnd, t.actualEnd);
        }
        return today.isAfter(t.planEnd) ? (int) ChronoUnit.DAYS.between(t.planEnd, today) : 0;
    }
}
