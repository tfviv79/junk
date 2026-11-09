package app.ui;

import java.awt.Dimension;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.TableColumnModelEvent;
import javax.swing.event.TableColumnModelListener;

/**
 * 表を「行ヘッダー」(横スクロールしても固定される左側の列)として使うときの共通設定。
 * JTable を行ヘッダーにすると、幅が既定の推奨サイズ(450px)になって余白ができるので、列幅の合計に合わせる。
 * 列幅をマウスで変えたときも追従する。
 */
final class RowHeaders {

    private RowHeaders() {}

    static void install(JScrollPane scroll, JTable table) {
        scroll.setRowHeaderView(table);
        scroll.setCorner(JScrollPane.UPPER_LEFT_CORNER, table.getTableHeader());
        fitWidth(table);
        table.getColumnModel().addColumnModelListener(new TableColumnModelListener() {
            @Override
            public void columnMarginChanged(ChangeEvent e) {
                fitWidth(table);
                scroll.revalidate();
            }

            @Override
            public void columnAdded(TableColumnModelEvent e) { }

            @Override
            public void columnRemoved(TableColumnModelEvent e) { }

            @Override
            public void columnMoved(TableColumnModelEvent e) { }

            @Override
            public void columnSelectionChanged(ListSelectionEvent e) { }
        });
    }

    private static void fitWidth(JTable table) {
        table.setPreferredScrollableViewportSize(
                new Dimension(table.getColumnModel().getTotalColumnWidth(), table.getRowHeight() * 10));
    }
}
