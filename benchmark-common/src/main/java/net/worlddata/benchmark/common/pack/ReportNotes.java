package net.worlddata.benchmark.common.pack;

public final class ReportNotes {

    public static final String HARNESS = "Results from WorldData Core Test, a dedicated benchmark mod running a synthetic workload. They show how fast the calls run in this test, not how a modpack will perform.";
    public static final String PACK_DETAIL = "Everything else is in the files next to this report: report.json (batches, thrash lanes, edit bursts, allocation), latency.csv (min / p95 / mean / max per call), report.csv and curve.csv.";
    public static final String LIVE_MODEL = "WorldData Core 2.0 reads the live Minecraft chunk on the owning thread, so every read shows the current world. The Minecraft arm uses the same coordinates, the same seed and the same op order.";

    private ReportNotes() {}
}
