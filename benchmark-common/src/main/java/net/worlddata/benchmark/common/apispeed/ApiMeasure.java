package net.worlddata.benchmark.common.apispeed;

import net.worlddata.benchmark.common.bench.BenchStats;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

final class ApiMeasure {

    static final long BATCH_TARGET_NANOS = 20_000L;
    static final int BATCH_MAX = 1024;
    static final int SAMPLES = 4096;
    static final int WARMUP_CALLS = 64;
    static final long MAX_CALLS = 5_000_000L;
    static final int BACKGROUND_MIN_CALLS = 3;
    static final int BACKGROUND_MAX_CALLS = 20;
    static final long BACKGROUND_SLOW_NANOS = 5_000_000_000L;
    static final long BACKGROUND_TIMEOUT_NANOS = 15_000_000_000L;

    private static volatile long sink;

    private final ApiCall call;
    private final long targetNanos;
    private final int[] samples = new int[SAMPLES];
    private int taken;
    private int stride = 1;
    private int skipped;
    private int batch = 1;
    private int index;
    private int warmupCalls;
    private long warmupNanos;
    private long calls;
    private long nanos;
    private long digest;
    private String error;
    private CompletableFuture<?> pending;
    private AtomicLong finishedAt;
    private long firstSubmit = -1L;
    private long submittedAt;
    private long submitNanos;
    private long finishTotal;
    private long finishMax;
    private boolean answered;
    private String outcome = "";

    ApiMeasure(ApiCall call, long targetNanos) {
        this.call = call;
        this.targetNanos = targetNanos;
        if (call == null) error = "no call registered";
    }

    boolean slice(long deadline, LongSupplier clock) {
        if (done()) return false;
        try {
            if (call instanceof AsyncCall background) return waitFor(background, clock);
            do {
                if (warmingUp()) {
                    long before = clock.getAsLong();
                    digest += call.run(index++);
                    warmupNanos += clock.getAsLong() - before;
                    warmupCalls++;
                } else {
                    measureBatch(clock);
                }
            } while (!done() && clock.getAsLong() < deadline);
        } catch (RuntimeException | LinkageError | StackOverflowError failure) {
            String message = failure.getMessage();
            error = failure.getClass().getSimpleName() + (message == null ? "" : ": " + message);
            cancel();
        }
        sink = digest;
        return false;
    }

    private boolean waitFor(AsyncCall background, LongSupplier clock) {
        if (pending == null) {
            long before = clock.getAsLong();
            CompletableFuture<?> started = background.starter().apply(index++);
            submitNanos = Math.max(1L, clock.getAsLong() - before);
            submittedAt = before;
            if (firstSubmit < 0L) firstSubmit = before;
            AtomicLong stamp = new AtomicLong(-1L);
            started.whenComplete((result, failure) -> stamp.set(clock.getAsLong()));
            pending = started;
            finishedAt = stamp;
        }
        long finished = finishedAt.get();
        if (!pending.isDone() || finished < 0L) {
            if (clock.getAsLong() - submittedAt < BACKGROUND_TIMEOUT_NANOS) return true;
            cancel();
            error = "no answer after " + BACKGROUND_TIMEOUT_NANOS / 1_000_000_000L + " s";
            return false;
        }
        outcome = background.outcome().apply(pending.join());
        pending = null;
        calls++;
        nanos += submitNanos;
        sample(submitNanos);
        long took = Math.max(0L, finished - submittedAt);
        finishTotal += took;
        finishMax = Math.max(finishMax, took);
        long elapsed = clock.getAsLong() - firstSubmit;
        answered = calls >= BACKGROUND_MAX_CALLS || calls >= BACKGROUND_MIN_CALLS && elapsed >= targetNanos || elapsed >= BACKGROUND_SLOW_NANOS;
        return !answered;
    }

    void cancel() {
        if (pending != null) pending.cancel(true);
        pending = null;
    }

    private boolean warmingUp() {
        return warmupCalls < WARMUP_CALLS && warmupNanos < targetNanos / 5;
    }

    private void measureBatch(LongSupplier clock) {
        int size = batch;
        long before = clock.getAsLong();
        for (int i = 0; i < size; i++) digest += call.run(index++);
        long elapsed = Math.max(0L, clock.getAsLong() - before);
        calls += size;
        nanos += elapsed;
        sample(elapsed / size);
        if (elapsed < BATCH_TARGET_NANOS && batch < BATCH_MAX) batch *= 2;
    }

    private void sample(long value) {
        if (++skipped < stride) return;
        skipped = 0;
        if (taken == SAMPLES) {
            for (int i = 0; i < SAMPLES / 2; i++) samples[i] = samples[i * 2];
            taken = SAMPLES / 2;
            stride *= 2;
        }
        samples[taken++] = (int) Math.min(Integer.MAX_VALUE, value);
    }

    boolean done() {
        if (error != null) return true;
        if (call instanceof AsyncCall) return answered;
        return nanos >= targetNanos || calls >= MAX_CALLS;
    }

    ApiSide result() {
        if (error != null) return ApiSide.failed(error);
        int[] sorted = Arrays.copyOf(samples, taken);
        Arrays.sort(sorted);
        boolean background = call instanceof AsyncCall;
        return new ApiSide(calls, nanos, BenchStats.percentile(sorted, taken, 0.50), BenchStats.percentile(sorted, taken, 0.99), null,
                background, background && calls > 0L ? finishTotal / calls : 0L, finishMax, outcome);
    }
}
