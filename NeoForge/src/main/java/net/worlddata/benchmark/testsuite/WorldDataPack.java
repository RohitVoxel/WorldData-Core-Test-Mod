package net.worlddata.benchmark.testsuite;

import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.worlddata.benchmark.registration.PackCommand;

@Mod(PackHooks.MOD_ID)
public final class WorldDataPack {

    public WorldDataPack() {
        NeoForge.EVENT_BUS.addListener(WorldDataPack::onServerTickPre);
        NeoForge.EVENT_BUS.addListener(WorldDataPack::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(WorldDataPack::onServerStopping);
        NeoForge.EVENT_BUS.addListener(WorldDataPack::onRegisterCommands);
    }

    private static void onServerTickPre(ServerTickEvent.Pre event) {
        PackHooks.tickStart(event.getServer());
    }

    private static void onServerTickPost(ServerTickEvent.Post event) {
        PackHooks.tickEnd(event.getServer());
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        PackHooks.serverStopping(event.getServer());
    }

    private static void onRegisterCommands(RegisterCommandsEvent event) {
        for (String root : PackCommand.roots()) event.getDispatcher().register(PackCommand.tree(root));
    }
}
