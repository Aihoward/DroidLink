import com.droidlink.app.LatencyWindow;

/** Standalone JVM checks; usable while Android build dependencies are unavailable. */
public final class LatencyWindowCheck {
    public static void main(String[] args) throws Exception {
        LatencyWindow window = new LatencyWindow(100);
        check(window.snapshotJson().contains("\"p99Us\":null"), "empty is unavailable");
        window.recordMicros(-1);
        check(window.snapshotJson().contains("\"samples\":0"), "negative ignored");
        for (int i = 1; i <= 100; i++) window.recordMicros(i);
        check(window.snapshotJson().equals("{\"samples\":100,\"p50Us\":50,\"p95Us\":95,\"p99Us\":99}"), "nearest rank quantiles");
        for (int i = 0; i < 100; i++) window.recordMicros(0);
        check(window.snapshotJson().equals("{\"samples\":100,\"p50Us\":0,\"p95Us\":0,\"p99Us\":0}"), "bounded rollover and zero");
        Thread a = new Thread(() -> { for (int i = 0; i < 10000; i++) window.recordMicros(7); });
        Thread b = new Thread(() -> { for (int i = 0; i < 1000; i++) window.snapshotJson(); });
        a.start(); b.start(); a.join(); b.join();
        check(window.snapshotJson().contains("\"p99Us\":7"), "concurrent snapshots");
        try { new LatencyWindow(0); throw new AssertionError("invalid capacity accepted"); }
        catch (IllegalArgumentException expected) { }
        System.out.println("LatencyWindow checks passed");
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
