package net.worlddata.benchmark.common.apispeed;

import net.worlddata.benchmark.common.efficiency.EfficiencySource;

public record ApiSpeedConfig(String what, EfficiencySource source, int millisPerApi) {

    public static final int MILLIS_DEFAULT = 50;
    public static final int MILLIS_MIN = 5;
    public static final int MILLIS_MAX = 1000;
    public static final long TICK_BUDGET_NANOS = 10_000_000L;

    public ApiSpeedConfig {
        if (what == null || what.isBlank()) what = ApiCatalog.ALL;
        if (source == null) source = EfficiencySource.BOTH;
        if (millisPerApi < MILLIS_MIN || millisPerApi > MILLIS_MAX) {
            throw new IllegalArgumentException("ms must be " + MILLIS_MIN + " to " + MILLIS_MAX + ", got " + millisPerApi);
        }
    }

    public long nanosPerApi() {
        return millisPerApi * 1_000_000L;
    }
}
