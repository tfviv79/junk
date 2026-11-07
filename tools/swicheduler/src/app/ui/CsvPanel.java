package app.ui;

import app.util.CsvIO;
import java.awt.BorderLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.Action;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableModel;

/** CSV をテーブルで表示・編集・保存する画面。操作はメニュー(ファイル/操作)から行う。 */
public class CsvPanel extends DocumentPanel {

    private final DefaultTableModel model = new DefaultTableModel();
    private final JTable table = new JTable(model);

    public CsvPanel() {
        loadSample();
        table.setAutoCreateRowSorter(true); // 見出しクリックで並べ替え(表示のみ。保存順は変わらない)
        table.setFillsViewportHeight(true);
        // フォーカスが外れたら編集中のセルを確定する(メニュー操作や画面切り替えで編集内容が失われない)
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        // 編集されたら未保存フラグを立てる(サンプル読み込み後に登録する)
        model.addTableModelListener(e -> markDirty());

        add(new JScrollPane(table), BorderLayout.CENTER);
    }

    /** 折れ線グラフなど、他の画面とデータを共有するために公開する。 */
    public TableModel getTableModel() {
        return model;
    }

    @Override
    public String title() {
        return "CSV 編集";
    }

    @Override
    public List<Action> operations() {
        return List.of(
                Screen.action("行追加", this::addRow),
                Screen.action("行削除", this::deleteRows),
                Screen.action("列追加...", this::addColumn));
    }

    // ---- 編集操作 ----

    private void addRow() {
        commitEdits();
        Object[] row = new Object[model.getColumnCount()];
        Arrays.fill(row, "");
        model.addRow(row);
        int viewRow = table.convertRowIndexToView(model.getRowCount() - 1);
        table.changeSelection(viewRow, 0, false, false); // 追加行を選択してスクロール
    }

    private void deleteRows() {
        commitEdits();
        int[] rows = table.getSelectedRows();
        for (int i = 0; i < rows.length; i++) {
            rows[i] = table.convertRowIndexToModel(rows[i]); // 並べ替え中でも正しい行を消す
        }
        Arrays.sort(rows);
        for (int i = rows.length - 1; i >= 0; i--) { // 後ろから消す
            model.removeRow(rows[i]);
        }
    }

    private void addColumn() {
        commitEdits();
        String name = JOptionPane.showInputDialog(this, "列名を入力してください");
        if (name != null && !name.isBlank()) {
            model.addColumn(name.trim());
        }
    }

    @Override
    protected void commitEdits() {
        if (table.isEditing()) {
            table.getCellEditor().stopCellEditing();
        }
    }

    // ---- ファイル入出力 ----

    @Override
    protected void loadFrom(Path path) throws IOException {
        List<String[]> rows = CsvIO.read(path);
        if (rows.isEmpty()) {
            throw new IOException("空のファイルです");
        }
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        int cols = 0;
        for (String[] r : rows) {
            cols = Math.max(cols, r.length);
        }
        String[] header = rows.get(0);
        Object[] columnNames = new Object[cols];
        for (int c = 0; c < cols; c++) {
            columnNames[c] = c < header.length ? header[c] : "列" + (c + 1);
        }
        Object[][] data = new Object[rows.size() - 1][cols];
        for (int r = 1; r < rows.size(); r++) {
            String[] src = rows.get(r);
            for (int c = 0; c < cols; c++) {
                data[r - 1][c] = c < src.length ? src[c] : "";
            }
        }
        model.setDataVector(data, columnNames);
    }

    @Override
    protected void writeTo(Path path) throws IOException {
        List<String[]> rows = new ArrayList<>();
        int cols = model.getColumnCount();
        String[] header = new String[cols];
        for (int c = 0; c < cols; c++) {
            header[c] = model.getColumnName(c);
        }
        rows.add(header);
        for (int r = 0; r < model.getRowCount(); r++) { // モデルの順で書く(表示の並べ替えは反映しない)
            String[] row = new String[cols];
            for (int c = 0; c < cols; c++) {
                Object v = model.getValueAt(r, c);
                row[c] = v == null ? "" : v.toString();
            }
            rows.add(row);
        }
        CsvIO.write(path, rows);
    }

    // ---- 初期サンプルデータ ----

    private void loadSample() {
        Object[] columns = {"月", "売上", "費用"};
        Object[][] data = {
            {"1月", "120", "80"}, {"2月", "135", "85"}, {"3月", "160", "95"},
            {"4月", "150", "100"}, {"5月", "180", "110"}, {"6月", "210", "120"},
            {"7月", "200", "125"}, {"8月", "230", "130"}, {"9月", "250", "140"},
            {"10月", "240", "135"}, {"11月", "270", "150"}, {"12月", "300", "160"},
        };
        model.setDataVector(data, columns);
    }
}
