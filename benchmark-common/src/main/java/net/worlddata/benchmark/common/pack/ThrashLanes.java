package net.worlddata.benchmark.common.pack;

import java.util.Arrays;

public final class ThrashLanes {

    private static final int ACTIONS = ReadAction.values().length;

    private final long[] ops;
    private final long[] sharedOps;
    private final long[] notPassed;
    private final long[] seenDigest = new long[PackConfig.SHARED_CELLS * ACTIONS];
    private final long[] seenTick = new long[PackConfig.SHARED_CELLS * ACTIONS];
    private long overlapReads;
    private long comparisons;
    private long disagreements;

    public ThrashLanes() {
        this(PackConfig.THRASH_WORKERS);
    }

    public ThrashLanes(int lanes) {
        this.ops = new long[lanes];
        this.sharedOps = new long[lanes];
        this.notPassed = new long[lanes];
        Arrays.fill(seenTick, -1L);
    }

    public void resetBatch() {
        Arrays.fill(seenTick, -1L);
    }

    public void record(int lane, boolean shared, Outcome outcome) {
        ops[lane]++;
        if (shared) sharedOps[lane]++;
        if (outcome != Outcome.PASS) notPassed[lane]++;
    }

    public void overlap(int cell, ReadAction action, long digest, long tick) {
        overlapReads++;
        int index = cell * ACTIONS + action.ordinal();
        if (seenTick[index] == tick) {
            comparisons++;
            if (seenDigest[index] != digest) disagreements++;
        } else {
            seenTick[index] = tick;
            seenDigest[index] = digest;
        }
    }

    public long ops(int lane) {
        return ops[lane];
    }

    public long sharedOps(int lane) {
        return sharedOps[lane];
    }

    public long notPassed(int lane) {
        return notPassed[lane];
    }

    public long totalOps() {
        long sum = 0L;
        for (long v : ops) sum += v;
        return sum;
    }

    public long overlapReads() {
        return overlapReads;
    }

    public long comparisons() {
        return comparisons;
    }

    public long disagreements() {
        return disagreements;
    }

    public int lanes() {
        return ops.length;
    }
}
