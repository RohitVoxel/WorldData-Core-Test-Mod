package net.worlddata.benchmark.common.efficiency;

import net.worlddata.benchmark.common.pack.Family;
import net.worlddata.benchmark.common.pack.ReadAction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class EfficiencyScope {

    public enum Kind {
        ALL,
        MIX,
        FAMILY
    }

    public static final EfficiencyScope ALL = new EfficiencyScope(Kind.ALL, null);
    public static final EfficiencyScope MIX = new EfficiencyScope(Kind.MIX, null);

    private final Kind kind;
    private final Family family;

    private EfficiencyScope(Kind kind, Family family) {
        this.kind = kind;
        this.family = family;
    }

    public static EfficiencyScope of(Family family) {
        if (family == null || !hasActions(family)) throw new IllegalArgumentException("no operations in family " + family);
        return new EfficiencyScope(Kind.FAMILY, family);
    }

    public Kind kind() {
        return kind;
    }

    public Family family() {
        return family;
    }

    public boolean includesMix() {
        return kind != Kind.FAMILY;
    }

    public boolean includes(ReadAction action) {
        return switch (kind) {
            case ALL -> true;
            case MIX -> false;
            case FAMILY -> action.family() == family;
        };
    }

    public String text() {
        return switch (kind) {
            case ALL -> "all";
            case MIX -> "mix";
            case FAMILY -> name(family);
        };
    }

    public static String name(Family family) {
        return family == Family.CHUNK_ENTRY ? "chunk" : family.name().toLowerCase(Locale.ROOT);
    }

    public static boolean hasActions(Family family) {
        for (ReadAction action : ReadAction.values()) if (action.family() == family) return true;
        return false;
    }

    public static List<String> names() {
        List<String> names = new ArrayList<>();
        names.add("all");
        names.add("mix");
        for (Family family : Family.values()) if (hasActions(family)) names.add(name(family));
        return names;
    }

    public static EfficiencyScope parse(String text) {
        if (text == null || text.isBlank()) return ALL;
        String wanted = text.trim().toLowerCase(Locale.ROOT);
        if (wanted.equals("all")) return ALL;
        if (wanted.equals("mix") || wanted.equals("mixed")) return MIX;
        for (Family family : Family.values()) {
            if (hasActions(family) && name(family).equals(wanted)) return of(family);
        }
        throw new IllegalArgumentException("scope must be one of: " + String.join(", ", names()) + ", got '" + text + "'");
    }
}
