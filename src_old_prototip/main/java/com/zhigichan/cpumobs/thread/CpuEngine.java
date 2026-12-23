package com.zhigichan.cpumobs.thread;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.engine.EntityChairData;
import com.zhigichan.cpumobs.engine.HitboxSolver;
import com.zhigichan.cpumobs.engine.ParallelBrain;
import com.zhigichan.cpumobs.parallel.core.ParallelNaturalSpawner;
import com.zhigichan.cpumobs.debug.ThreadDebugLogger;
import com.zhigichan.cpumobs.debug.ThreadMetricsTracker;
import net.minecraft.world.phys.Vec3;
import org.jctools.maps.NonBlockingHashMapLong;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

public class CpuEngine {
    public static ScheduledExecutorService scheduler;
    public static List<Integer> allowedCores = new ArrayList<>();
    private static boolean running = false;
    public static volatile boolean isServerPaused = false;

    public static void start(List<Integer> rawCores) {
        if (running) return;
        if (ModConfig.ENABLE_DEBUG_TAGS.get()) {
            ThreadDebugLogger.clear();
        }

        List<Integer> filteredCores = new ArrayList<>(rawCores);
        if (ModConfig.PROTECT_MAIN_SERVER_THREAD.get()) {
            int mainServerCore = CoreAffinityBinder.getCurrentProcessorCore();
            if (mainServerCore != -1 && filteredCores.contains(mainServerCore)) {
                filteredCores.remove(Integer.valueOf(mainServerCore));
                if (ModConfig.ENABLE_DEBUG_TAGS.get()) {
                    ThreadDebugLogger.log("PROTECT", "Ядро #" + mainServerCore + " занято главным потоком сервера — исключено!");
                }
            }
        }

        if (filteredCores.isEmpty()) {
            if (ModConfig.ENABLE_DEBUG_TAGS.get()) {
                ThreadDebugLogger.log("WARN", "Нет свободных ядер для запуска потоков! Проверьте target_cores.");
            }
            return;
        }

        allowedCores = filteredCores;
        ChairPool.init(allowedCores);
        ThreadMetricsTracker.init(allowedCores);

        ThreadFactory factory = new ThreadFactory() {
            private int counter = 0;

            @Override
            public Thread newThread(@NotNull Runnable r) {
                final int coreId = allowedCores.get(counter % allowedCores.size());
                counter++;
                Thread t = new Thread(() -> {
                    CoreAffinityBinder.bindToCore(coreId);
                    r.run();
                }, "CpuMobs-Core-" + coreId);
                t.setDaemon(true);
                return t;
            }
        };

        scheduler = Executors.newScheduledThreadPool(allowedCores.size(), factory);
        long tickIntervalMs = ModConfig.getThreadTickIntervalMs();

        for (int i = 0; i != allowedCores.size(); i++) {
            final int coreId = allowedCores.get(i);
            AtomicLong tickCounter = new AtomicLong(0);

            scheduler.scheduleAtFixedRate(
                    () -> tickCore(coreId, tickCounter.incrementAndGet()),
                    0, tickIntervalMs, TimeUnit.MILLISECONDS
            );
        }

        running = true;
        isServerPaused = false;
        if (ModConfig.ENABLE_DEBUG_TAGS.get()) {
            ThreadDebugLogger.log("SYSTEM", "Движок запущен на ядрах: " + allowedCores + " (TPS потоков: " + ModConfig.THREAD_TICK_RATE.get() + ", интервал: " + tickIntervalMs + " мс)");
        }
    }
    public static void stop() {
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdownNow();
            running = false;
            isServerPaused = false;
            ChairPool.clear();
            ThreadMetricsTracker.clear();
            if (ModConfig.ENABLE_DEBUG_TAGS.get()) {
                ThreadDebugLogger.log("SYSTEM", "Движок остановлен.");
            }
        }
    }

    private static void tickCore(int coreId, long tickNum) {
        if (isServerPaused) return;

        try {
            long startNs = System.nanoTime();

            int threadCount = allowedCores.size();
            int coreIndex = allowedCores.indexOf(coreId);
            if (threadCount > 0 && coreIndex >= 0 && (tickNum % threadCount) == coreIndex) {
                ParallelNaturalSpawner.processAllChunks();
            }

            NonBlockingHashMapLong<EntityChairData> myChairs = ChairPool.getChairsForCore(coreId);
            int occupied = 0;
            int collisions = 0;

            if (myChairs != null && !myChairs.isEmpty()) {
                var it = (NonBlockingHashMapLong<EntityChairData>.IteratorLong) myChairs.keySet().iterator();
                while (it.hasNext()) {
                    long seatIndex = it.nextLong();
                    EntityChairData chair = myChairs.get(seatIndex);
                    if (chair == null) continue;

                    occupied++;
                    if (chair.worldCache == null || !chair.worldCache.hasChunk((int) Math.floor(chair.pos.x), (int) Math.floor(chair.pos.z))) {
                        continue;
                    }

                    boolean forceGridRefresh = ((tickNum + seatIndex) & 3) == 0;

                    Vec3 push = (chair.isDead || chair.isTnt) ? Vec3.ZERO : HitboxSolver.resolveCollisions(chair);
                    if (chair.isColliding) collisions++;

                    ParallelBrain.simulatePhysicsAndAI(chair, push, forceGridRefresh);
                }
            }

            long elapsedNs = System.nanoTime() - startNs;
            ThreadMetricsTracker.record(coreId, elapsedNs, occupied);

            if (ModConfig.ENABLE_DEBUG_TAGS.get() && tickNum % 20 == 0 && occupied != 0) {
                ThreadDebugLogger.log("CORE-" + coreId,
                        String.format("Стульев занято: %d | Столкновений: %d | Время: %.2f ms",
                                occupied, collisions, elapsedNs / 1_000_000.0));
            }
        } catch (Throwable t) {
            if (ModConfig.ENABLE_DEBUG_TAGS.get()) {
                ThreadDebugLogger.log("CORE-" + coreId + "-ERR", t.toString());
            }
            t.printStackTrace();
        }
    }
}
