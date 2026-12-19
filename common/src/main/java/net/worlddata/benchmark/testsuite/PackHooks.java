package net.worlddata.benchmark.testsuite;

import net.minecraft.server.MinecraftServer;
import net.worlddata.benchmark.common.pack.PackSession;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;
import net.worlddata.benchmark.common.task.TickTasks;
import net.worlddata.benchmark.runner.PackRunner;

public final class PackHooks {

    public static final String MOD_ID = "worlddata_core_test";

    private PackHooks() {}

    public static void tickStart(MinecraftServer server) {
        TickTasks.tickStart(server.getTickCount());
        PackSession session = PackSessionRegistry.active();
        if (session != null) session.onServerTickStart(server.getTickCount());
    }

    public static void tickEnd(MinecraftServer server) {
        TickTasks.tickEnd(server.getTickCount());
        PackSession session = PackSessionRegistry.active();
        if (session == null) return;
        session.onServerTickEnd(server.getTickCount());
        if (session.isFinished()) PackRunner.finish(server, session);
    }

    public static void serverStopping(MinecraftServer server) {
        PackRunner.abortActive(server);
        TickTasks.abortActive();
    }
}
