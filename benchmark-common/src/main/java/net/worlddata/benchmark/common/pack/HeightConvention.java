package net.worlddata.benchmark.common.pack;

public final class HeightConvention {

    private HeightConvention() {}

    public static int fromCore(int coreTopY, int coreUnknown, int minBuildHeight) {
        return coreTopY == coreUnknown ? minBuildHeight - 1 : coreTopY;
    }
}
