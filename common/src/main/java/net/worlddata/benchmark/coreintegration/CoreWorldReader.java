package net.worlddata.benchmark.coreintegration;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.wdc.core.api.WDC;
import net.wdc.core.api.capabilities.WDCCapability;
import net.wdc.core.api.neighborhood.WDCNeighborhood;
import net.wdc.core.api.request.BlockMatcher;
import net.wdc.core.api.request.BlockMatchers;
import net.wdc.core.api.request.BlockVisitor;
import net.wdc.core.api.request.WDCAvailability;
import net.wdc.core.api.request.WDCChunkResult;
import net.wdc.core.api.request.WDCColumn;
import net.wdc.core.api.request.WDCHeightKind;
import net.wdc.core.api.request.WDCHeightmap;
import net.wdc.core.api.request.WDCLightResult;
import net.wdc.core.api.request.WDCProbe;
import net.wdc.core.api.request.WDCStateTag;
import net.wdc.core.api.request.WDCWaterInfo;
import net.wdc.core.api.snapshot.WDCChunkSnapshot;
import net.wdc.core.api.snapshot.WDCRegionSnapshot;
import net.wdc.core.api.spatial.WDCGridCell;
import net.wdc.core.api.spatial.WDCGridSample;
import net.worlddata.benchmark.common.pack.AllocationMeter;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.CallKind;
import net.worlddata.benchmark.common.pack.CallRecorder;
import net.worlddata.benchmark.common.pack.HeightConvention;
import net.worlddata.benchmark.common.pack.LookupSet;
import net.worlddata.benchmark.common.pack.Outcome;
import net.worlddata.benchmark.common.pack.ReadAction;
import net.worlddata.benchmark.common.pack.WorldReader;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

public final class CoreWorldReader implements WorldReader {

    private static final int BATCH = LookupSet.BATCH_SIZE;
    private static final int[] SPARSE_MATCHERS = {2, 3, 4, 5};
    private static final WDCCapability[] REQUIRED = {
            WDCCapability.CHUNK_REQUESTS, WDCCapability.BLOCK_MATCHER, WDCCapability.LIVE_READS, WDCCapability.VERSIONS,
            WDCCapability.SNAPSHOTS, WDCCapability.NEIGHBORHOOD, WDCCapability.HEIGHT_KINDS, WDCCapability.LIGHT_QUERY, WDCCapability.SPATIAL_QUERIES
    };

    private static final class CountingVisitor implements BlockVisitor {
        long sum;
        int visited;

        @Override
        public boolean visit(int x, int y, int z, int stateId, String blockId) {
            visited++;
            sum += stateId + x + y + z;
            return true;
        }
    }

    private final String dimension;
    private final Supplier<ServerLevel> levelSupplier;
    private final CallRecorder recorder;
    private final BlockMatcher[] matchers = new BlockMatcher[LookupSet.MATCHERS.length];
    private final WDCStateTag[] stateTags = new WDCStateTag[LookupSet.STATE_TAGS.length];
    private final WDCHeightKind[] heightKinds = WDCHeightKind.values();
    private final int[][] knownStateIds = new int[LookupSet.BLOCKS.length][];
    private final int[] xs = new int[BATCH];
    private final int[] ys = new int[BATCH];
    private final int[] zs = new int[BATCH];
    private final int[] ids = new int[BATCH];
    private final BlockEntity[] adjacent = new BlockEntity[6];
    private final WDCProbe probe = new WDCProbe();
    private final CountingVisitor visitor = new CountingVisitor();
    private final Map<Long, long[]> knownVersions = new HashMap<>();
    private int changedCount;
    private int knownStateCount = -1;
    private long digest;
    private RuntimeException lastFailure;

    public CoreWorldReader(String dimension, Supplier<ServerLevel> levelSupplier, CallRecorder recorder) {
        this.dimension = dimension;
        this.levelSupplier = levelSupplier;
        this.recorder = recorder;
        matchers[0] = BlockMatchers.SOLID;
        matchers[1] = BlockMatchers.AIR;
        matchers[2] = BlockMatchers.FOLIAGE;
        matchers[3] = BlockMatchers.LOGS;
        matchers[4] = BlockMatchers.WATER;
        matchers[5] = BlockMatcher.ofTag("minecraft:leaves");
        matchers[6] = BlockMatcher.ofBlock("minecraft:stone");
        matchers[7] = BlockMatchers.FLUID;
        for (int i = 0; i < stateTags.length; i++) stateTags[i] = WDCStateTag.valueOf(LookupSet.STATE_TAGS[i]);
    }

    public static String missingCapabilities() {
        StringBuilder missing = new StringBuilder();
        for (WDCCapability capability : REQUIRED) {
            boolean supported;
            try {
                supported = WDC.capabilities().supports(capability);
            } catch (RuntimeException e) {
                supported = false;
            }
            if (!supported) {
                if (missing.length() > 0) missing.append(", ");
                missing.append(capability.name());
            }
        }
        return missing.toString();
    }

    public static boolean ready() {
        return missingCapabilities().isEmpty();
    }

    @Override
    public Arm arm() {
        return Arm.CORE;
    }

    @Override
    public String dimension() {
        return dimension;
    }

    @Override
    public long lastDigest() {
        return digest;
    }

    public RuntimeException lastFailure() {
        return lastFailure;
    }

    @Override
    public Outcome read(ReadAction action, int x, int y, int z, int extra) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return Outcome.UNAVAILABLE;
        try {
            return readChecked(level, action, x, y, z, extra);
        } catch (RuntimeException failure) {
            lastFailure = failure;
            recorder.record(action.core(), 0L, Outcome.FAIL);
            return Outcome.FAIL;
        }
    }

    private Outcome readChecked(ServerLevel level, ReadAction action, int x, int y, int z, int extra) {
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        if (action == ReadAction.AVAILABILITY) {
            long t = System.nanoTime();
            WDCAvailability availability = WDC.requests().availability(dimension, chunkX, chunkZ);
            Outcome outcome = availability == WDCAvailability.LIVE ? Outcome.PASS : Outcome.UNLOADED;
            recorder.record(CallKind.C_AVAILABILITY, System.nanoTime() - t, outcome);
            digest = availability.ordinal();
            return outcome;
        }
        if (action == ReadAction.PEEK) {
            long t = System.nanoTime();
            WDCChunkResult peeked = WDC.requests().peek(dimension, chunkX, chunkZ);
            Outcome outcome = peeked.isUsable() ? Outcome.PASS : Outcome.UNLOADED;
            recorder.record(CallKind.C_PEEK, System.nanoTime() - t, outcome);
            digest = peeked.isUsable() ? peeked.version() : -1L;
            return outcome;
        }
        if (action.registryOnly()) return readRegistry(action, extra);
        long gate = System.nanoTime();
        WDCChunkResult r = WDC.requests().chunk(dimension, chunkX, chunkZ);
        Outcome gateOutcome = r.isUsable() ? Outcome.PASS : Outcome.UNLOADED;
        recorder.record(CallKind.C_CHUNK_QUERY, System.nanoTime() - gate, gateOutcome);
        if (gateOutcome != Outcome.PASS) return gateOutcome;
        return switch (action.family()) {
            case POINT -> readPoint(r, action, x, y, z);
            case BLOCKS -> readBlocks(level, action, x, y, z, extra);
            case FILTER -> readFilter(r, action, x, y, z, extra);
            case LOOKUP -> readLookupChunk(r, action, x, y, z, extra);
            case HEIGHTS -> readHeights(r, action, x, z, extra);
            case LIGHT -> readLight(x, y, z);
            case SNAPSHOT -> readSnapshot(level, action, x, y, z);
            case NEIGHBORHOOD -> readNeighborhood(level, action, x, y, z, extra);
            default -> Outcome.FAIL;
        };
    }

    private Outcome readPoint(WDCChunkResult r, ReadAction action, int x, int y, int z) {
        long t = System.nanoTime();
        switch (action) {
            case STATE_ID -> digest = r.stateIdAt(x, y, z);
            case BLOCK_AT -> digest = r.blockAt(x, y, z).stateId();
            case MATERIAL_AT -> digest = r.materialAt(x, y, z).ordinal();
            case WATER_AT -> {
                WDCWaterInfo water = r.waterAt(x, y, z);
                digest = water.isWater() ? (water.isSource() ? 3L : 1L) : 0L;
            }
            case IS_PRESENT -> digest = r.isPresent(x, y, z) ? 1L : 0L;
            case IS_SUBMERGED -> digest = r.isSubmerged(x, y, z) ? 1L : 0L;
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.core(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome readBlocks(ServerLevel level, ReadAction action, int x, int y, int z, int extra) {
        Outcome outcome = Outcome.PASS;
        long t;
        switch (action) {
            case LEVEL_STATE_ID -> {
                t = System.nanoTime();
                digest = WDC.blocks().stateIdAt(level, x, y, z);
            }
            case BATCH_STATE_IDS -> {
                int baseX = x & ~15;
                int baseZ = z & ~15;
                for (int i = 0; i < BATCH; i++) {
                    xs[i] = baseX + ((x + i * 5) & 15);
                    ys[i] = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, y + (i & 3) - 1));
                    zs[i] = baseZ + ((z + i * 7) & 15);
                }
                t = System.nanoTime();
                int count = WDC.blocks().batchStateIds(level, xs, ys, zs, ids);
                long sum = 0L;
                for (int i = 0; i < count; i++) sum += ids[i];
                digest = sum;
            }
            case NEIGHBOR_MASK -> {
                t = System.nanoTime();
                digest = WDC.blocks().neighborMaskAt(level, x, y, z, matchers[LookupSet.matcher(extra)]);
            }
            case PROBE_BLOCK -> {
                probe.reset();
                t = System.nanoTime();
                boolean loaded = WDC.blocks().probeBlockAt(level, x, y, z, probe);
                if (!loaded) outcome = Outcome.UNLOADED;
                digest = ((long) probe.stateId << 24) ^ ((long) probe.skyLight << 16) ^ ((long) probe.blockLight << 8) ^ probe.blockId.length() ^ probe.biomeId.length()
                        ^ (probe.fluidAmount > 0 ? 7L : 0L) ^ (probe.hasBlockEntity ? 1L : 0L) ^ (probe.opaque ? 2L : 0L) ^ (probe.emissive ? 4L : 0L) ^ (probe.redstoneSource ? 8L : 0L);
            }
            case ADJACENT_BLOCK_ENTITIES -> {
                t = System.nanoTime();
                digest = WDC.blocks().adjacentBlockEntities(level, x, y, z, adjacent);
                Arrays.fill(adjacent, null);
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.core(), System.nanoTime() - t, outcome);
        return outcome;
    }

    private Outcome readFilter(WDCChunkResult r, ReadAction action, int x, int y, int z, int extra) {
        int index = LookupSet.matcher(extra);
        if (action == ReadAction.FIND_BLOCKS || action == ReadAction.VISIT_BLOCKS) index = SPARSE_MATCHERS[Math.floorMod(index, SPARSE_MATCHERS.length)];
        BlockMatcher matcher = matchers[index];
        long t = System.nanoTime();
        switch (action) {
            case MATCHES_AT -> digest = r.matchesAt(x, y, z, matcher) ? 1L : 0L;
            case HAS_BLOCK -> digest = r.hasBlock(matcher) ? 1L : 0L;
            case COUNT_BLOCKS -> digest = r.countBlocks(matcher);
            case FIND_BLOCKS -> digest = r.findBlocks(matcher).size();
            case VISIT_BLOCKS -> {
                visitor.sum = 0L;
                visitor.visited = 0;
                r.visitBlocks(matcher, visitor);
                digest = visitor.sum + visitor.visited;
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.core(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome readLookupChunk(WDCChunkResult r, ReadAction action, int x, int y, int z, int extra) {
        String tag = LookupSet.TAGS[LookupSet.tag(extra)];
        String name = LookupSet.BLOCKS[LookupSet.block(extra)];
        int[] stateIds = null;
        if (action == ReadAction.FIND_BY_STATE_ID || action == ReadAction.COUNT_BY_STATE_ID || action == ReadAction.HAS_BY_STATE_ID) {
            stateIds = stateIdsFor(extra);
            if (stateIds == null) return Outcome.UNAVAILABLE;
        }
        long t = System.nanoTime();
        Outcome outcome = Outcome.PASS;
        switch (action) {
            case FIND_BY_TAG -> digest = r.findBlocksByTag(tag).size();
            case FIND_BY_NAME -> digest = r.findBlocksByName(name).size();
            case FIND_BY_STATE_ID -> digest = r.findBlocksByStateId(stateIds).size();
            case COUNT_BY_TAG -> digest = r.countBlocksByTag(tag);
            case COUNT_BY_NAME -> digest = r.countBlocksByName(name);
            case COUNT_BY_STATE_ID -> digest = r.countBlocksByStateId(stateIds);
            case HAS_BY_TAG -> digest = r.hasBlockByTag(tag) ? 1L : 0L;
            case HAS_BY_NAME -> digest = r.hasBlockByName(name) ? 1L : 0L;
            case HAS_BY_STATE_ID -> digest = r.hasBlockByStateId(stateIds) ? 1L : 0L;
            case HAS_TAG_AT -> digest = r.hasTagAt(x, y, z, stateTags[LookupSet.stateTag(extra)]) ? 1L : 0L;
            default -> outcome = Outcome.FAIL;
        }
        recorder.record(action.core(), System.nanoTime() - t, outcome);
        return outcome;
    }

    private Outcome readRegistry(ReadAction action, int extra) {
        String name = LookupSet.BLOCKS[LookupSet.block(extra)];
        String tag = LookupSet.TAGS[LookupSet.tag(extra)];
        int stateId = 0;
        if (action == ReadAction.BLOCK_ID_OF || action == ReadAction.STATE_INFO || action == ReadAction.STATE_HAS_TAG) {
            int[] stateIds = stateIdsFor(extra);
            if (stateIds == null) return Outcome.UNAVAILABLE;
            stateId = stateIds[0];
        }
        long t = System.nanoTime();
        Outcome outcome = Outcome.PASS;
        switch (action) {
            case MATCHER_OF_TAG -> digest = BlockMatcher.ofTag(tag).isNone() ? 0L : 1L;
            case MATCHER_OF_BLOCK -> digest = BlockMatcher.ofBlock(name).isNone() ? 0L : 1L;
            case STATE_ID_OF -> digest = WDC.blocks().stateIdOf(name);
            case STATE_IDS_OF_BLOCK -> digest = WDC.blocks().stateIdsOfBlock(name).length;
            case STATE_IDS_OF_TAG -> digest = WDC.blocks().stateIdsOfTag(tag).length;
            case BLOCK_ID_OF -> digest = WDC.blocks().blockIdOf(stateId).length();
            case STATE_INFO -> digest = WDC.blocks().info(stateId).stateId();
            case STATE_HAS_TAG -> digest = WDC.blocks().hasTag(stateId, stateTags[LookupSet.stateTag(extra)]) ? 1L : 0L;
            default -> outcome = Outcome.FAIL;
        }
        recorder.record(action.core(), System.nanoTime() - t, outcome);
        return outcome;
    }

    private int[] stateIdsFor(int extra) {
        int count = WDC.blocks().stateCount();
        if (count != knownStateCount) {
            for (int i = 0; i < knownStateIds.length; i++) knownStateIds[i] = WDC.blocks().stateIdsOfBlock(LookupSet.BLOCKS[i]);
            knownStateCount = count;
        }
        int start = LookupSet.block(extra);
        for (int k = 0; k < knownStateIds.length; k++) {
            int[] found = knownStateIds[(start + k) % knownStateIds.length];
            if (found != null && found.length > 0) return found;
        }
        return null;
    }

    private Outcome readHeights(WDCChunkResult r, ReadAction action, int x, int z, int extra) {
        int localX = x & 15;
        int localZ = z & 15;
        long t = System.nanoTime();
        switch (action) {
            case HEIGHT_TOP_Y -> {
                WDCHeightmap map = r.heightmap();
                if (map == null) return unavailable(action);
                digest = map.topY(localX, localZ, heightKinds[LookupSet.heightKind(extra)]);
            }
            case COLUMN_READ -> {
                WDCColumn column = r.column();
                if (column == null) return unavailable(action);
                digest = ((long) column.topSolidY(localX, localZ) << 24) ^ ((long) column.topWaterY(localX, localZ) << 8) ^ (column.isWaterColumn(localX, localZ) ? 1L : 0L)
                        ^ column.surfaceMaterial(localX, localZ).ordinal();
            }
            case SAMPLE_GRID -> {
                int minX = ((x >> 4) - 1) << 4;
                int minZ = ((z >> 4) - 1) << 4;
                int span = LookupSet.GRID_CELLS * LookupSet.GRID_CELL_SIZE;
                WDCGridSample sample = WDC.spatial().sampleGrid(dimension, minX, minZ, minX + span - 1, minZ + span - 1, LookupSet.GRID_CELL_SIZE);
                if (sample.coverage().usable() == 0) {
                    recorder.record(action.core(), System.nanoTime() - t, Outcome.UNLOADED);
                    return Outcome.UNLOADED;
                }
                long sum = 0L;
                for (WDCGridCell cell : sample.cells()) sum += cell.sampledColumns() + cell.solidColumns() + (long) cell.averageSolidY() + cell.maxSolidY();
                digest = sum;
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.core(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome unavailable(ReadAction action) {
        recorder.record(action.core(), 0L, Outcome.UNAVAILABLE);
        return Outcome.UNAVAILABLE;
    }

    private Outcome readLight(int x, int y, int z) {
        long t = System.nanoTime();
        WDCLightResult result = WDC.light().read(dimension, x, y, z);
        Outcome outcome = switch (result.status()) {
            case PRESENT -> Outcome.PASS;
            case UNLOADED -> Outcome.UNLOADED;
            default -> Outcome.UNAVAILABLE;
        };
        recorder.record(CallKind.C_LIGHT_READ, System.nanoTime() - t, outcome);
        digest = result.isPresent() ? result.info().combinedLight() : -1L;
        return outcome;
    }

    private Outcome readSnapshot(ServerLevel level, ReadAction action, int x, int y, int z) {
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        long t = System.nanoTime();
        Outcome outcome = Outcome.PASS;
        switch (action) {
            case SNAPSHOT_CHUNK -> {
                WDCChunkSnapshot snapshot = WDC.snapshot(level, chunkX, chunkZ);
                if (snapshot == null) outcome = Outcome.UNLOADED;
                else digest = snapshot.version() ^ ((long) snapshot.sectionCount() << 40);
            }
            case SNAPSHOT_REGION -> {
                WDCRegionSnapshot region = WDC.regionSnapshot(level, chunkX, chunkZ, LookupSet.REGION_RADIUS);
                digest = region.loadedCount();
                if (region.loadedCount() == 0) outcome = Outcome.UNLOADED;
            }
            case SNAPSHOT_STATE_ID -> {
                WDCChunkSnapshot snapshot = WDC.snapshot(level, chunkX, chunkZ);
                if (snapshot == null) outcome = Outcome.UNLOADED;
                else digest = snapshot.stateIdAt(x, y, z);
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.core(), System.nanoTime() - t, outcome);
        return outcome;
    }

    private Outcome readNeighborhood(ServerLevel level, ReadAction action, int x, int y, int z, int extra) {
        int centerX = x >> 4;
        int centerZ = z >> 4;
        int dx = LookupSet.borderOffset(extra, 0);
        int dz = LookupSet.borderOffset(extra, 2);
        long t = System.nanoTime();
        WDCNeighborhood neighborhood = WDC.neighborhood(level, centerX, centerZ);
        switch (action) {
            case NEIGHBORHOOD_STATE_ID -> digest = neighborhood.stateIdAt(((centerX + dx) << 4) + (x & 15), y, ((centerZ + dz) << 4) + (z & 15));
            case NEIGHBORHOOD_TOP_Y -> digest = neighborhood.topY(((centerX + dx) << 4) + (x & 15), ((centerZ + dz) << 4) + (z & 15), heightKinds[LookupSet.heightKind(extra)]);
            case NEIGHBORHOOD_LOADED -> digest = neighborhood.loadedCount();
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.core(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    @Override
    public String blockIdAt(int x, int y, int z) {
        WDCChunkResult r = WDC.requests().chunk(dimension, x >> 4, z >> 4);
        if (!r.isUsable()) return "";
        return WDC.blocks().blockIdOf(r.stateIdAt(x, y, z));
    }

    @Override
    public int heightAt(int x, int z) {
        ServerLevel level = levelSupplier.get();
        WDCChunkResult r = WDC.requests().chunk(dimension, x >> 4, z >> 4);
        if (level == null || !r.isUsable()) return Integer.MIN_VALUE;
        WDCHeightmap map = r.heightmap();
        if (map == null) return Integer.MIN_VALUE;
        int top = map.topY(x & 15, z & 15, WDCHeightKind.MOTION_BLOCKING);
        return HeightConvention.fromCore(top, WDCHeightmap.UNKNOWN, level.getMinBuildHeight());
    }

    @Override
    public String snapshotBlockIdAt(int x, int y, int z) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return "";
        WDCChunkSnapshot snapshot = WDC.snapshot(level, x >> 4, z >> 4);
        return snapshot == null ? "" : WDC.blocks().blockIdOf(snapshot.stateIdAt(x, y, z));
    }

    @Override
    public String neighborhoodBlockIdAt(int x, int y, int z) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return "";
        int stateId = WDC.neighborhood(level, x >> 4, z >> 4).stateIdAt(x, y, z);
        return stateId == WDCNeighborhood.NULL_STATE ? "" : WDC.blocks().blockIdOf(stateId);
    }

    @Override
    public long regionToken(int chunkX, int chunkZ, int minY, int maxY) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return -1L;
        if (WDC.versions().chunkVersion(level, chunkX, chunkZ) < 0L) {
            recorder.record(CallKind.C_REGION_HASH, 0L, Outcome.UNLOADED);
            return -1L;
        }
        long t = System.nanoTime();
        long hash = WDC.versions().regionHash(level, chunkX << 4, minY, chunkZ << 4, (chunkX << 4) + 15, maxY, (chunkZ << 4) + 15);
        recorder.record(CallKind.C_REGION_HASH, System.nanoTime() - t, Outcome.PASS);
        return hash & Long.MAX_VALUE;
    }

    @Override
    public long chunkVersion(int chunkX, int chunkZ, int minY, int maxY) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return -1L;
        long t = System.nanoTime();
        long version = WDC.versions().chunkVersion(level, chunkX, chunkZ);
        recorder.record(CallKind.C_CHUNK_VERSION, System.nanoTime() - t, version < 0L ? Outcome.UNLOADED : Outcome.PASS);
        return version;
    }

    @Override
    public int changedChunks(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, int minY, int maxY) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return 0;
        int width = maxChunkX - minChunkX + 1;
        long key = ((long) minChunkX << 32) ^ (minChunkZ & 0xFFFFFFFFL);
        long[] known = knownVersions.computeIfAbsent(key, k -> {
            long[] fresh = new long[width * (maxChunkZ - minChunkZ + 1)];
            Arrays.fill(fresh, Long.MIN_VALUE);
            return fresh;
        });
        changedCount = 0;
        long t = System.nanoTime();
        int changed = WDC.versions().collectChangedInBox(level, minChunkX, minChunkZ, maxChunkX, maxChunkZ, known, index -> changedCount++);
        recorder.record(CallKind.C_COLLECT_CHANGED, System.nanoTime() - t, Outcome.PASS);
        return changed;
    }

    @Override
    public double visitAllocationBytesPerCall(int chunkX, int chunkZ, int calls) {
        WDCChunkResult r = WDC.requests().chunk(dimension, chunkX, chunkZ);
        if (!r.isUsable()) return -1.0;
        BlockMatcher matcher = matchers[3];
        return AllocationMeter.bytesPerCall(calls, () -> {
            for (int i = 0; i < calls; i++) {
                visitor.sum = 0L;
                r.visitBlocks(matcher, visitor);
            }
        });
    }

    @Override
    public Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("reader", "WorldData Core live API");
        info.put("dimension", dimension);
        info.put("capabilities", WDC.capabilities().all().toString());
        info.put("threading", "owning thread only, no worker threads");
        return info;
    }
}
