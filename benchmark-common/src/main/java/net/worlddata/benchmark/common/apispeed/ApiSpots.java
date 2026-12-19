package net.worlddata.benchmark.common.apispeed;

public record ApiSpots(int playerX, int playerY, int playerZ, int minBuildHeight, int maxBuildHeight,
                       boolean water, int waterX, int waterY, int waterZ) {

    public ApiSpots(int playerX, int playerY, int playerZ, int minBuildHeight, int maxBuildHeight) {
        this(playerX, playerY, playerZ, minBuildHeight, maxBuildHeight, false, playerX, playerY, playerZ);
    }

    public ApiSpots withWater(int x, int y, int z) {
        return new ApiSpots(playerX, playerY, playerZ, minBuildHeight, maxBuildHeight, true, x, y, z);
    }

    public int chunkX() {
        return playerX >> 4;
    }

    public int chunkZ() {
        return playerZ >> 4;
    }

    public int x(int index) {
        return (chunkX() << 4) + ((index * 7) & 15);
    }

    public int z(int index) {
        return (chunkZ() << 4) + ((index * 11 + 3) & 15);
    }

    public int y(int index) {
        return clamp(playerY - 4 + ((index * 5) & 7));
    }

    public int feetY() {
        return clamp(playerY);
    }

    public int boxMinX() {
        return chunkX() << 4;
    }

    public int boxMinZ() {
        return chunkZ() << 4;
    }

    public int boxMinY() {
        return clamp((feetY() >> 4) << 4);
    }

    public int boxMaxX() {
        return boxMinX() + 15;
    }

    public int boxMaxZ() {
        return boxMinZ() + 15;
    }

    public int boxMaxY() {
        return clamp(boxMinY() + 15);
    }

    public int clamp(int y) {
        return Math.max(minBuildHeight, Math.min(maxBuildHeight - 1, y));
    }
}
