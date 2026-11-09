package app.ui;

import app.domain.JapaneseHolidays;
import java.awt.BorderLayout;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;

/**
 * 祝日の管理。登録した日は、全員の稼働が 0 になる(個別の稼働調整があればそちらが優先)。
 * 日本の祝日(2016〜2099 年)を年ごとにまとめて登録できる。
 */
public final class HolidaysPanel extends JPanel implements Screen {

    private final ProjectSession session;
    private final HolidayModel model = new HolidayModel();
    private final JTable table = new JTable(model);

    public HolidaysPanel(ProjectSession session) {
        super(new BorderLayout());
        this.session = session;
        table.setRowHeight(24);
        table.setFillsViewportHeight(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.getColumnModel().getColumn(0).setPreferredWidth(140);
        table.getColumnModel().getColumn(1).setPreferredWidth(260);
        add(new JScrollPane(table), BorderLayout.CENTER);
        session.addListener(model::fireTableDataChanged);
    }

    @Override
    public String title() {
        return "祝日";
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public List<Action> operations() {
        return List.of(
                Screen.action("祝日追加...", this::addHoliday),
                Screen.action("祝日削除", this::removeHolidays),
                Screen.action("日本の祝日を追加...", this::addJapanese));
    }

    @Override
    public void commitEdits() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    private void report(String error) {
        if (error != null) {
            Dialogs.error(this, error);
        }
    }

    private void addHoliday() {
        commitEdits();
        String[] v = Dialogs.promptFields(this, "祝日追加", new String[] {"日付(yyyy-MM-dd)", "名称"},
                new String[] {session.today().toString(), "休業日"});
        if (v != null) {
            report(session.editResources(e -> e.addHoliday(v[0], v[1])));
        }
    }

    private void removeHolidays() {
        commitEdits();
        List<LocalDate> dates = new ArrayList<>();
        for (int row : table.getSelectedRows()) {
            dates.add(model.dateAt(row));
        }
        if (!dates.isEmpty()) {
            session.editResources(e -> {
                e.removeHolidays(dates);
                return null;
            });
        }
    }

    private void addJapanese() {
        commitEdits();
        String input = JOptionPane.showInputDialog(this,
                "日本の祝日を追加する年を入力してください(" + JapaneseHolidays.MIN_YEAR + "〜" + JapaneseHolidays.MAX_YEAR
                        + ")。\n登録済みの日付は上書きしません。", String.valueOf(session.today().getYear()));
        if (input == null) {
            return;
        }
        int year;
        try {
            year = Integer.parseInt(input.trim());
        } catch (NumberFormatException ex) {
            Dialogs.error(this, "年は整数で入力してください");
            return;
        }
        if (year < JapaneseHolidays.MIN_YEAR || year > JapaneseHolidays.MAX_YEAR) {
            Dialogs.error(this, "対応している年は " + JapaneseHolidays.MIN_YEAR + "〜" + JapaneseHolidays.MAX_YEAR + " です");
            return;
        }
        int[] added = new int[1];
        session.editResources(e -> {
            added[0] = e.addJapaneseHolidays(year);
            return null;
        });
        Dialogs.info(this, year + " 年の祝日を " + added[0] + " 件追加しました。");
    }

    private final class HolidayModel extends AbstractTableModel {

        private List<Map.Entry<LocalDate, String>> rows() {
            return new ArrayList<>(session.project().holidays.entrySet());
        }

        LocalDate dateAt(int row) {
            return rows().get(row).getKey();
        }

        @Override
        public int getRowCount() {
            return session.project().holidays.size();
        }

        @Override
        public int getColumnCount() {
            return 2;
        }

        @Override
        public String getColumnName(int column) {
            return column == 0 ? "日付" : "名称";
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public Object getValueAt(int row, int column) {
            Map.Entry<LocalDate, String> e = rows().get(row);
            return column == 0 ? e.getKey().toString() : e.getValue();
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            LocalDate date = dateAt(row);
            String s = String.valueOf(value);
            String error = session.editResources(e -> column == 0 ? e.setHolidayDate(date, s) : e.setHolidayName(date, s));
            if (error != null) {
                SwingUtilities.invokeLater(() -> Dialogs.error(HolidaysPanel.this, error));
            }
        }
    }
}
