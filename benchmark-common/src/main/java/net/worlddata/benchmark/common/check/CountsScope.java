package net.worlddata.benchmark.common.check;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public record CountsScope(Kind kind, int radius) {

    public enum Kind {
        CHUNK,
        SECTION,
        AREA
    }

    public static final int AREA_MAX_RADIUS = 3;

    public CountsScope {
        if (kind == null) throw new IllegalArgumentException("kind must be set");
        if (kind == Kind.AREA && (radius < 1 || radius > AREA_MAX_RADIUS)) throw new IllegalArgumentException("area radius must be 1 to " + AREA_MAX_RADIUS);
        if (kind != Kind.AREA) radius = 0;
    }

    public static CountsScope chunk() {
        return new CountsScope(Kind.CHUNK, 0);
    }

    public static CountsScope section() {
        return new CountsScope(Kind.SECTION, 0);
    }

    public static CountsScope area(int radius) {
        return new CountsScope(Kind.AREA, radius);
    }

    public static List<String> names() {
        List<String> names = new ArrayList<>(List.of("chunk", "section", "area"));
        for (int r = 2; r <= AREA_MAX_RADIUS; r++) names.add("area" + r);
        return names;
    }

    public static CountsScope parse(String text) {
        if (text == null || text.isBlank()) return chunk();
        String wanted = text.trim().toLowerCase(Locale.ROOT);
        if (wanted.equals("chunk")) return chunk();
        if (wanted.equals("section")) return section();
        if (wanted.equals("area")) return area(1);
        if (wanted.startsWith("area")) {
            try {
                return area(Integer.parseInt(wanted.substring(4)));
            } catch (NumberFormatException invalid) {
                throw new IllegalArgumentException("scope must be one of: " + String.join(", ", names()) + ", got '" + text + "'");
            }
        }
        throw new IllegalArgumentException("scope must be one of: " + String.join(", ", names()) + ", got '" + text + "'");
    }

    public String text() {
        return switch (kind) {
            case CHUNK -> "chunk";
            case SECTION -> "section";
            case AREA -> radius == 1 ? "area" : "area" + radius;
        };
    }

    public boolean allSections() {
        return kind != Kind.SECTION;
    }

    public boolean heights() {
        return kind != Kind.SECTION;
    }

    public List<int[]> chunks(int centerX, int centerZ) {
        List<int[]> chunks = new ArrayList<>();
        int r = kind == Kind.AREA ? radius : 0;
        for (int dz = -r; dz <= r; dz++) for (int dx = -r; dx <= r; dx++) chunks.add(new int[] {centerX + dx, centerZ + dz});
        return chunks;
    }

    public int chunkCount() {
        int side = kind == Kind.AREA ? 2 * radius + 1 : 1;
        return side * side;
    }

    public String describe(int centerX, int centerZ, int sectionY) {
        return switch (kind) {
            case CHUNK -> "chunk (" + centerX + ", " + centerZ + ")";
            case SECTION -> "section " + sectionY + " of chunk (" + centerX + ", " + centerZ + ")";
            case AREA -> (2 * radius + 1) + " by " + (2 * radius + 1) + " chunks around chunk (" + centerX + ", " + centerZ + ")";
        };
    }
}
