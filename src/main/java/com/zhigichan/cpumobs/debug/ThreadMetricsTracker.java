package com.zhigichan.cpumobs.debug;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

public class ThreadMetricsTracker {
    public static final int HISTORY_SIZE = 240;

    public static class CoreMetrics {
        public final int coreId;
        public final float[] historyMs = new float[HISTORY_SIZE];
        public int writeIndex = 0;
        public volatile int occupiedChairs = 0;
        public volatile float currentTps = 20.0f;
        public final CopyOnWriteArraySet<ServerPlayer> subscribers = new CopyOnWriteArraySet<>();
        private long lastSecondWindowStart = System.nanoTime();
        private int ticksInWindow = 0;

        public CoreMetrics(int coreId) {
            this.coreId = coreId;
        }

        public synchronized void recordTick(float durationMs, int slotsCount) {
            historyMs[writeIndex] = durationMs;
            writeIndex = (writeIndex + 1) % HISTORY_SIZE;
            occupiedChairs = slotsCount;

            ticksInWindow++;
            long now = System.nanoTime();
            long elapsedNs = now - lastSecondWindowStart;
            if (elapsedNs >= 500_000_000L) {
                float tps = (ticksInWindow * 1_000_000_000.0f) / elapsedNs;
                currentTps = Math.min(20.0f, tps);
                ticksInWindow = 0;
                lastSecondWindowStart = now;
            }

            if (!subscribers.isEmpty()) {
                ThreadMonitorPacket.TickSamplePayload sample =
                        new ThreadMonitorPacket.TickSamplePayload(coreId, slotsCount, currentTps, durationMs);
                for (ServerPlayer player : subscribers) {
                    if (player.hasDisconnected()) {
                        subscribers.remove(player);
                    } else {
                        PacketDistributor.sendToPlayer(player, sample);
                    }
                }
            }
        }

        public synchronized float[] getOrderedHistory() {
            float[] ordered = new float[HISTORY_SIZE];
            for (int i = 0; i < HISTORY_SIZE; i++) {
                ordered[i] = historyMs[(writeIndex + i) % HISTORY_SIZE];
            }
            return ordered;
        }
    }

    private static final Map<Integer, CoreMetrics> METRICS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_FULL_SYNC_MS = new ConcurrentHashMap<>();

    public static void init(List<Integer> cores) {
        METRICS.clear();
        LAST_FULL_SYNC_MS.clear();
        for (int coreId : cores) {
            METRICS.put(coreId, new CoreMetrics(coreId));
        }
    }

    public static void clear() {
        METRICS.clear();
        LAST_FULL_SYNC_MS.clear();
    }

    public static void subscribe(ServerPlayer player, boolean active) {
        for (CoreMetrics m : METRICS.values()) {
            if (active) {
                m.subscribers.add(player);
            } else {
                m.subscribers.remove(player);
            }
        }
    }

    public static boolean canSendFullSnapshot(UUID playerId) {
        long now = System.currentTimeMillis();
        Long last = LAST_FULL_SYNC_MS.get(playerId);
        if (last != null && now - last < 3000L) {
            return false;
        }
        LAST_FULL_SYNC_MS.put(playerId, now);
        return true;
    }

    public static void record(int coreId, long durationNanos, int occupiedSlots) {
        CoreMetrics m = METRICS.get(coreId);
        if (m != null) {
            m.recordTick(durationNanos / 1_000_000.0f, occupiedSlots);
        }
    }

    public static void subscribeCore(ServerPlayer player, int coreId, boolean active) {
        CoreMetrics m = METRICS.get(coreId);
        if (m != null) {
            if (active) m.subscribers.add(player);
            else m.subscribers.remove(player);
        }
    }

    public static void applySubscriptions(ServerPlayer player, boolean masterEnabled, List<Integer> activeIds) {
        for (CoreMetrics m : METRICS.values()) {
            if (masterEnabled && activeIds.contains(m.coreId)) {
                m.subscribers.add(player);
            } else {
                m.subscribers.remove(player);
            }
        }
    }

    public static Map<Integer, CoreMetrics> getAll() {
        return METRICS;
    }
}
