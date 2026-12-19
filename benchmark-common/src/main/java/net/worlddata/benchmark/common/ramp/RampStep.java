package net.worlddata.benchmark.common.ramp;

public record RampStep(int index, long requestedOpsPerSecond, long issued, long pass, long unloaded, long unavailable, long failed, long dropped, long issueNanos, long wallNanos, int ticks) {

    public double achievedOpsPerSecond() {
        return wallNanos <= 0L ? 0.0 : issued * 1_000_000_000.0 / wallNanos;
    }

    public boolean keptUp() {
        return achievedOpsPerSecond() >= RampConfig.KEEP_UP_RATIO * requestedOpsPerSecond;
    }

    public double opsPerMs() {
        return issueNanos <= 0L ? 0.0 : pass * 1_000_000.0 / issueNanos;
    }

    public double nanosPerOp() {
        return issued <= 0L ? 0.0 : (double) issueNanos / issued;
    }

    public double busyPercent() {
        return wallNanos <= 0L ? 0.0 : 100.0 * issueNanos / wallNanos;
    }
}
