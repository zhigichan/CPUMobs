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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
    public static final ModConfigSpec.ConfigValue<List<? extends String>> EXCLUDED_ENTITIES;

    public static final ModConfigSpec.BooleanValue SMART_VILLAGER_POINT;
    public static final ModConfigSpec.BooleanValue ENABLE_ASYNC_MOBS;
    public static final ModConfigSpec.BooleanValue FORCE_MAIN_THREAD_PHYSICS;
    public static final ModConfigSpec.BooleanValue ENABLE_PARALLEL_SPAWNER;
    public static final ModConfigSpec.BooleanValue ENABLE_PARALLEL_PATHFINDER;
    public static final ModConfigSpec.BooleanValue ENABLE_SPREAD_MOVEMENT;
    public static final ModConfigSpec.BooleanValue ENABLE_BLOCK_PUSH_OUT;
    public static final ModConfigSpec.BooleanValue ENABLE_CALM_ITEM_BUOYANCY;
    public static final ModConfigSpec.EnumValue<com.zhigichan.cpumobs.world.ImpulseExplosionSolver.ExplosionMode> EXPLOSION_MODE;

    // Секция настроек расталкивания хитбоксов (Hitbox Push Settings)
    public static final ModConfigSpec.BooleanValue ENABLE_CROWD_PUSH;
    public static final ModConfigSpec.IntValue PUSH_TICK_INTERVAL;
    public static final ModConfigSpec.IntValue MAX_PUSH_NEIGHBORS;
    public static final ModConfigSpec.IntValue MAX_CRAMMING_CHECK_NEIGHBORS;
    public static final ModConfigSpec.DoubleValue PUSH_IMPULSE_SCALE;
    public static final ModConfigSpec.DoubleValue MIN_PENETRATION_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue MAX_PENETRATION_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue MAX_TOTAL_PUSH_SPEED;
    public static final ModConfigSpec.BooleanValue ENABLE_CROWD_CRAMMING;

    private static final Map<EntityType<?>, Boolean> ALLOWED_CACHE = new ConcurrentHashMap<>();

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

        FORCE_MAIN_THREAD_PHYSICS = BUILDER
                .comment("Выполнять физику движения и столкновений (travel) на основном потоке сервера при сохранении ИИ и поиска пути в рабочих потоках (повышает плавность при перегрузке воркеров и совместимость с физическими модами, но снижает лимит мобов).")
                .define("force_main_thread_physics", false);

        SMART_VILLAGER_POINT = BUILDER
                .comment("Умный выбор точки подхода жителей к рабочим станкам (как у пчёл к улью: ближайшая свободная клетка пола без запрыгивания на станок).")
                .define("smart_villager_point", true);


        PARALLEL_ENTITIES = BUILDER
                .comment("Белый список сущностей для многопоточной обработки. Поддерживает '*' (все подходящие мобы и предметы), маски модов ('modid:*') и точные ID ('minecraft:zombie').")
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
                                "minecraft:tnt",
                                "minecraft:item"
                        ),
                        () -> "minecraft:zombie",
                        obj -> obj instanceof String
                );

        EXCLUDED_ENTITIES = BUILDER
                .comment("Чёрный список сущностей (высший приоритет — эти сущности ВСЕГДА остаются на главном потоке, даже если в parallel_entities указано '*'). Поддерживает 'modid:*' и точный ID.")
                .defineListAllowEmpty(
                        "excluded_entities",
                        Arrays.asList(
                                "minecraft:ender_dragon",
                                "minecraft:wither",
                                "minecraft:warden",
                                "create:*",
                                "sable:*"
                        ),
                        () -> "minecraft:ender_dragon",
                        obj -> obj instanceof String
                );

        ENABLE_CALM_ITEM_BUOYANCY = BUILDER
                .comment("Экономичная физика всплытия предметов: стабилизирует предмет на поверхности воды без бесконечных прыжков (false = ванильная физика).")
                .define("enable_calm_item_buoyancy", true);

        EXPLOSION_MODE = BUILDER
                .comment("Режим многопоточного расчёта взрывов: RADIAL (быстрый направленный сферический), VANILLA (1352 ванильных луча в рабочем потоке).")
                .defineEnum("explosion_mode", com.zhigichan.cpumobs.world.ImpulseExplosionSolver.ExplosionMode.RADIAL);

        BUILDER.pop();

        BUILDER.push("Hitbox Push Settings");

        ENABLE_CROWD_PUSH = BUILDER
                .comment("Включить многопоточное расталкивание хитбоксов между сущностями (false = мобы проходят сквозь друг друга без нагрузки на CPU).")
                .define("enable_crowd_push", true);

        PUSH_TICK_INTERVAL = BUILDER
                .comment("Интервал расчёта расталкивания в тиках (1 = каждый тик как в ванили, 2 = раз в 2 тика с экономией 2x CPU, 4 = для огромных толп).")
                .defineInRange("push_tick_interval", 2, 1, 10);

        MAX_PUSH_NEIGHBORS = BUILDER
                .comment("Максимальное количество пересекающихся соседей, от которых суммируется импульс выталкивания за один расчёт.")
                .defineInRange("max_push_neighbors", 8, 1, 32);

        MAX_CRAMMING_CHECK_NEIGHBORS = BUILDER
                .comment("Максимальное количество проверяемых соседей для подсчёта удушья (должно быть больше игрового правила maxEntityCramming = 24).")
                .defineInRange("max_cramming_check_neighbors", 26, 4, 64);

        PUSH_IMPULSE_SCALE = BUILDER
                .comment("Базовый множитель силы расталкивания (при увеличении push_tick_interval рекомендуется пропорционально поднимать силу).")
                .defineInRange("push_impulse_scale", 1.6, 0.1, 5.0);
        MIN_PENETRATION_MULTIPLIER = BUILDER
                .comment("Минимальный коэффициент выталкивания при лёгком касании краями хитбоксов.")
                .defineInRange("min_penetration_multiplier", 1.0, 0.1, 2.0);
        MAX_PENETRATION_MULTIPLIER = BUILDER
                .comment("Максимальный коэффициент усиления выталкивания при глубоком проникновении мобов друг в друга.")
                .defineInRange("max_penetration_multiplier", 1.6, 1.0, 8.0);
        MAX_TOTAL_PUSH_SPEED = BUILDER
                .comment("Максимальная суммарная скорость выталкивания за один тик (в блоках/тик), предотвращающая резкое выстреливание мобов из толпы.")
                .defineInRange("max_total_push_speed", 0.24, 0.05, 1.5);
        ENABLE_CROWD_CRAMMING = BUILDER
                .comment("Включить ванильный урон от удушья (maxEntityCramming), если в одной точке скопилось слишком много мобов.")
                .define("enable_crowd_cramming", true);
        BUILDER.pop();
        SERVER_SPEC = BUILDER.build();
    }
    public static List parseCores() {
        int availableProcessors = Runtime.getRuntime().availableProcessors();
        int mainServerCore = PROTECT_MAIN_SERVER_THREAD.get() ? CoreAffinityBinder.getCurrentProcessorCore() : -1;
        if (RANDOM_CORE_SELECTION.get()) {
            List pool = new ArrayList<>();
            for (int i = 0; i < availableProcessors; i++) {
                if (i != mainServerCore) pool.add(i);
            }
            Collections.shuffle(pool);
            int count = Math.min(RANDOM_CORE_COUNT.get(), pool.size());
            return new ArrayList<>(pool.subList(0, count));
        }
        List cores = new ArrayList<>();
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
    public static void clearEntityFilterCache() {
        ALLOWED_CACHE.clear();
    }
    private static boolean matchesPatternList(ResourceLocation key, List<? extends String> patterns) {
        String fullId = key.toString();
        String namespaceWildcard = key.getNamespace() + ":*";
        for (int i = 0; i != patterns.size(); i++) {
            String raw = patterns.get(i);
            if (raw == null) continue;
            String p = raw.trim();
            if (p.isEmpty()) continue;

            if (p.equals("*:*") || p.equals("*") || p.equals(fullId) || p.equals(namespaceWildcard)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isEntityAllowed(EntityType<?> type) {
        if (!SERVER_SPEC.isLoaded()) return false;
        if (!ENABLE_ASYNC_MOBS.get() || type == null || type == EntityType.PLAYER) return false;
        return ALLOWED_CACHE.computeIfAbsent(type, t -> {
            ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(t);
            if (key == null) return false;
            if (matchesPatternList(key, EXCLUDED_ENTITIES.get())) {
                return false;
            }
            return matchesPatternList(key, PARALLEL_ENTITIES.get());
        });
    }
}