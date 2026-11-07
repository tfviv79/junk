package app.ui;

import app.util.CsvIO;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableModel;

/**
 * ガントチャートの表示・編集・保存画面。
 *
 * <ul>
 *   <li>左のグリッド(ID・タスク名・開始・終了・依存)は横スクロールしても固定される。</li>
 *   <li>ID の「.」区切りが親子を表す(1.2 の親は 1)。親は折りたたみ/展開できる。</li>
 *   <li>「依存」列に先行タスクの ID をカンマ区切りで書くと、先行タスクの終了から矢印で結ばれる。</li>
 *   <li>バーは本体をドラッグで移動、左右の端をドラッグで期間を伸縮できる。日付の目盛りは 1 日単位。</li>
 * </ul>
 * 保存形式は「ID,タスク名,開始,終了,依存」の CSV(日付は yyyy-MM-dd)。
 */
public class GanttPanel extends DocumentPanel {

    /** 1 つのタスク。終了日は「その日を含む」。 */
    static final class Task {
        String id;
        String name;
        LocalDate start;
        LocalDate end;
        final List<String> deps = new ArrayList<>(); // 先行タスク(先に終わらせるタスク)の ID

        Task(String id, String name, LocalDate start, LocalDate end) {
            this.id = id;
            this.name = name;
            this.start = start;
            this.end = end;
        }
    }

    private enum DragMode { MOVE, RESIZE_START, RESIZE_END }

    private record Hit(int row, DragMode mode) { }

    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9]+(\\.[A-Za-z0-9]+)*");

    private static final int ROW_H = 28;
    private static final int HEADER_H = 48; // 年月 / 日 / 曜日 の 3 段
    private static final int DAY_W = 24;    // 1 日の幅(日単位)
    private static final int EDGE = 6;      // バーの端をつかめる幅
    private static final int TREE_PAD = 4;
    private static final int INDENT = 14;
    private static final int TOGGLE = 14;

    private static final int COL_ID = 0;
    private static final int COL_NAME = 1;
    private static final int COL_START = 2;
    private static final int COL_END = 3;
    private static final int COL_DEPS = 4;

    private final GanttModel model = new GanttModel();
    // 行ヘッダーとして使うので、スクロールはチャート側に任せる(ずれ防止)
    private final JTable table = new JTable(model) {
        @Override
        public void scrollRectToVisible(Rectangle r) { }
    };
    private final GanttChart chart = new GanttChart();
    private final DateHeader dateHeader = new DateHeader();

    public GanttPanel() {
        model.setErrorHandler(msg ->
                // セルエディタの確定処理中にダイアログを出すと再入するので、確定後に表示する
                SwingUtilities.invokeLater(() -> Dialogs.error(this, msg)));
        model.setTasks(sampleTasks());
        configureTable();
        chart.recomputeRange();
        // 折りたたみ/展開は表示だけの変更なので、未保存扱いにしない
        model.addTableModelListener(e -> {
            if (!model.isViewOnlyChange()) {
                markDirty();
            }
        });
        table.getSelectionModel().addListSelectionListener(e -> {
            chart.repaint();
            int lead = table.getSelectionModel().getLeadSelectionIndex();
            if (lead >= 0 && lead < model.getRowCount()) {
                chart.scrollToRow(lead);
            }
        });

        // 左のグリッドを「行ヘッダー」にすると、横スクロールしても固定され、縦スクロールは連動する
        JScrollPane scroll = new JScrollPane(chart);
        scroll.setColumnHeaderView(dateHeader);
        scroll.setRowHeaderView(table);
        scroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, table.getTableHeader());
        scroll.getVerticalScrollBar().setUnitIncrement(ROW_H);
        scroll.getHorizontalScrollBar().setUnitIncrement(DAY_W * 7);
        scroll.getViewport().setBackground(UIManager.getColor("Table.background"));
        scroll.getRowHeader().setBackground(UIManager.getColor("Table.background"));
        scroll.getColumnHeader().setScrollMode(JViewport.SIMPLE_SCROLL_MODE); // 月ラベルを追従させるため
        add(scroll, BorderLayout.CENTER);
    }

    /** テスト用: 表モデル(表示中の行)を返す。 */
    TableModel getTableModel() {
        return model;
    }

    @Override
    public String title() {
        return "ガントチャート";
    }

    @Override
    public List<Action> operations() {
        return List.of(
                Screen.action("タスク追加", this::addTask),
                Screen.action("子タスク追加", this::addChildTask),
                Screen.action("タスク削除", this::deleteTasks),
                Screen.action("すべて展開", () -> {
                    commitEdits();
                    model.expandAll();
                }),
                Screen.action("すべて折りたたむ", () -> {
                    commitEdits();
                    model.collapseAll();
                }));
    }

    // ---- 表の設定 ----

    private void configureTable() {
        table.setRowHeight(ROW_H);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.getTableHeader().setReorderingAllowed(false);
        // フォーカスが外れたら編集中のセルを確定する
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);

        int[] widths = {52, 150, 84, 84, 76};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            table.getColumnModel().getColumn(i).setWidth(widths[i]);
        }
        table.getColumnModel().getColumn(COL_NAME).setCellRenderer(new TreeNameRenderer());

        // ▼/▶ のクリックで折りたたみ/展開
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                int col = table.columnAtPoint(e.getPoint());
                if (row < 0 || col < 0 || !model.hasChildren(row)
                        || table.convertColumnIndexToModel(col) != COL_NAME) {
                    return;
                }
                Rectangle cell = table.getCellRect(row, col, false);
                int toggleX = cell.x + TREE_PAD + model.depthAt(row) * INDENT;
                if (e.getX() >= toggleX && e.getX() < toggleX + TOGGLE) {
                    commitEdits();
                    model.toggle(row);
                }
            }
        });
    }

    // ---- 編集操作 ----

    private void addTask() {
        commitEdits();
        selectRow(model.rowOf(model.addRoot()));
    }

    private void addChildTask() {
        commitEdits();
        int row = table.getSelectedRow();
        if (row < 0) {
            Dialogs.info(this, "親にするタスクの行を選んでから実行してください。");
            return;
        }
        selectRow(model.rowOf(model.addChild(model.taskAt(row))));
    }

    private void deleteTasks() {
        commitEdits();
        int[] rows = table.getSelectedRows();
        if (rows.length == 0) {
            return;
        }
        List<Task> targets = new ArrayList<>();
        for (int r : rows) {
            targets.add(model.taskAt(r));
        }
        int extra = model.countDescendants(targets);
        if (extra > 0) {
            int answer = JOptionPane.showConfirmDialog(this,
                    "選択したタスクの子タスク " + extra + " 件も一緒に削除します。よろしいですか?",
                    "削除の確認", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.YES_OPTION) {
                return;
            }
        }
        model.removeTasks(targets);
    }

    private void selectRow(int row) {
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
        }
    }

    @Override
    protected void commitEdits() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    // ---- ファイル入出力 ----

    @Override
    protected void loadFrom(Path path) throws IOException {
        List<String[]> rows = CsvIO.read(path);
        if (rows.isEmpty()) {
            throw new IOException("空のファイルです");
        }
        // 1 列目の見出しが ID なら新形式。そうでなければ旧形式(タスク名,開始,終了)として ID を自動採番する
        boolean hasId = rows.get(0)[0].trim().equalsIgnoreCase("ID");

        List<Task> tasks = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        int skipped = 0;
        int auto = 0;
        for (int i = 1; i < rows.size(); i++) {
            String[] r = rows.get(i);
            try {
                Task t;
                if (hasId) {
                    String id = r[0].trim();
                    if (!ID_PATTERN.matcher(id).matches() || !ids.add(id)) {
                        skipped++;
                        continue;
                    }
                    t = newTask(id, r[1], r[2], r[3]);
                    if (r.length > 4) {
                        t.deps.addAll(splitIds(r[4]));
                    }
                } else {
                    String id = String.valueOf(++auto);
                    ids.add(id);
                    t = newTask(id, r[0], r[1], r[2]);
                }
                tasks.add(t);
            } catch (DateTimeParseException | ArrayIndexOutOfBoundsException e) {
                skipped++;
            }
        }
        for (Task t : tasks) { // 存在しない ID や自分自身への依存は捨てる
            t.deps.removeIf(d -> !ids.contains(d) || d.equals(t.id));
        }
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        model.setTasks(tasks);
        chart.recomputeRange();
        if (skipped > 0) {
            Dialogs.error(this, skipped + " 行は ID や日付を読み取れず、読み飛ばしました。");
        }
    }

    private static Task newTask(String id, String name, String start, String end) {
        LocalDate s = LocalDate.parse(start.trim());
        LocalDate e = LocalDate.parse(end.trim());
        return new Task(id, name, s, e.isBefore(s) ? s : e);
    }

    @Override
    protected void writeTo(Path path) throws IOException {
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"ID", "タスク名", "開始", "終了", "依存"});
        for (Task t : model.allTasks()) {
            rows.add(new String[] {t.id, t.name, t.start.toString(), t.end.toString(), String.join(",", t.deps)});
        }
        CsvIO.write(path, rows);
    }

    /** "1.1, 2;3" のような文字列を ID のリストにする(重複は除く)。 */
    private static List<String> splitIds(String text) {
        List<String> ids = new ArrayList<>();
        for (String token : text.split("[,;、\\s]+")) {
            String t = token.trim();
            if (!t.isEmpty() && !ids.contains(t)) {
                ids.add(t);
            }
        }
        return ids;
    }

    private static List<Task> sampleTasks() {
        LocalDate d = LocalDate.now().with(DayOfWeek.MONDAY);
        List<Task> list = new ArrayList<>();
        list.add(sample(d, "1", "要件定義", 0, 6));
        list.add(sample(d, "1.1", "ヒアリング", 0, 2));
        list.add(sample(d, "1.2", "要件まとめ", 3, 6, "1.1"));
        list.add(sample(d, "2", "設計", 7, 15, "1"));
        list.add(sample(d, "2.1", "基本設計", 7, 11));
        list.add(sample(d, "2.2", "詳細設計", 12, 15, "2.1"));
        list.add(sample(d, "3", "実装", 16, 30, "2"));
        list.add(sample(d, "3.1", "バックエンド", 16, 26));
        list.add(sample(d, "3.2", "フロントエンド", 19, 30));
        list.add(sample(d, "4", "テスト", 31, 38, "3"));
        list.add(sample(d, "5", "リリース", 39, 40, "4"));
        return list;
    }

    private static Task sample(LocalDate base, String id, String name, int from, int to, String... deps) {
        Task t = new Task(id, name, base.plusDays(from), base.plusDays(to));
        t.deps.addAll(List.of(deps));
        return t;
    }

    // ---- テーブルモデル ----

    /**
     * タスクの一覧。行 = 「いま見えているタスク」(折りたたまれた子孫は含まない)。
     * 内部では ID 順(親 → 子の深さ優先)に並べて持つ。
     */
    private static final class GanttModel extends AbstractTableModel {

        private static final String[] COLUMNS = {"ID", "タスク名", "開始", "終了", "依存ID"};

        private final List<Task> all = new ArrayList<>();
        private final Map<String, Task> byId = new HashMap<>();
        private final Map<Task, Task> parents = new HashMap<>();   // 直近の祖先(ID の接頭辞で決まる)
        private final Map<Task, Integer> depths = new HashMap<>();
        private final Map<Task, Integer> rowIndex = new HashMap<>();
        private final Set<Task> withChildren = new HashSet<>();
        private final Set<String> collapsed = new HashSet<>();     // 折りたたみ中のタスク ID
        private final List<Task> visible = new ArrayList<>();
        private boolean viewOnly;
        private Consumer<String> onError = msg -> { };

        void setErrorHandler(Consumer<String> handler) {
            this.onError = handler;
        }

        boolean isViewOnlyChange() {
            return viewOnly;
        }

        List<Task> allTasks() {
            return Collections.unmodifiableList(all);
        }

        Task taskAt(int row) {
            return visible.get(row);
        }

        Task byId(String id) {
            return byId.get(id);
        }

        int rowOf(Task t) {
            return rowIndex.getOrDefault(t, -1);
        }

        int depthAt(int row) {
            return depths.get(visible.get(row));
        }

        boolean hasChildren(int row) {
            return withChildren.contains(visible.get(row));
        }

        boolean isCollapsedAt(int row) {
            return collapsed.contains(visible.get(row).id);
        }

        // ---- 構造の更新 ----

        void setTasks(List<Task> tasks) {
            all.clear();
            all.addAll(tasks);
            collapsed.clear();
            rebuild();
            fireTableDataChanged();
        }

        void toggle(int row) {
            Task t = visible.get(row);
            if (!withChildren.contains(t)) {
                return;
            }
            if (!collapsed.remove(t.id)) {
                collapsed.add(t.id);
            }
            fireViewChange();
        }

        void expandAll() {
            collapsed.clear();
            fireViewChange();
        }

        void collapseAll() {
            for (Task t : withChildren) {
                collapsed.add(t.id);
            }
            fireViewChange();
        }

        private void fireViewChange() {
            viewOnly = true;
            try {
                rebuild();
                fireTableDataChanged();
            } finally {
                viewOnly = false;
            }
        }

        /** チャート上のドラッグで日付が変わったときに呼ぶ。 */
        void taskChanged(int row) {
            fireTableRowsUpdated(row, row);
        }

        Task addRoot() {
            long max = 0;
            for (Task t : all) {
                if (t.id.indexOf('.') < 0) {
                    max = Math.max(max, numberOrZero(t.id));
                }
            }
            LocalDate today = LocalDate.now();
            Task t = new Task(uniqueId("", max + 1), "新しいタスク", today, today.plusDays(2));
            all.add(t);
            rebuild();
            fireTableDataChanged();
            return t;
        }

        Task addChild(Task parent) {
            String prefix = parent.id + ".";
            long max = 0;
            for (Task u : all) {
                if (u.id.startsWith(prefix) && u.id.indexOf('.', prefix.length()) < 0) {
                    max = Math.max(max, numberOrZero(u.id.substring(prefix.length())));
                }
            }
            LocalDate end = parent.start.plusDays(2);
            if (end.isAfter(parent.end)) {
                end = parent.end;
            }
            Task t = new Task(uniqueId(prefix, max + 1), "新しいタスク", parent.start, end);
            collapsed.remove(parent.id); // 追加した子が見えるように展開する
            all.add(t);
            rebuild();
            fireTableDataChanged();
            return t;
        }

        /** 選択したタスクの子孫のうち、選択に含まれていないものの数。 */
        int countDescendants(Collection<Task> targets) {
            return withDescendants(targets).size() - new HashSet<>(targets).size();
        }

        void removeTasks(Collection<Task> targets) {
            Set<Task> doomed = withDescendants(targets);
            Set<String> ids = new HashSet<>();
            for (Task t : doomed) {
                ids.add(t.id);
            }
            all.removeAll(doomed);
            for (Task t : all) {
                t.deps.removeIf(ids::contains); // 消したタスクへの依存も外す
            }
            collapsed.removeAll(ids);
            rebuild();
            fireTableDataChanged();
        }

        private Set<Task> withDescendants(Collection<Task> targets) {
            Set<Task> result = new HashSet<>(targets);
            for (Task t : targets) {
                for (Task u : all) {
                    if (u.id.startsWith(t.id + ".")) {
                        result.add(u);
                    }
                }
            }
            return result;
        }

        private String uniqueId(String prefix, long number) {
            long n = number;
            while (byId.containsKey(prefix + n)) {
                n++;
            }
            return prefix + n;
        }

        private static long numberOrZero(String s) {
            try {
                return s.chars().allMatch(Character::isDigit) ? Long.parseLong(s) : 0;
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        /** all を ID 順に並べ直し、親子・深さ・表示行を計算し直す。 */
        private void rebuild() {
            all.sort((a, b) -> compareIds(a.id, b.id));
            byId.clear();
            parents.clear();
            depths.clear();
            rowIndex.clear();
            withChildren.clear();
            visible.clear();
            for (Task t : all) {
                byId.put(t.id, t);
            }
            for (Task t : all) { // 親は必ず先に並ぶので、深さをその場で決められる
                Task p = findParent(t);
                if (p != null) {
                    parents.put(t, p);
                    withChildren.add(p);
                    depths.put(t, depths.get(p) + 1);
                } else {
                    depths.put(t, 0);
                }
            }
            for (Task t : all) {
                boolean hidden = false;
                for (Task p = parents.get(t); p != null; p = parents.get(p)) {
                    if (collapsed.contains(p.id)) {
                        hidden = true;
                        break;
                    }
                }
                if (!hidden) {
                    rowIndex.put(t, visible.size());
                    visible.add(t);
                }
            }
        }

        /** ID の接頭辞をたどり、実在する最も近い祖先を親とする(1.2.3 の親は 1.2、なければ 1)。 */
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

        /** 「.」で区切った各部分を、数字なら数として比べる(1.2 < 1.10)。 */
        static int compareIds(String a, String b) {
            String[] x = a.split("\\.");
            String[] y = b.split("\\.");
            int n = Math.min(x.length, y.length);
            for (int i = 0; i < n; i++) {
                int c = compareSegment(x[i], y[i]);
                if (c != 0) {
                    return c;
                }
            }
            return Integer.compare(x.length, y.length); // 接頭辞(親)が先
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

        // ---- TableModel ----

        @Override
        public int getRowCount() {
            return visible.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Task t = visible.get(row);
            return switch (column) {
                case COL_ID -> t.id;
                case COL_NAME -> t.name;
                case COL_START -> t.start.toString();
                case COL_END -> t.end.toString();
                default -> String.join(",", t.deps);
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            Task t = visible.get(row);
            String s = String.valueOf(value).trim();
            String error = null;
            switch (column) {
                case COL_ID -> error = renameId(t, s); // 内部で更新通知まで行う
                case COL_NAME -> {
                    t.name = s;
                    fireTableRowsUpdated(row, row);
                }
                case COL_START, COL_END -> {
                    error = setDate(t, column, s);
                    if (error == null) {
                        fireTableRowsUpdated(row, row);
                    }
                }
                case COL_DEPS -> {
                    error = setDeps(t, s);
                    if (error == null) {
                        fireTableRowsUpdated(row, row);
                    }
                }
                default -> { }
            }
            if (error != null) {
                onError.accept(error);
            }
        }

        private String setDate(Task t, int column, String text) {
            LocalDate d;
            try {
                d = LocalDate.parse(text);
            } catch (DateTimeParseException e) {
                return "日付は yyyy-MM-dd の形式で入力してください(例: 2026-11-07)";
            }
            if (column == COL_START) {
                t.start = d;
                if (t.end.isBefore(d)) {
                    t.end = d; // 開始 <= 終了 を保つ
                }
            } else {
                t.end = d;
                if (d.isBefore(t.start)) {
                    t.start = d;
                }
            }
            return null;
        }

        /** 依存先の ID を検証して設定する。問題があればメッセージを返す。 */
        private String setDeps(Task t, String text) {
            List<String> ids = splitIds(text);
            for (String id : ids) {
                if (id.equals(t.id)) {
                    return "自分自身には依存できません";
                }
                if (!byId.containsKey(id)) {
                    return "依存先の ID「" + id + "」が見つかりません";
                }
            }
            for (String id : ids) { // 依存先が(間接的にでも)このタスクに依存していたら循環になる
                if (reaches(byId.get(id), t, new HashSet<>())) {
                    return "依存関係が循環します(「" + id + "」は「" + t.id + "」に依存しています)";
                }
            }
            t.deps.clear();
            t.deps.addAll(ids);
            return null;
        }

        private boolean reaches(Task from, Task target, Set<Task> seen) {
            if (from == target) {
                return true;
            }
            if (!seen.add(from)) {
                return false;
            }
            for (String d : from.deps) {
                Task next = byId.get(d);
                if (next != null && reaches(next, target, seen)) {
                    return true;
                }
            }
            return false;
        }

        /**
         * ID を変更する。子孫の ID(接頭辞)、他タスクの依存先、折りたたみ状態も一緒に付け替える。
         * 問題があればメッセージを返す(何も変更しない)。
         */
        private String renameId(Task t, String newId) {
            String old = t.id;
            if (newId.equals(old)) {
                return null;
            }
            if (!ID_PATTERN.matcher(newId).matches()) {
                return "ID は英数字を「.」で区切った形式で入力してください(例: 1、1.1、2.3.1)";
            }
            Map<Task, String> renamed = new HashMap<>();  // 変更するタスク → 新 ID
            Map<String, String> idMap = new HashMap<>();  // 旧 ID → 新 ID
            for (Task u : all) {
                String nid = null;
                if (u == t) {
                    nid = newId;
                } else if (u.id.startsWith(old + ".")) {
                    nid = newId + u.id.substring(old.length());
                }
                if (nid != null) {
                    renamed.put(u, nid);
                    idMap.put(u.id, nid);
                }
            }
            Set<String> others = new HashSet<>();
            for (Task u : all) {
                if (!renamed.containsKey(u)) {
                    others.add(u.id);
                }
            }
            for (String nid : renamed.values()) {
                if (others.contains(nid)) {
                    return "ID「" + nid + "」は既に使われています";
                }
            }
            for (Task u : all) {
                u.deps.replaceAll(d -> idMap.getOrDefault(d, d));
            }
            Set<String> newCollapsed = new HashSet<>();
            for (String c : collapsed) {
                newCollapsed.add(idMap.getOrDefault(c, c));
            }
            collapsed.clear();
            collapsed.addAll(newCollapsed);
            for (Map.Entry<Task, String> e : renamed.entrySet()) {
                e.getKey().id = e.getValue();
            }
            rebuild();
            fireTableDataChanged();
            return null;
        }
    }

    // ---- 名前列: 階層のインデントと ▼/▶ ----

    private final class TreeNameRenderer extends DefaultTableCellRenderer {

        private int depth;
        private boolean parent;
        private boolean collapsed;

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                boolean focus, int row, int column) {
            super.getTableCellRendererComponent(t, value, selected, focus, row, column);
            depth = model.depthAt(row);
            parent = model.hasChildren(row);
            collapsed = model.isCollapsedAt(row);
            setBorder(new EmptyBorder(0, TREE_PAD + depth * INDENT + TOGGLE, 0, 2));
            setFont(parent ? t.getFont().deriveFont(Font.BOLD) : t.getFont()); // 親は太字
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!parent) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(getForeground());
                int x = TREE_PAD + depth * INDENT;
                int cy = getHeight() / 2;
                if (collapsed) { // ▶
                    g2.fillPolygon(new int[] {x + 3, x + 3, x + 9}, new int[] {cy - 5, cy + 5, cy}, 3);
                } else {         // ▼
                    g2.fillPolygon(new int[] {x + 1, x + 11, x + 6}, new int[] {cy - 3, cy - 3, cy + 4}, 3);
                }
            } finally {
                g2.dispose();
            }
        }
    }

    // ---- 日付ヘッダー(1 日単位) ----

    private final class DateHeader extends JComponent {

        private static final String WEEKDAYS = "日月火水木金土";

        DateHeader() {
            setOpaque(true);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                paintHeader(g);
            } finally {
                g.dispose();
            }
        }

        private void paintHeader(Graphics2D g) {
            Color bg = UIManager.getColor("TableHeader.background");
            Color fg = UIManager.getColor("TableHeader.foreground");
            Color line = new Color(128, 128, 128, 90);
            g.setColor(bg != null ? bg : new Color(0xEEEEEE));
            g.fillRect(0, 0, getWidth(), getHeight());
            FontMetrics fm = g.getFontMetrics();
            int totalDays = chart.totalDays;
            LocalDate origin = chart.origin;

            // 1 段目: 年月(スクロールしても見えている左端に追従する)
            int d = 0;
            int visibleLeft = getVisibleRect().x;
            while (d < totalDays) {
                LocalDate date = origin.plusDays(d);
                int monthEnd = Math.min(totalDays, d + date.lengthOfMonth() - date.getDayOfMonth() + 1);
                int segX = d * DAY_W;
                int segEnd = monthEnd * DAY_W;
                String label = date.getYear() + "年" + date.getMonthValue() + "月";
                if (fm.stringWidth(label) > segEnd - segX - 8) {
                    label = date.getMonthValue() + "月"; // 幅が足りないときは月だけにする
                }
                int lx = Math.max(Math.min(Math.max(segX, visibleLeft) + 4, segEnd - fm.stringWidth(label) - 4),
                        segX + 2);
                Shape oldClip = g.getClip();
                g.clipRect(segX, 0, segEnd - segX - 1, 16); // 隣の月にはみ出さない
                g.setColor(fg != null ? fg : Color.BLACK);
                g.drawString(label, lx, 12);
                g.setClip(oldClip);
                g.setColor(line);
                g.drawLine(segEnd - 1, 0, segEnd - 1, HEADER_H); // 月の区切り
                d = monthEnd;
            }

            // 2・3 段目: 日と曜日(1 日ごと)
            for (int i = 0; i < totalDays; i++) {
                LocalDate date = origin.plusDays(i);
                int x = i * DAY_W;
                DayOfWeek dow = date.getDayOfWeek();
                Color c = dow == DayOfWeek.SUNDAY ? new Color(0xd62728)
                        : dow == DayOfWeek.SATURDAY ? new Color(0x1f77b4)
                        : (fg != null ? fg : Color.BLACK);
                g.setColor(c);
                String day = String.valueOf(date.getDayOfMonth());
                g.drawString(day, x + (DAY_W - fm.stringWidth(day)) / 2, 29);
                String wd = String.valueOf(WEEKDAYS.charAt(dow.getValue() % 7));
                g.drawString(wd, x + (DAY_W - fm.stringWidth(wd)) / 2, 44);
                g.setColor(line);
                g.drawLine(x + DAY_W - 1, 16, x + DAY_W - 1, HEADER_H);
            }
            g.setColor(line);
            g.drawLine(0, 16, getWidth(), 16);
            g.drawLine(0, HEADER_H - 1, getWidth(), HEADER_H - 1);
        }
    }

    // ---- ガントチャート本体(タイムライン) ----

    private final class GanttChart extends JComponent {

        private final Color barColor = new Color(0x4a90d9);
        private final Color parentBarColor = new Color(0x34495e);
        private final Color arrowColor = new Color(0x555555);
        private final Color weekendColor = new Color(128, 128, 128, 28);
        private final Color gridColor = new Color(128, 128, 128, 60);
        private final Color gridStrongColor = new Color(128, 128, 128, 120);

        private LocalDate origin = LocalDate.now(); // 左端の日付
        private int totalDays = 30;

        // ドラッグ状態
        private boolean dragging;
        private Task dragTask;
        private int dragRow = -1;
        private DragMode dragMode;
        private int pressX;
        private LocalDate pressStart;
        private LocalDate pressEnd;

        GanttChart() {
            setOpaque(true);
            setBackground(UIManager.getColor("Table.background"));
            // モデルが変わったらチャートを更新(ドラッグ中は表示範囲を固定して、バーが勝手に動かないようにする)
            model.addTableModelListener(e -> {
                if (!dragging) {
                    recomputeRange();
                } else {
                    repaint();
                }
            });

            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int row = e.getY() / ROW_H;
                    if (row < model.getRowCount()) {
                        table.setRowSelectionInterval(row, row);
                    }
                    Hit hit = hit(e.getX(), e.getY());
                    if (hit != null) {
                        dragging = true;
                        dragTask = model.taskAt(hit.row());
                        dragRow = hit.row();
                        dragMode = hit.mode();
                        pressX = e.getX();
                        pressStart = dragTask.start;
                        pressEnd = dragTask.end;
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (dragTask == null) {
                        return;
                    }
                    int delta = Math.round((e.getX() - pressX) / (float) DAY_W);
                    switch (dragMode) {
                        case MOVE -> {
                            dragTask.start = pressStart.plusDays(delta);
                            dragTask.end = pressEnd.plusDays(delta);
                        }
                        case RESIZE_START -> { // 左端: 開始日を変える(終了日より後にはならない)
                            LocalDate s = pressStart.plusDays(delta);
                            dragTask.start = s.isAfter(pressEnd) ? pressEnd : s;
                        }
                        case RESIZE_END -> {   // 右端: 終了日を変える(開始日より前にはならない)
                            LocalDate en = pressEnd.plusDays(delta);
                            dragTask.end = en.isBefore(pressStart) ? pressStart : en;
                        }
                    }
                    model.taskChanged(dragRow);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (dragTask != null) {
                        dragTask = null;
                        dragRow = -1;
                        dragging = false;
                        recomputeRange(); // 離したときに表示範囲を再計算
                    }
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    Hit hit = hit(e.getX(), e.getY());
                    int cursor = Cursor.DEFAULT_CURSOR;
                    if (hit != null) {
                        cursor = switch (hit.mode()) {
                            case RESIZE_START -> Cursor.W_RESIZE_CURSOR;
                            case RESIZE_END -> Cursor.E_RESIZE_CURSOR;
                            case MOVE -> Cursor.MOVE_CURSOR;
                        };
                    }
                    setCursor(Cursor.getPredefinedCursor(cursor));
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        /** 全タスクが収まるように表示範囲とサイズを計算し直す(折りたたみの影響は受けない)。 */
        void recomputeRange() {
            List<Task> tasks = model.allTasks();
            if (tasks.isEmpty()) {
                origin = LocalDate.now().minusDays(3);
                totalDays = 30;
            } else {
                LocalDate min = tasks.get(0).start;
                LocalDate max = tasks.get(0).end;
                for (Task t : tasks) {
                    if (t.start.isBefore(min)) {
                        min = t.start;
                    }
                    if (t.end.isAfter(max)) {
                        max = t.end;
                    }
                }
                origin = min.minusDays(3);
                totalDays = (int) ChronoUnit.DAYS.between(origin, max) + 1 + 14;
            }
            setPreferredSize(new Dimension(totalDays * DAY_W, Math.max(model.getRowCount(), 1) * ROW_H));
            dateHeader.setPreferredSize(new Dimension(totalDays * DAY_W, HEADER_H));
            revalidate();
            dateHeader.revalidate();
            repaint();
            dateHeader.repaint();
        }

        void scrollToRow(int row) {
            Rectangle vr = getVisibleRect();
            scrollRectToVisible(new Rectangle(vr.x, row * ROW_H, Math.max(vr.width, 1), ROW_H));
        }

        private int xOfDate(LocalDate d) {
            return (int) ChronoUnit.DAYS.between(origin, d) * DAY_W;
        }

        private int barWidth(Task t) {
            return ((int) ChronoUnit.DAYS.between(t.start, t.end) + 1) * DAY_W;
        }

        /** (x, y) にあるバーとつかんだ位置(本体/左端/右端)。なければ null。 */
        private Hit hit(int x, int y) {
            int row = y / ROW_H;
            if (y < 0 || row >= model.getRowCount()) {
                return null;
            }
            Task t = model.taskAt(row);
            int bx = xOfDate(t.start);
            int bw = barWidth(t);
            if (x < bx || x >= bx + bw) {
                return null;
            }
            int edge = Math.min(EDGE, bw / 3);
            DragMode mode = x < bx + edge ? DragMode.RESIZE_START
                    : x >= bx + bw - edge ? DragMode.RESIZE_END
                    : DragMode.MOVE;
            return new Hit(row, mode);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                paintChart(g);
            } finally {
                g.dispose();
            }
        }

        private void paintChart(Graphics2D g) {
            int w = getWidth();
            int h = getHeight();
            g.setColor(getBackground());
            g.fillRect(0, 0, w, h);

            // 日ごとの縦線と、週末の背景
            for (int d = 0; d < totalDays; d++) {
                LocalDate date = origin.plusDays(d);
                int x = d * DAY_W;
                DayOfWeek dow = date.getDayOfWeek();
                if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                    g.setColor(weekendColor);
                    g.fillRect(x, 0, DAY_W, h);
                }
                g.setColor(dow == DayOfWeek.MONDAY || date.getDayOfMonth() == 1 ? gridStrongColor : gridColor);
                g.drawLine(x, 0, x, h);
            }

            // 今日の線
            LocalDate today = LocalDate.now();
            if (!today.isBefore(origin) && today.isBefore(origin.plusDays(totalDays))) {
                int tx = xOfDate(today) + DAY_W / 2;
                g.setColor(new Color(0xd62728));
                g.drawLine(tx, 0, tx, h);
            }

            // 選択行の強調と行の区切り線(左のグリッドの行と高さがそろっている)
            Color sel = table.getSelectionBackground();
            int rows = model.getRowCount();
            for (int i = 0; i < rows; i++) {
                int y = i * ROW_H;
                if (table.isRowSelected(i)) {
                    g.setColor(new Color(sel.getRed(), sel.getGreen(), sel.getBlue(), 50));
                    g.fillRect(0, y, w, ROW_H);
                }
                g.setColor(gridColor);
                g.drawLine(0, y + ROW_H - 1, w, y + ROW_H - 1);
            }

            // バー
            for (int i = 0; i < rows; i++) {
                paintBar(g, i);
            }

            // 依存の矢印(バーの上に重ねる)
            g.setStroke(new BasicStroke(1.3f));
            g.setColor(arrowColor);
            for (int i = 0; i < rows; i++) {
                Task succ = model.taskAt(i);
                for (String id : succ.deps) {
                    Task pred = model.byId(id);
                    int j = pred == null ? -1 : model.rowOf(pred);
                    if (j >= 0) { // 折りたたまれて見えていない先行タスクへの矢印は描かない
                        paintArrow(g, pred, j, succ, i);
                    }
                }
            }
        }

        private void paintBar(Graphics2D g, int row) {
            Task t = model.taskAt(row);
            int y = row * ROW_H;
            int bx = xOfDate(t.start);
            int bw = barWidth(t);
            boolean parent = model.hasChildren(row);
            boolean active = t == dragTask;
            if (parent) { // 親は「まとめバー」(細いバー + 両端の三角)
                g.setColor(active ? parentBarColor.brighter() : parentBarColor);
                int top = y + 8;
                g.fillRect(bx + 1, top, bw - 2, 10);
                g.fillPolygon(new int[] {bx + 1, bx + 9, bx + 1},
                        new int[] {top + 10, top + 10, top + 17}, 3);
                g.fillPolygon(new int[] {bx + bw - 1, bx + bw - 9, bx + bw - 1},
                        new int[] {top + 10, top + 10, top + 17}, 3);
            } else {
                g.setColor(active ? barColor.darker() : barColor);
                g.fillRoundRect(bx + 1, y + 5, bw - 2, ROW_H - 10, 8, 8);
            }
        }

        /** 先行タスクの終了(右端)から、後続タスクの開始(左端)へ、直角に折れる矢印を描く。 */
        private void paintArrow(Graphics2D g, Task pred, int predRow, Task succ, int succRow) {
            int x1 = xOfDate(pred.end) + DAY_W;
            int y1 = predRow * ROW_H + ROW_H / 2;
            int x2 = xOfDate(succ.start);
            int y2 = succRow * ROW_H + ROW_H / 2;

            Path2D.Double p = new Path2D.Double();
            p.moveTo(x1, y1);
            if (x2 >= x1 + 12) { // 十分な間隔があるとき: 右へ → 縦へ → 右へ
                int mx = x1 + 6;
                p.lineTo(mx, y1);
                p.lineTo(mx, y2);
            } else {             // 隙間がないとき: 行の間を回り込む
                int ymid = y2 > y1 ? predRow * ROW_H + ROW_H - 2 : predRow * ROW_H + 2;
                p.lineTo(x1 + 6, y1);
                p.lineTo(x1 + 6, ymid);
                p.lineTo(x2 - 6, ymid);
                p.lineTo(x2 - 6, y2);
            }
            p.lineTo(x2, y2);
            g.draw(p);
            g.fillPolygon(new int[] {x2, x2 - 6, x2 - 6}, new int[] {y2, y2 - 3, y2 + 3}, 3); // 矢じり
        }
    }
}
