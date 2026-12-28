package com.zhigichan.cpumobs.mixin.world;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
public abstract class EntityCallbacksMixin {

    @Inject(method = "onTickingStart(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void cpumobs$onEntityEnterTicking(Entity entity, CallbackInfo ci) {
        if (!(entity instanceof Player)
                && !(entity instanceof HangingEntity)
                && entity.level() instanceof ServerLevel serverLevel
                && ModConfig.isEntityAllowed(entity.getType())) {
            IParallelEntity parallelEntity = (IParallelEntity) entity;
            if (!parallelEntity.cpumobs$isParallelManaged()) {
                parallelEntity.cpumobs$setParallelManaged(true);
                ((IParallelWorld) serverLevel).cpumobs$getMobTable().allocate(entity);
                SpatialGrid.updateEntityCell(entity);
            }
        }
    }

    @Inject(method = "onTickingEnd(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void cpumobs$onEntityExitTicking(Entity entity, CallbackInfo ci) {
        SpatialGrid.removeEntity(entity);
        IParallelEntity parallelEntity = (IParallelEntity) entity;
        if (parallelEntity.cpumobs$isParallelManaged()) {
            int slotId = parallelEntity.cpumobs$getSlotId();
            if (slotId >= 0 && entity.level() instanceof ServerLevel serverLevel) {
                ((IParallelWorld) serverLevel).cpumobs$getMobTable().free(slotId);
            }
            parallelEntity.cpumobs$setParallelManaged(false);
            parallelEntity.cpumobs$setSlotId(-1);
        }
    }
}
