package app;

import java.util.Objects;

/** 依存ライブラリなしの最小テスト支援。check/eq で検証し、失敗は件数に数える。 */
public final class T {
    /** 例外を投げてよいテスト本体。 */
    @FunctionalInterface
    public interface Test {
        void run() throws Exception;
    }

    private static int checks;
    private static int failures;

    private T() {}

    public static void check(boolean ok, String message) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("    FAIL: " + message);
        }
    }

    public static void eq(Object expected, Object actual, String message) {
        check(Objects.equals(expected, actual), message + " (期待=" + expected + ", 実際=" + actual + ")");
    }

    public static void near(double expected, double actual, String message) {
        check(Math.abs(expected - actual) < 1e-6, message + " (期待=" + expected + ", 実際=" + actual + ")");
    }

    public static void run(String name, Test test) {
        int before = failures;
        try {
            test.run();
        } catch (Throwable e) {
            failures++;
            System.out.println("    ERROR: " + e);
            e.printStackTrace(System.out);
        }
        System.out.println((failures == before ? "  ok   " : "  NG   ") + name);
    }

    public static int failures() {
        return failures;
    }

    public static int checks() {
        return checks;
    }
}
