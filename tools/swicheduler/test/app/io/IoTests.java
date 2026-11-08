package app.io;

import static app.T.check;
import static app.T.eq;
import static app.T.run;

import app.domain.Member;
import app.domain.Project;
import app.domain.SampleData;
import app.domain.Task;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

public final class IoTests {
    private IoTests() {}

    public static void all() {
        System.out.println("[ファイル: CsvIO / ProjectCsv]");
        run("CSV: 引用符・改行・BOM・空行", () -> {
            List<String[]> rows = CsvIO.parse("\uFEFFa,b,c\r\n1,\"x,y\",\"he said \"\"hi\"\"\"\r\n\r\n\"l1\nl2\",,3");
            eq(3, rows.size(), "行数(空行は無視)");
            eq("x,y", rows.get(1)[1], "カンマを含むセル");
            eq("he said \"hi\"", rows.get(1)[2], "引用符のエスケープ");
            eq("l1\nl2", rows.get(2)[0], "セル内の改行");
            eq("a", rows.get(0)[0], "BOM は除かれる");
        });
        run("CSV: セル途中の引用符はそのまま。TSV は空行を保てる", () -> {
            eq("5\" pipe", CsvIO.parse("5\" pipe,ok\n").get(0)[0], "途中の引用符");
            List<String[]> tsv = CsvIO.parse("A\n\nC\n", '\t', false);
            eq(3, tsv.size(), "空行も 1 行として残る");
            eq("", tsv.get(1)[0], "空セル");
            List<String[]> excel = CsvIO.parse("x\t\"a\nb\"\t\"c\td\"\r\ny\t\tz\r\n", '\t', false);
            eq(2, excel.size(), "Excel 形式");
            eq("c\td", excel.get(0)[2], "タブを含むセル");
            eq("", excel.get(1)[1], "空セル");
        });
        run("プロジェクトの保存と読み込みで内容が保たれる", () -> {
            Project p = SampleData.sample(LocalDate.of(2026, 11, 9));
            p.member("田中").adjustments.put(LocalDate.of(2026, 11, 12), new Member.Adjustment(4, "半休, 通院"));
            Path file = Files.createTempFile("wbs", ".csv");
            CsvIO.write(file, ProjectCsv.toRows(p));
            ProjectCsv.Loaded loaded = ProjectCsv.fromRows(CsvIO.read(file));
            eq(0, loaded.skipped(), "読み飛ばし");
            List<String[]> a = ProjectCsv.toRows(p);
            List<String[]> b = ProjectCsv.toRows(loaded.project());
            eq(a.size(), b.size(), "行数");
            for (int i = 0; i < a.size(); i++) {
                check(Arrays.equals(a.get(i), b.get(i)), "行 " + i + ": " + Arrays.toString(a.get(i)) + " vs " + Arrays.toString(b.get(i)));
            }
            eq("半休, 通院", loaded.project().member("田中").adjustments.get(LocalDate.of(2026, 11, 12)).note(), "メモ(カンマ入り)");
        });
        run("壊れた行は読み飛ばし、存在しない依存・担当は取り除く", () -> {
            List<String[]> rows = List.of(
                    new String[] {"WBS", "1"},
                    new String[] {"MEMBER", "A", "8", "月火水木金"},
                    new String[] {"TASK", "1", "ok", "8", "A", "2026-11-02", "", "0", "", "", "99,1"},
                    new String[] {"TASK", "1", "重複", "8", "", "", "", "0", "", "", ""},
                    new String[] {"TASK", "2", "日付不正", "8", "", "2026-13-40", "", "0", "", "", ""},
                    new String[] {"TASK", "3", "担当不明", "8", "X", "", "", "0", "", "", ""},
                    new String[] {"???", "x"});
            ProjectCsv.Loaded l = ProjectCsv.fromRows(rows);
            eq(3, l.skipped(), "重複 ID・不正な日付・未知の種別");
            eq(2, l.project().tasks.size(), "残るタスク");
            eq(List.of(), l.project().task("1").deps, "存在しない依存と自己依存は消える");
            eq(null, l.project().task("3").assignee, "存在しない担当は外れる");
            eq(LocalDate.of(2026, 11, 2), l.project().task("1").planEnd, "終了日は工数から再計算");
        });
        run("以前のガントの形式も読み込める", () -> {
            List<String[]> rows = List.of(
                    new String[] {"ID", "タスク名", "開始", "終了", "依存"},
                    new String[] {"1", "親", "2026-11-02", "2026-11-06", ""},
                    new String[] {"1.1", "子", "2026-11-02", "2026-11-04", ""},
                    new String[] {"2", "後続", "2026-11-09", "2026-11-10", "1"});
            ProjectCsv.Loaded l = ProjectCsv.fromRows(rows);
            eq(3, l.project().tasks.size(), "タスク数");
            eq(List.of("1"), l.project().task("2").deps, "依存");
            eq(LocalDate.of(2026, 11, 4), l.project().task("1").planEnd, "親は子から集計");
            check(l.project().members.size() == 1, "担当者が 1 人用意される");
            Task t = l.project().task("1.1");
            eq(null, t.effort, "工数なし");
        });
    }
}
