package app.domain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * ID の「.」区切りから作る WBS の階層(1.2 の親は 1)。
 * 親は「実在する最も近い祖先」なので、1.2.3 があって 1.2 がなければ親は 1 になる。
 */
public final class WbsTree {

    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9]+(\\.[A-Za-z0-9]+)*");

    private final List<Task> all;
    private final Map<String, Task> byId = new HashMap<>();
    private final Map<Task, Task> parents = new HashMap<>();
    private final Map<Task, List<Task>> children = new HashMap<>();
    private final Map<Task, Integer> depths = new HashMap<>();

    private WbsTree(Collection<Task> tasks) {
        List<Task> sorted = new ArrayList<>(tasks);
        sorted.sort((a, b) -> compareIds(a.id, b.id));
        this.all = Collections.unmodifiableList(sorted);
        for (Task t : sorted) {
            byId.put(t.id, t);
        }
        for (Task t : sorted) { // 親は必ず先に並ぶので、深さをその場で決められる
            Task p = findParent(t);
            if (p != null) {
                parents.put(t, p);
                children.computeIfAbsent(p, k -> new ArrayList<>()).add(t);
                depths.put(t, depths.get(p) + 1);
            } else {
                depths.put(t, 0);
            }
        }
    }

    public static WbsTree of(Collection<Task> tasks) {
        return new WbsTree(tasks);
    }

    /** ID 順(親 → 子の深さ優先)に並んだ全タスク。 */
    public List<Task> all() {
        return all;
    }

    public Task byId(String id) {
        return byId.get(id);
    }

    public Task parent(Task t) {
        return parents.get(t);
    }

    public List<Task> children(Task t) {
        return children.getOrDefault(t, List.of());
    }

    public boolean isLeaf(Task t) {
        return !children.containsKey(t);
    }

    public int depth(Task t) {
        return depths.get(t);
    }

    public List<Task> descendants(Task t) {
        List<Task> result = new ArrayList<>();
        for (Task c : children(t)) {
            result.add(c);
            result.addAll(descendants(c));
        }
        return result;
    }

    /** t 自身か、その子孫のうち葉であるもの。 */
    public List<Task> leavesUnder(Task t) {
        if (isLeaf(t)) {
            return List.of(t);
        }
        List<Task> result = new ArrayList<>();
        for (Task d : descendants(t)) {
            if (isLeaf(d)) {
                result.add(d);
            }
        }
        return result;
    }

    public boolean isAncestorOrDescendant(Task a, Task b) {
        for (Task x = parent(a); x != null; x = parent(x)) {
            if (x == b) {
                return true;
            }
        }
        for (Task x = parent(b); x != null; x = parent(x)) {
            if (x == a) {
                return true;
            }
        }
        return false;
    }

    /** 折りたたまれた親の子孫を除いた、表示される行。 */
    public List<Task> visible(Set<String> collapsed) {
        List<Task> rows = new ArrayList<>();
        for (Task t : all) {
            boolean hidden = false;
            for (Task p = parents.get(t); p != null; p = parents.get(p)) {
                if (collapsed.contains(p.id)) {
                    hidden = true;
                    break;
                }
            }
            if (!hidden) {
                rows.add(t);
            }
        }
        return rows;
    }

    /** 条件に合う葉と、その祖先(親)の集合。絞り込み表示で、階層の文脈を残すために使う。 */
    public Set<Task> withAncestors(java.util.function.Predicate<Task> leafMatch) {
        Set<Task> result = new HashSet<>();
        for (Task t : all) {
            if (isLeaf(t) && leafMatch.test(t)) {
                for (Task x = t; x != null; x = parent(x)) {
                    result.add(x);
                }
            }
        }
        return result;
    }

    private Task findParent(Task t) {
        String s = t.id;
        while (s.indexOf('.') >= 0) {
            s = s.substring(0, s.lastIndexOf('.'));
            Task p = byId.get(s);
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    // ---- ID ----

    public static boolean isValidId(String id) {
        return ID_PATTERN.matcher(id).matches();
    }

    /** 「.」で区切った各部分を、数字なら数として比べる(1.2 < 1.10)。接頭辞(親)が先。 */
    public static int compareIds(String a, String b) {
        String[] x = a.split("\\.");
        String[] y = b.split("\\.");
        int n = Math.min(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int c = compareSegment(x[i], y[i]);
            if (c != 0) {
                return c;
            }
        }
        return Integer.compare(x.length, y.length);
    }

    private static int compareSegment(String a, String b) {
        boolean na = isDigits(a);
        boolean nb = isDigits(b);
        if (na && nb) {
            String sa = a.replaceFirst("^0+(?!$)", "");
            String sb = b.replaceFirst("^0+(?!$)", "");
            if (sa.length() != sb.length()) {
                return Integer.compare(sa.length(), sb.length());
            }
            int c = sa.compareTo(sb);
            return c != 0 ? c : a.compareTo(b);
        }
        if (na != nb) {
            return na ? -1 : 1; // 数字の部分を先に
        }
        return a.compareTo(b);
    }

    private static boolean isDigits(String s) {
        return !s.isEmpty() && s.chars().allMatch(Character::isDigit);
    }

    /** 新しいルートタスクの ID(既存のルート番号の最大 + 1)。 */
    public static String nextRootId(Collection<Task> tasks) {
        return nextId("", tasks, false);
    }

    /** parentId の新しい子の ID(parentId.<最大 + 1>)。 */
    public static String nextChildId(String parentId, Collection<Task> tasks) {
        return nextId(parentId + ".", tasks, true);
    }

    private static String nextId(String prefix, Collection<Task> tasks, boolean child) {
        Set<String> ids = new HashSet<>();
        long max = 0;
        for (Task t : tasks) {
            ids.add(t.id);
            if (!t.id.startsWith(prefix)) {
                continue;
            }
            String rest = t.id.substring(prefix.length());
            if (rest.indexOf('.') < 0 && isDigits(rest)) {
                try {
                    max = Math.max(max, Long.parseLong(rest));
                } catch (NumberFormatException e) {
                    // 桁あふれは無視
                }
            }
        }
        long n = max + 1;
        while (ids.contains(prefix + n)) {
            n++;
        }
        return prefix + n;
    }
}
