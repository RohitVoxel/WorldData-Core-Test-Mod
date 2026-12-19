package net.worlddata.benchmark.testsuite;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.worlddata.benchmark.registration.PackCommand;

public final class WorldDataPack implements ModInitializer {

    @Override
    public void onInitialize() {
        ServerTickEvents.START_SERVER_TICK.register(PackHooks::tickStart);
        ServerTickEvents.END_SERVER_TICK.register(PackHooks::tickEnd);
        ServerLifecycleEvents.SERVER_STOPPING.register(PackHooks::serverStopping);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            for (String root : PackCommand.roots()) dispatcher.register(PackCommand.tree(root));
        });
    }
}
