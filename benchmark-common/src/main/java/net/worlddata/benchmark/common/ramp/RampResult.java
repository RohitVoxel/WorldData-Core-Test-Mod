package net.worlddata.benchmark.common.ramp;

import net.worlddata.benchmark.common.pack.Arm;

import java.util.List;

public record RampResult(String runId, RampConfig config, String dimension, String coreVersion, int hotspotRadius, List<ArmRamp> arms, long wallNanos, boolean complete, String stopReason) {

    public ArmRamp arm(Arm arm) {
        for (ArmRamp ramp : arms) if (ramp.arm() == arm) return ramp;
        return null;
    }

    public boolean has(Arm arm) {
        return arm(arm) != null;
    }
}
