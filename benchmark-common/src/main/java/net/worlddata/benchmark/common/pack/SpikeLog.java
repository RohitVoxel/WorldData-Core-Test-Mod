package net.worlddata.benchmark.common.pack;

import java.util.ArrayList;
import java.util.List;

public final class SpikeLog {

    public record Tick(long tick, long atMillis, PackPhase phase, long completedOps, long totalOps, long msptNanos, long harnessNanos, int ops, boolean editBurst) {

        public double msptMillis() {
            return msptNanos / 1_000_000.0;
        }

        public double harnessMillis() {
            return harnessNanos / 1_000_000.0;
        }

        public double harnessSharePercent() {
            return msptNanos <= 0L ? 0.0 : Math.min(100.0, harnessNanos * 100.0 / msptNanos);
        }

        public double runPercent() {
            return totalOps <= 0L ? 0.0 : Math.min(100.0, completedOps * 100.0 / totalOps);
        }
    }

    public record Episode(long startTick, long atMillis, PackPhase phase, long completedOps, long totalOps, int ticks, long totalNanos, long peakNanos, long peakTick, long harnessNanos) {

        public double totalMillis() {
            return totalNanos / 1_000_000.0;
        }

        public double peakMillis() {
            return peakNanos / 1_000_000.0;
        }

        public double harnessSharePercent() {
            return totalNanos <= 0L ? 0.0 : Math.min(100.0, harnessNanos * 100.0 / totalNanos);
        }
    }

    private final long thresholdNanos;
    private final List<Tick> worst = new ArrayList<>();
    private final List<Episode> episodes = new ArrayList<>();
    private long over;
    private long severe;
    private long excessNanos;
    private long episodeCount;
    private boolean open;
    private long epStartTick;
    private long epAtMillis;
    private PackPhase epPhase;
    private long epCompleted;
    private long epTotal;
    private int epTicks;
    private long epTotalNanos;
    private long epPeakNanos;
    private long epPeakTick;
    private long epHarnessNanos;

    public SpikeLog() {
        this(PackConfig.SPIKE_THRESHOLD_NANOS);
    }

    public SpikeLog(long thresholdNanos) {
        this.thresholdNanos = thresholdNanos;
    }

    public void sample(long tick, long atMillis, PackPhase phase, long completedOps, long totalOps, long msptNanos, long harnessNanos, int ops, boolean editBurst) {
        Tick t = new Tick(tick, atMillis, phase, completedOps, totalOps, msptNanos, harnessNanos, ops, editBurst);
        keepWorst(t);
        if (msptNanos > thresholdNanos) {
            over++;
            excessNanos += msptNanos - thresholdNanos;
            if (msptNanos > PackConfig.SPIKE_SEVERE_NANOS) severe++;
            extend(t);
        } else {
            closeEpisode();
        }
    }

    public void finish() {
        closeEpisode();
    }

    private void keepWorst(Tick t) {
        if (worst.size() >= PackConfig.SPIKE_WORST_KEPT && t.msptNanos() <= worst.get(worst.size() - 1).msptNanos()) return;
        int at = worst.size();
        for (int i = 0; i < worst.size(); i++) {
            if (t.msptNanos() > worst.get(i).msptNanos()) {
                at = i;
                break;
            }
        }
        worst.add(at, t);
        if (worst.size() > PackConfig.SPIKE_WORST_KEPT) worst.remove(worst.size() - 1);
    }

    private void extend(Tick t) {
        if (!open) {
            open = true;
            epStartTick = t.tick();
            epAtMillis = t.atMillis();
            epPhase = t.phase();
            epCompleted = t.completedOps();
            epTotal = t.totalOps();
            epTicks = 0;
            epTotalNanos = 0L;
            epPeakNanos = 0L;
            epPeakTick = t.tick();
            epHarnessNanos = 0L;
        }
        epTicks++;
        epTotalNanos += t.msptNanos();
        epHarnessNanos += t.harnessNanos();
        if (t.msptNanos() > epPeakNanos) {
            epPeakNanos = t.msptNanos();
            epPeakTick = t.tick();
        }
    }

    private void closeEpisode() {
        if (!open) return;
        open = false;
        episodeCount++;
        if (episodes.size() < PackConfig.SPIKE_EPISODES_KEPT) {
            episodes.add(new Episode(epStartTick, epAtMillis, epPhase, epCompleted, epTotal, epTicks, epTotalNanos, epPeakNanos, epPeakTick, epHarnessNanos));
        }
    }

    public long thresholdNanos() {
        return thresholdNanos;
    }

    public long ticksOver() {
        return over;
    }

    public long ticksSevere() {
        return severe;
    }

    public long excessNanos() {
        return excessNanos;
    }

    public long episodeCount() {
        return episodeCount + (open ? 1 : 0);
    }

    public List<Tick> worst() {
        return List.copyOf(worst);
    }

    public List<Episode> episodes() {
        return List.copyOf(episodes);
    }

    public Tick worstTick() {
        return worst.isEmpty() ? null : worst.get(0);
    }
}
