package app.ui;

import app.domain.ResourceAllocator;
import app.domain.Workload;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;

/**
 * 担当者別の稼働。担当者ごとに、担当しているタスクの稼働時間を日ごとに横へ並べたテーブル。
 * 担当者の行には、その日の「合計 / 上限」を出す。合計が上限を超えた日は赤(その日に稼働しているタスクのセルも薄い赤)。
 * 休みの日(週末・祝日・個別調整で 0 時間)は灰色。左の列(担当者・タスク)は横スクロールしても固定される。
 */
public final class WorkloadPanel extends JPanel implements Screen {

    private static final int ROW_H = 24;
    private static final int DAY_W = 46;
    private static final int HEADER_H = 40;

    private static final Color OVER_BG = new Color(0xf08a8a);
    private static final Color OVER_FG = new Color(0x7a0000);
    private static final Color OVER_TASK_BG = new Color(0xfbd5d5);
    private static final Color OFF_BG = new Color(0xe9e9e9);
    private static final Color LOAD_BG = new Color(0xdcebf9);
    private static final Color TASK_BG = new Color(0xeef5fc);
    private static final Color MEMBER_BG = new Color(0xf2f2f2);
    private static final Color FREE_FG = new Color(0x9a9a9a);

    /** 表の 1 行。task が null なら担当者(グループ)の行。 */
    private record Line(Workload.Group group, Workload.TaskRow task) { }

    private final ProjectSession session;
    private Workload.Grid grid = new Workload.Grid(List.of(), List.of());
    private List<Line> lines = List.of();
    private List<LocalDate> shownDates = List.of();

    private final LeftModel leftModel = new LeftModel();
    private final DayModel dayModel = new DayModel();
    // 行ヘッダーとして使うので、スクロールは右の表に任せる(ずれ防止)
    private final JTable left = new JTable(leftModel) {
        @Override
        public void scrollRectToVisible(Rectangle r) { }
    };
    private final JTable days = new JTable(dayModel) {
        @Override
        public String getToolTipText(MouseEvent e) {
            return tooltip(rowAtPoint(e.getPoint()), columnAtPoint(e.getPoint()));
        }
    };

    public WorkloadPanel(ProjectSession session) {
        super(new BorderLayout());
        this.session = session;

        for (JTable t : List.of(left, days)) {
            t.setRowHeight(ROW_H);
            t.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
            t.getTableHeader().setReorderingAllowed(false);
        }
        days.setSelectionModel(left.getSelectionModel()); // 行の選択を左右で共有する
        days.setDefaultRenderer(Object.class, new DayCellRenderer());
        int[] widths = {210, 52, 64, 64};
        for (int i = 0; i < widths.length; i++) {
            left.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            left.getColumnModel().getColumn(i).setWidth(widths[i]);
        }
        left.setDefaultRenderer(Object.class, new LeftCellRenderer());

        // 左の列(担当者・タスク)を「行ヘッダー」にすると、横スクロールしても固定され、縦スクロールは連動する
        JScrollPane scroll = new JScrollPane(days);
        scroll.setColumnHeaderView(days.getTableHeader());
        RowHeaders.install(scroll, left);
        scroll.getHorizontalScrollBar().setUnitIncrement(DAY_W * 7);
        scroll.getVerticalScrollBar().setUnitIncrement(ROW_H);
        scroll.getViewport().setBackground(UIManager.getColor("Table.background"));
        scroll.getRowHeader().setBackground(UIManager.getColor("Table.background"));
        add(scroll, BorderLayout.CENTER);
        add(new Legend(), BorderLayout.SOUTH);

        session.addListener(this::refresh);
        refresh();
    }

    @Override
    public String title() {
        return "担当者別稼働";
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public List<Action> operations() {
        return List.of(
                Screen.action("今日の位置へ移動", this::scrollToToday),
                Screen.action("最初の稼働超過へ移動", this::scrollToFirstOver));
    }

    private void refresh() {
        grid = Workload.compute(session.project(), session.today());
        List<Line> ls = new ArrayList<>();
        for (Workload.Group g : grid.groups()) {
            ls.add(new Line(g, null));
            for (Workload.TaskRow r : g.tasks()) {
                ls.add(new Line(g, r));
            }
        }
        lines = ls;
        leftModel.fireTableDataChanged();
        if (grid.dates().equals(shownDates)) {
            dayModel.fireTableDataChanged();
        } else { // 日付の範囲が変わったときだけ、列を作り直す(選択やスクロール位置を保つため)
            shownDates = grid.dates();
            dayModel.fireTableStructureChanged();
            configureDayColumns();
        }
    }

    private void configureDayColumns() {
        HeaderRenderer header = new HeaderRenderer();
        for (int i = 0; i < days.getColumnCount(); i++) {
            days.getColumnModel().getColumn(i).setPreferredWidth(DAY_W);
            days.getColumnModel().getColumn(i).setWidth(DAY_W);
            days.getColumnModel().getColumn(i).setHeaderRenderer(header);
        }
        days.getTableHeader().setPreferredSize(new Dimension(days.getColumnCount() * DAY_W, HEADER_H));
    }

    // ---- 移動 ----

    private void scrollToDay(int index) {
        if (index < 0 || index >= days.getColumnCount()) {
            return;
        }
        Rectangle cell = days.getCellRect(0, index, true);
        int viewWidth = Math.max(days.getVisibleRect().width, DAY_W);
        days.scrollRectToVisible(new Rectangle(Math.max(0, cell.x - viewWidth / 2), 0, viewWidth, 1));
    }

    private void scrollToToday() {
        scrollToDay(grid.dates().indexOf(session.today()));
    }

    private void scrollToFirstOver() {
        for (int i = 0; i < grid.dates().size(); i++) {
            for (Workload.Group g : grid.groups()) {
                if (g.member() != null && g.isOver(i)) {
                    scrollToDay(i);
                    return;
                }
            }
        }
        Dialogs.info(this, "稼働超過の日はありません。");
    }

    // ---- ツールチップ ----

    private String tooltip(int row, int col) {
        if (row < 0 || col < 0 || row >= lines.size() || col >= grid.dates().size()) {
            return null;
        }
        int c = days.convertColumnIndexToModel(col);
        Line line = lines.get(row);
        LocalDate date = grid.dates().get(c);
        String when = date.getMonthValue() + "/" + date.getDayOfMonth() + "(" + weekday(date) + ")";
        Workload.Group g = line.group();
        if (line.task() != null) {
            double h = line.task().hours()[c];
            return line.task().task().name + " " + when + (h > 0 ? ": " + number(h) + "h" : "");
        }
        if (g.member() == null) {
            return null;
        }
        String text = g.member() + " " + when + ": 稼働 " + number(g.load()[c]) + "h / 上限 " + number(g.capacity()[c]) + "h";
        return g.isOver(c) ? text + "(超過 +" + number(g.load()[c] - g.capacity()[c]) + "h)" : text;
    }

    private static String weekday(LocalDate d) {
        return String.valueOf("日月火水木金土".charAt(d.getDayOfWeek().getValue() % 7));
    }

    private boolean isOffDay(LocalDate d) {
        DayOfWeek w = d.getDayOfWeek();
        return w == DayOfWeek.SATURDAY || w == DayOfWeek.SUNDAY || session.project().holidays.containsKey(d);
    }

    private static String number(double v) {
        return Math.abs(v - Math.rint(v)) < 1e-9 ? String.valueOf((long) Math.rint(v)) : String.format("%.1f", v);
    }

    // ---- 左の表(担当者・タスク) ----

    private final class LeftModel extends AbstractTableModel {
        private static final String[] COLUMNS = {"担当者 / タスク", "ID", "工数(h)", "超過(日)"};

        @Override
        public int getRowCount() {
            return lines.size();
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
        public Object getValueAt(int row, int column) {
            Line line = lines.get(row);
            if (line.task() == null) {
                Workload.Group g = line.group();
                return switch (column) {
                    case 0 -> g.member() == null ? "(未割当)" : g.member();
                    case 1 -> "";
                    case 2 -> number(g.totalEffort());
                    default -> g.member() != null && g.overDays() > 0 ? String.valueOf(g.overDays()) : "";
                };
            }
            return switch (column) {
                case 0 -> line.task().task().name;
                case 1 -> line.task().task().id;
                case 2 -> line.task().task().effort == null ? "" : number(line.task().task().effort);
                default -> "";
            };
        }
    }

    private final class LeftCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                boolean focus, int row, int column) {
            super.getTableCellRendererComponent(t, value, selected, focus, row, column);
            Line line = lines.get(row);
            boolean member = line.task() == null;
            setHorizontalAlignment(column >= 2 ? RIGHT : LEFT);
            setBorder(new EmptyBorder(0, column == 0 ? (member ? 4 : 22) : 4, 0, 4));
            setFont(member ? t.getFont().deriveFont(Font.BOLD) : t.getFont());
            if (!selected) {
                setBackground(member ? MEMBER_BG : t.getBackground());
                setForeground(column == 3 && member ? new Color(0xd62728) : t.getForeground());
            }
            return this;
        }
    }

    // ---- 右の表(日ごとの時間) ----

    private final class DayModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return lines.size();
        }

        @Override
        public int getColumnCount() {
            return grid.dates().size();
        }

        @Override
        public String getColumnName(int column) {
            return grid.dates().get(column).toString();
        }

        @Override
        public Object getValueAt(int row, int column) {
            Line line = lines.get(row);
            Workload.Group g = line.group();
            if (line.task() != null) {
                double h = line.task().hours()[column];
                return h > 0 ? number(h) : "";
            }
            if (g.member() == null || (g.load()[column] <= 0 && g.capacity()[column] <= 0)) {
                return "";
            }
            return number(g.load()[column]) + "/" + number(g.capacity()[column]);
        }
    }

    private final class DayCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                boolean focus, int row, int column) {
            super.getTableCellRendererComponent(t, value, selected, focus, row, column);
            setHorizontalAlignment(SwingConstants.CENTER);
            int c = t.convertColumnIndexToModel(column);
            Line line = lines.get(row);
            Workload.Group g = line.group();
            boolean off = g.member() == null ? isOffDay(grid.dates().get(c)) : g.capacity()[c] <= ResourceAllocator.EPS;
            boolean over = g.member() != null && g.isOver(c);
            boolean memberRow = line.task() == null;
            setFont(memberRow ? t.getFont().deriveFont(Font.BOLD) : t.getFont());
            if (!selected) {
                Color bg = t.getBackground();
                Color fg = t.getForeground();
                if (memberRow) {
                    if (over) {
                        bg = OVER_BG;
                        fg = OVER_FG;
                    } else if (off) {
                        bg = OFF_BG;
                    } else if (g.load()[c] > 0) {
                        bg = LOAD_BG;
                    } else {
                        bg = MEMBER_BG;
                        fg = FREE_FG; // 空き(0/8)は薄く
                    }
                } else {
                    boolean worked = line.task().hours()[c] > 0;
                    if (worked && over) {
                        bg = OVER_TASK_BG;
                        fg = new Color(0xb00000);
                    } else if (off) {
                        bg = OFF_BG;
                    } else if (worked) {
                        bg = TASK_BG;
                    }
                }
                setBackground(bg);
                setForeground(fg);
            }
            return this;
        }
    }

    /** 日付の見出し(月/日と曜日の 2 段)。土日・祝日は色を変え、今日は太字。 */
    private final class HeaderRenderer implements TableCellRenderer {
        private final JLabel label = new JLabel();

        HeaderRenderer() {
            label.setOpaque(true);
            label.setHorizontalAlignment(SwingConstants.CENTER);
            label.setBorder(UIManager.getBorder("TableHeader.cellBorder"));
        }

        @Override
        public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                boolean focus, int row, int column) {
            LocalDate d = grid.dates().get(t.convertColumnIndexToModel(column));
            DayOfWeek w = d.getDayOfWeek();
            boolean holiday = session.project().holidays.containsKey(d);
            String color = w == DayOfWeek.SUNDAY || holiday ? "#d62728" : w == DayOfWeek.SATURDAY ? "#1f77b4" : "#000000";
            String md = d.getMonthValue() + "/" + d.getDayOfMonth();
            String text = d.equals(session.today()) ? "<b>" + md + "<br>" + weekday(d) + "</b>" : md + "<br>" + weekday(d);
            label.setText("<html><div style='text-align:center'><font color='" + color + "'>" + text + "</font></div></html>");
            Color bg = UIManager.getColor("TableHeader.background");
            label.setBackground(bg != null ? bg : new Color(0xeeeeee));
            return label;
        }
    }

    // ---- 凡例 ----

    private static final class Legend extends JPanel {
        Legend() {
            super(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 14, 3));
            add(swatch(LOAD_BG, "稼働あり(合計/上限)"));
            add(swatch(OVER_BG, "稼働超過"));
            add(swatch(OVER_TASK_BG, "超過日に稼働しているタスク"));
            add(swatch(OFF_BG, "休み(週末・祝日・稼働 0)"));
        }

        private static JLabel swatch(Color c, String text) {
            JLabel l = new JLabel(text);
            l.setIcon(new javax.swing.Icon() {
                @Override
                public void paintIcon(Component comp, java.awt.Graphics g, int x, int y) {
                    g.setColor(c);
                    g.fillRect(x, y, 14, 12);
                    g.setColor(Color.GRAY);
                    g.drawRect(x, y, 14, 12);
                }

                @Override
                public int getIconWidth() {
                    return 15;
                }

                @Override
                public int getIconHeight() {
                    return 13;
                }
            });
            l.setIconTextGap(6);
            return l;
        }
    }
}
