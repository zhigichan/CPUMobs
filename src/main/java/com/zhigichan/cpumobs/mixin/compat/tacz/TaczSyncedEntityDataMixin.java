package com.zhigichan.cpumobs.mixin.compat.tacz;

import com.tacz.guns.entity.sync.core.DataHolder;
import com.tacz.guns.entity.sync.core.SyncedDataKey;
import com.tacz.guns.entity.sync.core.SyncedEntityData;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Mixin(value = SyncedEntityData.class, remap = false)
public abstract class TaczSyncedEntityDataMixin {

    @Shadow @Final private Set<SyncedDataKey<?, ?>> registeredDataKeys;
    @Shadow private volatile boolean dirty;
    @Shadow @Nullable public abstract DataHolder getDataHolder(Entity entity);

    @Unique
    private final Set<Entity> cpumobs$concurrentDirtyEntities = ConcurrentHashMap.newKeySet();

    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private <E extends Entity, T> void cpumobs$threadSafeSet(E entity, SyncedDataKey<?, ?> key, T value, CallbackInfo ci) {
        if (!this.registeredDataKeys.contains(key)) {
            return; // Пусть оригинальный метод выбросит понятное исключение
        }
        DataHolder holder = this.getDataHolder(entity);
        if (holder != null && holder.set(entity, key, value) && !entity.level().isClientSide()) {
            this.cpumobs$concurrentDirtyEntities.add(entity);
            this.dirty = true;
        }
        ci.cancel();
    }

    @Inject(method = "getDirtyEntities", at = @At("HEAD"), cancellable = true)
    private void cpumobs$threadSafeGetDirtyEntities(CallbackInfoReturnable<List<Entity>> cir) {
        if (this.cpumobs$concurrentDirtyEntities.isEmpty()) {
            cir.setReturnValue(new ArrayList<>());
            return;
        }
        List<Entity> snapshot = new ArrayList<>(this.cpumobs$concurrentDirtyEntities);
        this.cpumobs$concurrentDirtyEntities.clear();
        cir.setReturnValue(snapshot);
    }
}
