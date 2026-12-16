package com.droidlink.app;

import java.util.Arrays;

/** Bounded local-clock durations. Snapshot quantiles describe the retained window only. */
public final class LatencyWindow {
    private final long[] samples;
    private int next;
    private int size;

    public LatencyWindow(int capacity) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be positive");
        samples = new long[capacity];
    }

    public synchronized void recordMicros(long duration) {
        if (duration < 0) return;
        samples[next] = duration;
        next = (next + 1) % samples.length;
        size = Math.min(size + 1, samples.length);
    }

    /** Sorting and allocations occur only on explicit snapshot, never while recording. */
    public synchronized String snapshotJson() {
        if (size == 0) return "{\"samples\":0,\"p50Us\":null,\"p95Us\":null,\"p99Us\":null}";
        long[] sorted = Arrays.copyOf(samples, size);
        Arrays.sort(sorted);
        return "{\"samples\":" + size + ",\"p50Us\":" + percentile(sorted, 50)
                + ",\"p95Us\":" + percentile(sorted, 95)
                + ",\"p99Us\":" + percentile(sorted, 99) + "}";
    }

    private static long percentile(long[] sorted, int percent) {
        return sorted[(int) Math.ceil(sorted.length * percent / 100.0) - 1];
    }
}
