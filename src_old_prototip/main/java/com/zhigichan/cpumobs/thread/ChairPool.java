package com.zhigichan.cpumobs.thread;

import com.zhigichan.cpumobs.engine.EntityChairData;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import org.jctools.maps.NonBlockingHashMapLong;
import org.jctools.queues.MpmcArrayQueue;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class ChairPool {
    private static final NonBlockingHashMapLong<NonBlockingHashMapLong<EntityChairData>> CORE_CHAIRS = new NonBlockingHashMapLong<>();
    private static final NonBlockingHashMapLong<AtomicInteger> SEAT_GENERATORS = new NonBlockingHashMapLong<>();
    private static final NonBlockingHashMapLong<AtomicInteger> ACTIVE_COUNTS = new NonBlockingHashMapLong<>();
    private static final NonBlockingHashMapLong<MpmcArrayQueue<Integer>> FREE_SEATS = new NonBlockingHashMapLong<>();
    private static final AtomicInteger ROUND_ROBIN = new AtomicInteger(0);

    public static void init(List<Integer> cores) {
        clear();
        for (int coreId : cores) {
            CORE_CHAIRS.put(coreId, new NonBlockingHashMapLong<>());
            SEAT_GENERATORS.put(coreId, new AtomicInteger(0));
            ACTIVE_COUNTS.put(coreId, new AtomicInteger(0));
            FREE_SEATS.put(coreId, new MpmcArrayQueue<>(65536));
        }
    }

    public static void clear() {
        CORE_CHAIRS.clear();
        SEAT_GENERATORS.clear();
        ACTIVE_COUNTS.clear();
        FREE_SEATS.clear();
        SpatialGrid.clear();
    }

    /**
     * Выбирает наименее загруженное ядро со сдвигом Round-Robin при равной нагрузке.
     */
    public static int pickLeastLoadedCore() {
        List<Integer> cores = CpuEngine.allowedCores;
        if (cores == null || cores.isEmpty()) {
            return -1;
        }
        int size = cores.size();
        int start = (ROUND_ROBIN.getAndIncrement() & Integer.MAX_VALUE) % size;
        int bestCore = cores.get(start);
        int minLoad = Integer.MAX_VALUE;

        for (int i = 0; i < size; i++) {
            int coreId = cores.get((start + i) % size);
            AtomicInteger count = ACTIVE_COUNTS.get(coreId);
            int load = count != null ? count.get() : 0;
            if (load < minLoad) {
                minLoad = load;
                bestCore = coreId;
            }
        }
        return bestCore;
    }

    public static int seat(int coreId, EntityChairData data) {
        NonBlockingHashMapLong<EntityChairData> chairs = CORE_CHAIRS.get(coreId);
        AtomicInteger gen = SEAT_GENERATORS.get(coreId);
        AtomicInteger count = ACTIVE_COUNTS.get(coreId);
        MpmcArrayQueue<Integer> freeQueue = FREE_SEATS.get(coreId);
        if (chairs == null || gen == null || freeQueue == null) return -1;

        Integer recycledSeat = freeQueue.poll();
        int seatIndex = (recycledSeat != null) ? recycledSeat : gen.getAndIncrement();
        data.seatIndex = seatIndex;

        chairs.put(seatIndex, data);
        if (count != null) {
            count.incrementAndGet();
        }
        SpatialGrid.updateChairCell(data);
        return seatIndex;
    }


    public static void unseat(int coreId, int seatIndex) {
        NonBlockingHashMapLong<EntityChairData> chairs = CORE_CHAIRS.get(coreId);
        AtomicInteger count = ACTIVE_COUNTS.get(coreId);
        MpmcArrayQueue<Integer> freeQueue = FREE_SEATS.get(coreId);
        if (chairs != null && seatIndex >= 0) {
            EntityChairData removed = chairs.remove(seatIndex);
            if (removed != null) {
                if (count != null) {
                    count.decrementAndGet();
                }
                SpatialGrid.removeChair(removed);
                if (freeQueue != null) {
                    freeQueue.offer(seatIndex);
                }
            }
        }
    }

    public static NonBlockingHashMapLong<EntityChairData> getChairsForCore(int coreId) {
        return CORE_CHAIRS.get(coreId);
    }

    public static Collection<NonBlockingHashMapLong<EntityChairData>> getAllChairs() {
        return CORE_CHAIRS.values();
    }
}
