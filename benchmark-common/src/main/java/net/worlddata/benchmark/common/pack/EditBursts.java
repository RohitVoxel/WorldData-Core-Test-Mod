package net.worlddata.benchmark.common.pack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class EditBursts {

    public enum Trace {
        QUARRY_PLANE,
        REDSTONE_FLIP,
        CROSS_SEAM_TRAVERSAL,
        FLUID_CASCADE
    }

    public record Summary(
            long bursts,
            long skipped,
            long writes,
            long writeFailures,
            long regionMoved,
            long regionMissed,
            long versionBumped,
            long versionMissed,
            long changedDetected,
            long changedMissed,
            long immediateChecked,
            long immediateMismatches,
            long heightChecked,
            long heightMismatches,
            long snapshotChecked,
            long snapshotMismatches,
            long neighborhoodChecked,
            long neighborhoodMismatches,
            List<String> examples
    ) {
        public boolean clean() {
            return regionMissed == 0 && versionMissed == 0 && changedMissed == 0 && immediateMismatches == 0 && writeFailures == 0
                    && heightMismatches == 0 && snapshotMismatches == 0 && neighborhoodMismatches == 0;
        }
    }

    private static final int TRACE_RUN = 512;
    private static final int ARENA_CYCLE = 2048;
    private static final int MARKER_LAYER = 4;
    private static final int EXAMPLES_MAX = 8;

    private final WorldWriter writer;
    private final WorldReader reader;
    private final HotspotRegistry hotspots;
    private final int arenaY;
    private final long[] traceWrites = new long[Trace.values().length];
    private final List<String> examples = new ArrayList<>();
    private final int[] recentX = new int[PackConfig.EDIT_IMMEDIATE_SAMPLES];
    private final int[] recentY = new int[PackConfig.EDIT_IMMEDIATE_SAMPLES];
    private final int[] recentZ = new int[PackConfig.EDIT_IMMEDIATE_SAMPLES];
    private long bursts;
    private long skipped;
    private long writes;
    private long writeFailures;
    private long regionMoved;
    private long regionMissed;
    private long versionBumped;
    private long versionMissed;
    private long changedDetected;
    private long changedMissed;
    private long immediateChecked;
    private long immediateMismatches;
    private long heightChecked;
    private long heightMismatches;
    private long snapshotChecked;
    private long snapshotMismatches;
    private long neighborhoodChecked;
    private long neighborhoodMismatches;

    public EditBursts(WorldWriter writer, WorldReader reader, HotspotRegistry hotspots, int arenaY) {
        this.writer = writer;
        this.reader = reader;
        this.hotspots = hotspots;
        this.arenaY = arenaY;
    }

    public Trace traceOf(long writeIndex) {
        return Trace.values()[(int) ((writeIndex / TRACE_RUN) % Trace.values().length)];
    }

    public Outcome burst(long burstIndex) {
        if (writer == null || reader == null) return Outcome.UNAVAILABLE;
        long first = burstIndex * PackConfig.EDIT_BURST_WRITES;
        int cycle = cycleOf(first);
        int cx = hotspots.chunkX(cycle);
        int cz = hotspots.chunkZ(cycle);
        int minY = arenaY;
        int maxY = arenaY + PackConfig.ARENA_LAYERS - 1;
        long tokenBefore = reader.regionToken(cx, cz, minY, maxY);
        long versionBefore = reader.chunkVersion(cx, cz, minY, maxY);
        reader.changedChunks(cx - 1, cz - 1, cx + 1, cz + 1, minY, maxY);
        if (tokenBefore < 0L || versionBefore < 0L) {
            skipped++;
            return Outcome.UNLOADED;
        }
        int recent = 0;
        long failures = 0L;
        for (int i = 0; i < PackConfig.EDIT_BURST_WRITES - 1; i++) {
            long writeIndex = first + i;
            int[] cell = place(writeIndex, cycle);
            BlockCode code = codeOf(writeIndex, cycle);
            Outcome outcome = writer.write(cell[0], cell[1], cell[2], code);
            writes++;
            traceWrites[traceOf(writeIndex).ordinal()]++;
            if (outcome == Outcome.PASS) {
                recentX[recent % recentX.length] = cell[0];
                recentY[recent % recentY.length] = cell[1];
                recentZ[recent % recentZ.length] = cell[2];
                recent++;
            } else {
                failures++;
            }
        }
        int markerX = (cx << 4) + (int) (burstIndex % 16);
        int markerZ = (cz << 4) + 15;
        int markerY = arenaY + MARKER_LAYER;
        BlockCode marker = (burstIndex / 16) % 2 == 0 ? BlockCode.STONE : BlockCode.GLASS;
        Outcome markerOutcome = writer.write(markerX, markerY, markerZ, marker);
        writes++;
        if (markerOutcome == Outcome.PASS) {
            recentX[recent % recentX.length] = markerX;
            recentY[recent % recentY.length] = markerY;
            recentZ[recent % recentZ.length] = markerZ;
            recent++;
        } else {
            failures++;
        }
        writeFailures += failures;
        bursts++;
        long tokenAfter = reader.regionToken(cx, cz, minY, maxY);
        long versionAfter = reader.chunkVersion(cx, cz, minY, maxY);
        int changed = reader.changedChunks(cx - 1, cz - 1, cx + 1, cz + 1, minY, maxY);
        if (markerOutcome != Outcome.PASS) {
            return markerOutcome;
        }
        if (tokenAfter != tokenBefore) regionMoved++;
        else {
            regionMissed++;
            note("burst " + burstIndex + " region token unchanged chunk " + cx + "," + cz);
        }
        if (versionAfter != versionBefore && versionAfter >= 0L) versionBumped++;
        else {
            versionMissed++;
            note("burst " + burstIndex + " chunk version unchanged chunk " + cx + "," + cz);
        }
        if (changed >= 1) changedDetected++;
        else {
            changedMissed++;
            note("burst " + burstIndex + " no changed chunk reported near " + cx + "," + cz);
        }
        int checks = Math.min(recent, recentX.length);
        for (int i = 0; i < checks; i++) {
            String minecraft = writer.blockId(recentX[i], recentY[i], recentZ[i]);
            String seen = reader.blockIdAt(recentX[i], recentY[i], recentZ[i]);
            immediateChecked++;
            if (!BlockIds.readable(minecraft) || !BlockIds.readable(seen) || !BlockIds.same(minecraft, seen)) {
                immediateMismatches++;
                note("burst " + burstIndex + " " + recentX[i] + " " + recentY[i] + " " + recentZ[i] + " minecraft=" + BlockIds.canonical(minecraft) + " seen=" + BlockIds.canonical(seen));
            }
        }
        int columns = Math.min(checks, 4);
        for (int i = 0; i < columns; i++) {
            int expected = writer.heightAt(recentX[i], recentZ[i]);
            int seen = reader.heightAt(recentX[i], recentZ[i]);
            heightChecked++;
            if (expected == Integer.MIN_VALUE || seen != expected) {
                heightMismatches++;
                note("burst " + burstIndex + " height " + recentX[i] + " " + recentZ[i] + " minecraft=" + expected + " seen=" + seen);
            }
        }
        for (int i = 0; i < checks; i++) {
            String minecraft = writer.blockId(recentX[i], recentY[i], recentZ[i]);
            String viaSnapshot = reader.snapshotBlockIdAt(recentX[i], recentY[i], recentZ[i]);
            snapshotChecked++;
            if (!BlockIds.readable(viaSnapshot) || !BlockIds.same(minecraft, viaSnapshot)) {
                snapshotMismatches++;
                note("burst " + burstIndex + " snapshot " + recentX[i] + " " + recentY[i] + " " + recentZ[i] + " minecraft=" + BlockIds.canonical(minecraft) + " seen=" + BlockIds.canonical(viaSnapshot));
            }
            String viaNeighborhood = reader.neighborhoodBlockIdAt(recentX[i], recentY[i], recentZ[i]);
            neighborhoodChecked++;
            if (!BlockIds.readable(viaNeighborhood) || !BlockIds.same(minecraft, viaNeighborhood)) {
                neighborhoodMismatches++;
                note("burst " + burstIndex + " neighborhood " + recentX[i] + " " + recentY[i] + " " + recentZ[i] + " minecraft=" + BlockIds.canonical(minecraft) + " seen=" + BlockIds.canonical(viaNeighborhood));
            }
        }
        return failures == 0 ? Outcome.PASS : Outcome.FAIL;
    }

    public int restore() {
        return writer == null ? 0 : writer.restoreAll();
    }

    public long traceWrites(Trace trace) {
        return traceWrites[trace.ordinal()];
    }

    public long[] traceWrites() {
        return Arrays.copyOf(traceWrites, traceWrites.length);
    }

    public Summary summary() {
        return new Summary(bursts, skipped, writes, writeFailures, regionMoved, regionMissed, versionBumped, versionMissed,
                changedDetected, changedMissed, immediateChecked, immediateMismatches, heightChecked, heightMismatches, snapshotChecked, snapshotMismatches,
                neighborhoodChecked, neighborhoodMismatches, List.copyOf(examples));
    }

    static int cycleOf(long writeIndex) {
        return (int) ((writeIndex / ARENA_CYCLE) % 4);
    }

    int[] place(long writeIndex, int cycle) {
        Trace trace = traceOf(writeIndex);
        int s = (int) (writeIndex % TRACE_RUN);
        int baseX = hotspots.chunkX(cycle) << 4;
        int baseZ = hotspots.chunkZ(cycle) << 4;
        switch (trace) {
            case QUARRY_PLANE -> {
                int idx = s % 256;
                return new int[]{baseX + idx % 16, arenaY + (int) ((writeIndex / ARENA_CYCLE) % PackConfig.ARENA_LAYERS), baseZ + idx / 16};
            }
            case REDSTONE_FLIP -> {
                int cell = s % 4;
                return new int[]{baseX + 1 + cell * 3, arenaY + 3, baseZ + 5};
            }
            case CROSS_SEAM_TRAVERSAL -> {
                boolean east = cycle % 2 == 0;
                int across = s % 2;
                return new int[]{baseX + (east ? 15 + across : -1 + across), arenaY + 5, baseZ + (s / 2) % 16};
            }
            default -> {
                if (s < 9) return new int[]{baseX + 7 + s % 3, arenaY + 6, baseZ + 7 + s / 3};
                return new int[]{baseX + 8, arenaY + 7, baseZ + 8};
            }
        }
    }

    BlockCode codeOf(long writeIndex, int cycle) {
        Trace trace = traceOf(writeIndex);
        int s = (int) (writeIndex % TRACE_RUN);
        switch (trace) {
            case QUARRY_PLANE -> {
                return s < 256 ? BlockCode.STONE : BlockCode.AIR;
            }
            case REDSTONE_FLIP -> {
                return (s / 4) % 2 == 0 ? BlockCode.LAMP_ON : BlockCode.LAMP_OFF;
            }
            case CROSS_SEAM_TRAVERSAL -> {
                return (s / 32) % 2 == 0 ? BlockCode.STONE : BlockCode.GLASS;
            }
            default -> {
                if (s < 9) return BlockCode.GLASS;
                int phase = (s - 9) % 3;
                return phase == 0 ? BlockCode.WATER_L6 : phase == 1 ? BlockCode.WATER_L7 : BlockCode.AIR;
            }
        }
    }

    private void note(String text) {
        if (examples.size() < EXAMPLES_MAX) examples.add(text);
    }
}
