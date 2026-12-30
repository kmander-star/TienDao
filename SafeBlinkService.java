package com.tiendao;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Finds a safe blink destination without requesting or generating unloaded chunks.
 */
public final class SafeBlinkService {
    private static final int[] VERTICAL_OFFSETS = {0, 1, -1, 2, -2};
    private static final int[][] HORIZONTAL_OFFSETS = {
            {0, 0},
            {1, 0}, {-1, 0}, {0, 1}, {0, -1},
            {1, 1}, {1, -1}, {-1, 1}, {-1, -1},
            {2, 0}, {-2, 0}, {0, 2}, {0, -2}
    };

    private SafeBlinkService() {}

    public static Optional<Vec3> findSafeDestination(ServerPlayer player, Vec3 desiredPosition) {
        if (player == null || desiredPosition == null || !(player.level() instanceof ServerLevel level)) {
            return Optional.empty();
        }

        int baseX = BlockPos.containing(desiredPosition.x, desiredPosition.y, desiredPosition.z).getX();
        int baseY = BlockPos.containing(desiredPosition.x, desiredPosition.y, desiredPosition.z).getY();
        int baseZ = BlockPos.containing(desiredPosition.x, desiredPosition.y, desiredPosition.z).getZ();

        for (int vertical : VERTICAL_OFFSETS) {
            for (int[] horizontal : HORIZONTAL_OFFSETS) {
                double x = baseX + 0.5 + horizontal[0];
                double y = baseY + vertical;
                double z = baseZ + 0.5 + horizontal[1];
                Vec3 candidate = new Vec3(x, y, z);
                if (isSafe(level, player, candidate)) {
                    return Optional.of(candidate);
                }
            }
        }
        return Optional.empty();
    }

    private static boolean isSafe(ServerLevel level, ServerPlayer player, Vec3 feetPosition) {
        AABB destinationBox = player.getBoundingBox().move(
                feetPosition.x - player.getX(),
                feetPosition.y - player.getY(),
                feetPosition.z - player.getZ()
        );

        // Check every chunk touched by the player box before reading block states.
        int minChunkX = BlockPos.containing(destinationBox.minX, destinationBox.minY, destinationBox.minZ).getX() >> 4;
        int maxChunkX = BlockPos.containing(destinationBox.maxX, destinationBox.maxY, destinationBox.maxZ).getX() >> 4;
        int minChunkZ = BlockPos.containing(destinationBox.minX, destinationBox.minY, destinationBox.minZ).getZ() >> 4;
        int maxChunkZ = BlockPos.containing(destinationBox.maxX, destinationBox.maxY, destinationBox.maxZ).getZ() >> 4;

        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!level.getChunkSource().hasChunk(chunkX, chunkZ)) {
                    return false;
                }
            }
        }

        BlockPos feet = BlockPos.containing(feetPosition.x, feetPosition.y, feetPosition.z);
        BlockPos head = feet.above();
        BlockPos support = feet.below();

        if (feet.getY() < level.getMinBuildHeight()
                || head.getY() >= level.getMaxBuildHeight()
                || !level.hasChunkAt(feet)
                || !level.hasChunkAt(head)
                || !level.hasChunkAt(support)) {
            return false;
        }

        var feetState = level.getBlockState(feet);
        var headState = level.getBlockState(head);
        var supportState = level.getBlockState(support);

        if (!feetState.getFluidState().isEmpty() || !headState.getFluidState().isEmpty()) {
            return false;
        }
        if (isHazard(feetState) || isHazard(headState) || isHazard(supportState)) {
            return false;
        }
        if (!supportState.isFaceSturdy(level, support, Direction.UP)) {
            return false;
        }

        return level.noCollision(player, destinationBox);
    }

    private static boolean isHazard(net.minecraft.world.level.block.state.BlockState state) {
        return state.is(Blocks.CACTUS)
                || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.FIRE)
                || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.CAMPFIRE)
                || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.WITHER_ROSE)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.POWDER_SNOW)
                || state.is(Blocks.COBWEB);
    }
}
