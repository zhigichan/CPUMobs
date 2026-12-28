package com.zhigichan.cpumobs.engine;

import com.zhigichan.cpumobs.api.IParallelEntity;
import net.minecraft.world.entity.Entity;
import org.jctools.maps.NonBlockingHashMapLong;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class SpatialGrid {
    private static final NonBlockingHashMapLong<CopyOnWriteArrayList<Entity>> GRID = new NonBlockingHashMapLong<>();

    private SpatialGrid() {}

    public static long packKey(int dimHash, int cx, int cy, int cz) {
        long key = ((long) (dimHash & 0xF) * 1152921504606846976L)
                | ((long) (cx & 0x3FFFFF) * 274877906944L)
                | ((long) (cz & 0x3FFFFF) * 65536L)
                | (long) (cy & 0xFFFF);
        return (key == 0L || key == Long.MIN_VALUE) ? 1L : key;
    }

    public static void updateEntityCell(Entity entity) {
        if (!(entity instanceof IParallelEntity pe)) return;

        int dimHash = entity.level().dimension().location().hashCode();
        int newCx = Math.floorDiv((int) Math.floor(entity.getX()), 2);
        int newCy = Math.floorDiv((int) Math.floor(entity.getY()), 2);
        int newCz = Math.floorDiv((int) Math.floor(entity.getZ()), 2);
        long newKey = packKey(dimHash, newCx, newCy, newCz);

        long oldKey = pe.cpumobs$getGridKey();
        if (oldKey != newKey) {
            if (oldKey != Long.MIN_VALUE) {
                CopyOnWriteArrayList<Entity> oldList = GRID.get(oldKey);
                if (oldList != null) {
                    oldList.remove(entity);
                    if (oldList.isEmpty()) {
                        GRID.remove(oldKey, oldList);
                    }
                }
            }
            CopyOnWriteArrayList<Entity> cell = GRID.get(newKey);
            if (cell == null) {
                CopyOnWriteArrayList<Entity> created = new CopyOnWriteArrayList<>();
                CopyOnWriteArrayList<Entity> prev = GRID.putIfAbsent(newKey, created);
                cell = (prev != null) ? prev : created;
            }
            cell.add(entity);
            pe.cpumobs$setGridKey(newKey);
        }
    }

    public static void removeEntity(Entity entity) {
        if (!(entity instanceof IParallelEntity pe)) return;
        long oldKey = pe.cpumobs$getGridKey();
        if (oldKey != Long.MIN_VALUE) {
            CopyOnWriteArrayList<Entity> oldList = GRID.get(oldKey);
            if (oldList != null) {
                oldList.remove(entity);
                if (oldList.isEmpty()) {
                    GRID.remove(oldKey, oldList);
                }
            }
            pe.cpumobs$setGridKey(Long.MIN_VALUE);
        }
    }

    public static List<Entity> getCell(long key) {
        return GRID.get(key);
    }

    public static void clear() {
        GRID.clear();
    }

    public static int minCell(double minCoord) {
        return Math.floorDiv((int) Math.floor(minCoord - 0.1), 2);
    }

    public static int maxCell(double maxCoord) {
        return Math.floorDiv((int) Math.floor(maxCoord + 0.1), 2);
    }

    public static boolean isEmpty() {
        return GRID.isEmpty();
    }
}
