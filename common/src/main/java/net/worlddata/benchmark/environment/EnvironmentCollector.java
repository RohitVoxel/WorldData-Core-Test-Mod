package net.worlddata.benchmark.environment;

import net.worlddata.benchmark.common.report.EnvironmentInfo;
import net.worlddata.benchmark.platform.BenchPlatform;

public final class EnvironmentCollector {

    private static final String MOD_ID = "worlddata_core_test";

    private EnvironmentCollector() {}

    public static EnvironmentInfo collect(String dimensionId, Integer renderDistance, Integer simulationDistance, Integer fpsCap) {
        BenchPlatform platform = BenchPlatform.get();
        return new EnvironmentInfo(
                null,
                platform.loaderVersionText(),
                platform.loaderApiVersionText(),
                platform.modVersion(MOD_ID).orElse(null),
                System.getProperty("java.version"),
                System.getProperty("os.name"),
                null,
                Runtime.getRuntime().maxMemory(),
                renderDistance,
                simulationDistance,
                fpsCap,
                dimensionId
        );
    }
}
