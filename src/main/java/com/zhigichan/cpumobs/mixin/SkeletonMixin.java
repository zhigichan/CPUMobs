package com.zhigichan.cpumobs.mixin;

import com.zhigichan.cpumobs.ModConfig;
import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.IParallelMob;
import com.zhigichan.cpumobs.ai.parallel.brain.ParallelSkeletonBrain;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelLivingTicker;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelWorldCache;
import com.zhigichan.cpumobs.debug.EntityDebugTag;
import com.zhigichan.cpumobs.thread.ChairPool;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

@Mixin(Skeleton.class)
public abstract class SkeletonMixin extends AbstractSkeleton implements IParallelMob {
    @Shadow @Final private static EntityDataAccessor<Boolean> DATA_STRAY_CONVERSION_ID;
    @Shadow private int inPowderSnowTime;
    @Shadow private int conversionTime;

    @Shadow protected abstract void doFreezeConversion();

    @Unique private int cpumobs$assignedCore = -1;
    @Unique private int cpumobs$chairIndex = -1;
    @Unique private EntityChairData cpumobs$myChair;

    protected SkeletonMixin(EntityType<? extends AbstractSkeleton> type, Level level) {
        super(type, level);
    }

    @Override
    public boolean cpumobs$assignToCore(int coreId) {
        if (this.level().isClientSide
                || (Object) this instanceof net.minecraft.world.entity.monster.Stray
                || (Object) this instanceof net.minecraft.world.entity.monster.WitherSkeleton
                || (Object) this instanceof net.minecraft.world.entity.monster.Bogged) {
            return false;
        }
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

            ParallelSkeletonBrain skeletonBrain = new ParallelSkeletonBrain(this.cpumobs$myChair, speed);
            skeletonBrain.ctx.hasBow = this.isHolding(is -> is.getItem() instanceof BowItem);
            skeletonBrain.ctx.hasHelmet = !this.getItemBySlot(EquipmentSlot.HEAD).isEmpty();
            skeletonBrain.ctx.attackIntervalMin = this.level().getDifficulty() == Difficulty.HARD ? 20 : 40;
            skeletonBrain.ctx.inPowderSnowTime = this.inPowderSnowTime;
            skeletonBrain.ctx.conversionTime = this.conversionTime;
            this.cpumobs$myChair.skeletonBrain = skeletonBrain;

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

        if (this.cpumobs$myChair == null || this.cpumobs$myChair.skeletonBrain == null) {
            return;
        }

        if (this.cpumobs$myChair.tickEffectsPending) {
            this.cpumobs$myChair.tickEffectsPending = false;
            this.tickEffects();
            if (this.getActiveEffects().isEmpty()) {
                this.cpumobs$myChair.hasActiveEffects = false;
            }
        }

        var ctx = this.cpumobs$myChair.skeletonBrain.ctx;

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

        // Синхронизация лука и сложности
        ctx.hasBow = this.isHolding(is -> is.getItem() instanceof BowItem);
        ctx.attackIntervalMin = this.level().getDifficulty() == Difficulty.HARD ? 20 : 40;

        // Визуальное натяжение лука и выстрел стрелой
        boolean wantBow = ctx.isUsingBow && ctx.hasBow;
        if (wantBow && !this.isUsingItem()) {
            this.startUsingItem(ProjectileUtil.getWeaponHoldingHand(this, item -> item instanceof BowItem));
        } else if (!wantBow && this.isUsingItem()) {
            this.stopUsingItem();
        }

        float shootPower = ctx.shootArrowPower;
        if (shootPower >= 0.0F) {
            ctx.shootArrowPower = -1.0F;
            int targetId = ctx.shootTargetId;
            ctx.shootTargetId = -1;
            Entity target = this.level().getEntity(targetId);
            if (target instanceof LivingEntity livingTarget && livingTarget.isAlive()) {
                this.performRangedAttack(livingTarget, shootPower);
            }
        }

        // Рукопашный удар (если лук отобрали)
        int victimId = this.cpumobs$myChair.attackTargetReadyId;
        if (victimId != -1) {
            this.cpumobs$myChair.attackTargetReadyId = -1;
            Entity victim = this.level().getEntity(victimId);
            if (victim instanceof LivingEntity livingVictim && livingVictim.isAlive()) {
                this.swing(InteractionHand.MAIN_HAND);
                this.doHurtTarget(livingVictim);
            }
        }

        this.setYRot(this.cpumobs$myChair.targetYaw);
        this.setXRot(this.cpumobs$myChair.targetPitch);
        this.setYHeadRot(this.cpumobs$myChair.headYaw);
        this.setYBodyRot(this.cpumobs$myChair.bodyYaw);
        cpumobs$syncPositionFast();

        // Шлем и солнце
        ItemStack headStack = this.getItemBySlot(EquipmentSlot.HEAD);
        ctx.hasHelmet = !headStack.isEmpty();
        int helmDmg = ctx.helmetDamagePending;
        if (helmDmg > 0) {
            ctx.helmetDamagePending = 0;
            if (!headStack.isEmpty() && headStack.isDamageableItem()) {
                Item item = headStack.getItem();
                headStack.setDamageValue(headStack.getDamageValue() + helmDmg);
                if (headStack.getDamageValue() >= headStack.getMaxDamage()) {
                    this.onEquippedItemBroken(item, EquipmentSlot.HEAD);
                    this.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                    ctx.hasHelmet = false;
                }
            }
        }

        // Если моба подожгли снаружи (огненный меч, огниво, команда /data) — передаём огонь в воркер
        int entityFire = this.getRemainingFireTicks();
        if (entityFire > 0) {
            if (entityFire > ctx.remainingFireTicks) {
                ctx.remainingFireTicks = entityFire;
                ctx.isOnFire = true;
            }
            this.clearFire();
        }

        // Как в оригинальном Entity.baseTick() (строка 483): безусловно синхронизируем бит огня
        this.setSharedFlagOnFire(ctx.isOnFire);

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
            if (!this.isAlive()) return;
        }

        // Конвертация в зимогора (Stray) в рыхлом снегу
        boolean converting = ctx.isFreezeConverting;
        if (this.getEntityData().get(DATA_STRAY_CONVERSION_ID) != converting) {
            this.getEntityData().set(DATA_STRAY_CONVERSION_ID, converting);
        }
        if (ctx.convertStrayPending) {
            ctx.convertStrayPending = false;
            this.doFreezeConversion();
            return;
        }
        // Боевая стойка с луком (MOB_FLAG_AGGRESSIVE)
        boolean aggressive = this.cpumobs$myChair.aggroTargetId != -1;
        if (this.isAggressive() != aggressive) {
            this.setAggressive(aggressive);
        }

        // Звуки костей и шагов
        if (this.cpumobs$myChair.ambientSoundPending) {
            this.cpumobs$myChair.ambientSoundPending = false;
            this.playAmbientSound();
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
                if (this.cpumobs$myChair.skeletonBrain != null) {
                    this.cpumobs$myChair.skeletonBrain.ctx.lastHurtByPlayerId = player.getId();
                    this.cpumobs$myChair.skeletonBrain.ctx.lastHurtByTimestamp = this.tickCount;
                }
            }
        }
        return damaged;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void cpumobs$onReadNbt(CompoundTag compound, CallbackInfo ci) {
        if (!this.level().isClientSide && this.cpumobs$myChair != null && this.cpumobs$myChair.skeletonBrain != null) {
            var ctx = this.cpumobs$myChair.skeletonBrain.ctx;
            ctx.hasBow = this.isHolding(is -> is.getItem() instanceof BowItem);
            ctx.inPowderSnowTime = this.inPowderSnowTime;
            ctx.conversionTime = this.conversionTime;
            this.cpumobs$myChair.movementSpeed = this.getAttributeValue(Attributes.MOVEMENT_SPEED);
        }
    }

    @Unique
    private void cpumobs$syncPositionFast() {
        if (!this.cpumobs$myChair.needsPosSync) return;
        if (this.level().getServer() != null && this.level().getServer().getCurrentSmoothedTickTime() > 25.0f) {
            if (((this.tickCount + this.cpumobs$chairIndex) & 1) != 0) return;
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
