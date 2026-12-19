package net.worlddata.benchmark.common.apispeed;

import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.IntFunction;

public record AsyncCall(IntFunction<? extends CompletableFuture<?>> starter, Function<Object, String> outcome) implements ApiCall {

    @Override
    public long run(int index) {
        throw new UnsupportedOperationException("background calls are measured by waiting for the answer");
    }
}
