package net.worlddata.benchmark.common.apispeed;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class ApiCatalog {

    public record Item(String group, String name) {}

    public static final String ALL = "all";

    private static final List<Item> ITEMS = build();

    private ApiCatalog() {}

    private static List<Item> build() {
        List<Item> items = new ArrayList<>();
        add(items, "air", "isAirAt", "isNonAirAt", "hasAirBlock", "countAirBlocks", "findAirBlocks", "visitAirBlocks",
                "countAirBox", "scanAirBox", "spatialHasAirBlock", "spatialCountAirBlocks", "spatialFindAirBlocks", "spatialVisitAirBlocks");
        add(items, "light", "lightPackedAt", "skyLightAt", "blockLightAt", "lightPackedAtByDimension", "batchPacked", "readBox");
        add(items, "matchers", "ofProperty", "ofPropertyAtLeast", "matchesAtWaterlogged", "countWaterlogged", "countPowered", "countMatureCrops");
        add(items, "blocks", "stateIdOfProperties", "propertiesOf", "filterOfStateIds", "collectNeighborBlockEntities");
        add(items, "chunk", "biome", "raw", "blockIndex", "occupancy", "scanBox");
        add(items, "versions", "sectionVersion", "hasChunkChangedSince", "hasSectionChanged", "hasBoxChangedSince", "levelUnloadEpoch",
                "invalidateSection", "invalidateChunk");
        add(items, "spatial", "summarizeBox", "summarizeSphere", "visitBox", "visitSphere", "visitColumn", "scanSphereNearestFirst",
                "findBorderTransitions", "composition", "tallyMaterials", "diffSnapshot", "diffPalette", "findNextMatching",
                "resumableCursor", "advanceCursor", "scanShape", "captureRegionPalette", "visitBoxShell", "peekingSummarizeBox");
        add(items, "search", "floodFill", "floodFillVein", "findFluidDrainOrder", "scanConnectedStructure", "matchTemplate",
                "matchPatternRotated", "weightedAuraScore", "checkSymmetry", "validateCuboid", "auditRegionImmovables",
                "findSpawnCandidates", "checkLineOfSightBatch");
        add(items, "rays", "raycast", "raycastPiercing");
        add(items, "maps", "chunkSurface", "chunkSlice", "sliceStates", "heightGrid", "sampleLine", "visitExposedFaces",
                "downsample", "downsampleHeights");
        add(items, "acoustics", "probeRoom", "traceOcclusion");
        add(items, "environment", "surroundings", "precipitationSurfaceGrid", "caveCheck", "measureEnclosure", "skyExposure", "isIndoors");
        add(items, "world", "biomeIdAt", "biomeAt", "readQuarts", "fluidAt", "waterColumn", "fluidCounts", "worldSnapshot");
        add(items, "terrain", "classifyZone", "analyzeFootprint", "findFlatSite", "checkBoxClearance", "findSurface", "findSafeSpot");
        add(items, "network", "tracePipeTopology", "shortestPipePath");
        add(items, "structures", "findLoadedInRadius");
        add(items, "blockentities", "findInBox", "countInChunk", "countByTypeInBox");
        add(items, "async", "snapshotAsync", "regionSnapshotAsync");
        add(items, "physics", "collectBoxColliders", "sampleBuoyancy", "findGroundSupport", "traceBlastRays");
        add(items, "navigation", "classifyNode", "classifyNodeMask", "fillPathGrid", "canStepBetween");
        add(items, "machines", "neighborVersionStamp", "changedSectionMask", "findWorkTargetsIdle", "findWorkTargetsChanged",
                "findWorkstationsInRadius", "solarExposure", "measurePool");
        add(items, "locate", "locateBiomeAsync", "locateStructureAsync");
        add(items, "region", "regionRaycast", "regionTallyMaterials", "regionComposition", "regionFindNextMatching", "regionScanShape",
                "regionFloodFill", "regionValidateCuboid", "regionLineOfSight", "regionChunkSurface", "regionHeightGrid",
                "regionProbeRoom", "regionSurroundings", "regionFindSurface", "regionFluidAt", "regionColliders", "regionBuoyancy",
                "regionGroundSupport", "regionBlastRays", "regionClassifyNode", "regionPathGrid", "regionCanStep", "regionSolarExposure",
                "regionMeasurePool");
        return List.copyOf(items);
    }

    private static void add(List<Item> items, String group, String... names) {
        for (String name : names) items.add(new Item(group, name));
    }

    public static List<Item> items() {
        return ITEMS;
    }

    public static List<String> groups() {
        Set<String> groups = new LinkedHashSet<>();
        for (Item item : ITEMS) groups.add(item.group());
        return List.copyOf(groups);
    }

    public static List<String> suggestions() {
        List<String> words = new ArrayList<>();
        words.add(ALL);
        words.addAll(groups());
        for (Item item : ITEMS) words.add(item.name());
        return words;
    }

    public static List<Item> select(String what) {
        String wanted = what == null || what.isBlank() ? ALL : what.trim();
        if (wanted.equalsIgnoreCase(ALL)) return ITEMS;
        List<Item> found = new ArrayList<>();
        for (Item item : ITEMS) if (item.name().equalsIgnoreCase(wanted)) found.add(item);
        if (found.isEmpty()) for (Item item : ITEMS) if (item.group().equalsIgnoreCase(wanted)) found.add(item);
        if (found.isEmpty()) {
            throw new IllegalArgumentException("Unknown API or group '" + wanted + "'. Use all, one of " + String.join(", ", groups()) + ", or an API name (press Tab)");
        }
        return found;
    }
}
