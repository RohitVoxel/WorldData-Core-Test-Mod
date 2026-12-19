package net.worlddata.benchmark.common.apispeed;

public record ApiRow(String group, String name, ApiSide core, ApiSide minecraft) {

    public boolean comparable() {
        return core != null && minecraft != null && core.ok() && minecraft.ok();
    }

    public double coreSpeedRatio() {
        return comparable() ? core.opsPerSecond() / minecraft.opsPerSecond() : 0.0;
    }
}
