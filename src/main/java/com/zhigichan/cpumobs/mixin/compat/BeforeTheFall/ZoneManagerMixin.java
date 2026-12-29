package com.zhigichan.cpumobs.mixin.compat.BeforeTheFall;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Pseudo
@Mixin(targets = "ru.artem.radiation.shelter.ZoneManager", remap = false)
public abstract class ZoneManagerMixin {

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void cpumobs$makeStaticMapsSafe(CallbackInfo ci) {
        try {
            Class<?> clazz = Class.forName("ru.artem.radiation.shelter.ZoneManager");
            for (Field f : clazz.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    Object val = f.get(null);
                    if (val instanceof Map<?, ?> map && !(val instanceof ConcurrentHashMap)) {
                        f.set(null, new ConcurrentHashMap<>(map));
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void cpumobs$makeInstanceFieldsSafe(CallbackInfo ci) {
        try {
            for (Field f : this.getClass().getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    Object val = f.get(this);
                    if (val instanceof Long2ObjectMap<?> lMap) {
                        f.set(this, Long2ObjectMaps.synchronize((Long2ObjectMap<Object>) lMap));
                    } else if (val instanceof Map<?, ?> map && !(val instanceof ConcurrentHashMap)) {
                        f.set(this, new ConcurrentHashMap<>(map));
                    } else if (val instanceof List<?> list && !(val instanceof CopyOnWriteArrayList)) {
                        f.set(this, new CopyOnWriteArrayList<>(list));
                    }
                }
            }
        } catch (Throwable ignored) {}
    }
}
