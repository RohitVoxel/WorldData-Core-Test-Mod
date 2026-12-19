package net.worlddata.benchmark.common.pack;

public final class HotspotRegistry {

    private static final int CLUSTER_AREA = PackConfig.HOTSPOT_CLUSTER_SIDE * PackConfig.HOTSPOT_CLUSTER_SIDE;

    private final int[] clusterMinX = new int[PackConfig.HOTSPOT_CLUSTERS];
    private final int[] clusterMinZ = new int[PackConfig.HOTSPOT_CLUSTERS];
    private final int radius;

    public HotspotRegistry(int baseChunkX, int baseChunkZ) {
        this(baseChunkX, baseChunkZ, PackConfig.HOTSPOT_RING_RADIUS);
    }

    public HotspotRegistry(int baseChunkX, int baseChunkZ, int radius) {
        this.radius = Math.max(0, radius);
        for (int i = 0; i < PackConfig.HOTSPOT_CLUSTERS; i++) {
            double angle = i * (2.0 * Math.PI / PackConfig.HOTSPOT_CLUSTERS);
            clusterMinX[i] = baseChunkX + (int) Math.round(Math.cos(angle) * this.radius);
            clusterMinZ[i] = baseChunkZ + (int) Math.round(Math.sin(angle) * this.radius);
        }
    }

    public int radius() {
        return radius;
    }

    public int clusterCount() {
        return PackConfig.HOTSPOT_CLUSTERS;
    }

    public int clusterMinChunkX(int cluster) {
        return clusterMinX[cluster];
    }

    public int clusterMinChunkZ(int cluster) {
        return clusterMinZ[cluster];
    }

    public int chunkX(int slot) {
        int cluster = (slot / CLUSTER_AREA) % PackConfig.HOTSPOT_CLUSTERS;
        int within = slot % CLUSTER_AREA;
        return clusterMinX[cluster] + within % PackConfig.HOTSPOT_CLUSTER_SIDE;
    }

    public int chunkZ(int slot) {
        int cluster = (slot / CLUSTER_AREA) % PackConfig.HOTSPOT_CLUSTERS;
        int within = slot % CLUSTER_AREA;
        return clusterMinZ[cluster] + within / PackConfig.HOTSPOT_CLUSTER_SIDE;
    }
}
