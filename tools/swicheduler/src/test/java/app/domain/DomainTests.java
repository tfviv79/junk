package app.domain;

/** ドメイン層のテストをまとめて実行する入口(他パッケージから呼べるように public)。 */
public final class DomainTests {
    private DomainTests() {}

    public static void all() {
        StructureTests.all();
        ScheduleTests.all();
        PlannerTests.all();
        EditorTests.all();
        ResourceTests.all();
        WorkloadTests.all();
        ReportTests.all();
    }
}
