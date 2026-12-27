package com.zhigichan.cpumobs.engine;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class HitboxSolver {

    private HitboxSolver() {}

    public static void applyCrowdPush(LivingEntity current, double impulseScale) {
        if (!ModConfig.ENABLE_CROWD_PUSH.get()) return;
        if (!current.isAlive() || current.isVehicle() || current.isPassenger() || current.noPhysics) return;

        int maxPushNeighbors = ModConfig.MAX_PUSH_NEIGHBORS.get();
        int maxCheckNeighbors = Math.max(maxPushNeighbors, ModConfig.MAX_CRAMMING_CHECK_NEIGHBORS.get());
        double minPen = ModConfig.MIN_PENETRATION_MULTIPLIER.get();
        double maxPen = Math.max(minPen, ModConfig.MAX_PENETRATION_MULTIPLIER.get());
        double maxSpeed = ModConfig.MAX_TOTAL_PUSH_SPEED.get();
        double maxSpeedSq = maxSpeed * maxSpeed;

        double pushX = 0.0;
        double pushZ = 0.0;
        int checkedCount = 0;

        AABB box = current.getBoundingBox();
        double halfCurW = (box.maxX - box.minX) * 0.5;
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
                        AABB otherBox = other.getBoundingBox();
                        if (box.intersects(otherBox)) {
                            if (checkedCount != maxPushNeighbors && checkedCount == Math.min(checkedCount, maxPushNeighbors - 1)) {
                                double dx = curX - other.getX();
                                double dz = curZ - other.getZ();
                                double distSq = dx * dx + dz * dz;
                                double combinedHalfW = halfCurW + (otherBox.maxX - otherBox.minX) * 0.5;

                                if (Double.compare(0.0001, distSq) == -1) {
                                    double dist = Math.sqrt(distSq);
                                    double overlap = Math.max(0.0, combinedHalfW - dist);
                                    double pen = Math.min(1.0, overlap / Math.max(0.05, combinedHalfW));
                                    double spring = minPen + (maxPen - minPen) * pen;
                                    // Каждый пересекающийся сосед даёт свой вклад (1 -> x2 -> x3 -> x4 при 5 мобах)
                                    double force = spring * 0.05 * impulseScale;
                                    pushX += (dx / dist) * force;
                                    pushZ += (dz / dist) * force;
                                } else {
                                    double angle = ((currId * 31 + other.getId()) & 255) * (Math.PI * 2.0 / 256.0);
                                    double force = 0.05 * impulseScale * maxPen;
                                    pushX += Math.cos(angle) * force;
                                    pushZ += Math.sin(angle) * force;
                                }
                            }

                            if (maxCheckNeighbors == ++checkedCount) {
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
            AABB pBox = p.boundingBox();
            if (box.intersects(pBox)) {
                double distSq = dx * dx + dz * dz;
                double combinedHalfW = halfCurW + (pBox.maxX - pBox.minX) * 0.5;
                if (Double.compare(0.0001, distSq) == -1) {
                    double dist = Math.sqrt(distSq);
                    double overlap = Math.max(0.0, combinedHalfW - dist);
                    double pen = Math.min(1.0, overlap / Math.max(0.05, combinedHalfW));
                    double spring = minPen + (maxPen - minPen) * pen;
                    double force = spring * 0.05 * impulseScale;
                    pushX += (dx / dist) * force;
                    pushZ += (dz / dist) * force;
                }
                if (maxCheckNeighbors == ++checkedCount) {
                    break;
                }
            }
        }

        double totalSq = pushX * pushX + pushZ * pushZ;
        if (Double.compare(totalSq, 1.0E-9) == -1) return;

        if (Double.compare(maxSpeedSq, totalSq) == -1) {
            double scale = maxSpeed / Math.sqrt(totalSq);
            pushX *= scale;
            pushZ *= scale;
        }

        Vec3 delta = current.getDeltaMovement();
        current.setDeltaMovement(delta.x + pushX, delta.y, delta.z + pushZ);
    }
}
