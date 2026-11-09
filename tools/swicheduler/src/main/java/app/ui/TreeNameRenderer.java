package app.ui;

import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.IntConsumer;
import javax.swing.JTable;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;

/** 名前列に、階層のインデントと ▼/▶(折りたたみ・展開)を描く。WBS 表とガントの左のグリッドで共有する。 */
final class TreeNameRenderer extends DefaultTableCellRenderer {

    /** 行ごとの階層情報(表のモデルが実装する)。 */
    interface RowInfo {
        int depthAt(int row);

        boolean hasChildren(int row);

        boolean isCollapsed(int row);
    }

    static final int PAD = 4;
    static final int INDENT = 14;
    static final int TOGGLE = 14;

    private final RowInfo info;
    private int depth;
    private boolean parent;
    private boolean collapsed;

    TreeNameRenderer(RowInfo info) {
        this.info = info;
    }

    /** ▼/▶ のクリックで onToggle(行) を呼ぶ。 */
    static void installToggle(JTable table, int nameColumn, RowInfo info, IntConsumer onToggle) {
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                int col = table.columnAtPoint(e.getPoint());
                if (row < 0 || col < 0 || !info.hasChildren(row)
                        || table.convertColumnIndexToModel(col) != nameColumn) {
                    return;
                }
                Rectangle cell = table.getCellRect(row, col, false);
                int toggleX = cell.x + PAD + info.depthAt(row) * INDENT;
                if (e.getX() >= toggleX && e.getX() < toggleX + TOGGLE) {
                    onToggle.accept(row);
                }
            }
        });
    }

    @Override
    public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
            boolean focus, int row, int column) {
        super.getTableCellRendererComponent(t, value, selected, focus, row, column);
        depth = info.depthAt(row);
        parent = info.hasChildren(row);
        collapsed = info.isCollapsed(row);
        setBorder(new EmptyBorder(0, PAD + depth * INDENT + TOGGLE, 0, 2));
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
            int x = PAD + depth * INDENT;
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
