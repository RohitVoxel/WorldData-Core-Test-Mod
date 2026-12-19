package net.worlddata.benchmark.common.ramp;

import net.worlddata.benchmark.common.efficiency.EfficiencySource;

public record RampConfig(EfficiencySource source, long startOpsPerSecond, long tickIssueNanos, long seed) {

    public static final long START_DEFAULT = 2_000L;
    public static final long START_MIN = 100L;
    public static final long START_MAX = 1_000_000L;
    public static final double GROWTH = 1.5;
    public static final long STEP_NANOS = 1_000_000_000L;
    public static final long MAX_OPS_PER_SECOND = 100_000_000L;
    public static final int TICK_ISSUE_DEFAULT_MS = 40;
    public static final int TICK_ISSUE_MIN_MS = 5;
    public static final int TICK_ISSUE_MAX_MS = 100;
    public static final double KEEP_UP_RATIO = 0.90;
    public static final int BEHIND_STEPS_TO_STOP = 3;
    public static final int CAP_STEPS_TO_STOP = 2;
    public static final int COOLDOWN_TICKS = 20;
    public static final long ARM_MAX_NANOS = 600_000_000_000L;
    public static final long TOKEN_CAP_NANOS = 100_000_000L;
    public static final long NOMINAL_TICK_NANOS = 50_000_000L;
    public static final long SEED_DEFAULT = 20_261_208L;

    public RampConfig {
        if (source == null) throw new IllegalArgumentException("source must be set");
        if (startOpsPerSecond < START_MIN || startOpsPerSecond > START_MAX) {
            throw new IllegalArgumentException("start ops per second must be between " + START_MIN + " and " + START_MAX);
        }
        long min = TICK_ISSUE_MIN_MS * 1_000_000L;
        long max = TICK_ISSUE_MAX_MS * 1_000_000L;
        if (tickIssueNanos < min || tickIssueNanos > max) {
            throw new IllegalArgumentException("tick issue time must be between " + TICK_ISSUE_MIN_MS + " and " + TICK_ISSUE_MAX_MS + " ms");
        }
    }

    public static RampConfig defaults() {
        return new RampConfig(EfficiencySource.BOTH, START_DEFAULT, TICK_ISSUE_DEFAULT_MS * 1_000_000L, SEED_DEFAULT);
    }

    public static long tickIssueNanosFromMillis(int millis) {
        return millis * 1_000_000L;
    }

    public long requestedAt(int step) {
        double rate = startOpsPerSecond * Math.pow(GROWTH, Math.max(0, step));
        if (rate >= MAX_OPS_PER_SECOND) return MAX_OPS_PER_SECOND;
        return Math.max(1L, Math.round(rate));
    }

    public double tickIssueMillis() {
        return tickIssueNanos / 1_000_000.0;
    }
}
