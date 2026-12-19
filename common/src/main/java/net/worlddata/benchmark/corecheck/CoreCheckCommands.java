package net.worlddata.benchmark.corecheck;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.worlddata.benchmark.common.check.ChurnPlan;
import net.worlddata.benchmark.common.check.CountsScope;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;
import net.worlddata.benchmark.common.task.TickTasks;

import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class CoreCheckCommands {

    public static final int COVERAGE_MAX_RADIUS = 32;
    public static final int COVERAGE_DEFAULT_RADIUS = 8;
    public static final int VERIFY_MAX_RADIUS = 3;
    public static final int VERIFY_DEFAULT_RADIUS = 1;

    private CoreCheckCommands() {}

    public static LiteralArgumentBuilder<CommandSourceStack> coverage(BooleanSupplier coreInstalled, Supplier<Path> root) {
        return Commands.literal("coverage")
                .executes(ctx -> guarded(ctx, coreInstalled, () -> CoverageCheck.start(ctx.getSource(), COVERAGE_DEFAULT_RADIUS, root.get())))
                .then(Commands.argument("radius", IntegerArgumentType.integer(1, COVERAGE_MAX_RADIUS))
                        .executes(ctx -> guarded(ctx, coreInstalled,
                                () -> CoverageCheck.start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "radius"), root.get()))));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> verify(BooleanSupplier coreInstalled, Supplier<Path> root) {
        return Commands.literal("verify")
                .executes(ctx -> guarded(ctx, coreInstalled, () -> VerifyCheck.start(ctx.getSource(), VERIFY_DEFAULT_RADIUS, root.get())))
                .then(Commands.argument("radius", IntegerArgumentType.integer(1, VERIFY_MAX_RADIUS))
                        .executes(ctx -> guarded(ctx, coreInstalled,
                                () -> VerifyCheck.start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "radius"), root.get()))));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> monitorCheck(BooleanSupplier coreInstalled, Supplier<Path> root) {
        return Commands.literal("monitorcheck")
                .executes(ctx -> guarded(ctx, coreInstalled, () -> MonitorCheck.start(ctx.getSource(), root.get())));
    }

    public static LiteralArgumentBuilder<CommandSourceStack> counts(BooleanSupplier coreInstalled, Supplier<Path> root) {
        return Commands.literal("counts")
                .executes(ctx -> once(ctx, coreInstalled, root, CountsScope.chunk()))
                .then(Commands.literal("chunk").executes(ctx -> once(ctx, coreInstalled, root, CountsScope.chunk())))
                .then(Commands.literal("section").executes(ctx -> once(ctx, coreInstalled, root, CountsScope.section())))
                .then(Commands.literal("area")
                        .executes(ctx -> once(ctx, coreInstalled, root, CountsScope.area(1)))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(1, CountsScope.AREA_MAX_RADIUS))
                                .executes(ctx -> once(ctx, coreInstalled, root, CountsScope.area(IntegerArgumentType.getInteger(ctx, "radius"))))))
                .then(Commands.literal("watch")
                        .then(Commands.argument("seconds", IntegerArgumentType.integer(CountsCheck.WATCH_MIN_SECONDS, CountsCheck.WATCH_MAX_SECONDS))
                                .executes(ctx -> watch(ctx, coreInstalled, root, "chunk", CountsCheck.WATCH_DEFAULT_EVERY, 0))
                                .then(Commands.argument("scope", StringArgumentType.word())
                                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(CountsScope.names(), builder))
                                        .executes(ctx -> watch(ctx, coreInstalled, root, StringArgumentType.getString(ctx, "scope"), CountsCheck.WATCH_DEFAULT_EVERY, 0))
                                        .then(Commands.argument("every", IntegerArgumentType.integer(1, CountsCheck.WATCH_MAX_EVERY))
                                                .executes(ctx -> watch(ctx, coreInstalled, root, StringArgumentType.getString(ctx, "scope"), IntegerArgumentType.getInteger(ctx, "every"), 0))
                                                .then(Commands.argument("churn", IntegerArgumentType.integer(0, ChurnPlan.MAX_WRITES_PER_TICK))
                                                        .executes(ctx -> watch(ctx, coreInstalled, root, StringArgumentType.getString(ctx, "scope"), IntegerArgumentType.getInteger(ctx, "every"),
                                                                IntegerArgumentType.getInteger(ctx, "churn"))))))));
    }

    private static int once(CommandContext<CommandSourceStack> ctx, BooleanSupplier coreInstalled, Supplier<Path> root, CountsScope scope) {
        return guarded(ctx, coreInstalled, () -> CountsCheck.startOnce(ctx.getSource(), scope, root.get()));
    }

    private static int watch(CommandContext<CommandSourceStack> ctx, BooleanSupplier coreInstalled, Supplier<Path> root, String scopeText, int every, int churn) {
        CountsScope scope;
        try {
            scope = CountsScope.parse(scopeText);
        } catch (IllegalArgumentException invalid) {
            ctx.getSource().sendFailure(Component.literal(invalid.getMessage()));
            return 0;
        }
        return guarded(ctx, coreInstalled, () -> CountsCheck.startWatch(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "seconds"), scope, every, churn, root.get()));
    }

    static int guarded(CommandContext<CommandSourceStack> ctx, BooleanSupplier coreInstalled, java.util.function.IntSupplier body) {
        CommandSourceStack source = ctx.getSource();
        if (PackSessionRegistry.active() != null) {
            source.sendFailure(Component.literal("A run is active; use /worlddatatest stop first so the check is not disturbed"));
            return 0;
        }
        if (TickTasks.active() != null) {
            source.sendFailure(Component.literal("A test is running; use /worlddatatest stop first so the check is not disturbed"));
            return 0;
        }
        if (!coreInstalled.getAsBoolean()) {
            source.sendFailure(Component.literal("WorldData Core is not installed or not ready, so there is nothing to check"));
            return 0;
        }
        try {
            return body.getAsInt();
        } catch (RuntimeException | LinkageError failure) {
            source.sendFailure(Component.literal("The check failed: " + failure.getClass().getSimpleName() + ": " + failure.getMessage()));
            return 0;
        }
    }
}
