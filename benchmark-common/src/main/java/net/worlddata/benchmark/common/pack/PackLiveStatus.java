package net.worlddata.benchmark.common.pack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public record PackLiveStatus(
        PackSessionState state,
        PackPhase phase,
        Arm arm,
        long completed,
        long total,
        long issued,
        long pass,
        long unloaded,
        long unavailable,
        long fail,
        double tickMillis,
        double harnessMillis,
        int batch,
        int batchCount,
        int batchSize,
        long p50BlockNanos,
        long p50StateIdNanos,
        long p50VanillaNanos,
        int burstsDone,
        int burstsPlanned,
        long elapsedMillis,
        long opsPerSecond,
        long opsPerSecondCap,
        double worstTickMillis,
        long spikeTicks
) {

    public static PackLiveStatus from(PackSession s) {
        OpsLedger l = s.ledger();
        CallRecorder r = s.recorder();
        return new PackLiveStatus(s.state(), s.phase(), s.setup().primary().arm(), l.completed(), l.total(), l.issuedCount(),
                l.outcome(Outcome.PASS), l.outcome(Outcome.UNLOADED), l.outcome(Outcome.UNAVAILABLE), l.outcome(Outcome.FAIL),
                s.lastTickMillis(), s.lastHarnessMillis(), s.batchNumber() + 1, s.planner().batchCount(), s.currentBatchSize(),
                r.p50(CallKind.C_BLOCK_AT), r.p50(CallKind.C_STATE_ID), r.p50(CallKind.V_BLOCK_STATE),
                s.burstsDone(), s.burstsPlanned(), s.wallMillis(), s.opsPerSecondNow(), s.opsPerSecondCap(),
                s.spikes().worstTick() == null ? 0.0 : s.spikes().worstTick().msptMillis(), s.spikes().ticksOver());
    }

    public double percentDone() {
        return total == 0L ? 0.0 : Math.min(100.0, completed * 100.0 / total);
    }

    public String statusLine() {
        return String.format(Locale.ROOT, "ATM_PACK V2 %s %s arm=%s %s completed %d/%d (%.1f %%) pass=%d unloaded=%d unavailable=%d fail=%d mspt=%.1f harness=%.2f ms batch=%d/%d (%d ops) edit bursts=%d/%d ops/s=%s worst mspt=%.1f ms spike ticks=%d",
                state, phase, arm.displayName(), PackReportBuilder.minutes(elapsedMillis), completed, total, percentDone(), pass, unloaded, unavailable, fail,
                tickMillis, harnessMillis, batch, batchCount, batchSize, burstsDone, burstsPlanned,
                opsPerSecondCap > 0L ? opsPerSecond + "/" + opsPerSecondCap : String.valueOf(opsPerSecond), worstTickMillis, spikeTicks);
    }

    public static List<String> latencyLines(PackSession s) {
        List<String> lines = new ArrayList<>();
        lines.add("Per-API p50 / p99 (calls)");
        for (CallKind kind : CallKind.values()) {
            CallSnapshot c = s.recorder().snapshot(kind);
            if (c.count() == 0L) continue;
            lines.add(String.format(Locale.ROOT, "%s %s: p50 %s p99 %s (%d)", kind.arm() == Arm.CORE ? "A" : "V", kind.label(),
                    PackReportBuilder.nanos(c.p50Nanos()), PackReportBuilder.nanos(c.p99Nanos()), c.count()));
        }
        return lines;
    }

    public static List<String> coverageLines(PackSession s) {
        List<String> lines = new ArrayList<>();
        for (Family family : Family.values()) {
            lines.add(String.format(Locale.ROOT, "%s: WorldData Core %d, Minecraft %d, ops %d", family.label(), s.recorder().familyCount(Arm.CORE, family),
                    s.recorder().familyCount(Arm.VANILLA, family), s.ledger().familyCompleted(family)));
        }
        return lines;
    }

    public static List<String> spikeLines(PackSession s) {
        SpikeLog log = s.spikes();
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "Slow ticks: %d ticks over %.0f ms (%d over %.0f ms) in %d episode(s), %.1f ms beyond the threshold in total",
                log.ticksOver(), log.thresholdNanos() / 1_000_000.0, log.ticksSevere(), PackConfig.SPIKE_SEVERE_NANOS / 1_000_000.0, log.episodeCount(), log.excessNanos() / 1_000_000.0));
        int rank = 1;
        for (SpikeLog.Tick t : log.worst()) {
            lines.add(String.format(Locale.ROOT, "#%d %.2f ms at %s (tick %d, %s, after %d ops, harness %.2f ms = %.0f %%, %d ops in tick%s)", rank++, t.msptMillis(),
                    PackReportBuilder.minutes(t.atMillis()), t.tick(), t.phase().label(), t.completedOps(), t.harnessMillis(), t.harnessSharePercent(), t.ops(), t.editBurst() ? ", edit burst" : ""));
        }
        for (SpikeLog.Episode e : log.episodes()) {
            lines.add(String.format(Locale.ROOT, "episode at %s: %d tick(s), %.1f ms in total, peak %.1f ms (%s, after %d ops)", PackReportBuilder.minutes(e.atMillis()), e.ticks(),
                    e.totalMillis(), e.peakMillis(), e.phase().label(), e.completedOps()));
        }
        return lines;
    }
}
