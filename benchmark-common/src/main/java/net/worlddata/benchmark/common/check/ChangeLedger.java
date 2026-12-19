package net.worlddata.benchmark.common.check;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class ChangeLedger {

    public enum Verdict {
        FIRST,
        UNCHANGED,
        CHANGED_AND_MOVED,
        CHANGED_NOT_MOVED,
        MOVED_WITHOUT_CHANGE
    }

    public static final int MAX_CHUNKS = 4_096;
    public static final int MAX_SECTIONS = 64;
    public static final long NO_VERSION = Long.MIN_VALUE;

    private static final class Entry {
        final long[] hashes = new long[MAX_SECTIONS];
        final long[] versions = new long[MAX_SECTIONS];
        final boolean[] seen = new boolean[MAX_SECTIONS];
        long chunkVersion = NO_VERSION;

        Entry() {
            Arrays.fill(versions, NO_VERSION);
        }
    }

    private final Map<Long, Entry> chunks = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Entry> eldest) {
            return size() > MAX_CHUNKS;
        }
    };
    private long first;
    private long unchanged;
    private long changedMoved;
    private long changedNotMoved;
    private long movedWithoutChange;
    private long chunkVersionRegressions;

    public static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) | (chunkZ & 0xFFFFFFFFL);
    }

    public Verdict observe(long chunkKey, int sectionSlot, long contentHash, long version) {
        if (sectionSlot < 0 || sectionSlot >= MAX_SECTIONS) throw new IllegalArgumentException("section slot " + sectionSlot);
        Entry entry = chunks.computeIfAbsent(chunkKey, k -> new Entry());
        if (!entry.seen[sectionSlot]) {
            entry.seen[sectionSlot] = true;
            entry.hashes[sectionSlot] = contentHash;
            entry.versions[sectionSlot] = version;
            first++;
            return Verdict.FIRST;
        }
        boolean changed = entry.hashes[sectionSlot] != contentHash;
        boolean moved = entry.versions[sectionSlot] != version;
        entry.hashes[sectionSlot] = contentHash;
        entry.versions[sectionSlot] = version;
        if (changed && moved) {
            changedMoved++;
            return Verdict.CHANGED_AND_MOVED;
        }
        if (changed) {
            changedNotMoved++;
            return Verdict.CHANGED_NOT_MOVED;
        }
        if (moved) {
            movedWithoutChange++;
            return Verdict.MOVED_WITHOUT_CHANGE;
        }
        unchanged++;
        return Verdict.UNCHANGED;
    }

    public boolean observeChunkVersion(long chunkKey, long version) {
        Entry entry = chunks.computeIfAbsent(chunkKey, k -> new Entry());
        boolean regressed = entry.chunkVersion != NO_VERSION && version < entry.chunkVersion;
        entry.chunkVersion = version;
        if (regressed) chunkVersionRegressions++;
        return !regressed;
    }

    public void forget(long chunkKey) {
        chunks.remove(chunkKey);
    }

    public int trackedChunks() {
        return chunks.size();
    }

    public long first() {
        return first;
    }

    public long unchanged() {
        return unchanged;
    }

    public long changedAndMoved() {
        return changedMoved;
    }

    public long changedNotMoved() {
        return changedNotMoved;
    }

    public long movedWithoutChange() {
        return movedWithoutChange;
    }

    public long chunkVersionRegressions() {
        return chunkVersionRegressions;
    }

    public long changesSeen() {
        return changedMoved + changedNotMoved;
    }
}
