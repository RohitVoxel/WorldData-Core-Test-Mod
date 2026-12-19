package net.worlddata.benchmark.registration;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.worlddata.benchmark.apispeed.ApiSpeedCommand;
import net.worlddata.benchmark.bench.BenchCommand;
import net.worlddata.benchmark.efficiency.EfficiencyCommand;
import net.worlddata.benchmark.ramp.RampCommand;
import net.worlddata.benchmark.common.task.TickTask;
import net.worlddata.benchmark.common.task.TickTasks;
import net.worlddata.benchmark.bridge.CoreBridge;
import net.worlddata.benchmark.bridge.CoreHooks;
import net.worlddata.benchmark.common.help.CommandHelp;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.ArmChoice;
import net.worlddata.benchmark.common.pack.ArmResolver;
import net.worlddata.benchmark.common.pack.ArmRunStore;
import net.worlddata.benchmark.common.pack.EditBursts;
import net.worlddata.benchmark.common.pack.PackConfig;
import net.worlddata.benchmark.common.pack.PackLiveStatus;
import net.worlddata.benchmark.common.pack.PackReportPublisher;
import net.worlddata.benchmark.common.pack.PackSession;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;
import net.worlddata.benchmark.reader.VanillaWorldReader;
import net.worlddata.benchmark.runner.PackRunner;

import java.util.List;
import java.util.Locale;

import static com.mojang.brigadier.arguments.IntegerArgumentType.integer;
import static com.mojang.brigadier.arguments.LongArgumentType.longArg;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

public final class PackCommand {

    private static final long MIN_OPS = 1_000L;
    private static final long MAX_OPS = 1_000_000_000L;

    private PackCommand() {}

    public static List<String> roots() {
        return List.of("worlddatatest", "wdtest");
    }

    public static LiteralArgumentBuilder<CommandSourceStack> tree(String root) {
        LiteralArgumentBuilder<CommandSourceStack> tree = literal(root)
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> helpOverview(ctx, root))
                .then(literal("help")
                        .executes(ctx -> helpOverview(ctx, root))
                        .then(argument("command", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(CommandHelp.names(), builder))
                                .executes(ctx -> helpDetail(ctx, root))))
                .then(runTree())
                .then(BenchCommand.tree(PackRunner::coreInstalled, PackRunner::reportsRoot))
                .then(ApiSpeedCommand.tree(PackRunner::coreInstalled, PackRunner::reportsRoot, PackRunner::coreModVersion))
                .then(EfficiencyCommand.tree(PackRunner::coreInstalled, PackRunner::reportsRoot, PackRunner::coreModVersion, VanillaWorldReader::new))
                .then(RampCommand.tree("ramp", PackRunner::coreInstalled, PackRunner::reportsRoot, PackRunner::coreModVersion, VanillaWorldReader::new))
                .then(RampCommand.tree("throttle", PackRunner::coreInstalled, PackRunner::reportsRoot, PackRunner::coreModVersion, VanillaWorldReader::new))
                .then(literal("stop").executes(PackCommand::stop))
                .then(literal("status").executes(PackCommand::status))
                .then(literal("times").executes(PackCommand::times))
                .then(literal("latency").executes(PackCommand::latency))
                .then(literal("apicoverage").executes(PackCommand::coverage))
                .then(literal("spikes").executes(PackCommand::spikes))
                .then(literal("edits").executes(PackCommand::edits))
                .then(literal("sources").executes(PackCommand::sources));
        CoreBridge bridge = CoreHooks.bridge();
        if (bridge != null) {
            for (LiteralArgumentBuilder<CommandSourceStack> check : bridge.checkCommands(PackRunner::coreInstalled, PackRunner::reportsRoot)) tree.then(check);
        }
        return tree;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> runTree() {
        LiteralArgumentBuilder<CommandSourceStack> run = runNode("run", ArmChoice.AUTO);
        for (String source : ArmChoice.LITERALS) run.then(runNode(source, ArmChoice.parse(source)));
        return run;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> runNode(String name, ArmChoice choice) {
        return literal(name)
                .executes(ctx -> run(ctx, PackConfig.DEFAULT_TOTAL_OPS, PackConfig.OPS_PER_SECOND_UNLIMITED, PackConfig.TICK_BUDGET_DEFAULT_MS, PackConfig.DEFAULT_SEED, PackConfig.THRASH_WORKERS, choice))
                .then(argument("ops", longArg(MIN_OPS, MAX_OPS))
                        .executes(ctx -> run(ctx, LongArgumentType.getLong(ctx, "ops"), PackConfig.OPS_PER_SECOND_UNLIMITED, PackConfig.TICK_BUDGET_DEFAULT_MS, PackConfig.DEFAULT_SEED, PackConfig.THRASH_WORKERS, choice))
                        .then(argument("opsPerSec", longArg(PackConfig.OPS_PER_SECOND_UNLIMITED, PackConfig.OPS_PER_SECOND_MAX))
                                .executes(ctx -> run(ctx, LongArgumentType.getLong(ctx, "ops"), LongArgumentType.getLong(ctx, "opsPerSec"), PackConfig.TICK_BUDGET_DEFAULT_MS, PackConfig.DEFAULT_SEED, PackConfig.THRASH_WORKERS, choice))
                                .then(argument("tickMs", integer(PackConfig.TICK_BUDGET_MIN_MS, PackConfig.TICK_BUDGET_MAX_MS))
                                        .executes(ctx -> run(ctx, LongArgumentType.getLong(ctx, "ops"), LongArgumentType.getLong(ctx, "opsPerSec"), IntegerArgumentType.getInteger(ctx, "tickMs"), PackConfig.DEFAULT_SEED, PackConfig.THRASH_WORKERS, choice))
                                        .then(argument("seed", longArg())
                                                .executes(ctx -> run(ctx, LongArgumentType.getLong(ctx, "ops"), LongArgumentType.getLong(ctx, "opsPerSec"), IntegerArgumentType.getInteger(ctx, "tickMs"), LongArgumentType.getLong(ctx, "seed"), PackConfig.THRASH_WORKERS, choice))
                                                .then(argument("thrash", integer(PackConfig.THRASH_WORKERS_MIN, PackConfig.THRASH_WORKERS_MAX))
                                                        .executes(ctx -> run(ctx, LongArgumentType.getLong(ctx, "ops"), LongArgumentType.getLong(ctx, "opsPerSec"), IntegerArgumentType.getInteger(ctx, "tickMs"), LongArgumentType.getLong(ctx, "seed"), IntegerArgumentType.getInteger(ctx, "thrash"), choice)))))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, long ops, long opsPerSecond, int tickMs, long seed, int thrashLanes, ArmChoice choice) {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = source.getPlayer();
        double x = player != null ? player.getX() : 0.0;
        double z = player != null ? player.getZ() : 0.0;
        String error = PackRunner.start(source.getServer(), source.getLevel(), x, z, ops, opsPerSecond, seed, PackConfig.tickBudgetNanosFromMillis(tickMs), thrashLanes, choice);
        if (error != null) {
            source.sendFailure(Component.literal(error));
            return 0;
        }
        PackSession started = PackSessionRegistry.active();
        Arm arm = started != null ? started.setup().primary().arm() : PackRunner.currentArm();
        String sourceNote = ArmResolver.sourceText(arm, choice, PackRunner.coreInstalled());
        String pacing = opsPerSecond > 0L
                ? String.format(Locale.ROOT, "exactly up to %d ops per second, the %.1f ms per-tick time budget does not apply", opsPerSecond, (double) tickMs)
                : String.format(Locale.ROOT, "no ops per second cap, as many ops per tick as %.1f ms of server time allows", (double) tickMs);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "ATM_PACK V2 started on %s in %s: %d ops in batches of at most %d, %s, seed %d, %d thrash lanes. It ends when all ops are done (no time limit). Source: %s. Run it in a throwaway world: it writes blocks in a sky arena and restores them at the end.",
                arm.displayName(), source.getLevel().dimension().location(), ops, PackConfig.BATCH_MAX_OPS, pacing, seed, thrashLanes, sourceNote)), true);
        return 1;
    }

    private static int helpOverview(CommandContext<CommandSourceStack> ctx, String root) {
        sendHelp(ctx.getSource(), CommandHelp.overview(root));
        return 1;
    }

    private static int helpDetail(CommandContext<CommandSourceStack> ctx, String root) {
        List<String> lines = CommandHelp.detail(root, StringArgumentType.getString(ctx, "command"));
        if (lines.isEmpty()) {
            ctx.getSource().sendFailure(Component.literal("No command with that name. /" + root + " help lists them all"));
            return 0;
        }
        sendHelp(ctx.getSource(), lines);
        return 1;
    }

    private static void sendHelp(CommandSourceStack source, List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            String text = (i == 0 ? "§6" : "§7") + lines.get(i);
            source.sendSuccess(() -> Component.literal(text), false);
        }
    }

    private static int stop(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        PackSession session = PackSessionRegistry.active();
        if (session == null) {
            TickTask task = TickTasks.active();
            if (task != null) {
                task.stop();
                source.sendSuccess(() -> Component.literal("Stopping " + task.name() + ": the report is written at the start of the next tick"), true);
                return 1;
            }
            source.sendFailure(Component.literal("No run is active"));
            return 0;
        }
        session.stop();
        source.sendSuccess(() -> Component.literal("Stopping: no new ops will be issued and the report is written at the end of this tick"), true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        PackSession session = PackSessionRegistry.active();
        TickTask task = TickTasks.active();
        if (session == null && task != null) {
            String taskLine = task.statusLine();
            source.sendSuccess(() -> Component.literal(taskLine), false);
            return 1;
        }
        if (session == null) {
            PackReportPublisher.Result last = PackReportPublisher.last();
            source.sendSuccess(() -> Component.literal(last == null ? "No run is active" : "No run is active. Last run: " + last.summaryLine()), false);
            return 1;
        }
        String line = PackLiveStatus.from(session).statusLine();
        source.sendSuccess(() -> Component.literal(line), false);
        return 1;
    }

    private static int times(CommandContext<CommandSourceStack> ctx) {
        send(ctx.getSource(), ArmRunStore.describe(PackRunner.reportsRoot()));
        return 1;
    }

    private static int latency(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        PackSession session = PackSessionRegistry.active();
        if (session != null) {
            send(source, PackLiveStatus.latencyLines(session));
            return 1;
        }
        PackReportPublisher.Result last = PackReportPublisher.last();
        if (last == null) {
            source.sendFailure(Component.literal("No run is active and no run has finished yet"));
            return 0;
        }
        send(source, last.latencyLines());
        return 1;
    }

    private static int coverage(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        PackSession session = PackSessionRegistry.active();
        if (session != null) {
            send(source, PackLiveStatus.coverageLines(session));
            return 1;
        }
        PackReportPublisher.Result last = PackReportPublisher.last();
        if (last == null) {
            source.sendFailure(Component.literal("No run is active and no run has finished yet"));
            return 0;
        }
        send(source, last.coverageLines());
        return 1;
    }

    private static int spikes(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        PackSession session = PackSessionRegistry.active();
        if (session != null) {
            send(source, PackLiveStatus.spikeLines(session));
            return 1;
        }
        PackReportPublisher.Result last = PackReportPublisher.last();
        if (last == null) {
            source.sendFailure(Component.literal("No run is active and no run has finished yet"));
            return 0;
        }
        send(source, last.spikeLines());
        return 1;
    }

    private static int edits(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        PackSession session = PackSessionRegistry.active();
        if (session == null) {
            source.sendFailure(Component.literal("The edit-burst check lives inside a run; start one with /worlddatatest run, or read the last report's edit bursts section"));
            return 0;
        }
        EditBursts.Summary e = session.edits().summary();
        send(source, List.of(
                String.format(Locale.ROOT, "Edit bursts %d/%d (%d skipped because the chunk was unloaded), %d writes, %d failed", e.bursts(), session.burstsPlanned(), e.skipped(), e.writes(), e.writeFailures()),
                String.format(Locale.ROOT, "Region token moved %d missed %d, chunk version bumped %d missed %d, changed chunks reported %d missed %d", e.regionMoved(), e.regionMissed(), e.versionBumped(), e.versionMissed(), e.changedDetected(), e.changedMissed()),
                String.format(Locale.ROOT, "Against Minecraft right after each burst: reads %d/%d off, heights %d/%d off, snapshots %d/%d off, neighborhood %d/%d off",
                        e.immediateMismatches(), e.immediateChecked(), e.heightMismatches(), e.heightChecked(), e.snapshotMismatches(), e.snapshotChecked(), e.neighborhoodMismatches(), e.neighborhoodChecked())));
        return 1;
    }

    private static int sources(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        send(source, ArmResolver.sourceLines(PackRunner.coreInstalled(), PackRunner.currentArm()));
        String problem = PackRunner.coreProblem();
        if (problem != null) send(source, List.of("WorldData Core is not usable: " + problem));
        return 1;
    }

    private static void send(CommandSourceStack source, List<String> lines) {
        for (String line : lines) source.sendSuccess(() -> Component.literal(line), false);
    }
}
