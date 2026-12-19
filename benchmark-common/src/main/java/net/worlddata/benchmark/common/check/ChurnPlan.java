package net.worlddata.benchmark.common.check;

import net.worlddata.benchmark.common.pack.BlockCode;
import net.worlddata.benchmark.common.pack.PackConfig;
import net.worlddata.benchmark.common.pack.SeedMix;

public final class ChurnPlan {

    public static final BlockCode[] CODES = {BlockCode.AIR, BlockCode.STONE, BlockCode.GLASS, BlockCode.LAMP_ON, BlockCode.LAMP_OFF};
    public static final int MAX_WRITES_PER_TICK = 512;

    public record Write(int localX, int yOffset, int localZ, BlockCode code) {}

    private ChurnPlan() {}

    public static Write at(long seed, long tick, int index) {
        long h = SeedMix.at(seed ^ (tick * 0x9E3779B97F4A7C15L), index);
        return new Write(SeedMix.bounded(h, 5, 16), SeedMix.bounded(h, 21, PackConfig.ARENA_LAYERS), SeedMix.bounded(h, 13, 16), CODES[SeedMix.bounded(h, 29, CODES.length)]);
    }

    public static int chunkIndex(long seed, long tick, int index, int chunkCount) {
        if (chunkCount <= 1) return 0;
        return SeedMix.bounded(SeedMix.at(seed + 17L, tick * 4_099L + index), 9, chunkCount);
    }
}
