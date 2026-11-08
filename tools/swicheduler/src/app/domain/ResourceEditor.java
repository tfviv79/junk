package app.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** 担当者と祝日の編集操作。変更すると稼働カレンダーが変わるので、日付の再計算と依存先の連動まで行う。 */
public final class ResourceEditor {

    private static final String DATE_MSG = "日付は yyyy-MM-dd の形式で入力してください(例: 2026-11-07)";

    private final Project project;

    public ResourceEditor(Project project) {
        this.project = project;
    }

    private static Double parseHours(String text) {
        try {
            double v = Double.parseDouble(text.trim());
            return v >= 0 && v <= 24 ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---- 担当者 ----

    public String addMember(String name, String hoursText) {
        String n = name.trim();
        if (n.isEmpty()) {
            return "担当者名を入力してください";
        }
        if (project.member(n) != null) {
            return "担当者「" + n + "」は既に登録されています";
        }
        Double h = hoursText.isBlank() ? Double.valueOf(8) : parseHours(hoursText);
        if (h == null) {
            return "稼働時間は 0〜24 の数値で入力してください";
        }
        Rescheduler.edit(project, () -> {
            Member m = new Member(n);
            m.hoursPerDay = h;
            project.members.add(m);
        });
        return null;
    }

    public String renameMember(String oldName, String newName) {
        Member m = project.member(oldName);
        String n = newName.trim();
        if (m == null) {
            return "担当者が見つかりません";
        }
        if (n.isEmpty()) {
            return "担当者名を入力してください";
        }
        if (!n.equals(oldName) && project.member(n) != null) {
            return "担当者「" + n + "」は既に登録されています";
        }
        Rescheduler.edit(project, () -> {
            m.name = n;
            for (Task t : project.tasks) {
                if (oldName.equals(t.assignee)) {
                    t.assignee = n;
                }
            }
        });
        return null;
    }

    /** 担当者を削除する。その人が担当だったタスクは担当なしに戻る(予定の日付は残る)。 */
    public String removeMember(String name) {
        Member m = project.member(name);
        if (m == null) {
            return "担当者が見つかりません";
        }
        Rescheduler.edit(project, () -> {
            project.members.remove(m);
            for (Task t : project.tasks) {
                if (name.equals(t.assignee)) {
                    t.assignee = null;
                }
            }
        });
        return null;
    }

    public String setWorkDay(String name, DayOfWeek day, boolean on) {
        Member m = project.member(name);
        if (m == null) {
            return "担当者が見つかりません";
        }
        Rescheduler.edit(project, () -> {
            if (on) {
                m.workDays.add(day);
            } else {
                m.workDays.remove(day);
            }
        });
        return null;
    }

    public String setHoursPerDay(String name, String text) {
        Member m = project.member(name);
        if (m == null) {
            return "担当者が見つかりません";
        }
        Double h = parseHours(text);
        if (h == null) {
            return "稼働時間は 0〜24 の数値で入力してください";
        }
        Rescheduler.edit(project, () -> m.hoursPerDay = h);
        return null;
    }

    // ---- 個別の稼働調整 ----

    public String addAdjustment(String member, String dateText, String hoursText, String note) {
        return addAdjustmentRange(member, dateText, dateText, hoursText, note);
    }

    /** start〜end(両端を含む)の各日の稼働時間を hours にする(0 なら休み)。終了が空なら 1 日だけ。 */
    public String addAdjustmentRange(String member, String startText, String endText, String hoursText, String note) {
        Member m = project.member(member);
        if (m == null) {
            return "担当者が見つかりません";
        }
        LocalDate start;
        LocalDate end;
        try {
            start = WbsEditor.parseDate(startText);
            end = endText.isBlank() ? start : WbsEditor.parseDate(endText);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        if (start == null) {
            return "開始日を入力してください";
        }
        if (end.isBefore(start)) {
            return "終了日は開始日以降にしてください";
        }
        if (java.time.temporal.ChronoUnit.DAYS.between(start, end) > 366) {
            return "期間は 1 年以内にしてください";
        }
        Double h = parseHours(hoursText);
        if (h == null) {
            return "稼働時間は 0〜24 の数値で入力してください";
        }
        Rescheduler.edit(project, () -> {
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                m.adjustments.put(d, new Member.Adjustment(h, note));
            }
        });
        return null;
    }

    public String setAdjustmentDate(String member, LocalDate old, String newText) {
        Member m = project.member(member);
        if (m == null || !m.adjustments.containsKey(old)) {
            return "調整が見つかりません";
        }
        LocalDate d;
        try {
            d = WbsEditor.parseDate(newText);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        if (d == null) {
            return DATE_MSG;
        }
        if (!d.equals(old) && m.adjustments.containsKey(d)) {
            return "その日の調整は既にあります";
        }
        Rescheduler.edit(project, () -> m.adjustments.put(d, m.adjustments.remove(old)));
        return null;
    }

    public String setAdjustmentHours(String member, LocalDate date, String text) {
        Member m = project.member(member);
        if (m == null || !m.adjustments.containsKey(date)) {
            return "調整が見つかりません";
        }
        Double h = parseHours(text);
        if (h == null) {
            return "稼働時間は 0〜24 の数値で入力してください";
        }
        Rescheduler.edit(project, () -> m.adjustments.put(date, new Member.Adjustment(h, m.adjustments.get(date).note())));
        return null;
    }

    public String setAdjustmentNote(String member, LocalDate date, String note) {
        Member m = project.member(member);
        if (m == null || !m.adjustments.containsKey(date)) {
            return "調整が見つかりません";
        }
        m.adjustments.put(date, new Member.Adjustment(m.adjustments.get(date).hours(), note));
        return null;
    }

    public String removeAdjustments(String member, List<LocalDate> dates) {
        Member m = project.member(member);
        if (m == null) {
            return "担当者が見つかりません";
        }
        Rescheduler.edit(project, () -> dates.forEach(m.adjustments::remove));
        return null;
    }

    // ---- 祝日 ----

    public String addHoliday(String dateText, String name) {
        LocalDate d;
        try {
            d = WbsEditor.parseDate(dateText);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        if (d == null) {
            return "日付を入力してください";
        }
        Rescheduler.edit(project, () -> project.holidays.put(d, name.trim().isEmpty() ? "祝日" : name.trim()));
        return null;
    }

    public String setHolidayDate(LocalDate old, String newText) {
        if (!project.holidays.containsKey(old)) {
            return "祝日が見つかりません";
        }
        LocalDate d;
        try {
            d = WbsEditor.parseDate(newText);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        if (d == null) {
            return DATE_MSG;
        }
        if (!d.equals(old) && project.holidays.containsKey(d)) {
            return "その日は既に祝日として登録されています";
        }
        Rescheduler.edit(project, () -> project.holidays.put(d, project.holidays.remove(old)));
        return null;
    }

    public String setHolidayName(LocalDate date, String name) {
        if (!project.holidays.containsKey(date)) {
            return "祝日が見つかりません";
        }
        project.holidays.put(date, name.trim());
        return null;
    }

    public void removeHolidays(List<LocalDate> dates) {
        Rescheduler.edit(project, () -> dates.forEach(project.holidays::remove));
    }

    /** 日本の祝日をその年分まとめて登録する(登録済みの日付は上書きしない)。追加した件数を返す。 */
    public int addJapaneseHolidays(int year) {
        List<LocalDate> added = new ArrayList<>();
        JapaneseHolidays.forYear(year).forEach((d, n) -> {
            if (!project.holidays.containsKey(d)) {
                added.add(d);
            }
        });
        if (added.isEmpty()) {
            return 0;
        }
        var all = JapaneseHolidays.forYear(year);
        Rescheduler.edit(project, () -> added.forEach(d -> project.holidays.put(d, all.get(d))));
        return added.size();
    }
}
