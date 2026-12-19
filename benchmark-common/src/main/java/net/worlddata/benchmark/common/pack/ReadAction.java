package net.worlddata.benchmark.common.pack;

public enum ReadAction {
    STATE_ID(Family.POINT, CallKind.C_STATE_ID, CallKind.V_BLOCK_STATE),
    IS_PRESENT(Family.POINT, CallKind.C_IS_PRESENT, CallKind.V_BLOCK_STATE),
    BLOCK_AT(Family.POINT, CallKind.C_BLOCK_AT, CallKind.V_BLOCK_STATE),
    MATERIAL_AT(Family.POINT, CallKind.C_MATERIAL_AT, CallKind.V_BLOCK_STATE_TAGS),
    WATER_AT(Family.POINT, CallKind.C_WATER_AT, CallKind.V_FLUID_STATE),
    IS_SUBMERGED(Family.POINT, CallKind.C_IS_SUBMERGED, CallKind.V_FLUID_STATE),
    LEVEL_STATE_ID(Family.BLOCKS, CallKind.C_LEVEL_STATE_ID, CallKind.V_BLOCK_STATE),
    BATCH_STATE_IDS(Family.BLOCKS, CallKind.C_BATCH_STATE_IDS, CallKind.V_BATCH_STATE),
    NEIGHBOR_MASK(Family.BLOCKS, CallKind.C_NEIGHBOR_MASK, CallKind.V_NEIGHBOR_MASK),
    PROBE_BLOCK(Family.BLOCKS, CallKind.C_PROBE_BLOCK, CallKind.V_BLOCK_PROBE),
    ADJACENT_BLOCK_ENTITIES(Family.BLOCKS, CallKind.C_ADJACENT_BLOCK_ENTITIES, CallKind.V_BLOCK_ENTITIES),
    MATCHES_AT(Family.FILTER, CallKind.C_MATCHES_AT, CallKind.V_BLOCK_STATE),
    HAS_BLOCK(Family.FILTER, CallKind.C_HAS_BLOCK, CallKind.V_CHUNK_SCAN),
    COUNT_BLOCKS(Family.FILTER, CallKind.C_COUNT_BLOCKS, CallKind.V_CHUNK_SCAN),
    FIND_BLOCKS(Family.FILTER, CallKind.C_FIND_BLOCKS, CallKind.V_CHUNK_SCAN),
    VISIT_BLOCKS(Family.FILTER, CallKind.C_VISIT_BLOCKS, CallKind.V_WINDOW_SCAN),
    MATCHER_OF_TAG(Family.MATCHER, CallKind.C_MATCHER_OF_TAG, CallKind.V_TAG_LOOKUP),
    MATCHER_OF_BLOCK(Family.MATCHER, CallKind.C_MATCHER_OF_BLOCK, CallKind.V_BLOCK_LOOKUP),
    FIND_BY_TAG(Family.LOOKUP, CallKind.C_FIND_BY_TAG, CallKind.V_CHUNK_SCAN),
    FIND_BY_NAME(Family.LOOKUP, CallKind.C_FIND_BY_NAME, CallKind.V_CHUNK_SCAN),
    FIND_BY_STATE_ID(Family.LOOKUP, CallKind.C_FIND_BY_STATE_ID, CallKind.V_CHUNK_SCAN),
    COUNT_BY_TAG(Family.LOOKUP, CallKind.C_COUNT_BY_TAG, CallKind.V_CHUNK_SCAN),
    COUNT_BY_NAME(Family.LOOKUP, CallKind.C_COUNT_BY_NAME, CallKind.V_CHUNK_SCAN),
    COUNT_BY_STATE_ID(Family.LOOKUP, CallKind.C_COUNT_BY_STATE_ID, CallKind.V_CHUNK_SCAN),
    HAS_BY_TAG(Family.LOOKUP, CallKind.C_HAS_BY_TAG, CallKind.V_CHUNK_SCAN),
    HAS_BY_NAME(Family.LOOKUP, CallKind.C_HAS_BY_NAME, CallKind.V_CHUNK_SCAN),
    HAS_BY_STATE_ID(Family.LOOKUP, CallKind.C_HAS_BY_STATE_ID, CallKind.V_CHUNK_SCAN),
    HAS_TAG_AT(Family.LOOKUP, CallKind.C_HAS_TAG_AT, CallKind.V_BLOCK_STATE_TAGS),
    STATE_ID_OF(Family.LOOKUP, CallKind.C_STATE_ID_OF, CallKind.V_BLOCK_LOOKUP),
    STATE_IDS_OF_BLOCK(Family.LOOKUP, CallKind.C_STATE_IDS_OF_BLOCK, CallKind.V_BLOCK_STATES),
    STATE_IDS_OF_TAG(Family.LOOKUP, CallKind.C_STATE_IDS_OF_TAG, CallKind.V_TAG_SCAN),
    BLOCK_ID_OF(Family.LOOKUP, CallKind.C_BLOCK_ID_OF, CallKind.V_BLOCK_LOOKUP),
    STATE_INFO(Family.LOOKUP, CallKind.C_STATE_INFO, CallKind.V_BLOCK_LOOKUP),
    STATE_HAS_TAG(Family.LOOKUP, CallKind.C_STATE_HAS_TAG, CallKind.V_BLOCK_STATE_TAGS),
    HEIGHT_TOP_Y(Family.HEIGHTS, CallKind.C_HEIGHT_TOP_Y, CallKind.V_HEIGHT),
    COLUMN_READ(Family.HEIGHTS, CallKind.C_COLUMN_READ, CallKind.V_COLUMN),
    SAMPLE_GRID(Family.HEIGHTS, CallKind.C_SAMPLE_GRID, CallKind.V_GRID_SCAN),
    LIGHT_READ(Family.LIGHT, CallKind.C_LIGHT_READ, CallKind.V_LIGHT),
    SNAPSHOT_CHUNK(Family.SNAPSHOT, CallKind.C_SNAPSHOT_CHUNK, CallKind.V_SNAPSHOT_COPY),
    SNAPSHOT_REGION(Family.SNAPSHOT, CallKind.C_SNAPSHOT_REGION, CallKind.V_REGION_COPY),
    SNAPSHOT_STATE_ID(Family.SNAPSHOT, CallKind.C_SNAPSHOT_READ, CallKind.V_SNAPSHOT_READ),
    NEIGHBORHOOD_STATE_ID(Family.NEIGHBORHOOD, CallKind.C_NEIGHBORHOOD_STATE, CallKind.V_NEIGHBOR_STATE),
    NEIGHBORHOOD_TOP_Y(Family.NEIGHBORHOOD, CallKind.C_NEIGHBORHOOD_TOP_Y, CallKind.V_NEIGHBOR_HEIGHT),
    NEIGHBORHOOD_LOADED(Family.NEIGHBORHOOD, CallKind.C_NEIGHBORHOOD_LOADED, CallKind.V_NEIGHBOR_LOADED),
    AVAILABILITY(Family.CHUNK_ENTRY, CallKind.C_AVAILABILITY, CallKind.V_HAS_CHUNK),
    PEEK(Family.CHUNK_ENTRY, CallKind.C_PEEK, CallKind.V_GET_CHUNK);

    private final Family family;
    private final CallKind core;
    private final CallKind vanilla;

    ReadAction(Family family, CallKind core, CallKind vanilla) {
        this.family = family;
        this.core = core;
        this.vanilla = vanilla;
    }

    public Family family() {
        return family;
    }

    public CallKind core() {
        return core;
    }

    public CallKind vanilla() {
        return vanilla;
    }

    public boolean registryOnly() {
        return switch (this) {
            case MATCHER_OF_TAG, MATCHER_OF_BLOCK, STATE_ID_OF, STATE_IDS_OF_BLOCK, STATE_IDS_OF_TAG, BLOCK_ID_OF, STATE_INFO, STATE_HAS_TAG -> true;
            default -> false;
        };
    }

    public boolean needsChunk() {
        return family != Family.CHUNK_ENTRY && !registryOnly();
    }

    public boolean baselineSampled() {
        return family != Family.CHUNK_ENTRY;
    }

    public boolean heavyBaseline() {
        return vanilla == CallKind.V_CHUNK_SCAN || vanilla == CallKind.V_TAG_SCAN || vanilla == CallKind.V_GRID_SCAN
                || vanilla == CallKind.V_SNAPSHOT_COPY || vanilla == CallKind.V_REGION_COPY;
    }
}
