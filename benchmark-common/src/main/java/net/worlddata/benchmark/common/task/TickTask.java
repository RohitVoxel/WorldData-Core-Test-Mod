package net.worlddata.benchmark.common.task;

public interface TickTask {

    String name();

    void onTickStart(long serverTick);

    void onTickEnd(long serverTick);

    boolean isFinished();

    void stop();

    void abort();

    String statusLine();
}
