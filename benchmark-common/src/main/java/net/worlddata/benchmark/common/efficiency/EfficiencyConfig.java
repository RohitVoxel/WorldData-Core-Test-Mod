package net.worlddata.benchmark.common.efficiency;

public record EfficiencyConfig(EfficiencyScope scope, EfficiencySource source, long windowNanos, int windows, long seed) {

    public static final long WINDOW_DEFAULT_NANOS = 1_000_000L;
    public static final long WINDOW_MIN_NANOS = 100_000L;
    public static final long WINDOW_MAX_NANOS = 5_000_000L;
    public static final int WINDOWS_DEFAULT = 40;
    public static final int WINDOWS_MIN = 5;
    public static final int WINDOWS_MAX = 2_000;
    public static final int WARMUP_WINDOWS = 2;
    public static final int MIX_FACTOR = 4;
    public static final long SEED_DEFAULT = 20_261_202L;

    public EfficiencyConfig {
        if (scope == null || source == null) throw new IllegalArgumentException("scope and source must be set");
        if (windowNanos < WINDOW_MIN_NANOS || windowNanos > WINDOW_MAX_NANOS) {
            throw new IllegalArgumentException("window must be between " + WINDOW_MIN_NANOS / 1_000_000.0 + " and " + WINDOW_MAX_NANOS / 1_000_000.0 + " ms");
        }
        if (windows < WINDOWS_MIN || windows > WINDOWS_MAX) {
            throw new IllegalArgumentException("windows must be between " + WINDOWS_MIN + " and " + WINDOWS_MAX);
        }
    }

    public static EfficiencyConfig defaults() {
        return new EfficiencyConfig(EfficiencyScope.ALL, EfficiencySource.BOTH, WINDOW_DEFAULT_NANOS, WINDOWS_DEFAULT, SEED_DEFAULT);
    }

    public static long nanosFromMillis(double millis) {
        return Math.round(millis * 1_000_000.0);
    }

    public int windowsFor(EfficiencyStage stage) {
        return stage.isMix() ? windows * MIX_FACTOR : windows;
    }

    public double windowMillis() {
        return windowNanos / 1_000_000.0;
    }
}
