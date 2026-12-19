package net.worlddata.benchmark.coreintegration;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.wdc.core.api.WDCApiVersion;
import net.worlddata.benchmark.common.apispeed.ApiCall;
import net.worlddata.benchmark.common.apispeed.ApiSpots;
import net.worlddata.benchmark.bridge.CoreBridge;
import net.worlddata.benchmark.common.bench.BenchMode;
import net.worlddata.benchmark.common.bench.BenchPositions;
import net.worlddata.benchmark.common.bench.BenchTarget;
import net.worlddata.benchmark.common.bench.ChunkProbe;
import net.worlddata.benchmark.common.pack.CallRecorder;
import net.worlddata.benchmark.common.pack.WorldReader;
import net.worlddata.benchmark.corecheck.CoreCheckCommands;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class CoreBridgeImpl implements CoreBridge {

    @Override
    public boolean ready() {
        return CoreWorldReader.ready();
    }

    @Override
    public String version() {
        return WDCApiVersion.asString();
    }

    @Override
    public String missing() {
        return CoreWorldReader.missingCapabilities();
    }

    @Override
    public WorldReader reader(Supplier<ServerLevel> level, String dimension, CallRecorder recorder) {
        return new CoreWorldReader(dimension, level, recorder);
    }

    @Override
    public ChunkProbe benchProbe(String dimension) {
        return CoreBenchTarget.probe(dimension);
    }

    @Override
    public BenchTarget benchTarget(String dimension, BenchPositions positions, BenchMode mode) {
        return CoreBenchTarget.create(dimension, positions, mode);
    }

    @Override
    public Map<String, ApiCall> apiCalls(ServerLevel level, String dimension, ApiSpots spots) {
        return CoreApiCases.create(level, dimension, spots);
    }

    @Override
    public List<LiteralArgumentBuilder<CommandSourceStack>> checkCommands(BooleanSupplier coreInstalled, Supplier<Path> reportsRoot) {
        return List.of(
                CoreCheckCommands.coverage(coreInstalled, reportsRoot),
                CoreCheckCommands.verify(coreInstalled, reportsRoot),
                CoreCheckCommands.counts(coreInstalled, reportsRoot),
                CoreCheckCommands.monitorCheck(coreInstalled, reportsRoot));
    }
}
