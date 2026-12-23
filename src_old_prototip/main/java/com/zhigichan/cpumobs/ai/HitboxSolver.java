package com.zhigichan.cpumobs.engine;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.List;

public class HitboxSolver {
    // Максимальная сила выталкивания от толпы за 1 тик (не даёт прессу вдавить моба в стену)
    private static final double MAX_CROWD_PUSH = 0.25;
    private static final double MAX_CROWD_PUSH_SQ = MAX_CROWD_PUSH * MAX_CROWD_PUSH;
    // Максимум соседей для расчёта за тик (если в точке 500 слизней, первых 16 хватит для вектора)
    private static final int MAX_NEIGHBORS_CHECKED = 8;

    public static Vec3 resolveCollisions(EntityChairData current) {
        double pushX = 0.0;
        double pushZ = 0.0;
        boolean hit = false;
        int hitId = -1;
        int checkedCount = 0;

        AABB box = current.boundingBox;
        int minCx = SpatialGrid.minCell(box.minX);
        int maxCx = SpatialGrid.maxCell(box.maxX);
        int minCy = SpatialGrid.minCell(box.minY);
        int maxCy = SpatialGrid.maxCell(box.maxY);
        int minCz = SpatialGrid.minCell(box.minZ);
        int maxCz = SpatialGrid.maxCell(box.maxZ);

        // 1. Сканируем ячейки SpatialGrid с лимитом соседей (защита от O(N^2) в гигантской куче)
        outerLoop:
        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    List<EntityChairData> cell = SpatialGrid.getCell(SpatialGrid.packKey(cx, cy, cz));
                    if (cell == null) continue;

                    for (EntityChairData other : cell) {
                        if (other == null || other.isDead || other.entityId == current.entityId) {
                            continue;
                        }
                        if (box.intersects(other.boundingBox)) {
                            hit = true;
                            hitId = other.entityId;
                            double dx = current.pos.x - other.pos.x;
                            double dz = current.pos.z - other.pos.z;
                            double distSq = dx * dx + dz * dz;

                            if (distSq > 0.0001) {
                                double inv = 0.05 / Math.sqrt(distSq);
                                pushX += dx * inv;
                                pushZ += dz * inv;
                            } else {
                                // Псевдослучайный угол по ID вместо вечного толкания всех в одну сторону (+X, +Z)
                                double angle = ((current.entityId * 31 + other.entityId) & 255) * (Math.PI * 2.0 / 256.0);
                                pushX += Math.cos(angle) * 0.04;
                                pushZ += Math.sin(angle) * 0.04;
                            }

                            if (++checkedCount >= MAX_NEIGHBORS_CHECKED) {
                                break outerLoop;
                            }
                        }
                    }
                }
            }
        }

        AABB[] vBoxes = PlayerSnapshot.VANILLA_BOXES;
        double[] vCoords = PlayerSnapshot.VANILLA_COORDS;
        double curX = current.pos.x;
        double curY = current.pos.y;
        double curZ = current.pos.z;

        for (int i = 0, cIdx = 0; i < vBoxes.length; i++, cIdx += 4) {
            double dx = curX - vCoords[cIdx];
            double dz = curZ - vCoords[cIdx + 2];
            if (Math.abs(dx) > 4.0 || Math.abs(dz) > 4.0 || Math.abs(curY - vCoords[cIdx + 1]) > 4.0) {
                continue;
            }

            if (box.intersects(vBoxes[i])) {
                hit = true;
                hitId = (int) vCoords[cIdx + 3];
                double distSq = dx * dx + dz * dz;
                if (distSq > 0.0001) {
                    double inv = 0.05 / Math.sqrt(distSq);
                    pushX += dx * inv;
                    pushZ += dz * inv;
                }
                if (++checkedCount >= MAX_NEIGHBORS_CHECKED) {
                    break;
                }
            }
        }

        current.isColliding = hit;
        current.collidedWithId = hitId;

        double totalSq = pushX * pushX + pushZ * pushZ;
        if (totalSq < 1.0E-9) {
            return Vec3.ZERO;
        }

        // 3. Обрезаем суммарную силу расталкивания (иначе 500 слизней создают пресс силой в 25 блоков)
        if (totalSq > MAX_CROWD_PUSH_SQ) {
            double scale = MAX_CROWD_PUSH / Math.sqrt(totalSq);
            pushX *= scale;
            pushZ *= scale;
        }

        return new Vec3(pushX, 0.0, pushZ);
    }
}
