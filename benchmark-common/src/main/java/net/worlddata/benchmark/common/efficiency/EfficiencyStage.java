package net.worlddata.benchmark.common.efficiency;

import net.worlddata.benchmark.common.pack.Family;
import net.worlddata.benchmark.common.pack.ReadAction;

public record EfficiencyStage(String label, ReadAction action, Family family) {

    public static final String MIX_LABEL = "Mixed workload";

    public static EfficiencyStage mix() {
        return new EfficiencyStage(MIX_LABEL, null, null);
    }

    public static EfficiencyStage of(ReadAction action) {
        return new EfficiencyStage(action.name(), action, action.family());
    }

    public boolean isMix() {
        return action == null;
    }
}
