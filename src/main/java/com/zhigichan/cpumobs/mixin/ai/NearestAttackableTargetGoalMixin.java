package com.zhigichan.cpumobs.mixin.ai;

import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

@Mixin(NearestAttackableTargetGoal.class)
public abstract class NearestAttackableTargetGoalMixin<T extends LivingEntity> extends TargetGoal {

    @Shadow @Final protected Class<T> targetType;
    @Shadow @Nullable protected LivingEntity target;
    @Shadow protected TargetingConditions targetConditions;

    protected NearestAttackableTargetGoalMixin(Mob mob, boolean mustSee) {
        super(mob, mustSee);
    }

    @Inject(method = "findTarget", at = @At("HEAD"), cancellable = true)
    private void cpumobs$safeFindTarget(CallbackInfo ci) {
        if (this.mob.level().isClientSide || this.mob.level().getServer() == null
                || Thread.currentThread() == this.mob.level().getServer().getRunningThread()) {
            return;
        }

        LivingEntity best = null;
        double followDist = this.getFollowDistance();
        double bestDistSq = followDist * followDist;
        ResourceKey<Level> dim = this.mob.level().dimension();
        double mx = this.mob.getX();
        double my = this.mob.getEyeY();
        double mz = this.mob.getZ();

        if (this.targetType == Player.class || this.targetType == ServerPlayer.class) {
            for (WorldBlockCache.PlayerEntry entry : WorldBlockCache.PLAYERS) {
                if (entry.ignoreTarget() || !entry.dimension().equals(dim)) continue;
                double dSq = entry.pos().distanceToSqr(mx, my, mz);
                if (Double.compare(dSq, bestDistSq) == -1) {
                    Entity p = this.mob.level().getEntity(entry.entityId());
                    if (p instanceof Player player && this.targetConditions.test(this.mob, player)) {
                        bestDistSq = dSq;
                        best = player;
                    }
                }
            }
        } else {
            // Быстрый линейный проход по плоскому снимку существ вместо сканирования 6845 пустых ячеек SpatialGrid
            for (WorldBlockCache.EntityEntry entry : WorldBlockCache.ATTACK_TARGETS) {
                if (entry.entityId() == this.mob.getId()
                        || !entry.dimension().equals(dim)
                        || !this.targetType.isAssignableFrom(entry.entityClass())) {
                    continue;
                }
                double dx = entry.x() - mx;
                double dy = entry.y() - my;
                double dz = entry.z() - mz;
                double dSq = dx * dx + dy * dy + dz * dz;
                if (Double.compare(dSq, bestDistSq) == -1) {
                    Entity candidateEntity = this.mob.level().getEntity(entry.entityId());
                    if (candidateEntity instanceof LivingEntity candidate
                            && candidate.isAlive()
                            && this.targetConditions.test(this.mob, candidate)) {
                        bestDistSq = dSq;
                        best = candidate;
                    }
                }
            }
        }

        this.target = best;
        ci.cancel();
    }
}
