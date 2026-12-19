package net.worlddata.benchmark.client;

import net.worlddata.benchmark.common.pack.PackLiveStatus;
import net.worlddata.benchmark.common.pack.PackReportBuilder;
import net.worlddata.benchmark.common.pack.PackSession;
import net.worlddata.benchmark.common.pack.PackSessionRegistry;

import java.util.ArrayList;
import java.util.List;

public final class PackDebugLines {

    public static final int FULL_ROWS = 6;
    public static final int COMPACT_ROWS = 3;

    private static final String AQUA = "§b";
    private static final String GRAY = "§7";
    private static final String WHITE = "§f";
    private static final String GREEN = "§a";
    private static final String RED = "§c";

    private PackDebugLines() {}

    public static List<String> build(int freeRows) {
        List<String> lines = new ArrayList<>();
        PackSession session = PackSessionRegistry.active();
        if (session == null) {
            lines.add(AQUA + "[ATM_PACK]" + GRAY + " idle - /worlddatatest run [ops]");
            lines.add("");
            return lines;
        }
        PackLiveStatus s = PackLiveStatus.from(session);
        lines.add(String.format("%s[ATM_PACK] %s%s %s%s %s%s", AQUA, WHITE, s.phase().label(), GRAY, s.arm().displayName(), WHITE, PackReportBuilder.minutes(s.elapsedMillis())));
        if (freeRows >= COMPACT_ROWS) {
            lines.add(String.format("%sops %s%d%s/%d (%.1f %%) mspt %s%.1f%s harness %s%.2f ms%s batch %s%d/%d%s edit bursts %s%d/%d", GRAY, WHITE, s.completed(), GRAY, s.total(), s.percentDone(), WHITE, s.tickMillis(), GRAY, WHITE, s.harnessMillis(), GRAY, WHITE, s.batch(), s.batchCount(), GRAY, WHITE, s.burstsDone(), s.burstsPlanned()));
            lines.add(String.format("%spass %s%d %sunloaded %s%d %sunavailable %s%d %sfail %s%d", GRAY, GREEN, s.pass(), GRAY, WHITE, s.unloaded(), GRAY, WHITE, s.unavailable(), GRAY, s.fail() > 0 ? RED : WHITE, s.fail()));
        }
        if (freeRows >= FULL_ROWS) {
            lines.add(String.format("%sp50 getBlockState %s%s %sstateIdAt %s%s %sblockAt %s%s", GRAY, WHITE, PackReportBuilder.nanos(s.p50VanillaNanos()), GRAY, WHITE,
                    PackReportBuilder.nanos(s.p50StateIdNanos()), GRAY, WHITE, PackReportBuilder.nanos(s.p50BlockNanos())));
            lines.add(String.format("%sworst mspt %s%.1f ms%s, ticks over 50 ms %s%d%s, ops/s %s%d%s", GRAY, s.worstTickMillis() > 50.0 ? RED : WHITE, s.worstTickMillis(), GRAY, s.spikeTicks() > 0 ? RED : WHITE, s.spikeTicks(), GRAY, WHITE, s.opsPerSecond(), s.opsPerSecondCap() > 0L ? "/" + s.opsPerSecondCap() : ""));
        }
        lines.add("");
        return lines;
    }
}
