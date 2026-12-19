package net.worlddata.benchmark.common.apispeed;

public record ApiSide(long calls, long nanos, long p50Nanos, long p99Nanos, String error, boolean background,
                      long finishNanos, long finishMaxNanos, String outcome) {

    public static ApiSide failed(String error) {
        return new ApiSide(0L, 0L, 0L, 0L, error, false, 0L, 0L, "");
    }

    public boolean ok() {
        return error == null && calls > 0L && nanos > 0L;
    }

    public double nanosPerCall() {
        return calls == 0L ? 0.0 : (double) nanos / calls;
    }

    public double opsPerSecond() {
        return nanos == 0L ? 0.0 : calls * 1_000_000_000.0 / nanos;
    }
}
