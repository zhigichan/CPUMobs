package com.zhigichan.cpumobs.core;

import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.thread.CpuEngine;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

public class MobTable {
    public static final int SEGMENT_SHIFT = 6;
    public static final int SEGMENT_SIZE = 64;
    public static final int SEGMENT_MASK = 63;
    private static final int MAX_LANES = 64;

    private final AtomicReferenceArray<AtomicReferenceArray<Entity>> segments = new AtomicReferenceArray<>(1024);

    @SuppressWarnings("unchecked")
    private final ConcurrentLinkedQueue<Integer>[] laneFreeSlots = new ConcurrentLinkedQueue[MAX_LANES];
    private final AtomicInteger[] laneNextFresh = new AtomicInteger[MAX_LANES];
    private final AtomicInteger[] laneActiveCount = new AtomicInteger[MAX_LANES];

    private final AtomicInteger activeCount = new AtomicInteger(0);
    private final AtomicInteger allocatedSegments = new AtomicInteger(0);

    public MobTable() {
        for (int i = 0; i < MAX_LANES; i++) {
            this.laneFreeSlots[i] = new ConcurrentLinkedQueue<>();
            this.laneNextFresh[i] = new AtomicInteger(0);
            this.laneActiveCount[i] = new AtomicInteger(0);
        }
    }

    public Entity get(int slotId) {
        if (slotId < 0) return null;
        int segIdx = slotId >> SEGMENT_SHIFT;
        if (segments.length() <= segIdx) return null;

        AtomicReferenceArray<Entity> seg = segments.get(segIdx);
        return seg != null ? seg.get(slotId & SEGMENT_MASK) : null;
    }

    public int getLaneActiveCount(int lane) {
        if (lane < 0 || lane >= MAX_LANES) return 0;
        return this.laneActiveCount[lane].get();
    }

    public int allocate(Entity entity) {
        int threadCount = Math.max(1, Math.min(MAX_LANES, CpuEngine.allowedCores.size()));
        List<ServerLevel> levels = CpuMobs.ACTIVE_LEVELS;

        int bestLane = 0;
        int minLoad = Integer.MAX_VALUE;
        for (int t = 0; t < threadCount; t++) {
            int globalLoad = 0;
            boolean countedSelf = false;
            for (int lIdx = 0; lIdx < levels.size(); lIdx++) {
                MobTable otherTable = ((IParallelWorld) levels.get(lIdx)).cpumobs$getMobTable();
                if (otherTable == this) {
                    countedSelf = true;
                }
                globalLoad += otherTable.getLaneActiveCount(t);
            }
            if (!countedSelf) {
                globalLoad += this.laneActiveCount[t].get();
            }

            if (globalLoad < minLoad) {
                minLoad = globalLoad;
                bestLane = t;
            }
        }

        Integer reused = this.laneFreeSlots[bestLane].poll();
        int slotId;
        if (reused != null) {
            slotId = reused;
        } else {
            int seq = this.laneNextFresh[bestLane].getAndIncrement();
            slotId = seq * threadCount + bestLane;
        }

        int segIdx = slotId >> SEGMENT_SHIFT;
        AtomicReferenceArray<Entity> seg = getOrCreateSegment(segIdx);

        ((IParallelEntity) entity).cpumobs$setSlotId(slotId);
        seg.set(slotId & SEGMENT_MASK, entity);
        this.laneActiveCount[bestLane].incrementAndGet();
        this.activeCount.incrementAndGet();
        return slotId;
    }

    public void free(int slotId) {
        if (slotId < 0) return;
        int segIdx = slotId >> SEGMENT_SHIFT;
        AtomicReferenceArray<Entity> seg = segments.get(segIdx);

        if (seg != null && seg.getAndSet(slotId & SEGMENT_MASK, null) != null) {
            int threadCount = Math.max(1, Math.min(MAX_LANES, CpuEngine.allowedCores.size()));
            int lane = slotId % threadCount;
            this.laneActiveCount[lane].decrementAndGet();
            this.activeCount.decrementAndGet();
            this.laneFreeSlots[lane].offer(slotId);
        }
    }

    public void compactIfNeeded(ServerLevel level) {
        int alive = activeCount.get();
        int totalCapacity = allocatedSegments.get() * SEGMENT_SIZE;

        if (allocatedSegments.get() <= 2 || (totalCapacity >> 2) < alive) {
            return;
        }

        int threadCount = Math.max(1, Math.min(MAX_LANES, CpuEngine.allowedCores.size()));
        int mid = totalCapacity >> 1;

        List<Entity> rightMobs = new ArrayList<>();
        for (int i = mid; i < totalCapacity; i++) {
            Entity mob = get(i);
            if (mob != null) {
                rightMobs.add(mob);
                segments.get(i >> SEGMENT_SHIFT).set(i & SEGMENT_MASK, null);
                int oldLane = i % threadCount;
                this.laneActiveCount[oldLane].decrementAndGet();
                this.activeCount.decrementAndGet();
            }
        }

        for (int s = allocatedSegments.get() - 1; 0 < s; s--) {
            AtomicReferenceArray<Entity> seg = segments.get(s);
            if (seg == null) continue;
            boolean empty = true;
            for (int i = 0; i < SEGMENT_SIZE; i++) {
                if (seg.get(i) != null) {
                    empty = false;
                    break;
                }
            }
            if (empty) {
                segments.set(s, null);
                allocatedSegments.decrementAndGet();
            }
        }

        for (int t = 0; t < MAX_LANES; t++) {
            this.laneFreeSlots[t].clear();
            this.laneNextFresh[t].set(0);
        }

        int limit = allocatedSegments.get() * SEGMENT_SIZE;
        for (int i = 0; i < limit; i++) {
            int lane = i % threadCount;
            int seq = i / threadCount;
            if (seq >= this.laneNextFresh[lane].get()) {
                this.laneNextFresh[lane].set(seq + 1);
            }
            if (get(i) == null) {
                this.laneFreeSlots[lane].offer(i);
            }
        }

        for (Entity mob : rightMobs) {
            allocate(mob);
        }
    }

    public int getActiveCount() { return activeCount.get(); }
    public int getAllocatedSegments() { return allocatedSegments.get(); }

    public void clearAll() {
        for (int i = 0; i < segments.length(); i++) {
            segments.set(i, null);
        }
        for (int t = 0; t < MAX_LANES; t++) {
            this.laneFreeSlots[t].clear();
            this.laneNextFresh[t].set(0);
            this.laneActiveCount[t].set(0);
        }
        activeCount.set(0);
        allocatedSegments.set(0);
    }

    private AtomicReferenceArray<Entity> getOrCreateSegment(int segIdx) {
        AtomicReferenceArray<Entity> seg = segments.get(segIdx);
        if (seg == null) {
            AtomicReferenceArray<Entity> newSeg = new AtomicReferenceArray<>(SEGMENT_SIZE);
            if (segments.compareAndSet(segIdx, null, newSeg)) {
                allocatedSegments.incrementAndGet();
                return newSeg;
            }
            return segments.get(segIdx);
        }
        return seg;
    }
}
