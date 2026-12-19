package net.worlddata.benchmark.bridge;


public final class CoreHooks {

    public static final String CORE_MOD_ID = "worlddata_core";
    public static final String REQUIRED_MAJOR_MINOR = "2.0";

    private static final String IMPLEMENTATION = "net.worlddata.benchmark.coreintegration.CoreBridgeImpl";

    private static volatile CoreBridge bridge;
    private static volatile boolean resolved;

    private CoreHooks() {}

    public static CoreBridge bridge() {
        if (resolved) return bridge;
        synchronized (CoreHooks.class) {
            if (resolved) return bridge;
            try {
                Class<?> type = Class.forName(IMPLEMENTATION);
                bridge = (CoreBridge) type.getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | LinkageError | RuntimeException absent) {
                bridge = null;
            }
            resolved = true;
            return bridge;
        }
    }

    public static boolean compiledIn() {
        return bridge() != null;
    }

    public static boolean versionAccepted(String version) {
        return version != null && (version.equals(REQUIRED_MAJOR_MINOR) || version.startsWith(REQUIRED_MAJOR_MINOR + "."));
    }
}
