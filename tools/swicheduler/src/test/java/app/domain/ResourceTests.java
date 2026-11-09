package app.domain;

import static app.T.check;
import static app.T.eq;
import static app.T.near;
import static app.T.run;
import static app.domain.Fx.d;
import static app.domain.Fx.leaf;
import static app.domain.Fx.project;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

final class ResourceTests {
    private ResourceTests() {}

    static void all() {
        System.out.println("[担当者・祝日・日本の祝日]");
        run("担当者の追加・名前変更・削除", () -> {
            Project p = project("A");
            Task t = leaf(p, "1", 8, "A", d(2));
            ResourceEditor r = new ResourceEditor(p);
            eq(null, r.addMember("B", "6"), "追加");
            near(6, p.member("B").hoursPerDay, "稼働時間");
            check(r.addMember("B", "6") != null, "重複");
            check(r.addMember("", "6") != null, "空の名前");
            check(r.addMember("C", "30") != null, "24 時間超");
            eq(null, r.renameMember("A", "田中"), "名前変更");
            eq("田中", t.assignee, "担当も追随");
            eq(null, r.removeMember("田中"), "削除");
            eq(null, t.assignee, "担当は外れる");
            eq(d(2), t.planStart, "予定の日付は残る");
        });
        run("勤務曜日・稼働時間の変更が終了日に反映される", () -> {
            Project p = project("A");
            Task t = leaf(p, "1", 16, "A", d(2));
            Rescheduler.recalc(p);
            eq(d(3), t.planEnd, "最初は火曜");
            ResourceEditor r = new ResourceEditor(p);
            r.setWorkDay("A", DayOfWeek.TUESDAY, false);
            eq(d(4), t.planEnd, "火曜を休みにすると水曜");
            r.setHoursPerDay("A", "4");
            eq(d(6), t.planEnd, "16h ÷ 4h = 4 日。火曜は休みなので 月・水・木・金");
        });
        run("個別の稼働調整(期間)", () -> {
            Project p = project("A");
            ResourceEditor r = new ResourceEditor(p);
            eq(null, r.addAdjustmentRange("A", "2026-11-03", "2026-11-05", "0", "休暇"), "3 日休み");
            near(0, p.capacity(p.member("A"), d(4)), "休暇中");
            near(8, p.capacity(p.member("A"), d(6)), "休暇明け");
            check(r.addAdjustmentRange("A", "2026-11-05", "2026-11-03", "0", "") != null, "終了が開始より前");
            check(r.addAdjustment("A", "2026-11-09", "25", "") != null, "時間が範囲外");
            eq(null, r.setAdjustmentHours("A", d(4), "4"), "時間を変更");
            near(4, p.capacity(p.member("A"), d(4)), "変更後");
            eq(null, r.removeAdjustments("A", List.of(d(3), d(4), d(5))), "削除");
            near(8, p.capacity(p.member("A"), d(4)), "元に戻る");
        });
        run("祝日の追加・変更・削除", () -> {
            Project p = project("A");
            ResourceEditor r = new ResourceEditor(p);
            eq(null, r.addHoliday("2026-11-03", "文化の日"), "追加");
            near(0, p.capacity(p.member("A"), d(3)), "祝日は稼働なし");
            eq(null, r.setHolidayDate(d(3), "2026-11-04"), "日付変更");
            near(8, p.capacity(p.member("A"), d(3)), "元の日は稼働あり");
            near(0, p.capacity(p.member("A"), d(4)), "新しい日は稼働なし");
            check(r.addHoliday("x", "y") != null, "不正な日付");
            r.removeHolidays(List.of(d(4)));
            check(p.holidays.isEmpty(), "削除");
        });
        run("日本の祝日 2026 年", () -> {
            Map<LocalDate, String> h = JapaneseHolidays.forYear(2026);
            eq(18, h.size(), "件数");
            eq("成人の日", h.get(LocalDate.of(2026, 1, 12)), "成人の日");
            eq("春分の日", h.get(LocalDate.of(2026, 3, 20)), "春分の日");
            eq("振替休日", h.get(LocalDate.of(2026, 5, 6)), "憲法記念日(日曜)の振替");
            eq("海の日", h.get(LocalDate.of(2026, 7, 20)), "海の日");
            eq("国民の休日", h.get(LocalDate.of(2026, 9, 22)), "敬老の日と秋分の日に挟まれた日");
            eq("秋分の日", h.get(LocalDate.of(2026, 9, 23)), "秋分の日");
            eq("スポーツの日", h.get(LocalDate.of(2026, 10, 12)), "スポーツの日");
            eq("勤労感謝の日", h.get(LocalDate.of(2026, 11, 23)), "勤労感謝の日");
        });
        run("日本の祝日: 特別な年と範囲", () -> {
            Map<LocalDate, String> h20 = JapaneseHolidays.forYear(2020);
            eq("海の日", h20.get(LocalDate.of(2020, 7, 23)), "2020 年の海の日は移動");
            eq("スポーツの日", h20.get(LocalDate.of(2020, 7, 24)), "2020 年のスポーツの日は移動");
            check(!h20.containsKey(LocalDate.of(2020, 10, 12)), "2020 年 10 月の第 2 月曜は祝日でない");
            Map<LocalDate, String> h19 = JapaneseHolidays.forYear(2019);
            check(h19.containsKey(LocalDate.of(2019, 5, 1)) && h19.containsKey(LocalDate.of(2019, 4, 30))
                    && h19.containsKey(LocalDate.of(2019, 5, 2)), "2019 年のゴールデンウィーク 10 連休");
            eq(20, JapaneseHolidays.forYear(2024).get(LocalDate.of(2024, 3, 20)) == null ? 0 : 20, "2024 年の春分は 3/20");
            boolean thrown = false;
            try {
                JapaneseHolidays.forYear(2010);
            } catch (IllegalArgumentException e) {
                thrown = true;
            }
            check(thrown, "対応範囲外の年は例外");
        });
        run("日本の祝日を一括登録(重複は足さない)", () -> {
            Project p = project("A");
            ResourceEditor r = new ResourceEditor(p);
            eq(18, r.addJapaneseHolidays(2026), "初回");
            eq(0, r.addJapaneseHolidays(2026), "2 回目は追加なし");
            check(p.holidays.containsKey(d(3)), "11/3 文化の日");
        });
    }
}
