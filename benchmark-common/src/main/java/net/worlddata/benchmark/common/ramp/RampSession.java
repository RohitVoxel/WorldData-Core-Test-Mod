package net.worlddata.benchmark.common.ramp;

import net.worlddata.benchmark.common.efficiency.OpRing;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.Outcome;
import net.worlddata.benchmark.common.pack.ReadAction;
import net.worlddata.benchmark.common.pack.WorldReader;
import net.worlddata.benchmark.common.task.TickTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class RampSession implements TickTask {

    private static final long GROUP_TARGET_NANOS = 2_000L;
    private static final int GROUP_MAX = 64;
    private static final long PARTIAL_STEP_MIN_NANOS = 250_000_000L;

    private final RampConfig config;
    private final String runId;
    private final String dimension;
    private final String coreVersion;
    private final int hotspotRadius;
    private final WorldReader core;
    private final WorldReader minecraft;
    private final List<Arm> order = new ArrayList<>();
    private final OpRing ring;
    private final LongSupplier clock;
    private final Consumer<RampResult> sink;
    private final List<ArmRamp> done = new ArrayList<>();

    private List<RampStep> steps = new ArrayList<>();
    private boolean started;
    private boolean finished;
    private boolean stopRequested;
    private boolean aborted;
    private boolean cooling;
    private int cooldownLeft;
    private int armIndex;
    private int stepIndex;
    private int stepTicks;
    private int behind;
    private int atCap;
    private int group = 1;
    private long startNanos;
    private long armStart;
    private long stepStart;
    private long lastTick;
    private long cursor;
    private long issued;
    private long pass;
    private long unloaded;
    private long unavailable;
    private long failed;
    private long dropped;
    private long issueNanos;
    private double tokens;

    public RampSession(RampConfig config, String runId, String dimension, String coreVersion, int hotspotRadius, WorldReader core, WorldReader minecraft,
                       OpRing ring, LongSupplier clock, Consumer<RampResult> sink) {
        this.config = config;
        this.runId = runId;
        this.dimension = dimension;
        this.coreVersion = coreVersion;
        this.hotspotRadius = hotspotRadius;
        this.core = config.source().usesCore() ? core : null;
        this.minecraft = config.source().usesMinecraft() ? minecraft : null;
        if (config.source().usesCore() && this.core == null) throw new IllegalArgumentException("the Core reader is missing");
        if (config.source().usesMinecraft() && this.minecraft == null) throw new IllegalArgumentException("the Minecraft reader is missing");
        if (this.core != null) order.add(Arm.CORE);
        if (this.minecraft != null) order.add(Arm.VANILLA);
        this.ring = ring;
        this.clock = clock;
        this.sink = sink;
    }

    @Override
    public String name() {
        return "ramp";
    }

    public RampConfig config() {
        return config;
    }

    public List<Arm> arms() {
        return List.copyOf(order);
    }

    @Override
    public boolean isFinished() {
        return finished;
    }

    @Override
    public void stop() {
        if (finished) return;
        stopRequested = true;
    }

    @Override
    public void abort() {
        if (finished) return;
        aborted = true;
        long now = clock.getAsLong();
        if (started && !cooling) endArm(now, "server stopped", false);
        finish(now);
    }

    @Override
    public String statusLine() {
        if (finished) return "Ramp test finished";
        if (!started) return "Ramp test starting";
        if (cooling) return "Ramp test running: pausing before " + order.get(Math.min(armIndex + 1, order.size() - 1)).displayName();
        double best = 0.0;
        for (RampStep step : steps) if (step.keptUp()) best = Math.max(best, step.achievedOpsPerSecond());
        return String.format(Locale.ROOT, "Ramp test running: %s, step %d, requested %,d ops/s, best sustained so far %,.0f ops/s",
                order.get(armIndex).displayName(), stepIndex, config.requestedAt(stepIndex), best);
    }

    @Override
    public void onTickStart(long serverTick) {
        if (finished) return;
        long now = clock.getAsLong();
        if (!started) {
            started = true;
            startNanos = now;
            beginArm(now);
        }
        if (stopRequested) {
            if (!cooling) {
                if (now - stepStart >= PARTIAL_STEP_MIN_NANOS) closeStep(now, stepIndex);
                endArm(now, "stopped early", false);
            }
            finish(now);
            return;
        }
        if (cooling) {
            cooldownLeft--;
            if (cooldownLeft <= 0) {
                cooling = false;
                armIndex++;
                beginArm(now);
            }
            return;
        }
        int index = (int) Math.min(Integer.MAX_VALUE, (now - armStart) / RampConfig.STEP_NANOS);
        if (index > stepIndex) {
            closeStep(now, index);
            if (cooling || finished) return;
        }
        issue(now);
    }

    @Override
    public void onTickEnd(long serverTick) {
    }

    private void beginArm(long now) {
        armStart = now;
        stepStart = now;
        lastTick = now - RampConfig.NOMINAL_TICK_NANOS;
        stepIndex = 0;
        stepTicks = 0;
        behind = 0;
        atCap = 0;
        group = 1;
        cursor = 0L;
        tokens = 0.0;
        steps = new ArrayList<>();
        resetCounters();
    }

    private void resetCounters() {
        issued = 0L;
        pass = 0L;
        unloaded = 0L;
        unavailable = 0L;
        failed = 0L;
        dropped = 0L;
        issueNanos = 0L;
        stepTicks = 0;
    }

    private void closeStep(long now, int nextIndex) {
        long wall = Math.max(1L, now - stepStart);
        RampStep step = new RampStep(stepIndex, config.requestedAt(stepIndex), issued, pass, unloaded, unavailable, failed, dropped, issueNanos, wall, stepTicks);
        steps.add(step);
        resetCounters();
        stepIndex = nextIndex;
        stepStart = now;
        if (stopRequested) return;
        if (step.keptUp()) behind = 0;
        else behind++;
        if (step.requestedOpsPerSecond() >= RampConfig.MAX_OPS_PER_SECOND && step.keptUp()) atCap++;
        else atCap = 0;
        if (behind >= RampConfig.BEHIND_STEPS_TO_STOP) {
            endArm(now, "saturated: the requested rate was not reached in " + behind + " steps in a row", true);
        } else if (atCap >= RampConfig.CAP_STEPS_TO_STOP) {
            endArm(now, "reached the cap of " + String.format(Locale.ROOT, "%,d", RampConfig.MAX_OPS_PER_SECOND) + " ops/s without saturating", false);
        } else if (now - armStart >= RampConfig.ARM_MAX_NANOS) {
            endArm(now, "time limit of the test reached", false);
        }
    }

    private void issue(long now) {
        long requested = config.requestedAt(stepIndex);
        long elapsed = Math.min(Math.max(0L, now - lastTick), RampConfig.TOKEN_CAP_NANOS);
        lastTick = now;
        double capacity = Math.max(1.0, requested * (double) RampConfig.TOKEN_CAP_NANOS / 1_000_000_000.0);
        tokens += requested * (double) elapsed / 1_000_000_000.0;
        if (tokens > capacity) {
            dropped += (long) (tokens - capacity);
            tokens = capacity;
        }
        WorldReader reader = order.get(armIndex) == Arm.CORE ? core : minecraft;
        long ceiling = now + config.tickIssueNanos();
        long t = now;
        while (tokens >= 1.0 && t < ceiling) {
            int n = (int) Math.min(group, (long) tokens);
            for (int i = 0; i < n; i++) {
                ReadAction action = ring.mixed(cursor);
                Outcome outcome = reader.read(action, ring.x(cursor), ring.y(cursor), ring.z(cursor), ring.extra(cursor));
                cursor++;
                switch (outcome) {
                    case PASS -> pass++;
                    case UNLOADED -> unloaded++;
                    case UNAVAILABLE -> unavailable++;
                    default -> failed++;
                }
            }
            issued += n;
            tokens -= n;
            long after = clock.getAsLong();
            long perOp = Math.max(1L, (after - t) / n);
            group = (int) Math.max(1L, Math.min(GROUP_MAX, GROUP_TARGET_NANOS / perOp));
            t = after;
        }
        issueNanos += t - now;
        stepTicks++;
    }

    private void endArm(long now, String reason, boolean saturated) {
        done.add(new ArmRamp(order.get(armIndex), List.copyOf(steps), reason, saturated));
        if (!stopRequested && !aborted && armIndex + 1 < order.size()) {
            cooling = true;
            cooldownLeft = RampConfig.COOLDOWN_TICKS;
            return;
        }
        finish(now);
    }

    private void finish(long now) {
        if (finished) return;
        finished = true;
        boolean complete = !stopRequested && !aborted && done.size() == order.size();
        String reason = aborted ? "server stopped" : stopRequested ? "stopped early" : complete ? "completed" : "incomplete";
        sink.accept(new RampResult(runId, config, dimension, coreVersion, hotspotRadius, List.copyOf(done), started ? Math.max(0L, now - startNanos) : 0L, complete, reason));
    }
}
