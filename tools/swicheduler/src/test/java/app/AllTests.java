package app;

import app.domain.DomainTests;
import app.io.IoTests;

/** すべての自動テストを実行する。失敗があれば終了コード 1。 */
public final class AllTests {
    private AllTests() {}

    public static void main(String[] args) {
        DomainTests.all();
        IoTests.all();
        System.out.println();
        System.out.println(T.checks() + " 件のチェック、失敗 " + T.failures() + " 件");
        System.exit(T.failures() == 0 ? 0 : 1);
    }
}
