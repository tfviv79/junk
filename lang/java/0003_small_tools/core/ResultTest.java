
public class ResultTest {
    public static void main(String[] argv) {
        test1_ok();
        test2_err();
    }

    public static void test1_ok() {
        Result<String, Exception> a = Result.ok("value1");

        assert(a.isOk());
        assert("value1".equals(a.ok()));
    }

    public static void test2_err() {
        Result<String, Exception> a = Result.err(new Exception("NG"));

        assert a.isErr();
        assert "NG".equals(a.err().getMessage());
    }
}
