package app.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import java.util.TreeMap;

/** 担当者。標準の勤務曜日・1 日の稼働時間と、日付ごとの個別調整を持つ。 */
public final class Member {

    /** 個別の稼働調整(その日の稼働時間をこの値にする。0 なら休み、勤務日でない日に入れれば休日出勤)。 */
    public record Adjustment(double hours, String note) { }

    public String name;
    public final Set<DayOfWeek> workDays = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
    public double hoursPerDay = 8;
    public final TreeMap<LocalDate, Adjustment> adjustments = new TreeMap<>();

    public Member(String name) {
        this.name = name;
    }

    /** その日の稼働時間。優先順位: 個別調整 > 祝日(0) > 標準の勤務曜日。 */
    public double hoursOn(LocalDate date, Set<LocalDate> holidays) {
        Adjustment a = adjustments.get(date);
        if (a != null) {
            return a.hours();
        }
        if (holidays.contains(date)) {
            return 0;
        }
        return workDays.contains(date.getDayOfWeek()) ? hoursPerDay : 0;
    }

    public Member copy() {
        Member m = new Member(name);
        m.workDays.clear();
        m.workDays.addAll(workDays);
        m.hoursPerDay = hoursPerDay;
        m.adjustments.putAll(adjustments);
        return m;
    }
}
