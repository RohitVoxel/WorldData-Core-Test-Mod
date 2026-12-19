package net.worlddata.benchmark.platform;

import java.nio.file.Path;
import java.util.Optional;
import java.util.ServiceLoader;

public interface BenchPlatform {

    Path gameDirectory();

    boolean isModLoaded(String modId);

    Optional<String> modVersion(String modId);

    String loaderVersionText();

    String loaderApiVersionText();

    static BenchPlatform get() {
        return Holder.INSTANCE;
    }

    final class Holder {

        private static final BenchPlatform INSTANCE = load();

        private Holder() {}

        private static BenchPlatform load() {
            ClassLoader loader = BenchPlatform.class.getClassLoader();
            return ServiceLoader.load(BenchPlatform.class, loader).findFirst().orElseThrow(
                    () -> new IllegalStateException("No BenchPlatform provider found: the loader module of WorldData Core Test is missing"));
        }
    }
}
