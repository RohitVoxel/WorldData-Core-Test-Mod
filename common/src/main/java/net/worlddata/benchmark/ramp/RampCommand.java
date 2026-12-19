package net.worlddata.benchmark.ramp;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.worlddata.benchmark.bridge.CoreBridge;
import net.worlddata.benchmark.bridge.CoreHooks;
import net.worlddata.benchmark.common.check.CheckFile;
import net.worlddata.benchmark.common.efficiency.EfficiencySource;
import net.worlddata.benchmark.common.efficiency.OpRing;
import net.worlddata.benchmark.common.pack.CallRecorder;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;
import net.worlddata.benchmark.common.pack.WorldReader;
import net.worlddata.benchmark.common.pack.YRange;
import net.worlddata.benchmark.common.ramp.RampConfig;
import net.worlddata.benchmark.common.ramp.RampReport;
import net.worlddata.benchmark.common.ramp.RampResult;
import net.worlddata.benchmark.common.ramp.RampSession;
import net.worlddata.benchmark.common.task.TickTasks;
import net.worlddata.benchmark.testsuite.Hotspots;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class RampCommand {

    private static final Logger LOGGER = LoggerFactory.getLogger("worlddata_core_test");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final String WRITTEN = "§7Report written to the checks folder of the test reports, the file location is in the server log";

    private RampCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> tree(String name, BooleanSupplier coreInstalled, Supplier<Path> root, Supplier<String> coreVersion,
                                                                  BiFunction<Supplier<ServerLevel>, CallRecorder, WorldReader> minecraftReader) {
        Starter starter = new Starter(coreInstalled, root, coreVersion, minecraftReader);
        long defaultStart = RampConfig.START_DEFAULT;
        int defaultTick = RampConfig.TICK_ISSUE_DEFAULT_MS;
        return Commands.literal(name)
                .executes(ctx -> starter.start(ctx, "both", defaultStart, defaultTick))
                .then(Commands.argument("source", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(EfficiencySource.LITERALS, builder))
                        .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "source"), defaultStart, defaultTick))
                        .then(Commands.argument("startOps", LongArgumentType.longArg(RampConfig.START_MIN, RampConfig.START_MAX))
                                .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "source"), LongArgumentType.getLong(ctx, "startOps"), defaultTick))
                                .then(Commands.argument("tickMs", IntegerArgumentType.integer(RampConfig.TICK_ISSUE_MIN_MS, RampConfig.TICK_ISSUE_MAX_MS))
                                        .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "source"), LongArgumentType.getLong(ctx, "startOps"), IntegerArgumentType.getInteger(ctx, "tickMs"))))));
    }

    private static final class Starter {
        private final BooleanSupplier coreInstalled;
        private final Supplier<Path> root;
        private final Supplier<String> coreVersion;
        private final BiFunction<Supplier<ServerLevel>, CallRecorder, WorldReader> minecraftReader;

        Starter(BooleanSupplier coreInstalled, Supplier<Path> root, Supplier<String> coreVersion, BiFunction<Supplier<ServerLevel>, CallRecorder, WorldReader> minecraftReader) {
            this.coreInstalled = coreInstalled;
            this.root = root;
            this.coreVersion = coreVersion;
            this.minecraftReader = minecraftReader;
        }

        int start(CommandContext<CommandSourceStack> ctx, String sourceText, long startOps, int tickMs) {
            CommandSourceStack source = ctx.getSource();
            try {
                return begin(source, sourceText, startOps, tickMs);
            } catch (IllegalArgumentException invalid) {
                source.sendFailure(Component.literal(invalid.getMessage()));
                return 0;
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("ramp could not start", failure);
                source.sendFailure(Component.literal("The ramp test could not start: " + failure.getClass().getSimpleName() + ": " + failure.getMessage()));
                return 0;
            }
        }

        private int begin(CommandSourceStack source, String sourceText, long startOps, int tickMs) {
            if (PackSessionRegistry.active() != null || TickTasks.active() != null) {
                source.sendFailure(Component.literal("A run or test is active; use /worlddatatest stop first so the timing is not disturbed"));
                return 0;
            }
            EfficiencySource requested = EfficiencySource.parse(sourceText);
            boolean installed = coreInstalled.getAsBoolean();
            EfficiencySource effective = requested;
            String note = "";
            if (effective.usesCore() && !installed) {
                if (effective == EfficiencySource.CORE) {
                    source.sendFailure(Component.literal("WorldData Core is not installed or not ready, so there is nothing to measure on the Core side; use the minecraft source"));
                    return 0;
                }
                effective = EfficiencySource.MINECRAFT;
                note = " (WorldData Core is not installed or not ready, so only Minecraft is measured)";
            }
            RampConfig config = new RampConfig(effective, startOps, RampConfig.tickIssueNanosFromMillis(tickMs), RampConfig.SEED_DEFAULT);
            ServerLevel level = source.getLevel();
            MinecraftServer server = source.getServer();
            Vec3 at = source.getPosition();
            int baseChunkX = Mth.floor(at.x()) >> 4;
            int baseChunkZ = Mth.floor(at.z()) >> 4;
            if (level.getChunkSource().getChunkNow(baseChunkX, baseChunkZ) == null) {
                source.sendFailure(Component.literal("The chunk you stand in is not loaded, so there is nothing to read"));
                return 0;
            }
            int radius = Hotspots.radius(level, baseChunkX, baseChunkZ);
            ResourceKey<Level> dimensionKey = level.dimension();
            String dimension = dimensionKey.location().toString();
            CallRecorder recorder = CallRecorder.silent();
            WorldReader minecraft = effective.usesMinecraft() ? minecraftReader.apply(() -> server.getLevel(dimensionKey), recorder) : null;
            CoreBridge bridge = CoreHooks.bridge();
            WorldReader core = effective.usesCore() ? bridge.reader(() -> server.getLevel(dimensionKey), dimension, recorder) : null;
            OpRing ring = OpRing.build(config.seed(), baseChunkX, baseChunkZ, radius, YRange.of(level.getMinBuildHeight(), level.getMaxBuildHeight()));
            String runId = LocalDateTime.now().format(STAMP) + "-ramp";
            Path reports = root.get();
            RampSession session = new RampSession(config, runId, dimension, installed ? coreVersion.get() : "", radius, core, minecraft, ring, System::nanoTime,
                    result -> publish(server, result, reports));
            if (!TickTasks.trySet(session)) {
                source.sendFailure(Component.literal("A test is already running, use /worlddatatest stop first"));
                return 0;
            }
            LOGGER.info("Ramp {} started in {}: source {}, start {} ops/s, issue ceiling {} ms, hotspot radius {}", runId, dimension, effective.text(), startOps, tickMs, radius);
            String started = String.format(Locale.ROOT, "§6Ramp test started: source %s, from %,d ops/s growing by %.1fx every second until the source cannot keep up, at most %d ms of each tick spent issuing ops%s. Stand still; /worlddatatest stop ends it early",
                    effective.text(), startOps, RampConfig.GROWTH, tickMs, note);
            source.sendSuccess(() -> Component.literal(started), false);
            return 1;
        }
    }

    private static void publish(MinecraftServer server, RampResult result, Path root) {
        String state;
        try {
            Path file = CheckFile.write(root, "ramp", RampReport.fileLines(result));
            LOGGER.info("Ramp {} {}: report {}", result.runId(), result.complete() ? "complete" : result.stopReason(), file);
            state = WRITTEN;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Ramp report could not be written", failure);
            state = "§eThe report file could not be written, see the server log";
        }
        List<String> lines = RampReport.chatLines(result);
        for (int i = 0; i < lines.size(); i++) {
            String text = (i == 0 ? "§6" : "§7") + lines.get(i);
            server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal(state), false);
    }
}
