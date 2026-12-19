package net.worlddata.benchmark.common.apispeed;

import net.worlddata.benchmark.common.bench.BenchReport;
import net.worlddata.benchmark.common.pack.ReportNotes;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ApiSpeedReport {

    public static final String TITLE = "WorldData Core Test apis: speed of every WorldData Core API";
    static final int CHAT_ROWS = 24;
    private static final int SLOWEST = 8;
    private static final String ROW = "%-30s %14s %11s %9s %9s | %14s %11s %9s %9s | %10s";

    private ApiSpeedReport() {}

    public static List<String> fileLines(ApiSpeedResult result) {
        List<String> lines = new ArrayList<>();
        lines.add(TITLE);
        lines.add(ReportNotes.HARNESS);
        lines.add("Run: " + result.runId());
        lines.add("Dimension: " + result.dimension());
        lines.add("Selection: " + result.config().what() + ", source " + result.config().source().text()
                + (result.coreVersion().isEmpty() ? "" : ", WorldData Core " + result.coreVersion()));
        lines.add("Result: " + (result.complete() ? "complete" : "partial, " + result.stopReason()) + ", " + result.rows().size() + " of " + result.planned() + " APIs");
        lines.add("Time: " + BenchReport.duration(result.wallNanos()) + ", " + result.config().millisPerApi() + " ms of measured calls per API and source");
        lines.add("ns is the mean time of one call. p50 and p99 are taken over small batches, so for very fast calls they are batch averages.");
        lines.add("The Minecraft column is a plain loop a mod would write without the Core. '-' means this test has no Minecraft equivalent.");
        lines.add("Core/MC is how many times more calls per second the Core made.");
        lines.addAll(result.notes());
        String group = null;
        for (ApiRow row : result.rows()) {
            if (!row.group().equals(group)) {
                group = row.group();
                lines.add("");
                lines.add("[" + group + "]");
                lines.add(String.format(Locale.ROOT, ROW, "api", "Core ops/s", "ns", "p50", "p99", "MC ops/s", "ns", "p50", "p99", "Core/MC"));
            }
            lines.add(tableRow(row));
        }
        List<String> background = background(result);
        if (!background.isEmpty()) {
            lines.add("");
            lines.add("Background searches: ns and Core/MC above count only server thread time. The answer arrives later.");
            lines.addAll(background);
        }
        List<String> failed = failures(result);
        if (!failed.isEmpty()) {
            lines.add("");
            lines.add("Failed calls");
            lines.addAll(failed);
        }
        return lines;
    }

    private static String tableRow(ApiRow row) {
        String[] core = cells(row.core());
        String[] mc = cells(row.minecraft());
        String ratio = row.comparable() ? String.format(Locale.ROOT, "x%.2f", row.coreSpeedRatio()) : "-";
        return String.format(Locale.ROOT, ROW, row.name(), core[0], core[1], core[2], core[3], mc[0], mc[1], mc[2], mc[3], ratio);
    }

    private static String[] cells(ApiSide side) {
        if (side == null) return new String[]{"-", "-", "-", "-"};
        if (!side.ok()) return new String[]{"failed", "-", "-", "-"};
        return new String[]{side.background() ? "-" : String.format(Locale.ROOT, "%,.0f", side.opsPerSecond()), nanos(side.nanosPerCall()),
                nanos(side.p50Nanos()), nanos(side.p99Nanos())};
    }

    private static List<String> background(ApiSpeedResult result) {
        List<String> found = new ArrayList<>();
        for (ApiRow row : result.rows()) {
            ApiSide side = row.core();
            if (side != null && side.ok() && side.background()) {
                found.add(row.name() + ": " + side.calls() + " searches, answer after " + millis(side.finishNanos()) + " ms on average, "
                        + millis(side.finishMaxNanos()) + " ms at most, last answer " + side.outcome());
            }
        }
        return found;
    }

    private static String millis(long nanos) {
        return String.format(Locale.ROOT, "%.1f", nanos / 1_000_000.0);
    }

    static String nanos(double value) {
        return value < 1000.0 ? String.format(Locale.ROOT, "%.1f", value) : String.format(Locale.ROOT, "%,.0f", value);
    }

    private static List<String> failures(ApiSpeedResult result) {
        List<String> failed = new ArrayList<>();
        for (ApiRow row : result.rows()) {
            if (row.core() != null && !row.core().ok()) failed.add(row.name() + " (Core): " + reason(row.core()));
            if (row.minecraft() != null && !row.minecraft().ok()) failed.add(row.name() + " (Minecraft): " + reason(row.minecraft()));
        }
        return failed;
    }

    private static String reason(ApiSide side) {
        return side.error() == null ? "no call completed" : side.error();
    }

    public static List<String> chatLines(ApiSpeedResult result) {
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "API speed test %s: %d of %d APIs, %d failed, %s",
                result.complete() ? "complete" : "stopped", result.rows().size(), result.planned(), result.failures(),
                BenchReport.duration(result.wallNanos())));
        if (result.rows().size() <= CHAT_ROWS) {
            for (ApiRow row : result.rows()) lines.add(chatRow(row));
        } else {
            Map<String, int[]> groups = new LinkedHashMap<>();
            for (ApiRow row : result.rows()) {
                int[] counts = groups.computeIfAbsent(row.group(), key -> new int[3]);
                counts[0]++;
                if (row.comparable()) counts[1]++;
                if (row.comparable() && row.coreSpeedRatio() > 1.0) counts[2]++;
            }
            groups.forEach((group, counts) -> lines.add(group + ": " + counts[0] + " APIs"
                    + (counts[1] == 0 ? "" : ", Core faster in " + counts[2] + " of " + counts[1] + " compared")));
            lines.add("Slowest Core calls:");
            result.rows().stream()
                    .filter(row -> row.core() != null && row.core().ok() && !row.core().background())
                    .sorted(Comparator.comparingDouble((ApiRow row) -> row.core().nanosPerCall()).reversed())
                    .limit(SLOWEST)
                    .forEach(row -> lines.add(chatRow(row)));
        }
        return lines;
    }

    private static String chatRow(ApiRow row) {
        StringBuilder text = new StringBuilder(row.name()).append(':');
        if (row.core() != null) text.append(" Core ").append(shortText(row.core()));
        if (row.minecraft() != null) text.append(row.core() == null ? " Minecraft " : " | Minecraft ").append(shortText(row.minecraft()));
        if (row.comparable()) text.append(String.format(Locale.ROOT, " (x%.2f)", row.coreSpeedRatio()));
        return text.toString();
    }

    private static String shortText(ApiSide side) {
        if (!side.ok()) return "failed: " + reason(side);
        if (side.background()) return "starts in " + nanos(side.nanosPerCall()) + " ns, answer after " + millis(side.finishNanos()) + " ms";
        return BenchReport.rate(side.opsPerSecond()) + " (" + nanos(side.nanosPerCall()) + " ns)";
    }
}
