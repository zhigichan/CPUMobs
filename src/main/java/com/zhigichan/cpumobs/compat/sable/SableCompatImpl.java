package com.zhigichan.cpumobs.compat.sable;

import com.zhigichan.cpumobs.world.WorldBlockCache;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

public final class SableCompatImpl {

    private SableCompatImpl() {}

    public static boolean isTrackingSubLevel(Entity entity) {
        return Sable.HELPER.getTrackingSubLevel(entity) != null;
    }

    @Nullable
    public static SubLevel getActiveSubLevel(Entity entity) {
        Level lvl = entity.level();
        if (lvl.isClientSide) return null;

        SubLevel tracking = Sable.HELPER.getTrackingSubLevel(entity);
        if (tracking != null) {
            return tracking;
        }
        AABB box = entity.getBoundingBox().inflate(2.5);
        BoundingBox3d query = new BoundingBox3d(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
        var it = Sable.HELPER.getAllIntersecting(lvl, query).iterator();
        return it.hasNext() ? it.next() : null;
    }

    public static void warmSubLevelAround(ServerLevel level, Entity entity) {
        AABB area = entity.getBoundingBox().inflate(16.0);
        BoundingBox3d query = new BoundingBox3d(area.minX, area.minY, area.minZ, area.maxX, area.maxY, area.maxZ);
        WorldBlockCache.DimensionCache dimCache = WorldBlockCache.getOrCreateDimension(level);

        for (SubLevel sub : Sable.HELPER.getAllIntersecting(level, query)) {
            Vec3 localCenter = sub.logicalPose().transformPositionInverse(entity.position());
            BlockPos center = BlockPos.containing(localCenter);
            int cx = center.getX() >> 4;
            int cz = center.getZ() >> 4;
            for (int dx = -3; dx != 4; dx++) {
                for (int dz = -3; dz != 4; dz++) {
                    if (!dimCache.isChunkLoaded(cx + dx, cz + dz)) {
                        LevelChunk chunk = level.getChunkSource().getChunkNow(cx + dx, cz + dz);
                        if (chunk != null) {
                            dimCache.loadChunk(chunk);
                        }
                    }
                }
            }
        }
    }

    public static boolean isSteppingPhysics() {
        return dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem.currentlySteppingSystem != null;
    }
}
