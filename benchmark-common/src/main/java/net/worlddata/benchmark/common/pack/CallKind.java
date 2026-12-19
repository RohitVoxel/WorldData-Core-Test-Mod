package net.worlddata.benchmark.common.pack;

public enum CallKind {
    V_BLOCK_STATE("Level.getBlockState", Arm.VANILLA, Family.POINT),
    V_BLOCK_STATE_TAGS("Level.getBlockState + tags", Arm.VANILLA, Family.POINT),
    V_FLUID_STATE("Level.getBlockState().getFluidState", Arm.VANILLA, Family.POINT),
    V_BATCH_STATE("getBlockState x batch", Arm.VANILLA, Family.BLOCKS),
    V_NEIGHBOR_MASK("getBlockState x 6 neighbors + predicate", Arm.VANILLA, Family.BLOCKS),
    V_BLOCK_PROBE("getBlockState + fluid + brightness + biome + block entity", Arm.VANILLA, Family.BLOCKS),
    V_BLOCK_ENTITIES("Level.getBlockEntity x 6 neighbors", Arm.VANILLA, Family.BLOCKS),
    V_CHUNK_SCAN("chunk getBlockState scan", Arm.VANILLA, Family.FILTER),
    V_WINDOW_SCAN("window getBlockState scan", Arm.VANILLA, Family.FILTER),
    V_TAG_LOOKUP("BuiltInRegistries.BLOCK getTag", Arm.VANILLA, Family.MATCHER),
    V_BLOCK_LOOKUP("BuiltInRegistries.BLOCK get + Block.getId", Arm.VANILLA, Family.LOOKUP),
    V_BLOCK_STATES("Block.getStateDefinition states walk", Arm.VANILLA, Family.LOOKUP),
    V_TAG_SCAN("BuiltInRegistries.BLOCK tag scan", Arm.VANILLA, Family.LOOKUP),
    V_HAS_CHUNK("Level.hasChunk", Arm.VANILLA, Family.CHUNK_ENTRY),
    V_GET_CHUNK("ServerChunkCache.getChunkNow", Arm.VANILLA, Family.CHUNK_ENTRY),
    V_HEIGHT("ChunkAccess.getHeight", Arm.VANILLA, Family.HEIGHTS),
    V_COLUMN("ChunkAccess.getHeight x 2 + getBlockState", Arm.VANILLA, Family.HEIGHTS),
    V_GRID_SCAN("ChunkAccess.getHeight x 2 per sample point", Arm.VANILLA, Family.HEIGHTS),
    V_LIGHT("Level.getBrightness sky + block", Arm.VANILLA, Family.LIGHT),
    V_SNAPSHOT_COPY("chunk sections getBlockState copy", Arm.VANILLA, Family.SNAPSHOT),
    V_REGION_COPY("3 x 3 chunk sections getBlockState copy", Arm.VANILLA, Family.SNAPSHOT),
    V_SNAPSHOT_READ("getChunkNow + getBlockState", Arm.VANILLA, Family.SNAPSHOT),
    V_NEIGHBOR_STATE("getChunkNow + getBlockState across a border", Arm.VANILLA, Family.NEIGHBORHOOD),
    V_NEIGHBOR_HEIGHT("getChunkNow + getHeight across a border", Arm.VANILLA, Family.NEIGHBORHOOD),
    V_NEIGHBOR_LOADED("getChunkNow x 9", Arm.VANILLA, Family.NEIGHBORHOOD),
    V_REGION_RESCAN("region getBlockState rescan hash", Arm.VANILLA, Family.CHANGE),
    V_CHUNKS_RESCAN("chunks getBlockState rescan hash", Arm.VANILLA, Family.CHANGE),
    V_SET_BLOCK("Level.setBlock", Arm.VANILLA, Family.WRITE),
    C_CHUNK_QUERY("requests().chunk", Arm.CORE, Family.CHUNK_ENTRY),
    C_PEEK("requests().peek", Arm.CORE, Family.CHUNK_ENTRY),
    C_AVAILABILITY("requests().availability", Arm.CORE, Family.CHUNK_ENTRY),
    C_STATE_ID("stateIdAt", Arm.CORE, Family.POINT),
    C_IS_PRESENT("isPresent", Arm.CORE, Family.POINT),
    C_BLOCK_AT("blockAt", Arm.CORE, Family.POINT),
    C_MATERIAL_AT("materialAt", Arm.CORE, Family.POINT),
    C_WATER_AT("waterAt", Arm.CORE, Family.POINT),
    C_IS_SUBMERGED("isSubmerged", Arm.CORE, Family.POINT),
    C_LEVEL_STATE_ID("blocks().stateIdAt", Arm.CORE, Family.BLOCKS),
    C_BATCH_STATE_IDS("blocks().batchStateIds", Arm.CORE, Family.BLOCKS),
    C_NEIGHBOR_MASK("blocks().neighborMaskAt", Arm.CORE, Family.BLOCKS),
    C_PROBE_BLOCK("blocks().probeBlockAt", Arm.CORE, Family.BLOCKS),
    C_ADJACENT_BLOCK_ENTITIES("blocks().adjacentBlockEntities", Arm.CORE, Family.BLOCKS),
    C_MATCHES_AT("matchesAt(BlockMatcher)", Arm.CORE, Family.FILTER),
    C_HAS_BLOCK("hasBlock(BlockMatcher)", Arm.CORE, Family.FILTER),
    C_COUNT_BLOCKS("countBlocks(BlockMatcher)", Arm.CORE, Family.FILTER),
    C_FIND_BLOCKS("findBlocks(BlockMatcher)", Arm.CORE, Family.FILTER),
    C_VISIT_BLOCKS("visitBlocks(BlockMatcher)", Arm.CORE, Family.FILTER),
    C_MATCHER_OF_TAG("BlockMatcher.ofTag", Arm.CORE, Family.MATCHER),
    C_MATCHER_OF_BLOCK("BlockMatcher.ofBlock", Arm.CORE, Family.MATCHER),
    C_FIND_BY_TAG("findBlocksByTag", Arm.CORE, Family.LOOKUP),
    C_FIND_BY_NAME("findBlocksByName", Arm.CORE, Family.LOOKUP),
    C_FIND_BY_STATE_ID("findBlocksByStateId", Arm.CORE, Family.LOOKUP),
    C_COUNT_BY_TAG("countBlocksByTag", Arm.CORE, Family.LOOKUP),
    C_COUNT_BY_NAME("countBlocksByName", Arm.CORE, Family.LOOKUP),
    C_COUNT_BY_STATE_ID("countBlocksByStateId", Arm.CORE, Family.LOOKUP),
    C_HAS_BY_TAG("hasBlockByTag", Arm.CORE, Family.LOOKUP),
    C_HAS_BY_NAME("hasBlockByName", Arm.CORE, Family.LOOKUP),
    C_HAS_BY_STATE_ID("hasBlockByStateId", Arm.CORE, Family.LOOKUP),
    C_HAS_TAG_AT("hasTagAt", Arm.CORE, Family.LOOKUP),
    C_STATE_ID_OF("blocks().stateIdOf", Arm.CORE, Family.LOOKUP),
    C_STATE_IDS_OF_BLOCK("blocks().stateIdsOfBlock", Arm.CORE, Family.LOOKUP),
    C_STATE_IDS_OF_TAG("blocks().stateIdsOfTag", Arm.CORE, Family.LOOKUP),
    C_BLOCK_ID_OF("blocks().blockIdOf", Arm.CORE, Family.LOOKUP),
    C_STATE_INFO("blocks().info", Arm.CORE, Family.LOOKUP),
    C_STATE_HAS_TAG("blocks().hasTag", Arm.CORE, Family.LOOKUP),
    C_HEIGHT_TOP_Y("heightmap().topY", Arm.CORE, Family.HEIGHTS),
    C_COLUMN_READ("column() top solid, top water and surface", Arm.CORE, Family.HEIGHTS),
    C_SAMPLE_GRID("spatial().sampleGrid", Arm.CORE, Family.HEIGHTS),
    C_LIGHT_READ("light().read", Arm.CORE, Family.LIGHT),
    C_SNAPSHOT_CHUNK("snapshot(level, chunkX, chunkZ)", Arm.CORE, Family.SNAPSHOT),
    C_SNAPSHOT_REGION("regionSnapshot(level, chunkX, chunkZ, radius)", Arm.CORE, Family.SNAPSHOT),
    C_SNAPSHOT_READ("snapshot(...).stateIdAt", Arm.CORE, Family.SNAPSHOT),
    C_NEIGHBORHOOD_STATE("neighborhood(...).stateIdAt", Arm.CORE, Family.NEIGHBORHOOD),
    C_NEIGHBORHOOD_TOP_Y("neighborhood(...).topY", Arm.CORE, Family.NEIGHBORHOOD),
    C_NEIGHBORHOOD_LOADED("neighborhood(...).loadedCount", Arm.CORE, Family.NEIGHBORHOOD),
    C_REGION_HASH("versions().regionHash", Arm.CORE, Family.CHANGE),
    C_CHUNK_VERSION("versions().chunkVersion", Arm.CORE, Family.CHANGE),
    C_COLLECT_CHANGED("versions().collectChangedInBox", Arm.CORE, Family.CHANGE);

    private final String label;
    private final Arm arm;
    private final Family family;

    CallKind(String label, Arm arm, Family family) {
        this.label = label;
        this.arm = arm;
        this.family = family;
    }

    public String label() {
        return label;
    }

    public Arm arm() {
        return arm;
    }

    public Family family() {
        return family;
    }

    public String csvId() {
        String rest = name().substring(2).toLowerCase(java.util.Locale.ROOT);
        return (arm == Arm.CORE ? "core_" : "minecraft_") + rest;
    }
}
