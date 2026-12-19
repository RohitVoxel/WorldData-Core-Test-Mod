package net.worlddata.benchmark.coreintegration;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.wdc.core.api.WDC;
import net.wdc.core.api.acoustics.MaterialWeights;
import net.wdc.core.api.acoustics.OcclusionResult;
import net.wdc.core.api.acoustics.RoomProbeResult;
import net.wdc.core.api.environment.EnclosureMetrics;
import net.wdc.core.api.environment.PrecipitationGrid;
import net.wdc.core.api.environment.SurroundingsSummary;
import net.wdc.core.api.maps.ChunkSliceBuffer;
import net.wdc.core.api.maps.ChunkSurfaceBuffer;
import net.wdc.core.api.maps.LineSampleBuffer;
import net.wdc.core.api.maps.SliceAxis;
import net.wdc.core.api.maps.SurfaceOptions;
import net.wdc.core.api.navigation.NavFlags;
import net.wdc.core.api.network.PipeNetwork;
import net.wdc.core.api.network.PipePath;
import net.wdc.core.api.physics.BlastResult;
import net.wdc.core.api.physics.BuoyancyResult;
import net.wdc.core.api.physics.ColliderBuffer;
import net.wdc.core.api.physics.SupportResult;
import net.wdc.core.api.request.BlockMatcher;
import net.wdc.core.api.request.BlockMatchers;
import net.wdc.core.api.request.BlockVisitor;
import net.wdc.core.api.request.WDCBlockFilter;
import net.wdc.core.api.request.WDCChunkResult;
import net.wdc.core.api.request.WDCHeightKind;
import net.wdc.core.api.snapshot.WDCRegionSnapshot;
import net.wdc.core.api.spatial.AuraResult;
import net.wdc.core.api.spatial.AuraRules;
import net.wdc.core.api.spatial.CuboidReport;
import net.wdc.core.api.spatial.FloodResult;
import net.wdc.core.api.spatial.FluidCounts;
import net.wdc.core.api.spatial.ImmovableReport;
import net.wdc.core.api.spatial.NextMatch;
import net.wdc.core.api.spatial.PiercingHitBuffer;
import net.wdc.core.api.spatial.PoolMetrics;
import net.wdc.core.api.spatial.RaycastResult;
import net.wdc.core.api.spatial.ScanCursor;
import net.wdc.core.api.spatial.ScanShape;
import net.wdc.core.api.spatial.ScanStep;
import net.wdc.core.api.spatial.SpawnCandidates;
import net.wdc.core.api.spatial.SpawnOptions;
import net.wdc.core.api.spatial.StructureReport;
import net.wdc.core.api.spatial.SymmetryMode;
import net.wdc.core.api.spatial.SymmetryResult;
import net.wdc.core.api.spatial.WDCComposition;
import net.wdc.core.api.spatial.WDCMaterialTally;
import net.wdc.core.api.spatial.WDCRegionPalette;
import net.wdc.core.api.spatial.WDCTemplate;
import net.wdc.core.api.spatial.WaterColumn;
import net.wdc.core.api.spatial.WorkTargets;
import net.wdc.core.api.spatial.WorkstationHits;
import net.wdc.core.api.structures.StructureHits;
import net.wdc.core.api.terrain.ClearanceReport;
import net.wdc.core.api.terrain.FootprintMetrics;
import net.wdc.core.api.terrain.SafeSpotOptions;
import net.wdc.core.api.terrain.SafeSpotResult;
import net.wdc.core.api.terrain.SiteResult;
import net.wdc.core.api.terrain.SurfaceSpot;
import net.wdc.core.api.world.LocateResult;
import net.worlddata.benchmark.common.apispeed.ApiCall;
import net.worlddata.benchmark.common.apispeed.ApiSpots;
import net.worlddata.benchmark.common.apispeed.AsyncCall;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

final class CoreApiCases {

    private static final class Counter implements BlockVisitor {
        long count;

        @Override
        public boolean visit(int x, int y, int z, int stateId, String blockId) {
            count++;
            return true;
        }
    }

    private static final class Lazy<T> implements Supplier<T> {
        private final Supplier<T> source;
        private T value;

        Lazy(Supplier<T> source) {
            this.source = source;
        }

        @Override
        public T get() {
            if (value == null) value = source.get();
            return value;
        }
    }

    private final Map<String, ApiCall> calls = new HashMap<>();
    private final ServerLevel level;
    private final String dimension;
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
    private final Counter counter = new Counter();
    private final Lazy<WDCChunkResult> chunk;
    private final Lazy<WDCRegionSnapshot> region;

    private CoreApiCases(ServerLevel level, String dimension, ApiSpots spots) {
        this.level = level;
        this.dimension = dimension;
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
        this.chunk = new Lazy<>(() -> WDC.requests().chunk(dimension, cx, cz));
        this.region = new Lazy<>(() -> WDC.regionSnapshot(level, cx, cz, 1));
    }

    static Map<String, ApiCall> create(ServerLevel level, String dimension, ApiSpots spots) {
        CoreApiCases cases = new CoreApiCases(level, dimension, spots);
        cases.air();
        cases.light();
        cases.matchersAndBlocks();
        cases.chunkAndVersions();
        cases.spatial();
        cases.search();
        cases.raysAndMaps();
        cases.surroundings();
        cases.worldAndTerrain();
        cases.networkAndEntities();
        cases.physics();
        cases.navigation();
        cases.machines();
        cases.locate();
        cases.regionSnapshots();
        cases.regionPhysicsAndNavigation();
        return cases.calls;
    }

    private void add(String name, ApiCall call) {
        calls.put(name, call);
    }

    private void air() {
        add("isAirAt", i -> chunk.get().isAirAt(s.x(i), s.y(i), s.z(i)) ? 1L : 0L);
        add("isNonAirAt", i -> chunk.get().isNonAirAt(s.x(i), s.y(i), s.z(i)) ? 1L : 0L);
        add("hasAirBlock", i -> chunk.get().hasAirBlock() ? 1L : 0L);
        add("countAirBlocks", i -> chunk.get().countAirBlocks());
        add("findAirBlocks", i -> chunk.get().findAirBlocks().size());
        add("visitAirBlocks", i -> {
            chunk.get().visitAirBlocks(counter);
            return counter.count;
        });
        add("countAirBox", i -> chunk.get().countAirBox(minX, minY, minZ, maxX, maxY, maxZ));
        add("scanAirBox", i -> chunk.get().scanAirBox(minX, minY, minZ, maxX, maxY, maxZ, counter));
        add("spatialHasAirBlock", i -> WDC.spatial().hasAirBlock(dimension, minX, minY, minZ, maxX, maxY, maxZ) ? 1L : 0L);
        add("spatialCountAirBlocks", i -> WDC.spatial().countAirBlocks(dimension, minX, minY, minZ, maxX, maxY, maxZ));
        add("spatialFindAirBlocks", i -> WDC.spatial().findAirBlocks(dimension, minX, minY, minZ, maxX, maxY, maxZ, 4096).size());
        add("spatialVisitAirBlocks", i -> WDC.spatial().visitAirBlocks(dimension, minX, minY, minZ, maxX, maxY, maxZ, counter).visited());
    }

    private void light() {
        add("lightPackedAt", i -> WDC.light().lightPackedAt(level, s.x(i), s.y(i), s.z(i)));
        add("skyLightAt", i -> WDC.light().skyLightAt(level, s.x(i), s.y(i), s.z(i)));
        add("blockLightAt", i -> WDC.light().blockLightAt(level, s.x(i), s.y(i), s.z(i)));
        add("lightPackedAtByDimension", i -> WDC.light().lightPackedAt(dimension, s.x(i), s.y(i), s.z(i)));
        int[] positions = new int[64 * 3];
        for (int i = 0; i < 64; i++) {
            positions[i * 3] = s.x(i);
            positions[i * 3 + 1] = s.y(i);
            positions[i * 3 + 2] = s.z(i);
        }
        int[] packed = new int[64];
        add("batchPacked", i -> WDC.light().batchPacked(level, positions, 64, packed));
        int[] box = new int[16 * 16 * 16];
        add("readBox", i -> WDC.light().readBox(level, minX, minY, minZ, maxX, maxY, maxZ, box));
    }

    private void matchersAndBlocks() {
        add("ofProperty", i -> BlockMatcher.ofProperty("waterlogged", "true").isNone() ? 0L : 1L);
        add("ofPropertyAtLeast", i -> BlockMatcher.ofPropertyAtLeast("age", 3).isNone() ? 0L : 1L);
        add("matchesAtWaterlogged", i -> chunk.get().matchesAt(s.x(i), s.y(i), s.z(i), BlockMatchers.WATERLOGGED) ? 1L : 0L);
        add("countWaterlogged", i -> chunk.get().countBlocks(BlockMatchers.WATERLOGGED));
        add("countPowered", i -> chunk.get().countBlocks(BlockMatchers.POWERED));
        add("countMatureCrops", i -> chunk.get().countBlocks(BlockMatchers.MATURE_CROPS));
        Map<String, String> lit = Map.of("lit", "true");
        add("stateIdOfProperties", i -> WDC.blocks().stateIdOf("minecraft:redstone_lamp", lit));
        Lazy<Integer> lamp = new Lazy<>(() -> WDC.blocks().stateIdOf("minecraft:redstone_lamp", lit));
        add("propertiesOf", i -> WDC.blocks().propertiesOf(lamp.get()).size());
        Lazy<int[]> stone = new Lazy<>(() -> WDC.blocks().stateIdsOfBlock("minecraft:stone"));
        add("filterOfStateIds", i -> WDC.blocks().filterOfStateIds(stone.get()).hashCode());
        long[] packed = new long[16];
        for (int i = 0; i < packed.length; i++) packed[i] = BlockPos.asLong(s.x(i), s.y(i), s.z(i));
        BlockEntity[] endpoints = new BlockEntity[packed.length * 6];
        add("collectNeighborBlockEntities", i -> WDC.blocks().collectNeighborBlockEntities(level, packed, packed.length, endpoints));
    }

    private void chunkAndVersions() {
        add("biome", i -> chunk.get().biome() == null ? 0L : 1L);
        add("raw", i -> chunk.get().raw() == null ? 0L : 1L);
        add("blockIndex", i -> chunk.get().blockIndex().stateIdAt(s.x(i) & 15, s.z(i) & 15, s.y(i)));
        add("occupancy", i -> chunk.get().occupancy().isEmpty(s.y(i) >> 4) ? 1L : 0L);
        add("scanBox", i -> chunk.get().scanBox(BlockMatchers.SOLID, minX, minY, minZ, maxX, maxY, maxZ, counter));
        add("sectionVersion", i -> WDC.versions().sectionVersion(level, cx, s.y(i) >> 4, cz));
        add("hasChunkChangedSince", i -> WDC.versions().hasChunkChangedSince(level, cx, cz, 0L) ? 1L : 0L);
        add("hasSectionChanged", i -> WDC.versions().hasSectionChanged(level, s.x(i), s.y(i), s.z(i), 0L) ? 1L : 0L);
        long[] seen = new long[16];
        add("hasBoxChangedSince", i -> WDC.versions().hasBoxChangedSince(level, minX, minY, minZ, maxX, maxY, maxZ, seen) ? 1L : 0L);
        add("levelUnloadEpoch", i -> WDC.versions().levelUnloadEpoch());
        add("invalidateSection", i -> WDC.versions().invalidateSection(level, cx, py >> 4, cz) ? 1L : 0L);
        add("invalidateChunk", i -> WDC.versions().invalidateChunk(level, cx, cz) ? 1L : 0L);
    }

    private void spatial() {
        add("summarizeBox", i -> WDC.spatial().summarizeBox(dimension, minX, minY, minZ, maxX, maxY, maxZ).hashCode());
        add("peekingSummarizeBox", i -> WDC.spatial().peeking().summarizeBox(dimension, minX, minY, minZ, maxX, maxY, maxZ).hashCode());
        add("summarizeSphere", i -> WDC.spatial().summarizeSphere(dimension, px, py, pz, 8).hashCode());
        Lazy<WDCBlockFilter> stoneFilter = new Lazy<>(() -> WDC.blocks().filterOfStateIds(WDC.blocks().stateIdsOfBlock("minecraft:stone")));
        add("visitBox", i -> WDC.spatial().visitBox(dimension, minX, minY, minZ, maxX, maxY, maxZ, stoneFilter.get(), counter).visited());
        add("visitSphere", i -> WDC.spatial().visitSphere(dimension, px, py, pz, 8, stoneFilter.get(), counter).visited());
        add("visitColumn", i -> WDC.spatial().visitColumn(dimension, s.x(i), s.z(i), s.minBuildHeight(), s.maxBuildHeight() - 1, counter).visited());
        add("scanSphereNearestFirst", i -> WDC.spatial().scanSphereNearestFirst(level, px, py, pz, 8, BlockMatchers.LOGS, (x, y, z, id, d) -> true).visited());
        add("findBorderTransitions", i -> WDC.spatial().findBorderTransitions(level, cx, cz, BlockMatchers.AIR, BlockMatchers.SOLID, (x, y, z, a, face, b) -> true).visited());
        WDCComposition composition = new WDCComposition();
        add("composition", i -> WDC.spatial().composition(level, minX, minY, minZ, maxX, maxY, maxZ, composition).distinct);
        WDCMaterialTally tally = new WDCMaterialTally();
        add("tallyMaterials", i -> WDC.spatial().tallyMaterials(level, minX, minY, minZ, maxX, maxY, maxZ, false, tally).hashCode());
        add("diffSnapshot", i -> WDC.spatial().diff(level, region.get(), minX, minY, minZ, maxX, maxY, maxZ, (x, y, z, a, b) -> true).different());
        Lazy<WDCRegionPalette> pattern = new Lazy<>(() -> WDC.spatial().captureRegionPalette(level, minX, minY, minZ, maxX, maxY, maxZ));
        add("diffPalette", i -> WDC.spatial().diff(level, pattern.get(), (x, y, z, a, b) -> true).different());
        NextMatch next = new NextMatch();
        add("findNextMatching", i -> WDC.spatial().findNextMatching(level, minX, minY, minZ, maxX, maxY, maxZ, BlockMatchers.SOLID, 0L, next).hashCode());
        add("resumableCursor", i -> WDC.spatial().resumableCursor(minX, minY, minZ, maxX, maxY, maxZ, BlockMatchers.SOLID).volume());
        ScanStep step = new ScanStep();
        ScanCursor[] cursor = new ScanCursor[1];
        add("advanceCursor", i -> {
            if (cursor[0] == null || cursor[0].done()) cursor[0] = WDC.spatial().resumableCursor(minX, minY, minZ, maxX, maxY, maxZ, BlockMatchers.SOLID);
            WDC.spatial().advanceCursor(level, cursor[0], 512L, 512, (x, y, z, id) -> true, step);
            return cursor[0].position();
        });
        ScanShape sphere = ScanShape.sphere(px, py, pz, 6);
        add("scanShape", i -> WDC.spatial().scanShape(level, sphere, BlockMatchers.SOLID, (x, y, z, id) -> true).visited());
        add("captureRegionPalette", i -> WDC.spatial().captureRegionPalette(level, minX, minY, minZ, maxX, maxY, maxZ).paletteSize());
        add("visitBoxShell", i -> WDC.spatial().visitBoxShell(level, minX, minY, minZ, maxX, maxY, maxZ, 1, BlockMatchers.SOLID, (x, y, z, id) -> true).visited());
    }

    private void search() {
        FloodResult flood = new FloodResult();
        add("floodFill", i -> {
            WDC.spatial().floodFill(level, px, py, pz, BlockMatchers.AIR, FloodResult.FACES, 512, (x, y, z, id, depth) -> true, flood);
            return flood.count();
        });
        FloodResult vein = new FloodResult();
        add("floodFillVein", i -> {
            WDC.spatial().floodFillVein(level, px, s.clamp(py - 1), pz, BlockMatchers.SOLID, 256, vein);
            return vein.count();
        });
        FloodResult drain = FloodResult.collecting();
        add("findFluidDrainOrder", i -> {
            WDC.spatial().findFluidDrainOrder(level, s.waterX(), s.waterY(), s.waterZ(), false, 256, drain);
            return drain.count();
        });
        StructureReport structure = new StructureReport();
        add("scanConnectedStructure", i -> WDC.spatial().scanConnectedStructure(level, px, s.clamp(py - 1), pz, BlockMatchers.SOLID, FloodResult.FACES, 512, structure).hashCode());
        WDCTemplate template = WDCTemplate.builder(2, 2, 1)
                .set(0, 0, 0, BlockMatchers.SOLID)
                .set(1, 0, 0, BlockMatchers.SOLID)
                .set(0, 1, 0, BlockMatchers.AIR)
                .set(1, 1, 0, BlockMatchers.SOLID)
                .build();
        add("matchTemplate", i -> WDC.spatial().matchTemplate(level, template, minX, minY, minZ, maxX, maxY, maxZ, 16, (x, y, z, o) -> true).visited());
        add("matchPatternRotated", i -> WDC.spatial().matchPatternRotated(level, template, minX, minY, minZ, maxX, maxY, maxZ, true, 16, (x, y, z, o) -> true).visited());
        AuraRules rules = AuraRules.builder().add(BlockMatchers.LOGS, 1.0).add(BlockMatchers.FOLIAGE, 0.5).build();
        AuraResult aura = new AuraResult();
        add("weightedAuraScore", i -> WDC.spatial().weightedAuraScore(level, px, py, pz, 8, rules, aura).hashCode());
        SymmetryResult symmetry = new SymmetryResult();
        add("checkSymmetry", i -> WDC.spatial().checkSymmetry(level, minX, minY, minZ, maxX, s.clamp(minY + 7), maxZ, SymmetryMode.MIRROR_X, true, symmetry).hashCode());
        CuboidReport cuboid = new CuboidReport();
        add("validateCuboid", i -> WDC.spatial().validateCuboid(level, px - 2, s.clamp(py - 1), pz - 2, px + 2, s.clamp(py + 3), pz + 2, 1,
                BlockMatchers.SOLID, BlockMatchers.SOLID, BlockMatchers.AIR, cuboid).hashCode());
        ImmovableReport immovable = new ImmovableReport();
        add("auditRegionImmovables", i -> WDC.spatial().auditRegionImmovables(level, minX, minY, minZ, maxX, maxY, maxZ, immovable).hashCode());
        SpawnCandidates spawns = new SpawnCandidates();
        SpawnOptions options = SpawnOptions.defaults();
        add("findSpawnCandidates", i -> WDC.spatial().findSpawnCandidates(level, px, py, pz, 8, options, 32, spawns).hashCode());
        double[] targets = targets(32);
        byte[] clear = new byte[32];
        add("checkLineOfSightBatch", i -> WDC.spatial().checkLineOfSightBatch(level, px + 0.5, py + 1.6, pz + 0.5, targets, 32, BlockMatchers.SOLID, 48.0, clear));
    }

    private double[] targets(int count) {
        double[] targets = new double[count * 3];
        for (int i = 0; i < count; i++) {
            double angle = i * (Math.PI * 2.0 / count);
            targets[i * 3] = px + 0.5 + Math.cos(angle) * 16.0;
            targets[i * 3 + 1] = py + 1.5;
            targets[i * 3 + 2] = pz + 0.5 + Math.sin(angle) * 16.0;
        }
        return targets;
    }

    private void raysAndMaps() {
        RaycastResult ray = new RaycastResult();
        add("raycast", i -> WDC.raycast(level, px + 0.5, py + 1.6, pz + 0.5, Math.cos(i * 0.37), -0.3, Math.sin(i * 0.37), 48.0,
                BlockMatchers.SOLID, ray) ? 1L : 0L);
        PiercingHitBuffer hits = new PiercingHitBuffer(64);
        add("raycastPiercing", i -> WDC.raycastPiercing(level, px + 0.5, py + 1.6, pz + 0.5, Math.cos(i * 0.37), -0.3, Math.sin(i * 0.37), 48.0,
                BlockMatchers.SOLID, BlockMatchers.FOLIAGE, 16, hits));
        ChunkSurfaceBuffer surface = new ChunkSurfaceBuffer();
        add("chunkSurface", i -> WDC.maps().chunkSurface(level, cx, cz, surface) ? surface.filledColumns : 0L);
        ChunkSliceBuffer slice = new ChunkSliceBuffer();
        add("chunkSlice", i -> WDC.maps().chunkSlice(level, cx, cz, py, 16, slice) ? 1L : 0L);
        int[] states = new int[256];
        add("sliceStates", i -> WDC.maps().sliceStates(level, cx, cz, SliceAxis.Y, py, states));
        int[] heights = new int[4096];
        int[] heightStates = new int[4096];
        add("heightGrid", i -> WDC.maps().heightGrid(level, minX - 16, minZ - 16, maxX + 16, maxZ + 16, 4, heights, heightStates));
        LineSampleBuffer line = new LineSampleBuffer(128);
        add("sampleLine", i -> WDC.maps().sampleLine(level, minX, minZ, minX + 63, minZ + 63, 4, line));
        add("visitExposedFaces", i -> WDC.maps().visitExposedFaces(level, cx, cz, (x, y, z, id, faces) -> true));
        int[] voxels = new int[12 * 12 * ((s.maxBuildHeight() - s.minBuildHeight() + 3) / 4 + 1)];
        add("downsample", i -> WDC.maps().downsample(level, cx - 1, cz - 1, cx + 1, cz + 1, 4, voxels).cells());
        int[] columns = new int[1 << 12];
        add("downsampleHeights", i -> WDC.maps().downsampleHeights(level, cx - 1, cz - 1, cx + 1, cz + 1, WDCHeightKind.WORLD_SURFACE, 4, columns).cells());
    }

    private void surroundings() {
        double eyeX = px + 0.5;
        double eyeY = py + 1.6;
        double eyeZ = pz + 0.5;
        RoomProbeResult room = new RoomProbeResult();
        add("probeRoom", i -> {
            WDC.acoustics().probeRoom(level, eyeX, eyeY, eyeZ, 32, 16.0, room);
            return room.hashCode();
        });
        MaterialWeights weights = MaterialWeights.uniform(0.5);
        OcclusionResult occlusion = new OcclusionResult();
        add("traceOcclusion", i -> {
            WDC.acoustics().traceOcclusion(level, s.x(i) + 0.5, s.y(i) + 0.5, s.z(i) + 0.5, eyeX, eyeY, eyeZ, weights, occlusion);
            return occlusion.hashCode();
        });
        SurroundingsSummary summary = new SurroundingsSummary();
        add("surroundings", i -> {
            WDC.environment().surroundings(level, px, py, pz, 8, summary);
            return summary.hashCode();
        });
        PrecipitationGrid rain = new PrecipitationGrid(8);
        add("precipitationSurfaceGrid", i -> {
            WDC.environment().precipitationSurfaceGrid(level, px, pz, 8, rain);
            return rain.hashCode();
        });
        add("caveCheck", i -> WDC.environment().caveCheck(level, s.x(i), s.y(i), s.z(i)).ordinal());
        EnclosureMetrics enclosure = new EnclosureMetrics();
        add("measureEnclosure", i -> {
            WDC.environment().measureEnclosure(level, px, py, pz, 8, 4096, enclosure);
            return enclosure.hashCode();
        });
        add("skyExposure", i -> (long) (WDC.environment().skyExposure(level, px, py, pz, 8) * 1000.0));
        add("isIndoors", i -> WDC.environment().isIndoors(level, s.x(i), s.y(i), s.z(i)) ? 1L : 0L);
    }

    private void worldAndTerrain() {
        add("biomeIdAt", i -> WDC.biomes().biomeIdAt(level, s.x(i), s.y(i), s.z(i)).length());
        add("biomeAt", i -> WDC.biomes().biomeAt(level, s.x(i), s.y(i), s.z(i)).hashCode());
        int[] quarts = new int[64];
        List<String> palette = new ArrayList<>();
        add("readQuarts", i -> {
            palette.clear();
            return WDC.biomes().readQuarts(level, minX >> 2, minY >> 2, minZ >> 2, 4, 4, 4, quarts, palette);
        });
        add("fluidAt", i -> WDC.fluids().fluidAt(level, s.x(i), s.y(i), s.z(i)).isWater() ? 1L : 0L);
        WaterColumn water = new WaterColumn();
        add("waterColumn", i -> {
            WDC.fluids().waterColumn(level, s.x(i), s.z(i), water);
            return water.hashCode();
        });
        FluidCounts fluids = new FluidCounts();
        add("fluidCounts", i -> {
            WDC.fluids().fluidCounts(level, minX, minY, minZ, maxX, maxY, maxZ, fluids);
            return fluids.fluid();
        });
        add("worldSnapshot", i -> WDC.world().snapshot(dimension).isPresent() ? 1L : 0L);
        add("classifyZone", i -> WDC.terrain().classifyZone(level, s.x(i), s.y(i), s.z(i)).ordinal());
        FootprintMetrics footprint = new FootprintMetrics();
        add("analyzeFootprint", i -> WDC.terrain().analyzeFootprint(level, minX, minZ, maxX, maxZ, footprint).hashCode());
        SiteResult site = new SiteResult();
        add("findFlatSite", i -> WDC.terrain().findFlatSite(level, px, pz, 24, 5, 5, 1, false, site).hashCode());
        ClearanceReport clearance = new ClearanceReport();
        add("checkBoxClearance", i -> WDC.terrain().checkBoxClearance(level, px - 1, s.clamp(py), pz - 1, px + 1, s.clamp(py + 2), pz + 1,
                BlockMatchers.SOLID, BlockMatchers.SOLID, clearance).hashCode());
        SurfaceSpot spot = new SurfaceSpot();
        add("findSurface", i -> WDC.terrain().findSurface(level, s.x(i), s.z(i), spot).groundY);
        SafeSpotResult safe = new SafeSpotResult();
        SafeSpotOptions safety = SafeSpotOptions.defaults();
        add("findSafeSpot", i -> WDC.terrain().findSafeSpot(level, px, py, pz, 8, safety, safe).hashCode());
    }

    private void networkAndEntities() {
        PipeNetwork network = new PipeNetwork();
        add("tracePipeTopology", i -> WDC.network().tracePipeTopology(level, px, s.clamp(py - 1), pz, BlockMatchers.SOLID, BlockMatchers.AIR, 256, network).hashCode());
        PipePath path = new PipePath();
        add("shortestPipePath", i -> WDC.network().shortestPipePath(level, px, s.clamp(py - 1), pz, px + 4, s.clamp(py - 1), pz + 4,
                BlockMatchers.SOLID, BlockMatchers.AIR, 1024, path).hashCode());
        StructureHits structures = new StructureHits();
        add("findLoadedInRadius", i -> WDC.structures().findLoadedInRadius(level, px, pz, 64, structures).hashCode());
        BlockMatcher every = BlockMatcher.all();
        add("findInBox", i -> WDC.blockEntities().findInBox(level, px - 16, s.clamp(py - 16), pz - 16, px + 15, s.clamp(py + 15), pz + 15,
                every, (x, y, z, id, type) -> true).visited());
        add("countInChunk", i -> WDC.blockEntities().countInChunk(level, cx, cz));
        add("countByTypeInBox", i -> WDC.blockEntities().countByTypeInBox(level, px - 16, s.clamp(py - 16), pz - 16, px + 15, s.clamp(py + 15), pz + 15,
                "minecraft:chest"));
        add("snapshotAsync", i -> completed(WDC.snapshotAsync(level, cx, cz).isDone()));
        add("regionSnapshotAsync", i -> completed(WDC.regionSnapshotAsync(level, cx, cz, 1).isDone()));
    }

    private static long completed(boolean done) {
        if (!done) throw new IllegalStateException("queued on the server thread instead of completing inline");
        return 1L;
    }

    private void regionSnapshots() {
        RaycastResult ray = new RaycastResult();
        add("regionRaycast", i -> WDC.raycast(region.get(), px + 0.5, py + 1.6, pz + 0.5, Math.cos(i * 0.37), -0.3, Math.sin(i * 0.37), 16.0,
                BlockMatchers.SOLID, ray) ? 1L : 0L);
        WDCMaterialTally tally = new WDCMaterialTally();
        add("regionTallyMaterials", i -> WDC.spatial().tallyMaterials(region.get(), minX, minY, minZ, maxX, maxY, maxZ, false, tally).hashCode());
        WDCComposition composition = new WDCComposition();
        add("regionComposition", i -> WDC.spatial().composition(region.get(), minX, minY, minZ, maxX, maxY, maxZ, composition).distinct);
        NextMatch next = new NextMatch();
        add("regionFindNextMatching", i -> WDC.spatial().findNextMatching(region.get(), minX, minY, minZ, maxX, maxY, maxZ, BlockMatchers.SOLID, 0L, next).hashCode());
        ScanShape sphere = ScanShape.sphere(px, py, pz, 6);
        add("regionScanShape", i -> WDC.spatial().scanShape(region.get(), sphere, BlockMatchers.SOLID, (x, y, z, id) -> true).visited());
        FloodResult flood = new FloodResult();
        add("regionFloodFill", i -> {
            WDC.spatial().floodFill(region.get(), px, py, pz, BlockMatchers.AIR, FloodResult.FACES, 512, (x, y, z, id, depth) -> true, flood);
            return flood.count();
        });
        CuboidReport cuboid = new CuboidReport();
        add("regionValidateCuboid", i -> WDC.spatial().validateCuboid(region.get(), px - 2, s.clamp(py - 1), pz - 2, px + 2, s.clamp(py + 3), pz + 2, 1,
                BlockMatchers.SOLID, BlockMatchers.SOLID, BlockMatchers.AIR, cuboid).hashCode());
        double[] targets = targets(32);
        byte[] clear = new byte[32];
        add("regionLineOfSight", i -> WDC.spatial().checkLineOfSightBatch(region.get(), px + 0.5, py + 1.6, pz + 0.5, targets, 32, BlockMatchers.SOLID, 16.0, clear));
        ChunkSurfaceBuffer surface = new ChunkSurfaceBuffer();
        add("regionChunkSurface", i -> WDC.maps().chunkSurface(region.get(), cx, cz, SurfaceOptions.DEFAULT, surface) ? surface.filledColumns : 0L);
        int[] heights = new int[4096];
        int[] heightStates = new int[4096];
        add("regionHeightGrid", i -> WDC.maps().heightGrid(region.get(), minX - 16, minZ - 16, maxX + 16, maxZ + 16, 4, WDCHeightKind.WORLD_SURFACE, heights, heightStates));
        RoomProbeResult room = new RoomProbeResult();
        add("regionProbeRoom", i -> {
            WDC.acoustics().probeRoom(region.get(), px + 0.5, py + 1.6, pz + 0.5, 32, 8.0, room);
            return room.hashCode();
        });
        SurroundingsSummary summary = new SurroundingsSummary();
        add("regionSurroundings", i -> {
            WDC.environment().surroundings(region.get(), px, py, pz, 8, summary);
            return summary.hashCode();
        });
        SurfaceSpot spot = new SurfaceSpot();
        add("regionFindSurface", i -> WDC.terrain().findSurface(region.get(), s.x(i), s.z(i), spot).groundY);
        add("regionFluidAt", i -> WDC.fluids().fluidAt(region.get(), s.x(i), s.y(i), s.z(i)).isWater() ? 1L : 0L);
    }

    private void physics() {
        ColliderBuffer colliders = new ColliderBuffer();
        add("collectBoxColliders", i -> {
            WDC.physics().collectBoxColliders(level, px - 2, s.clamp(py - 2), pz - 2, px + 3, s.clamp(py + 3), pz + 3, colliders);
            return colliders.count();
        });
        BuoyancyResult buoyancy = new BuoyancyResult();
        add("sampleBuoyancy", i -> {
            WDC.physics().sampleBuoyancy(level, s.waterX(), s.waterY() - 1, s.waterZ(), s.waterX() + 1, s.waterY() + 1, s.waterZ() + 1, buoyancy);
            return buoyancy.fluidCells;
        });
        SupportResult support = new SupportResult();
        add("findGroundSupport", i -> {
            WDC.physics().findGroundSupport(level, px + 0.2, pz + 0.2, px + 0.8, pz + 0.8, py, 4.0, support);
            return support.supportStateId;
        });
        BlastResult blast = new BlastResult();
        add("traceBlastRays", i -> {
            WDC.physics().traceBlastRays(level, px + 0.5, py + 0.5, pz + 0.5, 16.0, 4.0, blast);
            return blast.rays;
        });
    }

    private void navigation() {
        add("classifyNode", i -> WDC.navigation().classifyNode(level, s.x(i), py, s.z(i), 1.95, 0.6, NavFlags.PASS_DOORS));
        add("classifyNodeMask", i -> WDC.navigation().classifyNodeMask(level, s.x(i), py, s.z(i), 1.95, 0.6, NavFlags.PASS_DOORS));
        byte[] grid = new byte[16 * 4 * 16];
        add("fillPathGrid", i -> {
            WDC.navigation().fillPathGrid(level, minX, s.clamp(py - 1), minZ, 16, 4, 16, NavFlags.PASS_DOORS, grid);
            return grid[0];
        });
        add("canStepBetween", i -> WDC.navigation().canStepBetween(level, s.x(i), py, s.z(i), s.x(i) + 1, py, s.z(i), 1.0, 3.0, 1.95,
                NavFlags.PASS_DOORS));
    }

    private void machines() {
        add("neighborVersionStamp", i -> WDC.versions().neighborVersionStamp(level, px, py, pz));
        long[] masked = new long[8];
        add("changedSectionMask", i -> WDC.versions().changedSectionMask(level, minX, minY, minZ, maxX, maxY, maxZ, masked));
        long[] idle = new long[16];
        WorkTargets resting = new WorkTargets();
        add("findWorkTargetsIdle", i -> WDC.spatial().findWorkTargetsIfChanged(level, minX - 16, minY, minZ - 16, maxX + 16, maxY, maxZ + 16,
                BlockMatchers.LOGS, idle, 65536, resting).count);
        long[] stale = new long[16];
        WorkTargets working = new WorkTargets();
        add("findWorkTargetsChanged", i -> {
            Arrays.fill(stale, -2L);
            return WDC.spatial().findWorkTargetsIfChanged(level, minX - 16, minY, minZ - 16, maxX + 16, maxY, maxZ + 16,
                    BlockMatchers.LOGS, stale, 65536, working).count;
        });
        WorkstationHits stations = new WorkstationHits();
        add("findWorkstationsInRadius", i -> WDC.spatial().findWorkstationsInRadius(level, px, py, pz, 32, stations).found.size());
        add("solarExposure", i -> (long) (WDC.environment().solarExposure(level, s.x(i), py, s.z(i)) * 1000.0));
        PoolMetrics pool = new PoolMetrics();
        add("measurePool", i -> WDC.fluids().measurePool(level, s.waterX(), s.waterY(), s.waterZ(), 512, pool).cells);
    }

    private void locate() {
        add("locateBiomeAsync", new AsyncCall(i -> WDC.biomes().locateAsync(level, "minecraft:desert", px, py, pz, 1600), CoreApiCases::answer));
        add("locateStructureAsync", new AsyncCall(i -> WDC.structures().locateAsync(level, "#minecraft:village", px, pz, 64), CoreApiCases::answer));
    }

    private static String answer(Object result) {
        return result instanceof LocateResult located ? located.status.name() : String.valueOf(result);
    }

    private void regionPhysicsAndNavigation() {
        ColliderBuffer colliders = new ColliderBuffer();
        add("regionColliders", i -> {
            WDC.physics().collectBoxColliders(region.get(), px - 2, s.clamp(py - 2), pz - 2, px + 3, s.clamp(py + 3), pz + 3, colliders);
            return colliders.count();
        });
        BuoyancyResult buoyancy = new BuoyancyResult();
        add("regionBuoyancy", i -> {
            WDC.physics().sampleBuoyancy(region.get(), s.waterX(), s.waterY() - 1, s.waterZ(), s.waterX() + 1, s.waterY() + 1, s.waterZ() + 1,
                    buoyancy);
            return buoyancy.fluidCells;
        });
        SupportResult support = new SupportResult();
        add("regionGroundSupport", i -> {
            WDC.physics().findGroundSupport(region.get(), px + 0.2, pz + 0.2, px + 0.8, pz + 0.8, py, 4.0, support);
            return support.supportStateId;
        });
        BlastResult blast = new BlastResult();
        add("regionBlastRays", i -> {
            WDC.physics().traceBlastRays(region.get(), px + 0.5, py + 0.5, pz + 0.5, 12.0, 4.0, blast);
            return blast.rays;
        });
        add("regionClassifyNode", i -> WDC.navigation().classifyNode(region.get(), s.x(i), py, s.z(i), 1.95, 0.6, NavFlags.PASS_DOORS));
        byte[] grid = new byte[16 * 4 * 16];
        add("regionPathGrid", i -> {
            WDC.navigation().fillPathGrid(region.get(), minX, s.clamp(py - 1), minZ, 16, 4, 16, NavFlags.PASS_DOORS, grid);
            return grid[0];
        });
        add("regionCanStep", i -> WDC.navigation().canStepBetween(region.get(), s.x(i), py, s.z(i), s.x(i) + 1, py, s.z(i), 1.0, 3.0, 1.95,
                NavFlags.PASS_DOORS));
        add("regionSolarExposure", i -> (long) (WDC.environment().solarExposure(region.get(), s.x(i), py, s.z(i)) * 1000.0));
        PoolMetrics pool = new PoolMetrics();
        add("regionMeasurePool", i -> WDC.fluids().measurePool(region.get(), s.waterX(), s.waterY(), s.waterZ(), 512, pool).cells);
    }
}
