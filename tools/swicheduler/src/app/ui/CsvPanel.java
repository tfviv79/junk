package app.ui;

import app.util.CsvIO;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableModel;

/** CSV をテーブルで表示・編集・保存するパネル。 */
public class CsvPanel extends JPanel {

    private final DefaultTableModel model = new DefaultTableModel();
    private final JTable table = new JTable(model);
    private final JLabel fileLabel = new JLabel();

    private Path currentFile; // null = 未保存の新規データ
    private boolean dirty;

    public CsvPanel() {
        super(new BorderLayout(4, 4));
        setBorder(new EmptyBorder(8, 8, 8, 8));

        loadSample();
        table.setAutoCreateRowSorter(true); // 見出しクリックで並べ替え(表示のみ。保存順は変わらない)
        table.setFillsViewportHeight(true);
        // 編集されたら未保存フラグを立てる(サンプル読み込み後に登録する)
        model.addTableModelListener(e -> {
            dirty = true;
            updateFileLabel();
        });

        add(createToolBar(), BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        updateFileLabel();
    }

    /** 折れ線グラフなど、他のパネルとデータを共有するために公開する。 */
    public TableModel getTableModel() {
        return model;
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
        bar.add(button("行追加", this::addRow));
        bar.add(button("行削除", this::deleteRows));
        bar.add(button("列追加", this::addColumn));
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

    private void addRow() {
        stopEditing();
        Object[] row = new Object[model.getColumnCount()];
        Arrays.fill(row, "");
        model.addRow(row);
        int viewRow = table.convertRowIndexToView(model.getRowCount() - 1);
        table.changeSelection(viewRow, 0, false, false); // 追加行を選択してスクロール
    }

    private void deleteRows() {
        stopEditing();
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
        stopEditing();
        String name = JOptionPane.showInputDialog(this, "列名を入力してください");
        if (name != null && !name.isBlank()) {
            model.addColumn(name.trim());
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
            if (rows.isEmpty()) {
                Dialogs.error(this, "空のファイルです");
                return;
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
            currentFile = path;
            dirty = false;
            updateFileLabel();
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
        try {
            CsvIO.write(path, rows);
            currentFile = path;
            dirty = false;
            updateFileLabel();
        } catch (IOException e) {
            Dialogs.error(this, "保存に失敗しました: " + e.getMessage());
        }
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
