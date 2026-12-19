package net.worlddata.benchmark.common.pack;

public final class LookupSet {

    public static final String[] BLOCKS = {
            "minecraft:stone",
            "minecraft:dirt",
            "minecraft:deepslate",
            "minecraft:oak_log",
            "minecraft:grass_block",
            "minecraft:netherrack",
            "minecraft:end_stone",
            "minecraft:sand"
    };

    public static final String[] TAGS = {
            "minecraft:leaves",
            "minecraft:logs",
            "minecraft:base_stone_overworld",
            "minecraft:sand",
            "minecraft:dirt",
            "minecraft:planks"
    };

    public static final String[] STATE_TAGS = {"LEAVES", "LOG", "PLANKS", "SAND", "DIRT", "ICE"};

    public static final String[] STATE_TAG_IDS = {
            "minecraft:leaves",
            "minecraft:logs",
            "minecraft:planks",
            "minecraft:sand",
            "minecraft:dirt",
            "minecraft:ice"
    };

    public static final String[] MATCHERS = {"SOLID", "AIR", "FOLIAGE", "LOGS", "WATER", "tag minecraft:leaves", "block minecraft:stone", "FLUID"};

    public static final String[] HEIGHT_KINDS = {"WORLD_SURFACE", "OCEAN_FLOOR", "MOTION_BLOCKING", "MOTION_BLOCKING_NO_LEAVES"};
    public static final int GRID_CELL_SIZE = 16;
    public static final int GRID_CELLS = 3;
    public static final int REGION_RADIUS = 1;
    public static final int NEIGHBOR_SPAN = 8;
    public static final int BATCH_SIZE = 32;

    private LookupSet() {}

    public static int block(int extra) {
        return Math.floorMod(extra, BLOCKS.length);
    }

    public static int tag(int extra) {
        return Math.floorMod(extra >>> 3, TAGS.length);
    }

    public static int stateTag(int extra) {
        return Math.floorMod(extra >>> 5, STATE_TAGS.length);
    }

    public static int matcher(int extra) {
        return Math.floorMod(extra >>> 8, MATCHERS.length);
    }

    public static int heightKind(int extra) {
        return Math.floorMod(extra >>> 11, HEIGHT_KINDS.length);
    }

    public static int borderOffset(int extra, int shift) {
        return Math.floorMod(extra >>> shift, 3) - 1;
    }
}
