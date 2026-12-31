package com.zhigichan.cpumobs.compat;

import com.zhigichan.cpumobs.compat.sable.SableCompatImpl;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;

public final class SableCompat {

    public static final boolean IS_LOADED = ModList.get().isLoaded("sable");

    private SableCompat() {}

    public static boolean isTrackingSubLevel(Entity entity) {
        return IS_LOADED && SableCompatImpl.isTrackingSubLevel(entity);
    }

    public static boolean hasActiveSubLevel(Entity entity) {
        return IS_LOADED && SableCompatImpl.getActiveSubLevel(entity) != null;
    }

    public static void warmSubLevelAround(ServerLevel level, Entity entity) {
        if (IS_LOADED) {
            SableCompatImpl.warmSubLevelAround(level, entity);
        }
    }

    public static boolean isSteppingPhysics() {
        return IS_LOADED && SableCompatImpl.isSteppingPhysics();
    }
}
