package com.zhigichan.cpumobs.engine;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class HitboxSolver {

    private static final int MAX_PUSH_NEIGHBORS = 16;
    private static final int MAX_CRAMMING_CHECK_NEIGHBORS = 32;
    private static final double MAX_TOTAL_PUSH_SPEED = 0.45;
    private static final double MAX_TOTAL_PUSH_SPEED_SQ = MAX_TOTAL_PUSH_SPEED * MAX_TOTAL_PUSH_SPEED;

    private HitboxSolver() {}

    public static void applyCrowdPush(LivingEntity current, double impulseScale) {
        if (!ModConfig.ENABLE_CROWD_PUSH.get()) return;
        if (!current.isAlive() || current.isVehicle() || current.isPassenger() || current.noPhysics) return;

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
        for (int cy = minCy; cy != maxCy + 1; cy++) {
            for (int cz = minCz; cz != maxCz + 1; cz++) {
                for (int cx = minCx; cx != maxCx + 1; cx++) {
                    List<Entity> cell = SpatialGrid.getCell(SpatialGrid.packKey(dimHash, cx, cy, cz));
                    if (cell == null) continue;

                    for (int i = 0, cellSize = cell.size(); i != cellSize; i++) {
                        Entity other;
                        try {
                            other = cell.get(i);
                        } catch (IndexOutOfBoundsException ignored) {
                            break;
                        }
                        if (other == null || other == current || !(other instanceof LivingEntity living) || !living.isAlive()
                                || living.noPhysics || current.isPassengerOfSameVehicle(other)) {
                            continue;
                        }
                        if (box.intersects(other.getBoundingBox())) {
                            if (checkedCount < MAX_PUSH_NEIGHBORS) {
                                double dx = curX - other.getX();
                                double dz = curZ - other.getZ();
                                double absMax = Mth.absMax(dx, dz);

                                if (Double.compare(0.01, absMax) == -1) {
                                    double sqrtDist = Math.sqrt(absMax);
                                    double nx = dx / sqrtDist;
                                    double nz = dz / sqrtDist;
                                    double inv = Math.min(1.0, 1.0 / sqrtDist);

                                    double force = inv * 0.10 * impulseScale;
                                    pushX += nx * force;
                                    pushZ += nz * force;
                                } else {
                                    double angle = ((currId * 31 + other.getId()) & 255) * (Math.PI * 2.0 / 256.0);
                                    double force = 0.10 * impulseScale;
                                    pushX += Math.cos(angle) * force;
                                    pushZ += Math.sin(angle) * force;
                                }
                            }

                            if (MAX_CRAMMING_CHECK_NEIGHBORS == ++checkedCount) {
                                break outerLoop;
                            }
                        }
                    }
                }
            }
        }

        if (ModConfig.ENABLE_CROWD_CRAMMING.get()) {
            int maxCramming = current.level().getGameRules().getInt(GameRules.RULE_MAX_ENTITY_CRAMMING);
            if (0 != maxCramming && maxCramming == Math.min(maxCramming, checkedCount - 1)
                    && ((current.tickCount + currId) % 20 == 0)) {
                ParallelEventQueues.CRAMMING.offer(new ParallelEventQueues.CrammingTask(dim, currId));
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
                double absMax = Mth.absMax(dx, dz);
                if (Double.compare(0.01, absMax) == -1) {
                    double sqrtDist = Math.sqrt(absMax);
                    double nx = dx / sqrtDist;
                    double nz = dz / sqrtDist;
                    double inv = Math.min(1.0, 1.0 / sqrtDist);
                    double force = inv * 0.10 * impulseScale;
                    pushX += nx * force;
                    pushZ += nz * force;
                }
                if (MAX_CRAMMING_CHECK_NEIGHBORS == ++checkedCount) {
                    break;
                }
            }
        }

        double totalSq = pushX * pushX + pushZ * pushZ;
        if (Double.compare(totalSq, 1.0E-9) == -1) return;

        if (Double.compare(MAX_TOTAL_PUSH_SPEED_SQ, totalSq) == -1) {
            double scale = MAX_TOTAL_PUSH_SPEED / Math.sqrt(totalSq);
            pushX *= scale;
            pushZ *= scale;
        }

        Vec3 delta = current.getDeltaMovement();
        current.setDeltaMovement(delta.x + pushX, delta.y, delta.z + pushZ);
    }
}
