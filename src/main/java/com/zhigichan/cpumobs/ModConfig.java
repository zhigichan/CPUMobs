package com.zhigichan.cpumobs;

import com.zhigichan.cpumobs.thread.CoreAffinityBinder;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ModConfig {
    public static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    public static final ModConfigSpec SERVER_SPEC;

    public static final ModConfigSpec.ConfigValue<List<? extends String>> TARGET_CORES;
    public static final ModConfigSpec.BooleanValue RANDOM_CORE_SELECTION;
    public static final ModConfigSpec.IntValue RANDOM_CORE_COUNT;
    public static final ModConfigSpec.BooleanValue PROTECT_MAIN_SERVER_THREAD;
    public static final ModConfigSpec.IntValue THREAD_TICK_RATE;
    public static final ModConfigSpec.BooleanValue ENABLE_DEBUG_TAGS;
    public static final ModConfigSpec.BooleanValue ENABLE_BLOCK_PUSH_OUT;
    public static final ModConfigSpec.BooleanValue RETRY_NULL_PATH;


    static {
        BUILDER.push("CpuMobs Thread Settings");

        RANDOM_CORE_SELECTION = BUILDER
                .comment("Включить случайный автоматический выбор ядер CPU вместо ручного списка target_cores.")
                .define("random_core_selection", false);

        RANDOM_CORE_COUNT = BUILDER
                .comment("Сколько случайных ядер выделить под потоки (используется только если random_core_selection = true).")
                .defineInRange("random_core_count", 4, 1, 64);

        TARGET_CORES = BUILDER
                .comment("Ручной список номеров ядер CPU (используется если random_core_selection = false).")
                .defineListAllowEmpty("target_cores", Arrays.asList("2", "3", "4", "5"), obj -> obj instanceof String);

        PROTECT_MAIN_SERVER_THREAD = BUILDER
                .comment("Автоматически исключать ядро, на котором запущен главный серверный поток Minecraft (защита от крашей и лагов TPS).")
                .define("protect_main_server_thread", true);

        THREAD_TICK_RATE = BUILDER
                .comment("Частота работы рабочих потоков (тиков в секунду / TPS). Стандарт = 20 (каждые 50 мс).")
                .defineInRange("thread_tick_rate", 20, 1, 100);

        ENABLE_DEBUG_TAGS = BUILDER
                .comment("Показывать над головой мобов имя с номером ядра, стула и статусом столкновения (отключайте при тестах на 5000+ мобов).")
                .define("enable_debug_tags", false);

        ENABLE_BLOCK_PUSH_OUT = BUILDER
                .comment("Выталкивать застрявших в блоках мобов наружу (false = ванильное поведение, мобы задыхаются в блоках).")
                .define("enable_block_push_out", false);

        RETRY_NULL_PATH = BUILDER
                .comment("Повторная попытка построения пути при ошибке null в следующий плановый пик (true = 1 шанс через 20 тиков, false = сразу забыть точку).")
                .define("retry_null_path", true);


        BUILDER.pop();
        SERVER_SPEC = BUILDER.build();
    }

    public static List<Integer> parseCores() {
        int availableProcessors = Runtime.getRuntime().availableProcessors();
        int mainServerCore = PROTECT_MAIN_SERVER_THREAD.get() ? CoreAffinityBinder.getCurrentProcessorCore() : -1;

        if (RANDOM_CORE_SELECTION.get()) {
            List<Integer> pool = new ArrayList<>();
            for (int i = 0; i < availableProcessors; i++) {
                if (i != mainServerCore) {
                    pool.add(i);
                }
            }
            Collections.shuffle(pool);
            int count = Math.min(RANDOM_CORE_COUNT.get(), pool.size());
            return new ArrayList<>(pool.subList(0, count));
        }

        List<Integer> cores = new ArrayList<>();
        for (String raw : TARGET_CORES.get()) {
            try {
                int coreId = Integer.parseInt(raw.trim());
                if (coreId >= 0 && coreId < availableProcessors && coreId != mainServerCore && !cores.contains(coreId)) {
                    cores.add(coreId);
                }
            } catch (NumberFormatException ignored) {}
        }
        return cores;
    }

    public static long getThreadTickIntervalMs() {
        int tps = Math.max(1, THREAD_TICK_RATE.get());
        return Math.max(1L, 1000L / tps);
    }
}
