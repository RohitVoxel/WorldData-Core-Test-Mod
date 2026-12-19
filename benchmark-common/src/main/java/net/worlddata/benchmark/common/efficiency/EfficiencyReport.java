package net.worlddata.benchmark.common.efficiency;

import net.worlddata.benchmark.common.bench.BenchReport;
import net.worlddata.benchmark.common.pack.Arm;
import net.worlddata.benchmark.common.pack.Family;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class EfficiencyReport {

    public static final String TITLE = "WorldData Core Test efficiency: useful operations in a fixed window of server time";

    private EfficiencyReport() {}

    public static List<String> fileLines(EfficiencyResult result) {
        EfficiencyConfig config = result.config();
        List<String> lines = new ArrayList<>();
        lines.add(TITLE);
        lines.add("Run: " + result.runId());
        lines.add("Dimension: " + result.dimension());
        lines.add("Scope: " + config.scope().text() + ", source: " + config.source().text()
                + (result.has(Arm.CORE) ? ", WorldData Core " + result.coreVersion() : ""));
        lines.add("Result: " + (result.complete() ? "complete" : "partial, " + result.stopReason()));
        lines.add(String.format(Locale.ROOT, "Window: %.2f ms of server thread time at the start of a tick, %d measured windows per API (%d for the mixed workload) after %d warm-up windows that are not counted",
                config.windowMillis(), config.windows(), config.windows() * EfficiencyConfig.MIX_FACTOR, EfficiencyConfig.WARMUP_WINDOWS));
        if (result.arms().size() > 1) {
            lines.add("Both sides get one window each in alternating ticks and read the same positions in the same order");
        }
        lines.add("Useful operation: one call that returned data. Calls on chunks that are not loaded, data that was unavailable and failed calls are counted apart and are never counted as useful");
        lines.add(String.format(Locale.ROOT, "Ticks used: %d in %s, server tick time during the run: mean %.2f ms, p99 %.2f ms, max %.2f ms (this includes the %.2f ms window itself)",
                result.ticks(), BenchReport.duration(result.wallNanos()), result.msptMeanMs(), result.msptP99Ms(), result.msptMaxMs(), config.windowMillis()));
        lines.add("Hotspot radius: " + result.hotspotRadius() + " chunks around the start position, only chunks Minecraft held at the start are read");
        lines.addAll(headline(result));
        lines.add("");
        lines.addAll(familyLines(result));
        lines.add("");
        lines.addAll(apiLines(result));
        lines.add("");
        lines.addAll(notes(result));
        return lines;
    }

    public static List<String> chatLines(EfficiencyResult result) {
        List<String> lines = new ArrayList<>();
        EfficiencyConfig config = result.config();
        lines.add(String.format(Locale.ROOT, "WorldData Core Test efficiency (%s): %.2f ms window, %d ticks, %s", result.complete() ? "complete" : "partial, " + result.stopReason(),
                config.windowMillis(), result.ticks(), BenchReport.duration(result.wallNanos())));
        lines.addAll(headline(result));
        for (Family family : families(result)) {
            lines.add(familyChat(result, family));
        }
        return lines;
    }

    static List<String> headline(EfficiencyResult result) {
        List<String> lines = new ArrayList<>();
        int mix = mixIndex(result);
        if (mix < 0) return lines;
        StageStats core = result.stats(mix, Arm.CORE);
        StageStats minecraft = result.stats(mix, Arm.VANILLA);
        double window = result.config().windowMillis();
        if (core != null) {
            lines.add(String.format(Locale.ROOT, "Mixed workload, WorldData Core: %s useful ops per ms of server time (%s per %.2f ms window), per window p10 %s, p50 %s, p90 %s ops/ms",
                    number(core.opsPerMs()), number(core.opsPerMs() * window), window, number(core.windowRate(0.10)), number(core.windowRate(0.50)), number(core.windowRate(0.90))));
        }
        if (minecraft != null) {
            lines.add(String.format(Locale.ROOT, "Mixed workload, Minecraft: %s useful ops per ms of server time (%s per %.2f ms window), per window p10 %s, p50 %s, p90 %s ops/ms",
                    number(minecraft.opsPerMs()), number(minecraft.opsPerMs() * window), window, number(minecraft.windowRate(0.10)), number(minecraft.windowRate(0.50)), number(minecraft.windowRate(0.90))));
        }
        if (core != null && minecraft != null) {
            lines.add("Mixed workload, WorldData Core compared with Minecraft: " + ratio(core.opsPerMs(), minecraft.opsPerMs()));
        }
        return lines;
    }

    static List<String> familyLines(EfficiencyResult result) {
        List<String> lines = new ArrayList<>();
        lines.add("Per family (useful ops per ms over every API of the family, equal weight per API)");
        lines.add(String.format(Locale.ROOT, "%-52s %16s %16s %12s", "Family", "Core ops/ms", "Minecraft ops/ms", "Core / MC"));
        for (Family family : families(result)) {
            double core = familyRate(result, family, Arm.CORE);
            double minecraft = familyRate(result, family, Arm.VANILLA);
            lines.add(String.format(Locale.ROOT, "%-52s %16s %16s %12s", family.label(), result.has(Arm.CORE) ? number(core) : "-", result.has(Arm.VANILLA) ? number(minecraft) : "-",
                    result.has(Arm.CORE) && result.has(Arm.VANILLA) ? ratioShort(core, minecraft) : "-"));
        }
        return lines;
    }

    static List<String> apiLines(EfficiencyResult result) {
        List<String> lines = new ArrayList<>();
        lines.add("Per API (useful ops per ms, cost per op including the two timer reads inside each reader, ops that returned no data)");
        lines.add(String.format(Locale.ROOT, "%-26s %12s %12s %9s %11s %11s %8s %8s", "API", "Core ops/ms", "MC ops/ms", "Core/MC", "Core ns/op", "MC ns/op", "Core -", "MC -"));
        for (int i = 0; i < result.stages().size(); i++) {
            EfficiencyStage stage = result.stages().get(i);
            if (stage.isMix()) continue;
            StageStats core = result.stats(i, Arm.CORE);
            StageStats minecraft = result.stats(i, Arm.VANILLA);
            lines.add(String.format(Locale.ROOT, "%-26s %12s %12s %9s %11s %11s %8s %8s", stage.label(),
                    core == null ? "-" : number(core.opsPerMs()), minecraft == null ? "-" : number(minecraft.opsPerMs()),
                    core != null && minecraft != null ? ratioShort(core.opsPerMs(), minecraft.opsPerMs()) : "-",
                    core == null ? "-" : number(core.nanosPerOp()), minecraft == null ? "-" : number(minecraft.nanosPerOp()),
                    core == null ? "-" : Long.toString(core.wasted()), minecraft == null ? "-" : Long.toString(minecraft.wasted())));
        }
        return lines;
    }

    static List<String> notes(EfficiencyResult result) {
        List<String> lines = new ArrayList<>();
        lines.add("Notes");
        lines.add("- Each op is issued from a pre-planned list, so planning costs nothing inside the window. The clock is read once per group of ops (groups are sized so that the window is overshot by about 2 microseconds at most for cheap ops, and by one op for expensive ones).");
        lines.add(String.format(Locale.ROOT, "- Both readers time every call with the timer twice, which is also what the pack run does. One timer read costs about %d ns on this machine and is part of every number above; it is the same for both sides.", result.timerFloorNanos()));
        long over = 0L;
        long windows = 0L;
        for (StageStats[] row : result.stats()) for (StageStats cell : row) if (cell != null) {
            over += cell.meanOvershootNanos() * cell.windows();
            windows += cell.windows();
        }
        lines.add(String.format(Locale.ROOT, "- Mean window overshoot: %s (a single op cannot be interrupted, the rate is computed from the time really used, not from the nominal window).", BenchReport.duration(windows == 0L ? 0L : over / windows)));
        lines.add("- The two sides do the equivalent job but not byte for byte the same work: for example a Minecraft snapshot copies sections into arrays, a Core live read does not copy. See the Entry text in COMPLETION_NOTES.md for the pairing of every API.");
        lines.add("- Synthetic loop on the server thread. It shows how many calls fit into each ms of server thread time in this test, not how a modpack will perform.");
        return lines;
    }

    static List<Family> families(EfficiencyResult result) {
        List<Family> families = new ArrayList<>();
        for (EfficiencyStage stage : result.stages()) if (!stage.isMix() && !families.contains(stage.family())) families.add(stage.family());
        return families;
    }

    static double familyRate(EfficiencyResult result, Family family, Arm arm) {
        double sum = 0.0;
        int count = 0;
        for (int i = 0; i < result.stages().size(); i++) {
            EfficiencyStage stage = result.stages().get(i);
            if (stage.isMix() || stage.family() != family) continue;
            StageStats stats = result.stats(i, arm);
            if (stats == null) return 0.0;
            sum += stats.opsPerMs();
            count++;
        }
        return count == 0 ? 0.0 : sum / count;
    }

    private static String familyChat(EfficiencyResult result, Family family) {
        StringBuilder text = new StringBuilder(EfficiencyScope.name(family)).append(": ");
        double core = familyRate(result, family, Arm.CORE);
        double minecraft = familyRate(result, family, Arm.VANILLA);
        if (result.has(Arm.CORE)) text.append("Core ").append(number(core)).append(" ops/ms");
        if (result.has(Arm.CORE) && result.has(Arm.VANILLA)) text.append(", ");
        if (result.has(Arm.VANILLA)) text.append("Minecraft ").append(number(minecraft)).append(" ops/ms");
        if (result.has(Arm.CORE) && result.has(Arm.VANILLA)) text.append(" (").append(ratioShort(core, minecraft)).append(")");
        return text.toString();
    }

    private static int mixIndex(EfficiencyResult result) {
        for (int i = 0; i < result.stages().size(); i++) if (result.stages().get(i).isMix()) return i;
        return -1;
    }

    static String number(double value) {
        if (value >= 100.0) return String.format(Locale.ROOT, "%,.0f", value);
        if (value >= 10.0) return String.format(Locale.ROOT, "%,.1f", value);
        return String.format(Locale.ROOT, "%,.2f", value);
    }

    static String ratioShort(double first, double second) {
        if (second <= 0.0) return "n/a";
        return String.format(Locale.ROOT, "%.2fx", first / second);
    }

    static String ratio(double core, double minecraft) {
        if (minecraft <= 0.0) return "n/a";
        double r = core / minecraft;
        return String.format(Locale.ROOT, "%.2fx the useful ops of Minecraft in the same time (%s)", r, r >= 1.0 ? "Core does more" : "Minecraft does more");
    }
}
