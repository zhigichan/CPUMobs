package com.zhigichan.cpumobs.ai;

import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldCache;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldSensor;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class PhysicsSolver {
    private static final double POS_SYNC_THRESHOLD_SQ = 0.0004;

    public static void stepPhysics(EntityChairData chair, Vec3 pushForce, boolean forceGridRefresh) {
        AABB box = chair.boundingBox;
        double width = box.maxX - box.minX;
        double halfW = width * 0.5;
        double height = box.maxY - box.minY;

        VoxelShape[] grid = chair.shapeGrid;
        if (grid == null) {
            chair.gridSizeX = (int) Math.ceil(width) + 2;
            chair.gridSizeY = (int) Math.ceil(height) + 2;
            chair.gridSizeZ = (int) Math.ceil(width) + 2;
            grid = new VoxelShape[chair.gridSizeX * chair.gridSizeY * chair.gridSizeZ];
            chair.shapeGrid = grid;
            forceGridRefresh = true;
        }

        if (Double.compare(chair.knockbackY, 0.0) != 0 || Double.compare(chair.knockbackX, 0.0) != 0 || Double.compare(chair.knockbackZ, 0.0) != 0) {
            chair.velX = (chair.velX * 0.5) + chair.knockbackX;
            chair.velZ = (chair.velZ * 0.5) + chair.knockbackZ;
            if (chair.onGroundFlag) {
                chair.velY = Math.max(0.40, chair.knockbackY);
                chair.onGroundFlag = false;
            }
            chair.knockbackX = 0.0;
            chair.knockbackY = 0.0;
            chair.knockbackZ = 0.0;
        }

        chair.velX += pushForce.x;
        chair.velZ += pushForce.z;

        if (chair.isTnt) {
            chair.velY -= 0.04;
        }

        int curBx = (int) Math.floor(chair.pos.x);
        int curBy = (int) Math.floor(chair.pos.y);
        int curBz = (int) Math.floor(chair.pos.z);

        boolean movedBlock = (curBx != chair.cachedBlockX || curBy != chair.cachedBlockY || curBz != chair.cachedBlockZ);
        if (movedBlock || forceGridRefresh) {
            rebuildShapeGridInThread(chair, grid, curBx, curBy, curBz);
        }

        BlockPushSolver.resolveBlockPush(chair, grid, height);

        double x = chair.pos.x;
        double y = chair.pos.y;
        double z = chair.pos.z;

        boolean inSlowBlock = false;
        boolean inWater = false;
        boolean inLava = false;

        if (!chair.isTnt) {
            AABB innerBox = new AABB(
                    x - halfW + 0.001, y + 0.001, z - halfW + 0.001,
                    x + halfW - 0.001, y + height - 0.001, z + halfW - 0.001
            );
            int minBx = (int) Math.floor(innerBox.minX);
            int maxBx = (int) Math.floor(innerBox.maxX);
            int minBy = (int) Math.floor(innerBox.minY);
            int maxBy = (int) Math.floor(innerBox.maxY);
            int minBz = (int) Math.floor(innerBox.minZ);
            int maxBz = (int) Math.floor(innerBox.maxZ);

            boolean cobwebApplied = false;
            boolean berryApplied = false;
            for (int by = minBy; by <= maxBy; by++) {
                for (int bz = minBz; bz <= maxBz; bz++) {
                    for (int bx = minBx; bx <= maxBx; bx++) {
                        BlockState inside = ParallelWorldSensor.getBlockState(chair, bx, by, bz);
                        if (!cobwebApplied && inside.is(Blocks.COBWEB)) {
                            chair.velX *= 0.25;
                            chair.velY *= 0.05;
                            chair.resetFallDistanceFlag = true;
                            chair.velZ *= 0.25;
                            cobwebApplied = true;
                            inSlowBlock = true;
                        } else if (!berryApplied && inside.is(Blocks.SWEET_BERRY_BUSH)) {
                            chair.velX *= 0.8;
                            chair.velZ *= 0.8;
                            chair.resetFallDistanceFlag = true;
                            berryApplied = true;
                            inSlowBlock = true;
                        }

                        FluidState fluid = inside.getFluidState();
                        if (!fluid.isEmpty()) {
                            double top = by + fluid.getOwnHeight();
                            if (top >= innerBox.minY) {
                                if (fluid.is(FluidTags.WATER)) {
                                    inWater = true;
                                } else if (fluid.is(FluidTags.LAVA)) {
                                    inLava = true;
                                }
                            }
                        }
                    }
                }
            }
        }

        chair.inWaterFlag = inWater;
        chair.inLavaFlag = inLava;

        AABB currentBox = new AABB(
                x - halfW + 1.0E-4, y + 1.0E-4, z - halfW + 1.0E-4,
                x + halfW - 1.0E-4, y + height - 1.0E-4, z + halfW - 1.0E-4
        );

        double preImpactVelY = chair.velY;
        double allowedY = collideAxis(chair, grid, currentBox, Direction.Axis.Y, chair.velY, height);
        y += allowedY;
        currentBox = currentBox.move(0.0, allowedY, 0.0);

        boolean onGround = false;
        if (chair.velY < 0.0 && Math.abs(allowedY - chair.velY) > 1.0E-6) {
            onGround = true;
            if (chair.bounceFactor > 0.0) {
                double bounced = -preImpactVelY * chair.bounceFactor;
                chair.velY = bounced > 0.04 ? bounced : 0.0;
            } else {
                chair.velY = 0.0;
            }
        } else if (chair.velY > 0.0 && Math.abs(allowedY - chair.velY) > 1.0E-6) {
            chair.velY = 0.0;
        } else if (collideAxis(chair, grid, currentBox, Direction.Axis.Y, -0.02, height) > -0.019) {
            onGround = true;
        }

        boolean wasOnGround = onGround;
        double startX = x;
        double startZ = z;
        AABB startBox = currentBox;

        double allowedX = collideAxis(chair, grid, currentBox, Direction.Axis.X, chair.velX, height);
        x += allowedX;
        currentBox = currentBox.move(allowedX, 0.0, 0.0);

        double allowedZ = collideAxis(chair, grid, currentBox, Direction.Axis.Z, chair.velZ, height);
        z += allowedZ;

        boolean hitX = Math.abs(allowedX - chair.velX) > 1.0E-6;
        boolean hitZ = Math.abs(allowedZ - chair.velZ) > 1.0E-6;

        if (wasOnGround && chair.velY <= 0.0 && (hitX || hitZ) && chair.stepHeight > 0.0F) {
            double stepUp = collideAxis(chair, grid, startBox, Direction.Axis.Y, chair.stepHeight, height);
            if (stepUp > 0.0) {
                AABB steppedBox = startBox.move(0.0, stepUp, 0.0);
                double stepX = collideAxis(chair, grid, steppedBox, Direction.Axis.X, chair.velX, height);
                steppedBox = steppedBox.move(stepX, 0.0, 0.0);
                double stepZ = collideAxis(chair, grid, steppedBox, Direction.Axis.Z, chair.velZ, height);
                steppedBox = steppedBox.move(0.0, 0.0, stepZ);

                double stepDown = collideAxis(chair, grid, steppedBox, Direction.Axis.Y, -stepUp, height);

                double normalDistSq = allowedX * allowedX + allowedZ * allowedZ;
                double stepDistSq = stepX * stepX + stepZ * stepZ;

                if (stepDistSq > normalDistSq + 1.0E-6) {
                    x = startX + stepX;
                    y += (stepUp + stepDown);
                    z = startZ + stepZ;
                    hitX = Math.abs(stepX - chair.velX) > 1.0E-6;
                    hitZ = Math.abs(stepZ - chair.velZ) > 1.0E-6;
                    onGround = true;
                }
            }
        }

        if (hitX) {
            chair.velX = 0.0;
            chair.hitWallFlag = true;
        }
        if (hitZ) {
            chair.velZ = 0.0;
            chair.hitWallFlag = true;
        }

        if (chair.isTnt) {
            chair.velX *= 0.98;
            chair.velY *= 0.98;
            chair.velZ *= 0.98;
            if (onGround) {
                chair.velX *= 0.7;
                chair.velY *= -0.5;
                chair.velZ *= 0.7;
            }
        } else if (inWater) {
            // Ванильная физика LivingEntity.travel в воде: трение 0.8 и медленное погружение
            chair.velX *= 0.8;
            chair.velY *= 0.8;
            chair.velZ *= 0.8;
            if (chair.gravity != 0.0) {
                double fallY = chair.velY - chair.gravity / 16.0;
                if (chair.velY <= 0.0 && Math.abs(chair.velY - 0.005) >= 0.003 && Math.abs(fallY) < 0.003) {
                    fallY = -0.003;
                }
                chair.velY = fallY;
            }
            // Подпрыгивание при упирании в берег под водой (LivingEntity.travel строка 1829)
            if ((hitX || hitZ) && collideAxis(chair, grid, currentBox.move(0.0, 0.6, 0.0), Direction.Axis.Y, 0.01, height) > 0.005) {
                chair.velY = 0.3;
            }
            chair.blockSpeedFactor = 1.0;
        } else if (inLava) {
            // Ванильная физика LivingEntity.travel в лаве: сильное трение 0.5 и медленное погружение
            chair.velX *= 0.5;
            chair.velY *= 0.8;
            chair.velZ *= 0.5;
            if (chair.gravity != 0.0) {
                chair.velY -= chair.gravity / 4.0;
            }
            if ((hitX || hitZ) && collideAxis(chair, grid, currentBox.move(0.0, 0.6, 0.0), Direction.Axis.Y, 0.01, height) > 0.005) {
                chair.velY = 0.3;
            }
            chair.blockSpeedFactor = 1.0;
        } else {
            if (onGround) {
                BlockState belowState = ParallelWorldSensor.getBlockState(
                        chair, (int) Math.floor(x), (int) Math.floor(y - 0.5000001), (int) Math.floor(z));
                chair.groundFriction = belowState.getBlock().getFriction() * 0.91;
                chair.blockSpeedFactor = belowState.getBlock().getSpeedFactor();
            } else {
                chair.velY = (chair.velY - chair.gravity) * chair.airDrag;
                chair.blockSpeedFactor = 1.0;
            }
            double friction = onGround ? chair.groundFriction : chair.airFriction;
            chair.velX *= friction;
            chair.velZ *= friction;
        }
        chair.onGroundFlag = onGround;
        Vec3 finalPos = new Vec3(x, y, z);
        chair.nextPos = finalPos;
        chair.pos = finalPos;
        chair.boundingBox = new AABB(
                x - halfW, y, z - halfW,
                x + halfW, y + height, z + halfW
        );
        if (chair.isTnt || inSlowBlock || finalPos.distanceToSqr(chair.lastSyncedPos) > POS_SYNC_THRESHOLD_SQ) {
            chair.lastSyncedPos = finalPos;
            chair.needsPosSync = true;
        }
        chair.aliveTicks++;
        SpatialGrid.updateChairCell(chair);
    }
    private static void rebuildShapeGridInThread(EntityChairData chair, VoxelShape[] grid, int cx, int cy, int cz) {
        ParallelWorldCache.DimensionCache cache = chair.worldCache;
        if (cache == null) return;
        int sx = chair.gridSizeX;
        int sy = chair.gridSizeY;
        int sz = chair.gridSizeZ;
        int minX = cx - (sx / 2);
        int minY = cy - 1;
        int minZ = cz - (sz / 2);
        chair.gridMinX = minX;
        chair.gridMinY = minY;
        chair.gridMinZ = minZ;
        int index = 0;
        for (int dy = 0; dy < sy; dy++) {
            int by = minY + dy;
            for (int dz = 0; dz < sz; dz++) {
                int bz = minZ + dz;
                for (int dx = 0; dx < sx; dx++) {
                    int bx = minX + dx;
                    if (index < grid.length) {
                        grid[index++] = cache.getCollisionShape(bx, by, bz);
                    }
                }
            }
        }
        chair.cachedBlockX = cx;
        chair.cachedBlockY = cy;
        chair.cachedBlockZ = cz;
    }
    private static double collideAxis(EntityChairData chair, VoxelShape[] grid, AABB box, Direction.Axis axis, double desiredMove, double height) {
        if (Math.abs(desiredMove) < 1.0E-7) {
            return desiredMove;
        }
        AABB swept = switch (axis) {
            case X -> box.expandTowards(desiredMove, 0.0, 0.0);
            case Y -> box.expandTowards(0.0, desiredMove, 0.0);
            case Z -> box.expandTowards(0.0, 0.0, desiredMove);
        };
        int minBx = (int) Math.floor(swept.minX);
        int maxBx = (int) Math.floor(swept.maxX);
        int minBy = (int) Math.floor(swept.minY);
        int maxBy = (int) Math.floor(swept.maxY);
        int minBz = (int) Math.floor(swept.minZ);
        int maxBz = (int) Math.floor(swept.maxZ);
        int centerBx = (int) Math.floor(chair.pos.x);
        int centerBz = (int) Math.floor(chair.pos.z);
        int footBy = (int) Math.floor(chair.pos.y + 0.15);
        int headBy = footBy + Math.max(1, (int) Math.ceil(height));
        boolean allowPushOut = BlockPushSolver.isEnabled();
        double allowed = desiredMove;
        for (int by = minBy; by <= maxBy; by++) {
            int ly = by - chair.gridMinY;
            if (ly < 0 || ly >= chair.gridSizeY) continue;
            for (int bz = minBz; bz <= maxBz; bz++) {
                int lz = bz - chair.gridMinZ;
                if (lz < 0 || lz >= chair.gridSizeZ) continue;
                for (int bx = minBx; bx <= maxBx; bx++) {
                    int lx = bx - chair.gridMinX;
                    if (lx < 0 || lx >= chair.gridSizeX) continue;
                    int idx = (ly * chair.gridSizeZ + lz) * chair.gridSizeX + lx;
                    if (idx < 0 || idx >= grid.length) continue;
                    VoxelShape shape = grid[idx];
                    if (shape == null || shape.isEmpty()) continue;
                    if (allowPushOut && shape == Shapes.block() && bx == centerBx && bz == centerBz && by >= footBy && by < headBy) {
                        continue;
                    }
                    VoxelShape worldShape = shape.move(bx, by, bz);
                    allowed = worldShape.collide(axis, box, allowed);
                    if (Math.abs(allowed) < 1.0E-7) {
                        return 0.0;
                    }
                }
            }
        }
        return allowed;
    }
}