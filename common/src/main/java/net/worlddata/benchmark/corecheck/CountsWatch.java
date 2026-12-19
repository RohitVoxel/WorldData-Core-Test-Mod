package net.worlddata.benchmark.corecheck;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.worlddata.benchmark.churn.ArenaChurn;
import net.worlddata.benchmark.common.check.CheckReport;
import net.worlddata.benchmark.common.check.CountsRecorder;
import net.worlddata.benchmark.common.check.CountsScope;
import net.worlddata.benchmark.common.pack.YRange;
import net.worlddata.benchmark.common.task.TickTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class CountsWatch implements TickTask {

    private static final Logger LOGGER = LoggerFactory.getLogger("worlddata_core_test");

    private final MinecraftServer server;
    private final UUID playerId;
    private final ResourceKey<Level> dimensionKey;
    private final String dimension;
    private final CountsScope scope;
    private final long durationTicks;
    private final int everyTicks;
    private final int churnWrites;
    private final Path root;
    private final CountsRecorder recorder = new CountsRecorder();
    private final CountsProbe probe;
    private final ArenaChurn churn;
    private final int arenaY;
    private long ticks;
    private boolean finished;
    private boolean stopRequested;
    private int firstChunkX;
    private int firstChunkZ;
    private boolean firstSeen;
    private int lastChunkX;
    private int lastChunkZ;
    private long startNanos = -1L;

    CountsWatch(MinecraftServer server, UUID playerId, ServerLevel level, CountsScope scope, long durationTicks, int everyTicks, int churnWrites, Path root, long seed) {
        this.server = server;
        this.playerId = playerId;
        this.dimensionKey = level.dimension();
        this.dimension = dimensionKey.location().toString();
        this.scope = scope;
        this.durationTicks = durationTicks;
        this.everyTicks = everyTicks;
        this.churnWrites = churnWrites;
        this.root = root;
        this.probe = new CountsProbe(level, dimension, recorder);
        this.arenaY = YRange.of(level.getMinBuildHeight(), level.getMaxBuildHeight()).arenaY();
        this.churn = new ArenaChurn(seed, arenaY);
    }

    @Override
    public String name() {
        return "counts watch";
    }

    @Override
    public void onTickStart(long serverTick) {
        if (finished) return;
        if (startNanos < 0L) startNanos = System.nanoTime();
        if (stopRequested) {
            finish("stopped early");
            return;
        }
        if (ticks >= durationTicks) {
            finish("completed");
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player == null) {
            finish("stopped, the player left");
            return;
        }
        if (!player.level().dimension().equals(dimensionKey)) {
            finish("stopped, the player changed dimension");
            return;
        }
        ServerLevel level = server.getLevel(dimensionKey);
        if (level == null) {
            finish("stopped, the dimension is gone");
            return;
        }
        BlockPos at = player.blockPosition();
        int cx = at.getX() >> 4;
        int cz = at.getZ() >> 4;
        if (!firstSeen) {
            firstSeen = true;
            firstChunkX = cx;
            firstChunkZ = cz;
        }
        lastChunkX = cx;
        lastChunkZ = cz;
        long index = ticks++;
        if (churnWrites > 0) churn.apply(level, scope.chunks(cx, cz), serverTick, churnWrites);
        if (index % everyTicks != 0) return;
        recorder.beginSample();
        long begin = System.nanoTime();
        try {
            probe.sample(scope, cx, cz, at.getY() >> 4, at);
        } catch (RuntimeException | LinkageError failure) {
            LOGGER.warn("counts watch sample failed", failure);
            finish("stopped, a call failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            return;
        }
        recorder.endSample(serverTick, System.nanoTime() - begin);
    }

    @Override
    public void onTickEnd(long serverTick) {}

    @Override
    public boolean isFinished() {
        return finished;
    }

    @Override
    public void stop() {
        if (!finished) stopRequested = true;
    }

    @Override
    public void abort() {
        if (!finished) finish("stopped, the server is stopping");
    }

    @Override
    public String statusLine() {
        return String.format(Locale.ROOT, "Counts watch running: %d of %d ticks, %d samples, %d with a mismatch, scope %s", ticks, durationTicks, recorder.samples(), recorder.samplesFailing(), scope.text());
    }

    private void finish(String reason) {
        if (finished) return;
        finished = true;
        ServerLevel level = server.getLevel(dimensionKey);
        int touched = churn.touched();
        int restored = 0;
        if (churnWrites > 0 && level != null) restored = churn.restoreAll(level);
        List<String> header = new ArrayList<>();
        header.add("Mode: watch, scope " + scope.text() + ", the watched chunks follow the player");
        header.add("Result: " + reason);
        header.add("Dimension: " + dimension + ", first watched chunk (" + firstChunkX + ", " + firstChunkZ + "), last (" + lastChunkX + ", " + lastChunkZ + ")");
        header.add(String.format(Locale.ROOT, "Watched %d of %d ticks (%.1f s), a sample every %d tick(s), %d sample(s) taken, each at the start of a tick after the writes of that tick",
                ticks, durationTicks, ticks / 20.0, everyTicks, recorder.samples()));
        if (churnWrites > 0) {
            header.add(String.format(Locale.ROOT, "Churn: %d writes per tick into the sky arena (y %d to %d) of the watched chunks, %d accepted by Minecraft, %d skipped for unloaded chunks, %d positions touched, %d restored at the end",
                    churnWrites, arenaY, arenaY + net.worlddata.benchmark.common.pack.PackConfig.ARENA_LAYERS - 1, churn.written(), churn.skipped(), touched, restored));
        } else {
            header.add("Churn: off, only changes that happen in your world are compared");
        }
        List<String> footer = new ArrayList<>();
        footer.add(String.format(Locale.ROOT, "Minecraft held %d different block ids in the last sample; most common: %s", probe.lastMinecraft().distinct(), probe.lastMinecraft().topText(6)));
        footer.addAll(CountsCheck.legend());
        CheckReport report = recorder.report(CountsCheck.TITLE + " (watch)", header, footer);
        CheckOutput.broadcastQuiet(server, report, "counts-watch", root);
    }
}
