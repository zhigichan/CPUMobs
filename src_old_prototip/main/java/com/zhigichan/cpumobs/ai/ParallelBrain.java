package com.zhigichan.cpumobs.engine;

import net.minecraft.world.phys.Vec3;
import com.zhigichan.cpumobs.parallel.core.ParallelExplosionSolver;

public class ParallelBrain {
    public static void simulatePhysicsAndAI(EntityChairData chair, Vec3 pushForce, boolean isMyTurnInPipeline) {
        if (chair.isTnt) {
            PhysicsSolver.stepPhysics(chair, Vec3.ZERO, isMyTurnInPipeline);
            int fuse = chair.tntFuse - 1;
            chair.tntFuse = fuse;
            if (fuse <= 0) {
                chair.isDead = true;
                chair.tntExplodePending = true;
                ParallelExplosionSolver.detonateInThread(chair, 4.0F);
            }
            return;
        }

        if (chair.isDead) {
            PhysicsSolver.stepPhysics(chair, Vec3.ZERO, isMyTurnInPipeline);
            return;
        }

        if (chair.creeperBrain != null) {
            chair.creeperBrain.tick();
        }
        if (chair.zombieBrain != null) {
            chair.zombieBrain.tick();
        }
        if (chair.skeletonBrain != null) {
            chair.skeletonBrain.tick();
        }


        PhysicsSolver.stepPhysics(chair, pushForce, isMyTurnInPipeline);
    }
}
