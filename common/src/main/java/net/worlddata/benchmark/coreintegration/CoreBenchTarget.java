package net.worlddata.benchmark.coreintegration;

import net.wdc.core.api.WDC;
import net.wdc.core.api.request.BlockMatcher;
import net.wdc.core.api.request.WDCChunkResult;
import net.wdc.core.api.request.WDCWaterInfo;
import net.worlddata.benchmark.common.bench.BenchApi;
import net.worlddata.benchmark.common.bench.BenchMode;
import net.worlddata.benchmark.common.bench.BenchPositions;
import net.worlddata.benchmark.common.bench.BenchTarget;
import net.worlddata.benchmark.common.bench.ChunkProbe;

public final class CoreBenchTarget implements BenchTarget {

    public static final String LABEL = "WorldData Core";
    public static final String FILTER_BLOCK = "minecraft:stone";

    private final String dimension;
    private final BenchPositions positions;
    private final boolean lookupEveryCall;
    private final WDCChunkResult[] handles;
    private final BlockMatcher matcher = BlockMatcher.ofBlock(FILTER_BLOCK);

    private CoreBenchTarget(String dimension, BenchPositions positions, boolean lookupEveryCall, WDCChunkResult[] handles) {
        this.dimension = dimension;
        this.positions = positions;
        this.lookupEveryCall = lookupEveryCall;
        this.handles = handles;
    }

    public static ChunkProbe probe(String dimension) {
        return (chunkX, chunkZ) -> {
            WDCChunkResult result = WDC.requests().chunk(dimension, chunkX, chunkZ);
            if (result.isUsable()) return null;
            return "chunk " + chunkX + "," + chunkZ + " is not live in WorldData Core (" + result.freshness() + ", " + result.acquisitionStatus() + ")";
        };
    }

    public static CoreBenchTarget create(String dimension, BenchPositions positions, BenchMode mode) {
        WDCChunkResult[] handles = new WDCChunkResult[positions.slots()];
        int[] chunkXs = positions.chunkXs();
        int[] chunkZs = positions.chunkZs();
        for (int i = 0; i < chunkXs.length; i++) {
            WDCChunkResult result = WDC.requests().chunk(dimension, chunkXs[i], chunkZs[i]);
            if (!result.isUsable()) {
                throw new IllegalStateException("chunk " + chunkXs[i] + "," + chunkZs[i] + " is not live in WorldData Core before the run (" + result.freshness() + ")");
            }
            handles[positions.slot(chunkXs[i] << 4, chunkZs[i] << 4)] = result;
        }
        return new CoreBenchTarget(dimension, positions, mode.lookupEveryCall(), handles);
    }

    @Override
    public String label() {
        return LABEL;
    }

    @Override
    public String timed(BenchApi api, BenchMode mode) {
        String read = api.scan()
                ? api.commandName() + "(BlockMatcher.ofBlock(" + FILTER_BLOCK + ")) over one whole chunk"
                : api == BenchApi.MATCHES_AT ? "matchesAt(x, y, z, BlockMatcher.ofBlock(" + FILTER_BLOCK + "))" : api.commandName() + "(x, y, z)";
        if (mode.lookupEveryCall()) {
            return "WDC.requests().chunk(dimension, chunkX, chunkZ) plus " + read + " on every call";
        }
        return read + " on a chunk result resolved before the timed loop; picking that result by position is timed, the chunk lookup is not";
    }

    @Override
    public long call(BenchApi api, int index) {
        int p = index & positions.mask();
        int x = positions.x(p);
        int y = positions.y(p);
        int z = positions.z(p);
        WDCChunkResult result = lookupEveryCall
                ? WDC.requests().chunk(dimension, x >> 4, z >> 4)
                : handles[positions.slot(x, z)];
        return switch (api) {
            case STATE_ID_AT -> result.stateIdAt(x, y, z);
            case BLOCK_AT -> result.blockAt(x, y, z).stateId();
            case MATERIAL_AT -> result.materialAt(x, y, z).ordinal();
            case WATER_AT -> {
                WDCWaterInfo water = result.waterAt(x, y, z);
                yield water.isWater() ? (water.isSource() ? 3L : 1L) : 0L;
            }
            case IS_PRESENT -> result.isPresent(x, y, z) ? 1L : 0L;
            case MATCHES_AT -> result.matchesAt(x, y, z, matcher) ? 1L : 0L;
            case HAS_BLOCK -> result.hasBlock(matcher) ? 1L : 0L;
            case COUNT_BLOCKS -> result.countBlocks(matcher);
        };
    }
}
