package net.worlddata.benchmark.common.efficiency;

import net.worlddata.benchmark.common.pack.BatchProfile;
import net.worlddata.benchmark.common.pack.HotspotRegistry;
import net.worlddata.benchmark.common.pack.IssuePlan;
import net.worlddata.benchmark.common.pack.PackConfig;
import net.worlddata.benchmark.common.pack.PlannedIssue;
import net.worlddata.benchmark.common.pack.ReadAction;
import net.worlddata.benchmark.common.pack.YRange;

public final class OpRing {

    public static final int SIZE = 4096;
    public static final int MASK = SIZE - 1;
    private static final int BATCH = 256;

    private final int[] xs = new int[SIZE];
    private final int[] ys = new int[SIZE];
    private final int[] zs = new int[SIZE];
    private final int[] extras = new int[SIZE];
    private final ReadAction[] mix = new ReadAction[SIZE];

    private OpRing() {}

    public static OpRing build(long seed, int baseChunkX, int baseChunkZ, int hotspotRadius, YRange yRange) {
        OpRing ring = new OpRing();
        HotspotRegistry hotspots = new HotspotRegistry(baseChunkX, baseChunkZ, hotspotRadius);
        PlannedIssue plan = new PlannedIssue();
        for (int i = 0; i < SIZE; i++) {
            BatchProfile profile = BatchProfile.of(seed, i / BATCH);
            IssuePlan.fill(plan, seed, i, profile, i % BATCH, yRange, 1);
            int cx;
            int cz;
            if (plan.hotspot) {
                int slot = plan.slot % PackConfig.HOTSPOT_CHUNKS;
                cx = hotspots.chunkX(slot);
                cz = hotspots.chunkZ(slot);
            } else {
                cx = baseChunkX + plan.slot % 8 - 4;
                cz = baseChunkZ + plan.slot / 8 - 4;
            }
            ring.xs[i] = (cx << 4) + plan.localX;
            ring.zs[i] = (cz << 4) + plan.localZ;
            ring.ys[i] = plan.y;
            ring.extras[i] = plan.extra;
            ring.mix[i] = plan.action;
        }
        return ring;
    }

    public int x(long cursor) {
        return xs[(int) (cursor & MASK)];
    }

    public int y(long cursor) {
        return ys[(int) (cursor & MASK)];
    }

    public int z(long cursor) {
        return zs[(int) (cursor & MASK)];
    }

    public int extra(long cursor) {
        return extras[(int) (cursor & MASK)];
    }

    public ReadAction mixed(long cursor) {
        return mix[(int) (cursor & MASK)];
    }

}
