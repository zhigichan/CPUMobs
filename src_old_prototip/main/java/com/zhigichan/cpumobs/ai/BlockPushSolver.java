package com.zhigichan.cpumobs.engine;

import com.zhigichan.cpumobs.ModConfig;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BlockPushSolver {
    private BlockPushSolver() {
    }

    public static boolean isEnabled() {
        return ModConfig.SERVER_SPEC.isLoaded() && ModConfig.ENABLE_BLOCK_PUSH_OUT.get();
    }

    public static void resolveBlockPush(EntityChairData chair, VoxelShape[] grid, double height) {
        if (!isEnabled()) {
            return;
        }

        double x = chair.pos.x;
        double z = chair.pos.z;
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);

        int footY = (int) Math.floor(chair.pos.y + 0.15);
        if (isColumnFreeInGrid(chair, grid, bx, footY, bz, height)) {
            return;
        }

        if (chair.velY > 0.0) {
            chair.velY = 0.0;
        }

        double fracX = x - bx;
        double fracZ = z - bz;

        double minDistance = Double.MAX_VALUE;
        int bestDirX = 0;
        int bestDirZ = 0;

        if (isColumnFreeInGrid(chair, grid, bx - 1, footY, bz, height) && fracX < minDistance) {
            minDistance = fracX;
            bestDirX = -1;
            bestDirZ = 0;
        }
        if (isColumnFreeInGrid(chair, grid, bx + 1, footY, bz, height) && (1.0 - fracX) < minDistance) {
            minDistance = 1.0 - fracX;
            bestDirX = 1;
            bestDirZ = 0;
        }
        if (isColumnFreeInGrid(chair, grid, bx, footY, bz - 1, height) && fracZ < minDistance) {
            minDistance = fracZ;
            bestDirX = 0;
            bestDirZ = -1;
        }
        if (isColumnFreeInGrid(chair, grid, bx, footY, bz + 1, height) && (1.0 - fracZ) < minDistance) {
            minDistance = 1.0 - fracZ;
            bestDirX = 0;
            bestDirZ = 1;
        }

        double pushStrength = 0.16;
        if (bestDirX != 0) {
            chair.velX = bestDirX * pushStrength;
        }
        if (bestDirZ != 0) {
            chair.velZ = bestDirZ * pushStrength;
        }
    }

    private static boolean isColumnFreeInGrid(EntityChairData chair, VoxelShape[] grid, int worldX, int footY, int worldZ, double height) {
        int blocksTall = Math.max(1, (int) Math.ceil(height));
        for (int i = 0; i < blocksTall; i++) {
            if (!isNotFullCubeInGrid(chair, grid, worldX, footY + i, worldZ)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNotFullCubeInGrid(EntityChairData chair, VoxelShape[] grid, int worldX, int worldY, int worldZ) {
        int lx = worldX - chair.gridMinX;
        int ly = worldY - chair.gridMinY;
        int lz = worldZ - chair.gridMinZ;

        if (lx < 0 || lx >= chair.gridSizeX || ly < 0 || ly >= chair.gridSizeY || lz < 0 || lz >= chair.gridSizeZ) {
            return false;
        }
        int idx = (ly * chair.gridSizeZ + lz) * chair.gridSizeX + lx;
        if (idx < 0 || idx >= grid.length) {
            return false;
        }
        VoxelShape shape = grid[idx];
        return shape != Shapes.block();
    }
}
