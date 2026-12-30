package com.tiendao.world;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * Resolves Overworld World Spawn without silently falling back to (0, 0),
 * and keeps Nether/The End ecology distance separate from Overworld coordinates.
 */
public final class WorldSpawnTracker {
    public enum SpawnLookupStatus {
        FOUND,
        UNAVAILABLE_LEVEL,
        UNAVAILABLE_SERVER,
        UNAVAILABLE_WORLD_DATA
    }

    public enum DistanceBasis {
        OVERWORLD_SPAWN,
        DIMENSION_NON_COMPARABLE
    }

    public enum SpawnZone {
        NEAR_SPAWN,
        OUTER_REGION,
        DEEP_WILD,
        EXTREME_FAR,
        DIMENSION_SCALED,
        UNKNOWN
    }

    public record SpawnLookupResult(SpawnLookupStatus status, BlockPos spawnPos) {
        public Optional<BlockPos> pos() {
            return status == SpawnLookupStatus.FOUND ? Optional.ofNullable(spawnPos) : Optional.empty();
        }
    }

    public record EcologyDistanceResult(
            DistanceBasis basis,
            SpawnZone zone,
            Optional<Double> horizontalDistance
    ) {}

    public static final double NEAR_RADIUS = 400.0;
    public static final double OUTER_RADIUS = 1500.0;
    public static final double DEEP_RADIUS = 3500.0;

    private WorldSpawnTracker() {}

    public static SpawnLookupResult lookupOverworldSpawn(ServerLevel level) {
        if (level == null) {
            return new SpawnLookupResult(SpawnLookupStatus.UNAVAILABLE_LEVEL, null);
        }
        if (level.getServer() == null) {
            return new SpawnLookupResult(SpawnLookupStatus.UNAVAILABLE_SERVER, null);
        }
        ServerLevelData overworldData = level.getServer().getWorldData().overworldData();
        if (overworldData == null) {
            return new SpawnLookupResult(SpawnLookupStatus.UNAVAILABLE_WORLD_DATA, null);
        }
        BlockPos spawn = overworldData.getSpawnPos();
        if (spawn == null) {
            return new SpawnLookupResult(SpawnLookupStatus.UNAVAILABLE_WORLD_DATA, null);
        }
        return new SpawnLookupResult(SpawnLookupStatus.FOUND, spawn);
    }

    public static EcologyDistanceResult evaluateEcology(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return new EcologyDistanceResult(DistanceBasis.DIMENSION_NON_COMPARABLE, SpawnZone.UNKNOWN, Optional.empty());
        }
        ResourceKey<Level> dimension = level.dimension();
        if (!Level.OVERWORLD.equals(dimension)) {
            return new EcologyDistanceResult(
                    DistanceBasis.DIMENSION_NON_COMPARABLE,
                    SpawnZone.DIMENSION_SCALED,
                    Optional.empty()
            );
        }

        SpawnLookupResult lookup = lookupOverworldSpawn(level);
        Optional<BlockPos> spawnOpt = lookup.pos();
        if (spawnOpt.isEmpty()) {
            return new EcologyDistanceResult(DistanceBasis.OVERWORLD_SPAWN, SpawnZone.UNKNOWN, Optional.empty());
        }

        BlockPos spawn = spawnOpt.get();
        double dx = (double) pos.getX() - (double) spawn.getX();
        double dz = (double) pos.getZ() - (double) spawn.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);

        SpawnZone zone;
        if (distance < NEAR_RADIUS) {
            zone = SpawnZone.NEAR_SPAWN;
        } else if (distance < OUTER_RADIUS) {
            zone = SpawnZone.OUTER_REGION;
        } else if (distance < DEEP_RADIUS) {
            zone = SpawnZone.DEEP_WILD;
        } else {
            zone = SpawnZone.EXTREME_FAR;
        }
        return new EcologyDistanceResult(DistanceBasis.OVERWORLD_SPAWN, zone, Optional.of(distance));
    }
}
