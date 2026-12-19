package net.worlddata.benchmark.apispeed;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.worlddata.benchmark.bridge.CoreBridge;
import net.worlddata.benchmark.bridge.CoreHooks;
import net.worlddata.benchmark.common.apispeed.ApiCall;
import net.worlddata.benchmark.common.apispeed.ApiCatalog;
import net.worlddata.benchmark.common.apispeed.ApiSpeedConfig;
import net.worlddata.benchmark.common.apispeed.ApiSpeedReport;
import net.worlddata.benchmark.common.apispeed.ApiSpeedResult;
import net.worlddata.benchmark.common.apispeed.ApiSpeedSession;
import net.worlddata.benchmark.common.apispeed.ApiSpots;
import net.worlddata.benchmark.common.check.CheckFile;
import net.worlddata.benchmark.common.efficiency.EfficiencySource;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;
import net.worlddata.benchmark.common.task.TickTasks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class ApiSpeedCommand {

    private static final Logger LOGGER = LoggerFactory.getLogger("worlddata_core_test");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private ApiSpeedCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> tree(BooleanSupplier coreInstalled, Supplier<Path> root, Supplier<String> coreVersion) {
        Starter starter = new Starter(coreInstalled, root, coreVersion);
        return Commands.literal("apis")
                .executes(ctx -> starter.start(ctx, ApiCatalog.ALL, "both", ApiSpeedConfig.MILLIS_DEFAULT))
                .then(Commands.argument("what", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ApiCatalog.suggestions(), builder))
                        .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "what"), "both", ApiSpeedConfig.MILLIS_DEFAULT))
                        .then(Commands.argument("source", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(EfficiencySource.LITERALS, builder))
                                .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "what"), StringArgumentType.getString(ctx, "source"),
                                        ApiSpeedConfig.MILLIS_DEFAULT))
                                .then(Commands.argument("ms", IntegerArgumentType.integer(ApiSpeedConfig.MILLIS_MIN, ApiSpeedConfig.MILLIS_MAX))
                                        .executes(ctx -> starter.start(ctx, StringArgumentType.getString(ctx, "what"), StringArgumentType.getString(ctx, "source"),
                                                IntegerArgumentType.getInteger(ctx, "ms"))))));
    }

    private record Starter(BooleanSupplier coreInstalled, Supplier<Path> root, Supplier<String> coreVersion) {

        int start(CommandContext<CommandSourceStack> ctx, String what, String sourceText, int millis) {
            CommandSourceStack source = ctx.getSource();
            try {
                return begin(source, what, sourceText, millis);
            } catch (IllegalArgumentException invalid) {
                source.sendFailure(Component.literal(invalid.getMessage()));
                return 0;
            } catch (RuntimeException | LinkageError failure) {
                LOGGER.warn("apis could not start", failure);
                source.sendFailure(Component.literal("The API speed test could not start: " + failure.getClass().getSimpleName() + ": " + failure.getMessage()));
                return 0;
            }
        }

        private int begin(CommandSourceStack source, String what, String sourceText, int millis) {
            if (PackSessionRegistry.active() != null || TickTasks.active() != null) {
                source.sendFailure(Component.literal("A run or test is active; use /worlddatatest stop first so the timing is not disturbed"));
                return 0;
            }
            EfficiencySource effective = EfficiencySource.parse(sourceText);
            boolean installed = coreInstalled.getAsBoolean();
            String note = "";
            if (effective.usesCore() && !installed) {
                if (effective == EfficiencySource.CORE) {
                    source.sendFailure(Component.literal("WorldData Core is not installed or not ready, so there is nothing to measure on the Core side; use the minecraft source"));
                    return 0;
                }
                effective = EfficiencySource.MINECRAFT;
                note = " (WorldData Core is not installed or not ready, so only Minecraft is measured)";
            }
            ApiSpeedConfig config = new ApiSpeedConfig(what, effective, millis);
            ServerLevel level = source.getLevel();
            MinecraftServer server = source.getServer();
            Vec3 at = source.getPosition();
            ApiSpots spots = new ApiSpots(Mth.floor(at.x()), Mth.floor(at.y()), Mth.floor(at.z()), level.getMinBuildHeight(), level.getMaxBuildHeight());
            if (level.getChunkSource().getChunkNow(spots.chunkX(), spots.chunkZ()) == null) {
                source.sendFailure(Component.literal("The chunk you stand in is not loaded, so there is nothing to read"));
                return 0;
            }
            spots = withWater(level, spots);
            String dimension = level.dimension().location().toString();
            Map<String, ApiCall> core = Map.of();
            if (effective.usesCore()) {
                CoreBridge bridge = CoreHooks.bridge();
                core = bridge.apiCalls(level, dimension, spots);
            }
            Map<String, ApiCall> minecraft = VanillaApiCases.create(level, spots);
            String runId = LocalDateTime.now().format(STAMP) + "-apis";
            Path reports = root.get();
            ApiSpeedSession session = new ApiSpeedSession(config, runId, dimension, installed ? coreVersion.get() : "", core,
                    minecraft, System::nanoTime,
                    result -> publish(server, result, reports));
            session.note(spots.water()
                    ? "Fluid calls use the water at " + spots.waterX() + " " + spots.waterY() + " " + spots.waterZ() + "."
                    : "No surface water within one chunk, so the fluid calls (sampleBuoyancy, measurePool, findFluidDrainOrder) only measure an empty answer.");
            if (!TickTasks.trySet(session)) {
                source.sendFailure(Component.literal("A test is already running, use /worlddatatest stop first"));
                return 0;
            }
            LOGGER.info("API speed test {} started in {}: {} APIs, source {}, {} ms each", runId, dimension, session.planned(), effective.text(), millis);
            String started = String.format(Locale.ROOT, "§6API speed test started: %d APIs, source %s, %d ms each, about %d s%s. Stand still; /worlddatatest stop ends it early",
                    session.planned(), effective.text(), millis, session.estimatedSeconds(), note);
            source.sendSuccess(() -> Component.literal(started), false);
            return 1;
        }
    }

    private static ApiSpots withWater(ServerLevel level, ApiSpots spots) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        ApiSpots found = spots;
        long best = Long.MAX_VALUE;
        for (int chunkZ = spots.chunkZ() - 1; chunkZ <= spots.chunkZ() + 1; chunkZ++) {
            for (int chunkX = spots.chunkX() - 1; chunkX <= spots.chunkX() + 1; chunkX++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
                if (chunk == null) continue;
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                        cursor.set((chunkX << 4) + x, top, (chunkZ << 4) + z);
                        if (!chunk.getFluidState(cursor).is(FluidTags.WATER)) continue;
                        long dx = cursor.getX() - spots.playerX();
                        long dy = cursor.getY() - spots.playerY();
                        long dz = cursor.getZ() - spots.playerZ();
                        long distance = dx * dx + dy * dy + dz * dz;
                        if (distance < best) {
                            best = distance;
                            found = spots.withWater(cursor.getX(), cursor.getY(), cursor.getZ());
                        }
                    }
                }
            }
        }
        return found;
    }

    private static void publish(MinecraftServer server, ApiSpeedResult result, Path root) {
        String state;
        try {
            Path file = CheckFile.write(root, "api-speed", ApiSpeedReport.fileLines(result));
            LOGGER.info("API speed test {} {}: report {}", result.runId(), result.complete() ? "complete" : result.stopReason(), file);
            state = "§7Report written to the checks folder of the test reports, the file location is in the server log";
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn("API speed report could not be written", failure);
            state = "§eThe report file could not be written, see the server log";
        }
        List<String> lines = ApiSpeedReport.chatLines(result);
        for (int i = 0; i < lines.size(); i++) {
            String text = (i == 0 ? "§6" : "§7") + lines.get(i);
            server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal(state), false);
    }
}
