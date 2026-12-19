package net.worlddata.benchmark.common.efficiency;

import net.worlddata.benchmark.common.pack.Arm;

import java.util.List;

public record EfficiencyResult(
        String runId,
        EfficiencyConfig config,
        List<EfficiencyStage> stages,
        List<Arm> arms,
        StageStats[][] stats,
        String dimension,
        String coreVersion,
        int hotspotRadius,
        long ticks,
        long wallNanos,
        double msptMeanMs,
        double msptP99Ms,
        double msptMaxMs,
        long timerFloorNanos,
        boolean complete,
        String stopReason) {

    public int armIndex(Arm arm) {
        return arms.indexOf(arm);
    }

    public boolean has(Arm arm) {
        return arms.contains(arm);
    }

    public StageStats stats(int stage, Arm arm) {
        int index = armIndex(arm);
        return index < 0 ? null : stats[stage][index];
    }

    public int stageIndex(EfficiencyStage stage) {
        return stages.indexOf(stage);
    }
}
