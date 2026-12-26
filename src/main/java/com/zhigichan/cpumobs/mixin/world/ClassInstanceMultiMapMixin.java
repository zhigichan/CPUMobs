package com.zhigichan.cpumobs.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.util.ClassInstanceMultiMap;
import org.spongepowered.asm.mixin.Mixin;

import java.util.Collection;

@Mixin(value = ClassInstanceMultiMap.class, priority = 500)
public abstract class ClassInstanceMultiMapMixin<T> {

    @WrapMethod(method = "add")
    private synchronized boolean cpumobs$wrapAdd(T element, Operation<Boolean> original) {
        return original.call(element);
    }

    @WrapMethod(method = "remove")
    private synchronized boolean cpumobs$wrapRemove(Object element, Operation<Boolean> original) {
        return original.call(element);
    }

    @WrapMethod(method = "find")
    private synchronized <S> Collection<S> cpumobs$wrapFind(Class<S> type, Operation<Collection<S>> original) {
        return original.call(type);
    }
}
