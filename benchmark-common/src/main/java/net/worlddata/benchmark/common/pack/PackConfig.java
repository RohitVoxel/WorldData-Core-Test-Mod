package net.worlddata.benchmark.common.pack;

public final class PackConfig {

    public static final long DEFAULT_TOTAL_OPS = 200_000L;
    public static final long DEFAULT_SEED = 12345L;

    public static final int BATCH_MAX_OPS = 8_000;
    public static final int BATCH_FLOOR_OPS = 400;
    public static final int BATCH_AVERAGE_FLOOR_OPS = 800;
    public static final int BATCH_TARGET_COUNT = 200;

    public static final int THRASH_WORKERS = 16;
    public static final int THRASH_WORKERS_MIN = 16;
    public static final int THRASH_WORKERS_MAX = 64;
    public static final int SHARED_CELLS = 16;
    public static final int SHARED_PERCENT = 40;

    public static final long OPS_PER_SECOND_UNLIMITED = 0L;
    public static final long OPS_PER_SECOND_MAX = 1_000_000_000L;
    public static final long RATE_WINDOW_NANOS = 1_000_000_000L;
    public static final long RATE_NOMINAL_TICK_NANOS = 50_000_000L;

    public static final int TICK_BUDGET_MIN_MS = 1;
    public static final int TICK_BUDGET_MAX_MS = 5;
    public static final int TICK_BUDGET_DEFAULT_MS = 3;
    public static final long TICK_BUDGET_DEFAULT_NANOS = TICK_BUDGET_DEFAULT_MS * 1_000_000L;
    public static final long TICK_BUDGET_MIN_NANOS = TICK_BUDGET_MIN_MS * 1_000_000L;
    public static final long TICK_BUDGET_MAX_NANOS = TICK_BUDGET_MAX_MS * 1_000_000L;

    public static final int HOTSPOT_CLUSTERS = 6;
    public static final int HOTSPOT_CLUSTER_SIDE = 2;
    public static final int HOTSPOT_CHUNKS = HOTSPOT_CLUSTERS * HOTSPOT_CLUSTER_SIDE * HOTSPOT_CLUSTER_SIDE;
    public static final int HOTSPOT_PERCENT = 75;
    public static final int HOTSPOT_RING_RADIUS = 6;
    public static final int UNIQUE_CHUNK_SLOTS = 64;

    public static final int EDIT_BURST_WRITES = 64;
    public static final int EDIT_BURST_MIN = 4;
    public static final int EDIT_BURST_MAX = 48;
    public static final long EDIT_BURST_OPS_PER_BURST = 2_000L;
    public static final int EDIT_IMMEDIATE_SAMPLES = 8;

    public static final int BASELINE_EVERY = 32;
    public static final int HEAVY_BASELINE_EVERY = 256;
    public static final int BASELINE_FLOOR = 64;
    public static final int HEAVY_BASELINE_FLOOR = 16;

    public static final long SPIKE_THRESHOLD_NANOS = 50_000_000L;
    public static final long SPIKE_SEVERE_NANOS = 100_000_000L;
    public static final int SPIKE_WORST_KEPT = 10;
    public static final int SPIKE_EPISODES_KEPT = 20;

    public static final int ALLOC_EVERY_TICKS = 100;
    public static final int ALLOC_CALLS = 64;

    public static final int Y_MIN = 40;
    public static final int Y_SPAN = 56;
    public static final int ARENA_Y = 232;
    public static final int ARENA_LAYERS = 8;

    public static final long SINK_BUDGET_BYTES_PER_SLICE = 64 * 1024;
    public static final int SINK_RING = 8192;

    private PackConfig() {}

    public static int editBurstCount(long totalOps) {
        return (int) Math.max(EDIT_BURST_MIN, Math.min(EDIT_BURST_MAX, totalOps / EDIT_BURST_OPS_PER_BURST));
    }

    public static long rateCapacity(long opsPerSecond) {
        return Math.max(2L, opsPerSecond / 10L);
    }

    public static long clampTickBudgetNanos(long nanos) {
        return Math.max(TICK_BUDGET_MIN_NANOS, Math.min(TICK_BUDGET_MAX_NANOS, nanos));
    }

    public static long tickBudgetNanosFromMillis(int millis) {
        return clampTickBudgetNanos(millis * 1_000_000L);
    }
}
