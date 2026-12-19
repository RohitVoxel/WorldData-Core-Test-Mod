package net.worlddata.benchmark.apispeed;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.PoiTypeTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.worlddata.benchmark.common.apispeed.ApiCall;
import net.worlddata.benchmark.common.apispeed.ApiSpots;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

public final class VanillaApiCases {

    private static final int FLOOD_LIMIT = 512;

    private final Map<String, ApiCall> calls = new HashMap<>();
    private final ServerLevel level;
    private final ApiSpots s;
    private final int cx;
    private final int cz;
    private final int px;
    private final int py;
    private final int pz;
    private final int minX;
    private final int minY;
    private final int minZ;
    private final int maxX;
    private final int maxY;
    private final int maxZ;
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

    private VanillaApiCases(ServerLevel level, ApiSpots spots) {
        this.level = level;
        this.s = spots;
        this.cx = spots.chunkX();
        this.cz = spots.chunkZ();
        this.px = spots.playerX();
        this.py = spots.feetY();
        this.pz = spots.playerZ();
        this.minX = spots.boxMinX();
        this.minY = spots.boxMinY();
        this.minZ = spots.boxMinZ();
        this.maxX = spots.boxMaxX();
        this.maxY = spots.boxMaxY();
        this.maxZ = spots.boxMaxZ();
    }

    public static Map<String, ApiCall> create(ServerLevel level, ApiSpots spots) {
        VanillaApiCases cases = new VanillaApiCases(level, spots);
        cases.air();
        cases.light();
        cases.blocks();
        cases.boxes();
        cases.world();
        cases.entities();
        cases.physics();
        cases.navigation();
        cases.machines();
        return cases.calls;
    }

    private void add(String name, ApiCall call) {
        calls.put(name, call);
    }

    private BlockState state(int x, int y, int z) {
        return level.getBlockState(cursor.set(x, y, z));
    }

    private LevelChunk chunk(int chunkX, int chunkZ) {
        return level.getChunkSource().getChunkNow(chunkX, chunkZ);
    }

    private long countBox(Predicate<BlockState> test) {
        long count = 0L;
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    if (test.test(state(x, y, z))) count++;
                }
            }
        }
        return count;
    }

    private long countChunk(Predicate<BlockState> test) {
        LevelChunk chunk = chunk(cx, cz);
        if (chunk == null) return 0L;
        long count = 0L;
        for (LevelChunkSection section : chunk.getSections()) {
            if (!section.maybeHas(test)) continue;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (test.test(section.getBlockState(x, y, z))) count++;
                    }
                }
            }
        }
        return count;
    }

    private List<BlockPos> chunkAir() {
        List<BlockPos> found = new ArrayList<>();
        LevelChunk chunk = chunk(cx, cz);
        if (chunk == null) return found;
        LevelChunkSection[] sections = chunk.getSections();
        for (int slot = 0; slot < sections.length; slot++) {
            int baseY = (chunk.getMinSection() + slot) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (sections[slot].getBlockState(x, y, z).isAir()) found.add(new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z));
                    }
                }
            }
        }
        return found;
    }

    private void air() {
        add("isAirAt", i -> state(s.x(i), s.y(i), s.z(i)).isAir() ? 1L : 0L);
        add("isNonAirAt", i -> state(s.x(i), s.y(i), s.z(i)).isAir() ? 0L : 1L);
        add("hasAirBlock", i -> {
            LevelChunk chunk = chunk(cx, cz);
            if (chunk == null) return 0L;
            for (LevelChunkSection section : chunk.getSections()) {
                if (section.hasOnlyAir() || section.maybeHas(BlockState::isAir)) return 1L;
            }
            return 0L;
        });
        add("countAirBlocks", i -> countChunk(BlockState::isAir));
        add("findAirBlocks", i -> chunkAir().size());
        add("visitAirBlocks", i -> countChunk(BlockState::isAir));
        add("countAirBox", i -> countBox(BlockState::isAir));
        add("scanAirBox", i -> countBox(BlockState::isAir));
        add("spatialHasAirBlock", i -> {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        if (state(x, y, z).isAir()) return 1L;
                    }
                }
            }
            return 0L;
        });
        add("spatialCountAirBlocks", i -> countBox(BlockState::isAir));
        add("spatialFindAirBlocks", i -> {
            List<BlockPos> found = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(minX, minY, minZ, maxX, maxY, maxZ)) {
                if (level.getBlockState(pos).isAir()) found.add(pos.immutable());
            }
            return found.size();
        });
        add("spatialVisitAirBlocks", i -> countBox(BlockState::isAir));
    }

    private int packedLight(int x, int y, int z) {
        cursor.set(x, y, z);
        return level.getBrightness(LightLayer.SKY, cursor) | (level.getBrightness(LightLayer.BLOCK, cursor) << 4);
    }

    private void light() {
        add("lightPackedAt", i -> packedLight(s.x(i), s.y(i), s.z(i)));
        add("lightPackedAtByDimension", i -> packedLight(s.x(i), s.y(i), s.z(i)));
        add("skyLightAt", i -> level.getBrightness(LightLayer.SKY, cursor.set(s.x(i), s.y(i), s.z(i))));
        add("blockLightAt", i -> level.getBrightness(LightLayer.BLOCK, cursor.set(s.x(i), s.y(i), s.z(i))));
        int[] packed = new int[64];
        add("batchPacked", i -> {
            for (int n = 0; n < packed.length; n++) packed[n] = packedLight(s.x(n), s.y(n), s.z(n));
            return packed[0];
        });
        int[] box = new int[16 * 16 * 16];
        add("readBox", i -> {
            int written = 0;
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) box[written++] = packedLight(x, y, z);
                }
            }
            return written;
        });
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value) {
        return property.getValue(value).map(parsed -> state.setValue(property, parsed)).orElse(state);
    }

    private void blocks() {
        Predicate<BlockState> waterlogged = state -> state.hasProperty(BlockStateProperties.WATERLOGGED) && state.getValue(BlockStateProperties.WATERLOGGED);
        Predicate<BlockState> powered = state -> state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED);
        Predicate<BlockState> mature = state -> state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state);
        add("matchesAtWaterlogged", i -> waterlogged.test(state(s.x(i), s.y(i), s.z(i))) ? 1L : 0L);
        add("countWaterlogged", i -> countChunk(waterlogged));
        add("countPowered", i -> countChunk(powered));
        add("countMatureCrops", i -> countChunk(mature));
        add("stateIdOfProperties", i -> {
            Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("minecraft:redstone_lamp"));
            Property<?> lit = block.getStateDefinition().getProperty("lit");
            return Block.getId(lit == null ? block.defaultBlockState() : with(block.defaultBlockState(), lit, "true"));
        });
        int lamp = Block.getId(Blocks.REDSTONE_LAMP.defaultBlockState());
        add("propertiesOf", i -> {
            Map<String, String> properties = new LinkedHashMap<>();
            Block.stateById(lamp).getValues().forEach((property, value) -> properties.put(property.getName(), value.toString()));
            return properties.size();
        });
        BlockPos[] positions = new BlockPos[16];
        for (int n = 0; n < positions.length; n++) positions[n] = new BlockPos(s.x(n), s.y(n), s.z(n));
        add("collectNeighborBlockEntities", i -> {
            long found = 0L;
            for (BlockPos position : positions) {
                for (Direction direction : Direction.values()) {
                    if (level.getBlockEntity(position.relative(direction)) != null) found++;
                }
            }
            return found;
        });
        add("biome", i -> level.getBiome(new BlockPos((cx << 4) + 7, level.getSeaLevel(), (cz << 4) + 7)).value().hashCode());
        add("scanBox", i -> countBox(BlockState::blocksMotion));
    }

    private void boxes() {
        add("summarizeBox", i -> composition(minX, minY, minZ, maxX, maxY, maxZ));
        add("peekingSummarizeBox", i -> composition(minX, minY, minZ, maxX, maxY, maxZ));
        add("composition", i -> composition(minX, minY, minZ, maxX, maxY, maxZ));
        add("tallyMaterials", i -> {
            Map<Block, Integer> tally = new HashMap<>();
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) tally.merge(state(x, y, z).getBlock(), 1, Integer::sum);
                }
            }
            return tally.size();
        });
        add("visitBox", i -> countBox(state -> state.is(Blocks.STONE)));
        add("visitSphere", i -> {
            long count = 0L;
            for (int dx = -8; dx <= 8; dx++) {
                for (int dy = -8; dy <= 8; dy++) {
                    for (int dz = -8; dz <= 8; dz++) {
                        if (dx * dx + dy * dy + dz * dz <= 64 && state(px + dx, s.clamp(py + dy), pz + dz).is(Blocks.STONE)) count++;
                    }
                }
            }
            return count;
        });
        add("visitColumn", i -> {
            long count = 0L;
            for (int y = s.minBuildHeight(); y < s.maxBuildHeight(); y++) {
                state(s.x(i), y, s.z(i));
                count++;
            }
            return count;
        });
        add("findNextMatching", i -> {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        if (state(x, y, z).blocksMotion()) return x + y + z;
                    }
                }
            }
            return 0L;
        });
        add("captureRegionPalette", i -> {
            int[] ids = new int[16 * 16 * 16];
            Set<Integer> palette = new HashSet<>();
            int written = 0;
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        ids[written] = Block.getId(state(x, y, z));
                        palette.add(ids[written++]);
                    }
                }
            }
            return palette.size();
        });
        add("floodFill", i -> floodAir());
        add("raycast", i -> clip(px + 0.5, py + 1.6, pz + 0.5, Math.cos(i * 0.37), -0.3, Math.sin(i * 0.37), 48.0) ? 1L : 0L);
        add("checkLineOfSightBatch", i -> {
            Vec3 from = new Vec3(px + 0.5, py + 1.6, pz + 0.5);
            long clear = 0L;
            for (int n = 0; n < 32; n++) {
                double angle = n * (Math.PI * 2.0 / 32);
                Vec3 to = new Vec3(px + 0.5 + Math.cos(angle) * 16.0, py + 1.5, pz + 0.5 + Math.sin(angle) * 16.0);
                if (level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() == HitResult.Type.MISS) clear++;
            }
            return clear;
        });
    }

    private long composition(int x0, int y0, int z0, int x1, int y1, int z1) {
        Map<Integer, Integer> counts = new HashMap<>();
        for (int y = y0; y <= y1; y++) {
            for (int z = z0; z <= z1; z++) {
                for (int x = x0; x <= x1; x++) counts.merge(Block.getId(state(x, y, z)), 1, Integer::sum);
            }
        }
        return counts.size();
    }

    private long floodAir() {
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        BlockPos start = new BlockPos(px, py, pz);
        if (!level.getBlockState(start).isAir()) return 0L;
        open.add(start);
        seen.add(start);
        while (!open.isEmpty() && seen.size() < FLOOD_LIMIT) {
            BlockPos at = open.poll();
            for (Direction direction : Direction.values()) {
                BlockPos next = at.relative(direction);
                if (seen.size() >= FLOOD_LIMIT || seen.contains(next) || level.isOutsideBuildHeight(next)) continue;
                if (chunk(next.getX() >> 4, next.getZ() >> 4) == null || !level.getBlockState(next).isAir()) continue;
                seen.add(next);
                open.add(next);
            }
        }
        return seen.size();
    }

    private boolean clip(double x, double y, double z, double dx, double dy, double dz, double distance) {
        Vec3 from = new Vec3(x, y, z);
        Vec3 to = from.add(new Vec3(dx, dy, dz).normalize().scale(distance));
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() != HitResult.Type.MISS;
    }

    private void world() {
        int[] heights = new int[4096];
        int[] heightStates = new int[4096];
        add("heightGrid", i -> {
            int written = 0;
            for (int z = minZ - 16; z <= maxZ + 16; z += 4) {
                for (int x = minX - 16; x <= maxX + 16; x += 4) {
                    LevelChunk chunk = chunk(x >> 4, z >> 4);
                    int top = chunk == null ? s.minBuildHeight() - 1 : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
                    heights[written] = top;
                    heightStates[written] = chunk == null ? 0 : Block.getId(chunk.getBlockState(cursor.set(x, Math.max(s.minBuildHeight(), top), z)));
                    written++;
                }
            }
            return written;
        });
        int[] slice = new int[256];
        add("sliceStates", i -> {
            for (int n = 0; n < 256; n++) slice[n] = Block.getId(state((cx << 4) + (n & 15), py, (cz << 4) + (n >> 4)));
            return slice[0];
        });
        add("biomeIdAt", i -> level.getBiome(cursor.set(s.x(i), s.y(i), s.z(i))).unwrapKey().map(key -> key.location().toString().length()).orElse(0));
        add("biomeAt", i -> level.getBiome(cursor.set(s.x(i), s.y(i), s.z(i))).value().hashCode());
        add("fluidAt", i -> level.getFluidState(cursor.set(s.x(i), s.y(i), s.z(i))).is(FluidTags.WATER) ? 1L : 0L);
        add("waterColumn", i -> {
            int x = s.x(i);
            int z = s.z(i);
            LevelChunk chunk = chunk(cx, cz);
            if (chunk == null) return 0L;
            int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            while (y >= s.minBuildHeight() && !level.getFluidState(cursor.set(x, y, z)).is(FluidTags.WATER)) y--;
            long depth = 0L;
            while (y >= s.minBuildHeight() && level.getFluidState(cursor.set(x, y, z)).is(FluidTags.WATER)) {
                y--;
                depth++;
            }
            return depth;
        });
        add("fluidCounts", i -> {
            long fluid = 0L;
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int x = minX; x <= maxX; x++) {
                        FluidState found = level.getFluidState(cursor.set(x, y, z));
                        if (!found.isEmpty()) fluid++;
                    }
                }
            }
            return fluid;
        });
        add("findSurface", i -> {
            LevelChunk chunk = chunk(cx, cz);
            if (chunk == null) return 0L;
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, s.x(i) & 15, s.z(i) & 15);
            return y + Block.getId(chunk.getBlockState(cursor.set(s.x(i), Math.max(s.minBuildHeight(), y), s.z(i))));
        });
        add("analyzeFootprint", i -> {
            LevelChunk chunk = chunk(cx, cz);
            if (chunk == null) return 0L;
            int lowest = Integer.MAX_VALUE;
            int highest = Integer.MIN_VALUE;
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    lowest = Math.min(lowest, y);
                    highest = Math.max(highest, y);
                }
            }
            return highest - lowest;
        });
    }

    private long blockEntitiesInBox(int x0, int y0, int z0, int x1, int y1, int z1, ResourceLocation type) {
        long count = 0L;
        for (int chunkZ = z0 >> 4; chunkZ <= z1 >> 4; chunkZ++) {
            for (int chunkX = x0 >> 4; chunkX <= x1 >> 4; chunkX++) {
                LevelChunk chunk = chunk(chunkX, chunkZ);
                if (chunk == null) continue;
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (pos.getX() < x0 || pos.getX() > x1 || pos.getY() < y0 || pos.getY() > y1 || pos.getZ() < z0 || pos.getZ() > z1) continue;
                    if (type == null || type.equals(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entry.getValue().getType()))) count++;
                }
            }
        }
        return count;
    }

    private void entities() {
        add("findInBox", i -> blockEntitiesInBox(px - 16, s.clamp(py - 16), pz - 16, px + 15, s.clamp(py + 15), pz + 15, null));
        add("countInChunk", i -> {
            LevelChunk chunk = chunk(cx, cz);
            return chunk == null ? 0L : chunk.getBlockEntities().size();
        });
        ResourceLocation chest = ResourceLocation.parse("minecraft:chest");
        add("countByTypeInBox", i -> blockEntitiesInBox(px - 16, s.clamp(py - 16), pz - 16, px + 15, s.clamp(py + 15), pz + 15, chest));
    }

    private void physics() {
        AABB around = new AABB(px - 2, s.clamp(py - 2), pz - 2, px + 3, s.clamp(py + 3), pz + 3);
        add("collectBoxColliders", i -> {
            long boxes = 0L;
            for (VoxelShape shape : level.getBlockCollisions(null, around)) boxes += shape.toAabbs().size();
            return boxes;
        });
        add("sampleBuoyancy", i -> {
            double filled = 0.0;
            for (int y = s.waterY() - 1; y <= s.waterY(); y++) {
                FluidState fluid = level.getFluidState(cursor.set(s.waterX(), y, s.waterZ()));
                if (!fluid.isEmpty()) filled += fluid.getHeight(level, cursor);
            }
            return (long) (filled * 1000.0);
        });
        AABB below = new AABB(px + 0.2, s.clamp(py - 4), pz + 0.2, px + 0.8, py, pz + 0.8);
        add("findGroundSupport", i -> {
            double top = -1.0e9;
            for (VoxelShape shape : level.getBlockCollisions(null, below)) {
                for (AABB box : shape.toAabbs()) {
                    if (box.maxY <= py + 1.0e-5) top = Math.max(top, box.maxY);
                }
            }
            return (long) (top * 16.0);
        });
        add("traceBlastRays", i -> blast(px + 0.5, py + 0.5, pz + 0.5, 4.0f, 16.0));
    }

    private long blast(double ox, double oy, double oz, float power, double radius) {
        Set<BlockPos> destroyed = new HashSet<>();
        for (int j = 0; j < 16; j++) {
            for (int k = 0; k < 16; k++) {
                for (int l = 0; l < 16; l++) {
                    if (j != 0 && j != 15 && k != 0 && k != 15 && l != 0 && l != 15) continue;
                    double dx = j / 15.0f * 2.0f - 1.0f;
                    double dy = k / 15.0f * 2.0f - 1.0f;
                    double dz = l / 15.0f * 2.0f - 1.0f;
                    double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    double x = ox;
                    double y = oy;
                    double z = oz;
                    for (float strength = power; strength > 0.0f; strength -= 0.22500001f) {
                        if ((x - ox) * (x - ox) + (y - oy) * (y - oy) + (z - oz) * (z - oz) > radius * radius) break;
                        cursor.set(x, y, z);
                        if (level.isOutsideBuildHeight(cursor)) break;
                        BlockState state = level.getBlockState(cursor);
                        FluidState fluid = level.getFluidState(cursor);
                        if (!state.isAir() || !fluid.isEmpty()) {
                            float resistance = Math.max(state.getBlock().getExplosionResistance(), fluid.getExplosionResistance());
                            strength -= (resistance + 0.3f) * 0.3f;
                        }
                        if (strength > 0.0f) destroyed.add(cursor.immutable());
                        x += dx / length * 0.30000001192092896;
                        y += dy / length * 0.30000001192092896;
                        z += dz / length * 0.30000001192092896;
                    }
                }
            }
        }
        return destroyed.size();
    }

    private void navigation() {
        Mob walker = EntityType.ZOMBIE.create(level);
        add("classifyNode", i -> WalkNodeEvaluator.getPathTypeStatic(walker, new BlockPos(s.x(i), py, s.z(i))).ordinal());
        byte[] grid = new byte[16 * 4 * 16];
        add("fillPathGrid", i -> {
            PathfindingContext context = new PathfindingContext(level, walker);
            int written = 0;
            int baseY = s.clamp(py - 1);
            for (int y = 0; y < 4; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        grid[written++] = (byte) WalkNodeEvaluator.getPathTypeStatic(context, cursor.set(minX + x, baseY + y, minZ + z)).ordinal();
                    }
                }
            }
            return grid[0];
        });
    }

    private long logs() {
        long found = 0L;
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ - 16; z <= maxZ + 16; z++) {
                for (int x = minX - 16; x <= maxX + 16; x++) {
                    if (chunk(x >> 4, z >> 4) != null && state(x, y, z).is(BlockTags.LOGS)) found++;
                }
            }
        }
        return found;
    }

    private void machines() {
        add("findWorkTargetsIdle", i -> logs());
        add("findWorkTargetsChanged", i -> logs());
        add("findWorkstationsInRadius", i -> level.getPoiManager()
                .getInRange(type -> type.is(PoiTypeTags.ACQUIRABLE_JOB_SITE), new BlockPos(px, py, pz), 32, PoiManager.Occupancy.ANY)
                .count());
        add("solarExposure", i -> {
            int x = s.x(i);
            int z = s.z(i);
            LevelChunk chunk = chunk(cx, cz);
            if (chunk == null) return 0L;
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            int opacity = 0;
            for (int y = py + 1; y <= top && opacity < 15; y++) opacity += state(x, y, z).getLightBlock(level, cursor);
            return Math.max(0, 15 - opacity);
        });
        add("measurePool", i -> floodWater());
        ResourceLocation desert = ResourceLocation.parse("minecraft:desert");
        add("locateBiomeAsync", i -> level.findClosestBiome3d(biome -> biome.is(desert), new BlockPos(px, py, pz), 1600, 32, 64) == null ? 0L : 1L);
    }

    private long floodWater() {
        BlockPos start = new BlockPos(s.waterX(), s.waterY(), s.waterZ());
        if (!level.getFluidState(start).is(FluidTags.WATER)) return 0L;
        ArrayDeque<BlockPos> open = new ArrayDeque<>();
        Set<BlockPos> seen = new HashSet<>();
        open.add(start);
        seen.add(start);
        while (!open.isEmpty() && seen.size() < FLOOD_LIMIT) {
            BlockPos at = open.poll();
            for (Direction direction : Direction.values()) {
                BlockPos next = at.relative(direction);
                if (seen.size() >= FLOOD_LIMIT || seen.contains(next) || level.isOutsideBuildHeight(next)) continue;
                if (chunk(next.getX() >> 4, next.getZ() >> 4) == null || !level.getFluidState(next).is(FluidTags.WATER)) continue;
                seen.add(next);
                open.add(next);
            }
        }
        return seen.size();
    }
}
