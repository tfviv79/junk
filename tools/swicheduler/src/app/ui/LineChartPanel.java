package app.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.table.TableModel;

/**
 * TableModel を折れ線グラフで表示するパネル(Java2D のみ)。
 * 1列目 = X軸ラベル、2列目以降 = 数値の系列。数値にできないセルは欠損として線を途切れさせる。
 * モデルが変更されると自動で再描画される。
 */
public class LineChartPanel extends JPanel implements Screen {

    private static final Color[] COLORS = {
        new Color(0x1f77b4), new Color(0xd62728), new Color(0x2ca02c),
        new Color(0xff7f0e), new Color(0x9467bd), new Color(0x8c564b),
    };
    private static final Color GRID = new Color(128, 128, 128, 70);

    private static final int LEFT = 64;
    private static final int RIGHT = 24;
    private static final int TOP = 40;
    private static final int BOTTOM = 40;

    private final TableModel model;

    public LineChartPanel(TableModel model) {
        this.model = model;
        setOpaque(true);
        setBackground(UIManager.getColor("Table.background"));
        model.addTableModelListener(e -> repaint());
    }

    @Override
    public String title() {
        return "折れ線グラフ";
    }

    @Override
    public JComponent component() {
        return this;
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
        int rows = model.getRowCount();
        int seriesCount = model.getColumnCount() - 1;
        FontMetrics fm = g.getFontMetrics();

        // --- データ取り出しと値の範囲 ---
        double[][] values = new double[Math.max(seriesCount, 0)][rows];
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (int s = 0; s < seriesCount; s++) {
            for (int r = 0; r < rows; r++) {
                double v = toNumber(model.getValueAt(r, s + 1));
                values[s][r] = v;
                if (!Double.isNaN(v)) {
                    min = Math.min(min, v);
                    max = Math.max(max, v);
                }
            }
        }
        if (rows == 0 || seriesCount < 1 || min > max) {
            drawCentered(g, "表示できるデータがありません(1列目=ラベル、2列目以降=数値)");
            return;
        }

        // --- 軸の範囲(0 を含め、キリの良い目盛りに丸める) ---
        double yMin = Math.min(0, min);
        double yMax = Math.max(0, max);
        if (yMax == yMin) {
            yMax = yMin + 1;
        }
        double step = niceStep((yMax - yMin) / 5);
        yMin = Math.floor(yMin / step) * step;
        yMax = Math.ceil(yMax / step) * step;

        int x0 = LEFT;
        int y0 = TOP;
        int w = getWidth() - LEFT - RIGHT;
        int h = getHeight() - TOP - BOTTOM;
        if (w <= 0 || h <= 0) {
            return;
        }

        // --- Y 軸の目盛りとグリッド ---
        int ticks = (int) Math.round((yMax - yMin) / step);
        for (int i = 0; i <= ticks; i++) {
            double v = yMin + i * step;
            int y = yOf(v, yMin, yMax, y0, h);
            g.setColor(GRID);
            g.drawLine(x0, y, x0 + w, y);
            g.setColor(getForeground());
            String label = step >= 1 ? String.format("%,.0f", v) : String.format("%.3g", v);
            g.drawString(label, x0 - 8 - fm.stringWidth(label), y + fm.getAscent() / 2 - 1);
        }

        // --- X 軸のラベル(混み合うときは間引く) ---
        int px0 = x0 + 16;
        int pw = w - 32;
        int maxLabels = Math.max(1, pw / 60);
        int every = (int) Math.ceil((double) rows / maxLabels);
        for (int r = 0; r < rows; r += every) {
            Object v = model.getValueAt(r, 0);
            String label = v == null ? "" : v.toString();
            int x = xOf(r, rows, px0, pw);
            g.setColor(GRID);
            g.drawLine(x, y0, x, y0 + h);
            g.setColor(getForeground());
            g.drawString(label, x - fm.stringWidth(label) / 2, y0 + h + fm.getAscent() + 8);
        }

        // --- 軸線 ---
        g.setColor(getForeground());
        g.drawLine(x0, y0, x0, y0 + h);
        int zeroY = yOf(0, yMin, yMax, y0, h);
        g.drawLine(x0, zeroY, x0 + w, zeroY);

        // --- 折れ線とマーカー ---
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int s = 0; s < seriesCount; s++) {
            g.setColor(COLORS[s % COLORS.length]);
            Path2D path = new Path2D.Double();
            boolean penDown = false;
            for (int r = 0; r < rows; r++) {
                double v = values[s][r];
                if (Double.isNaN(v)) {
                    penDown = false; // 欠損で線を途切れさせる
                    continue;
                }
                int x = xOf(r, rows, px0, pw);
                int y = yOf(v, yMin, yMax, y0, h);
                if (penDown) {
                    path.lineTo(x, y);
                } else {
                    path.moveTo(x, y);
                    penDown = true;
                }
            }
            g.draw(path);
            for (int r = 0; r < rows; r++) {
                if (!Double.isNaN(values[s][r])) {
                    int x = xOf(r, rows, px0, pw);
                    int y = yOf(values[s][r], yMin, yMax, y0, h);
                    g.fillOval(x - 3, y - 3, 6, 6);
                }
            }
        }

        // --- 凡例 ---
        g.setStroke(new BasicStroke(1f));
        int lx = x0;
        for (int s = 0; s < seriesCount; s++) {
            String name = model.getColumnName(s + 1);
            g.setColor(COLORS[s % COLORS.length]);
            g.fillRect(lx, 14, 12, 12);
            g.setColor(getForeground());
            g.drawString(name, lx + 18, 14 + fm.getAscent() - 1);
            lx += 18 + fm.stringWidth(name) + 24;
        }
    }

    private void drawCentered(Graphics2D g, String text) {
        FontMetrics fm = g.getFontMetrics();
        g.setColor(getForeground());
        g.drawString(text, (getWidth() - fm.stringWidth(text)) / 2, getHeight() / 2);
    }

    private static int xOf(int index, int count, int px0, int pw) {
        return count == 1 ? px0 + pw / 2 : px0 + (int) Math.round((double) index * pw / (count - 1));
    }

    private static int yOf(double v, double yMin, double yMax, int y0, int h) {
        return y0 + h - (int) Math.round((v - yMin) / (yMax - yMin) * h);
    }

    /** セルの値を数値にする。変換できなければ NaN(カンマ区切りの "1,200" も可)。 */
    private static double toNumber(Object cell) {
        if (cell == null) {
            return Double.NaN;
        }
        try {
            double v = Double.parseDouble(cell.toString().trim().replace(",", ""));
            return Double.isFinite(v) ? v : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** 1, 2, 5 × 10^n のキリの良い目盛り幅にする。raw は正の値。 */
    private static double niceStep(double raw) {
        double exp = Math.floor(Math.log10(raw));
        double f = raw / Math.pow(10, exp);
        double nf = f <= 1 ? 1 : f <= 2 ? 2 : f <= 5 ? 5 : 10;
        return nf * Math.pow(10, exp);
    }
}
