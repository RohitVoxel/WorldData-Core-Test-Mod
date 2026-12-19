package net.worlddata.benchmark.common.pack;

public enum Family {
    CHUNK_ENTRY("Chunk entry"),
    POINT("Point reads"),
    BLOCKS("Level block reads (batch, neighbor mask, probe)"),
    FILTER("Scans and matcher reads"),
    MATCHER("Matcher lookup"),
    LOOKUP("Block lookup by id, name and tag"),
    HEIGHTS("Heights, columns and grid sampling"),
    LIGHT("Light"),
    SNAPSHOT("Chunk and region snapshots"),
    NEIGHBORHOOD("3 x 3 neighborhood"),
    CHANGE("Change detection (version counters)"),
    WRITE("Vanilla writes");

    private final String label;

    Family(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
