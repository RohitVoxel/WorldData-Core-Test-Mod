package net.worlddata.benchmark.common.pack;

import net.worlddata.benchmark.common.report.EnvironmentInfo;

import java.nio.file.Path;

public record PackSetup(
        long totalOps,
        long seed,
        String runId,
        String dimension,
        int baseChunkX,
        int baseChunkZ,
        int hotspotRadius,
        WorldReader primary,
        WorldReader baseline,
        WorldWriter writer,
        CallRecorder recorder,
        Path sinkFile,
        EnvironmentInfo environment,
        String side,
        long tickBudgetNanos,
        long opsPerSecond,
        int minBuildHeight,
        int maxBuildHeight,
        int thrashWorkers,
        ArmChoice armRequested,
        boolean coreInstalled,
        String coreVersion
) {

    public PackSetup {
        if (armRequested == null) armRequested = ArmChoice.AUTO;
        if (coreVersion == null) coreVersion = "";
        if (thrashWorkers < PackConfig.THRASH_WORKERS_MIN || thrashWorkers > PackConfig.THRASH_WORKERS_MAX) {
            throw new IllegalArgumentException("thrash workers must be between " + PackConfig.THRASH_WORKERS_MIN + " and " + PackConfig.THRASH_WORKERS_MAX + ", got " + thrashWorkers);
        }
        if (hotspotRadius < 0) hotspotRadius = 0;
    }

    public YRange yRange() {
        return YRange.of(minBuildHeight, maxBuildHeight);
    }
}
