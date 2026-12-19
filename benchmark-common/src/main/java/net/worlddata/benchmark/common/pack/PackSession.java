package net.worlddata.benchmark.common.pack;

import net.worlddata.benchmark.common.performance.PerformanceSampler;
import net.worlddata.benchmark.common.performance.PerformanceStats;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;

public final class PackSession {

    private final PackSetup setup;
    private final WorldReader primary;
    private final WorldReader baseline;
    private final CallRecorder recorder;
    private final OpsLedger ledger;
    private final LongSupplier clock;
    private final TickBudget budget;
    private final HotspotRegistry hotspots;
    private final BatchPlanner planner;
    private final EditBursts edits;
    private final YRange yRange;
    private final OpsRate rate;
    private final ThrashLanes lanes;
    private final SpikeLog spikes = new SpikeLog();
    private final DataSink sink = new DataSink(PackConfig.SINK_RING);
    private final PlannedIssue plan = new PlannedIssue();
    private final BaselineSampler baselineSampler = new BaselineSampler();
    private final PerformanceSampler tickSampler = new PerformanceSampler();
    private final LatencyHistogram harnessTick = new LatencyHistogram();
    private final List<PhaseMark> marks = new ArrayList<>();
    private final List<long[]> curve = new ArrayList<>();
    private final int burstsPlanned;

    private volatile PackSessionState state = PackSessionState.NEW;
    private volatile PackPhase phase = PackPhase.PRIME;
    private volatile long lastTickNanos;
    private volatile long lastHarnessNanos;
    private volatile int batchNo = -1;
    private volatile int batchSize;
    private volatile long windowOps;
    private BatchProfile profile;
    private boolean batchOpen;
    private long batchStartIndex;
    private int batchIssued;
    private long cursor;
    private int tickOps;
    private int tickBatches;
    private long tickAllowance;
    private long rateCutTicks;
    private long rateIdleTicks;
    private int maxBatchesInTick;
    private long idleIssueTicks;
    private long budgetCutTicks;
    private long overBudgetTicks;
    private long harnessSumNanos;
    private long harnessMaxNanos;
    private long batchesOpened;
    private long batchesClosed;
    private long currentTick;
    private long ticks;
    private long tickStartNanos;
    private long startNanos;
    private long endNanos;
    private long reachedTotalNanos;
    private long tickAllocStart = -1L;
    private long tickAllocSum;
    private long tickAllocMax;
    private long tickAllocSamples;
    private long msptSumNanos;
    private boolean issuingDone;
    private boolean stoppedEarly;
    private int restoredPositions = -1;
    private long baselineSamples;
    private int burstsDone;
    private boolean burstThisTick;
    private boolean allocPending;
    private int allocWaitTicks;
    private long allocEstimateNanos;
    private int curveStride = 20;
    private double allocSum;
    private double allocMax;
    private int allocSamples;
    private int allocUnsupported;
    private String stopReason = "completed total";

    public PackSession(PackSetup setup) {
        this(setup, System::nanoTime);
    }

    public PackSession(PackSetup setup, LongSupplier clock) {
        this.setup = setup;
        this.clock = clock;
        this.primary = setup.primary();
        this.baseline = setup.baseline();
        this.recorder = setup.recorder();
        this.ledger = new OpsLedger(setup.totalOps());
        long limit = setup.tickBudgetNanos() <= 0L ? PackConfig.TICK_BUDGET_DEFAULT_NANOS : PackConfig.clampTickBudgetNanos(setup.tickBudgetNanos());
        this.budget = new TickBudget(limit, clock);
        this.hotspots = new HotspotRegistry(setup.baseChunkX(), setup.baseChunkZ(), setup.hotspotRadius());
        this.planner = new BatchPlanner(setup.seed(), setup.totalOps());
        this.yRange = setup.yRange();
        this.rate = new OpsRate(setup.opsPerSecond());
        this.edits = new EditBursts(setup.writer(), primary, hotspots, yRange.arenaY());
        this.lanes = new ThrashLanes(setup.thrashWorkers());
        this.burstsPlanned = setup.writer() == null ? 0 : PackConfig.editBurstCount(setup.totalOps());
    }

    public void onServerTickStart(long serverTick) {
        if (state == PackSessionState.FINISHED) return;
        long now = clock.getAsLong();
        tickStartNanos = now;
        budget.begin(now);
        tickAllocStart = AllocationMeter.threadBytes();
        currentTick = serverTick;
        burstThisTick = false;
        if (state == PackSessionState.NEW) begin(now);
        PackPhase current = PackPhase.of(ledger.completed(), ledger.total());
        if (current != phase) enterPhase(current);
        editsIfDue();
        allocationIfDue();
        driveBatches();
        recordHarness();
    }

    public void onServerTickEnd(long serverTick) {
        if (state != PackSessionState.RUNNING) return;
        long now = clock.getAsLong();
        long duration = now - tickStartNanos;
        lastTickNanos = duration;
        tickSampler.sample(duration);
        long allocEnd = AllocationMeter.threadBytes();
        if (tickAllocStart >= 0L && allocEnd >= tickAllocStart) {
            long used = allocEnd - tickAllocStart;
            tickAllocSum += used;
            tickAllocMax = Math.max(tickAllocMax, used);
            tickAllocSamples++;
        }
        msptSumNanos += duration;
        spikes.sample(ticks, (now - startNanos) / 1_000_000L, phase, ledger.completed(), ledger.total(), duration, lastHarnessNanos, tickOps, burstThisTick);
        ticks++;
        if (reachedTotalNanos == 0L && ledger.completed() >= ledger.total()) reachedTotalNanos = now;
        if (ticks % curveStride == 0) sampleCurve();
        if (issuingDone) finish(now);
    }

    public void abort() {
        if (state == PackSessionState.FINISHED) return;
        if (state == PackSessionState.NEW) {
            stoppedEarly = true;
            stopReason = "never started";
            state = PackSessionState.FINISHED;
            phase = PackPhase.FINISHED;
            return;
        }
        stoppedEarly = true;
        stopReason = "server stopped";
        issuingDone = true;
        batchOpen = false;
        finish(clock.getAsLong());
    }

    public void stop() {
        if (state == PackSessionState.FINISHED) return;
        stoppedEarly = true;
        stopReason = "stopped early";
        issuingDone = true;
        batchOpen = false;
    }

    private void begin(long now) {
        startNanos = now;
        sink.start(setup.sinkFile());
        state = PackSessionState.RUNNING;
        phase = PackPhase.PRIME;
        marks.add(new PhaseMark(PackPhase.PRIME, 0L, 0L, 0L));
    }

    private void editsIfDue() {
        if (issuingDone || burstsPlanned == 0 || burstsDone >= burstsPlanned) return;
        if (phase != PackPhase.EDIT && phase != PackPhase.WIND_DOWN) return;
        long total = ledger.total();
        long editStart = total * PackPhase.EDIT.fromPercent() / 100L;
        long editSpan = total * (PackPhase.EDIT.toPercent() - PackPhase.EDIT.fromPercent()) / 100L;
        long due = editStart + (long) burstsDone * editSpan / burstsPlanned;
        if (ledger.completed() < due) return;
        runBurst();
    }

    private void runBurst() {
        burstThisTick = true;
        edits.burst(burstsDone++);
        ledger.writes(PackConfig.EDIT_BURST_WRITES);
    }

    private void driveBatches() {
        tickOps = 0;
        tickBatches = 0;
        tickAllowance = rate.beginTick(tickStartNanos);
        boolean rateLimited = false;
        while (!issuingDone) {
            if (tickOps >= tickAllowance) {
                rateLimited = true;
                break;
            }
            if (!batchOpen) {
                if (paced() && tickOps > 0 && budget.exhausted()) {
                    budgetCutTicks++;
                    break;
                }
                openBatch();
                continue;
            }
            stepBatch();
            if (batchOpen) {
                if (tickOps >= tickAllowance) rateLimited = true;
                else budgetCutTicks++;
                break;
            }
        }
        rate.endTick(tickStartNanos, tickOps);
        windowOps = rate.windowOps();
        if (rateLimited) rateCutTicks++;
        if (tickOps == 0 && !issuingDone) {
            if (rateLimited) rateIdleTicks++;
            else idleIssueTicks++;
        }
        maxBatchesInTick = Math.max(maxBatchesInTick, tickBatches);
    }

    private boolean paced() {
        return rate.cap() <= 0L;
    }

    private void openBatch() {
        int next = batchNo + 1;
        if (next >= planner.batchCount()) {
            issuingDone = true;
            return;
        }
        BatchPlanner.Batch b = planner.batch(next);
        batchNo = next;
        batchSize = b.size();
        profile = BatchProfile.of(setup.seed(), next);
        lanes.resetBatch();
        batchStartIndex = b.startIndex();
        batchIssued = 0;
        batchOpen = true;
        batchesOpened++;
        tickBatches++;
    }

    private void stepBatch() {
        while (batchIssued < batchSize) {
            if (tickOps >= tickAllowance) return;
            if (paced() && tickOps > 0 && budget.exhausted()) return;
            issueOne(batchStartIndex + batchIssued, batchIssued);
            batchIssued++;
            cursor++;
            tickOps++;
        }
        batchesClosed++;
        batchOpen = false;
        if (batchNo + 1 >= planner.batchCount()) issuingDone = true;
    }

    private void enterPhase(PackPhase next) {
        phase = next;
        marks.add(new PhaseMark(next, ledger.completed(), (clock.getAsLong() - startNanos) / 1_000_000L, ticks));
    }

    private void issueOne(long index, int indexInBatch) {
        PackPhase p = PackPhase.of(index, ledger.total());
        IssuePlan.fill(plan, setup.seed(), index, profile, indexInBatch, yRange, setup.thrashWorkers());
        int cx;
        int cz;
        if (plan.hotspot || p == PackPhase.PRIME) {
            int slot = plan.slot % PackConfig.HOTSPOT_CHUNKS;
            cx = hotspots.chunkX(slot);
            cz = hotspots.chunkZ(slot);
        } else {
            cx = setup.baseChunkX() + plan.slot % 8 - 4;
            cz = setup.baseChunkZ() + plan.slot / 8 - 4;
        }
        int x = (cx << 4) + plan.localX;
        int z = (cz << 4) + plan.localZ;
        ledger.issued();
        Outcome outcome = primary.read(plan.action, x, plan.y, z, plan.extra);
        lanes.record(plan.worker, plan.shared, outcome);
        ledger.complete(plan.action.family(), outcome, p);
        if (outcome == Outcome.PASS) {
            long digest = primary.lastDigest();
            sink.accept(digest);
            if (plan.shared) lanes.overlap(plan.cell, plan.action, digest, currentTick);
        }
        if (baseline != null && plan.action.baselineSampled() && baselineSampler.due(plan.action, index)) {
            Outcome sampled = baseline.read(plan.action, x, plan.y, z, plan.extra);
            baselineSampler.taken(plan.action, sampled);
            baselineSamples++;
        }
    }

    private void allocationIfDue() {
        if (phase == PackPhase.THRASH || phase == PackPhase.EDIT) {
            if (ticks > 0 && ticks % PackConfig.ALLOC_EVERY_TICKS == 0) allocPending = true;
        }
        if (!allocPending) return;
        if (budget.remainingNanos() < allocEstimateNanos && allocWaitTicks++ < 3) return;
        allocPending = false;
        allocWaitTicks = 0;
        int slot = (int) ((ticks / PackConfig.ALLOC_EVERY_TICKS) % PackConfig.HOTSPOT_CHUNKS);
        long before = clock.getAsLong();
        double bytes = primary.visitAllocationBytesPerCall(hotspots.chunkX(slot), hotspots.chunkZ(slot), PackConfig.ALLOC_CALLS);
        long cost = Math.max(0L, clock.getAsLong() - before);
        allocEstimateNanos = (allocEstimateNanos * 3L + cost) / 4L;
        if (bytes < 0.0) {
            allocUnsupported++;
            return;
        }
        allocSamples++;
        allocSum += bytes;
        allocMax = Math.max(allocMax, bytes);
    }

    private void recordHarness() {
        long used = Math.max(0L, clock.getAsLong() - tickStartNanos);
        lastHarnessNanos = used;
        harnessTick.record(used);
        harnessSumNanos += used;
        harnessMaxNanos = Math.max(harnessMaxNanos, used);
        if (paced() && used > budget.limitNanos() * 2L) overBudgetTicks++;
    }

    private void sampleCurve() {
        curve.add(new long[]{ticks, ledger.completed(), ledger.issuedCount(), lastTickNanos / 1000L, batchSize, batchNo, lastHarnessNanos / 1000L, burstsDone});
        if (curve.size() >= 2048) {
            List<long[]> kept = new ArrayList<>();
            for (int i = 0; i < curve.size(); i += 2) kept.add(curve.get(i));
            curve.clear();
            curve.addAll(kept);
            curveStride *= 2;
        }
    }

    private void finish(long now) {
        if (state == PackSessionState.FINISHED) return;
        endNanos = now;
        if (reachedTotalNanos == 0L && ledger.completed() >= ledger.total()) reachedTotalNanos = now;
        if (!stoppedEarly) {
            while (burstsDone < burstsPlanned) runBurst();
        }
        restoredPositions = edits.restore();
        spikes.finish();
        sink.close();
        phase = PackPhase.FINISHED;
        marks.add(new PhaseMark(PackPhase.FINISHED, ledger.completed(), (now - startNanos) / 1_000_000L, ticks));
        state = PackSessionState.FINISHED;
    }

    public List<long[]> curve() {
        return List.copyOf(curve);
    }

    public PackSetup setup() {
        return setup;
    }

    public PackSessionState state() {
        return state;
    }

    public PackPhase phase() {
        return phase;
    }

    public boolean isFinished() {
        return state == PackSessionState.FINISHED;
    }

    public OpsLedger ledger() {
        return ledger;
    }

    public CallRecorder recorder() {
        return recorder;
    }

    public EditBursts edits() {
        return edits;
    }

    public SpikeLog spikes() {
        return spikes;
    }

    public boolean budgetApplies() {
        return paced();
    }

    public ThrashLanes lanes() {
        return lanes;
    }

    public DataSink sink() {
        return sink;
    }

    public BatchPlanner planner() {
        return planner;
    }

    public TickBudget budget() {
        return budget;
    }

    public HotspotRegistry hotspots() {
        return hotspots;
    }

    public List<PhaseMark> marks() {
        return List.copyOf(marks);
    }

    public PerformanceStats tickStats() {
        return tickSampler.snapshotAsDurations();
    }

    public LatencyHistogram harnessTick() {
        return harnessTick;
    }

    public long ticks() {
        return ticks;
    }

    public int batchNumber() {
        return batchNo;
    }

    public int currentBatchSize() {
        return batchSize;
    }

    public long cursor() {
        return cursor;
    }

    public long batchesOpened() {
        return batchesOpened;
    }

    public long batchesClosed() {
        return batchesClosed;
    }

    public int maxBatchesInOneTick() {
        return maxBatchesInTick;
    }

    public long idleIssueTicks() {
        return idleIssueTicks;
    }

    public long rateCutTicks() {
        return rateCutTicks;
    }

    public long rateIdleTicks() {
        return rateIdleTicks;
    }

    public long opsPerSecondCap() {
        return rate.cap();
    }

    public long opsPerSecondNow() {
        return windowOps;
    }

    public long opsPerSecondPeak() {
        return rate.peak();
    }

    public double opsPerSecondAverage() {
        long millis = timeToFinishMillis();
        return millis <= 0L ? 0.0 : ledger.completed() * 1000.0 / millis;
    }

    public YRange yRange() {
        return yRange;
    }

    public long budgetCutTicks() {
        return budgetCutTicks;
    }

    public long overBudgetTicks() {
        return overBudgetTicks;
    }

    public double harnessMeanMillis() {
        return ticks == 0L ? 0.0 : harnessSumNanos / (double) Math.max(1L, ticks) / 1_000_000.0;
    }

    public double harnessMaxMillis() {
        return harnessMaxNanos / 1_000_000.0;
    }

    public double lastHarnessMillis() {
        return lastHarnessNanos / 1_000_000.0;
    }

    public double meanTickMillis() {
        return ticks == 0L ? 0.0 : msptSumNanos / (double) ticks / 1_000_000.0;
    }

    public double lastTickMillis() {
        return lastTickNanos / 1_000_000.0;
    }

    public long totalTickNanos() {
        return msptSumNanos;
    }

    public double tickAllocMeanKilobytes() {
        return tickAllocSamples == 0L ? -1.0 : tickAllocSum / (double) tickAllocSamples / 1024.0;
    }

    public double tickAllocMaxKilobytes() {
        return tickAllocSamples == 0L ? -1.0 : tickAllocMax / 1024.0;
    }

    public long wallMillis() {
        if (startNanos == 0L) return 0L;
        long end = endNanos != 0L ? endNanos : clock.getAsLong();
        return (end - startNanos) / 1_000_000L;
    }

    public long timeToFinishMillis() {
        if (startNanos == 0L) return 0L;
        if (reachedTotalNanos != 0L) return (reachedTotalNanos - startNanos) / 1_000_000L;
        if (state == PackSessionState.FINISHED && ledger.completed() >= ledger.total()) return wallMillis();
        return -1L;
    }

    public boolean stoppedEarly() {
        return stoppedEarly;
    }

    public String stopReason() {
        return stopReason;
    }

    public int restoredPositions() {
        return restoredPositions;
    }

    public long baselineSamples() {
        return baselineSamples;
    }

    public BaselineSampler baselineSampler() {
        return baselineSampler;
    }

    public double allocMeanBytes() {
        return allocSamples == 0 ? -1.0 : allocSum / allocSamples;
    }

    public double allocMaxBytes() {
        return allocSamples == 0 ? -1.0 : allocMax;
    }

    public int allocSamples() {
        return allocSamples;
    }

    public int allocUnsupported() {
        return allocUnsupported;
    }

    public int burstsPlanned() {
        return burstsPlanned;
    }

    public int burstsDone() {
        return burstsDone;
    }

    public double opsPerMsptMilli() {
        double totalMs = msptSumNanos / 1_000_000.0;
        return totalMs <= 0.0 ? 0.0 : ledger.completed() / totalMs;
    }
}
