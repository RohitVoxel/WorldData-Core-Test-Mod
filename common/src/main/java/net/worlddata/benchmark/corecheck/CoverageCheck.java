package net.worlddata.benchmark.corecheck;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.wdc.core.api.WDC;
import net.wdc.core.api.request.WDCAvailability;
import net.worlddata.benchmark.common.check.CheckReport;
import net.worlddata.benchmark.common.check.CoverageState;
import net.worlddata.benchmark.common.check.CoverageTally;

import java.nio.file.Path;
import java.util.List;

public final class CoverageCheck {

    private CoverageCheck() {}

    public static int start(CommandSourceStack source, int radius, Path root) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            CheckOutput.fail(source, "Needs a player: run it in-game on a server or integrated server");
            return 0;
        }
        ServerLevel level = source.getLevel();
        String dimension = level.dimension().location().toString();
        BlockPos origin = player.blockPosition();
        int cx = origin.getX() >> 4;
        int cz = origin.getZ() >> 4;
        CoverageTally tally = scan(level, dimension, cx, cz, radius);
        CheckReport report = CoverageTally.report("WorldData Core chunk coverage against Minecraft", radius, cx, cz, List.of("live look"), List.of(tally));
        CheckOutput.publish(source, report, "coverage", root);
        return 1;
    }

    static CoverageTally scan(ServerLevel level, String dimension, int cx, int cz, int radius) {
        CoverageTally tally = new CoverageTally();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int x = cx + dx;
                int z = cz + dz;
                boolean loaded = level.getChunkSource().getChunkNow(x, z) != null;
                tally.record(x, z, loaded, stateOf(WDC.requests().availability(dimension, x, z)));
            }
        }
        return tally;
    }

    static CoverageState stateOf(WDCAvailability availability) {
        return availability == WDCAvailability.LIVE ? CoverageState.LIVE : CoverageState.UNAVAILABLE;
    }
}
