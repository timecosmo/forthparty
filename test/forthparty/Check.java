package forthparty;

/** 외부 라이브러리 없이 쓰는 아주 작은 테스트 도우미 */
final class Check {
    private static int failures;

    private Check() {}

    static void that(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static void done() {
        System.out.println(failures == 0 ? "ALL PASS" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
