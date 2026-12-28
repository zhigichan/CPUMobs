// BlockPushSolver.java
package com.zhigichan.cpumobs.engine;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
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

        double x = entity.getX();
        double z = entity.getZ();
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int footY = (int) Math.floor(entity.getY() + 0.15);
        int blocksTall = Math.max(1, (int) Math.ceil(entity.getBbHeight()));

        if (isColumnFree(cache, bx, footY, bz, blocksTall)) {
            return;
        }

        Vec3 delta = entity.getDeltaMovement();
        double vy = (0.0 < delta.y) ? 0.0 : delta.y;

        double fracX = x - bx;
        double fracZ = z - bz;
        double minDistance = Double.MAX_VALUE;
        int bestDirX = 0;
        int bestDirZ = 0;

        if (isColumnFree(cache, bx - 1, footY, bz, blocksTall) && fracX < minDistance) {
            minDistance = fracX;
            bestDirX = -1;
            bestDirZ = 0;
        }
        if (isColumnFree(cache, bx + 1, footY, bz, blocksTall) && (1.0 - fracX) < minDistance) {
            minDistance = 1.0 - fracX;
            bestDirX = 1;
            bestDirZ = 0;
        }
        if (isColumnFree(cache, bx, footY, bz - 1, blocksTall) && fracZ < minDistance) {
            minDistance = fracZ;
            bestDirX = 0;
            bestDirZ = -1;
        }
        if (isColumnFree(cache, bx, footY, bz + 1, blocksTall) && (1.0 - fracZ) < minDistance) {
            minDistance = 1.0 - fracZ;
            bestDirX = 0;
            bestDirZ = 1;
        }

        double pushStrength = 0.16;
        double vx = (bestDirX != 0) ? (bestDirX * pushStrength) : delta.x;
        double vz = (bestDirZ != 0) ? (bestDirZ * pushStrength) : delta.z;
        entity.setDeltaMovement(vx, vy, vz);
    }

    private static boolean isColumnFree(WorldBlockCache.DimensionCache cache, int wx, int footY, int wz, int blocksTall) {
        for (int i = 0; i < blocksTall; i++) {
            BlockState state = cache.getBlockState(wx, footY + i, wz);
            if (!state.isAir() && state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) == Shapes.block()) {
                return false;
            }
        }
        return true;
    }
}
