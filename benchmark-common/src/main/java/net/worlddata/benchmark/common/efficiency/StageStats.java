package net.worlddata.benchmark.common.efficiency;

import java.util.Arrays;

public final class StageStats {

    private double[] rates = new double[64];
    private int windows;
    private long useful;
    private long unloaded;
    private long unavailable;
    private long failed;
    private long elapsedNanos;
    private long overshootSum;
    private long overshootMax;

    public void record(long usefulOps, long unloadedOps, long unavailableOps, long failedOps, long elapsed, long windowNanos) {
        if (elapsed <= 0L) elapsed = 1L;
        if (windows == rates.length) rates = Arrays.copyOf(rates, rates.length * 2);
        rates[windows++] = usefulOps * 1_000_000.0 / elapsed;
        useful += usefulOps;
        unloaded += unloadedOps;
        unavailable += unavailableOps;
        failed += failedOps;
        elapsedNanos += elapsed;
        long over = Math.max(0L, elapsed - windowNanos);
        overshootSum += over;
        overshootMax = Math.max(overshootMax, over);
    }

    public int windows() {
        return windows;
    }

    public long useful() {
        return useful;
    }

    public long unloaded() {
        return unloaded;
    }

    public long unavailable() {
        return unavailable;
    }

    public long failed() {
        return failed;
    }

    public long wasted() {
        return unloaded + unavailable + failed;
    }

    public long total() {
        return useful + wasted();
    }

    public long elapsedNanos() {
        return elapsedNanos;
    }

    public double opsPerMs() {
        return elapsedNanos <= 0L ? 0.0 : useful * 1_000_000.0 / elapsedNanos;
    }

    public double nanosPerOp() {
        long all = total();
        return all == 0L ? 0.0 : (double) elapsedNanos / all;
    }

    public double usefulPerWindow() {
        return windows == 0 ? 0.0 : (double) useful / windows;
    }

    public double windowRate(double fraction) {
        if (windows == 0) return 0.0;
        double[] sorted = Arrays.copyOf(rates, windows);
        Arrays.sort(sorted);
        int rank = (int) Math.ceil(fraction * windows) - 1;
        return sorted[Math.max(0, Math.min(windows - 1, rank))];
    }

    public double minRate() {
        return windowRate(0.0);
    }

    public double maxRate() {
        return windowRate(1.0);
    }

    public long meanOvershootNanos() {
        return windows == 0 ? 0L : overshootSum / windows;
    }

    public long maxOvershootNanos() {
        return overshootMax;
    }
}
