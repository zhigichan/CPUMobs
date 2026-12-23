package com.zhigichan.cpumobs.parallel.core;

import com.zhigichan.cpumobs.engine.EntityChairData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.MagmaBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ParallelWorldSensor {
    public static volatile long worldDayTime = 0L;
    public static volatile boolean isRaining = false;
    private static final BlockState AIR_STATE = Blocks.AIR.defaultBlockState();

    private ParallelWorldSensor() {
    }

    public static BlockState getBlockState(EntityChairData chair, int bx, int by, int bz) {
        ParallelWorldCache.DimensionCache cache = chair.worldCache;
        return cache != null ? cache.getBlockState(bx, by, bz) : AIR_STATE;
    }


    public static FluidState getFluidState(EntityChairData chair, int bx, int by, int bz) {
        return getBlockState(chair, bx, by, bz).getFluidState();
    }

    public static boolean isInWater(EntityChairData chair) {
        AABB box = chair.boundingBox.deflate(0.001);
        int minX = Mth.floor(box.minX);
        int maxX = Mth.floor(box.maxX);
        int minY = Mth.floor(box.minY);
        int maxY = Mth.floor(box.maxY);
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.floor(box.maxZ);

        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    FluidState fluid = getFluidState(chair, x, y, z);
                    if (fluid.is(FluidTags.WATER) && (y + fluid.getOwnHeight()) >= box.minY) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static boolean isInLava(EntityChairData chair) {
        AABB box = chair.boundingBox.deflate(0.1, 0.4, 0.1);
        int minX = Mth.floor(box.minX);
        int maxX = Mth.floor(box.maxX);
        int minY = Mth.floor(box.minY);
        int maxY = Mth.floor(box.maxY);
        int minZ = Mth.floor(box.minZ);
        int maxZ = Mth.floor(box.maxZ);

        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    if (getFluidState(chair, x, y, z).is(FluidTags.LAVA)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public static double getFluidHeight(EntityChairData chair) {
        int bx = Mth.floor(chair.pos.x);
        int bz = Mth.floor(chair.pos.z);
        int footY = Mth.floor(chair.pos.y);
        double maxFluidY = 0.0;

        for (int dy = 0; dy <= 1; dy++) {
            FluidState fluid = getFluidState(chair, bx, footY + dy, bz);
            if (fluid.is(FluidTags.WATER)) {
                double top = (footY + dy) + fluid.getOwnHeight();
                maxFluidY = Math.max(maxFluidY, top - chair.pos.y);
            }
        }
        return maxFluidY;
    }

    public static double getFloorLevel(EntityChairData chair, int x, int y, int z) {

        BlockState below = getBlockState(chair, x, y - 1, z);
        if (below.isAir()) return y - 1.0;
        VoxelShape shape = below.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        return (y - 1.0) + (shape.isEmpty() ? 0.0 : shape.max(Direction.Axis.Y));
    }

    public static int getSkyLight(EntityChairData chair, int bx, int by, int bz) {
        ParallelWorldCache.DimensionCache cache = chair.worldCache;
        return cache != null ? cache.getSkyLight(bx, by, bz) : 15;
    }

    public static int getRawBrightness(EntityChairData chair, int bx, int by, int bz) {
        ParallelWorldCache.DimensionCache cache = chair.worldCache;
        return cache != null ? cache.getRawBrightness(bx, by, bz) : 0;
    }

    public static boolean noCollision(EntityChairData chair, AABB box) {
        int minX = Mth.floor(box.minX - 1.0E-7) - 1;
        int maxX = Mth.floor(box.maxX + 1.0E-7) + 1;
        int minY = Mth.floor(box.minY - 1.0E-7) - 1;
        int maxY = Mth.floor(box.maxY + 1.0E-7) + 1;
        int minZ = Mth.floor(box.minZ - 1.0E-7) - 1;
        int maxZ = Mth.floor(box.maxZ + 1.0E-7) + 1;

        for (int by = minY; by <= maxY; by++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                for (int bx = minX; bx <= maxX; bx++) {
                    BlockState state = getBlockState(chair, bx, by, bz);
                    if (state.isAir()) continue;
                    VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
                    if (shape.isEmpty()) continue;
                    if (shape.move(bx, by, bz).bounds().intersects(box)) {
                        for (AABB part : shape.toAabbs()) {
                            if (part.move(bx, by, bz).intersects(box)) {
                                return false;
                            }
                        }
                    }
                }
            }
        }
        return true;
    }

    public static boolean hasLineOfSight(EntityChairData chair, Vec3 fromEyes, Vec3 toEyes) {
        Vec3 delta = toEyes.subtract(fromEyes);
        double dist = delta.length();
        if (dist < 0.05) return true;

        int steps = Mth.ceil(dist * 3.0);
        double stepX = delta.x / steps;
        double stepY = delta.y / steps;
        double stepZ = delta.z / steps;

        double x = fromEyes.x;
        double y = fromEyes.y;
        double z = fromEyes.z;

        int lastBx = Integer.MIN_VALUE;
        int lastBy = Integer.MIN_VALUE;
        int lastBz = Integer.MIN_VALUE;

        for (int i = 1; i < steps; i++) {
            x += stepX;
            y += stepY;
            z += stepZ;

            int bx = Mth.floor(x);
            int by = Mth.floor(y);
            int bz = Mth.floor(z);

            if (bx == lastBx && by == lastBy && bz == lastBz) continue;
            lastBx = bx;
            lastBy = by;
            lastBz = bz;

            BlockState state = getBlockState(chair, bx, by, bz);
            if (state.isAir() || !state.canOcclude()) continue;

            VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
            if (shape.isEmpty()) continue;

            AABB pointBox = new AABB(x - 0.02, y - 0.02, z - 0.02, x + 0.02, y + 0.02, z + 0.02);
            for (AABB part : shape.toAabbs()) {
                if (part.move(bx, by, bz).intersects(pointBox)) {
                    return false;
                }
            }
        }
        return true;
    }

    public static PathType getPathTypeFromState(EntityChairData chair, int x, int y, int z) {
        BlockState state = getBlockState(chair, x, y, z);
        Block block = state.getBlock();
        if (state.isAir()) {
            return PathType.OPEN;
        } else if (state.is(BlockTags.TRAPDOORS) || state.is(Blocks.LILY_PAD) || state.is(Blocks.BIG_DRIPLEAF)) {
            return PathType.TRAPDOOR;
        } else if (state.is(Blocks.POWDER_SNOW)) {
            return PathType.POWDER_SNOW;
        } else if (state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)) {
            return PathType.DAMAGE_OTHER;
        } else if (state.is(Blocks.HONEY_BLOCK)) {
            return PathType.STICKY_HONEY;
        } else if (state.is(Blocks.COCOA)) {
            return PathType.COCOA;
        } else if (state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)) {
            return PathType.DAMAGE_CAUTIOUS;
        }

        FluidState fluid = state.getFluidState();
        if (fluid.is(FluidTags.LAVA)) {
            return PathType.LAVA;
        } else if (isBurningBlock(state)) {
            return PathType.DAMAGE_FIRE;
        } else if (block instanceof DoorBlock doorBlock) {
            if (state.getValue(DoorBlock.OPEN)) {
                return PathType.DOOR_OPEN;
            }
            return doorBlock.type().canOpenByHand() ? PathType.DOOR_WOOD_CLOSED : PathType.DOOR_IRON_CLOSED;
        } else if (block instanceof BaseRailBlock) {
            return PathType.RAIL;
        } else if (block instanceof LeavesBlock) {
            return PathType.LEAVES;
        } else if (state.is(BlockTags.FENCES)
                || state.is(BlockTags.WALLS)
                || (block instanceof FenceGateBlock && !state.getValue(FenceGateBlock.OPEN))) {
            return PathType.FENCE;
        } else if (!state.isPathfindable(PathComputationType.LAND)) {
            return PathType.BLOCKED;
        } else {
            return fluid.is(FluidTags.WATER) ? PathType.WATER : PathType.OPEN;
        }
    }
    private static boolean isBurningBlock(BlockState state) {
        return state.is(BlockTags.FIRE)
                || state.is(Blocks.LAVA)
                || state.is(Blocks.MAGMA_BLOCK)
                || CampfireBlock.isLitCampfire(state)
                || state.getBlock() instanceof MagmaBlock;
    }
}
