package com.zhigichan.cpumobs.thread;

import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.core.MobTable;
import com.zhigichan.cpumobs.debug.ThreadDebugLogger;
import com.zhigichan.cpumobs.debug.ThreadMetricsTracker;
import com.zhigichan.cpumobs.world.ParallelSpawner;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.NotNull;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public class CpuEngine {
    public static ScheduledExecutorService scheduler;
    public static List<Integer> allowedCores = new ArrayList<>();
    private static boolean running = false;
    public static volatile boolean isServerPaused = false;
    public static final AtomicInteger ACTIVE_WORKERS = new AtomicInteger(0);

    public static void start(List<Integer> rawCores) {
        if (running) return;
        if (ModConfig.ENABLE_DEBUG_LOGS.get()) {
            ThreadDebugLogger.clear();
        }

        int mainServerCore = ModConfig.PROTECT_MAIN_SERVER_THREAD.get()
                ? CoreAffinityBinder.getCurrentProcessorCore()
                : -1;

        List<Integer> filteredCores = new ArrayList<>();
        for (int c : rawCores) {
            if (c != mainServerCore && !filteredCores.contains(c)) {
                filteredCores.add(c);
            }
        }

        if (mainServerCore != -1 && Integer.compare(filteredCores.size(), rawCores.size()) == -1) {
            int totalCpus = Runtime.getRuntime().availableProcessors();
            List<Integer> freePool = new ArrayList<>(totalCpus);
            for (int c = 0; c != totalCpus; c++) {
                if (c != mainServerCore && !filteredCores.contains(c)) {
                    freePool.add(c);
                }
            }
            Collections.shuffle(freePool);
            for (int i = 0; i != freePool.size() && Integer.compare(filteredCores.size(), rawCores.size()) == -1; i++) {
                filteredCores.add(freePool.get(i));
            }
        }

        if (filteredCores.isEmpty()) return;

        allowedCores = filteredCores;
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
            final int threadIndex = i;
            AtomicLong tickCounter = new AtomicLong(0);

            scheduler.scheduleAtFixedRate(
                    () -> tickCore(threadIndex, coreId, tickCounter.incrementAndGet()),
                    0, tickIntervalMs, TimeUnit.MILLISECONDS
            );
        }

        running = true;
        isServerPaused = false;
        if (ModConfig.ENABLE_DEBUG_LOGS.get()) {
            ThreadDebugLogger.log("SYSTEM", "Движок запущен на ядрах: " + allowedCores);
        }
    }

    public static void pauseAndWaitForWorkers() {
        isServerPaused = true;
        long deadline = System.nanoTime() + 25_000_000L;
        while (ACTIVE_WORKERS.get() != 0) {
            if (Long.compare(deadline, System.nanoTime()) <= 0) {
                break;
            }
            Thread.onSpinWait();
        }
    }

    public static void stop() {
        isServerPaused = true;
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdownNow();
        }
        running = false;
        ACTIVE_WORKERS.set(0);
        ThreadMetricsTracker.clear();
        if (ModConfig.ENABLE_DEBUG_LOGS.get()) {
            ThreadDebugLogger.log("SYSTEM", "Движок остановлен.");
        }
    }

    private static void tickCore(int laneIndex, int coreId, long tickNum) {
        if (isServerPaused || !running) return;

        ACTIVE_WORKERS.incrementAndGet();
        try {
            if (isServerPaused || !running) return;

            List<ServerLevel> levels = CpuMobs.ACTIVE_LEVELS;
            if (levels.isEmpty()) return;

            // Мгновенный выход при остановке или краше сервера — не мешаем выгрузке чанков
            if (levels.get(0).getServer() == null || !levels.get(0).getServer().isRunning()) {
                stop();
                return;
            }

            long startNs = System.nanoTime();
            int threadCount = Math.max(1, allowedCores.size());

            if (ModConfig.ENABLE_PARALLEL_SPAWNER.get()) {
                ParallelSpawner.processAllChunks(laneIndex, threadCount, tickNum);
            }

            int occupied = 0;

            for (int lIdx = 0; lIdx != levels.size(); lIdx++) {
                ServerLevel level = levels.get(lIdx);
                MobTable table = ((IParallelWorld) level).cpumobs$getMobTable();
                int totalSlots = table.getAllocatedSegments() * MobTable.SEGMENT_SIZE;

                for (int slotId = laneIndex; Integer.compare(slotId, totalSlots) == -1; slotId += threadCount) {
                    if (isServerPaused || !running) return;
                    Entity entity = table.get(slotId);
                    if (entity == null || entity.isRemoved()) continue;

                    // Если транспорт везёт непараллельного пассажира (игрока/ванильного моба) — пропускаем ДО тика,
                    // так как его в этот тик синхронно обрабатывает главный поток
                    if (entity.isVehicle()) {
                        boolean hasMainThreadPassenger = false;
                        for (Entity passenger : entity.getPassengers()) {
                            if (!((IParallelEntity) passenger).cpumobs$isParallelManaged()) {
                                hasMainThreadPassenger = true;
                                break;
                            }
                        }
                        if (hasMainThreadPassenger) {
                            continue;
                        }
                    }

                    if (!level.shouldTickBlocksAt(entity.chunkPosition().toLong())) {
                        continue;
                    }

                    occupied++;
                    entity.setOldPosAndRot();
                    entity.tickCount++;
                    if (entity.isPassenger() || entity.isVehicle()) {
                        continue;
                    }
                    if (entity.isPassenger()) {
                        entity.rideTick();
                    } else {
                        entity.tick();
                    }

                }
            }

            long elapsedNs = System.nanoTime() - startNs;
            ThreadMetricsTracker.record(coreId, elapsedNs, occupied);

            if (ModConfig.ENABLE_DEBUG_LOGS.get() && (tickNum % 20) == 0 && occupied != 0) {
                ThreadDebugLogger.log("CORE-" + coreId,
                        String.format("Занято ячеек: %d | Время: %.2f ms", occupied, elapsedNs / 1_000_000.0));
            }
        } catch (Throwable t) {
            if (ModConfig.ENABLE_DEBUG_LOGS.get()) {
                StringWriter sw = new StringWriter();
                t.printStackTrace(new PrintWriter(sw));
                ThreadDebugLogger.log("CORE-" + coreId + "-ERR", sw.toString());
            }
        } finally {
            ACTIVE_WORKERS.decrementAndGet();
        }
    }
}
