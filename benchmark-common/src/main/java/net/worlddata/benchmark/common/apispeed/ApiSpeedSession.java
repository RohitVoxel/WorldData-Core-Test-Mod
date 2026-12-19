package net.worlddata.benchmark.common.apispeed;

import net.worlddata.benchmark.common.task.TickTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class ApiSpeedSession implements TickTask {

    private final ApiSpeedConfig config;
    private final String runId;
    private final String dimension;
    private final String coreVersion;
    private final List<ApiCatalog.Item> items;
    private final Map<String, ApiCall> core;
    private final Map<String, ApiCall> minecraft;
    private final LongSupplier clock;
    private final Consumer<ApiSpeedResult> sink;
    private final List<ApiRow> rows = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    private int item;
    private boolean minecraftTurn;
    private ApiMeasure measure;
    private ApiSide coreSide;
    private long startNanos = -1L;
    private boolean stopRequested;
    private boolean finished;

    public ApiSpeedSession(ApiSpeedConfig config, String runId, String dimension, String coreVersion, Map<String, ApiCall> core,
                           Map<String, ApiCall> minecraft, LongSupplier clock, Consumer<ApiSpeedResult> sink) {
        this.config = config;
        this.runId = runId;
        this.dimension = dimension;
        this.coreVersion = coreVersion;
        this.core = core == null ? Map.of() : core;
        this.minecraft = minecraft == null ? Map.of() : minecraft;
        this.clock = clock;
        this.sink = sink;
        List<ApiCatalog.Item> selected = new ArrayList<>(ApiCatalog.select(config.what()));
        if (!config.source().usesCore()) selected.removeIf(entry -> !this.minecraft.containsKey(entry.name()));
        if (selected.isEmpty()) throw new IllegalArgumentException("'" + config.what() + "' has no Minecraft equivalent in this test, use source core or both");
        this.items = List.copyOf(selected);
    }

    public void note(String line) {
        notes.add(line);
    }

    public int planned() {
        return items.size();
    }

    public long estimatedSeconds() {
        long sides = 0L;
        for (ApiCatalog.Item entry : items) {
            if (config.source().usesCore()) sides++;
            if (config.source().usesMinecraft() && minecraft.containsKey(entry.name())) sides++;
        }
        long ticksPerSide = Math.max(1L, (config.nanosPerApi() + ApiSpeedConfig.TICK_BUDGET_NANOS - 1) / ApiSpeedConfig.TICK_BUDGET_NANOS);
        return Math.max(1L, sides * ticksPerSide / 20L);
    }

    @Override
    public String name() {
        return "apis";
    }

    @Override
    public void onTickStart(long serverTick) {
        if (finished) return;
        if (startNanos < 0L) startNanos = clock.getAsLong();
        if (stopRequested) {
            finish(false, "stopped by command");
            return;
        }
        long deadline = clock.getAsLong() + ApiSpeedConfig.TICK_BUDGET_NANOS;
        boolean waiting;
        do {
            waiting = step(deadline);
        } while (!waiting && !finished && clock.getAsLong() < deadline);
    }

    private boolean step(long deadline) {
        if (item >= items.size()) {
            finish(true, "completed");
            return false;
        }
        String api = items.get(item).name();
        if (measure == null) {
            if (!minecraftTurn && !config.source().usesCore()) minecraftTurn = true;
            if (minecraftTurn && (!config.source().usesMinecraft() || !minecraft.containsKey(api))) {
                complete(null);
                return false;
            }
            measure = new ApiMeasure(minecraftTurn ? minecraft.get(api) : core.get(api), config.nanosPerApi());
        }
        boolean waiting = measure.slice(deadline, clock);
        if (!measure.done()) return waiting;
        ApiSide side = measure.result();
        measure = null;
        if (minecraftTurn) {
            complete(side);
        } else {
            coreSide = side;
            minecraftTurn = true;
        }
        return waiting;
    }

    private void complete(ApiSide minecraftSide) {
        ApiCatalog.Item entry = items.get(item);
        rows.add(new ApiRow(entry.group(), entry.name(), coreSide, minecraftSide));
        coreSide = null;
        minecraftTurn = false;
        item++;
        if (item >= items.size()) finish(true, "completed");
    }

    private void finish(boolean complete, String reason) {
        finished = true;
        cancelPending();
        long wall = startNanos < 0L ? 0L : clock.getAsLong() - startNanos;
        sink.accept(new ApiSpeedResult(config, runId, dimension, coreVersion, List.copyOf(rows), items.size(), complete, reason, wall, List.copyOf(notes)));
    }

    @Override
    public void onTickEnd(long serverTick) {
    }

    @Override
    public boolean isFinished() {
        return finished;
    }

    @Override
    public void stop() {
        stopRequested = true;
    }

    @Override
    public void abort() {
        finished = true;
        cancelPending();
    }

    private void cancelPending() {
        if (measure != null) measure.cancel();
        measure = null;
    }

    @Override
    public String statusLine() {
        String current = item < items.size() ? items.get(item).name() : "writing the report";
        return String.format(Locale.ROOT, "API speed test: %d of %d done, now %s", rows.size(), items.size(), current);
    }
}
