package net.worlddata.benchmark.platform;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.file.Path;
import java.util.Optional;

public final class NeoForgePlatform implements BenchPlatform {

    @Override
    public Path gameDirectory() {
        return FMLPaths.GAMEDIR.get();
    }

    @Override
    public boolean isModLoaded(String modId) {
        return ModList.get().isLoaded(modId);
    }

    @Override
    public Optional<String> modVersion(String modId) {
        return ModList.get().getModContainerById(modId).map(container -> container.getModInfo().getVersion().toString());
    }

    @Override
    public String loaderVersionText() {
        return "neoforge";
    }

    @Override
    public String loaderApiVersionText() {
        return modVersion("neoforge").orElse(null);
    }
}
