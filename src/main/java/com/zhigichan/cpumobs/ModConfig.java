package com.zhigichan.cpumobs;

import com.zhigichan.cpumobs.thread.CoreAffinityBinder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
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
    public static final ModConfigSpec.BooleanValue ENABLE_DEBUG_LOGS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> PARALLEL_ENTITIES;

    public static final ModConfigSpec.BooleanValue ENABLE_ASYNC_MOBS;
    public static final ModConfigSpec.BooleanValue ENABLE_PARALLEL_SPAWNER;
    public static final ModConfigSpec.BooleanValue ENABLE_PARALLEL_PATHFINDER;
    public static final ModConfigSpec.BooleanValue ENABLE_SPREAD_MOVEMENT;
    public static final ModConfigSpec.BooleanValue ENABLE_BLOCK_PUSH_OUT;

    static {
        BUILDER.push("CpuMobs Core Settings");

        ENABLE_ASYNC_MOBS = BUILDER
                .comment("Главный рубильник многопоточности сущностей (false = все мобы из списка тикают по-ванильному без удаления из списка).")
                .define("enable_async_mobs", true);

        ENABLE_PARALLEL_SPAWNER = BUILDER
                .comment("Распределённый поиск точек натурального спавна в рабочих потоках (false = стандартный спавн на главном потоке).")
                .define("enable_parallel_spawner", true);

        ENABLE_PARALLEL_PATHFINDER = BUILDER
                .comment("Использовать быстрый многопоточный поиск пути для наземных мобов (false = штатный поиск пути Minecraft).")
                .define("enable_parallel_pathfinder", true);

        ENABLE_SPREAD_MOVEMENT = BUILDER
                .comment("Размазывание наземного перемещения на 2 тика с компенсацией импульса (отключите для полной совместимости с движущимися конструкциями Create).")
                .define("enable_spread_movement", true);

        ENABLE_BLOCK_PUSH_OUT = BUILDER
                .comment("Включить умное выталкивание застрявших мобов из цельных блоков (BlockPushSolver).")
                .define("enable_block_push_out", true);

        RANDOM_CORE_SELECTION = BUILDER
                .comment("Автоматический случайный выбор ядер CPU вместо ручного списка target_cores.")
                .define("random_core_selection", false);

        RANDOM_CORE_COUNT = BUILDER
                .comment("Количество случайных ядер (если random_core_selection = true).")
                .defineInRange("random_core_count", 4, 1, 64);

        TARGET_CORES = BUILDER
                .comment("Ручной список номеров ядер CPU.")
                .defineListAllowEmpty("target_cores", Arrays.asList("2", "3", "4", "5"), () -> "2", obj -> obj instanceof String);

        PROTECT_MAIN_SERVER_THREAD = BUILDER
                .comment("Автоматически исключать ядро, на котором работает главный поток сервера.")
                .define("protect_main_server_thread", true);

        THREAD_TICK_RATE = BUILDER
                .comment("Частота тиков рабочих потоков (TPS). Рекомендуется 20 для точного совпадения со скоростью мира.")
                .defineInRange("thread_tick_rate", 20, 1, 100);

        ENABLE_DEBUG_LOGS = BUILDER
                .comment("Включить запись отладочных логов потоков в файл logs/cpumobs-threads.log.")
                .define("enable_debug_logs", false);

        PARALLEL_ENTITIES = BUILDER
                .comment("Список типов сущностей, которые передаются в многопоточную обработку.")
                .defineListAllowEmpty(
                        "parallel_entities",
                        Arrays.asList(
                                "minecraft:zombie",
                                "minecraft:husk",
                                "minecraft:drowned",
                                "minecraft:zombie_villager",
                                "minecraft:creeper",
                                "minecraft:skeleton",
                                "minecraft:stray",
                                "minecraft:bogged",
                                "minecraft:spider",
                                "minecraft:cave_spider",
                                "minecraft:slime",
                                "minecraft:magma_cube",
                                "minecraft:phantom",
                                "minecraft:cow",
                                "minecraft:mooshroom",
                                "minecraft:sheep",
                                "minecraft:pig",
                                "minecraft:chicken",
                                "minecraft:sniffer",
                                "minecraft:villager",
                                "minecraft:iron_golem",
                                "minecraft:tnt"
                        ),
                        () -> "minecraft:zombie",
                        obj -> obj instanceof String
                );

        BUILDER.pop();
        SERVER_SPEC = BUILDER.build();
    }

    public static List<Integer> parseCores() {
        int availableProcessors = Runtime.getRuntime().availableProcessors();
        int mainServerCore = PROTECT_MAIN_SERVER_THREAD.get() ? CoreAffinityBinder.getCurrentProcessorCore() : -1;

        if (RANDOM_CORE_SELECTION.get()) {
            List<Integer> pool = new ArrayList<>();
            for (int i = 0; i < availableProcessors; i++) {
                if (i != mainServerCore) pool.add(i);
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

    public static boolean isEntityAllowed(EntityType<?> type) {
        if (!ENABLE_ASYNC_MOBS.get()) return false;
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        return key != null && PARALLEL_ENTITIES.get().contains(key.toString());
    }
}
