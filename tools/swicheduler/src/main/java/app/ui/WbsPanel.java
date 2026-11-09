package app.ui;

import app.domain.AutoPlanner;
import app.domain.Member;
import app.domain.PlanActual;
import app.domain.Project;
import app.domain.Rescheduler;
import app.domain.Task;
import app.domain.Workload;
import app.domain.WbsEditor;
import app.domain.WbsTree;
import app.io.CsvIO;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.swing.Action;
import javax.swing.DefaultCellEditor;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * WBS の表での編集画面。親タスク(子を持つタスク)の工数・日付・進捗・実績は子から自動計算されるので編集できず、
 * 担当者も割り当てられない。予定終了日は「開始日・担当・工数」がそろっていれば自動計算される(灰色のセル)。
 */
public final class WbsPanel extends JPanel implements Screen {

    private static final String[] COLUMNS = {
        "ID", "タスク名", "担当", "工数(h)", "実工数(h)", "予定開始", "予定終了", "進捗(%)", "実績開始", "実績終了",
        "遅れ(日)", "依存ID"};
    private static final int C_ID = 0;
    private static final int C_NAME = 1;
    private static final int C_ASSIGNEE = 2;
    private static final int C_EFFORT = 3;
    private static final int C_ACT_EFFORT = 4;
    private static final int C_START = 5;
    private static final int C_END = 6;
    private static final int C_PROGRESS = 7;
    private static final int C_ACT_START = 8;
    private static final int C_ACT_END = 9;
    private static final int C_DELAY = 10;
    private static final int C_DEPS = 11;

    private static final String FILTER_ALL = "(すべて)";
    private static final String FILTER_UNASSIGNED = "(未割当)";

    private final ProjectSession session;
    private final WbsTableModel model = new WbsTableModel();
    private final JTable table = new JTable(model);
    private final JComboBox<String> assigneeCombo = new JComboBox<>();
    private final JComboBox<String> filterCombo = new JComboBox<>();
    private final JLabel countLabel = new JLabel();
    private String filterKey;       // null = すべて、"" = 未割当、それ以外 = その担当者
    private boolean updatingFilter; // コンボの中身を入れ替えている間は、選択イベントを無視する

    public WbsPanel(ProjectSession session) {
        super(new BorderLayout());
        this.session = session;

        table.setRowHeight(24);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.setFillsViewportHeight(true);
        int[] widths = {52, 200, 76, 64, 72, 92, 92, 64, 92, 92, 64, 90};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.setDefaultRenderer(Object.class, new CellRenderer());
        table.getColumnModel().getColumn(C_NAME).setCellRenderer(new TreeNameRenderer(model));
        table.getColumnModel().getColumn(C_ASSIGNEE).setCellEditor(new DefaultCellEditor(assigneeCombo));
        TreeNameRenderer.installToggle(table, C_NAME, model, row -> {
            commitEdits();
            session.toggleCollapsed(model.taskAt(row).id);
        });
        // JTable 標準の貼り付けは何もしないので、Ctrl+V (Mac は Cmd+V) を TSV 貼り付けに差し替える
        table.getActionMap().put("paste", Screen.action("paste", this::paste));

        filterCombo.addActionListener(e -> {
            if (updatingFilter) {
                return;
            }
            commitEdits();
            int i = filterCombo.getSelectedIndex();
            filterKey = i <= 0 ? null : i == 1 ? "" : (String) filterCombo.getSelectedItem();
            model.refresh();
        });
        JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        filterBar.add(new JLabel("担当者で絞り込み:"));
        filterBar.add(filterCombo);
        filterBar.add(countLabel);

        add(filterBar, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        session.addListener(this::refresh);
        refresh();
    }

    @Override
    public String title() {
        return "WBS";
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public List<Action> operations() {
        return List.of(
                Screen.action("タスク追加", this::addTask),
                Screen.action("子タスク追加", this::addChildTask),
                Screen.action("タスク分割...", this::splitTask),
                Screen.action("タスク削除", this::deleteTasks),
                Screen.action("自動割当(空き項目を埋める)", this::autoFill),
                Screen.action("担当者の絞り込みを解除", () -> {
                    filterCombo.setSelectedIndex(0);
                }),
                Screen.action("貼り付け (TSV)",
                        KeyStroke.getKeyStroke(KeyEvent.VK_V, Screen.shortcutMask()), this::paste),
                Screen.action("すべて展開", () -> {
                    commitEdits();
                    session.expandAll();
                }),
                Screen.action("すべて折りたたむ", () -> {
                    commitEdits();
                    WbsTree tree = WbsTree.of(session.project().tasks);
                    Set<String> parents = new HashSet<>();
                    for (Task t : tree.all()) {
                        if (!tree.isLeaf(t)) {
                            parents.add(t.id);
                        }
                    }
                    session.collapseAll(parents);
                }));
    }

    @Override
    public void commitEdits() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    private void refresh() {
        assigneeCombo.removeAllItems();
        assigneeCombo.addItem("");
        updatingFilter = true;
        filterCombo.removeAllItems();
        filterCombo.addItem(FILTER_ALL);
        filterCombo.addItem(FILTER_UNASSIGNED);
        int selected = filterKey == null ? 0 : filterKey.isEmpty() ? 1 : -1;
        for (Member m : session.project().members) {
            assigneeCombo.addItem(m.name);
            filterCombo.addItem(m.name);
            if (m.name.equals(filterKey)) {
                selected = filterCombo.getItemCount() - 1;
            }
        }
        if (selected < 0) { // 絞り込み中の担当者が削除された
            filterKey = null;
            selected = 0;
        }
        filterCombo.setSelectedIndex(selected);
        updatingFilter = false;
        model.refresh();
    }

    private void showError(String message) {
        // セルエディタの確定処理中にダイアログを出すと再入するので、確定後に表示する
        SwingUtilities.invokeLater(() -> Dialogs.error(this, message));
    }

    // ---- タスクの追加・分割・削除 ----

    private void addTask() {
        commitEdits();
        Task t = session.apply(WbsEditor::addRoot);
        select(t.id);
    }

    private Task selectedTask() {
        int row = table.getSelectedRow();
        return row < 0 ? null : model.taskAt(row);
    }

    private void addChildTask() {
        commitEdits();
        Task parent = selectedTask();
        if (parent == null) {
            Dialogs.info(this, "親にするタスクの行を選んでから実行してください。");
            return;
        }
        String parentId = parent.id;
        session.expand(parentId);
        Task child = session.apply(e -> e.addChild(parentId));
        select(child.id);
    }

    private void splitTask() {
        commitEdits();
        Task t = selectedTask();
        if (t == null) {
            Dialogs.info(this, "分割するタスクの行を選んでから実行してください。");
            return;
        }
        String input = JOptionPane.showInputDialog(this,
                "「" + t.name + "」をいくつに分割しますか?\n工数は均等に分け、担当は全員に引き継ぎます。", "2");
        if (input == null) {
            return;
        }
        int parts;
        try {
            parts = Integer.parseInt(input.trim());
        } catch (NumberFormatException e) {
            Dialogs.error(this, "分割数は整数で入力してください");
            return;
        }
        String id = t.id;
        String error = session.edit(e -> e.splitTask(id, parts));
        if (error != null) {
            Dialogs.error(this, error);
        } else {
            session.expand(id);
        }
    }

    private void deleteTasks() {
        commitEdits();
        int[] rows = table.getSelectedRows();
        if (rows.length == 0) {
            return;
        }
        List<String> ids = new ArrayList<>();
        for (int r : rows) {
            ids.add(model.taskAt(r).id);
        }
        int collateral = new WbsEditor(session.project(), session::today).countCollateral(ids);
        if (collateral > 0 && !Dialogs.confirm(this,
                "選択したタスクの子タスク " + collateral + " 件も一緒に削除します。よろしいですか?", "削除の確認")) {
            return;
        }
        session.apply(e -> {
            e.removeTasks(ids);
            return null;
        });
    }

    /** タスク名と工数があり未完了のタスクの、空いている担当・予定開始・予定終了を埋める。 */
    private void autoFill() {
        commitEdits();
        AutoPlanner.Result result = session.modify(p -> AutoPlanner.fill(p, session.today()));
        StringBuilder msg = new StringBuilder();
        msg.append(result.filled().size()).append(" 件のタスクの担当・予定を割り当てました。");
        if (!result.skipped().isEmpty()) {
            msg.append("\n\n割り当てられなかったタスク:");
            result.skipped().forEach((id, reason) -> msg.append("\n  ").append(id).append(": ").append(reason));
        }
        Dialogs.info(this, msg.toString());
    }

    private void select(String id) {
        int row = model.rowOfId(id);
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
        }
    }

    // ---- TSV の貼り付け ----

    private void paste() {
        commitEdits();
        String text;
        try {
            Transferable t = Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
            if (t == null || !t.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                return;
            }
            text = (String) t.getTransferData(DataFlavor.stringFlavor);
        } catch (UnsupportedFlavorException | IOException | IllegalStateException e) {
            Dialogs.error(this, "クリップボードを読み取れませんでした: " + e.getMessage());
            return;
        }
        pasteText(text);
    }

    /**
     * TSV を、選択中のセルを左上にして貼り付ける。セルごとに通常の編集と同じ検証をする
     * (編集できないセルは飛ばす)。行が足りなければ新しいタスクを追加する。
     */
    void pasteText(String text) {
        List<String[]> cells = CsvIO.parse(text, '\t', false);
        if (cells.isEmpty()) {
            return;
        }
        int row0 = Math.max(table.getSelectedRow(), 0);
        int col0 = Math.max(table.getSelectedColumn(), 0);
        List<String> errors = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            String id;
            if (row0 + i < model.getRowCount()) {
                id = model.taskAt(row0 + i).id;
            } else {
                id = session.apply(WbsEditor::addRoot).id;
            }
            String[] line = cells.get(i);
            for (int j = 0; j < line.length && col0 + j < table.getColumnCount(); j++) {
                int col = table.convertColumnIndexToModel(col0 + j);
                int row = model.rowOfId(id);
                if (row < 0 || !model.isCellEditable(row, col)) {
                    continue;
                }
                String error = applyCell(id, col, line[j].trim());
                if (error != null) {
                    errors.add(id + " の「" + COLUMNS[col] + "」: " + error);
                } else if (col == C_ID && !line[j].trim().isEmpty()) {
                    id = line[j].trim(); // ID を変えたら、以降のセルは新しい ID で探す
                }
            }
        }
        if (!errors.isEmpty()) {
            String shown = String.join("\n", errors.subList(0, Math.min(8, errors.size())));
            Dialogs.error(this, errors.size() + " 件のセルは貼り付けられませんでした:\n" + shown
                    + (errors.size() > 8 ? "\n…" : ""));
        }
    }

    private String applyCell(String id, int col, String s) {
        return session.edit(e -> switch (col) {
            case C_ID -> e.setId(id, s);
            case C_NAME -> e.setName(id, s);
            case C_ASSIGNEE -> e.setAssignee(id, s);
            case C_EFFORT -> e.setEffort(id, s);
            case C_ACT_EFFORT -> e.setActualEffort(id, s);
            case C_START -> e.setPlanStart(id, s);
            case C_END -> e.setPlanEnd(id, s);
            case C_PROGRESS -> e.setProgress(id, s);
            case C_ACT_START -> e.setActualStart(id, s);
            case C_ACT_END -> e.setActualEnd(id, s);
            case C_DEPS -> e.setDeps(id, s);
            default -> null;
        });
    }

    // ---- テーブルモデル ----

    private final class WbsTableModel extends AbstractTableModel implements TreeNameRenderer.RowInfo {

        private WbsTree tree = WbsTree.of(List.of());
        private List<Task> rows = List.of();
        private Set<String> overloaded = Set.of();

        void refresh() {
            Project p = session.project();
            tree = WbsTree.of(p.tasks);
            List<Task> visible = tree.visible(session.collapsed());
            if (filterKey != null) { // 条件に合う葉と、その親だけ残す(親の値は全体の集計のまま)
                String key = filterKey;
                Set<Task> keep = tree.withAncestors(t -> key.isEmpty() ? t.assignee == null : key.equals(t.assignee));
                visible = visible.stream().filter(keep::contains).toList();
            }
            rows = visible;
            overloaded = Workload.overloadedTaskIds(p);
            countLabel.setText(filterKey == null ? "" : "(" + rows.size() + " 行を表示中)");
            fireTableDataChanged();
        }

        boolean isOverloaded(int row) {
            return overloaded.contains(rows.get(row).id);
        }

        Task taskAt(int row) {
            return rows.get(row);
        }

        int rowOfId(String id) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).id.equals(id)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int getRowCount() {
            return rows.size();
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
            Task t = rows.get(row);
            boolean parent = !tree.isLeaf(t);
            return switch (column) {
                case C_ID, C_NAME, C_DEPS -> true;
                case C_DELAY -> false;
                case C_END -> !parent && !Rescheduler.isEndDerived(session.project(), tree, t);
                default -> !parent; // 担当・工数・日付・進捗・実績は、親では自動計算される
            };
        }

        @Override
        public Object getValueAt(int row, int column) {
            Task t = rows.get(row);
            return switch (column) {
                case C_ID -> t.id;
                case C_NAME -> t.name;
                case C_ASSIGNEE -> t.assignee == null ? "" : t.assignee;
                case C_EFFORT -> t.effort == null ? "" : number(t.effort);
                case C_ACT_EFFORT -> t.actualEffort == null ? "" : number(t.actualEffort);
                case C_START -> t.planStart == null ? "" : t.planStart.toString();
                case C_END -> t.planEnd == null ? "" : t.planEnd.toString();
                case C_PROGRESS -> String.valueOf(t.progress);
                case C_ACT_START -> t.actualStart == null ? "" : t.actualStart.toString();
                case C_ACT_END -> t.actualEnd == null ? "" : t.actualEnd.toString();
                case C_DELAY -> delayText(t);
                default -> String.join(",", t.deps);
            };
        }

        private String delayText(Task t) {
            Integer d = PlanActual.delayDays(t, session.today());
            if (d == null || (d == 0 && !t.isComplete())) {
                return "";
            }
            return d > 0 ? "+" + d : String.valueOf(d);
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String error = applyCell(rows.get(row).id, column, String.valueOf(value).trim());
            if (error != null) {
                showError(error);
            }
        }

        @Override
        public int depthAt(int row) {
            return tree.depth(rows.get(row));
        }

        @Override
        public boolean hasChildren(int row) {
            return !tree.isLeaf(rows.get(row));
        }

        @Override
        public boolean isCollapsed(int row) {
            return session.collapsed().contains(rows.get(row).id);
        }
    }

    private static String number(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    /** 自動計算で編集できないセルを薄い灰色にし、遅れは赤で示す。数値の列は右寄せ。 */
    private final class CellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                boolean focus, int row, int column) {
            super.getTableCellRendererComponent(t, value, selected, focus, row, column);
            int col = t.convertColumnIndexToModel(column);
            setHorizontalAlignment(col == C_EFFORT || col == C_ACT_EFFORT || col == C_PROGRESS || col == C_DELAY
                    ? RIGHT : LEFT);
            setToolTipText(null);
            if (!selected) {
                Color base = t.getBackground();
                setBackground(model.isCellEditable(row, col) ? base
                        : new Color((int) (base.getRed() * 0.94), (int) (base.getGreen() * 0.94),
                                (int) (base.getBlue() * 0.94)));
                Task task = model.taskAt(row);
                boolean late = col == C_DELAY && value != null && value.toString().startsWith("+");
                // 実工数が見積(工数)を超えている
                boolean overBudget = col == C_ACT_EFFORT && task.actualEffort != null && task.effort != null
                        && task.actualEffort > task.effort + 1e-9;
                // 稼働超過の日に作業が割り当てられている(「担当者別稼働」画面で確認できる)
                boolean overload = col == C_ASSIGNEE && model.isOverloaded(row);
                setForeground(late || overBudget || overload ? new Color(0xd62728) : t.getForeground());
                if (overload) {
                    setToolTipText("この担当者は、稼働時間を超える日があります(「担当者別稼働」画面で確認できます)");
                }
            }
            return this;
        }
    }
}
