package net.worlddata.benchmark.common.task;

import java.util.concurrent.atomic.AtomicReference;

public final class TickTasks {

    private static final AtomicReference<TickTask> ACTIVE = new AtomicReference<>();

    private TickTasks() {}

    public static TickTask active() {
        return ACTIVE.get();
    }

    public static boolean trySet(TickTask task) {
        if (task == null) throw new IllegalArgumentException("task must not be null");
        return ACTIVE.compareAndSet(null, task);
    }

    public static void clear(TickTask task) {
        ACTIVE.compareAndSet(task, null);
    }

    public static void tickStart(long serverTick) {
        TickTask task = ACTIVE.get();
        if (task == null) return;
        task.onTickStart(serverTick);
        if (task.isFinished()) clear(task);
    }

    public static void tickEnd(long serverTick) {
        TickTask task = ACTIVE.get();
        if (task == null) return;
        task.onTickEnd(serverTick);
        if (task.isFinished()) clear(task);
    }

    public static boolean stopActive() {
        TickTask task = ACTIVE.get();
        if (task == null) return false;
        task.stop();
        return true;
    }

    public static void abortActive() {
        TickTask task = ACTIVE.getAndSet(null);
        if (task != null) task.abort();
    }
}
