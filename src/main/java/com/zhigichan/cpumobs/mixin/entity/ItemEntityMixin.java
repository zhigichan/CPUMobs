package com.zhigichan.cpumobs.mixin.entity;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.compat.CompatBridge;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.engine.BuoyancySolver;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Mixin(ItemEntity.class)
public abstract class ItemEntityMixin extends Entity {

    public ItemEntityMixin(EntityType<?> entityType, Level level) {
        super(entityType, level);
    }

    @Shadow private int age;
    @Shadow @Nullable private UUID target;
    @Shadow public abstract ItemStack getItem();
    @Shadow protected abstract boolean isMergable();

    @Unique
    private static boolean cpumobs$isWorker(ItemEntity self) {
        Level lvl = self.level();
        if (lvl.isClientSide) return false;
        MinecraftServer server = lvl.getServer();
        return server != null && Thread.currentThread() != server.getRunningThread();
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/item/ItemEntity;applyGravity()V"
            )
    )
    private void cpumobs$redirectItemApplyGravity(ItemEntity self) {
        Level lvl = self.level();
        if (lvl.isClientSide) {
            if (ModConfig.SERVER_SPEC.isLoaded()
                    && ModConfig.ENABLE_ASYNC_MOBS.get()
                    && ModConfig.isEntityAllowed(self.getType())
                    && BuoyancySolver.handleSurfaceGravity(self, ModConfig.ENABLE_CALM_ITEM_BUOYANCY.get())) {
                return;
            }
            this.applyGravity();
            return;
        }

        if (cpumobs$isWorker(self)
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()) {
            if (self.onGround() && !self.isNoGravity() && !self.isInWater() && !self.isInLava()) {
                Vec3 dm = self.getDeltaMovement();
                if (dm.x == 0.0 && dm.z == 0.0 && Double.compare(dm.y, 0.0) <= 0 && Double.compare(dm.y, -0.04) == 1) {
                    self.setDeltaMovement(0.0, -0.04, 0.0);
                    return;
                }
            }
            if (BuoyancySolver.handleSurfaceGravity(self, ModConfig.ENABLE_CALM_ITEM_BUOYANCY.get())) {
                return;
            }
        }
        this.applyGravity();
    }

    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/item/ItemEntity;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"
            )
    )
    private void cpumobs$skipWorkerMoveOnContraption(ItemEntity self, net.minecraft.world.entity.MoverType type, Vec3 pos) {
        if (cpumobs$isWorker(self)
                && ModConfig.ENABLE_ASYNC_MOBS.get()
                && ((IParallelEntity) self).cpumobs$isParallelManaged()
                && pos.x == 0.0 && pos.z == 0.0
                && CompatBridge.isOnMovingContraption(self)) {
            return;
        }
        self.move(type, pos);
    }


    @Inject(method = "mergeWithNeighbours", at = @At("HEAD"), cancellable = true)
    private void cpumobs$safeSpatialItemMerge(CallbackInfo ci) {
        ItemEntity self = (ItemEntity) (Object) this;
        if (!cpumobs$isWorker(self)) return;

        ci.cancel();

        if (!self.isAlive() || !this.isMergable()) return;

        SpatialGrid.updateEntityCell(self);
        ItemStack myStack = this.getItem();
        if (myStack.getCount() >= myStack.getMaxStackSize()) return;

        AABB box = self.getBoundingBox().inflate(0.5, 0.0, 0.5);
        Level lvl = self.level();
        int dimHash = lvl.dimension().location().hashCode();
        int minCx = SpatialGrid.minCell(box.minX);
        int maxCx = SpatialGrid.maxCell(box.maxX);
        int minCy = SpatialGrid.minCell(box.minY);
        int maxCy = SpatialGrid.maxCell(box.maxY);
        int minCz = SpatialGrid.minCell(box.minZ);
        int maxCz = SpatialGrid.maxCell(box.maxZ);

        for (int cy = minCy; cy != maxCy + 1; cy++) {
            for (int cz = minCz; cz != maxCz + 1; cz++) {
                for (int cx = minCx; cx != maxCx + 1; cx++) {
                    List<Entity> cell = SpatialGrid.getCell(SpatialGrid.packKey(dimHash, cx, cy, cz));
                    if (cell == null) continue;
                    for (Entity e : cell) {
                        if (e == self || !(e instanceof ItemEntity other) || !other.isAlive()) {
                            continue;
                        }
                        if (other.getAge() < this.age || (other.getAge() == this.age && other.getId() < self.getId())) {
                            continue;
                        }
                        if (!Objects.equals(this.target, other.getTarget())) continue;
                        if (box.intersects(other.getBoundingBox()) && ItemEntity.areMergable(myStack, other.getItem())) {
                            ParallelEventQueues.ITEM_MERGES.offer(
                                    new ParallelEventQueues.ItemMergeTask(lvl.dimension(), other.getId(), self.getId())
                            );
                            return;
                        }
                    }
                }
            }
        }
    }
}
