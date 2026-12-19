package net.worlddata.benchmark.common.pack;

import java.util.Map;

public interface WorldReader {
    Arm arm();

    String dimension();

    Outcome read(ReadAction action, int x, int y, int z, int extra);

    long lastDigest();

    String blockIdAt(int x, int y, int z);

    int heightAt(int x, int z);

    String snapshotBlockIdAt(int x, int y, int z);

    String neighborhoodBlockIdAt(int x, int y, int z);

    long regionToken(int chunkX, int chunkZ, int minY, int maxY);

    long chunkVersion(int chunkX, int chunkZ, int minY, int maxY);

    int changedChunks(int minChunkX, int minChunkZ, int maxChunkX, int maxChunkZ, int minY, int maxY);

    double visitAllocationBytesPerCall(int chunkX, int chunkZ, int calls);

    Map<String, Object> info();
}
