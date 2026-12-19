package net.worlddata.benchmark.bridge;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerLevel;
import net.worlddata.benchmark.common.apispeed.ApiCall;
import net.worlddata.benchmark.common.apispeed.ApiSpots;
import net.worlddata.benchmark.common.bench.BenchMode;
import net.worlddata.benchmark.common.bench.BenchPositions;
import net.worlddata.benchmark.common.bench.BenchTarget;
import net.worlddata.benchmark.common.bench.ChunkProbe;
import net.worlddata.benchmark.common.pack.CallRecorder;
import net.worlddata.benchmark.common.pack.WorldReader;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public interface CoreBridge {

    boolean ready();

    String version();

    String missing();

    WorldReader reader(Supplier<ServerLevel> level, String dimension, CallRecorder recorder);

    ChunkProbe benchProbe(String dimension);

    BenchTarget benchTarget(String dimension, BenchPositions positions, BenchMode mode);

    Map<String, ApiCall> apiCalls(ServerLevel level, String dimension, ApiSpots spots);

    List<LiteralArgumentBuilder<CommandSourceStack>> checkCommands(BooleanSupplier coreInstalled, Supplier<Path> reportsRoot);
}
