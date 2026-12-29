package com.zhigichan.cpumobs.mixin.compat.BeforeTheFall;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Pseudo
@Mixin(targets = "ru.artem.radiation.apocalypse.AnimalHealth", remap = false)
public abstract class AnimalHealthMixin {

    @Inject(method = "<clinit>", at = @At("RETURN"), remap = false)
    private static void cpumobs$makeAirThreadSafe(CallbackInfo ci) {
        try {
            Class<?> clazz = Class.forName("ru.artem.radiation.apocalypse.AnimalHealth");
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
}
