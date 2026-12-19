package net.worlddata.benchmark.common.check;

import net.worlddata.benchmark.common.pack.LatencyHistogram;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

public final class CountsRecorder {

    public static final String POSITION = "block id at position, Core chunk read against Minecraft";
    public static final String READ = "block id histogram, Core chunk read against Minecraft";
    public static final String COMPOSITION = "block id histogram, Core composition (palette tally) against Minecraft";
    public static final String SNAPSHOT = "block id histogram, Core snapshot against Minecraft";
    public static final String COUNT_BY_NAME = "block count by name, Core countBlocksByName against Minecraft";
    public static final String SCAN_BOX = "block count by name, Core scanBox against Minecraft";
    public static final String EMPTINESS = "section emptiness, Core against Minecraft";
    public static final String LIGHT = "light at position, Core against Minecraft";
    public static final String SECTION_VERSION = "Core section version moves when Minecraft blocks change";
    public static final String CHUNK_VERSION = "Core chunk version never goes backwards while the chunk stays loaded";
    public static final int FAILING_SAMPLES_KEPT = 10;

    private final ParityTally parity = new ParityTally();
    private final ChangeLedger ledger = new ChangeLedger();
    private final CoverageTally coverage = new CoverageTally();
    private final LatencyHistogram sampleNanos = new LatencyHistogram();
    private final List<String> failingSamples = new ArrayList<>();
    private int samples;
    private int samplesWithChange;
    private int samplesFailing;
    private long sectionsChanged;
    private long netBlocksChanged;
    private int maxSectionsChangedInSample;
    private long airOnlyDifferences;
    private long noticedByVerifiedRead;
    private long chunksCompared;
    private long mismatchedAtSampleStart;
    private int currentSectionsChanged;
    private long currentNetBlocks;

    public ParityTally parity() {
        return parity;
    }

    public ChangeLedger ledger() {
        return ledger;
    }

    public CoverageTally coverage() {
        return coverage;
    }

    public int samples() {
        return samples;
    }

    public int samplesWithChange() {
        return samplesWithChange;
    }

    public int samplesFailing() {
        return samplesFailing;
    }

    public long sectionsChanged() {
        return sectionsChanged;
    }

    public long netBlocksChanged() {
        return netBlocksChanged;
    }

    public long chunksCompared() {
        return chunksCompared;
    }

    public long noticedByVerifiedReads() {
        return noticedByVerifiedRead;
    }

    public void noticedByVerifiedRead() {
        noticedByVerifiedRead++;
    }

    public void positions(long compared, long mismatched, List<String> examples) {
        parity.add(POSITION, compared, mismatched);
        for (String example : examples) parity.note(POSITION, example);
    }

    public long airOnlyDifferences() {
        return airOnlyDifferences;
    }

    public List<String> failingSamples() {
        return List.copyOf(failingSamples);
    }

    public LatencyHistogram sampleNanos() {
        return sampleNanos;
    }

    public static String heightScanCategory(String kind) {
        return "height " + kind.toLowerCase(Locale.ROOT).replace('_', ' ') + ", Core against block scan";
    }

    public static String heightMapCategory(String kind) {
        return "height " + kind.toLowerCase(Locale.ROOT).replace('_', ' ') + ", Core against Minecraft heightmap";
    }

    public void markHeightMapSoft(String kind) {
        parity.markSoft(heightMapCategory(kind));
    }

    public void beginSample() {
        mismatchedAtSampleStart = parity.totalHardMismatched() + coverage.missingTotal() + coverage.ghostTotal() + ledger.chunkVersionRegressions();
        currentSectionsChanged = 0;
        currentNetBlocks = 0L;
    }

    public void endSample(long tick, long nanos) {
        samples++;
        sampleNanos.record(nanos);
        if (currentSectionsChanged > 0) {
            samplesWithChange++;
            sectionsChanged += currentSectionsChanged;
            netBlocksChanged += currentNetBlocks;
            maxSectionsChangedInSample = Math.max(maxSectionsChangedInSample, currentSectionsChanged);
        }
        long now = parity.totalHardMismatched() + coverage.missingTotal() + coverage.ghostTotal() + ledger.chunkVersionRegressions();
        if (now > mismatchedAtSampleStart) {
            samplesFailing++;
            if (failingSamples.size() < FAILING_SAMPLES_KEPT) {
                failingSamples.add("tick " + tick + ": " + (now - mismatchedAtSampleStart) + " new mismatch(es), " + currentSectionsChanged + " section(s) had changed since the previous sample");
            }
        }
    }

    public void chunkCompared() {
        chunksCompared++;
    }

    public void chunkCoverage(int chunkX, int chunkZ, boolean minecraftLoaded, boolean coreServes) {
        coverage.record(chunkX, chunkZ, minecraftLoaded, coreServes ? CoverageState.LIVE : CoverageState.UNAVAILABLE);
    }

    public void sectionChanged(long netBlocks) {
        currentSectionsChanged++;
        currentNetBlocks += netBlocks;
    }

    public void histogram(String category, String where, BlockHistogram minecraft, BlockHistogram core) {
        BlockHistogram.Diff diff = minecraft.diff(core);
        parity.compare(category, diff.equal(), () -> where + ": Minecraft " + diff.leftTotal() + " blocks, Core " + diff.rightTotal() + " blocks, " + diff.describe(5));
        if (!diff.equal() && minecraft.airMerged().diff(core.airMerged()).equal()) airOnlyDifferences++;
    }

    public void heightScan(String kind, boolean equal, Supplier<String> example) {
        parity.compare(heightScanCategory(kind), equal, example);
    }

    public void heightMap(String kind, boolean equal, Supplier<String> example) {
        parity.compare(heightMapCategory(kind), equal, example);
    }

    public void emptiness(boolean equal, Supplier<String> example) {
        parity.compare(EMPTINESS, equal, example);
    }

    public void light(boolean equal, Supplier<String> example) {
        parity.compare(LIGHT, equal, example);
    }

    public ChangeLedger.Verdict sectionVersion(long chunkKey, int slot, long contentHash, long version, Supplier<String> example) {
        ChangeLedger.Verdict verdict = ledger.observe(chunkKey, slot, contentHash, version);
        if (verdict != ChangeLedger.Verdict.FIRST) parity.compare(SECTION_VERSION, verdict != ChangeLedger.Verdict.CHANGED_NOT_MOVED, example);
        return verdict;
    }

    public void chunkVersion(long chunkKey, long version, Supplier<String> example) {
        boolean fine = ledger.observeChunkVersion(chunkKey, version);
        parity.compare(CHUNK_VERSION, fine, example);
    }

    public CheckReport report(String title, List<String> header, List<String> footer) {
        CheckReport report = new CheckReport(title);
        for (String line : header) report.info(line);
        if (samples == 0) report.warn("No sample could be taken, so nothing was compared");
        CheckReport parityReport = parity.report(title);
        for (CheckReport.Entry entry : parityReport.entries()) {
            if (entry.status() == CheckStatus.WARN && entry.text().endsWith("nothing was compared")) continue;
            report.add(entry.status(), entry.text());
        }
        coverageEntries(report);
        versionEntries(report);
        evidenceEntries(report);
        costEntries(report);
        if (noticedByVerifiedRead > 0L) {
            report.info(noticedByVerifiedRead + " section version move(s) happened only when a counting read verified the section, so no hook announced that block change");
        }
        if (airOnlyDifferences > 0L) {
            report.info(airOnlyDifferences + " histogram difference(s) disappear when air, cave air and void air are counted as one block, so only the air variant differs");
        }
        for (String line : footer) report.info(line);
        return report;
    }

    private void coverageEntries(CheckReport report) {
        if (coverage.total() == 0L) return;
        report.info("Chunks looked at: " + coverage.line());
        if (coverage.missingTotal() > 0L) {
            report.fail(coverage.missingTotal() + " time(s) a chunk was held by Minecraft but not served by Core: " + CoverageTally.listed(coverage.missing(), coverage.missingTotal()));
        } else {
            report.pass("Core served every chunk Minecraft held");
        }
        if (coverage.ghostTotal() > 0L) {
            report.fail(coverage.ghostTotal() + " time(s) Core served a chunk Minecraft no longer held: " + CoverageTally.listed(coverage.ghost(), coverage.ghostTotal()));
        } else {
            report.pass("Core served no chunk that Minecraft had dropped");
        }
    }

    private void versionEntries(CheckReport report) {
        if (ledger.chunkVersionRegressions() > 0L) report.fail("Core chunk version went backwards " + ledger.chunkVersionRegressions() + " time(s)");
        if (ledger.movedWithoutChange() > 0L) {
            report.info(ledger.movedWithoutChange() + " section version move(s) without a block change in the compared state (light, block entities or a change that was undone between two samples)");
        }
    }

    private void evidenceEntries(CheckReport report) {
        if (samples < 2) return;
        if (samplesWithChange == 0) {
            report.warn("Minecraft did not change a single block in the compared area between samples, so this run says little about rapid change. Use the churn option or stand where blocks change");
        } else {
            report.info(String.format(Locale.ROOT, "Rapid change seen: %d of %d samples saw changed sections, %d section changes in total (at most %d in one sample), at least %d blocks changed id",
                    samplesWithChange, samples, sectionsChanged, maxSectionsChangedInSample, netBlocksChanged));
        }
        if (samplesFailing > 0) {
            report.fail(samplesFailing + " of " + samples + " samples had at least one mismatch");
            for (String line : failingSamples) report.fail("Failing sample, " + line);
        } else {
            report.pass("All " + samples + " samples were clean");
        }
    }

    private void costEntries(CheckReport report) {
        if (samples == 0) return;
        report.info(String.format(Locale.ROOT, "Check cost per sample: mean %.2f ms, p99 %.2f ms, max %.2f ms, %,d chunk comparisons",
                sampleNanos.mean() / 1_000_000.0, sampleNanos.percentile(0.99) / 1_000_000.0, sampleNanos.max() / 1_000_000.0, chunksCompared));
    }
}
