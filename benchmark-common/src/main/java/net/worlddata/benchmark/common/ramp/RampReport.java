package net.worlddata.benchmark.common.ramp;

import net.worlddata.benchmark.common.bench.BenchReport;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.ReportNotes;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class RampReport {

    public static final String TITLE = "WorldData Core Test ramp: how many operations per second a source can sustain";

    private RampReport() {}

    public static List<String> fileLines(RampResult result) {
        RampConfig config = result.config();
        List<String> lines = new ArrayList<>();
        lines.add(TITLE);
        lines.add(ReportNotes.HARNESS);
        lines.add("Run: " + result.runId());
        lines.add("Dimension: " + result.dimension());
        lines.add("Source: " + config.source().text() + (result.has(Arm.CORE) ? ", WorldData Core " + result.coreVersion() : ""));
        lines.add("Result: " + (result.complete() ? "complete" : "partial, " + result.stopReason()));
        lines.add(String.format(Locale.ROOT, "Method: the requested rate starts at %,d ops/s and grows by a factor of %.1f every second. A step keeps up when the achieved rate is at least %.0f %% of the requested rate. A source is saturated after %d steps in a row that do not keep up.",
                config.startOpsPerSecond(), RampConfig.GROWTH, RampConfig.KEEP_UP_RATIO * 100.0, RampConfig.BEHIND_STEPS_TO_STOP));
        lines.add(String.format(Locale.ROOT, "Issue ceiling: at most %.0f ms of each server tick is spent issuing ops; ops that do not fit are dropped and counted, so a source that is too slow shows an achieved rate below the requested one.", config.tickIssueMillis()));
        lines.add("Hotspot radius: " + result.hotspotRadius() + " chunks around the start position, only chunks Minecraft held at the start are read");
        lines.add("Total time: " + BenchReport.duration(result.wallNanos()));
        lines.addAll(headline(result));
        for (ArmRamp ramp : result.arms()) {
            lines.add("");
            lines.addAll(stepTable(ramp));
        }
        lines.add("");
        lines.addAll(outcomes(result));
        lines.add("");
        lines.addAll(notes());
        return lines;
    }

    public static List<String> chatLines(RampResult result) {
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "WorldData Core Test ramp (%s): %s", result.complete() ? "complete" : "partial, " + result.stopReason(), BenchReport.duration(result.wallNanos())));
        lines.addAll(headline(result));
        return lines;
    }

    static List<String> headline(RampResult result) {
        List<String> lines = new ArrayList<>();
        for (ArmRamp ramp : result.arms()) lines.add(armHeadline(ramp));
        ArmRamp core = result.arm(Arm.CORE);
        ArmRamp minecraft = result.arm(Arm.VANILLA);
        if (core != null && minecraft != null) {
            lines.add("WorldData Core compared with Minecraft: " + ratio(core.maxSustainedOpsPerSecond(), minecraft.maxSustainedOpsPerSecond(), "sustained ops/s")
                    + ", " + ratio(core.peakOpsPerSecond(), minecraft.peakOpsPerSecond(), "peak ops/s"));
        }
        return lines;
    }

    static String armHeadline(ArmRamp ramp) {
        RampStep best = ramp.best();
        StringBuilder text = new StringBuilder(ramp.arm().displayName()).append(": ");
        if (best == null) {
            text.append("no step kept up with the requested rate");
            RampStep peak = ramp.peak();
            if (peak != null) text.append(String.format(Locale.ROOT, ", peak %s ops/s", number(peak.achievedOpsPerSecond())));
        } else {
            text.append(String.format(Locale.ROOT, "max sustained %s ops/s (%s useful ops per ms of issue time, %s ns per op)", number(best.achievedOpsPerSecond()), number(best.opsPerMs()), number(best.nanosPerOp())));
            text.append(String.format(Locale.ROOT, ", peak %s ops/s", number(ramp.peakOpsPerSecond())));
        }
        text.append("; ended: ").append(ramp.endReason());
        if (!ramp.saturated() && best != null) text.append(" (the sustained rate is a lower bound)");
        return text.toString();
    }

    static List<String> stepTable(ArmRamp ramp) {
        List<String> lines = new ArrayList<>();
        lines.add(ramp.arm().displayName() + " steps");
        lines.add(String.format(Locale.ROOT, "%-5s %16s %16s %14s %10s %8s %12s %12s %8s", "step", "requested ops/s", "achieved ops/s", "ops per ms", "ns per op", "busy %", "dropped", "useful ops", "kept up"));
        for (RampStep step : ramp.steps()) {
            lines.add(String.format(Locale.ROOT, "%-5d %16s %16s %14s %10s %8.1f %12s %12s %8s", step.index(), String.format(Locale.ROOT, "%,d", step.requestedOpsPerSecond()),
                    number(step.achievedOpsPerSecond()), number(step.opsPerMs()), number(step.nanosPerOp()), step.busyPercent(), String.format(Locale.ROOT, "%,d", step.dropped()),
                    String.format(Locale.ROOT, "%,d", step.pass()), step.keptUp() ? "yes" : "no"));
        }
        return lines;
    }

    static List<String> outcomes(RampResult result) {
        List<String> lines = new ArrayList<>();
        lines.add("Outcomes over all steps");
        lines.add(String.format(Locale.ROOT, "%-16s %14s %14s %14s %14s %14s", "source", "ops issued", "useful", "unloaded", "unavailable", "failed"));
        for (ArmRamp ramp : result.arms()) {
            lines.add(String.format(Locale.ROOT, "%-16s %14s %14s %14s %14s %14s", ramp.arm().displayName(), String.format(Locale.ROOT, "%,d", ramp.issued()), String.format(Locale.ROOT, "%,d", ramp.pass()),
                    String.format(Locale.ROOT, "%,d", ramp.unloaded()), String.format(Locale.ROOT, "%,d", ramp.unavailable()), String.format(Locale.ROOT, "%,d", ramp.failed())));
        }
        return lines;
    }

    static List<String> notes() {
        List<String> lines = new ArrayList<>();
        lines.add("Notes");
        lines.add("- Both sources read the same positions in the same order from a pre-planned list, so planning costs nothing inside a tick.");
        lines.add("- Useful ops per ms divide the ops that returned data by the time spent issuing them; the achieved rate divides all issued ops by the wall time of the step.");
        lines.add("- A sustained rate that stopped at the cap, at a stop request or at the time limit is a lower bound, not a limit.");
        lines.add("- Synthetic loop on the server thread: it shows how fast the calls are in this test, not how a modpack will behave.");
        return lines;
    }

    static String number(double value) {
        if (value >= 100.0) return String.format(Locale.ROOT, "%,.0f", value);
        if (value >= 10.0) return String.format(Locale.ROOT, "%,.1f", value);
        return String.format(Locale.ROOT, "%,.2f", value);
    }

    static String ratio(double first, double second, String what) {
        if (second <= 0.0) return what + " n/a";
        return String.format(Locale.ROOT, "%.2fx the %s", first / second, what);
    }
}
