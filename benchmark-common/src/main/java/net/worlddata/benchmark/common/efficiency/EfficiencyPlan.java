package net.worlddata.benchmark.common.efficiency;

import net.worlddata.benchmark.common.pack.ReadAction;

import java.util.ArrayList;
import java.util.List;

public final class EfficiencyPlan {

    private EfficiencyPlan() {}

    public static List<EfficiencyStage> stages(EfficiencyScope scope) {
        List<EfficiencyStage> stages = new ArrayList<>();
        if (scope.includesMix()) stages.add(EfficiencyStage.mix());
        for (ReadAction action : ReadAction.values()) if (scope.includes(action)) stages.add(EfficiencyStage.of(action));
        return List.copyOf(stages);
    }

    public static long windowsTotal(EfficiencyConfig config, List<EfficiencyStage> stages) {
        long total = 0L;
        for (EfficiencyStage stage : stages) total += EfficiencyConfig.WARMUP_WINDOWS + config.windowsFor(stage);
        return total;
    }

    public static long ticksNeeded(EfficiencyConfig config, int armCount) {
        return windowsTotal(config, stages(config.scope())) * armCount;
    }
}
