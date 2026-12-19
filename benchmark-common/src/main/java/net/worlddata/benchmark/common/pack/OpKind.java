package net.worlddata.benchmark.common.pack;

public enum OpKind {
    POINT(20),
    BLOCKS(16),
    FILTER(14),
    MATCHER(6),
    LOOKUP(14),
    META(8),
    HEIGHTS(6),
    LIGHT(4),
    SNAPSHOT(4),
    NEIGHBORHOOD(8);

    private final int share;

    OpKind(int share) {
        this.share = share;
    }

    public int share() {
        return share;
    }
}
