package app.domain;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/** プロジェクト全体(タスク・担当者・祝日)。画面に依存しない純粋なデータ。 */
public final class Project {
    public final List<Task> tasks = new ArrayList<>();
    public final List<Member> members = new ArrayList<>();
    public final TreeMap<LocalDate, String> holidays = new TreeMap<>(); // 日付 → 名称

    public Task task(String id) {
        for (Task t : tasks) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    public Member member(String name) {
        if (name == null) {
            return null;
        }
        for (Member m : members) {
            if (m.name.equals(name)) {
                return m;
            }
        }
        return null;
    }

    /** 担当者のその日の稼働時間(祝日・個別調整を考慮)。 */
    public double capacity(Member m, LocalDate date) {
        return m.hoursOn(date, holidays.keySet());
    }

    public Project copy() {
        Project p = new Project();
        for (Task t : tasks) {
            p.tasks.add(t.copy());
        }
        for (Member m : members) {
            p.members.add(m.copy());
        }
        p.holidays.putAll(holidays);
        return p;
    }
}
