package net.worlddata.benchmark.common.pack;

public record ArmRun(Arm arm, String runId, long totalOps, long seed, long completedOps, long finishMillis, boolean stoppedEarly, String finishedAt, long opsPerSecond, boolean coreInstalled) {

    public boolean usable() {
        return !stoppedEarly && finishMillis > 0L && completedOps >= totalOps;
    }

    public boolean minecraftWithCoreInstalled() {
        return arm == Arm.VANILLA && coreInstalled;
    }
}
