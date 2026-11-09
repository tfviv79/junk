package app.io;

import app.domain.Member;
import app.domain.Project;
import app.domain.Rescheduler;
import app.domain.Task;
import app.domain.WbsEditor;
import app.domain.WbsTree;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * プロジェクトと CSV の行の相互変換(ファイル入出力は CsvIO)。1 行目の種別で内容を区別する。
 *
 * <pre>
 * WBS,1
 * MEMBER,名前,時間/日,勤務曜日(月火水木金土日のうち)
 * ADJUST,担当者名,日付,稼働時間,メモ
 * HOLIDAY,日付,名称
 * TASK,ID,名前,工数,担当,予定開始,予定終了,進捗,実績開始,実績終了,依存(カンマ区切り),実工数
 * </pre>
 * 以前のガントの形式(1 行目が「ID,タスク名,開始,終了,依存」)も読み込める。
 */
public final class ProjectCsv {

    /** @param skipped 読み取れずに読み飛ばした行の数 */
    public record Loaded(Project project, int skipped) { }

    private static final String DAYS = "月火水木金土日";

    private ProjectCsv() {}

    public static List<String[]> toRows(Project p) {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"WBS", "1"});
        for (Member m : p.members) {
            StringBuilder days = new StringBuilder();
            for (DayOfWeek d : DayOfWeek.values()) {
                if (m.workDays.contains(d)) {
                    days.append(DAYS.charAt(d.getValue() - 1));
                }
            }
            rows.add(new String[] {"MEMBER", m.name, num(m.hoursPerDay), days.toString()});
            for (Map.Entry<LocalDate, Member.Adjustment> e : m.adjustments.entrySet()) {
                rows.add(new String[] {"ADJUST", m.name, e.getKey().toString(), num(e.getValue().hours()),
                    e.getValue().note() == null ? "" : e.getValue().note()});
            }
        }
        for (Map.Entry<LocalDate, String> e : p.holidays.entrySet()) {
            rows.add(new String[] {"HOLIDAY", e.getKey().toString(), e.getValue()});
        }
        for (Task t : WbsTree.of(p.tasks).all()) {
            rows.add(new String[] {"TASK", t.id, t.name, t.effort == null ? "" : num(t.effort),
                t.assignee == null ? "" : t.assignee, date(t.planStart), date(t.planEnd), String.valueOf(t.progress),
                date(t.actualStart), date(t.actualEnd), String.join(",", t.deps),
                t.actualEffort == null ? "" : num(t.actualEffort)});
        }
        return rows;
    }

    public static Loaded fromRows(List<String[]> rows) {
        if (!rows.isEmpty() && rows.get(0)[0].trim().equalsIgnoreCase("ID")) {
            return fromLegacyRows(rows);
        }
        Project p = new Project();
        Set<String> ids = new HashSet<>();
        int skipped = 0;
        for (String[] r : rows) {
            try {
                switch (r[0].trim().toUpperCase()) {
                    case "WBS" -> { }
                    case "MEMBER" -> {
                        Member m = new Member(r[1]);
                        m.hoursPerDay = Double.parseDouble(r[2].trim());
                        m.workDays.clear();
                        for (char c : r[3].toCharArray()) {
                            int i = DAYS.indexOf(c);
                            if (i >= 0) {
                                m.workDays.add(DayOfWeek.of(i + 1));
                            }
                        }
                        p.members.add(m);
                    }
                    case "ADJUST" -> {
                        Member m = p.member(r[1]);
                        if (m == null) {
                            skipped++;
                        } else {
                            m.adjustments.put(LocalDate.parse(r[2].trim()),
                                    new Member.Adjustment(Double.parseDouble(r[3].trim()), r.length > 4 ? r[4] : ""));
                        }
                    }
                    case "HOLIDAY" -> p.holidays.put(LocalDate.parse(r[1].trim()), r.length > 2 ? r[2] : "祝日");
                    case "TASK" -> {
                        String id = r[1].trim();
                        if (!WbsTree.isValidId(id) || !ids.add(id)) {
                            skipped++;
                            continue;
                        }
                        Task t = new Task(id, r[2]);
                        t.effort = r[3].isBlank() ? null : Double.parseDouble(r[3].trim());
                        t.assignee = r[4].isBlank() ? null : r[4].trim();
                        t.planStart = parseDate(r[5]);
                        t.planEnd = parseDate(r[6]);
                        t.progress = r[7].isBlank() ? 0 : Math.max(0, Math.min(100, Integer.parseInt(r[7].trim())));
                        t.actualStart = parseDate(r[8]);
                        t.actualEnd = parseDate(r[9]);
                        if (r.length > 10) {
                            t.deps.addAll(WbsEditor.splitIds(r[10]));
                        }
                        if (r.length > 11 && !r[11].isBlank()) {
                            t.actualEffort = Double.parseDouble(r[11].trim());
                        }
                        p.tasks.add(t);
                    }
                    default -> skipped++;
                }
            } catch (DateTimeParseException | NumberFormatException | ArrayIndexOutOfBoundsException e) {
                skipped++;
            }
        }
        cleanUp(p);
        return new Loaded(p, skipped);
    }

    private static Loaded fromLegacyRows(List<String[]> rows) {
        Project p = new Project();
        Set<String> ids = new HashSet<>();
        int skipped = 0;
        for (int i = 1; i < rows.size(); i++) {
            String[] r = rows.get(i);
            try {
                String id = r[0].trim();
                if (!WbsTree.isValidId(id) || !ids.add(id)) {
                    skipped++;
                    continue;
                }
                Task t = new Task(id, r[1]);
                t.planStart = LocalDate.parse(r[2].trim());
                t.planEnd = LocalDate.parse(r[3].trim());
                if (t.planEnd.isBefore(t.planStart)) {
                    t.planEnd = t.planStart;
                }
                if (r.length > 4) {
                    t.deps.addAll(WbsEditor.splitIds(r[4]));
                }
                p.tasks.add(t);
            } catch (DateTimeParseException | ArrayIndexOutOfBoundsException e) {
                skipped++;
            }
        }
        p.members.add(new Member("担当者A"));
        cleanUp(p);
        return new Loaded(p, skipped);
    }

    /** 存在しない依存先や存在しない担当者を取り除き、親の値と終了日を計算し直す。 */
    private static void cleanUp(Project p) {
        Set<String> ids = new HashSet<>();
        for (Task t : p.tasks) {
            ids.add(t.id);
        }
        for (Task t : p.tasks) {
            t.deps.removeIf(d -> !ids.contains(d) || d.equals(t.id));
            if (t.assignee != null && p.member(t.assignee) == null) {
                t.assignee = null;
            }
        }
        Rescheduler.recalc(p);
    }

    private static LocalDate parseDate(String s) {
        return s.isBlank() ? null : LocalDate.parse(s.trim());
    }

    private static String date(LocalDate d) {
        return d == null ? "" : d.toString();
    }

    private static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}
