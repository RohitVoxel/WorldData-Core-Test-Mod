package net.worlddata.benchmark.common.apispeed;

import java.util.List;

public record ApiSpeedResult(ApiSpeedConfig config, String runId, String dimension, String coreVersion, List<ApiRow> rows,
                             int planned, boolean complete, String stopReason, long wallNanos, List<String> notes) {

    public long failures() {
        long failed = 0L;
        for (ApiRow row : rows) {
            if (row.core() != null && !row.core().ok()) failed++;
            if (row.minecraft() != null && !row.minecraft().ok()) failed++;
        }
        return failed;
    }
}
