package com.zhigichan.cpumobs.mixin;

import com.zhigichan.cpumobs.engine.EntityChairData;
import com.zhigichan.cpumobs.parallel.core.ParallelWorldCache;
import com.zhigichan.cpumobs.engine.IParallelMob;
import com.zhigichan.cpumobs.thread.ChairPool;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


import javax.annotation.Nullable;

@Mixin(PrimedTnt.class)
public abstract class PrimedTntMixin extends Entity implements IParallelMob {
    @Shadow public abstract int getFuse();
    @Shadow public abstract void setFuse(int life);

    @Unique private int cpumobs$assignedCore = -1;
    @Unique private int cpumobs$chairIndex = -1;
    @Unique private EntityChairData cpumobs$myChair;

    protected PrimedTntMixin(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override
    public boolean cpumobs$assignToCore(int coreId) {
        if (this.level().isClientSide) return false;
        cpumobs$unseat();

        EntityChairData newChair = new EntityChairData(this.getId(), this.position(), this.getBoundingBox());
        newChair.minBuildHeight = this.level().getMinBuildHeight();
        newChair.maxBuildHeight = this.level().getMaxBuildHeight();
        newChair.stepHeight = 0.0F;
        newChair.isTnt = true;
        newChair.tntFuse = this.getFuse();
        Vec3 dm = this.getDeltaMovement();
        newChair.velX = dm.x;
        newChair.velY = dm.y;
        newChair.velZ = dm.z;
        newChair.onGroundFlag = this.onGround();
        newChair.needsPosSync = true;
        newChair.worldCache = ParallelWorldCache.getOrCreateDimension(this.level());
        newChair.gravity = 0.04;
        newChair.airDrag = 0.98;
        newChair.groundFriction = 0.70;
        newChair.airFriction = 0.98;


        int seat = ChairPool.seat(coreId, newChair);
        if (seat != -1) {
            this.cpumobs$assignedCore = coreId;
            this.cpumobs$chairIndex = seat;
            this.cpumobs$myChair = newChair;
            return true;
        }
        return false;
    }

    @Override
    public void cpumobs$unseat() {
        if (this.cpumobs$assignedCore != -1 && this.cpumobs$chairIndex != -1) {
            ChairPool.unseat(this.cpumobs$assignedCore, this.cpumobs$chairIndex);
            this.cpumobs$assignedCore = -1;
            this.cpumobs$chairIndex = -1;
            this.cpumobs$myChair = null;
        }
    }

    @Nullable
    @Override
    public EntityChairData cpumobs$getChair() {
        return this.cpumobs$myChair;
    }

    @Override
    public int cpumobs$getAssignedCore() {
        return this.cpumobs$assignedCore;
    }

    @Override
    public int cpumobs$getChairIndex() {
        return this.cpumobs$chairIndex;
    }

    @Override
    public void cpumobs$serverBridgeTick() {


        if (this.cpumobs$myChair == null) return;

        if (this.cpumobs$myChair.tntExplodePending) {
            this.cpumobs$myChair.tntExplodePending = false;
            cpumobs$unseat();
            this.discard();
            return;
        }

        int workerFuse = this.cpumobs$myChair.tntFuse;
        if (this.getFuse() != workerFuse) {
            this.setFuse(workerFuse);
        }

        if (this.cpumobs$myChair.needsPosSync) {
            this.cpumobs$myChair.needsPosSync = false;
            this.xo = this.getX();
            this.yo = this.getY();
            this.zo = this.getZ();
            Vec3 target = this.cpumobs$myChair.nextPos;
            this.setPos(target.x, target.y, target.z);
            this.setDeltaMovement(this.cpumobs$myChair.velX, this.cpumobs$myChair.velY, this.cpumobs$myChair.velZ);

            int newSecX = ((int) Math.floor(target.x)) >> 4;
            int newSecZ = ((int) Math.floor(target.z)) >> 4;
        }
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void cpumobs$onReadNbt(CompoundTag compound, CallbackInfo ci) {
        if (!this.level().isClientSide && this.cpumobs$myChair != null) {
            this.cpumobs$myChair.tntFuse = this.getFuse();
        }
    }
}
