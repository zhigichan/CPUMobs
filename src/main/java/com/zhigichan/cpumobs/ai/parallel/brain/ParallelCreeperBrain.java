package com.zhigichan.cpumobs.ai.parallel.brain;

import com.zhigichan.cpumobs.ai.EntityChairData;
import com.zhigichan.cpumobs.ai.PlayerSnapshot;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelGoalSelector;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelLivingTicker;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelAvoidEntityGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelFloatGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelHurtByTargetGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelLookAtPlayerGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelMeleeAttackGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelNearestAttackableTargetGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelRandomLookAroundGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelSwellGoal;
import com.zhigichan.cpumobs.ai.parallel.goal.ParallelWaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.animal.Cat;
import net.minecraft.world.entity.animal.Ocelot;
import com.zhigichan.cpumobs.ai.parallel.core.ParallelExplosionSolver;

public class ParallelCreeperBrain {
    public final ParallelCreeperContext ctx;
    public final ParallelGoalSelector goalSelector = new ParallelGoalSelector();
    public final ParallelGoalSelector targetSelector = new ParallelGoalSelector();

    public ParallelCreeperBrain(EntityChairData chair, double baseMovementSpeed) {
        this.ctx = new ParallelCreeperContext(chair, baseMovementSpeed);
        registerGoals();
    }

    private void registerGoals() {
        this.goalSelector.addGoal(1, new ParallelFloatGoal(this.ctx));
        this.goalSelector.addGoal(2, new ParallelSwellGoal(this.ctx));
        this.goalSelector.addGoal(3, new ParallelAvoidEntityGoal<>(this.ctx, Ocelot.class, 6.0F, 1.0, 1.2));
        this.goalSelector.addGoal(3, new ParallelAvoidEntityGoal<>(this.ctx, Cat.class, 6.0F, 1.0, 1.2));
        this.goalSelector.addGoal(4, new ParallelMeleeAttackGoal(this.ctx, 1.0, false));
        this.goalSelector.addGoal(5, new ParallelWaterAvoidingRandomStrollGoal(this.ctx, 0.8));
        this.goalSelector.addGoal(6, new ParallelLookAtPlayerGoal(this.ctx, 8.0F));
        this.goalSelector.addGoal(6, new ParallelRandomLookAroundGoal(this.ctx));

        this.targetSelector.addGoal(1, new ParallelNearestAttackableTargetGoal(this.ctx, true));
        this.targetSelector.addGoal(2, new ParallelHurtByTargetGoal(this.ctx));
    }

    public void tick() {
        ctx.localTick++;

        refreshTargetSnapshot();

        // Ванильный Mob.checkDespawn(): сбрасываем noActionTime, если игрок ближе 32 блоков (1024.0)
        boolean playerNearby = false;
        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (Double.compare(ctx.chair.pos.distanceToSqr(p.pos), 1024.0) == -1) {
                playerNearby = true;
                break;
            }
        }

        if (playerNearby || ctx.targetPlayer != null
                || Double.compare(Math.abs(ctx.chair.velX), 0.01) == 1
                || Double.compare(Math.abs(ctx.chair.velZ), 0.01) == 1) {
            ctx.noActionTime = 0;
        } else {
            ctx.noActionTime++;
        }

        this.targetSelector.tick(ctx.localTick);
        this.goalSelector.tick(ctx.localTick);

        this.ctx.navigation.tick();
        ParallelLivingTicker.tickEnvironment(this.ctx);
        tickFuse();
    }

    private void refreshTargetSnapshot() {
        PlayerSnapshot.Entry current = ctx.targetPlayer;
        if (current == null) return;

        for (PlayerSnapshot.Entry p : PlayerSnapshot.ACTIVE_PLAYERS) {
            if (p.entityId == current.entityId) {
                if (p.ignoreAggro) {
                    ctx.targetPlayer = null;
                    ctx.chair.aggroTargetId = -1;
                } else {
                    ctx.targetPlayer = p;
                }
                return;
            }
        }
        ctx.targetPlayer = null;
        ctx.chair.aggroTargetId = -1;
    }

    private void tickFuse() {
        if (ctx.isIgnited) {
            ctx.swellDir = 1;
        }

        int dir = ctx.swellDir;
        if (dir == 1 && ctx.swell == 0) {
            ctx.primeSoundPending = true;
        }

        ctx.swell += dir;
        if (ctx.swell <= -1) {
            ctx.swell = 0;
        }

        if (ctx.swell >= ctx.maxSwell) {
            ctx.swell = ctx.maxSwell;
            ctx.explodePending = true;
            ctx.chair.isDead = true;
            float power = ctx.isPowered ? 2.0F : 1.0F;
            com.zhigichan.cpumobs.ai.parallel.core.ParallelExplosionSolver.detonateInThread(
                    ctx.chair, ctx.explosionRadius * power
            );
        }
    }
}
