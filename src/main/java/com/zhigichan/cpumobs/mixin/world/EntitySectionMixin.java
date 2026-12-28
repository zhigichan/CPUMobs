package com.zhigichan.cpumobs.mixin.world;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;

import java.util.stream.Stream;

@Mixin(EntitySection.class)
public abstract class EntitySectionMixin<T extends EntityAccess> {

    @WrapMethod(method = "add")
    private synchronized void cpumobs$wrapAdd(T entity, Operation<Void> original) {
        original.call(entity);
    }

    @WrapMethod(method = "remove")
    private synchronized boolean cpumobs$wrapRemove(T entity, Operation<Boolean> original) {
        return original.call(entity);
    }

    @WrapMethod(method = "getEntities()Ljava/util/stream/Stream;")
    private synchronized Stream<T> cpumobs$wrapGetEntitiesStream(Operation<Stream<T>> original) {
        return original.call().toList().stream();
    }

    @WrapMethod(method = "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;")
    private synchronized AbortableIterationConsumer.Continuation cpumobs$wrapGetEntitiesAABB(
            AABB bounds,
            AbortableIterationConsumer<T> consumer,
            Operation<AbortableIterationConsumer.Continuation> original
    ) {
        return original.call(bounds, consumer);
    }

    @WrapMethod(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;")
    private synchronized <U extends T> AbortableIterationConsumer.Continuation cpumobs$wrapGetEntitiesTyped(
            EntityTypeTest<T, U> test,
            AABB bounds,
            AbortableIterationConsumer<? super U> consumer,
            Operation<AbortableIterationConsumer.Continuation> original
    ) {
        return original.call(test, bounds, consumer);
    }
}
