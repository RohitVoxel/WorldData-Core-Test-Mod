package net.worlddata.benchmark.reader;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.worlddata.benchmark.common.pack.AllocationMeter;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.CallKind;
import net.worlddata.benchmark.common.pack.CallRecorder;
import net.worlddata.benchmark.common.pack.LookupSet;
import net.worlddata.benchmark.common.pack.Outcome;
import net.worlddata.benchmark.common.pack.PackConfig;
import net.worlddata.benchmark.common.pack.ReadAction;
import net.worlddata.benchmark.common.pack.WorldReader;

import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class VanillaWorldReader implements WorldReader {

    private interface StatePredicate {
        boolean test(BlockState state);
    }

    private static final int FIND_LIMIT = 256;
    private static final int BATCH = LookupSet.BATCH_SIZE;
    private static final int[] SPARSE_MATCHERS = {2, 3, 4, 5};
    private static final Heightmap.Types[] HEIGHT_TYPES = {
            Heightmap.Types.WORLD_SURFACE,
            Heightmap.Types.OCEAN_FLOOR,
            Heightmap.Types.MOTION_BLOCKING,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES
    };
    private static final Direction6[] DIRECTIONS = Direction6.values();

    private enum Direction6 {
        DOWN(0, -1, 0), UP(0, 1, 0), NORTH(0, 0, -1), SOUTH(0, 0, 1), WEST(-1, 0, 0), EAST(1, 0, 0);

        final int dx;
        final int dy;
        final int dz;

        Direction6(int dx, int dy, int dz) {
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
        }
    }

    private final Supplier<ServerLevel> levelSupplier;
    private final CallRecorder recorder;
    private final String dimension;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final int[] found = new int[FIND_LIMIT];
    private final StatePredicate[] matchers = new StatePredicate[LookupSet.MATCHERS.length];
    private final StatePredicate[] tagPredicates = new StatePredicate[LookupSet.TAGS.length];
    private final StatePredicate[] namePredicates = new StatePredicate[LookupSet.BLOCKS.length];
    private final StatePredicate[] idPredicates = new StatePredicate[LookupSet.BLOCKS.length];
    private final int[][] lookupStateIds = new int[LookupSet.BLOCKS.length][];
    private final TagKey<Block>[] tagKeys;
    private final ResourceLocation[] tagLocations = new ResourceLocation[LookupSet.TAGS.length];
    private final ResourceLocation[] blockLocations = new ResourceLocation[LookupSet.BLOCKS.length];
    private final List<TagKey<Block>> stateTagKeys;
    private final Map<Long, long[]> knownChunks = new HashMap<>();
    private long digest;
    private RuntimeException lastFailure;

    @SuppressWarnings("unchecked")
    public VanillaWorldReader(Supplier<ServerLevel> levelSupplier, CallRecorder recorder) {
        this.levelSupplier = levelSupplier;
        this.recorder = recorder;
        ServerLevel level = levelSupplier.get();
        this.dimension = level == null ? "minecraft:overworld" : level.dimension().location().toString();
        this.tagKeys = new TagKey[LookupSet.TAGS.length];
        for (int i = 0; i < LookupSet.TAGS.length; i++) {
            tagLocations[i] = ResourceLocation.tryParse(LookupSet.TAGS[i]);
            TagKey<Block> key = TagKey.create(Registries.BLOCK, tagLocations[i]);
            tagKeys[i] = key;
            tagPredicates[i] = state -> state.is(key);
        }
        this.stateTagKeys = new java.util.ArrayList<>();
        for (String id : LookupSet.STATE_TAG_IDS) stateTagKeys.add(TagKey.create(Registries.BLOCK, ResourceLocation.tryParse(id)));
        for (int i = 0; i < LookupSet.BLOCKS.length; i++) {
            blockLocations[i] = ResourceLocation.tryParse(LookupSet.BLOCKS[i]);
            Block block = BuiltInRegistries.BLOCK.get(blockLocations[i]);
            namePredicates[i] = state -> state.is(block);
            List<BlockState> states = block.getStateDefinition().getPossibleStates();
            BitSet bits = new BitSet();
            int[] ids = new int[states.size()];
            for (int k = 0; k < ids.length; k++) {
                ids[k] = Block.getId(states.get(k));
                bits.set(ids[k]);
            }
            lookupStateIds[i] = ids;
            idPredicates[i] = state -> bits.get(Block.getId(state));
        }
        matchers[0] = state -> state.blocksMotion() && state.getFluidState().isEmpty();
        matchers[1] = BlockState::isAir;
        matchers[2] = state -> state.is(BlockTags.LEAVES);
        matchers[3] = state -> state.is(BlockTags.LOGS);
        matchers[4] = state -> state.getFluidState().is(FluidTags.WATER);
        matchers[5] = state -> state.is(BlockTags.LEAVES);
        matchers[6] = state -> state.is(Blocks.STONE);
        matchers[7] = state -> !state.getFluidState().isEmpty();
    }

    @Override
    public Arm arm() {
        return Arm.VANILLA;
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
            recorder.record(action.vanilla(), 0L, Outcome.FAIL);
            return Outcome.FAIL;
        }
    }

    private Outcome readChecked(ServerLevel level, ReadAction action, int x, int y, int z, int extra) {
        int chunkX = x >> 4;
        int chunkZ = z >> 4;
        if (action == ReadAction.AVAILABILITY) {
            long t = System.nanoTime();
            boolean has = level.hasChunk(chunkX, chunkZ);
            Outcome outcome = has ? Outcome.PASS : Outcome.UNLOADED;
            recorder.record(CallKind.V_HAS_CHUNK, System.nanoTime() - t, outcome);
            digest = has ? 1L : 0L;
            return outcome;
        }
        if (action == ReadAction.PEEK) {
            long t = System.nanoTime();
            LevelChunk peeked = level.getChunkSource().getChunkNow(chunkX, chunkZ);
            Outcome outcome = peeked != null ? Outcome.PASS : Outcome.UNLOADED;
            recorder.record(CallKind.V_GET_CHUNK, System.nanoTime() - t, outcome);
            digest = peeked != null ? 1L : 0L;
            return outcome;
        }
        if (action.registryOnly()) return readRegistry(action, extra);
        long gate = System.nanoTime();
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        recorder.record(CallKind.V_GET_CHUNK, System.nanoTime() - gate, chunk != null ? Outcome.PASS : Outcome.UNLOADED);
        if (chunk == null) return Outcome.UNLOADED;
        return switch (action.family()) {
            case POINT -> readPoint(chunk, action, x, y, z);
            case BLOCKS -> readBlocks(level, chunk, action, x, y, z, extra);
            case FILTER -> readFilter(chunk, action, x, y, z, extra);
            case LOOKUP -> readLookupChunk(chunk, action, x, y, z, extra);
            case HEIGHTS -> readHeights(level, chunk, action, x, y, z, extra);
            case LIGHT -> readLight(level, x, y, z);
            case SNAPSHOT -> readSnapshot(level, chunk, action, x, y, z);
            case NEIGHBORHOOD -> readNeighborhood(level, action, x, y, z, extra);
            default -> Outcome.FAIL;
        };
    }

    private Outcome readPoint(LevelChunk chunk, ReadAction action, int x, int y, int z) {
        cursor.set(x, y, z);
        long t = System.nanoTime();
        BlockState state = chunk.getBlockState(cursor);
        switch (action) {
            case STATE_ID, BLOCK_AT -> digest = Block.getId(state);
            case IS_PRESENT -> digest = state.isAir() ? 0L : 1L;
            case MATERIAL_AT -> digest = materialOf(state);
            case WATER_AT -> {
                FluidState fluid = state.getFluidState();
                digest = fluid.is(FluidTags.WATER) ? (fluid.isSource() ? 3L : 1L) : 0L;
            }
            case IS_SUBMERGED -> digest = state.getFluidState().is(FluidTags.WATER) ? 1L : 0L;
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private static long materialOf(BlockState state) {
        if (state.isAir()) return 0L;
        if (state.getFluidState().is(FluidTags.WATER)) return 9L;
        if (state.getFluidState().is(FluidTags.LAVA)) return 10L;
        if (state.is(BlockTags.LEAVES)) return 12L;
        if (state.is(BlockTags.LOGS) || state.is(BlockTags.PLANKS)) return 15L;
        if (state.is(BlockTags.SAND)) return 4L;
        if (state.is(BlockTags.DIRT)) return 2L;
        return state.blocksMotion() ? 1L : 3L;
    }

    private Outcome readBlocks(ServerLevel level, LevelChunk chunk, ReadAction action, int x, int y, int z, int extra) {
        long t = System.nanoTime();
        switch (action) {
            case LEVEL_STATE_ID -> {
                cursor.set(x, y, z);
                digest = Block.getId(level.getBlockState(cursor));
            }
            case BATCH_STATE_IDS -> {
                long sum = 0L;
                int baseX = x & ~15;
                int baseZ = z & ~15;
                for (int i = 0; i < BATCH; i++) {
                    cursor.set(baseX + ((x + i * 5) & 15), clampY(level, y + (i & 3) - 1), baseZ + ((z + i * 7) & 15));
                    sum += Block.getId(chunk.getBlockState(cursor));
                }
                digest = sum;
            }
            case NEIGHBOR_MASK -> {
                StatePredicate predicate = matchers[LookupSet.matcher(extra)];
                int mask = 0;
                for (int i = 0; i < DIRECTIONS.length; i++) {
                    BlockState neighbor = stateNoLoad(level, x + DIRECTIONS[i].dx, y + DIRECTIONS[i].dy, z + DIRECTIONS[i].dz);
                    if (neighbor != null && predicate.test(neighbor)) mask |= 1 << i;
                }
                digest = mask;
            }
            case PROBE_BLOCK -> {
                cursor.set(x, y, z);
                BlockState state = chunk.getBlockState(cursor);
                FluidState fluid = state.getFluidState();
                int sky = level.getBrightness(LightLayer.SKY, cursor);
                int block = level.getBrightness(LightLayer.BLOCK, cursor);
                String biome = level.getBiome(cursor).unwrapKey().map(key -> key.location().toString()).orElse("");
                String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                boolean entity = state.hasBlockEntity();
                digest = ((long) Block.getId(state) << 24) ^ ((long) sky << 16) ^ ((long) block << 8) ^ blockId.length() ^ biome.length() ^ (fluid.isEmpty() ? 0L : 7L) ^ (entity ? 1L : 0L)
                        ^ (state.canOcclude() ? 2L : 0L) ^ (state.getLightEmission() > 0 ? 4L : 0L) ^ (state.isSignalSource() ? 8L : 0L);
            }
            case ADJACENT_BLOCK_ENTITIES -> {
                int count = 0;
                for (Direction6 direction : DIRECTIONS) {
                    int nx = x + direction.dx;
                    int ny = y + direction.dy;
                    int nz = z + direction.dz;
                    LevelChunk neighbor = level.getChunkSource().getChunkNow(nx >> 4, nz >> 4);
                    if (neighbor == null) continue;
                    cursor.set(nx, ny, nz);
                    BlockEntity entity = neighbor.getBlockEntity(cursor);
                    if (entity != null) count++;
                }
                digest = count;
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome readFilter(LevelChunk chunk, ReadAction action, int x, int y, int z, int extra) {
        int matcherIndex = LookupSet.matcher(extra);
        if (action == ReadAction.FIND_BLOCKS || action == ReadAction.VISIT_BLOCKS) matcherIndex = SPARSE_MATCHERS[Math.floorMod(matcherIndex, SPARSE_MATCHERS.length)];
        StatePredicate predicate = matchers[matcherIndex];
        long t = System.nanoTime();
        switch (action) {
            case MATCHES_AT -> {
                cursor.set(x, y, z);
                digest = predicate.test(chunk.getBlockState(cursor)) ? 1L : 0L;
            }
            case HAS_BLOCK -> digest = scanChunk(chunk, predicate, true) > 0 ? 1L : 0L;
            case COUNT_BLOCKS -> digest = scanChunk(chunk, predicate, false);
            case FIND_BLOCKS -> {
                int count = findInChunk(chunk, predicate);
                digest = count > 0 ? ((long) count << 16) | found[count - 1] : 0L;
            }
            case VISIT_BLOCKS -> digest = visitChunk(chunk, predicate);
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome readLookupChunk(LevelChunk chunk, ReadAction action, int x, int y, int z, int extra) {
        int block = LookupSet.block(extra);
        int tag = LookupSet.tag(extra);
        long t = System.nanoTime();
        switch (action) {
            case FIND_BY_TAG, COUNT_BY_TAG -> digest = scanChunk(chunk, tagPredicates[tag], false);
            case FIND_BY_NAME, COUNT_BY_NAME -> digest = scanChunk(chunk, namePredicates[block], false);
            case FIND_BY_STATE_ID, COUNT_BY_STATE_ID -> digest = scanChunk(chunk, idPredicates[block], false);
            case HAS_BY_TAG -> digest = scanChunk(chunk, tagPredicates[tag], true) > 0 ? 1L : 0L;
            case HAS_BY_NAME -> digest = scanChunk(chunk, namePredicates[block], true) > 0 ? 1L : 0L;
            case HAS_BY_STATE_ID -> digest = scanChunk(chunk, idPredicates[block], true) > 0 ? 1L : 0L;
            case HAS_TAG_AT -> {
                cursor.set(x, y, z);
                digest = chunk.getBlockState(cursor).is(stateTagKeys.get(LookupSet.stateTag(extra))) ? 1L : 0L;
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome readRegistry(ReadAction action, int extra) {
        int block = LookupSet.block(extra);
        int tag = LookupSet.tag(extra);
        int stateId = lookupStateIds[block][0];
        long t = System.nanoTime();
        switch (action) {
            case MATCHER_OF_TAG -> digest = BuiltInRegistries.BLOCK.getTag(tagKeys[tag]).map(named -> (long) named.size()).orElse(-1L);
            case MATCHER_OF_BLOCK -> digest = BuiltInRegistries.BLOCK.get(blockLocations[block]) == Blocks.AIR ? -1L : 1L;
            case STATE_ID_OF -> digest = Block.getId(BuiltInRegistries.BLOCK.get(blockLocations[block]).defaultBlockState());
            case STATE_IDS_OF_BLOCK -> {
                List<BlockState> states = BuiltInRegistries.BLOCK.get(blockLocations[block]).getStateDefinition().getPossibleStates();
                long sum = 0L;
                for (BlockState state : states) sum += Block.getId(state);
                digest = sum;
            }
            case STATE_IDS_OF_TAG -> {
                TagKey<Block> key = tagKeys[tag];
                long count = 0L;
                for (Block candidate : BuiltInRegistries.BLOCK) {
                    if (candidate.builtInRegistryHolder().is(key)) count += candidate.getStateDefinition().getPossibleStates().size();
                }
                digest = count;
            }
            case BLOCK_ID_OF -> digest = BuiltInRegistries.BLOCK.getKey(Block.stateById(stateId).getBlock()).toString().length();
            case STATE_INFO -> {
                BlockState state = Block.stateById(stateId);
                digest = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().length() + state.getValues().size();
            }
            case STATE_HAS_TAG -> digest = Block.stateById(stateId).is(stateTagKeys.get(LookupSet.stateTag(extra))) ? 1L : 0L;
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome readHeights(ServerLevel level, LevelChunk chunk, ReadAction action, int x, int y, int z, int extra) {
        int localX = x & 15;
        int localZ = z & 15;
        long t = System.nanoTime();
        switch (action) {
            case HEIGHT_TOP_Y -> digest = chunk.getHeight(HEIGHT_TYPES[LookupSet.heightKind(extra)], localX, localZ);
            case COLUMN_READ -> {
                int floor = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, localX, localZ);
                int surface = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ);
                cursor.set(x, Math.max(level.getMinBuildHeight(), surface), z);
                BlockState top = chunk.getBlockState(cursor);
                digest = ((long) surface << 20) ^ ((long) floor << 8) ^ materialOf(top);
            }
            case SAMPLE_GRID -> digest = sampleGrid(level, chunk.getPos().x, chunk.getPos().z);
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private long sampleGrid(ServerLevel level, int centerX, int centerZ) {
        int cell = LookupSet.GRID_CELL_SIZE;
        int stride = Math.max(1, cell / 4);
        int samples = (cell + stride - 1) / stride;
        long sum = 0L;
        for (int cz = -1; cz <= 1; cz++) {
            for (int cx = -1; cx <= 1; cx++) {
                LevelChunk neighbor = level.getChunkSource().getChunkNow(centerX + cx, centerZ + cz);
                if (neighbor == null) continue;
                for (int sz = 0; sz < samples; sz++) {
                    int localZ = Math.min(cell - 1, sz * stride + stride / 2) & 15;
                    for (int sx = 0; sx < samples; sx++) {
                        int localX = Math.min(cell - 1, sx * stride + stride / 2) & 15;
                        sum += neighbor.getHeight(Heightmap.Types.OCEAN_FLOOR, localX, localZ);
                        sum += neighbor.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ);
                    }
                }
            }
        }
        return sum;
    }

    private Outcome readLight(ServerLevel level, int x, int y, int z) {
        cursor.set(x, y, z);
        long t = System.nanoTime();
        int sky = level.getBrightness(LightLayer.SKY, cursor);
        int block = level.getBrightness(LightLayer.BLOCK, cursor);
        digest = (long) sky << 8 | block;
        recorder.record(CallKind.V_LIGHT, System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private Outcome readSnapshot(ServerLevel level, LevelChunk chunk, ReadAction action, int x, int y, int z) {
        long t = System.nanoTime();
        switch (action) {
            case SNAPSHOT_CHUNK -> digest = copyChunk(chunk);
            case SNAPSHOT_REGION -> {
                int radius = LookupSet.REGION_RADIUS;
                long sum = 0L;
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dx = -radius; dx <= radius; dx++) {
                        LevelChunk neighbor = level.getChunkSource().getChunkNow(chunk.getPos().x + dx, chunk.getPos().z + dz);
                        if (neighbor != null) sum += copyChunk(neighbor);
                    }
                }
                digest = sum;
            }
            case SNAPSHOT_STATE_ID -> {
                LevelChunk again = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (again == null) {
                    recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.UNLOADED);
                    return Outcome.UNLOADED;
                }
                cursor.set(x, y, z);
                digest = Block.getId(again.getBlockState(cursor));
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private static long copyChunk(LevelChunk chunk) {
        long sum = 0L;
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            if (section.hasOnlyAir()) continue;
            int[] copy = new int[4096];
            int i = 0;
            for (int yy = 0; yy < 16; yy++) {
                for (int zz = 0; zz < 16; zz++) {
                    for (int xx = 0; xx < 16; xx++) copy[i++] = Block.getId(section.getBlockState(xx, yy, zz));
                }
            }
            sum += copy[(i - 1) & 4095] + copy[0] + copy[2048];
        }
        return sum;
    }

    private Outcome readNeighborhood(ServerLevel level, ReadAction action, int x, int y, int z, int extra) {
        int centerX = x >> 4;
        int centerZ = z >> 4;
        int dx = LookupSet.borderOffset(extra, 0);
        int dz = LookupSet.borderOffset(extra, 2);
        long t = System.nanoTime();
        switch (action) {
            case NEIGHBORHOOD_STATE_ID -> {
                LevelChunk neighbor = level.getChunkSource().getChunkNow(centerX + dx, centerZ + dz);
                if (neighbor == null) digest = -1L;
                else {
                    cursor.set(((centerX + dx) << 4) + (x & 15), y, ((centerZ + dz) << 4) + (z & 15));
                    digest = Block.getId(neighbor.getBlockState(cursor));
                }
            }
            case NEIGHBORHOOD_TOP_Y -> {
                LevelChunk neighbor = level.getChunkSource().getChunkNow(centerX + dx, centerZ + dz);
                digest = neighbor == null ? Integer.MIN_VALUE : neighbor.getHeight(HEIGHT_TYPES[LookupSet.heightKind(extra)], x & 15, z & 15);
            }
            case NEIGHBORHOOD_LOADED -> {
                int loaded = 0;
                for (int cz = -1; cz <= 1; cz++) {
                    for (int cx = -1; cx <= 1; cx++) {
                        if (level.getChunkSource().getChunkNow(centerX + cx, centerZ + cz) != null) loaded++;
                    }
                }
                digest = loaded;
            }
            default -> {
                return Outcome.FAIL;
            }
        }
        recorder.record(action.vanilla(), System.nanoTime() - t, Outcome.PASS);
        return Outcome.PASS;
    }

    private BlockState stateNoLoad(ServerLevel level, int x, int y, int z) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return null;
        cursor.set(x, y, z);
        return chunk.getBlockState(cursor);
    }

    private static int clampY(ServerLevel level, int y) {
        return Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, y));
    }

    private int scanChunk(LevelChunk chunk, StatePredicate predicate, boolean stopAtFirst) {
        int count = 0;
        LevelChunkSection[] sections = chunk.getSections();
        for (LevelChunkSection section : sections) {
            for (int yy = 0; yy < 16; yy++) {
                for (int zz = 0; zz < 16; zz++) {
                    for (int xx = 0; xx < 16; xx++) {
                        if (!predicate.test(section.getBlockState(xx, yy, zz))) continue;
                        count++;
                        if (stopAtFirst) return count;
                    }
                }
            }
        }
        return count;
    }

    private int findInChunk(LevelChunk chunk, StatePredicate predicate) {
        int count = 0;
        int total = 0;
        LevelChunkSection[] sections = chunk.getSections();
        for (int s = 0; s < sections.length; s++) {
            LevelChunkSection section = sections[s];
            for (int yy = 0; yy < 16; yy++) {
                for (int zz = 0; zz < 16; zz++) {
                    for (int xx = 0; xx < 16; xx++) {
                        if (!predicate.test(section.getBlockState(xx, yy, zz))) continue;
                        total++;
                        if (count < FIND_LIMIT) found[count++] = (s << 12) | (yy << 8) | (zz << 4) | xx;
                    }
                }
            }
        }
        return Math.min(count, total);
    }

    private long visitChunk(LevelChunk chunk, StatePredicate predicate) {
        long sum = 0L;
        LevelChunkSection[] sections = chunk.getSections();
        for (int s = 0; s < sections.length; s++) {
            LevelChunkSection section = sections[s];
            for (int yy = 0; yy < 16; yy++) {
                for (int zz = 0; zz < 16; zz++) {
                    for (int xx = 0; xx < 16; xx++) {
                        BlockState state = section.getBlockState(xx, yy, zz);
                        if (predicate.test(state)) sum += Block.getId(state) + (s << 4) + yy;
                    }
                }
            }
        }
        return sum;
    }

    @Override
    public String blockIdAt(int x, int y, int z) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return "";
        BlockState state = stateNoLoad(level, x, y, z);
        return state == null ? "" : BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    @Override
    public int heightAt(int x, int z) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return Integer.MIN_VALUE;
        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        return chunk == null ? Integer.MIN_VALUE : chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x & 15, z & 15);
    }

    @Override
    public String snapshotBlockIdAt(int x, int y, int z) {
        return blockIdAt(x, y, z);
    }

    @Override
    public String neighborhoodBlockIdAt(int x, int y, int z) {
        return blockIdAt(x, y, z);
    }

    private long rescan(LevelChunk chunk, int minY, int maxY) {
        long hash = 1125899906842597L;
        LevelChunkSection[] sections = chunk.getSections();
        int minSection = chunk.getMinSection();
        for (int sectionY = minY >> 4; sectionY <= maxY >> 4; sectionY++) {
            int index = sectionY - minSection;
            if (index < 0 || index >= sections.length) continue;
            LevelChunkSection section = sections[index];
            int yFrom = Math.max(minY, sectionY << 4) & 15;
            int yTo = Math.min(maxY, (sectionY << 4) + 15) & 15;
            if (yTo < yFrom) yTo = 15;
            for (int yy = yFrom; yy <= yTo; yy++) {
                for (int zz = 0; zz < 16; zz++) {
                    for (int xx = 0; xx < 16; xx++) hash = 31L * hash + Block.getId(section.getBlockState(xx, yy, zz));
                }
            }
        }
        return hash & Long.MAX_VALUE;
    }

    @Override
    public long regionToken(int chunkX, int chunkZ, int minY, int maxY) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return -1L;
        long t = System.nanoTime();
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) {
            recorder.record(CallKind.V_REGION_RESCAN, System.nanoTime() - t, Outcome.UNLOADED);
            return -1L;
        }
        long hash = rescan(chunk, minY, maxY);
        recorder.record(CallKind.V_REGION_RESCAN, System.nanoTime() - t, Outcome.PASS);
        return hash;
    }

    @Override
    public long chunkVersion(int chunkX, int chunkZ, int minY, int maxY) {
        return regionToken(chunkX, chunkZ, minY, maxY);
    }

    @Override
    public int changedChunks(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, int minY, int maxY) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return 0;
        long t = System.nanoTime();
        int width = maxChunkX - minChunkX + 1;
        long key = ((long) minChunkX << 32) ^ (minChunkZ & 0xFFFFFFFFL);
        long[] known = knownChunks.computeIfAbsent(key, k -> {
            long[] fresh = new long[width * (maxChunkZ - minChunkZ + 1)];
            java.util.Arrays.fill(fresh, Long.MIN_VALUE);
            return fresh;
        });
        int changed = 0;
        for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
            for (int cx = minChunkX; cx <= maxChunkX; cx++) {
                int index = (cz - minChunkZ) * width + (cx - minChunkX);
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                long now = chunk == null ? -1L : rescan(chunk, minY, maxY);
                if (known[index] == now) continue;
                known[index] = now;
                changed++;
            }
        }
        recorder.record(CallKind.V_CHUNKS_RESCAN, System.nanoTime() - t, Outcome.PASS);
        return changed;
    }

    @Override
    public double visitAllocationBytesPerCall(int chunkX, int chunkZ, int calls) {
        ServerLevel level = levelSupplier.get();
        if (level == null) return -1.0;
        LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) return -1.0;
        StatePredicate predicate = matchers[3];
        return AllocationMeter.bytesPerCall(calls, () -> {
            for (int i = 0; i < calls; i++) visitChunk(chunk, predicate);
        });
    }

    @Override
    public Map<String, Object> info() {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("reader", "Minecraft ServerLevel");
        info.put("dimension", dimension);
        info.put("chunkAccess", "ServerChunkCache.getChunkNow, never loads a chunk");
        info.put("snapshotAnalog", "section getBlockState copy into int arrays");
        info.put("changeDetectionAnalog", "section getBlockState rescan hash");
        return info;
    }
}
