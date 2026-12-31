package com.zhigichan.cpumobs.mixin.entity;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.core.FastThreadSafeRandom;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;
import java.util.List;

@Mixin(value = Entity.class, priority = 2000)
public abstract class EntityMixin implements IParallelEntity {

    @Shadow @Final @Mutable protected RandomSource random;
    @Shadow public abstract void setPosRaw(double x, double y, double z);
    @Shadow public abstract void setBoundingBox(AABB bb);
    @Shadow protected abstract AABB makeBoundingBox();
    @Shadow protected boolean isInsidePortal;
    @Shadow protected abstract void handleNetherPortal();

    @Unique
    private volatile Object cpumobs$serverEntity = null;

    @Override
    public Object cpumobs$getServerEntity() {
        return this.cpumobs$serverEntity;
    }

    @Override
    public void cpumobs$setServerEntity(Object serverEntity) {
        this.cpumobs$serverEntity = serverEntity;
    }

    @Unique
    private boolean cpumobs$parallelManaged = false;

    @Unique
    private int cpumobs$slotId = -1;

    @Unique
    private long cpumobs$gridKey = Long.MIN_VALUE;

    @Unique
    private volatile boolean cpumobs$sectionDirty = false;

    @Unique
    private volatile boolean cpumobs$asyncRemoved = false;

    @Override
    public boolean cpumobs$isParallelManaged() {
        return this.cpumobs$parallelManaged;
    }

    @Override
    public void cpumobs$setParallelManaged(boolean managed) {
        this.cpumobs$parallelManaged = managed;
        if (managed) {
            this.random = FastThreadSafeRandom.INSTANCE;
        }
    }

    @Override
    public int cpumobs$getSlotId() {
        return this.cpumobs$slotId;
    }

    @Override
    public void cpumobs$setSlotId(int slotId) {
        this.cpumobs$slotId = slotId;
    }

    @Override
    public long cpumobs$getGridKey() {
        return this.cpumobs$gridKey;
    }

    @Override
    public void cpumobs$setGridKey(long gridKey) {
        this.cpumobs$gridKey = gridKey;
    }

    @Override
    public boolean cpumobs$tryMarkSectionDirty() {
        if (!this.cpumobs$sectionDirty) {
            this.cpumobs$sectionDirty = true;
            return true;
        }
        return false;
    }

    @Override
    public void cpumobs$clearSectionDirty() {
        this.cpumobs$sectionDirty = false;
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(
            method = "collide",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;getEntityCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"
            )
    )
    private List<VoxelShape> cpumobs$fastLockFreeEntityCollisions(
            Level level,
            @Nullable Entity entity,
            AABB box,
            com.llamalad7.mixinextras.injector.wrapoperation.Operation<List<VoxelShape>> original
    ) {
        if (!level.isClientSide
                && level.getServer() != null
                && Thread.currentThread() != level.getServer().getRunningThread()
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && entity != null) {
            List<VoxelShape> colliders = WorldBlockCache.queryHardColliders(entity, box);
            return com.zhigichan.cpumobs.compat.CreateCompat.appendContraptionColliders(entity, box, colliders);
        }
        return original.call(level, entity, box);
    }

    @Redirect(
            method = "*",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/entity/EntityInLevelCallback;onMove()V"
            )
    )
    private void cpumobs$safeAsyncCallbackOnMove(EntityInLevelCallback callback) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread()) {
            if (this.cpumobs$tryMarkSectionDirty()) {
                ParallelEventQueues.MOVES.offer(
                        new ParallelEventQueues.MoveTask(self.level().dimension(), self.getId(), self.getX(), self.getY(), self.getZ())
                );
            }
            return;
        }
        callback.onMove();
    }

    @Inject(method = "setPos(DDD)V", at = @At("HEAD"), cancellable = true)
    private void cpumobs$asyncSafeSetPos(double x, double y, double z, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread()) {
            int oldSecX = Math.floorDiv((int) Math.floor(self.getX()), 16);
            int oldSecY = Math.floorDiv((int) Math.floor(self.getY()), 16);
            int oldSecZ = Math.floorDiv((int) Math.floor(self.getZ()), 16);
            this.setPosRaw(x, y, z);
            this.setBoundingBox(this.makeBoundingBox());
            int newSecX = Math.floorDiv((int) Math.floor(x), 16);
            int newSecY = Math.floorDiv((int) Math.floor(y), 16);
            int newSecZ = Math.floorDiv((int) Math.floor(z), 16);
            if ((oldSecX != newSecX || oldSecY != newSecY || oldSecZ != newSecZ) && this.cpumobs$tryMarkSectionDirty()) {
                ParallelEventQueues.MOVES.offer(
                        new ParallelEventQueues.MoveTask(self.level().dimension(), self.getId(), x, y, z)
                );
            }
            ci.cancel();
        }
    }

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void cpumobs$safeAsyncRemove(Entity.RemovalReason reason, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        SpatialGrid.removeEntity(self);

        if (!self.level().isClientSide && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread()) {
            if (this.cpumobs$asyncRemoved) {
                ci.cancel();
                return;
            }
            this.cpumobs$asyncRemoved = true;

            int slot = this.cpumobs$slotId;
            if (0 <= slot && self.level() instanceof IParallelWorld pw) {
                pw.cpumobs$getMobTable().free(slot);
            }
            this.cpumobs$parallelManaged = false;
            this.cpumobs$slotId = -1;

            ParallelEventQueues.REMOVALS.offer(
                    new ParallelEventQueues.RemovalTask(self.level().dimension(), self.getId())
            );
            ci.cancel();
        }
    }

    @Inject(method = "handleNetherPortal", at = @At("HEAD"), cancellable = true)
    private void cpumobs$safeAsyncHandleNetherPortal(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide && self.level().getServer() != null
                && Thread.currentThread() != self.level().getServer().getRunningThread()) {
            if (this.isInsidePortal) {
                self.level().getServer().execute(this::handleNetherPortal);
            }
            ci.cancel();
        }
    }
}
