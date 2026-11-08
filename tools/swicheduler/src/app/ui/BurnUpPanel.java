package app.ui;

import app.domain.BurnUp;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.time.LocalDate;
import java.util.List;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.UIManager;

/**
 * バーンアップチャート。予定(予定終了日までに完了する予定の累計)と実績(実績終了日までに完了した累計)、
 * 全体の量、今日の位置を 1 日刻みで描く。指標は「完了数(件)」と「工数(時間)」を切り替えられる。
 * 実績の線が予定の線より下にあれば遅れている。
 */
public final class BurnUpPanel extends JPanel implements Screen {

    private static final Color PLAN = new Color(0x1f77b4);
    private static final Color ACTUAL = new Color(0x2ca02c);
    private static final Color SCOPE = new Color(128, 128, 128);
    private static final Color TODAY = new Color(0xd62728);
    private static final Color GRID = new Color(128, 128, 128, 70);

    private static final int LEFT = 64;
    private static final int RIGHT = 24;
    private static final int TOP = 56;
    private static final int BOTTOM = 44;

    private final ProjectSession session;
    private BurnUp.Metric metric = BurnUp.Metric.COUNT;

    public BurnUpPanel(ProjectSession session) {
        this.session = session;
        setOpaque(true);
        setBackground(UIManager.getColor("Table.background"));
        session.addListener(this::repaint);
    }

    @Override
    public String title() {
        return "バーンアップ";
    }

    @Override
    public JComponent component() {
        return this;
    }

    @Override
    public List<Action> operations() {
        return List.of(
                Screen.action("完了数(件)で表示", () -> setMetric(BurnUp.Metric.COUNT)),
                Screen.action("工数(時間)で表示", () -> setMetric(BurnUp.Metric.EFFORT)));
    }

    private void setMetric(BurnUp.Metric m) {
        metric = m;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        super.paintComponent(g0);
        Graphics2D g = (Graphics2D) g0.create();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            draw(g);
        } finally {
            g.dispose();
        }
    }

    private void draw(Graphics2D g) {
        LocalDate today = session.today();
        BurnUp.Series s = BurnUp.compute(session.project(), metric, today);
        FontMetrics fm = g.getFontMetrics();
        int n = s.dates().size();
        int x0 = LEFT;
        int y0 = TOP;
        int w = getWidth() - LEFT - RIGHT;
        int h = getHeight() - TOP - BOTTOM;
        if (w <= 0 || h <= 0) {
            return;
        }
        if (s.total() <= 0) {
            g.setColor(getForeground());
            String msg = "表示できるデータがありません(葉タスクに"
                    + (metric == BurnUp.Metric.COUNT ? "" : "工数・") + "予定を設定してください)";
            g.drawString(msg, (getWidth() - fm.stringWidth(msg)) / 2, getHeight() / 2);
            return;
        }

        // --- 軸の範囲 ---
        double max = s.total();
        for (int i = 0; i < n; i++) {
            max = Math.max(max, Math.max(s.plan()[i], Double.isNaN(s.actual()[i]) ? 0 : s.actual()[i]));
        }
        double step = niceStep(max / 5);
        double yMax = Math.ceil(max / step) * step;

        // --- Y 軸の目盛りとグリッド ---
        int ticks = (int) Math.round(yMax / step);
        for (int i = 0; i <= ticks; i++) {
            double v = i * step;
            int y = yOf(v, yMax, y0, h);
            g.setColor(GRID);
            g.drawLine(x0, y, x0 + w, y);
            g.setColor(getForeground());
            String label = number(v);
            g.drawString(label, x0 - 8 - fm.stringWidth(label), y + fm.getAscent() / 2 - 1);
        }

        // --- X 軸の日付(混み合うときは間引く) ---
        int[] steps = {1, 2, 3, 7, 14, 30, 60, 90};
        int every = steps[steps.length - 1];
        for (int st : steps) {
            if (n <= 1 || (double) w / (n - 1) * st >= 56) {
                every = st;
                break;
            }
        }
        for (int i = 0; i < n; i += every) {
            LocalDate d = s.dates().get(i);
            int x = xOf(i, n, x0, w);
            g.setColor(GRID);
            g.drawLine(x, y0, x, y0 + h);
            g.setColor(getForeground());
            String label = d.getMonthValue() + "/" + d.getDayOfMonth();
            g.drawString(label, x - fm.stringWidth(label) / 2, y0 + h + fm.getAscent() + 8);
        }
        g.setColor(getForeground());
        g.drawLine(x0, y0, x0, y0 + h);
        g.drawLine(x0, y0 + h, x0 + w, y0 + h);

        // --- 全体の量(破線)、今日の線 ---
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[] {6f, 4f}, 0f));
        g.setColor(SCOPE);
        int scopeY = yOf(s.total(), yMax, y0, h);
        g.drawLine(x0, scopeY, x0 + w, scopeY);
        int tx = xOf(s.todayIndex(), n, x0, w);
        g.setColor(TODAY);
        g.drawLine(tx, y0, tx, y0 + h);

        // --- 予定と実績の線 ---
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        drawSeries(g, s.plan(), PLAN, yMax, n, x0, y0, w, h);
        drawSeries(g, s.actual(), ACTUAL, yMax, n, x0, y0, w, h);

        // --- 凡例と、今日の予実差 ---
        g.setStroke(new BasicStroke(1f));
        String unit = metric == BurnUp.Metric.COUNT ? "完了数(件)" : "完了工数(時間)";
        g.setColor(getForeground());
        g.drawString(unit, 8, 16);
        int lx = x0;
        String[] names = {"予定", "実績", "全体"};
        Color[] colors = {PLAN, ACTUAL, SCOPE};
        for (int i = 0; i < names.length; i++) {
            g.setColor(colors[i]);
            g.fillRect(lx, 30, 14, 4);
            g.setColor(getForeground());
            g.drawString(names[i], lx + 20, 36);
            lx += 20 + fm.stringWidth(names[i]) + 24;
        }
        int ti = s.todayIndex();
        if (ti >= 0 && ti < n) {
            double plan = s.plan()[ti];
            double actual = s.actual()[ti];
            double diff = actual - plan;
            String text = "今日(" + today.getMonthValue() + "/" + today.getDayOfMonth() + "): 予定 " + number(plan)
                    + " / 実績 " + number(actual) + " (差 " + (diff > 0 ? "+" : "") + number(diff) + ")";
            g.setColor(diff < 0 ? TODAY : getForeground());
            g.drawString(text, getWidth() - RIGHT - fm.stringWidth(text), 36);
        }
    }

    private void drawSeries(Graphics2D g, double[] v, Color color, double yMax, int n, int x0, int y0, int w, int h) {
        g.setColor(color);
        Path2D path = new Path2D.Double();
        boolean down = false;
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(v[i])) {
                down = false;
                continue;
            }
            int x = xOf(i, n, x0, w);
            int y = yOf(v[i], yMax, y0, h);
            if (down) {
                path.lineTo(x, y);
            } else {
                path.moveTo(x, y);
                down = true;
            }
        }
        g.draw(path);
    }

    private static int xOf(int index, int count, int x0, int w) {
        return count <= 1 ? x0 + w / 2 : x0 + (int) Math.round((double) index * w / (count - 1));
    }

    private static int yOf(double v, double yMax, int y0, int h) {
        return y0 + h - (int) Math.round(v / yMax * h);
    }

    private static String number(double v) {
        return Math.abs(v - Math.rint(v)) < 1e-9 ? String.valueOf((long) Math.rint(v)) : String.format("%.1f", v);
    }

    /** 1, 2, 5 × 10^n のキリの良い目盛り幅にする。raw は正の値。 */
    private static double niceStep(double raw) {
        double exp = Math.floor(Math.log10(raw));
        double f = raw / Math.pow(10, exp);
        double nf = f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10;
        return nf * Math.pow(10, exp);
    }
}
