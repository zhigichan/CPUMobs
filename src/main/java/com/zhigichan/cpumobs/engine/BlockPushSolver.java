package com.zhigichan.cpumobs.engine;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

public final class BlockPushSolver {
    private BlockPushSolver() {}

    public static boolean isEnabled() {
        return ModConfig.SERVER_SPEC.isLoaded() && ModConfig.ENABLE_BLOCK_PUSH_OUT.get();
    }

    public static void resolveBlockPush(LivingEntity entity) {
        if (!isEnabled()) return;

        WorldBlockCache.DimensionCache cache = WorldBlockCache.getDimension(entity.level().dimension());
        if (cache == null) return;

        AABB core = entity.getBoundingBox().deflate(0.15);
        int minX = (int) Math.floor(core.minX);
        int minY = (int) Math.floor(core.minY);
        int minZ = (int) Math.floor(core.minZ);
        int maxX = (int) Math.floor(core.maxX);
        int maxY = (int) Math.floor(core.maxY);
        int maxZ = (int) Math.floor(core.maxZ);

        boolean stuckInside = false;
        for (int y = minY; y <= maxY && !stuckInside; y++) {
            for (int x = minX; x <= maxX && !stuckInside; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (!isBlockFree(cache, x, y, z)) {
                        stuckInside = true;
                        break;
                    }
                }
            }
        }
        if (!stuckInside) {
            return;
        }

        double x = entity.getX();
        double z = entity.getZ();
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int eyeY = (int) Math.floor(entity.getEyeY());

        Vec3 delta = entity.getDeltaMovement();
        double fracX = x - bx;
        double fracZ = z - bz;
        double minDistance = Double.MAX_VALUE;
        int bestDirX = 0;
        int bestDirZ = 0;

        if (isBlockFree(cache, bx - 1, eyeY, bz) && fracX < minDistance) {
            minDistance = fracX;
            bestDirX = -1;
            bestDirZ = 0;
        }
        if (isBlockFree(cache, bx + 1, eyeY, bz) && (1.0 - fracX) < minDistance) {
            minDistance = 1.0 - fracX;
            bestDirX = 1;
            bestDirZ = 0;
        }
        if (isBlockFree(cache, bx, eyeY, bz - 1) && fracZ < minDistance) {
            minDistance = fracZ;
            bestDirX = 0;
            bestDirZ = -1;
        }
        if (isBlockFree(cache, bx, eyeY, bz + 1) && (1.0 - fracZ) < minDistance) {
            minDistance = 1.0 - fracZ;
            bestDirX = 0;
            bestDirZ = 1;
        }

        if (bestDirX != 0 || bestDirZ != 0) {
            double pushStrength = 0.16;
            entity.setDeltaMovement(
                    bestDirX != 0 ? bestDirX * pushStrength : delta.x,
                    delta.y,
                    bestDirZ != 0 ? bestDirZ * pushStrength : delta.z
            );
        }
    }

    private static boolean isBlockFree(WorldBlockCache.DimensionCache cache, int wx, int wy, int wz) {
        BlockState state = cache.getBlockState(wx, wy, wz);
        return state.isAir() || state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) != Shapes.block();
    }
}
