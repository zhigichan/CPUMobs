package com.zhigichan.cpumobs.engine;

import org.jctools.maps.NonBlockingHashMapLong;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class SpatialGrid {
    private static final NonBlockingHashMapLong<CopyOnWriteArrayList<EntityChairData>> GRID = new NonBlockingHashMapLong<>();

    public static long packKey(int cx, int cy, int cz) {
        long key = ((long) (cx & 0x3FFFFF) << 42) | ((long) (cz & 0x3FFFFF) << 20) | (long) (cy & 0xFFFFF);
        // Защита от зарезервированных ключей JCTools (0L и Long.MIN_VALUE)
        return (key == 0L || key == Long.MIN_VALUE) ? 1L : key;
    }

    public static void updateChairCell(EntityChairData chair) {
        int newCx = ((int) Math.floor(chair.pos.x)) >> 1;
        int newCy = ((int) Math.floor(chair.pos.y)) >> 1;
        int newCz = ((int) Math.floor(chair.pos.z)) >> 1;
        long newKey = packKey(newCx, newCy, newCz);

        if (chair.gridKey != newKey) {
            if (chair.gridKey != Long.MIN_VALUE) {
                CopyOnWriteArrayList<EntityChairData> oldList = GRID.get(chair.gridKey);
                if (oldList != null) {
                    oldList.remove(chair);
                    if (oldList.isEmpty()) {
                        GRID.remove(chair.gridKey, oldList);
                    }
                }
            }
            CopyOnWriteArrayList<EntityChairData> cell = GRID.get(newKey);
            if (cell == null) {
                CopyOnWriteArrayList<EntityChairData> created = new CopyOnWriteArrayList<>();
                CopyOnWriteArrayList<EntityChairData> prev = GRID.putIfAbsent(newKey, created);
                cell = (prev != null) ? prev : created;
            }
            cell.add(chair);
            chair.gridKey = newKey;
        }
    }

    public static void removeChair(EntityChairData chair) {
        if (chair != null && chair.gridKey != Long.MIN_VALUE) {
            CopyOnWriteArrayList<EntityChairData> oldList = GRID.get(chair.gridKey);
            if (oldList != null) {
                oldList.remove(chair);
                if (oldList.isEmpty()) {
                    GRID.remove(chair.gridKey, oldList);
                }
            }
            chair.gridKey = Long.MIN_VALUE;
        }
    }

    public static List<EntityChairData> getCell(long key) {
        return GRID.get(key);
    }

    public static void clear() {
        GRID.clear();
    }

    public static int minCell(double minCoord) {
        return ((int) Math.floor(minCoord - 0.1)) >> 1;
    }

    public static int maxCell(double maxCoord) {
        return ((int) Math.floor(maxCoord + 0.1)) >> 1;
    }
}
