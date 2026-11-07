package app.util;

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

/** 追加ライブラリなしの簡易 CSV 読み書き。引用符・カンマ・改行を含むセルに対応。 */
public final class CsvIO {

    private CsvIO() {}

    /** UTF-8 として読み、不正なバイト列なら Shift_JIS (windows-31j) として読み直す。 */
    public static List<String[]> read(Path path) throws IOException {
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
        return parse(text);
    }

    /** UTF-8 (BOM なし) で書き出す。Excel で文字化けする場合は先頭に '\uFEFF' を付ける。 */
    public static void write(Path path, List<String[]> rows) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (String[] row : rows) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(escape(row[i]));
            }
            sb.append('\n');
        }
        Files.writeString(path, sb.toString(), StandardCharsets.UTF_8);
    }

    static List<String[]> parse(String text) {
        List<String[]> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean inQuotes = false;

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
            } else {
                switch (c) {
                    case '"' -> inQuotes = true;
                    case ',' -> {
                        row.add(cell.toString());
                        cell.setLength(0);
                    }
                    case '\r' -> { /* \r\n の \r は無視 */ }
                    case '\n' -> {
                        if (!row.isEmpty() || cell.length() > 0) { // 空行は読み飛ばす
                            row.add(cell.toString());
                            rows.add(row.toArray(new String[0]));
                        }
                        row.clear();
                        cell.setLength(0);
                    }
                    default -> cell.append(c);
                }
            }
        }
        if (!row.isEmpty() || cell.length() > 0) { // 末尾に改行がないファイル
            row.add(cell.toString());
            rows.add(row.toArray(new String[0]));
        }
        return rows;
    }

    private static String escape(String s) {
        if (s == null) {
            return "";
        }
        if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            return '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }
}
