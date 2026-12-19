package net.worlddata.benchmark.platform;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;
import java.util.Optional;

public final class FabricPlatform implements BenchPlatform {

    @Override
    public Path gameDirectory() {
        return FabricLoader.getInstance().getGameDir();
    }

    @Override
    public boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    @Override
    public Optional<String> modVersion(String modId) {
        return FabricLoader.getInstance().getModContainer(modId).map(container -> container.getMetadata().getVersion().getFriendlyString());
    }

    @Override
    public String loaderVersionText() {
        return modVersion("fabricloader").orElse(null);
    }

    @Override
    public String loaderApiVersionText() {
        return modVersion("fabric-api").orElse(null);
    }
}
