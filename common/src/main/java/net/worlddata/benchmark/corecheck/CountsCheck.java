package net.worlddata.benchmark.corecheck;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.worlddata.benchmark.common.check.BlockHistogram;
import net.worlddata.benchmark.common.check.CheckReport;
import net.worlddata.benchmark.common.check.ChurnPlan;
import net.worlddata.benchmark.common.check.CountsRecorder;
import net.worlddata.benchmark.common.check.CountsScope;
import net.worlddata.benchmark.common.task.TickTasks;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CountsCheck {

    public static final int WATCH_MIN_SECONDS = 5;
    public static final int WATCH_MAX_SECONDS = 600;
    public static final int WATCH_DEFAULT_EVERY = 1;
    public static final int WATCH_MAX_EVERY = 200;
    public static final long SEED = 20_261_203L;

    static final String TITLE = "WorldData Core Test counts";

    private static final List<String> LEGEND = List.of(
            "What is compared: for every block position Minecraft's own section data against Core's chunk read (stateIdAt), then four whole-area block id histograms: Core chunk read, Core composition (palette tally), Core countBlocksByName or scanBox, and a Core snapshot",
            "Also compared: section emptiness, the four height kinds against a block scan of the same chunk and against the Minecraft heightmap (informational), light at sample positions, and Core chunk and section versions against real block changes",
            "Chunks are never loaded by this check; a chunk Minecraft does not hold must also not be served by Core",
            "Block ids are compared exactly, air, cave air and void air are three different ids");

    private CountsCheck() {}

    static int startOnce(CommandSourceStack source, CountsScope scope, Path root) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            CheckOutput.fail(source, "This check uses the position of a player, run it as a player");
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos at = player.blockPosition();
        int cx = at.getX() >> 4;
        int cz = at.getZ() >> 4;
        int sectionY = at.getY() >> 4;
        if (level.getChunkSource().getChunkNow(cx, cz) == null) {
            CheckOutput.fail(source, "The chunk you stand in is not loaded, so there is nothing to compare");
            return 0;
        }
        String dimension = level.dimension().location().toString();
        CountsRecorder recorder = new CountsRecorder();
        CountsProbe probe = new CountsProbe(level, dimension, recorder);
        long tick = source.getServer().getTickCount();
        recorder.beginSample();
        long begin = System.nanoTime();
        probe.sample(scope, cx, cz, sectionY, at);
        recorder.endSample(tick, System.nanoTime() - begin);
        List<String> header = new ArrayList<>();
        header.add("Mode: one sample right now, scope " + scope.text());
        header.add("Dimension: " + dimension + ", you stand at " + at.getX() + " " + at.getY() + " " + at.getZ() + " in section " + sectionY);
        header.add("Compared: " + scope.describe(cx, cz, sectionY));
        header.addAll(probe.standing(at));
        List<String> footer = new ArrayList<>();
        BlockHistogram minecraft = probe.lastMinecraft();
        footer.add(String.format(Locale.ROOT, "Minecraft held %,d blocks of %d different ids here; most common: %s", minecraft.total(), minecraft.distinct(), minecraft.topText(8)));
        footer.add("This is one sample, so version movement is not judged. Use counts watch to follow a changing world");
        footer.addAll(LEGEND);
        CheckReport report = recorder.report(TITLE, header, footer);
        CheckOutput.publishQuiet(source, report, "counts", root);
        return 1;
    }

    static int startWatch(CommandSourceStack source, int seconds, CountsScope scope, int everyTicks, int churnWrites, Path root) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            CheckOutput.fail(source, "This check follows the position of a player, run it as a player");
            return 0;
        }
        if (churnWrites > 0 && !scope.allSections()) {
            CheckOutput.fail(source, "The churn writes into the sky arena of the watched chunks, so it needs the chunk or area scope, not section");
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos at = player.blockPosition();
        if (level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) == null) {
            CheckOutput.fail(source, "The chunk you stand in is not loaded, so there is nothing to watch");
            return 0;
        }
        CountsWatch watch = new CountsWatch(source.getServer(), player.getUUID(), level, scope, seconds * 20L, everyTicks, Math.min(churnWrites, ChurnPlan.MAX_WRITES_PER_TICK), root, SEED);
        if (!TickTasks.trySet(watch)) {
            CheckOutput.fail(source, "A test is already running, use /worlddatatest stop first");
            return 0;
        }
        CheckOutput.send(source, "§6Counts watch started: " + scope.text() + ", " + seconds + " s, a sample every " + everyTicks + " tick(s)"
                + (churnWrites > 0 ? ", " + Math.min(churnWrites, ChurnPlan.MAX_WRITES_PER_TICK) + " churn writes per tick in the sky arena" : "")
                + ". Keep changing the world; /worlddatatest stop ends it early");
        return 1;
    }

    static List<String> legend() {
        return LEGEND;
    }
}
