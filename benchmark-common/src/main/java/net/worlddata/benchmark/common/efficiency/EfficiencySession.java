package net.worlddata.benchmark.common.efficiency;

import net.worlddata.benchmark.common.bench.BenchLoop;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.LatencyHistogram;
import net.worlddata.benchmark.common.pack.Outcome;
import net.worlddata.benchmark.common.pack.ReadAction;
import net.worlddata.benchmark.common.pack.WorldReader;
import net.worlddata.benchmark.common.task.TickTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class EfficiencySession implements TickTask {

    private static final long GROUP_TARGET_NANOS = 2_000L;
    private static final int GROUP_MAX = 64;

    private final EfficiencyConfig config;
    private final String runId;
    private final String dimension;
    private final String coreVersion;
    private final int hotspotRadius;
    private final WorldReader core;
    private final WorldReader minecraft;
    private final List<Arm> arms = new ArrayList<>();
    private final List<EfficiencyStage> stages;
    private final OpRing ring;
    private final LongSupplier clock;
    private final Consumer<EfficiencyResult> sink;
    private final StageStats[][] stats;
    private final int[] group;
    private final LatencyHistogram tickHistogram = new LatencyHistogram();

    private boolean started;
    private boolean finished;
    private boolean stopRequested;
    private boolean completed;
    private String stopReason = "completed";
    private int stage;
    private int windowInStage;
    private int turn;
    private long baseCursor;
    private long pairMaxOps;
    private long ticks;
    private long tickStart;
    private long startNanos;
    private long endNanos;
    private long tickSum;
    private long timerFloor;

    public EfficiencySession(EfficiencyConfig config, String runId, String dimension, String coreVersion, int hotspotRadius, WorldReader core, WorldReader minecraft,
                             OpRing ring, LongSupplier clock, Consumer<EfficiencyResult> sink) {
        this.config = config;
        this.runId = runId;
        this.dimension = dimension;
        this.coreVersion = coreVersion;
        this.hotspotRadius = hotspotRadius;
        this.core = config.source().usesCore() ? core : null;
        this.minecraft = config.source().usesMinecraft() ? minecraft : null;
        if (config.source().usesCore() && this.core == null) throw new IllegalArgumentException("the Core reader is missing");
        if (config.source().usesMinecraft() && this.minecraft == null) throw new IllegalArgumentException("the Minecraft reader is missing");
        if (this.core != null) arms.add(Arm.CORE);
        if (this.minecraft != null) arms.add(Arm.VANILLA);
        this.stages = EfficiencyPlan.stages(config.scope());
        this.ring = ring;
        this.clock = clock;
        this.sink = sink;
        this.stats = new StageStats[stages.size()][arms.size()];
        for (StageStats[] row : stats) for (int i = 0; i < row.length; i++) row[i] = new StageStats();
        this.group = new int[arms.size()];
        java.util.Arrays.fill(group, 1);
    }

    @Override
    public String name() {
        return "efficiency";
    }

    public EfficiencyConfig config() {
        return config;
    }

    public List<EfficiencyStage> stages() {
        return stages;
    }

    public List<Arm> arms() {
        return List.copyOf(arms);
    }

    public int stageIndex() {
        return stage;
    }

    public long totalTicks() {
        return EfficiencyPlan.windowsTotal(config, stages) * arms.size();
    }

    public long ticksDone() {
        return ticks;
    }

    @Override
    public boolean isFinished() {
        return finished;
    }

    @Override
    public void stop() {
        if (finished) return;
        stopRequested = true;
        stopReason = "stopped early";
    }

    @Override
    public void abort() {
        if (finished) return;
        stopReason = "server stopped";
        finish(clock.getAsLong());
    }

    @Override
    public String statusLine() {
        if (finished) return "Efficiency test finished (" + stopReason + ")";
        long total = Math.max(1L, totalTicks());
        String label = stage < stages.size() ? stages.get(stage).label() : "done";
        return String.format(Locale.ROOT, "Efficiency test running: %s, %.0f%% (%d of %d ticks), window %.2f ms, source %s", label, 100.0 * ticks / total, ticks, total,
                config.windowMillis(), config.source().text());
    }

    @Override
    public void onTickStart(long serverTick) {
        if (finished) return;
        long now = clock.getAsLong();
        if (!started) begin(now);
        tickStart = now;
        if (stopRequested || stage >= stages.size()) {
            finish(now);
            return;
        }
        runWindow();
    }

    @Override
    public void onTickEnd(long serverTick) {
        if (finished || !started) return;
        long now = clock.getAsLong();
        long duration = Math.max(0L, now - tickStart);
        tickHistogram.record(duration);
        tickSum += duration;
        ticks++;
        if (stage >= stages.size()) {
            completed = true;
            finish(now);
        }
    }

    private void begin(long now) {
        started = true;
        startNanos = now;
        timerFloor = BenchLoop.timerFloor(clock::getAsLong);
    }

    private void runWindow() {
        int armIndex = turn % arms.size();
        WorldReader reader = arms.get(armIndex) == Arm.CORE ? core : minecraft;
        EfficiencyStage current = stages.get(stage);
        boolean warm = windowInStage < EfficiencyConfig.WARMUP_WINDOWS;
        long cursor = baseCursor;
        long useful = 0L;
        long unloaded = 0L;
        long unavailable = 0L;
        long failed = 0L;
        int step = group[armIndex];
        long begin = clock.getAsLong();
        long deadline = begin + config.windowNanos();
        long now = begin;
        do {
            for (int g = 0; g < step; g++) {
                ReadAction action = current.isMix() ? ring.mixed(cursor) : current.action();
                Outcome outcome = reader.read(action, ring.x(cursor), ring.y(cursor), ring.z(cursor), ring.extra(cursor));
                cursor++;
                switch (outcome) {
                    case PASS -> useful++;
                    case UNLOADED -> unloaded++;
                    case UNAVAILABLE -> unavailable++;
                    default -> failed++;
                }
            }
            now = clock.getAsLong();
        } while (now < deadline);
        long elapsed = now - begin;
        long ops = useful + unloaded + unavailable + failed;
        if (!warm) stats[stage][armIndex].record(useful, unloaded, unavailable, failed, elapsed, config.windowNanos());
        long perOp = Math.max(1L, elapsed / Math.max(1L, ops));
        group[armIndex] = (int) Math.max(1L, Math.min(GROUP_MAX, GROUP_TARGET_NANOS / perOp));
        pairMaxOps = Math.max(pairMaxOps, ops);
        turn++;
        if (turn % arms.size() == 0) {
            baseCursor += pairMaxOps;
            pairMaxOps = 0L;
            windowInStage++;
            if (windowInStage >= EfficiencyConfig.WARMUP_WINDOWS + config.windowsFor(current)) {
                stage++;
                windowInStage = 0;
            }
        }
    }

    private void finish(long now) {
        if (finished) return;
        finished = true;
        endNanos = now;
        long count = tickHistogram.count();
        double mean = count == 0L ? 0.0 : tickSum / (double) count / 1_000_000.0;
        double p99 = tickHistogram.percentile(0.99) / 1_000_000.0;
        double max = tickHistogram.max() / 1_000_000.0;
        boolean done = completed && !stopRequested;
        String reason = done ? "completed" : stopReason;
        EfficiencyResult result = new EfficiencyResult(runId, config, stages, List.copyOf(arms), stats, dimension, coreVersion, hotspotRadius, ticks,
                started ? Math.max(0L, endNanos - startNanos) : 0L, mean, p99, max, timerFloor, done, reason);
        sink.accept(result);
    }
}
