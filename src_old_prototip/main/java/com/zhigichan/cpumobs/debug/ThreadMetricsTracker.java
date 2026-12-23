package com.zhigichan.cpumobs.debug;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class ThreadMetricsTracker {
    public static final int HISTORY_SIZE = 120;

    public static class CoreMetrics {
        public final int coreId;
        public final float[] historyMs = new float[HISTORY_SIZE];
        public int writeIndex = 0;
        public volatile int occupiedChairs = 0;
        public volatile float currentTps = 20.0f;
        private long lastSecondWindowStart = System.nanoTime();
        private int ticksInWindow = 0;

        public CoreMetrics(int coreId) {
            this.coreId = coreId;
        }

        public synchronized void recordTick(float durationMs, int chairsCount) {
            historyMs[writeIndex] = durationMs;
            writeIndex = (writeIndex + 1) % HISTORY_SIZE;
            occupiedChairs = chairsCount;

            ticksInWindow++;
            long now = System.nanoTime();
            long elapsedNs = now - lastSecondWindowStart;
            if (elapsedNs >= 500_000_000L) { // Обновляем расчёт TPS каждые 0.5 сек
                float tps = (ticksInWindow * 1_000_000_000.0f) / elapsedNs;
                currentTps = Math.min(20.0f, tps);
                ticksInWindow = 0;
                lastSecondWindowStart = now;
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

    public static void init(List<Integer> cores) {
        METRICS.clear();
        for (int coreId : cores) {
            METRICS.put(coreId, new CoreMetrics(coreId));
        }
    }

    public static void clear() {
        METRICS.clear();
    }

    public static void record(int coreId, long durationNanos, int occupiedChairs) {
        CoreMetrics m = METRICS.get(coreId);
        if (m != null) {
            m.recordTick(durationNanos / 1_000_000.0f, occupiedChairs);
        }
    }

    public static Map<Integer, CoreMetrics> getAll() {
        return METRICS;
    }
}
