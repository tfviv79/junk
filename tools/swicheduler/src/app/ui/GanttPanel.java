package app.ui;

import app.util.CsvIO;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;

/**
 * ガントチャートの表示・編集・保存パネル。
 * 編集方法は 2 通り: 下の表でセルを編集する / 上のチャートでバーをドラッグして日付をずらす。
 * 保存形式は「タスク名,開始,終了」の CSV(日付は yyyy-MM-dd)。
 */
public class GanttPanel extends JPanel {

    /** 1 つのタスク。終了日は「その日を含む」。 */
    static final class Task {
        String name;
        LocalDate start;
        LocalDate end;

        Task(String name, LocalDate start, LocalDate end) {
            this.name = name;
            this.start = start;
            this.end = end;
        }
    }

    private final TaskTableModel model = new TaskTableModel();
    private final JTable table = new JTable(model);
    private final GanttChart chart = new GanttChart();
    private final JLabel fileLabel = new JLabel();

    private Path currentFile;
    private boolean dirty;

    public GanttPanel() {
        super(new BorderLayout(4, 4));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        model.setTasks(sampleTasks());
        table.setFillsViewportHeight(true);
        chart.recomputeRange();
        model.addTableModelListener(e -> {
            dirty = true;
            updateFileLabel();
        });

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT,
                new JScrollPane(chart), new JScrollPane(table));
        split.setResizeWeight(0.65);

        add(createToolBar(), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        updateFileLabel();
    }

    public boolean isDirty() {
        return dirty;
    }

    // ---- UI ----

    private JPanel createToolBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        bar.add(button("開く...", this::open));
        bar.add(button("保存", this::save));
        bar.add(button("名前を付けて保存...", this::saveAs));
        bar.add(button("タスク追加", this::addTask));
        bar.add(button("タスク削除", this::deleteTasks));
        bar.add(fileLabel);
        return bar;
    }

    private JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.addActionListener(e -> action.run());
        return b;
    }

    private void updateFileLabel() {
        String name = currentFile == null ? "(新規)" : currentFile.getFileName().toString();
        fileLabel.setText("  " + name + (dirty ? " *" : ""));
    }

    // ---- 編集操作 ----

    private void addTask() {
        stopEditing();
        LocalDate today = LocalDate.now();
        model.addTask(new Task("新しいタスク", today, today.plusDays(2)));
        int last = model.getRowCount() - 1;
        table.changeSelection(last, 0, false, false);
    }

    private void deleteTasks() {
        stopEditing();
        int[] rows = table.getSelectedRows();
        Arrays.sort(rows);
        for (int i = rows.length - 1; i >= 0; i--) { // 後ろから消す
            model.removeTask(rows[i]);
        }
    }

    private void stopEditing() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    // ---- ファイル入出力 ----

    private void open() {
        Path path = Dialogs.chooseCsv(this, false);
        if (path != null) {
            load(path);
        }
    }

    private void load(Path path) {
        try {
            List<String[]> rows = CsvIO.read(path);
            List<Task> tasks = new ArrayList<>();
            int skipped = 0;
            for (int i = 1; i < rows.size(); i++) { // 1行目は見出し
                String[] r = rows.get(i);
                try {
                    LocalDate start = LocalDate.parse(r[1].trim());
                    LocalDate end = LocalDate.parse(r[2].trim());
                    if (end.isBefore(start)) {
                        end = start;
                    }
                    tasks.add(new Task(r[0], start, end));
                } catch (DateTimeParseException | ArrayIndexOutOfBoundsException e) {
                    skipped++;
                }
            }
            if (table.isEditing()) {
                table.getCellEditor().cancelCellEditing();
            }
            model.setTasks(tasks);
            chart.recomputeRange();
            currentFile = path;
            dirty = false;
            updateFileLabel();
            if (skipped > 0) {
                Dialogs.error(this, skipped + " 行は日付を読み取れず、読み飛ばしました。");
            }
        } catch (IOException e) {
            Dialogs.error(this, "読み込みに失敗しました: " + e.getMessage());
        }
    }

    private void save() {
        if (currentFile == null) {
            saveAs();
        } else {
            write(currentFile);
        }
    }

    private void saveAs() {
        Path path = Dialogs.chooseCsv(this, true);
        if (path != null) {
            write(path);
        }
    }

    private void write(Path path) {
        stopEditing();
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"タスク名", "開始", "終了"});
        for (Task t : model.getTasks()) {
            rows.add(new String[] {t.name, t.start.toString(), t.end.toString()});
        }
        try {
            CsvIO.write(path, rows);
            currentFile = path;
            dirty = false;
            updateFileLabel();
        } catch (IOException e) {
            Dialogs.error(this, "保存に失敗しました: " + e.getMessage());
        }
    }

    private static List<Task> sampleTasks() {
        LocalDate d = LocalDate.now().with(DayOfWeek.MONDAY);
        List<Task> list = new ArrayList<>();
        list.add(new Task("要件定義", d, d.plusDays(4)));
        list.add(new Task("設計", d.plusDays(5), d.plusDays(11)));
        list.add(new Task("実装", d.plusDays(10), d.plusDays(24)));
        list.add(new Task("テスト", d.plusDays(21), d.plusDays(30)));
        list.add(new Task("リリース", d.plusDays(31), d.plusDays(32)));
        return list;
    }

    // ---- テーブルモデル ----

    /** 日付はテキストで編集する(yyyy-MM-dd)。不正な入力は無視する。 */
    private static final class TaskTableModel extends AbstractTableModel {

        private static final String[] COLUMNS = {"タスク名", "開始 (yyyy-MM-dd)", "終了 (yyyy-MM-dd)"};
        private final List<Task> tasks = new ArrayList<>();

        List<Task> getTasks() {
            return Collections.unmodifiableList(tasks);
        }

        void setTasks(List<Task> newTasks) {
            tasks.clear();
            tasks.addAll(newTasks);
            fireTableDataChanged();
        }

        void addTask(Task t) {
            tasks.add(t);
            fireTableRowsInserted(tasks.size() - 1, tasks.size() - 1);
        }

        void removeTask(int row) {
            tasks.remove(row);
            fireTableRowsDeleted(row, row);
        }

        /** チャート側でタスクの日付を直接変更したあとに呼ぶ。 */
        void taskChanged(int row) {
            fireTableRowsUpdated(row, row);
        }

        @Override
        public int getRowCount() {
            return tasks.size();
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
            Task t = tasks.get(row);
            return switch (column) {
                case 0 -> t.name;
                case 1 -> t.start.toString();
                default -> t.end.toString();
            };
        }

        @Override
        public void setValueAt(Object value, int row, int column) {
            String s = String.valueOf(value).trim();
            Task t = tasks.get(row);
            if (column == 0) {
                t.name = s;
            } else {
                LocalDate d;
                try {
                    d = LocalDate.parse(s);
                } catch (DateTimeParseException e) {
                    return; // 不正な日付は無視(元の値のまま)
                }
                if (column == 1) {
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
            }
            fireTableRowsUpdated(row, row); // 他の列(終了/開始)も変わりうる
        }
    }

    // ---- ガントチャート本体 ----

    private final class GanttChart extends JComponent {

        private static final int DAY_W = 18;
        private static final int ROW_H = 28;
        private static final int HEADER_H = 32;
        private static final int LABEL_W = 140;
        private final Color barColor = new Color(0x4a90d9);
        private final Color weekendColor = new Color(128, 128, 128, 28);
        private final Color gridColor = new Color(128, 128, 128, 70);

        private LocalDate origin = LocalDate.now(); // 左端の日付
        private int totalDays = 30;

        // ドラッグ状態
        private boolean dragging;
        private int dragRow = -1;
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
                    int row = hitBar(e.getX(), e.getY());
                    if (row >= 0) {
                        Task t = model.getTasks().get(row);
                        dragging = true;
                        dragRow = row;
                        pressX = e.getX();
                        pressStart = t.start;
                        pressEnd = t.end;
                        table.changeSelection(row, 0, false, false);
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (dragRow < 0) {
                        return;
                    }
                    int deltaDays = Math.round((e.getX() - pressX) / (float) DAY_W);
                    Task t = model.getTasks().get(dragRow);
                    t.start = pressStart.plusDays(deltaDays);
                    t.end = pressEnd.plusDays(deltaDays);
                    model.taskChanged(dragRow);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (dragRow >= 0) {
                        dragRow = -1;
                        dragging = false;
                        recomputeRange(); // 離したときに表示範囲を再計算
                    }
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    setCursor(hitBar(e.getX(), e.getY()) >= 0
                            ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                            : Cursor.getDefaultCursor());
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        /** 全タスクが収まるように表示範囲とサイズを計算し直す。 */
        void recomputeRange() {
            List<Task> tasks = model.getTasks();
            if (tasks.isEmpty()) {
                origin = LocalDate.now();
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
                totalDays = (int) ChronoUnit.DAYS.between(origin, max) + 1 + 7;
            }
            setPreferredSize(new Dimension(
                    LABEL_W + totalDays * DAY_W + 20,
                    HEADER_H + Math.max(tasks.size(), 1) * ROW_H + 10));
            revalidate();
            repaint();
        }

        private int xOfDate(LocalDate d) {
            return LABEL_W + (int) ChronoUnit.DAYS.between(origin, d) * DAY_W;
        }

        /** (x, y) にあるバーの行番号。なければ -1。 */
        private int hitBar(int x, int y) {
            if (y < HEADER_H) {
                return -1;
            }
            int row = (y - HEADER_H) / ROW_H;
            List<Task> tasks = model.getTasks();
            if (row >= tasks.size()) {
                return -1;
            }
            Task t = tasks.get(row);
            int bx = xOfDate(t.start);
            int bw = ((int) ChronoUnit.DAYS.between(t.start, t.end) + 1) * DAY_W;
            return x >= bx && x < bx + bw ? row : -1;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                paintChart(g);
            } finally {
                g.dispose();
            }
        }

        private void paintChart(Graphics2D g) {
            int w = getWidth();
            int h = getHeight();
            FontMetrics fm = g.getFontMetrics();
            List<Task> tasks = model.getTasks();

            g.setColor(getBackground());
            g.fillRect(0, 0, w, h);

            // 日付ヘッダー・週末の背景・月曜の縦線
            for (int d = 0; d < totalDays; d++) {
                LocalDate date = origin.plusDays(d);
                int x = LABEL_W + d * DAY_W;
                DayOfWeek dow = date.getDayOfWeek();
                if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                    g.setColor(weekendColor);
                    g.fillRect(x, HEADER_H, DAY_W, h - HEADER_H);
                }
                if (dow == DayOfWeek.MONDAY) {
                    g.setColor(gridColor);
                    g.drawLine(x, 0, x, h);
                    g.setColor(getForeground());
                    g.drawString(date.getMonthValue() + "/" + date.getDayOfMonth(), x + 3, HEADER_H - 10);
                }
            }

            // 今日の線
            LocalDate today = LocalDate.now();
            if (!today.isBefore(origin) && today.isBefore(origin.plusDays(totalDays))) {
                int tx = xOfDate(today) + DAY_W / 2;
                g.setColor(new Color(0xd62728));
                g.drawLine(tx, HEADER_H, tx, h);
            }

            // ヘッダー下線
            g.setColor(gridColor);
            g.drawLine(0, HEADER_H, w, HEADER_H);

            // 各タスクの行
            for (int i = 0; i < tasks.size(); i++) {
                Task t = tasks.get(i);
                int y = HEADER_H + i * ROW_H;
                g.setColor(gridColor);
                g.drawLine(0, y + ROW_H, w, y + ROW_H);

                // タスク名(ラベル領域からはみ出さないように切り取る)
                Shape oldClip = g.getClip();
                g.clipRect(0, y, LABEL_W - 6, ROW_H);
                g.setColor(getForeground());
                g.drawString(t.name, 6, y + (ROW_H + fm.getAscent()) / 2 - 2);
                g.setClip(oldClip);

                // バー
                int bx = xOfDate(t.start);
                int bw = ((int) ChronoUnit.DAYS.between(t.start, t.end) + 1) * DAY_W;
                g.setColor(i == dragRow ? barColor.darker() : barColor);
                g.fillRoundRect(bx + 1, y + 5, bw - 2, ROW_H - 10, 8, 8);
            }
        }
    }
}
