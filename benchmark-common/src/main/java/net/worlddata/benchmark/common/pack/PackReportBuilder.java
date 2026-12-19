package net.worlddata.benchmark.common.pack;

import net.worlddata.benchmark.common.performance.PerformanceStats;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PackReportBuilder {

    private PackReportBuilder() {}

    public static PackReport build(PackSession s) {
        return build(s, null);
    }

    public static PackReport build(PackSession s, ArmRun otherArm) {
        Arm arm = s.setup().primary().arm();
        TimeComparison time = compare(s, arm, otherArm);
        List<String> problems = problems(s);
        Map<String, Object> json = json(s, arm, time, problems);
        String markdown = markdown(s, arm, time, problems);
        OpsLedger l = s.ledger();
        SpikeLog.Tick worstTick = s.spikes().worstTick();
        String summary = String.format(Locale.ROOT, "ATM_PACK V2 %s: %d/%d ops completed in %s, %.0f ops/s average, %.2f ops per ms of tick time, worst tick %.1f ms (%d ticks over %.0f ms), checks %s",
                arm.displayName(), l.completed(), l.total(), minutes(timeToFinishMillis(s)), s.opsPerSecondAverage(), s.opsPerMsptMilli(), worstTick == null ? 0.0 : worstTick.msptMillis(),
                s.spikes().ticksOver(), s.spikes().thresholdNanos() / 1_000_000.0, problems.isEmpty() ? "clean" : "FAILED (" + problems.size() + ")");
        return new PackReport(s.setup().runId(), arm, json, markdown, wideCsv(s, arm, time), latencyCsv(s, arm), curveCsv(s), spikesCsv(s), summary);
    }

    public static List<String> problems(PackSession s) {
        List<String> problems = new ArrayList<>();
        OpsLedger l = s.ledger();
        if (l.outcome(Outcome.FAIL) > 0L) problems.add(l.outcome(Outcome.FAIL) + " ops failed (an API call threw or returned an impossible value)");
        if (!l.balanced()) problems.add("ops issued and completed do not balance");
        EditBursts.Summary e = s.edits().summary();
        if (!e.clean()) problems.add("edit bursts: " + e.regionMissed() + " region tokens, " + e.versionMissed() + " chunk versions and " + e.changedMissed() + " changed-chunk reports missed, "
                + e.immediateMismatches() + " immediate read mismatches, " + e.heightMismatches() + " height mismatches, " + e.snapshotMismatches() + " snapshot mismatches, "
                + e.neighborhoodMismatches() + " neighborhood mismatches, " + e.writeFailures() + " failed writes");
        if (s.lanes().disagreements() > 0L) problems.add(s.lanes().disagreements() + " overlapping lane reads disagreed inside one tick");
        return problems;
    }

    static String rateText(long opsPerSecond) {
        return opsPerSecond > 0L ? "an ops per second cap of " + opsPerSecond : "no ops per second cap";
    }

    static long baselinePassed(PackSession s) {
        long passed = 0L;
        for (ReadAction action : ReadAction.values()) passed += s.baselineSampler().passed(action);
        return passed;
    }

    private static double unloadedShare(OpsLedger l) {
        return l.completed() == 0L ? 0.0 : l.outcome(Outcome.UNLOADED) * 100.0 / l.completed();
    }

    private static Map<String, Object> json(PackSession s, Arm arm, TimeComparison time, List<String> problems) {
        OpsLedger l = s.ledger();
        PerformanceStats tick = s.tickStats();
        Map<String, Object> root = new LinkedHashMap<>();
        Map<String, Object> run = new LinkedHashMap<>();
        run.put("runId", s.setup().runId());
        run.put("note", ReportNotes.HARNESS);
        run.put("model", ReportNotes.LIVE_MODEL);
        run.put("generatedAt", Instant.now().toString());
        run.put("arm", arm.displayName());
        run.put("workload", "ATM_PACK V2 live");
        run.put("coreVersion", arm == Arm.CORE ? s.setup().coreVersion() : "");
        run.put("sourceRequested", s.setup().armRequested().text());
        run.put("coreInstalled", s.setup().coreInstalled());
        run.put("side", s.setup().side());
        run.put("dimension", s.setup().dimension());
        run.put("minBuildHeight", s.setup().minBuildHeight());
        run.put("maxBuildHeight", s.setup().maxBuildHeight());
        run.put("arenaY", s.yRange().arenaY());
        run.put("hotspotRadiusChunks", s.hotspots().radius());
        run.put("opsPerSecondCap", s.opsPerSecondCap());
        run.put("opsPerSecondAverage", s.opsPerSecondAverage());
        run.put("opsPerSecondPeak", s.opsPerSecondPeak());
        run.put("seed", s.setup().seed());
        run.put("totalOps", l.total());
        run.put("completedOps", l.completed());
        run.put("issuedOps", l.issuedCount());
        run.put("stoppedEarly", s.stoppedEarly());
        run.put("wallMillis", s.wallMillis());
        run.put("ticks", s.ticks());
        run.put("opsPerMsptMs", s.opsPerMsptMilli());
        run.put("environment", s.setup().environment());
        run.put("provider", s.setup().primary().info());
        root.put("run", run);
        root.put("timeToFinishAllOps", time.json());

        Map<String, Object> checks = new LinkedHashMap<>();
        checks.put("clean", problems.isEmpty());
        checks.put("problems", problems);
        checks.put("unloadedSharePercent", unloadedShare(l));
        root.put("checks", checks);

        Map<String, Object> mspt = new LinkedHashMap<>();
        mspt.put("meanMs", s.meanTickMillis());
        mspt.put("p95Ms", tick.p95TickMillis());
        mspt.put("p99Ms", tick.p99TickMillis());
        mspt.put("maxMs", tick.maxTickMillis());
        mspt.put("tickAllocationMeanKb", s.tickAllocMeanKilobytes());
        mspt.put("tickAllocationMaxKb", s.tickAllocMaxKilobytes());
        mspt.put("spikes", spikesJson(s));
        root.put("mspt", mspt);

        Map<String, Object> harness = new LinkedHashMap<>();
        harness.put("callerPacingBudgetMs", s.budget().limitNanos() / 1_000_000.0);
        harness.put("callerPacingBudgetApplied", s.budgetApplies());
        harness.put("meanMs", s.harnessMeanMillis());
        harness.put("p50Ms", s.harnessTick().percentile(0.5) / 1_000_000.0);
        harness.put("p99Ms", s.harnessTick().percentile(0.99) / 1_000_000.0);
        harness.put("maxMs", s.harnessMaxMillis());
        harness.put("ticksPacedByCaller", s.budgetCutTicks());
        harness.put("ticksOverTwiceBudget", s.overBudgetTicks());
        root.put("harness", harness);

        BatchPlanner planner = s.planner();
        Map<String, Object> batches = new LinkedHashMap<>();
        batches.put("planned", planner.batchCount());
        batches.put("opened", s.batchesOpened());
        batches.put("closed", s.batchesClosed());
        batches.put("minSize", planner.minBatchSize());
        batches.put("maxSize", planner.maxBatchSize());
        batches.put("maxAllowedSize", PackConfig.BATCH_MAX_OPS);
        batches.put("maxOpenedInOneTick", s.maxBatchesInOneTick());
        batches.put("idleTicksWithWorkLeft", s.idleIssueTicks());
        batches.put("ticksHeldBackByOpsPerSecondCap", s.rateCutTicks());
        batches.put("idleTicksFromOpsPerSecondCap", s.rateIdleTicks());
        root.put("batches", batches);

        List<Object> phases = new ArrayList<>();
        for (PhaseMark mark : s.marks()) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("phase", mark.phase());
            p.put("atCompletedOps", mark.atCompletedOps());
            p.put("atWallMillis", mark.atWallMillis());
            p.put("atTick", mark.atTick());
            p.put("completedInPhase", l.phaseCompleted(mark.phase()));
            phases.add(p);
        }
        root.put("phases", phases);

        Map<String, Object> accounting = new LinkedHashMap<>();
        for (Outcome outcome : Outcome.values()) accounting.put(outcome.name().toLowerCase(Locale.ROOT), l.outcome(outcome));
        accounting.put("editWrites", l.writeCount());
        accounting.put("balanced", l.balanced());
        root.put("accounting", accounting);

        Map<String, Object> families = new LinkedHashMap<>();
        for (Family family : Family.values()) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("completed", l.familyCompleted(family));
            for (Outcome outcome : Outcome.values()) f.put(outcome.name().toLowerCase(Locale.ROOT), l.familyOutcome(family, outcome));
            f.put("coreCalls", s.recorder().familyCount(Arm.CORE, family));
            f.put("minecraftCalls", s.recorder().familyCount(Arm.VANILLA, family));
            families.put(family.name(), f);
        }
        root.put("families", families);

        List<Object> latency = new ArrayList<>();
        for (CallKind kind : CallKind.values()) {
            if (!armPresent(arm, kind)) continue;
            latency.add(latencyRow(s.recorder().snapshot(kind)));
        }
        root.put("latency", latency);

        List<Object> cross = new ArrayList<>();
        for (ReadAction action : ReadAction.values()) {
            if (!action.baselineSampled()) continue;
            CallSnapshot v = s.recorder().snapshot(action.vanilla());
            CallSnapshot a = s.recorder().snapshot(action.core());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("action", action.name());
            row.put("minecraftCall", action.vanilla().label());
            row.put("minecraftP50Ns", v.p50Nanos());
            row.put("minecraftP99Ns", v.p99Nanos());
            row.put("minecraftCount", v.count());
            row.put("coreCall", action.core().label());
            row.put("coreP50Ns", a.p50Nanos());
            row.put("coreP99Ns", a.p99Nanos());
            row.put("coreCount", a.count());
            row.put("ratioP50", v.p50Nanos() > 0L && a.count() > 0L ? a.p50Nanos() / (double) v.p50Nanos() : null);
            cross.add(row);
        }
        root.put("crossArm", cross);

        Map<String, Object> thrash = new LinkedHashMap<>();
        thrash.put("model", "synchronous lanes on the owning thread, no worker threads");
        thrash.put("lanes", s.lanes().lanes());
        thrash.put("laneOps", s.lanes().totalOps());
        thrash.put("overlapReads", s.lanes().overlapReads());
        thrash.put("overlapComparisons", s.lanes().comparisons());
        thrash.put("overlapDisagreements", s.lanes().disagreements());
        List<Object> lanes = new ArrayList<>();
        for (int w = 0; w < s.lanes().lanes(); w++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("lane", w);
            row.put("ops", s.lanes().ops(w));
            row.put("sharedCoordinateOps", s.lanes().sharedOps(w));
            row.put("notPassed", s.lanes().notPassed(w));
            lanes.add(row);
        }
        thrash.put("laneRows", lanes);
        root.put("thrash", thrash);

        EditBursts.Summary e = s.edits().summary();
        Map<String, Object> edits = new LinkedHashMap<>();
        edits.put("note", "Edits go through Minecraft Level.setBlock in a sky arena; WorldData Core is never asked to write. Core arm polls regionHash, chunkVersion and collectChangedInBox, the Minecraft arm rescans the same box.");
        edits.put("burstsPlanned", s.burstsPlanned());
        edits.put("bursts", e.bursts());
        edits.put("burstsSkippedUnloaded", e.skipped());
        edits.put("writes", e.writes());
        edits.put("writeFailures", e.writeFailures());
        for (EditBursts.Trace trace : EditBursts.Trace.values()) edits.put("writes_" + trace.name().toLowerCase(Locale.ROOT), s.edits().traceWrites(trace));
        edits.put("regionTokenMoved", e.regionMoved());
        edits.put("regionTokenMissed", e.regionMissed());
        edits.put("chunkVersionBumped", e.versionBumped());
        edits.put("chunkVersionMissed", e.versionMissed());
        edits.put("changedChunksDetected", e.changedDetected());
        edits.put("changedChunksMissed", e.changedMissed());
        edits.put("immediateReadsChecked", e.immediateChecked());
        edits.put("immediateReadMismatches", e.immediateMismatches());
        edits.put("heightsChecked", e.heightChecked());
        edits.put("heightMismatches", e.heightMismatches());
        edits.put("snapshotReadsChecked", e.snapshotChecked());
        edits.put("snapshotMismatches", e.snapshotMismatches());
        edits.put("neighborhoodReadsChecked", e.neighborhoodChecked());
        edits.put("neighborhoodMismatches", e.neighborhoodMismatches());
        edits.put("examples", e.examples());
        edits.put("positionsRestored", s.restoredPositions());
        root.put("editBursts", edits);

        Map<String, Object> alloc = new LinkedHashMap<>();
        alloc.put("samples", s.allocSamples());
        alloc.put("meanBytesPerCall", s.allocMeanBytes());
        alloc.put("maxBytesPerCall", s.allocMaxBytes());
        root.put("allocation", alloc);

        Map<String, Object> sink = new LinkedHashMap<>();
        sink.put("accepted", s.sink().accepted());
        sink.put("flushed", s.sink().flushed());
        sink.put("dropped", s.sink().dropped());
        sink.put("bytesWritten", s.sink().bytes());
        sink.put("ioFailed", s.sink().ioFailed());
        root.put("sink", sink);

        Map<String, Object> pairs = new LinkedHashMap<>();
        pairs.put("baselineSamples", s.baselineSamples());
        pairs.put("baselineSamplesPassed", baselinePassed(s));
        pairs.put("baselinePolicy", BaselineSampler.policyText());
        root.put("baseline", pairs);
        return root;
    }

    private static Map<String, Object> spikesJson(PackSession s) {
        SpikeLog log = s.spikes();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("thresholdMs", log.thresholdNanos() / 1_000_000.0);
        m.put("ticksOverThreshold", log.ticksOver());
        m.put("ticksOver100Ms", log.ticksSevere());
        m.put("excessMsOverThreshold", log.excessNanos() / 1_000_000.0);
        m.put("episodes", log.episodeCount());
        List<Object> worst = new ArrayList<>();
        for (SpikeLog.Tick t : log.worst()) worst.add(tickRow(t));
        m.put("worstTicks", worst);
        List<Object> episodes = new ArrayList<>();
        for (SpikeLog.Episode e : log.episodes()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("startTick", e.startTick());
            row.put("atSeconds", e.atMillis() / 1000.0);
            row.put("phase", e.phase());
            row.put("completedOps", e.completedOps());
            row.put("ticks", e.ticks());
            row.put("totalMs", e.totalMillis());
            row.put("peakMs", e.peakMillis());
            row.put("peakTick", e.peakTick());
            row.put("harnessSharePercent", e.harnessSharePercent());
            episodes.add(row);
        }
        m.put("episodeRows", episodes);
        return m;
    }

    private static Map<String, Object> tickRow(SpikeLog.Tick t) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("tick", t.tick());
        row.put("atSeconds", t.atMillis() / 1000.0);
        row.put("phase", t.phase());
        row.put("completedOps", t.completedOps());
        row.put("runPercent", t.runPercent());
        row.put("msptMs", t.msptMillis());
        row.put("harnessMs", t.harnessMillis());
        row.put("harnessSharePercent", t.harnessSharePercent());
        row.put("opsInTick", t.ops());
        row.put("editBurstInTick", t.editBurst());
        return row;
    }

    static long timeToFinishMillis(PackSession s) {
        long t = s.timeToFinishMillis();
        return t < 0L ? s.wallMillis() : t;
    }

    record TimeComparison(long totalOps, long minecraftMillis, String minecraftSource, long coreMillis, String coreSource, boolean comparable, String verdict, String note) {

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("totalOps", totalOps);
            m.put("minecraftFinishMillis", minecraftMillis);
            m.put("minecraftFinishDisplay", minecraftMillis > 0L ? minutes(minecraftMillis) : "not run yet");
            m.put("minecraftSource", minecraftSource);
            m.put("worldDataCoreFinishMillis", coreMillis);
            m.put("worldDataCoreFinishDisplay", coreMillis > 0L ? minutes(coreMillis) : "not run yet");
            m.put("worldDataCoreSource", coreSource);
            m.put("comparable", comparable);
            m.put("verdict", verdict);
            if (!note.isEmpty()) m.put("note", note);
            return m;
        }

        String markdown() {
            StringBuilder sb = new StringBuilder();
            sb.append("\n## Time to finish all ").append(totalOps).append(" ops\n\n");
            sb.append("| Side | Time to finish all ops | Ops per second | Source |\n|---|---|---|---|\n");
            sb.append("| Minecraft | ").append(cell(minecraftMillis)).append(" | ").append(rate(minecraftMillis)).append(" | ").append(minecraftSource).append(" |\n");
            sb.append("| WorldData Core | ").append(cell(coreMillis)).append(" | ").append(rate(coreMillis)).append(" | ").append(coreSource).append(" |\n");
            sb.append("\n").append(verdict).append("\n");
            if (!note.isEmpty()) sb.append("\n").append(note).append("\n");
            return sb.toString();
        }

        private String cell(long millis) {
            return millis > 0L ? minutes(millis) + " (" + String.format(Locale.ROOT, "%.1f", millis / 1000.0) + " s)" : "not run yet";
        }

        private String rate(long millis) {
            return millis > 0L ? String.format(Locale.ROOT, "%.0f", totalOps * 1000.0 / millis) : "n/a";
        }
    }

    private static TimeComparison compare(PackSession s, Arm arm, ArmRun other) {
        long total = s.ledger().total();
        long thisMillis = s.stoppedEarly() || s.timeToFinishMillis() < 0L ? -1L : s.timeToFinishMillis();
        String thisSource = thisMillis > 0L ? "this run (" + s.setup().runId() + ")" : "this run was stopped before finishing";
        long minecraft = arm == Arm.VANILLA ? Math.max(0L, thisMillis) : 0L;
        long core = arm == Arm.CORE ? Math.max(0L, thisMillis) : 0L;
        String minecraftSource = arm == Arm.VANILLA ? thisSource : "no saved Minecraft run";
        String coreSource = arm == Arm.CORE ? thisSource : "no saved WorldData Core run";
        boolean sameSeed = true;
        if (other != null && other.usable()) {
            String saved = "saved run " + other.runId() + " (" + other.totalOps() + " ops)";
            if (arm == Arm.CORE) {
                minecraft = other.finishMillis();
                minecraftSource = saved;
            } else {
                core = other.finishMillis();
                coreSource = saved;
            }
            sameSeed = other.seed() == s.setup().seed() && other.totalOps() == total && other.opsPerSecond() == s.setup().opsPerSecond();
        }
        boolean comparable = minecraft > 0L && core > 0L && sameSeed;
        String note = "";
        if (other != null && other.usable() && !sameSeed) {
            note = "The saved " + other.arm().displayName() + " run used " + other.totalOps() + " ops, seed " + other.seed() + " and " + rateText(other.opsPerSecond()) + "; run both sides with the same op count, seed and ops per second cap for a fair comparison.";
        } else if (minecraft <= 0L || core <= 0L) {
            note = "Run the same op count once with WorldData Core installed and once without it (a plain Minecraft run); the second report then shows both times side by side.";
        }
        boolean minecraftWithCore = arm == Arm.VANILLA ? s.setup().coreInstalled() : other != null && other.minecraftWithCoreInstalled();
        if (minecraftWithCore && (minecraft > 0L || arm == Arm.VANILLA)) {
            String caution = "The Minecraft run was made with WorldData Core installed: Core was not queried, but it was loaded and its hooks were active. Remove the Core jar for a pure Minecraft baseline.";
            note = note.isEmpty() ? caution : note + " " + caution;
        }
        String verdict;
        if (comparable) {
            long diff = Math.abs(minecraft - core);
            String faster = core < minecraft ? "WorldData Core" : "Minecraft";
            String slower = core < minecraft ? "Minecraft" : "WorldData Core";
            long slow = Math.max(minecraft, core);
            long fast = Math.min(minecraft, core);
            verdict = diff == 0L ? "Both sides finished in the same time."
                    : String.format(Locale.ROOT, "%s finished all %d ops %s faster than %s (%.1f %% less time, %.2fx).", faster, total, minutes(diff), slower,
                            diff * 100.0 / slow, slow / (double) fast);
        } else if (minecraft > 0L || core > 0L) {
            verdict = "Only one side has finished all ops so far, so there is nothing to compare yet.";
        } else {
            verdict = "No side has finished all ops yet.";
        }
        return new TimeComparison(total, minecraft, minecraftSource, core, coreSource, comparable, verdict, note);
    }

    public static String minutes(long millis) {
        long totalSeconds = Math.max(0L, Math.round(millis / 1000.0));
        long h = totalSeconds / 3600L;
        long m = (totalSeconds % 3600L) / 60L;
        long sec = totalSeconds % 60L;
        if (h > 0L) return String.format(Locale.ROOT, "%d:%02d:%02d hours", h, m, sec);
        return String.format(Locale.ROOT, "%d:%02d minutes", m, sec);
    }

    private static Map<String, Object> latencyRow(CallSnapshot c) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("call", c.kind().label());
        row.put("id", c.kind().csvId());
        row.put("arm", c.kind().arm().displayName());
        row.put("family", c.kind().family());
        row.put("total", c.count());
        row.put("passed", c.passed());
        row.put("failed", c.failed());
        row.put("unavailable", c.unavailable());
        row.put("unloaded", c.unloaded());
        row.put("minNs", c.minNanos());
        row.put("p50Ns", c.p50Nanos());
        row.put("p95Ns", c.p95Nanos());
        row.put("p99Ns", c.p99Nanos());
        row.put("meanNs", Math.round(c.meanNanos()));
        row.put("maxNs", c.maxNanos());
        row.put("failRate", c.failRate());
        row.put("unavailableRate", c.unavailableRate());
        return row;
    }

    private static boolean armPresent(Arm primary, CallKind kind) {
        return kind.arm() == Arm.VANILLA || primary == Arm.CORE;
    }

    private static String markdown(PackSession s, Arm arm, TimeComparison time, List<String> problems) {
        OpsLedger l = s.ledger();
        PerformanceStats tick = s.tickStats();
        StringBuilder sb = new StringBuilder();
        sb.append("# WorldData Core Test: pack run ").append(s.setup().runId()).append(" (ATM_PACK V2 live workload)\n\n");
        sb.append("> ").append(ReportNotes.HARNESS).append("\n\n");
        sb.append("> ").append(ReportNotes.LIVE_MODEL).append("\n\n");
        sb.append("| Item | Value |\n|---|---|\n");
        row(sb, "Arm", arm.displayName() + (arm == Arm.CORE ? " (WorldData Core " + s.setup().coreVersion() + " live reads, Minecraft write side, Minecraft paired baseline)" : " (Minecraft read and write side)"));
        row(sb, "Source", ArmResolver.sourceText(arm, s.setup().armRequested(), s.setup().coreInstalled()));
        if (arm == Arm.CORE) row(sb, "Minecraft baseline sampling", BaselineSampler.policyText() + "; " + s.baselineSamples() + " baseline reads, " + baselinePassed(s) + " successful");
        row(sb, "Side / dimension", s.setup().side() + " / " + s.setup().dimension());
        row(sb, "Completed / total ops", l.completed() + " / " + l.total() + (s.stoppedEarly() ? " (stopped early)" : ""));
        row(sb, "Wall duration", String.format(Locale.ROOT, "%.1f s", s.wallMillis() / 1000.0));
        row(sb, "Ops per second cap", s.opsPerSecondCap() > 0L ? s.opsPerSecondCap() + " ops/s (the per-tick time budget is bypassed)" : "none: as fast as the caller pacing allows");
        row(sb, "Ops per second average / peak in any 1 s window", String.format(Locale.ROOT, "%.0f / %d", s.opsPerSecondAverage(), s.opsPerSecondPeak()));
        row(sb, "Headline speed: ops per ms of server tick time", String.format(Locale.ROOT, "%.2f", s.opsPerMsptMilli()));
        row(sb, "Server tick time mean / p95 / p99 / max (context)", String.format(Locale.ROOT, "%.2f / %.2f / %.2f / %.2f ms", s.meanTickMillis(), tick.p95TickMillis(), tick.p99TickMillis(), tick.maxTickMillis()));
        row(sb, "Caller pacing per server tick (test mod only, WorldData Core has no budget)", s.budgetApplies()
                ? String.format(Locale.ROOT, "%.1f ms of op time per tick (ops per second is 0, so as many ops as that budget allows)", s.budget().limitNanos() / 1_000_000.0)
                : String.format(Locale.ROOT, "not applied: the ops per second cap of %d decides how many ops run each tick, even when that is more than %.1f ms of work", s.opsPerSecondCap(), s.budget().limitNanos() / 1_000_000.0));
        row(sb, "Harness time per tick mean / p50 / p99 / max", String.format(Locale.ROOT, "%.2f / %s / %s / %.2f ms", s.harnessMeanMillis(), nanos(s.harnessTick().percentile(0.5)), nanos(s.harnessTick().percentile(0.99)), s.harnessMaxMillis()));
        row(sb, "Server-thread allocation per tick (mean / max)", s.tickAllocMeanKilobytes() < 0.0 ? "not measured" : String.format(Locale.ROOT, "%.1f / %.1f KB", s.tickAllocMeanKilobytes(), s.tickAllocMaxKilobytes()));
        row(sb, "Thrash lanes / seed", s.setup().thrashWorkers() + " / " + s.setup().seed());
        row(sb, "Hotspot ring radius in chunks (only chunks Minecraft already holds are read)", String.valueOf(s.hotspots().radius()));
        sb.append(time.markdown());

        spikesMarkdown(sb, s);

        sb.append("\n## Checks\n\n");
        if (problems.isEmpty()) sb.append("All checks clean.\n");
        else for (String p : problems) sb.append("- FAILED: ").append(p).append("\n");

        sb.append("\n## Outcomes\n\n| Outcome | Ops |\n|---|---|\n");
        for (Outcome outcome : Outcome.values()) sb.append("| ").append(outcome).append(" | ").append(l.outcome(outcome)).append(" |\n");
        sb.append(String.format(Locale.ROOT, "\nUNLOADED means the chunk was not loaded by Minecraft when the op ran (%.2f %% of ops); the test mod never loads a chunk.\n", unloadedShare(l)));

        sb.append("\n## WorldData Core vs Minecraft (paired call on the same coordinates)\n\n");
        sb.append("| Read | Minecraft call | Minecraft p50 | Minecraft p99 | WorldData Core call | Core p50 | Core p99 | Ratio p50 (Core / Minecraft) |\n|---|---|---|---|---|---|---|---|\n");
        for (ReadAction action : ReadAction.values()) {
            if (!action.baselineSampled()) continue;
            CallSnapshot v = s.recorder().snapshot(action.vanilla());
            CallSnapshot a = s.recorder().snapshot(action.core());
            if (v.count() == 0L && a.count() == 0L) continue;
            String ratio = v.p50Nanos() > 0L && a.count() > 0L ? String.format(Locale.ROOT, "%.2fx", a.p50Nanos() / (double) v.p50Nanos()) : "n/a";
            sb.append("| ").append(action).append(" | ").append(action.vanilla().label()).append(" | ").append(v.count() == 0L ? "n/a" : nanos(v.p50Nanos())).append(" | ")
                    .append(v.count() == 0L ? "n/a" : nanos(v.p99Nanos())).append(" | ").append(action.core().label()).append(" | ").append(a.count() == 0L ? "n/a" : nanos(a.p50Nanos()))
                    .append(" | ").append(a.count() == 0L ? "n/a" : nanos(a.p99Nanos())).append(" | ").append(ratio).append(" |\n");
        }

        sb.append("\n## Speed / Latency (wall nanoseconds around the public call only)\n\n");
        sb.append("| Call | Side | Total | Passed | Failed | Unavailable | Unloaded | p50 | p99 |\n|---|---|---|---|---|---|---|---|---|\n");
        for (CallKind kind : CallKind.values()) {
            if (!armPresent(arm, kind)) continue;
            CallSnapshot c = s.recorder().snapshot(kind);
            if (c.count() == 0L) continue;
            sb.append("| ").append(kind.label()).append(" | ").append(kind.arm().displayName()).append(" | ").append(c.count()).append(" | ").append(c.passed()).append(" | ")
                    .append(c.failed()).append(" | ").append(c.unavailable()).append(" | ").append(c.unloaded())
                    .append(" | ").append(nanos(c.p50Nanos())).append(" | ").append(nanos(c.p99Nanos())).append(" |\n");
        }

        EditBursts.Summary e = s.edits().summary();
        sb.append("\n## Edit bursts and change detection\n\n| Item | Value |\n|---|---|\n");
        row(sb, "Bursts done / planned (skipped because the chunk was unloaded)", e.bursts() + " / " + s.burstsPlanned() + " (" + e.skipped() + ")");
        row(sb, "Block writes through Minecraft (failed) / positions restored after the run", e.writes() + " (" + e.writeFailures() + ") / " + s.restoredPositions());
        row(sb, "Region token moved / missed", e.regionMoved() + " / " + e.regionMissed());
        row(sb, "Chunk version bumped / missed", e.versionBumped() + " / " + e.versionMissed());
        row(sb, "Changed chunks reported / missed", e.changedDetected() + " / " + e.changedMissed());
        row(sb, "Immediate reads checked / mismatches (live reads must match Minecraft at once)", e.immediateChecked() + " / " + e.immediateMismatches());
        row(sb, "Heights checked / mismatches (MOTION_BLOCKING against Minecraft)", e.heightChecked() + " / " + e.heightMismatches());
        row(sb, "Snapshot reads checked / mismatches (fresh snapshot after the edit)", e.snapshotChecked() + " / " + e.snapshotMismatches());
        row(sb, "Neighborhood reads checked / mismatches", e.neighborhoodChecked() + " / " + e.neighborhoodMismatches());
        for (String example : e.examples()) row(sb, "Example", example);

        sb.append("\n## Thrash lanes\n\n| Item | Value |\n|---|---|\n");
        row(sb, "Lanes (synchronous, owning thread) / lane ops", s.lanes().lanes() + " / " + s.lanes().totalOps());
        row(sb, "Overlapping reads / comparisons / disagreements", s.lanes().overlapReads() + " / " + s.lanes().comparisons() + " / " + s.lanes().disagreements());

        sb.append("\n").append(ReportNotes.PACK_DETAIL).append("\n");
        return sb.toString();
    }

    private static void spikesMarkdown(StringBuilder sb, PackSession s) {
        SpikeLog log = s.spikes();
        double threshold = log.thresholdNanos() / 1_000_000.0;
        sb.append("\n## Slow ticks\n\n");
        sb.append(String.format(Locale.ROOT, "Ticks over %.0f ms: %d (of which over %.0f ms: %d), in %d episode(s); time beyond the threshold %.1f ms in total.\n",
                threshold, log.ticksOver(), PackConfig.SPIKE_SEVERE_NANOS / 1_000_000.0, log.ticksSevere(), log.episodeCount(), log.excessNanos() / 1_000_000.0));
        sb.append("\nThe harness share is how much of that tick's time was the test mod's own work (ops and edit bursts); the rest is the server, other mods, chunk work or the garbage collector.\n");
        sb.append("\n### Worst ").append(log.worst().size()).append(" ticks\n\n");
        sb.append("| # | At (since start) | Tick | Phase | Completed ops | MSPT | Harness | Harness share | Ops in tick | Edit burst |\n|---|---|---|---|---|---|---|---|---|---|\n");
        int rank = 1;
        for (SpikeLog.Tick t : log.worst()) {
            sb.append("| ").append(rank++).append(" | ").append(String.format(Locale.ROOT, "%.1f s (%.0f %% of the ops)", t.atMillis() / 1000.0, t.runPercent())).append(" | ").append(t.tick())
                    .append(" | ").append(t.phase().label()).append(" | ").append(t.completedOps()).append(" | ").append(String.format(Locale.ROOT, "%.2f ms", t.msptMillis()))
                    .append(" | ").append(String.format(Locale.ROOT, "%.2f ms", t.harnessMillis())).append(" | ").append(String.format(Locale.ROOT, "%.0f %%", t.harnessSharePercent()))
                    .append(" | ").append(t.ops()).append(" | ").append(t.editBurst() ? "yes" : "no").append(" |\n");
        }
        if (log.episodes().isEmpty()) {
            sb.append(String.format(Locale.ROOT, "\nNo tick went over %.0f ms.\n", threshold));
            return;
        }
        sb.append("\n### Spike episodes (consecutive ticks over the threshold)\n\n");
        sb.append("| At (since start) | Phase | After ops | Ticks | Total time | Peak | Peak tick | Harness share |\n|---|---|---|---|---|---|---|---|\n");
        for (SpikeLog.Episode e : log.episodes()) {
            sb.append("| ").append(String.format(Locale.ROOT, "%.1f s", e.atMillis() / 1000.0)).append(" | ").append(e.phase().label()).append(" | ").append(e.completedOps())
                    .append(" | ").append(e.ticks()).append(" | ").append(String.format(Locale.ROOT, "%.1f ms", e.totalMillis())).append(" | ").append(String.format(Locale.ROOT, "%.1f ms", e.peakMillis()))
                    .append(" | ").append(e.peakTick()).append(" | ").append(String.format(Locale.ROOT, "%.0f %%", e.harnessSharePercent())).append(" |\n");
        }
        if (log.episodeCount() > log.episodes().size()) sb.append("\n").append(log.episodeCount() - log.episodes().size()).append(" more episode(s) are only counted, see spikes.csv for the worst ticks.\n");
    }

    private static String spikesCsv(PackSession s) {
        StringBuilder sb = new StringBuilder("kind,rank,tick,at_seconds,phase,completed_ops,run_percent,mspt_ms,harness_ms,harness_share_percent,ops_in_tick,edit_burst\n");
        int rank = 1;
        for (SpikeLog.Tick t : s.spikes().worst()) {
            sb.append("worst,").append(rank++).append(',').append(t.tick()).append(',').append(String.format(Locale.ROOT, "%.3f,%s,%d,%.2f,%.3f,%.3f,%.1f,%d,%s", t.atMillis() / 1000.0, t.phase().name(),
                    t.completedOps(), t.runPercent(), t.msptMillis(), t.harnessMillis(), t.harnessSharePercent(), t.ops(), t.editBurst())).append('\n');
        }
        sb.append("\nepisode_start_tick,at_seconds,phase,completed_ops,ticks,total_ms,peak_ms,peak_tick,harness_share_percent\n");
        for (SpikeLog.Episode e : s.spikes().episodes()) {
            sb.append(e.startTick()).append(',').append(String.format(Locale.ROOT, "%.3f,%s,%d,%d,%.3f,%.3f,%d,%.1f", e.atMillis() / 1000.0, e.phase().name(), e.completedOps(), e.ticks(),
                    e.totalMillis(), e.peakMillis(), e.peakTick(), e.harnessSharePercent())).append('\n');
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, String key, String value) {
        sb.append("| ").append(key).append(" | ").append(value).append(" |\n");
    }

    private static String wideCsv(PackSession s, Arm arm, TimeComparison time) {
        OpsLedger l = s.ledger();
        PerformanceStats tick = s.tickStats();
        EditBursts.Summary e = s.edits().summary();
        List<String> names = new ArrayList<>();
        List<String> values = new ArrayList<>();
        add(names, values, "run_id", s.setup().runId());
        add(names, values, "arm", arm.name());
        add(names, values, "core_version", arm == Arm.CORE ? s.setup().coreVersion() : "");
        add(names, values, "total_ops", String.valueOf(l.total()));
        add(names, values, "completed_ops", String.valueOf(l.completed()));
        add(names, values, "wall_ms", String.valueOf(s.wallMillis()));
        add(names, values, "time_to_finish_ms", String.valueOf(timeToFinishMillis(s)));
        add(names, values, "minecraft_time_to_finish_ms", String.valueOf(time.minecraftMillis()));
        add(names, values, "worlddata_core_time_to_finish_ms", String.valueOf(time.coreMillis()));
        add(names, values, "ops_per_mspt_ms", String.format(Locale.ROOT, "%.4f", s.opsPerMsptMilli()));
        add(names, values, "ops_per_second_cap", String.valueOf(s.opsPerSecondCap()));
        add(names, values, "ops_per_second_avg", String.format(Locale.ROOT, "%.2f", s.opsPerSecondAverage()));
        add(names, values, "ops_per_second_peak", String.valueOf(s.opsPerSecondPeak()));
        add(names, values, "mspt_mean_ms", String.format(Locale.ROOT, "%.4f", s.meanTickMillis()));
        add(names, values, "mspt_p99_ms", String.format(Locale.ROOT, "%.4f", tick.p99TickMillis()));
        SpikeLog.Tick worst = s.spikes().worstTick();
        add(names, values, "mspt_worst_ms", String.format(Locale.ROOT, "%.4f", worst == null ? 0.0 : worst.msptMillis()));
        add(names, values, "mspt_worst_at_seconds", String.format(Locale.ROOT, "%.3f", worst == null ? 0.0 : worst.atMillis() / 1000.0));
        add(names, values, "mspt_ticks_over_threshold", String.valueOf(s.spikes().ticksOver()));
        add(names, values, "mspt_spike_episodes", String.valueOf(s.spikes().episodeCount()));
        add(names, values, "outcome_pass", String.valueOf(l.outcome(Outcome.PASS)));
        add(names, values, "outcome_unloaded", String.valueOf(l.outcome(Outcome.UNLOADED)));
        add(names, values, "outcome_unavailable", String.valueOf(l.outcome(Outcome.UNAVAILABLE)));
        add(names, values, "outcome_fail", String.valueOf(l.outcome(Outcome.FAIL)));
        add(names, values, "edit_bursts", String.valueOf(e.bursts()));
        add(names, values, "edit_region_missed", String.valueOf(e.regionMissed()));
        add(names, values, "edit_version_missed", String.valueOf(e.versionMissed()));
        add(names, values, "edit_changed_missed", String.valueOf(e.changedMissed()));
        add(names, values, "edit_immediate_mismatches", String.valueOf(e.immediateMismatches()));
        add(names, values, "edit_height_mismatches", String.valueOf(e.heightMismatches()));
        add(names, values, "edit_snapshot_mismatches", String.valueOf(e.snapshotMismatches()));
        add(names, values, "edit_neighborhood_mismatches", String.valueOf(e.neighborhoodMismatches()));
        add(names, values, "lane_overlap_disagreements", String.valueOf(s.lanes().disagreements()));
        add(names, values, "checks_clean", String.valueOf(problems(s).isEmpty()));
        for (CallKind kind : CallKind.values()) {
            if (!armPresent(arm, kind)) continue;
            CallSnapshot c = s.recorder().snapshot(kind);
            String id = "latency_" + kind.csvId();
            add(names, values, id + "_count", String.valueOf(c.count()));
            add(names, values, id + "_p50_ns", String.valueOf(c.p50Nanos()));
            add(names, values, id + "_p95_ns", String.valueOf(c.p95Nanos()));
            add(names, values, id + "_p99_ns", String.valueOf(c.p99Nanos()));
            add(names, values, id + "_mean_ns", String.valueOf(Math.round(c.meanNanos())));
            add(names, values, id + "_max_ns", String.valueOf(c.maxNanos()));
        }
        return String.join(",", names) + "\n" + String.join(",", values) + "\n";
    }

    private static void add(List<String> names, List<String> values, String name, String value) {
        names.add(name);
        values.add(value);
    }

    private static String latencyCsv(PackSession s, Arm arm) {
        StringBuilder sb = new StringBuilder("call_id,call,side,family,total,passed,failed,unavailable,unloaded,min_ns,p50_ns,p95_ns,p99_ns,mean_ns,max_ns,fail_rate,unavailable_rate\n");
        for (CallKind kind : CallKind.values()) {
            if (!armPresent(arm, kind)) continue;
            CallSnapshot c = s.recorder().snapshot(kind);
            sb.append(kind.csvId()).append(',').append('"').append(kind.label()).append('"').append(',').append(kind.arm().displayName()).append(',').append(kind.family()).append(',')
                    .append(c.count()).append(',').append(c.passed()).append(',').append(c.failed()).append(',')
                    .append(c.unavailable()).append(',').append(c.unloaded()).append(',').append(c.minNanos()).append(',').append(c.p50Nanos()).append(',').append(c.p95Nanos()).append(',').append(c.p99Nanos()).append(',')
                    .append(Math.round(c.meanNanos())).append(',').append(c.maxNanos()).append(',')
                    .append(String.format(Locale.ROOT, "%.5f,%.5f", c.failRate(), c.unavailableRate())).append('\n');
        }
        return sb.toString();
    }

    private static String curveCsv(PackSession s) {
        StringBuilder sb = new StringBuilder("tick,completed_ops,issued_ops,tick_micros,batch_size,batch_no,harness_micros,edit_bursts\n");
        for (long[] p : s.curve()) {
            sb.append(p[0]).append(',').append(p[1]).append(',').append(p[2]).append(',').append(p[3]).append(',').append(p[4]).append(',').append(p[5]).append(',').append(p[6]).append(',').append(p[7]).append('\n');
        }
        return sb.toString();
    }

    public static String nanos(long n) {
        if (n >= 1_000_000L) return String.format(Locale.ROOT, "%.2f ms", n / 1_000_000.0);
        if (n >= 1_000L) return String.format(Locale.ROOT, "%.1f us", n / 1_000.0);
        return n + " ns";
    }
}
