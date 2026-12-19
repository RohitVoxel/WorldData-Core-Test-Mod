package net.worlddata.benchmark.runner;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.worlddata.benchmark.bridge.CoreBridge;
import net.worlddata.benchmark.bridge.CoreHooks;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.ArmChoice;
import net.worlddata.benchmark.common.pack.ArmResolver;
import net.worlddata.benchmark.common.pack.CallRecorder;
import net.worlddata.benchmark.common.pack.PackReportPublisher;
import net.worlddata.benchmark.common.pack.PackSession;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;
import net.worlddata.benchmark.common.pack.PackSetup;
import net.worlddata.benchmark.common.pack.WorldReader;
import net.worlddata.benchmark.common.task.TickTasks;
import net.worlddata.benchmark.testsuite.Hotspots;
import net.worlddata.benchmark.environment.EnvironmentCollector;
import net.worlddata.benchmark.platform.BenchPlatform;
import net.worlddata.benchmark.reader.VanillaWorldReader;
import net.worlddata.benchmark.reader.VanillaWorldWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class PackRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger("worlddata_core_test");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private PackRunner() {}

    public static Path reportsRoot() {
        return BenchPlatform.get().gameDirectory().resolve("worlddata-core-test-reports");
    }

    public static String coreModVersion() {
        return BenchPlatform.get().modVersion(CoreHooks.CORE_MOD_ID).orElse("");
    }

    public static String coreProblem() {
        if (!BenchPlatform.get().isModLoaded(CoreHooks.CORE_MOD_ID)) return "WorldData Core is not installed";
        String version = coreModVersion();
        if (!CoreHooks.versionAccepted(version)) return "WorldData Core " + version + " is installed, but this test mod needs 2.0.x";
        CoreBridge bridge = CoreHooks.bridge();
        if (bridge == null) return "this build of the test mod does not include the WorldData Core integration (put the WorldData Core 2.0.0 jar for this loader into libs/ and rebuild; the file name does not matter, the mod id worlddata_core is what is looked for)";
        if (!bridge.ready()) return "WorldData Core is installed but these live capabilities are missing: " + bridge.missing();
        return null;
    }

    public static boolean coreInstalled() {
        return coreProblem() == null;
    }

    public static String start(MinecraftServer server, ServerLevel level, double x, double z, long totalOps, long opsPerSecond, long seed, long tickBudgetNanos, int thrashWorkers) {
        return start(server, level, x, z, totalOps, opsPerSecond, seed, tickBudgetNanos, thrashWorkers, ArmChoice.AUTO);
    }

    public static String start(MinecraftServer server, ServerLevel level, double x, double z, long totalOps, long opsPerSecond, long seed, long tickBudgetNanos, int thrashWorkers, ArmChoice choice) {
        if (PackSessionRegistry.active() != null) return "a run is already active; use /worlddatatest stop first";
        if (TickTasks.active() != null) return "a test is running; use /worlddatatest stop first";
        if (level == null) return "that dimension is not loaded";
        String dimension = level.dimension().location().toString();
        ResourceKey<Level> dimensionKey = level.dimension();
        CallRecorder recorder = new CallRecorder();
        String problem = coreProblem();
        boolean installed = problem == null;
        ArmResolver.Resolution resolution = ArmResolver.resolve(choice, installed);
        if (!resolution.ok()) return problem == null ? resolution.error() : resolution.error() + " (" + problem + ")";
        boolean core = resolution.arm() == Arm.CORE;
        String coreVersion = core ? coreModVersion() : "";
        VanillaWorldReader minecraft = new VanillaWorldReader(() -> server.getLevel(dimensionKey), recorder);
        WorldReader primary = core ? CoreHooks.bridge().reader(() -> server.getLevel(dimensionKey), dimension, recorder) : minecraft;
        WorldReader baseline = core ? minecraft : null;
        int baseChunkX = Mth.floor(x) >> 4;
        int baseChunkZ = Mth.floor(z) >> 4;
        int radius = hotspotRadius(level, baseChunkX, baseChunkZ);
        String runId = LocalDateTime.now().format(STAMP) + "-" + primary.arm().fileId();
        Path sinkFile = reportsRoot().resolve(runId).resolve("sink.bin");
        PackSetup setup = new PackSetup(totalOps, seed, runId, dimension, baseChunkX, baseChunkZ, radius, primary, baseline, new VanillaWorldWriter(() -> server.getLevel(dimensionKey), recorder), recorder,
                sinkFile, EnvironmentCollector.collect(dimension, server.getPlayerList().getViewDistance(), server.getPlayerList().getSimulationDistance(), null),
                server.isDedicatedServer() ? "dedicated server" : "integrated server", tickBudgetNanos, opsPerSecond, level.getMinBuildHeight(), level.getMaxBuildHeight(), thrashWorkers,
                choice == null ? ArmChoice.AUTO : choice, installed, coreVersion);
        PackSession session = new PackSession(setup);
        if (!PackSessionRegistry.trySet(session)) return "a run is already active; use /worlddatatest stop first";
        LOGGER.info("Run {} started in {}: {} ops, {}, arm {} (source requested {}, WorldData Core usable {}{}), seed {}, {}, {} thrash lanes, hotspot radius {} chunks", runId, dimension, totalOps,
                opsPerSecond > 0L ? opsPerSecond + " ops per second (per-tick time budget bypassed)" : "no ops per second cap", primary.arm().displayName(), (choice == null ? ArmChoice.AUTO : choice).text(),
                installed, core ? " " + coreVersion : "", seed, opsPerSecond > 0L ? "no per-tick time budget" : "tick budget " + tickBudgetNanos / 1_000_000.0 + " ms", thrashWorkers, radius);
        return null;
    }

    static int hotspotRadius(ServerLevel level, int baseChunkX, int baseChunkZ) {
        return Hotspots.radius(level, baseChunkX, baseChunkZ);
    }

    public static void finish(MinecraftServer server, PackSession session) {
        PackReportPublisher.Result result = PackReportPublisher.publish(session, reportsRoot());
        PackSessionRegistry.clear(session);
        LOGGER.info(result.logLine());
        server.getPlayerList().broadcastSystemMessage(Component.literal(result.summaryLine()), false);
    }

    public static void abortActive(MinecraftServer server) {
        PackSession session = PackSessionRegistry.active();
        if (session == null) return;
        session.abort();
        PackReportPublisher.Result result = PackReportPublisher.publish(session, reportsRoot());
        PackSessionRegistry.clear(session);
        LOGGER.info(result.logLine());
    }

    public static Arm currentArm() {
        return coreInstalled() ? Arm.CORE : Arm.VANILLA;
    }
}
