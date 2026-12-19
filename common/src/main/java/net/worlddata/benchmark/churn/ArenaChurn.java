package net.worlddata.benchmark.churn;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.worlddata.benchmark.common.check.ChurnPlan;
import net.worlddata.benchmark.common.pack.BlockCode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ArenaChurn {

    private final long seed;
    private final int arenaY;
    private final BlockState[] states = new BlockState[BlockCode.values().length];
    private final Map<Long, BlockState> originals = new HashMap<>();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private long written;
    private long skipped;

    public ArenaChurn(long seed, int arenaY) {
        this.seed = seed;
        this.arenaY = arenaY;
        states[BlockCode.AIR.ordinal()] = Blocks.AIR.defaultBlockState();
        states[BlockCode.STONE.ordinal()] = Blocks.STONE.defaultBlockState();
        states[BlockCode.GLASS.ordinal()] = Blocks.GLASS.defaultBlockState();
        states[BlockCode.LAMP_ON.ordinal()] = Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true);
        states[BlockCode.LAMP_OFF.ordinal()] = Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, false);
    }

    public int apply(ServerLevel level, List<int[]> chunks, long tick, int writes) {
        int done = 0;
        for (int i = 0; i < writes; i++) {
            int[] chunk = chunks.get(ChurnPlan.chunkIndex(seed, tick, i, chunks.size()));
            ChurnPlan.Write write = ChurnPlan.at(seed, tick, i);
            int x = (chunk[0] << 4) + write.localX();
            int z = (chunk[1] << 4) + write.localZ();
            if (!level.hasChunk(chunk[0], chunk[1])) {
                skipped++;
                continue;
            }
            cursor.set(x, arenaY + write.yOffset(), z);
            BlockState target = states[write.code().ordinal()];
            BlockState before = level.getBlockState(cursor);
            originals.putIfAbsent(cursor.asLong(), before);
            if (level.setBlock(cursor, target, Block.UPDATE_ALL)) {
                written++;
                done++;
            }
        }
        return done;
    }

    public int restoreAll(ServerLevel level) {
        int restored = 0;
        for (Map.Entry<Long, BlockState> entry : originals.entrySet()) {
            BlockPos pos = BlockPos.of(entry.getKey());
            if (!level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) continue;
            level.setBlock(pos, entry.getValue(), Block.UPDATE_ALL);
            restored++;
        }
        originals.clear();
        return restored;
    }

    public long written() {
        return written;
    }

    public long skipped() {
        return skipped;
    }

    public int touched() {
        return originals.size();
    }
}
