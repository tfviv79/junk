package app.domain;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * タスクの編集操作。入力の検証、親タスクの保護、実績の連動、依存元の移動に合わせた依存先の連動までを担う。
 * 問題があれば、画面に出せる日本語のメッセージを返す(何も変更しない)。成功なら null。
 */
public final class WbsEditor {

    private static final String NOT_FOUND = "タスクが見つかりません";
    private static final String PARENT_MSG = "親タスクの値は子タスクから自動計算されます(子タスクで編集してください)";
    private static final String DATE_MSG = "日付は yyyy-MM-dd の形式で入力してください(例: 2026-11-07)";

    private final Project project;
    private final Supplier<LocalDate> today;

    public WbsEditor(Project project, Supplier<LocalDate> today) {
        this.project = project;
        this.today = today;
    }

    // ---- 文字列の解析 ----

    /** 空なら null。形式が違えば DateTimeParseException。 */
    static LocalDate parseDate(String text) {
        String s = text.trim();
        return s.isEmpty() ? null : LocalDate.parse(s);
    }

    /** "1.1, 2;3" のような文字列を ID のリストにする(重複は除く)。 */
    public static List<String> splitIds(String text) {
        List<String> ids = new ArrayList<>();
        for (String token : text.split("[,;、\\s]+")) {
            String t = token.trim();
            if (!t.isEmpty() && !ids.contains(t)) {
                ids.add(t);
            }
        }
        return ids;
    }

    private boolean isParent(Task t) {
        return !WbsTree.of(project.tasks).isLeaf(t);
    }

    // ---- 項目の編集 ----

    public String setName(String id, String name) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        t.name = name.trim();
        return null;
    }

    /** ID を変更する。子孫の ID(接頭辞)と、他タスクの依存先も一緒に付け替える。 */
    public String setId(String id, String newId) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        String nid = newId.trim();
        if (nid.equals(id)) {
            return null;
        }
        if (!WbsTree.isValidId(nid)) {
            return "ID は英数字を「.」で区切った形式で入力してください(例: 1、1.1、2.3.1)";
        }
        Map<Task, String> renamed = new LinkedHashMap<>();
        Map<String, String> idMap = new HashMap<>();
        for (Task u : project.tasks) {
            String n = null;
            if (u == t) {
                n = nid;
            } else if (u.id.startsWith(id + ".")) {
                n = nid + u.id.substring(id.length());
            }
            if (n != null) {
                renamed.put(u, n);
                idMap.put(u.id, n);
            }
        }
        Set<String> others = new HashSet<>();
        for (Task u : project.tasks) {
            if (!renamed.containsKey(u)) {
                others.add(u.id);
            }
        }
        for (String n : renamed.values()) {
            if (others.contains(n)) {
                return "ID「" + n + "」は既に使われています";
            }
        }
        Rescheduler.edit(project, () -> {
            for (Task u : project.tasks) {
                u.deps.replaceAll(d -> idMap.getOrDefault(d, d));
            }
            for (Map.Entry<Task, String> e : renamed.entrySet()) {
                e.getKey().id = e.getValue();
            }
        });
        return null;
    }

    public String setEffort(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        Double v = null;
        if (!text.isBlank()) {
            try {
                v = Double.parseDouble(text.trim());
            } catch (NumberFormatException e) {
                return "工数は数値(時間)で入力してください";
            }
            if (v < 0 || v.isNaN() || v.isInfinite()) {
                return "工数は 0 以上の数値で入力してください";
            }
        }
        Double effort = v;
        Rescheduler.edit(project, () -> t.effort = effort);
        return null;
    }

    /** 実工数(時間)。親は子の合計になるので編集できない。日程には影響しない。 */
    public String setActualEffort(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        Double v = null;
        if (!text.isBlank()) {
            try {
                v = Double.parseDouble(text.trim());
            } catch (NumberFormatException e) {
                return "実工数は数値(時間)で入力してください";
            }
            if (v < 0 || v.isNaN() || v.isInfinite()) {
                return "実工数は 0 以上の数値で入力してください";
            }
        }
        Double actual = v;
        Rescheduler.edit(project, () -> t.actualEffort = actual);
        return null;
    }

    public String setAssignee(String id, String name) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return "親タスクには担当者を割り当てられません(子タスクに割り当ててください)";
        }
        String n = name.trim();
        if (!n.isEmpty() && project.member(n) == null) {
            return "担当者「" + n + "」が登録されていません";
        }
        Rescheduler.edit(project, () -> t.assignee = n.isEmpty() ? null : n);
        return null;
    }

    public String setPlanStart(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        LocalDate d;
        try {
            d = parseDate(text);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        Rescheduler.edit(project, () -> {
            WbsTree tree = WbsTree.of(project.tasks);
            boolean derived = Rescheduler.isEndDerived(project, tree, t);
            LocalDate old = t.planStart;
            t.planStart = d;
            if (!derived && d != null && t.planEnd != null) { // 終了日が手入力のタスクは、期間を保って動かす
                t.planEnd = old != null ? t.planEnd.plusDays(ResourceAllocator.days(old, d))
                        : (t.planEnd.isBefore(d) ? d : t.planEnd);
            }
        });
        return null;
    }

    public String setPlanEnd(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        if (Rescheduler.isEndDerived(project, WbsTree.of(project.tasks), t)) {
            return "予定終了日は、開始日・担当・工数から自動計算されます(工数か開始日を変更してください)";
        }
        LocalDate d;
        try {
            d = parseDate(text);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        if (d != null && t.planStart != null && d.isBefore(t.planStart)) {
            return "予定終了日は予定開始日以降にしてください";
        }
        Rescheduler.edit(project, () -> t.planEnd = d);
        return null;
    }

    /** 進捗(%)。0 より大きければ実績開始日を、100 なら実績終了日を今日で埋める。100 未満に戻すと実績終了日を消す。 */
    public String setProgress(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        int v;
        try {
            v = Integer.parseInt(text.trim().replace("%", "").trim());
        } catch (NumberFormatException e) {
            return "進捗は 0〜100 の整数(%)で入力してください";
        }
        if (v < 0 || v > 100) {
            return "進捗は 0〜100 の整数(%)で入力してください";
        }
        Rescheduler.edit(project, () -> {
            t.progress = v;
            if (v > 0 && t.actualStart == null) {
                t.actualStart = today.get();
            }
            if (v >= 100) {
                if (t.actualEnd == null) {
                    t.actualEnd = today.get();
                }
            } else {
                t.actualEnd = null;
            }
        });
        return null;
    }

    public String setActualStart(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        LocalDate d;
        try {
            d = parseDate(text);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        if (d != null && t.actualEnd != null && d.isAfter(t.actualEnd)) {
            return "実績開始日は実績終了日以前にしてください";
        }
        Rescheduler.edit(project, () -> t.actualStart = d);
        return null;
    }

    /** 実績終了日を入れると完了(進捗 100%)になる。消すと、100% だった進捗は 99% に戻して未完了にする。 */
    public String setActualEnd(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        LocalDate d;
        try {
            d = parseDate(text);
        } catch (DateTimeParseException e) {
            return DATE_MSG;
        }
        if (d != null && t.actualStart != null && d.isBefore(t.actualStart)) {
            return "実績終了日は実績開始日以降にしてください";
        }
        Rescheduler.edit(project, () -> {
            t.actualEnd = d;
            if (d != null) {
                t.progress = 100;
                if (t.actualStart == null) {
                    t.actualStart = d;
                }
            } else if (t.progress >= 100) {
                t.progress = 99;
            }
        });
        return null;
    }

    // ---- 依存 ----

    public String setDeps(String id, String text) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        List<String> ids = splitIds(text);
        WbsTree tree = WbsTree.of(project.tasks);
        for (String other : ids) {
            Task o = project.task(other);
            if (other.equals(id)) {
                return "自分自身には依存できません";
            }
            if (o == null) {
                return "依存先の ID「" + other + "」が見つかりません";
            }
            if (tree.isAncestorOrDescendant(t, o)) {
                return "親子関係にあるタスク同士には依存を設定できません(「" + other + "」)";
            }
        }
        Project trial = project.copy();
        Task tt = trial.task(id);
        tt.deps.clear();
        tt.deps.addAll(ids);
        if (Dependencies.hasCycle(trial)) {
            return "依存関係が循環します";
        }
        Rescheduler.edit(project, () -> {
            t.deps.clear();
            t.deps.addAll(ids);
            Rescheduler.enforce(project, t); // 先行タスクの終了より前に始まっていたら後ろへずらす
        });
        return null;
    }

    /** fromId の終了後に toId を始める(toId が fromId に依存する)。 */
    public String addDependency(String fromId, String toId) {
        Task from = project.task(fromId);
        Task to = project.task(toId);
        if (from == null || to == null) {
            return NOT_FOUND;
        }
        if (to.deps.contains(fromId)) {
            return null;
        }
        List<String> ids = new ArrayList<>(to.deps);
        ids.add(fromId);
        return setDeps(toId, String.join(",", ids));
    }

    // ---- タスクの追加・分割・削除 ----

    public Task addRoot() {
        Task[] created = new Task[1];
        Rescheduler.edit(project, () -> {
            created[0] = new Task(WbsTree.nextRootId(project.tasks), "新しいタスク");
            project.tasks.add(created[0]);
        });
        return created[0];
    }

    /**
     * 子タスクを追加する。子を持たなかったタスクに最初の子を追加するときは、そのタスクの担当・工数・予定・
     * 進捗・実績をすべて子に移す(親は子から自動計算されるため、担当を持てない)。
     */
    public Task addChild(String parentId) {
        Task parent = project.task(parentId);
        if (parent == null) {
            return null;
        }
        Task[] created = new Task[1];
        Rescheduler.edit(project, () -> {
            boolean wasLeaf = WbsTree.of(project.tasks).isLeaf(parent);
            Task child = new Task(WbsTree.nextChildId(parentId, project.tasks), "新しいタスク");
            if (wasLeaf) {
                child.name = parent.name;
                child.assignee = parent.assignee;
                child.effort = parent.effort;
                child.actualEffort = parent.actualEffort;
                child.planStart = parent.planStart;
                child.planEnd = parent.planEnd;
                child.progress = parent.progress;
                child.actualStart = parent.actualStart;
                child.actualEnd = parent.actualEnd;
                parent.assignee = null;
            }
            project.tasks.add(child);
            created[0] = child;
        });
        return created[0];
    }

    /**
     * 子を持たないタスクを parts 個の子タスクに分割する。工数は均等に分け(端数は最後の子)、担当は全員に引き継ぐ。
     * 進捗は、完了済みの工数を前の子から順に充てる。予定開始日は最初の子が引き継ぎ、以降の子は前の子の終了後に続ける。
     */
    public String splitTask(String id, int parts) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return "すでに子タスクがあるタスクは分割できません(子タスクを分割してください)";
        }
        if (parts < 2 || parts > 20) {
            return "分割数は 2〜20 で指定してください";
        }
        Rescheduler.edit(project, () -> {
            double total = t.effort == null ? 0 : t.effort;
            int effProgress = t.isComplete() ? 100 : t.progress;
            double doneLeft = total * effProgress / 100.0;
            double actualGiven = 0;
            double share = Math.round(total / parts * 100) / 100.0;
            List<Task> kids = new ArrayList<>();
            for (int k = 1; k <= parts; k++) {
                Task c = new Task(t.id + "." + k, t.name + " (" + k + "/" + parts + ")");
                c.assignee = t.assignee;
                if (t.effort != null) {
                    c.effort = k < parts ? share : Math.round((total - share * (parts - 1)) * 100) / 100.0;
                }
                if (total > ResourceAllocator.EPS) {
                    double used = Math.min(doneLeft, c.effort);
                    doneLeft -= used;
                    c.progress = c.effort > ResourceAllocator.EPS ? (int) Math.round(used / c.effort * 100) : 0;
                } else {
                    c.progress = effProgress;
                }
                if (t.actualEffort != null) { // 実工数は、工数の比率で配る(端数は最後の子)
                    double ratio = total > ResourceAllocator.EPS && c.effort != null ? c.effort / total : 1.0 / parts;
                    c.actualEffort = k < parts ? Math.round(t.actualEffort * ratio * 100) / 100.0
                            : Math.round((t.actualEffort - actualGiven) * 100) / 100.0;
                    actualGiven += c.actualEffort;
                }
                if (c.progress > 0) {
                    c.actualStart = t.actualStart;
                }
                if (c.progress >= 100) {
                    c.actualEnd = t.actualEnd;
                }
                if (k == 1) {
                    c.planStart = t.planStart;
                }
                kids.add(c);
            }
            t.assignee = null;
            t.effort = null;
            t.actualEffort = null;
            t.planStart = null;
            t.planEnd = null;
            t.progress = 0;
            t.actualStart = null;
            t.actualEnd = null;
            project.tasks.addAll(kids);
            Rescheduler.recalc(project);
            if (kids.get(0).planStart != null && kids.get(0).assignee != null) {
                for (int k = 1; k < kids.size(); k++) { // 2 つ目以降は前の子の終了後に続ける
                    Task prev = kids.get(k - 1);
                    if (prev.planEnd == null) {
                        break;
                    }
                    kids.get(k).planStart = ResourceAllocator.nextWorkday(project, t.assignee, prev.planEnd.plusDays(1));
                    Rescheduler.recalc(project);
                }
            }
        });
        return null;
    }

    /** 子孫も含めて削除する。削除したタスクへの依存も外す。 */
    public void removeTasks(Collection<String> ids) {
        Rescheduler.edit(project, () -> {
            WbsTree tree = WbsTree.of(project.tasks);
            Set<Task> doomed = new HashSet<>();
            for (String id : ids) {
                Task t = tree.byId(id);
                if (t != null) {
                    doomed.add(t);
                    doomed.addAll(tree.descendants(t));
                }
            }
            Set<String> doomedIds = new HashSet<>();
            for (Task t : doomed) {
                doomedIds.add(t.id);
            }
            project.tasks.removeAll(doomed);
            for (Task t : project.tasks) {
                t.deps.removeIf(doomedIds::contains);
            }
        });
    }

    /** ids を削除したとき、選択外の子孫が何件巻き込まれるか。 */
    public int countCollateral(Collection<String> ids) {
        WbsTree tree = WbsTree.of(project.tasks);
        Set<Task> selected = new HashSet<>();
        Set<Task> doomed = new HashSet<>();
        for (String id : ids) {
            Task t = tree.byId(id);
            if (t != null) {
                selected.add(t);
                doomed.add(t);
                doomed.addAll(tree.descendants(t));
            }
        }
        return doomed.size() - selected.size();
    }

    // ---- ガント上の操作(バーの移動・伸縮) ----

    /** バーを移動する。終了日が自動計算のタスクは、新しい開始日から終了日を計算し直す。 */
    public String moveTask(String id, LocalDate newStart) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        Rescheduler.edit(project, () -> {
            WbsTree tree = WbsTree.of(project.tasks);
            boolean derived = Rescheduler.isEndDerived(project, tree, t);
            LocalDate start = ResourceAllocator.nextWorkday(project, t.assignee, newStart);
            if (!derived && t.planStart != null && t.planEnd != null) {
                t.planEnd = t.planEnd.plusDays(ResourceAllocator.days(t.planStart, start));
            }
            t.planStart = start;
        });
        return null;
    }

    /**
     * 右端を動かして終了日を変える。担当が付いたタスクは、開始日から新しい終了日までの稼働時間を工数にする
     * (期間を伸ばす = 工数を増やす)。担当がなければ終了日をそのまま変える。
     */
    public String resizeEnd(String id, LocalDate newEnd) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        if (t.planStart == null) {
            return "開始日が未設定のタスクは伸縮できません";
        }
        LocalDate end = newEnd.isBefore(t.planStart) ? t.planStart : newEnd;
        Rescheduler.edit(project, () -> {
            Member m = project.member(t.assignee);
            if (m != null) {
                t.effort = ResourceAllocator.capacityBetween(project, m, t.planStart, end);
            } else {
                t.planEnd = end;
            }
        });
        return null;
    }

    /** 左端を動かして開始日を変える(終了日は動かさない)。担当が付いたタスクは、工数をそれに合わせて変える。 */
    public String resizeStart(String id, LocalDate newStart) {
        Task t = project.task(id);
        if (t == null) {
            return NOT_FOUND;
        }
        if (isParent(t)) {
            return PARENT_MSG;
        }
        if (t.planStart == null || t.planEnd == null) {
            return "予定が未設定のタスクは伸縮できません";
        }
        LocalDate end = t.planEnd;
        Rescheduler.edit(project, () -> {
            Member m = project.member(t.assignee);
            LocalDate start = newStart.isAfter(end) ? end : newStart;
            if (m != null) {
                start = ResourceAllocator.nextWorkday(project, t.assignee, start);
                t.effort = ResourceAllocator.capacityBetween(project, m, start, end);
            }
            t.planStart = start;
        });
        return null;
    }
}
