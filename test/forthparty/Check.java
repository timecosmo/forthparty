package forthparty;

/** A tiny test helper that needs no external library */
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
