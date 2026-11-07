package app.ui;

import java.awt.Component;
import java.io.File;
import java.nio.file.Path;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;

/** ファイル選択とエラー表示の共通処理。 */
final class Dialogs {

    private static File lastDir; // 前回選んだフォルダを覚えておく

    private Dialogs() {}

    /** CSV ファイルを選ばせる。キャンセル時は null。 */
    static Path chooseCsv(Component parent, boolean save) {
        JFileChooser fc = new JFileChooser(lastDir);
        fc.setFileFilter(new FileNameExtensionFilter("CSV ファイル (*.csv)", "csv"));
        int result = save ? fc.showSaveDialog(parent) : fc.showOpenDialog(parent);
        if (result != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        File file = fc.getSelectedFile();
        lastDir = file.getParentFile();
        if (save) {
            if (!file.getName().contains(".")) {
                file = new File(file.getParentFile(), file.getName() + ".csv");
            }
            if (file.exists()) {
                int answer = JOptionPane.showConfirmDialog(parent,
                        file.getName() + " は既に存在します。上書きしますか?", "上書き確認",
                        JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (answer != JOptionPane.YES_OPTION) {
                    return null;
                }
            }
        }
        return file.toPath();
    }

    static void info(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "お知らせ", JOptionPane.INFORMATION_MESSAGE);
    }

    static void error(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "エラー", JOptionPane.ERROR_MESSAGE);
    }
}
