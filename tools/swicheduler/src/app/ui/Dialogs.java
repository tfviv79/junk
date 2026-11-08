package app.ui;

import java.awt.Component;
import java.awt.GridLayout;
import java.io.File;
import java.nio.file.Path;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.filechooser.FileNameExtensionFilter;

/** ファイル選択・入力・メッセージ表示の共通処理。 */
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

    /** 複数の入力欄を持つダイアログ。OK なら入力値の配列、キャンセルなら null。 */
    static String[] promptFields(Component parent, String title, String[] labels, String[] defaults) {
        JPanel panel = new JPanel(new GridLayout(labels.length, 2, 8, 6));
        JTextField[] fields = new JTextField[labels.length];
        for (int i = 0; i < labels.length; i++) {
            panel.add(new JLabel(labels[i]));
            fields[i] = new JTextField(defaults[i], 16);
            panel.add(fields[i]);
        }
        int answer = JOptionPane.showConfirmDialog(parent, panel, title,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            return null;
        }
        String[] values = new String[labels.length];
        for (int i = 0; i < values.length; i++) {
            values[i] = fields[i].getText();
        }
        return values;
    }

    static boolean confirm(Component parent, String message, String title) {
        return JOptionPane.showConfirmDialog(parent, message, title,
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    static void info(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "お知らせ", JOptionPane.INFORMATION_MESSAGE);
    }

    static void error(Component parent, String message) {
        JOptionPane.showMessageDialog(parent, message, "エラー", JOptionPane.ERROR_MESSAGE);
    }
}
