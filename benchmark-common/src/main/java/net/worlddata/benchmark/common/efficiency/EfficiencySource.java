package net.worlddata.benchmark.common.efficiency;

import java.util.List;
import java.util.Locale;

public enum EfficiencySource {
    BOTH,
    CORE,
    MINECRAFT;

    public static final List<String> LITERALS = List.of("both", "core", "minecraft");

    public String text() {
        return name().toLowerCase(Locale.ROOT);
    }

    public boolean usesCore() {
        return this != MINECRAFT;
    }

    public boolean usesMinecraft() {
        return this != CORE;
    }

    public static EfficiencySource parse(String text) {
        if (text == null || text.isBlank()) return BOTH;
        return switch (text.trim().toLowerCase(Locale.ROOT)) {
            case "both", "compare", "auto" -> BOTH;
            case "core", "worlddata", "worlddata-core" -> CORE;
            case "minecraft", "vanilla", "mc" -> MINECRAFT;
            default -> throw new IllegalArgumentException("source must be both, core or minecraft, got '" + text + "'");
        };
    }
}
