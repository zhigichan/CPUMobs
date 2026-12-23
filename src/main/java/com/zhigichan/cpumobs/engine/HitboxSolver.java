package com.zhigichan.cpumobs.engine;

import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class HitboxSolver {
    private static final double MAX_CROWD_PUSH = 0.16;
    private static final double MAX_CROWD_PUSH_SQ = MAX_CROWD_PUSH * MAX_CROWD_PUSH;
    private static final int MAX_NEIGHBORS_CHECKED = 8;

    private HitboxSolver() {}

    public static void applyCrowdPush(LivingEntity current, double impulseScale) {
        if (!current.isAlive()) return;

        double pushX = 0.0;
        double pushZ = 0.0;
        int checkedCount = 0;

        AABB box = current.getBoundingBox();
        ResourceKey<Level> dim = current.level().dimension();
        int dimHash = dim.location().hashCode();

        int minCx = SpatialGrid.minCell(box.minX);
        int maxCx = SpatialGrid.maxCell(box.maxX);
        int minCy = SpatialGrid.minCell(box.minY);
        int maxCy = SpatialGrid.maxCell(box.maxY);
        int minCz = SpatialGrid.minCell(box.minZ);
        int maxCz = SpatialGrid.maxCell(box.maxZ);

        int currId = current.getId();
        double curX = current.getX();
        double curY = current.getY();
        double curZ = current.getZ();

        outerLoop:
        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    List<Entity> cell = SpatialGrid.getCell(SpatialGrid.packKey(dimHash, cx, cy, cz));
                    if (cell == null) continue;

                    for (Entity other : cell) {
                        if (other == null || other == current || !(other instanceof LivingEntity living) || !living.isAlive()) {
                            continue;
                        }
                        if (box.intersects(other.getBoundingBox())) {
                            double dx = curX - other.getX();
                            double dz = curZ - other.getZ();
                            double maxAxis = Math.max(Math.abs(dx), Math.abs(dz));

                            if (Double.compare(0.01, maxAxis) == -1) {
                                double scale = Math.min(1.0, 1.0 / maxAxis) * 0.05 * impulseScale;
                                pushX += dx * scale;
                                pushZ += dz * scale;
                            } else {
                                double angle = ((currId * 31 + other.getId()) & 255) * (Math.PI * 2.0 / 256.0);
                                pushX += Math.cos(angle) * (0.04 * impulseScale);
                                pushZ += Math.sin(angle) * (0.04 * impulseScale);
                            }

                            if (MAX_NEIGHBORS_CHECKED == ++checkedCount) {
                                break outerLoop;
                            }
                        }
                    }
                }
            }
        }

        for (WorldBlockCache.PlayerEntry p : WorldBlockCache.PLAYERS) {
            if (!p.dimension().equals(dim)) continue;
            double dx = curX - p.pos().x;
            double dy = curY - p.pos().y;
            double dz = curZ - p.pos().z;
            if (Double.compare(3.0, Math.abs(dx)) == -1
                    || Double.compare(3.0, Math.abs(dz)) == -1
                    || Double.compare(3.0, Math.abs(dy)) == -1) {
                continue;
            }

            if (box.intersects(p.boundingBox())) {
                double maxAxis = Math.max(Math.abs(dx), Math.abs(dz));
                if (Double.compare(0.01, maxAxis) == -1) {
                    double scale = Math.min(1.0, 1.0 / maxAxis) * 0.05 * impulseScale;
                    pushX += dx * scale;
                    pushZ += dz * scale;
                }
                if (MAX_NEIGHBORS_CHECKED == ++checkedCount) {
                    break;
                }
            }
        }

        double totalSq = pushX * pushX + pushZ * pushZ;
        if (Double.compare(totalSq, 1.0E-9) == -1) return;

        if (Double.compare(MAX_CROWD_PUSH_SQ, totalSq) == -1) {
            double scale = MAX_CROWD_PUSH / Math.sqrt(totalSq);
            pushX *= scale;
            pushZ *= scale;
        }

        Vec3 delta = current.getDeltaMovement();
        current.setDeltaMovement(delta.x + pushX, delta.y, delta.z + pushZ);
    }
}
