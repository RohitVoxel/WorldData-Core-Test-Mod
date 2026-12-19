package net.worlddata.benchmark.testsuite;

import net.minecraft.server.level.ServerLevel;
import net.worlddata.benchmark.common.pack.HotspotRegistry;
import net.worlddata.benchmark.common.pack.PackConfig;

public final class Hotspots {

    private Hotspots() {}

    public static int radius(ServerLevel level, int baseChunkX, int baseChunkZ) {
        for (int radius = PackConfig.HOTSPOT_RING_RADIUS; radius > 0; radius--) {
            HotspotRegistry registry = new HotspotRegistry(baseChunkX, baseChunkZ, radius);
            boolean all = true;
            for (int slot = 0; slot < PackConfig.HOTSPOT_CHUNKS && all; slot++) {
                all = level.getChunkSource().getChunkNow(registry.chunkX(slot), registry.chunkZ(slot)) != null;
            }
            if (all) return radius;
        }
        return 0;
    }
}
