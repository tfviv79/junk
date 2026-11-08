package app.ui;

import app.domain.Project;
import app.domain.Task;
import app.domain.WbsEditor;
import app.domain.WbsTree;
import java.awt.BasicStroke;
import java.awt.AlphaComposite;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;

/**
 * ガントチャート。1 行に、予定のバー(上段・進捗つき)と実績のバー(下段)を並べて予実を比べられる。
 *
 * <ul>
 *   <li>バーの本体をドラッグで移動、左右の端をドラッグで期間を伸縮(担当が付いたタスクは工数が変わる)。
 *       依存元を動かすと依存先も連動する。親タスクのバーは子から自動計算されるので動かせない。</li>
 *   <li>バーにマウスを乗せると右端に丸いつまみが出る。そこから別のバーへドラッグすると依存関係ができる
 *       (ドラッグ元のバーの終了後に、ドロップ先のバーが始まる)。</li>
 *   <li>左のグリッドは横スクロールしても固定される。▼/▶ で親子を折りたたみ・展開できる。</li>
 * </ul>
 */
public final class GanttPanel extends JPanel implements Screen {

    private enum DragMode { MOVE, RESIZE_START, RESIZE_END, LINK, NONE }

    private record Hit(int row, DragMode mode) { }

    private static final int ROW_H = 34;
    private static final int HEADER_H = 48; // 年月 / 日 / 曜日 の 3 段
    private static final int DAY_W = 24;    // 1 日の幅(日単位)
    private static final int EDGE = 6;      // バーの端をつかめる幅
    private static final int PLAN_Y = 5;    // 予定バーの上端(行の中での位置)
    private static final int PLAN_H = 12;
    private static final int ACTUAL_Y = 21; // 実績バーの上端
    private static final int ACTUAL_H = 8;
    private static final int HANDLE_GAP = 8; // バー右端からつまみの中心まで
    private static final int HANDLE_R = 5;

    private static final Color PLAN_COLOR = new Color(0x7fb2e5);
    private static final Color PROGRESS_COLOR = new Color(0x2f6fb0);
    private static final Color SUMMARY_COLOR = new Color(0x34495e);
    private static final Color ACTUAL_OK = new Color(0x2ca02c);
    private static final Color ACTUAL_LATE = new Color(0xd62728);
    private static final Color ARROW_COLOR = new Color(0x555555);

    private final ProjectSession session;
    private WbsTree tree = WbsTree.of(List.of());
    private List<Task> rows = List.of();

    private final GridModel gridModel = new GridModel();
    // 行ヘッダーとして使うので、スクロールはチャート側に任せる(ずれ防止)
    private final JTable table = new JTable(gridModel) {
        @Override
        public void scrollRectToVisible(Rectangle r) { }
    };
    private final Chart chart = new Chart();
    private final DateHeader dateHeader = new DateHeader();
    private final JScrollPane scroll = new JScrollPane(chart);

    public GanttPanel(ProjectSession session) {
        super(new BorderLayout());
        this.session = session;

        table.setRowHeight(ROW_H);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.getTableHeader().setReorderingAllowed(false);
        int[] widths = {52, 170, 70};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
            table.getColumnModel().getColumn(i).setWidth(widths[i]);
        }
        table.getColumnModel().getColumn(1).setCellRenderer(new TreeNameRenderer(gridModel));
        TreeNameRenderer.installToggle(table, 1, gridModel, row -> session.toggleCollapsed(rows.get(row).id));
        table.getSelectionModel().addListSelectionListener(e -> {
            chart.repaint();
            int lead = table.getSelectionModel().getLeadSelectionIndex();
            if (lead >= 0 && lead < rows.size()) {
                chart.scrollToRow(lead);
            }
        });

        // 左のグリッドを「行ヘッダー」にすると、横スクロールしても固定され、縦スクロールは連動する
        scroll.setColumnHeaderView(dateHeader);
        scroll.setRowHeaderView(table);
        scroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, table.getTableHeader());
        scroll.getVerticalScrollBar().setUnitIncrement(ROW_H);
        scroll.getHorizontalScrollBar().setUnitIncrement(DAY_W * 7);
        scroll.getViewport().setBackground(UIManager.getColor("Table.background"));
        scroll.getRowHeader().setBackground(UIManager.getColor("Table.background"));
        scroll.getColumnHeader().setScrollMode(JViewport.SIMPLE_SCROLL_MODE); // 月ラベルを追従させるため
        add(scroll, BorderLayout.CENTER);
        add(new Legend(), BorderLayout.SOUTH);

        session.addListener(this::refresh);
        refresh();
    }

    @Override
    public String title() {
        return "ガントチャート";
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public List<Action> operations() {
        return List.of(Screen.action("今日の位置へ移動", this::scrollToToday));
    }

    private void refresh() {
        Project p = session.project();
        tree = WbsTree.of(p.tasks);
        rows = tree.visible(session.collapsed());
        gridModel.fireTableDataChanged();
        chart.onDataChanged();
    }

    private void scrollToToday() {
        int x = chart.xOfDate(session.today());
        Rectangle vr = chart.getVisibleRect();
        chart.scrollRectToVisible(new Rectangle(Math.max(0, x - vr.width / 2), vr.y, Math.max(vr.width, 1), 1));
    }

    private void showError(String message) {
        SwingUtilities.invokeLater(() -> Dialogs.error(this, message));
    }

    // ---- 左のグリッド(読み取り専用。編集は WBS 画面) ----

    private final class GridModel extends AbstractTableModel implements TreeNameRenderer.RowInfo {
        private static final String[] COLUMNS = {"ID", "タスク名", "担当"};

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
        public Object getValueAt(int row, int column) {
            Task t = rows.get(row);
            return switch (column) {
                case 0 -> t.id;
                case 1 -> t.name;
                default -> t.assignee == null ? "" : t.assignee;
            };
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
                boolean holiday = session.project().holidays.containsKey(date);
                Color c = dow == DayOfWeek.SUNDAY || holiday ? new Color(0xd62728)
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

    // ---- 凡例 ----

    private static final class Legend extends JComponent {
        Legend() {
            setPreferredSize(new Dimension(10, 24));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                FontMetrics fm = g.getFontMetrics();
                int x = 8;
                int y = (getHeight() + fm.getAscent()) / 2 - 2;
                Color[] colors = {PLAN_COLOR, PROGRESS_COLOR, SUMMARY_COLOR, ACTUAL_OK, ACTUAL_LATE};
                String[] labels = {"予定", "進捗", "親(集計)", "実績", "実績(予定超過)"};
                for (int i = 0; i < colors.length; i++) {
                    g.setColor(colors[i]);
                    g.fillRect(x, getHeight() / 2 - 5, 12, 10);
                    g.setColor(getForeground());
                    g.drawString(labels[i], x + 16, y);
                    x += 16 + fm.stringWidth(labels[i]) + 16;
                }
                g.setColor(getForeground());
                g.drawString("→ 依存(バーにマウスを乗せて出る○から別のバーへドラッグで作成)", x, y);
            } finally {
                g.dispose();
            }
        }
    }

    // ---- チャート本体(タイムライン) ----

    private final class Chart extends JComponent {

        private final Color weekendColor = new Color(128, 128, 128, 28);
        private final Color holidayColor = new Color(214, 39, 40, 24);
        private final Color gridColor = new Color(128, 128, 128, 60);
        private final Color gridStrongColor = new Color(128, 128, 128, 120);

        private LocalDate origin = LocalDate.now(); // 左端の日付
        private int totalDays = 30;

        // ドラッグ状態
        private boolean dragging;
        private String dragId;
        private DragMode dragMode;
        private int pressX;
        private LocalDate pressStart;
        private LocalDate pressEnd;
        private Project dragBase; // ドラッグ開始時のプロジェクト(毎回ここから計算し直す)
        private int linkX;
        private int linkY;
        private int hoverRow = -1;

        Chart() {
            setOpaque(true);
            setBackground(UIManager.getColor("Table.background"));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    int row = e.getY() / ROW_H;
                    if (row < rows.size()) {
                        table.setRowSelectionInterval(row, row);
                    }
                    Hit hit = hit(e.getX(), e.getY());
                    if (hit == null || hit.mode() == DragMode.NONE) {
                        return;
                    }
                    Task t = rows.get(hit.row());
                    dragging = true;
                    dragId = t.id;
                    dragMode = hit.mode();
                    pressX = e.getX();
                    pressStart = t.planStart;
                    pressEnd = t.planEnd;
                    linkX = e.getX();
                    linkY = e.getY();
                    if (dragMode != DragMode.LINK) {
                        dragBase = session.project().copy();
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (!dragging) {
                        return;
                    }
                    if (dragMode == DragMode.LINK) {
                        linkX = e.getX();
                        linkY = e.getY();
                        repaint();
                        return;
                    }
                    int delta = Math.round((e.getX() - pressX) / (float) DAY_W);
                    Project work = dragBase.copy(); // 毎回、ドラッグ開始時の状態から計算し直す
                    WbsEditor editor = new WbsEditor(work, session::today);
                    String error = switch (dragMode) {
                        case MOVE -> editor.moveTask(dragId, pressStart.plusDays(delta));
                        case RESIZE_START -> editor.resizeStart(dragId, pressStart.plusDays(delta));
                        case RESIZE_END -> editor.resizeEnd(dragId, pressEnd.plusDays(delta));
                        default -> null;
                    };
                    if (error == null) {
                        session.replaceProject(work);
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!dragging) {
                        return;
                    }
                    String fromId = dragId;
                    DragMode mode = dragMode;
                    dragging = false;
                    dragId = null;
                    dragBase = null;
                    if (mode == DragMode.LINK) {
                        int row = e.getY() / ROW_H;
                        if (e.getY() >= 0 && row < rows.size() && !rows.get(row).id.equals(fromId)) {
                            String toId = rows.get(row).id;
                            String error = session.edit(ed -> ed.addDependency(fromId, toId));
                            if (error != null) {
                                showError(error);
                            }
                        }
                    }
                    recomputeRange(); // 離したときに表示範囲を再計算
                    repaint();
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    Hit hit = hit(e.getX(), e.getY());
                    int newHover = hit == null ? -1 : hit.row();
                    if (newHover != hoverRow) {
                        hoverRow = newHover;
                        repaint();
                    }
                    int cursor = Cursor.DEFAULT_CURSOR;
                    if (hit != null) {
                        cursor = switch (hit.mode()) {
                            case RESIZE_START -> Cursor.W_RESIZE_CURSOR;
                            case RESIZE_END -> Cursor.E_RESIZE_CURSOR;
                            case MOVE -> Cursor.MOVE_CURSOR;
                            case LINK -> Cursor.CROSSHAIR_CURSOR;
                            case NONE -> Cursor.DEFAULT_CURSOR;
                        };
                    }
                    setCursor(Cursor.getPredefinedCursor(cursor));
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (!dragging && hoverRow != -1) {
                        hoverRow = -1;
                        repaint();
                    }
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        /** プロジェクトが変わったとき。ドラッグ中は表示範囲を固定して、バーが勝手に動かないようにする。 */
        void onDataChanged() {
            if (dragging) {
                setPreferredSize(new Dimension(totalDays * DAY_W, Math.max(rows.size(), 1) * ROW_H));
                repaint();
                dateHeader.repaint();
            } else {
                recomputeRange();
            }
        }

        /** 全タスクの予定・実績が収まるように、表示範囲とサイズを計算し直す(折りたたみの影響は受けない)。 */
        void recomputeRange() {
            LocalDate min = null;
            LocalDate max = null;
            for (Task t : session.project().tasks) {
                for (LocalDate d : new LocalDate[] {t.planStart, t.planEnd, t.actualStart, t.actualEnd}) {
                    if (d != null) {
                        min = min == null || d.isBefore(min) ? d : min;
                        max = max == null || d.isAfter(max) ? d : max;
                    }
                }
            }
            LocalDate today = session.today();
            min = min == null || today.isBefore(min) ? today : min;
            max = max == null || today.isAfter(max) ? today : max;
            origin = min.minusDays(3);
            totalDays = (int) ChronoUnit.DAYS.between(origin, max) + 1 + 14;
            setPreferredSize(new Dimension(totalDays * DAY_W, Math.max(rows.size(), 1) * ROW_H));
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

        int xOfDate(LocalDate d) {
            return (int) ChronoUnit.DAYS.between(origin, d) * DAY_W;
        }

        private int barWidth(Task t) {
            return ((int) ChronoUnit.DAYS.between(t.planStart, t.planEnd) + 1) * DAY_W;
        }

        /** (x, y) にあるバーの、つかんだ位置(本体/左端/右端/つまみ)。バーがなければ null。 */
        private Hit hit(int x, int y) {
            int row = y / ROW_H;
            if (y < 0 || row >= rows.size()) {
                return null;
            }
            Task t = rows.get(row);
            if (t.planStart == null || t.planEnd == null) {
                return null;
            }
            int bx = xOfDate(t.planStart);
            int bw = barWidth(t);
            int handleX = bx + bw + HANDLE_GAP;
            if (Math.abs(x - handleX) <= HANDLE_R + 2) {
                return new Hit(row, DragMode.LINK);
            }
            if (x < bx || x >= bx + bw) {
                return null;
            }
            if (!tree.isLeaf(t)) {
                return new Hit(row, DragMode.NONE); // 親のバーは子から自動計算されるので、動かせない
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

            // 日ごとの縦線と、週末・祝日の背景
            Set<LocalDate> holidays = session.project().holidays.keySet();
            for (int d = 0; d < totalDays; d++) {
                LocalDate date = origin.plusDays(d);
                int x = d * DAY_W;
                DayOfWeek dow = date.getDayOfWeek();
                if (holidays.contains(date)) {
                    g.setColor(holidayColor);
                    g.fillRect(x, 0, DAY_W, h);
                } else if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                    g.setColor(weekendColor);
                    g.fillRect(x, 0, DAY_W, h);
                }
                g.setColor(dow == DayOfWeek.MONDAY || date.getDayOfMonth() == 1 ? gridStrongColor : gridColor);
                g.drawLine(x, 0, x, h);
            }

            // 選択行の強調と行の区切り線(左のグリッドの行と高さがそろっている)
            Color sel = table.getSelectionBackground();
            for (int i = 0; i < rows.size(); i++) {
                int y = i * ROW_H;
                if (table.isRowSelected(i)) {
                    g.setColor(new Color(sel.getRed(), sel.getGreen(), sel.getBlue(), 50));
                    g.fillRect(0, y, w, ROW_H);
                }
                g.setColor(gridColor);
                g.drawLine(0, y + ROW_H - 1, w, y + ROW_H - 1);
            }

            // 依存の矢印の追加先の強調(つまみをドラッグしている間)
            if (dragging && dragMode == DragMode.LINK) {
                int target = linkY / ROW_H;
                if (linkY >= 0 && target < rows.size() && !rows.get(target).id.equals(dragId)) {
                    g.setColor(new Color(0x2f6fb0).brighter());
                    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.18f));
                    g.fillRect(0, target * ROW_H, w, ROW_H);
                    g.setComposite(AlphaComposite.SrcOver);
                }
            }

            // 今日の線
            LocalDate today = session.today();
            if (!today.isBefore(origin) && today.isBefore(origin.plusDays(totalDays))) {
                int tx = xOfDate(today) + DAY_W / 2;
                g.setColor(new Color(0xd62728));
                g.drawLine(tx, 0, tx, h);
            }

            for (int i = 0; i < rows.size(); i++) {
                paintRow(g, i, today);
            }

            // 依存の矢印(バーの上に重ねる)
            g.setStroke(new BasicStroke(1.3f));
            g.setColor(ARROW_COLOR);
            for (int i = 0; i < rows.size(); i++) {
                Task succ = rows.get(i);
                for (String id : succ.deps) {
                    Task pred = tree.byId(id);
                    int j = pred == null ? -1 : rows.indexOf(pred);
                    if (j >= 0 && hasPlan(pred) && hasPlan(succ)) { // 折りたたみで見えていない先行タスクの矢印は描かない
                        paintArrow(g, pred, j, succ, i);
                    }
                }
            }

            // つまみと、ドラッグ中の線
            if (hoverRow >= 0 && hoverRow < rows.size() && hasPlan(rows.get(hoverRow))) {
                Task t = rows.get(hoverRow);
                int cx = xOfDate(t.planStart) + barWidth(t) + HANDLE_GAP;
                int cy = hoverRow * ROW_H + PLAN_Y + PLAN_H / 2;
                g.setColor(getBackground());
                g.fillOval(cx - HANDLE_R, cy - HANDLE_R, HANDLE_R * 2, HANDLE_R * 2);
                g.setColor(PROGRESS_COLOR);
                g.setStroke(new BasicStroke(1.6f));
                g.drawOval(cx - HANDLE_R, cy - HANDLE_R, HANDLE_R * 2, HANDLE_R * 2);
            }
            if (dragging && dragMode == DragMode.LINK) {
                int row = rows.indexOf(tree.byId(dragId));
                if (row >= 0) {
                    Task t = rows.get(row);
                    int sx = xOfDate(t.planStart) + barWidth(t) + HANDLE_GAP;
                    int sy = row * ROW_H + PLAN_Y + PLAN_H / 2;
                    g.setColor(PROGRESS_COLOR);
                    g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND,
                            1f, new float[] {5f, 4f}, 0f));
                    g.drawLine(sx, sy, linkX, linkY);
                    g.setStroke(new BasicStroke(1f));
                    g.fillOval(linkX - 3, linkY - 3, 6, 6);
                }
            }
        }

        private boolean hasPlan(Task t) {
            return t.planStart != null && t.planEnd != null;
        }

        private void paintRow(Graphics2D g, int row, LocalDate today) {
            Task t = rows.get(row);
            int y = row * ROW_H;
            boolean parent = !tree.isLeaf(t);

            if (hasPlan(t)) { // 予定(上段)
                int bx = xOfDate(t.planStart);
                int bw = barWidth(t);
                boolean active = t.id.equals(dragId);
                if (parent) { // 親は「まとめバー」(細いバー + 両端の三角)
                    g.setColor(SUMMARY_COLOR);
                    g.fillRect(bx + 1, y + PLAN_Y, bw - 2, 7);
                    g.fillPolygon(new int[] {bx + 1, bx + 8, bx + 1}, new int[] {y + PLAN_Y + 7, y + PLAN_Y + 7, y + PLAN_Y + 13}, 3);
                    g.fillPolygon(new int[] {bx + bw - 1, bx + bw - 8, bx + bw - 1},
                            new int[] {y + PLAN_Y + 7, y + PLAN_Y + 7, y + PLAN_Y + 13}, 3);
                } else {
                    g.setColor(active ? PLAN_COLOR.darker() : PLAN_COLOR);
                    g.fillRoundRect(bx + 1, y + PLAN_Y, bw - 2, PLAN_H, 6, 6);
                    int progress = t.isComplete() ? 100 : t.progress;
                    if (progress > 0) { // 進捗(予定バーの中を左から塗る)
                        int pw = (int) Math.round((bw - 2) * progress / 100.0);
                        g.setColor(PROGRESS_COLOR);
                        g.fillRoundRect(bx + 1, y + PLAN_Y, pw, PLAN_H, 6, 6);
                    }
                }
            }

            if (t.actualStart != null) { // 実績(下段)。未完了なら今日まで伸ばす
                LocalDate aEnd = t.actualEnd != null ? t.actualEnd : today;
                if (aEnd.isBefore(t.actualStart)) {
                    aEnd = t.actualStart;
                }
                int ax = xOfDate(t.actualStart);
                int axEnd = xOfDate(aEnd) + DAY_W;
                int cut = hasPlan(t) ? xOfDate(t.planEnd) + DAY_W : Integer.MAX_VALUE; // 予定終了日の右端
                int okEnd = Math.min(axEnd, cut);
                if (okEnd > ax) { // 予定の範囲内は緑
                    g.setColor(ACTUAL_OK);
                    g.fillRect(ax + 1, y + ACTUAL_Y, okEnd - ax - 2, ACTUAL_H);
                }
                if (axEnd > cut) { // 予定終了を超えた分は赤
                    int lateStart = Math.max(cut, ax);
                    g.setColor(ACTUAL_LATE);
                    g.fillRect(lateStart + 1, y + ACTUAL_Y, axEnd - lateStart - 2, ACTUAL_H);
                }
            }
        }

        /** 先行タスクの終了(右端)から、後続タスクの開始(左端)へ、直角に折れる矢印を描く。 */
        private void paintArrow(Graphics2D g, Task pred, int predRow, Task succ, int succRow) {
            int x1 = xOfDate(pred.planEnd) + DAY_W;
            int y1 = predRow * ROW_H + PLAN_Y + PLAN_H / 2;
            int x2 = xOfDate(succ.planStart);
            int y2 = succRow * ROW_H + PLAN_Y + PLAN_H / 2;

            Path2D.Double p = new Path2D.Double();
            p.moveTo(x1, y1);
            if (x2 >= x1 + 12) { // 十分な間隔があるとき: 右へ → 縦へ → 右へ
                int mx = x1 + 6;
                p.lineTo(mx, y1);
                p.lineTo(mx, y2);
            } else {             // 隙間がないとき: 行の間を回り込む
                int ymid = y2 > y1 ? predRow * ROW_H + ROW_H - 3 : predRow * ROW_H + 2;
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
