package com.zhigichan.cpumobs.engine;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class WorldEntityRegistry {
    public static final Set<LivingEntity> VANILLA_LIVING = ConcurrentHashMap.newKeySet();
    public static final Set<ServerPlayer> PLAYERS = ConcurrentHashMap.newKeySet();

    public static void onEntityJoin(Entity entity) {
        if (entity instanceof IParallelMob) {
            return; // Все параллельные мобы обрабатываются в ChairPool
        }
        if (entity instanceof ServerPlayer player) {
            PLAYERS.add(player);
            VANILLA_LIVING.add(player);
        } else if (entity instanceof LivingEntity living) {
            VANILLA_LIVING.add(living);
        }
    }

    public static void onEntityLeave(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            PLAYERS.remove(player);
            VANILLA_LIVING.remove(player);
        } else if (entity instanceof LivingEntity living) {
            VANILLA_LIVING.remove(living);
        }
    }

    public static void clear() {
        VANILLA_LIVING.clear();
        PLAYERS.clear();
    }
}
