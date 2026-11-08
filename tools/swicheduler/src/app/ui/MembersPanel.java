package app.ui;

import app.domain.Member;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;

/**
 * 担当者の管理。標準の勤務曜日と 1 日の稼働時間、および日付ごとの個別の稼働調整(休暇・半休・休日出勤など)。
 * 稼働時間は、担当者のタスクの終了日の計算と自動割当に使われる。
 */
public final class MembersPanel extends JPanel implements Screen {

    private static final String DAYS = "月火水木金土日";

    private final ProjectSession session;
    private final MemberModel memberModel = new MemberModel();
    private final JTable memberTable = new JTable(memberModel);
    private final AdjustmentModel adjustmentModel = new AdjustmentModel();
    private final JTable adjustmentTable = new JTable(adjustmentModel);
    private final JLabel adjustmentTitle = new JLabel();
    private String selectedName;

    public MembersPanel(ProjectSession session) {
        super(new BorderLayout());
        this.session = session;

        for (JTable t : List.of(memberTable, adjustmentTable)) {
            t.setRowHeight(24);
            t.setFillsViewportHeight(true);
            t.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        }
        memberTable.getColumnModel().getColumn(0).setPreferredWidth(160);
        for (int i = 1; i <= 7; i++) {
            memberTable.getColumnModel().getColumn(i).setPreferredWidth(44);
        }
        memberTable.getColumnModel().getColumn(8).setPreferredWidth(110);
        memberTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = memberTable.getSelectedRow();
                selectedName = row < 0 ? null : session.project().members.get(row).name;
                adjustmentModel.refresh();
            }
        });

        JPanel bottom = new JPanel(new BorderLayout());
        adjustmentTitle.setBorder(new EmptyBorder(6, 6, 6, 6));
        bottom.add(adjustmentTitle, BorderLayout.NORTH);
        bottom.add(new JScrollPane(adjustmentTable), BorderLayout.CENTER);
        JScrollPane top = new JScrollPane(memberTable);
        top.setPreferredSize(new Dimension(600, 180));
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, bottom);
        split.setResizeWeight(0.35);
        add(split, BorderLayout.CENTER);

        session.addListener(this::refresh);
        refresh();
    }

    @Override
    public String title() {
        return "担当者";
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public List<Action> operations() {
        return List.of(
                Screen.action("担当者追加...", this::addMember),
                Screen.action("担当者削除", this::removeMember),
                Screen.action("稼働調整を追加(1日)...", this::addAdjustment),
                Screen.action("稼働調整を追加(期間)...", this::addAdjustmentRange),
                Screen.action("稼働調整を削除", this::removeAdjustments));
    }

    @Override
    public void commitEdits() {
        for (JTable t : List.of(memberTable, adjustmentTable)) {
            if (t.isEditing()) {
                t.getCellEditor().stopCellEditing();
            }
        }
    }

    private void refresh() {
        memberModel.fireTableDataChanged();
        List<Member> members = session.project().members;
        int index = -1;
        for (int i = 0; i < members.size(); i++) {
            if (members.get(i).name.equals(selectedName)) {
                index = i;
            }
        }
        if (index < 0 && !members.isEmpty()) {
            index = 0;
            selectedName = members.get(0).name;
        } else if (members.isEmpty()) {
            selectedName = null;
        }
        if (index >= 0 && memberTable.getSelectedRow() != index) {
            memberTable.setRowSelectionInterval(index, index);
        }
        adjustmentModel.refresh();
    }

    private void showError(String message) {
        SwingUtilities.invokeLater(() -> Dialogs.error(this, message));
    }

    private void report(String error) {
        if (error != null) {
            Dialogs.error(this, error);
        }
    }

    // ---- 操作 ----

    private void addMember() {
        commitEdits();
        String[] v = Dialogs.promptFields(this, "担当者追加", new String[] {"担当者名", "稼働時間(時間/日)"},
                new String[] {"", "8"});
        if (v != null) {
            report(session.editResources(e -> e.addMember(v[0], v[1])));
        }
    }

    private void removeMember() {
        commitEdits();
        if (selectedName == null) {
            return;
        }
        String name = selectedName;
        if (Dialogs.confirm(this, "担当者「" + name + "」を削除します。担当していたタスクは担当なしになります(予定の日付は残ります)。",
                "削除の確認")) {
            report(session.editResources(e -> e.removeMember(name)));
        }
    }

    private void addAdjustment() {
        commitEdits();
        if (selectedName == null) {
            return;
        }
        String name = selectedName;
        String[] v = Dialogs.promptFields(this, "稼働調整を追加(" + name + ")",
                new String[] {"日付(yyyy-MM-dd)", "稼働時間(0 = 休み)", "メモ"},
                new String[] {session.today().toString(), "0", "休暇"});
        if (v != null) {
            report(session.editResources(e -> e.addAdjustment(name, v[0], v[1], v[2])));
        }
    }

    private void addAdjustmentRange() {
        commitEdits();
        if (selectedName == null) {
            return;
        }
        String name = selectedName;
        String[] v = Dialogs.promptFields(this, "稼働調整を期間で追加(" + name + ")",
                new String[] {"開始日(yyyy-MM-dd)", "終了日(yyyy-MM-dd)", "稼働時間(0 = 休み)", "メモ"},
                new String[] {session.today().toString(), session.today().plusDays(4).toString(), "0", "休暇"});
        if (v != null) {
            report(session.editResources(e -> e.addAdjustmentRange(name, v[0], v[1], v[2], v[3])));
        }
    }

    private void removeAdjustments() {
        commitEdits();
        if (selectedName == null) {
            return;
        }
        List<LocalDate> dates = new ArrayList<>();
        for (int row : adjustmentTable.getSelectedRows()) {
            dates.add(adjustmentModel.dateAt(row));
        }
        String name = selectedName;
        if (!dates.isEmpty()) {
            report(session.editResources(e -> e.removeAdjustments(name, dates)));
        }
    }

    // ---- 担当者の表 ----

    private final class MemberModel extends AbstractTableModel {

        @Override
        public int getRowCount() {
            return session.project().members.size();
        }

        @Override
        public int getColumnCount() {
            return 9;
        }

        @Override
        public String getColumnName(int column) {
            if (column == 0) {
                return "担当者名";
            }
            return column <= 7 ? String.valueOf(DAYS.charAt(column - 1)) : "稼働時間(h/日)";
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return column >= 1 && column <= 7 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Member m = session.project().members.get(row);
            if (column == 0) {
                return m.name;
            }
            if (column <= 7) {
                return m.workDays.contains(DayOfWeek.of(column));
            }
            return m.hoursPerDay == Math.rint(m.hoursPerDay) ? String.valueOf((long) m.hoursPerDay)
                    : String.valueOf(m.hoursPerDay);
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String name = session.project().members.get(row).name;
            String error;
            if (column == 0) {
                error = session.editResources(e -> e.renameMember(name, String.valueOf(value)));
            } else if (column <= 7) {
                error = session.editResources(e -> e.setWorkDay(name, DayOfWeek.of(column), (Boolean) value));
            } else {
                error = session.editResources(e -> e.setHoursPerDay(name, String.valueOf(value)));
            }
            if (error != null) {
                showError(error);
            }
        }
    }

    // ---- 個別の稼働調整の表(選択中の担当者) ----

    private final class AdjustmentModel extends AbstractTableModel {

        private List<Map.Entry<LocalDate, Member.Adjustment>> rows = List.of();

        void refresh() {
            Member m = session.project().member(selectedName);
            rows = m == null ? List.of() : new ArrayList<>(m.adjustments.entrySet());
            adjustmentTitle.setText(m == null ? "個別の稼働調整"
                    : "個別の稼働調整: " + m.name + "(0 = 休み。勤務日でない日に入れると休日出勤。祝日より優先されます)");
            fireTableDataChanged();
        }

        LocalDate dateAt(int row) {
            return rows.get(row).getKey();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return new String[] {"日付", "稼働時間(h)", "メモ"}[column];
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Map.Entry<LocalDate, Member.Adjustment> e = rows.get(row);
            return switch (column) {
                case 0 -> e.getKey().toString();
                case 1 -> e.getValue().hours() == Math.rint(e.getValue().hours())
                        ? String.valueOf((long) e.getValue().hours()) : String.valueOf(e.getValue().hours());
                default -> e.getValue().note() == null ? "" : e.getValue().note();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            LocalDate date = rows.get(row).getKey();
            String name = selectedName;
            String s = String.valueOf(value);
            String error = session.editResources(e -> switch (column) {
                case 0 -> e.setAdjustmentDate(name, date, s);
                case 1 -> e.setAdjustmentHours(name, date, s);
                default -> e.setAdjustmentNote(name, date, s);
            });
            if (error != null) {
                showError(error);
            }
        }
    }
}
