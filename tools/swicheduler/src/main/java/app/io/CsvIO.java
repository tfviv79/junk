package app.io;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 追加ライブラリなしの簡易 CSV / TSV 読み書き。引用符・区切り文字・改行を含むセルに対応。 */
public final class CsvIO {

    private CsvIO() {}

    /** UTF-8 として読み、不正なバイト列なら Shift_JIS (windows-31j) として読み直す。 */
    public static List<String[]> read(Path path) throws IOException {
        return read(path, ',');
    }

    /** UTF-8 として読み、不正なバイト列なら Shift_JIS (windows-31j) として読み直す。 */
    public static List<String[]> read(Path path, char delimiter) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            text = new String(bytes, Charset.forName("windows-31j"));
        }
        return parse(text, delimiter);
    }

    /** UTF-8 (BOM なし) で書き出す。Excel で文字化けする場合は先頭に '\uFEFF' を付ける。 */
    public static void write(Path path, List<String[]> rows) throws IOException {
        write(path, rows, ',');
    }

    /** UTF-8 (BOM なし) で書き出す。Excel で文字化けする場合は先頭に '\uFEFF' を付ける。 */
    public static void write(Path path, List<String[]> rows, char delimiter) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String[] row : rows) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    sb.append(delimiter);
                }
                sb.append(escape(row[i], delimiter));
            }
            sb.append('\n');
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    /** カンマ区切り。空行は読み飛ばす。 */
    public static List<String[]> parse(String text) {
        return parse(text, ',', true);
    }

    /** カンマ区切り。空行は読み飛ばす。 */
    public static List<String[]> parse(String text, char delimiter) {
        return parse(text, delimiter, true);
    }

    /**
     * 区切り文字を指定して解析する(TSV なら '\t')。
     *
     * @param skipBlankLines true なら空行を無視する。クリップボードの貼り付けでは、空セルだけの行を
     *                       詰めてしまわないよう false にする。
     */
    public static List<String[]> parse(String text, char delimiter, boolean skipBlankLines) {
        List<String[]> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;
        boolean cellStarted = false; // 現在のセルに何か(引用符を含む)書き始めたか

        int i = 0;
        int n = text.length();
        if (n > 0 && text.charAt(0) == '\uFEFF') {
            i = 1; // BOM を読み飛ばす
        }
        for (; i < n; i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < n && text.charAt(i + 1) == '"') {
                        cell.append('"'); // "" は " のエスケープ
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"' && !cellStarted) {
                inQuotes = true; // 引用符として扱うのはセルの先頭にあるときだけ(5" のような文字はそのまま)
                cellStarted = true;
            } else if (c == delimiter) {
                row.add(cell.toString());
                cell.setLength(0);
                cellStarted = false;
            } else if (c == '\n') {
                if (!row.isEmpty() || cellStarted || !skipBlankLines) {
                    row.add(cell.toString());
                    rows.add(row.toArray(new String[0]));
                }
                row.clear();
                cell.setLength(0);
                cellStarted = false;
            } else if (c != '\r') { // \r\n の \r は無視
                cell.append(c);
                cellStarted = true;
            }
        }
        if (!row.isEmpty() || cellStarted) { // 末尾に改行がないデータ
            row.add(cell.toString());
            rows.add(row.toArray(new String[0]));
        }
        return rows;
    }

    private static String escape(String s, char delimiter) {
        if (s == null) {
            return "";
        }
        if (s.indexOf(delimiter) >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }
}
