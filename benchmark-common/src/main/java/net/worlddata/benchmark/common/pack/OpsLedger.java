package net.worlddata.benchmark.common.pack;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public final class OpsLedger {

    private final long total;
    private final LongAdder issued = new LongAdder();
    private final AtomicLong completed = new AtomicLong();
    private final LongAdder[] byOutcome = new LongAdder[Outcome.values().length];
    private final LongAdder[] byPhase = new LongAdder[PackPhase.values().length];
    private final LongAdder[][] byFamilyOutcome = new LongAdder[Family.values().length][];
    private final LongAdder writes = new LongAdder();

    public OpsLedger(long total) {
        this.total = total;
        for (int i = 0; i < byOutcome.length; i++) byOutcome[i] = new LongAdder();
        for (int i = 0; i < byPhase.length; i++) byPhase[i] = new LongAdder();
        for (int i = 0; i < byFamilyOutcome.length; i++) {
            byFamilyOutcome[i] = new LongAdder[Outcome.values().length];
            for (int j = 0; j < byFamilyOutcome[i].length; j++) byFamilyOutcome[i][j] = new LongAdder();
        }
    }

    public long total() {
        return total;
    }

    public void issued() {
        issued.increment();
    }

    public void complete(Family family, Outcome outcome, PackPhase phase) {
        completed.incrementAndGet();
        byOutcome[outcome.ordinal()].increment();
        byPhase[phase.ordinal()].increment();
        byFamilyOutcome[family.ordinal()][outcome.ordinal()].increment();
    }

    public void writes(long count) {
        writes.add(count);
    }

    public long issuedCount() {
        return issued.sum();
    }

    public long completed() {
        return completed.get();
    }

    public boolean reachedTotal() {
        return completed.get() >= total;
    }

    public long outcome(Outcome outcome) {
        return byOutcome[outcome.ordinal()].sum();
    }

    public long phaseCompleted(PackPhase phase) {
        return byPhase[phase.ordinal()].sum();
    }

    public long familyCompleted(Family family) {
        long sum = 0L;
        for (LongAdder adder : byFamilyOutcome[family.ordinal()]) sum += adder.sum();
        return sum;
    }

    public long familyOutcome(Family family, Outcome outcome) {
        return byFamilyOutcome[family.ordinal()][outcome.ordinal()].sum();
    }

    public long writeCount() {
        return writes.sum();
    }

    public boolean balanced() {
        return issued.sum() == completed.get();
    }
}
