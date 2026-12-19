package net.worlddata.benchmark.common.ramp;

import net.worlddata.benchmark.common.pack.Arm;

import java.util.List;

public record ArmRamp(Arm arm, List<RampStep> steps, String endReason, boolean saturated) {

    public RampStep best() {
        RampStep best = null;
        for (RampStep step : steps) {
            if (!step.keptUp()) continue;
            if (best == null || step.achievedOpsPerSecond() > best.achievedOpsPerSecond()) best = step;
        }
        return best;
    }

    public RampStep peak() {
        RampStep peak = null;
        for (RampStep step : steps) {
            if (peak == null || step.achievedOpsPerSecond() > peak.achievedOpsPerSecond()) peak = step;
        }
        return peak;
    }

    public double maxSustainedOpsPerSecond() {
        RampStep best = best();
        return best == null ? 0.0 : best.achievedOpsPerSecond();
    }

    public double peakOpsPerSecond() {
        RampStep peak = peak();
        return peak == null ? 0.0 : peak.achievedOpsPerSecond();
    }

    public long issued() {
        long sum = 0L;
        for (RampStep step : steps) sum += step.issued();
        return sum;
    }

    public long pass() {
        long sum = 0L;
        for (RampStep step : steps) sum += step.pass();
        return sum;
    }

    public long unloaded() {
        long sum = 0L;
        for (RampStep step : steps) sum += step.unloaded();
        return sum;
    }

    public long unavailable() {
        long sum = 0L;
        for (RampStep step : steps) sum += step.unavailable();
        return sum;
    }

    public long failed() {
        long sum = 0L;
        for (RampStep step : steps) sum += step.failed();
        return sum;
    }

    public long dropped() {
        long sum = 0L;
        for (RampStep step : steps) sum += step.dropped();
        return sum;
    }

    public long wallNanos() {
        long sum = 0L;
        for (RampStep step : steps) sum += step.wallNanos();
        return sum;
    }
}
