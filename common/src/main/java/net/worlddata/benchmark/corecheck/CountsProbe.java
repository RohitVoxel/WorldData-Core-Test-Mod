package net.worlddata.benchmark.corecheck;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.wdc.core.api.WDC;
import net.wdc.core.api.request.BlockMatcher;
import net.wdc.core.api.request.BlockVisitor;
import net.wdc.core.api.request.WDCChunkResult;
import net.wdc.core.api.request.WDCHeightKind;
import net.wdc.core.api.request.WDCHeightmap;
import net.wdc.core.api.request.WDCLightResult;
import net.wdc.core.api.request.WDCSectionOccupancy;
import net.wdc.core.api.snapshot.WDCChunkSnapshot;
import net.wdc.core.api.spatial.WDCComposition;
import net.worlddata.benchmark.common.check.BlockHistogram;
import net.worlddata.benchmark.common.check.BlockNameTable;
import net.worlddata.benchmark.common.check.ChangeLedger;
import net.worlddata.benchmark.common.check.CountsRecorder;
import net.worlddata.benchmark.common.check.CountsScope;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

final class CountsProbe {

    private static final WDCHeightKind[] KINDS = WDCHeightKind.values();
    private static final Heightmap.Types[] VANILLA_KINDS = vanillaKinds();
    private static final int MAX_NAMES = 192;
    private static final int LIGHT_SAMPLES = 12;
    private static final int PREVIOUS_SECTIONS = 512;
    private static final int MAX_EXAMPLES = 5;
    private static final long FNV_OFFSET = 0xCBF29CE484222325L;
    private static final long FNV_PRIME = 0x100000001B3L;

    private static final class Counter {
        long[] values = new long[256];

        void add(int index) {
            if (index >= values.length) values = Arrays.copyOf(values, Math.max(index + 1, values.length * 2));
            values[index]++;
        }

        void add(int index, long amount) {
            if (index >= values.length) values = Arrays.copyOf(values, Math.max(index + 1, values.length * 2));
            values[index] += amount;
        }

        void addAll(Counter other) {
            for (int i = 0; i < other.values.length; i++) if (other.values[i] != 0L) add(i, other.values[i]);
        }

        long[] trimmed(int size) {
            return Arrays.copyOf(values, Math.max(size, 0));
        }
    }

    private record SectionKey(long chunk, int slot) {}

    private static final class Visits implements BlockVisitor {
        long count;

        @Override
        public boolean visit(int x, int y, int z, int stateId, String blockId) {
            count++;
            return true;
        }
    }

    private final ServerLevel level;
    private final String dimension;
    private final CountsRecorder recorder;
    private final BlockNameTable names = new BlockNameTable();
    private final int minBuild;
    private final int maxBuild;
    private final int minSection;
    private final int noData;
    private final Map<SectionKey, long[]> previous = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<SectionKey, long[]> eldest) {
            return size() > PREVIOUS_SECTIONS;
        }
    };
    private final WDCComposition composition = new WDCComposition();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final Visits visits = new Visits();
    private int[] minecraftIndex = new int[0];
    private int[] coreIndex = new int[0];
    private int knownStateCount = -1;
    private BlockHistogram lastMinecraft = new BlockHistogram();

    CountsProbe(ServerLevel level, String dimension, CountsRecorder recorder) {
        this.level = level;
        this.dimension = dimension;
        this.recorder = recorder;
        this.minBuild = level.getMinBuildHeight();
        this.maxBuild = level.getMaxBuildHeight();
        this.minSection = minBuild >> 4;
        this.noData = names.intern("<no data>");
        for (WDCHeightKind kind : KINDS) recorder.markHeightMapSoft(kind.name());
    }

    private static Heightmap.Types[] vanillaKinds() {
        Heightmap.Types[] types = new Heightmap.Types[KINDS.length];
        for (int i = 0; i < KINDS.length; i++) types[i] = Heightmap.Types.valueOf(KINDS[i].name());
        return types;
    }

    BlockHistogram lastMinecraft() {
        return lastMinecraft;
    }

    void sample(CountsScope scope, int centerX, int centerZ, int focusSectionY, BlockPos focus) {
        int count = WDC.blocks().stateCount();
        if (count != knownStateCount) {
            Arrays.fill(coreIndex, -1);
            knownStateCount = count;
        }
        lastMinecraft = new BlockHistogram();
        for (int[] chunk : scope.chunks(centerX, centerZ)) sampleChunk(chunk[0], chunk[1], scope, focusSectionY, focus);
    }

    private void sampleChunk(int cx, int cz, CountsScope scope, int focusSectionY, BlockPos focus) {
        long chunkKey = ChangeLedger.key(cx, cz);
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        WDCChunkResult core = WDC.requests().chunk(dimension, cx, cz);
        boolean served = core.isUsable();
        recorder.chunkCoverage(cx, cz, chunk != null, served);
        if (chunk == null) {
            recorder.ledger().forget(chunkKey);
            return;
        }
        if (!served) return;
        LevelChunkSection[] sections = chunk.getSections();
        int from = 0;
        int to = sections.length - 1;
        if (!scope.allSections()) {
            from = focusSectionY - minSection;
            to = from;
            if (from < 0 || from >= sections.length) return;
        }
        recorder.chunkCompared();
        int slots = to - from + 1;
        String where = scope.allSections() ? "chunk (" + cx + ", " + cz + ")" : "section " + focusSectionY + " of chunk (" + cx + ", " + cz + ")";
        boolean heights = scope.heights();
        int[][] top = new int[heights ? KINDS.length : 0][256];
        for (int[] row : top) Arrays.fill(row, Integer.MIN_VALUE);
        WDCSectionOccupancy occupancy = core.occupancy();
        Counter minecraftTotal = new Counter();
        Counter coreTotal = new Counter();
        Counter[] minecraftSection = new Counter[slots];
        long[] hashes = new long[slots];
        long compared = 0L;
        long mismatched = 0L;
        List<String> examples = new ArrayList<>();
        for (int slot = 0; slot < slots; slot++) {
            LevelChunkSection section = sections[from + slot];
            if (section == null) continue;
            int sectionY = minSection + from + slot;
            Counter sectionCounter = new Counter();
            long hash = FNV_OFFSET;
            for (int ly = 0; ly < 16; ly++) {
                int y = (sectionY << 4) + ly;
                for (int lz = 0; lz < 16; lz++) {
                    int z = (cz << 4) + lz;
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState state = section.getBlockState(lx, ly, lz);
                        int globalId = Block.BLOCK_STATE_REGISTRY.getId(state);
                        int expected = minecraftName(globalId, state);
                        int x = (cx << 4) + lx;
                        int seen = coreName(core.stateIdAt(x, y, z));
                        hash = (hash ^ globalId) * FNV_PRIME;
                        sectionCounter.add(expected);
                        coreTotal.add(seen);
                        compared++;
                        if (expected != seen) {
                            mismatched++;
                            if (examples.size() < MAX_EXAMPLES) examples.add(x + " " + y + " " + z + " Minecraft " + names.name(expected) + ", Core " + names.name(seen));
                        }
                        if (heights && !state.isAir()) {
                            int column = lz * 16 + lx;
                            for (int k = 0; k < KINDS.length; k++) {
                                if (y > top[k][column] && opaque(k, state)) top[k][column] = y;
                            }
                        }
                    }
                }
            }
            hashes[slot] = hash;
            minecraftSection[slot] = sectionCounter;
            minecraftTotal.addAll(sectionCounter);
            if (occupancy != null) {
                boolean minecraftEmpty = section.hasOnlyAir();
                boolean coreEmpty = occupancy.isEmpty(sectionY);
                recorder.emptiness(minecraftEmpty == coreEmpty, () -> where + " section " + sectionY + " Minecraft " + (minecraftEmpty ? "empty" : "has blocks") + ", Core " + (coreEmpty ? "empty" : "has blocks"));
            }
        }
        BlockHistogram minecraftHistogram = BlockHistogram.of(names, minecraftTotal.values);
        BlockHistogram coreHistogram = BlockHistogram.of(names, coreTotal.values);
        for (String id : minecraftHistogram.ids()) lastMinecraft.add(id, minecraftHistogram.count(id));
        recorder.positions(compared, mismatched, examples);
        recorder.histogram(CountsRecorder.READ, where, minecraftHistogram, coreHistogram);

        long[] versionsBefore = new long[slots];
        for (int slot = 0; slot < slots; slot++) versionsBefore[slot] = WDC.versions().sectionVersion(level, cx, minSection + from + slot, cz);

        compareComposition(core, where, cx, cz, from, slots, minecraftHistogram);
        compareCounts(core, where, cx, cz, from, slots, scope, minecraftHistogram, coreHistogram);
        compareSnapshot(where, cx, cz, from, slots, sections, minecraftHistogram);
        if (heights) compareHeights(core, where, cx, cz, top);
        compareLight(where, cx, cz, from, slots, focus);

        long chunkVersion = WDC.versions().chunkVersion(level, cx, cz);
        recorder.chunkVersion(chunkKey, chunkVersion, () -> where + " chunk version fell to " + chunkVersion);
        for (int slot = 0; slot < slots; slot++) {
            if (minecraftSection[slot] == null || from + slot >= ChangeLedger.MAX_SECTIONS) continue;
            int sectionY = minSection + from + slot;
            long after = WDC.versions().sectionVersion(level, cx, sectionY, cz);
            if (after != versionsBefore[slot]) recorder.noticedByVerifiedRead();
            long[] now = minecraftSection[slot].trimmed(names.size());
            long[] before = previous.put(new SectionKey(chunkKey, from + slot), now);
            long net = before == null ? 0L : netChange(before, now);
            ChangeLedger.Verdict verdict = recorder.sectionVersion(chunkKey, from + slot, hashes[slot], after,
                    () -> where + " section " + sectionY + " changed (at least " + net + " block ids differ from the previous sample) but its Core version stayed " + after);
            if (verdict == ChangeLedger.Verdict.CHANGED_AND_MOVED || verdict == ChangeLedger.Verdict.CHANGED_NOT_MOVED) recorder.sectionChanged(net);
        }
    }

    private void compareComposition(WDCChunkResult core, String where, int cx, int cz, int from, int slots, BlockHistogram minecraft) {
        Counter tally = new Counter();
        try {
            for (int slot = 0; slot < slots; slot++) {
                int minY = (minSection + from + slot) << 4;
                WDC.spatial().composition(level, cx << 4, minY, cz << 4, (cx << 4) + 15, minY + 15, (cz << 4) + 15, composition);
                for (int i = 0; i < composition.distinct; i++) tally.add(coreName(composition.stateIds[i]), composition.counts[i]);
            }
        } catch (IllegalArgumentException rejected) {
            recorder.parity().compare(CountsRecorder.COMPOSITION, false, () -> where + ": Core rejected the box: " + rejected.getMessage());
            return;
        }
        recorder.histogram(CountsRecorder.COMPOSITION, where, minecraft, BlockHistogram.of(names, tally.values));
    }

    private void compareCounts(WDCChunkResult core, String where, int cx, int cz, int from, int slots, CountsScope scope, BlockHistogram minecraft, BlockHistogram coreRead) {
        List<String> checked = new ArrayList<>();
        for (Map.Entry<String, Long> entry : minecraft.top(MAX_NAMES)) checked.add(entry.getKey());
        for (String id : coreRead.ids()) if (checked.size() < MAX_NAMES + 16 && !checked.contains(id)) checked.add(id);
        BlockHistogram expected = new BlockHistogram();
        BlockHistogram counted = new BlockHistogram();
        int minY = (minSection + from) << 4;
        int maxY = ((minSection + from + slots) << 4) - 1;
        for (String id : checked) {
            expected.add(id, minecraft.count(id));
            if (scope.allSections()) {
                counted.add(id, core.countBlocksByName(id));
            } else {
                visits.count = 0L;
                core.scanBox(BlockMatcher.ofBlock(id), cx << 4, minY, cz << 4, (cx << 4) + 15, maxY, (cz << 4) + 15, visits);
                counted.add(id, visits.count);
            }
        }
        recorder.histogram(scope.allSections() ? CountsRecorder.COUNT_BY_NAME : CountsRecorder.SCAN_BOX, where, expected, counted);
    }

    private void compareSnapshot(String where, int cx, int cz, int from, int slots, LevelChunkSection[] sections, BlockHistogram minecraft) {
        WDCChunkSnapshot snapshot = WDC.snapshot(level, cx, cz);
        if (snapshot == null) {
            recorder.parity().compare(CountsRecorder.SNAPSHOT, false, () -> where + ": Core gave no snapshot of a chunk Minecraft holds");
            return;
        }
        Counter tally = new Counter();
        for (int slot = 0; slot < slots; slot++) {
            if (sections[from + slot] == null) continue;
            int baseY = (minSection + from + slot) << 4;
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) tally.add(coreName(snapshot.stateIdAt((cx << 4) + lx, baseY + ly, (cz << 4) + lz)));
                }
            }
        }
        recorder.histogram(CountsRecorder.SNAPSHOT, where, minecraft, BlockHistogram.of(names, tally.values));
    }

    private void compareHeights(WDCChunkResult core, String where, int cx, int cz, int[][] top) {
        WDCHeightmap heightmap = core.heightmap();
        if (heightmap == null) {
            for (WDCHeightKind kind : KINDS) {
                recorder.parity().add(CountsRecorder.heightScanCategory(kind.name()), 0L, 0L);
                recorder.parity().add(CountsRecorder.heightMapCategory(kind.name()), 0L, 0L);
            }
            return;
        }
        for (int k = 0; k < KINDS.length; k++) {
            String kind = KINDS[k].name();
            for (int lz = 0; lz < 16; lz++) {
                for (int lx = 0; lx < 16; lx++) {
                    int scanned = top[k][lz * 16 + lx];
                    int coreTop = heightmap.topY(lx, lz, KINDS[k]);
                    boolean empty = scanned == Integer.MIN_VALUE;
                    boolean equal = empty ? coreTop == WDCHeightmap.UNKNOWN : coreTop == scanned;
                    int column = lx;
                    int row = lz;
                    recorder.heightScan(kind, equal, () -> where + " column " + column + "," + row + " block scan " + (empty ? "empty" : scanned) + ", Core " + (coreTop == WDCHeightmap.UNKNOWN ? "unknown" : coreTop));
                    int vanilla = level.getHeight(VANILLA_KINDS[k], (cx << 4) + lx, (cz << 4) + lz);
                    int implied = empty ? minBuild : scanned + 1;
                    recorder.heightMap(kind, vanilla == implied, () -> where + " column " + column + "," + row + " Minecraft heightmap " + vanilla + ", block scan implies " + implied);
                }
            }
        }
    }

    private void compareLight(String where, int cx, int cz, int from, int slots, BlockPos focus) {
        int baseY = (minSection + from) << 4;
        int span = slots * 16;
        for (int i = 0; i <= LIGHT_SAMPLES; i++) {
            int x;
            int y;
            int z;
            if (i == LIGHT_SAMPLES) {
                if (focus == null || focus.getX() >> 4 != cx || focus.getZ() >> 4 != cz || focus.getY() < baseY || focus.getY() >= baseY + span) continue;
                x = focus.getX();
                y = focus.getY();
                z = focus.getZ();
            } else {
                x = (cx << 4) + (i * 5 + 3) % 16;
                z = (cz << 4) + (i * 11 + 7) % 16;
                y = baseY + (i * 53 + 9) % span;
            }
            lightAt(where, x, y, z);
        }
    }

    private void lightAt(String where, int x, int y, int z) {
        WDCLightResult light = WDC.light().read(dimension, x, y, z);
        if (!light.isPresent()) {
            recorder.parity().add(CountsRecorder.LIGHT, 0L, 0L);
            return;
        }
        cursor.set(x, y, z);
        int sky = level.getBrightness(LightLayer.SKY, cursor);
        int block = level.getBrightness(LightLayer.BLOCK, cursor);
        int coreSky = light.info().skyLight();
        int coreBlock = light.info().blockLight();
        recorder.light(sky == coreSky && block == coreBlock, () -> where + " at " + x + " " + y + " " + z + " Minecraft sky " + sky + " block " + block + ", Core sky " + coreSky + " block " + coreBlock);
    }

    List<String> standing(BlockPos at) {
        List<String> lines = new ArrayList<>();
        int cx = at.getX() >> 4;
        int cz = at.getZ() >> 4;
        WDCChunkResult core = WDC.requests().chunk(dimension, cx, cz);
        if (!core.isUsable()) {
            lines.add("Standing at " + at.getX() + " " + at.getY() + " " + at.getZ() + ": Core does not serve this chunk");
            return lines;
        }
        String[] where = {"below your feet", "at your feet", "at your head"};
        for (int dy = -1; dy <= 1; dy++) {
            cursor.set(at.getX(), at.getY() + dy, at.getZ());
            BlockState state = level.getBlockState(cursor);
            String expected = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            int stateId = core.stateIdAt(at.getX(), at.getY() + dy, at.getZ());
            String seen = stateId < 0 ? "<no data>" : WDC.blocks().blockIdOf(stateId);
            boolean equal = expected.equals(seen);
            int slot = dy + 1;
            recorder.parity().compare("block around your position, Core against Minecraft", equal, () -> where[slot] + ": Minecraft " + expected + ", Core " + seen);
            lines.add("Block " + where[slot] + ": Minecraft " + expected + ", Core " + seen + (equal ? "" : "  <-- DIFFERENT"));
        }
        cursor.set(at.getX(), at.getY(), at.getZ());
        WDCLightResult light = WDC.light().read(dimension, at.getX(), at.getY(), at.getZ());
        if (light.isPresent()) {
            int sky = level.getBrightness(LightLayer.SKY, cursor);
            int block = level.getBrightness(LightLayer.BLOCK, cursor);
            int coreSky = light.info().skyLight();
            int coreBlock = light.info().blockLight();
            boolean equal = sky == coreSky && block == coreBlock;
            recorder.parity().compare(CountsRecorder.LIGHT, equal, () -> "at your position Minecraft sky " + sky + " block " + block + ", Core sky " + coreSky + " block " + coreBlock);
            lines.add("Light at your position: Minecraft sky " + sky + " block " + block + ", Core sky " + coreSky + " block " + coreBlock + (equal ? "" : "  <-- DIFFERENT"));
        }
        return lines;
    }

    private static long netChange(long[] before, long[] now) {
        long sum = 0L;
        int length = Math.max(before.length, now.length);
        for (int i = 0; i < length; i++) {
            long a = i < before.length ? before[i] : 0L;
            long b = i < now.length ? now[i] : 0L;
            sum += Math.abs(a - b);
        }
        return sum / 2L;
    }

    private static boolean opaque(int kind, BlockState state) {
        Predicate<BlockState> predicate = VANILLA_KINDS[kind].isOpaque();
        return predicate.test(state);
    }

    private int minecraftName(int globalId, BlockState state) {
        if (globalId < 0) return names.intern("<unregistered state>");
        if (globalId >= minecraftIndex.length) {
            int old = minecraftIndex.length;
            minecraftIndex = Arrays.copyOf(minecraftIndex, Math.max(globalId + 1, old * 2 + 1024));
            Arrays.fill(minecraftIndex, old, minecraftIndex.length, -1);
        }
        int known = minecraftIndex[globalId];
        if (known >= 0) return known;
        int index = names.intern(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        minecraftIndex[globalId] = index;
        return index;
    }

    private int coreName(int stateId) {
        if (stateId < 0) return noData;
        if (stateId >= coreIndex.length) {
            int old = coreIndex.length;
            coreIndex = Arrays.copyOf(coreIndex, Math.max(stateId + 1, old * 2 + 1024));
            Arrays.fill(coreIndex, old, coreIndex.length, -1);
        }
        int known = coreIndex[stateId];
        if (known >= 0) return known;
        String id = WDC.blocks().blockIdOf(stateId);
        int index = names.intern(id == null || id.isEmpty() ? "<unknown state " + stateId + ">" : id);
        coreIndex[stateId] = index;
        return index;
    }
}
