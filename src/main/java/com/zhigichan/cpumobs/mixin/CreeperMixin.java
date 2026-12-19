package com.zhigichan.cpumobs.mixin;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.IParallelMob;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelCreeperBrain;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelLivingTicker;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldCache;
import com.zhigichan.cpumobs.debug.EntityDebugTag;
import com.zhigichan.cpumobs.thread.ChairPool;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.goat.Goat;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

@Mixin(Creeper.class)
public abstract class CreeperMixin extends Monster implements IParallelMob {
    @Shadow private int swell;
    @Shadow private int maxSwell;
    @Shadow private int explosionRadius;

    @Shadow public abstract boolean isPowered();
    @Shadow public abstract boolean isIgnited();
    @Shadow public abstract int getSwellDir();
    @Shadow public abstract void setSwellDir(int state);
    @Shadow protected abstract void spawnLingeringCloud();

    @Unique private int cpumobs$assignedCore = -1;
    @Unique private int cpumobs$chairIndex = -1;
    @Unique private EntityChairData cpumobs$myChair;

    protected CreeperMixin(EntityType<? extends Monster> type, Level level) {
        super(type, level);
    }

    @Override
    public boolean cpumobs$assignToCore(int coreId) {
        if (this.level().isClientSide) return false;
        cpumobs$unseat();

        EntityChairData newChair = new EntityChairData(
                this.getId(),
                this.position(),
                this.getBoundingBox()
        );
        newChair.minBuildHeight = this.level().getMinBuildHeight();
        newChair.maxBuildHeight = this.level().getMaxBuildHeight();
        newChair.stepHeight = (float) this.getAttributeValue(Attributes.STEP_HEIGHT);
        newChair.onGroundFlag = this.onGround();
        newChair.needsPosSync = true;
        newChair.worldCache = ParallelWorldCache.getOrCreateDimension(this.level());

        int seat = ChairPool.seat(coreId, newChair);
        if (seat != -1) {
            this.cpumobs$assignedCore = coreId;
            this.cpumobs$chairIndex = seat;
            this.cpumobs$myChair = newChair;

            double speed = this.getAttributeValue(Attributes.MOVEMENT_SPEED);
            newChair.movementSpeed = speed;
            newChair.hasActiveEffects = !this.getActiveEffects().isEmpty();

            ParallelCreeperBrain creeperBrain = new ParallelCreeperBrain(this.cpumobs$myChair, speed);
            creeperBrain.ctx.maxSwell = this.maxSwell;
            creeperBrain.ctx.explosionRadius = this.explosionRadius;
            creeperBrain.ctx.isPowered = this.isPowered();
            creeperBrain.ctx.isIgnited = this.isIgnited();
            this.cpumobs$myChair.creeperBrain = creeperBrain;

            if (ModConfig.ENABLE_DEBUG_TAGS.get()) {
                EntityDebugTag.update(this, this.cpumobs$assignedCore, this.cpumobs$chairIndex, this.cpumobs$myChair);
            }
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
        if (this.invulnerableTime > 0) this.invulnerableTime--;

        if (this.hurtTime > 0) this.hurtTime--;
        if (this.swinging || this.swingTime > 0) {
            this.updateSwingTime();
        }

        if (this.isDeadOrDying()) {
            if (this.deathTime == 0) {
                if (this.cpumobs$myChair != null) {
                    this.cpumobs$myChair.isDead = true;
                }
                this.level().broadcastEntityEvent(this, (byte) 3);
            }

            if (this.cpumobs$myChair != null) {
                cpumobs$syncPositionFast();
            }

            this.deathTime++;
            if (this.deathTime >= 20) {
                cpumobs$unseat();
                this.remove(RemovalReason.KILLED);
            }
            return;
        }

        if (this.cpumobs$myChair == null || this.cpumobs$myChair.creeperBrain == null) {
            return;
        }

        if (this.cpumobs$myChair.tickEffectsPending) {
            this.cpumobs$myChair.tickEffectsPending = false;
            this.tickEffects();
            if (this.getActiveEffects().isEmpty()) {
                this.cpumobs$myChair.hasActiveEffects = false;
            }
        }

        var ctx = this.cpumobs$myChair.creeperBrain.ctx;

        if (ctx.despawnPending && !this.hasCustomName()) {
            ctx.despawnPending = false;
            cpumobs$unseat();
            this.discard();
            return;
        }

        float expDmg = this.cpumobs$myChair.pendingExplosionDamage;
        if (expDmg > 0.0F) {
            this.cpumobs$myChair.pendingExplosionDamage = 0.0F;
            Entity expSource = this.level().getEntity(this.cpumobs$myChair.lastExplosionSourceId);
            this.hurt(Explosion.getDefaultDamageSource(this.level(), expSource), expDmg);
            if (!this.isAlive()) return;
        }

        int victimId = this.cpumobs$myChair.attackTargetReadyId;
        if (victimId != -1) {
            this.cpumobs$myChair.attackTargetReadyId = -1;
            Entity victim = this.level().getEntity(victimId);
            if (victim instanceof LivingEntity livingVictim && livingVictim.isAlive()) {
                this.swing(InteractionHand.MAIN_HAND);
                livingVictim.hurt(
                        this.damageSources().mobAttack(this),
                        (float) this.getAttributeValue(Attributes.ATTACK_DAMAGE)
                );
            }
        }

        this.setYRot(this.cpumobs$myChair.targetYaw);
        this.setXRot(this.cpumobs$myChair.targetPitch);
        this.setYHeadRot(this.cpumobs$myChair.headYaw);
        this.setYBodyRot(this.cpumobs$myChair.bodyYaw);
        cpumobs$syncPositionFast();
        boolean workerOnFire = ctx.isOnFire;
        if (this.isOnFire() != workerOnFire) {
            this.setSharedFlagOnFire(workerOnFire);
        }
        if (ctx.extinguishSoundPending) {
            ctx.extinguishSoundPending = false;
            this.playSound(SoundEvents.GENERIC_EXTINGUISH_FIRE, 0.7F, 1.6F + (this.random.nextFloat() - this.random.nextFloat()) * 0.4F);
        }

        float envDmg = ctx.pendingDamageAmount;
        if (envDmg > 0.0F) {
            int dmgType = ctx.pendingDamageType;
            ctx.pendingDamageAmount = 0.0F;
            ctx.pendingDamageType = 0;

            DamageSource src = switch (dmgType) {
                case ParallelLivingTicker.DMG_ON_FIRE -> this.damageSources().onFire();
                case ParallelLivingTicker.DMG_LAVA -> this.damageSources().lava();
                case ParallelLivingTicker.DMG_DROWN -> this.damageSources().drown();
                case ParallelLivingTicker.DMG_IN_WALL -> this.damageSources().inWall();
                case ParallelLivingTicker.DMG_FREEZE -> this.damageSources().freeze();
                case ParallelLivingTicker.DMG_OUT_OF_WORLD -> this.damageSources().fellOutOfWorld();
                default -> this.damageSources().fall();
            };
            this.hurt(src, envDmg);
            if (!this.isAlive()) {
                return;
            }
        }

        int workerDir = ctx.swellDir;
        if (this.getSwellDir() != workerDir) {
            this.setSwellDir(workerDir);
        }

        if (ctx.primeSoundPending) {
            ctx.primeSoundPending = false;
            this.playSound(SoundEvents.CREEPER_PRIMED, 1.0F, 0.5F);
            this.gameEvent(GameEvent.PRIME_FUSE);
        }

        if (ctx.explodePending) {
            ctx.explodePending = false;
            this.dead = true;
            this.spawnLingeringCloud();
            this.triggerOnDeathMobEffects(Entity.RemovalReason.KILLED);
            cpumobs$unseat();
            this.discard();
            return;
        }
        if (this.cpumobs$myChair.stepSoundPending) {
            this.cpumobs$myChair.stepSoundPending = false;
            net.minecraft.core.BlockPos stepPos = this.getOnPosLegacy();
            this.playStepSound(stepPos, this.level().getBlockState(stepPos));
        }
        if (ModConfig.ENABLE_DEBUG_TAGS.get() && this.tickCount % 20 == 0) {
            EntityDebugTag.update(this, this.cpumobs$assignedCore, this.cpumobs$chairIndex, this.cpumobs$myChair);
        }
    }
    @Override
    public void knockback(double strength, double x, double z) {
        if (!this.level().isClientSide && this.cpumobs$myChair != null) {
            Vec3 dir = new Vec3(x, 0.0, z);
            if (dir.lengthSqr() > 0.0001) {
                Vec3 norm = dir.normalize().scale(strength * 0.9);
                this.cpumobs$myChair.knockbackX -= norm.x;
                this.cpumobs$myChair.knockbackZ -= norm.z;
                this.cpumobs$myChair.knockbackY = Math.max(0.42, strength * 0.55);
            }
            return;
        }
        super.knockback(strength, x, z);
    }
    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean damaged = super.hurt(source, amount);
        if (damaged && !this.level().isClientSide && this.cpumobs$myChair != null) {
            Entity attacker = source.getEntity();
            if (attacker instanceof Player player && !player.isCreative() && !player.isSpectator()) {
                this.cpumobs$myChair.aggroTargetId = player.getId();
                if (this.cpumobs$myChair.creeperBrain != null) {
                    this.cpumobs$myChair.creeperBrain.ctx.lastHurtByPlayerId = player.getId();
                    this.cpumobs$myChair.creeperBrain.ctx.lastHurtByTimestamp = this.tickCount;
                }
            }
            if (this.cpumobs$myChair.creeperBrain != null) {
                this.cpumobs$myChair.creeperBrain.ctx.lastHurtByIsGoat = (attacker instanceof Goat);
            }
        }
        return damaged;
    }
    @Override
    public boolean isPushable() {
        return false;
    }
    @Inject(method = "causeFallDamage", at = @At("RETURN"))
    private void cpumobs$onFallDamage(float fallDistance, float multiplier, DamageSource source, CallbackInfoReturnable cir) {
        if (!this.level().isClientSide && this.cpumobs$myChair != null && this.cpumobs$myChair.creeperBrain != null) {
            this.cpumobs$myChair.creeperBrain.ctx.swell = this.swell;
        }
    }
    @Inject(method = "thunderHit", at = @At("TAIL"))
    private void cpumobs$onThunderHit(ServerLevel level, LightningBolt lightning, CallbackInfo ci) {
        if (this.cpumobs$myChair != null && this.cpumobs$myChair.creeperBrain != null) {
            this.cpumobs$myChair.creeperBrain.ctx.isPowered = true;
        }
    }
    @Inject(method = "mobInteract", at = @At("RETURN"))
    private void cpumobs$onMobInteract(Player player, InteractionHand hand, CallbackInfoReturnable cir) {
        if (!this.level().isClientSide && this.isIgnited() && this.cpumobs$myChair != null && this.cpumobs$myChair.creeperBrain != null) {
            this.cpumobs$myChair.creeperBrain.ctx.isIgnited = true;
        }
    }
    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void cpumobs$onReadNbt(CompoundTag compound, CallbackInfo ci) {
        if (!this.level().isClientSide && this.cpumobs$myChair != null && this.cpumobs$myChair.creeperBrain != null) {
            var ctx = this.cpumobs$myChair.creeperBrain.ctx;
            ctx.maxSwell = this.maxSwell;
            ctx.explosionRadius = this.explosionRadius;
            ctx.isPowered = this.isPowered();
            ctx.isIgnited = this.isIgnited();
        }
    }
    @Inject(method = "dropCustomDeathLoot", at = @At("TAIL"))
    private void cpumobs$onDropCustomLoot(ServerLevel level, DamageSource damageSource, boolean recentlyHit, CallbackInfo ci) {
        Entity entity = damageSource.getEntity();
        if (entity != (Object) this && entity instanceof Creeper killer && killer.canDropMobsSkull()) {
            killer.increaseDroppedSkulls();
            this.spawnAtLocation(Items.CREEPER_HEAD);
        }
    }
    @Unique
    private void cpumobs$syncPositionFast() {
        if (!this.cpumobs$myChair.needsPosSync) {
            return;
        }
        if (this.level().getServer() != null && this.level().getServer().getCurrentSmoothedTickTime() > 25.0f) {
            if (((this.tickCount + this.cpumobs$chairIndex) & 1) != 0) {
                return;
            }
        }
        this.cpumobs$myChair.needsPosSync = false;
        this.xo = this.getX();
        this.yo = this.getY();
        this.zo = this.getZ();
        Vec3 target = this.cpumobs$myChair.nextPos;
        this.setPos(target.x, target.y, target.z);
        this.setDeltaMovement(this.cpumobs$myChair.velX, this.cpumobs$myChair.velY, this.cpumobs$myChair.velZ);
    }
    @Override
    protected void onEffectAdded(MobEffectInstance effectInstance, @Nullable Entity entity) {
        super.onEffectAdded(effectInstance, entity);
        if (!this.level().isClientSide && this.cpumobs$myChair != null) {
            this.cpumobs$myChair.movementSpeed = this.getAttributeValue(Attributes.MOVEMENT_SPEED);
            this.cpumobs$myChair.hasActiveEffects = true;
        }
    }
    @Override
    protected void onEffectRemoved(MobEffectInstance effectInstance) {
        super.onEffectRemoved(effectInstance);
        if (!this.level().isClientSide && this.cpumobs$myChair != null) {
            this.cpumobs$myChair.movementSpeed = this.getAttributeValue(Attributes.MOVEMENT_SPEED);
        }
    }
}