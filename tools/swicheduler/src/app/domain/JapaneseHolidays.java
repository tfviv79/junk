package app.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.util.TreeMap;

/**
 * 日本の祝日(2016〜2099 年)。春分・秋分は近似式、振替休日と国民の休日も含む。
 * 2019 年の即位関連の休日と、2020・2021 年の東京オリンピックに伴う移動も反映している。
 */
public final class JapaneseHolidays {

    public static final int MIN_YEAR = 2016;
    public static final int MAX_YEAR = 2099;

    private JapaneseHolidays() {}

    public static TreeMap<LocalDate, String> forYear(int year) {
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw new IllegalArgumentException("対応している年は " + MIN_YEAR + "〜" + MAX_YEAR + " です");
        }
        TreeMap<LocalDate, String> h = new TreeMap<>();
        h.put(LocalDate.of(year, 1, 1), "元日");
        h.put(nthMonday(year, Month.JANUARY, 2), "成人の日");
        h.put(LocalDate.of(year, 2, 11), "建国記念の日");
        if (year >= 2020) {
            h.put(LocalDate.of(year, 2, 23), "天皇誕生日");
        } else if (year <= 2018) {
            h.put(LocalDate.of(year, 12, 23), "天皇誕生日");
        }
        h.put(LocalDate.of(year, 3, springEquinoxDay(year)), "春分の日");
        h.put(LocalDate.of(year, 4, 29), "昭和の日");
        h.put(LocalDate.of(year, 5, 3), "憲法記念日");
        h.put(LocalDate.of(year, 5, 4), "みどりの日");
        h.put(LocalDate.of(year, 5, 5), "こどもの日");
        if (year == 2020) {
            h.put(LocalDate.of(2020, 7, 23), "海の日");
            h.put(LocalDate.of(2020, 7, 24), "スポーツの日");
            h.put(LocalDate.of(2020, 8, 10), "山の日");
        } else if (year == 2021) {
            h.put(LocalDate.of(2021, 7, 22), "海の日");
            h.put(LocalDate.of(2021, 7, 23), "スポーツの日");
            h.put(LocalDate.of(2021, 8, 8), "山の日");
        } else {
            h.put(nthMonday(year, Month.JULY, 3), "海の日");
            h.put(LocalDate.of(year, 8, 11), "山の日");
            h.put(nthMonday(year, Month.OCTOBER, 2), year >= 2020 ? "スポーツの日" : "体育の日");
        }
        h.put(nthMonday(year, Month.SEPTEMBER, 3), "敬老の日");
        h.put(LocalDate.of(year, 9, autumnEquinoxDay(year)), "秋分の日");
        h.put(LocalDate.of(year, 11, 3), "文化の日");
        h.put(LocalDate.of(year, 11, 23), "勤労感謝の日");
        if (year == 2019) {
            h.put(LocalDate.of(2019, 5, 1), "休日(即位の日)");
            h.put(LocalDate.of(2019, 10, 22), "休日(即位礼正殿の儀)");
        }

        // 国民の休日: 前日と翌日がどちらも祝日の平日
        LocalDate d = LocalDate.of(year, 1, 2);
        while (d.getYear() == year) {
            if (!h.containsKey(d) && d.getDayOfWeek() != DayOfWeek.SUNDAY
                    && h.containsKey(d.minusDays(1)) && h.containsKey(d.plusDays(1))) {
                h.put(d, "国民の休日");
            }
            d = d.plusDays(1);
        }
        // 振替休日: 日曜の祝日の次の、祝日でない日
        for (LocalDate holiday : new java.util.ArrayList<>(h.keySet())) {
            if (holiday.getDayOfWeek() == DayOfWeek.SUNDAY) {
                LocalDate sub = holiday.plusDays(1);
                while (h.containsKey(sub)) {
                    sub = sub.plusDays(1);
                }
                if (sub.getYear() == year) {
                    h.put(sub, "振替休日");
                }
            }
        }
        return h;
    }

    private static LocalDate nthMonday(int year, Month month, int n) {
        LocalDate d = LocalDate.of(year, month, 1);
        while (d.getDayOfWeek() != DayOfWeek.MONDAY) {
            d = d.plusDays(1);
        }
        return d.plusWeeks(n - 1);
    }

    private static int springEquinoxDay(int year) {
        return (int) Math.floor(20.8431 + 0.242194 * (year - 1980) - Math.floor((year - 1980) / 4.0));
    }

    private static int autumnEquinoxDay(int year) {
        return (int) Math.floor(23.2488 + 0.242194 * (year - 1980) - Math.floor((year - 1980) / 4.0));
    }
}
