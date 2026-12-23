package com.zhigichan.cpumobs.parallel.brain;

import com.zhigichan.cpumobs.engine.EntityChairData;

public class ParallelCreeperContext extends ParallelMobContext {
    public int explosionRadius = 3;
    public int maxSwell = 30;
    public int swell = 0;
    public int swellDir = -1;
    public volatile boolean isIgnited = false;
    public volatile boolean isPowered = false;

    public volatile boolean lastHurtByIsGoat = false;
    public volatile boolean primeSoundPending = false;
    public volatile boolean explodePending = false;

    public ParallelCreeperContext(EntityChairData chair, double baseMovementSpeed) {
        super(chair, baseMovementSpeed);
        this.followRange = 16.0;
        this.eyeHeight = 1.445;
    }

    @Override
    public void onLanded(float fallDistance) {
        this.swell += (int) (fallDistance * 1.5F);
        if (this.swell > this.maxSwell - 5) {
            this.swell = this.maxSwell - 5;
        }
    }
}
