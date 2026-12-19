package net.worlddata.benchmark.efficiency;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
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
import net.worlddata.benchmark.common.efficiency.EfficiencyConfig;
import net.worlddata.benchmark.common.efficiency.EfficiencyPlan;
import net.worlddata.benchmark.common.efficiency.EfficiencyReport;
import net.worlddata.benchmark.common.efficiency.EfficiencyResult;
import net.worlddata.benchmark.common.efficiency.EfficiencyScope;
import net.worlddata.benchmark.common.efficiency.EfficiencySession;
import net.worlddata.benchmark.common.efficiency.EfficiencySource;
import net.worlddata.benchmark.common.efficiency.OpRing;
import net.worlddata.benchmark.common.pack.CallRecorder;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;
import net.worlddata.benchmark.common.pack.WorldReader;
import net.worlddata.benchmark.common.pack.YRange;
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

public final class EfficiencyCommand {

    private static final Logger LOGGER = LoggerFactory.getLogger("worlddata_core_test");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final String WRITTEN = "§7Report written to the checks folder of the test reports, the file location is in the server log";

    private EfficiencyCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> tree(BooleanSupplier coreInstalled, Supplier<Path> root, Supplier<String> coreVersion,
                                                                  BiFunction<Supplier<ServerLevel>, CallRecorder, WorldReader> minecraftReader) {
        Starter starter = new Starter(coreInstalled, root, coreVersion, minecraftReader);
        return Commands.literal("efficiency")
                .executes(ctx -> starter.start(ctx, "all", "both", EfficiencyConfig.WINDOW_DEFAULT_NANOS / 1_000_000.0, EfficiencyConfig.WINDOWS_DEFAULT))
                .then(Commands.argument("scope", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(EfficiencyScope.names(), builder))
                        .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "scope"), "both", EfficiencyConfig.WINDOW_DEFAULT_NANOS / 1_000_000.0, EfficiencyConfig.WINDOWS_DEFAULT))
                        .then(Commands.argument("source", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(EfficiencySource.LITERALS, builder))
                                .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "scope"), StringArgumentType.getString(ctx, "source"),
                                        EfficiencyConfig.WINDOW_DEFAULT_NANOS / 1_000_000.0, EfficiencyConfig.WINDOWS_DEFAULT))
                                .then(Commands.argument("windowMs", DoubleArgumentType.doubleArg(EfficiencyConfig.WINDOW_MIN_NANOS / 1_000_000.0, EfficiencyConfig.WINDOW_MAX_NANOS / 1_000_000.0))
                                        .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "scope"), StringArgumentType.getString(ctx, "source"),
                                                DoubleArgumentType.getDouble(ctx, "windowMs"), EfficiencyConfig.WINDOWS_DEFAULT))
                                        .then(Commands.argument("windows", IntegerArgumentType.integer(EfficiencyConfig.WINDOWS_MIN, EfficiencyConfig.WINDOWS_MAX))
                                                .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "scope"), StringArgumentType.getString(ctx, "source"),
                                                        DoubleArgumentType.getDouble(ctx, "windowMs"), IntegerArgumentType.getInteger(ctx, "windows")))))));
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

        int start(CommandContext<CommandSourceStack> ctx, String scopeText, String sourceText, double windowMs, int windows) {
            CommandSourceStack source = ctx.getSource();
            try {
                return begin(source, scopeText, sourceText, windowMs, windows);
            } catch (IllegalArgumentException invalid) {
                source.sendFailure(Component.literal(invalid.getMessage()));
                return 0;
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("efficiency could not start", failure);
                source.sendFailure(Component.literal("The efficiency test could not start: " + failure.getClass().getSimpleName() + ": " + failure.getMessage()));
                return 0;
            }
        }

        private int begin(CommandSourceStack source, String scopeText, String sourceText, double windowMs, int windows) {
            if (PackSessionRegistry.active() != null || TickTasks.active() != null) {
                source.sendFailure(Component.literal("A run or test is active; use /worlddatatest stop first so the timing is not disturbed"));
                return 0;
            }
            EfficiencyScope scope = EfficiencyScope.parse(scopeText);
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
            EfficiencyConfig config = new EfficiencyConfig(scope, effective, EfficiencyConfig.nanosFromMillis(windowMs), windows, EfficiencyConfig.SEED_DEFAULT);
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
            String runId = LocalDateTime.now().format(STAMP) + "-efficiency";
            Path reports = root.get();
            EfficiencySession session = new EfficiencySession(config, runId, dimension, installed ? coreVersion.get() : "", radius, core, minecraft, ring, System::nanoTime,
                    result -> publish(server, result, reports));
            if (!TickTasks.trySet(session)) {
                source.sendFailure(Component.literal("A test is already running, use /worlddatatest stop first"));
                return 0;
            }
            int arms = effective == EfficiencySource.BOTH ? 2 : 1;
            long ticks = EfficiencyPlan.ticksNeeded(config, arms);
            LOGGER.info("Efficiency {} started in {}: scope {}, source {}, window {} ms, {} windows, {} ticks, hotspot radius {}", runId, dimension, scope.text(), effective.text(),
                    config.windowMillis(), windows, ticks, radius);
            String started = String.format(Locale.ROOT, "§6Efficiency test started: scope %s, source %s, %.2f ms window, about %d s (%d ticks)%s. Stand still; /worlddatatest stop ends it early",
                    scope.text(), effective.text(), config.windowMillis(), ticks / 20, ticks, note);
            source.sendSuccess(() -> Component.literal(started), false);
            return 1;
        }
    }

    private static void publish(MinecraftServer server, EfficiencyResult result, Path root) {
        String state;
        try {
            Path file = CheckFile.write(root, "efficiency", EfficiencyReport.fileLines(result));
            LOGGER.info("Efficiency {} {}: report {}", result.runId(), result.complete() ? "complete" : result.stopReason(), file);
            state = WRITTEN;
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("Efficiency report could not be written", failure);
            state = "§eThe report file could not be written, see the server log";
        }
        List<String> lines = EfficiencyReport.chatLines(result);
        for (int i = 0; i < lines.size(); i++) {
            String text = (i == 0 ? "§6" : "§7") + lines.get(i);
            server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal(state), false);
    }
}
