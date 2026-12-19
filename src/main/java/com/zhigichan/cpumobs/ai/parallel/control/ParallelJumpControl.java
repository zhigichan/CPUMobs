package com.zhigichan.cpumobs.ai.parallel.control;

import com.zhigichan.cpumobs.ai.EntityChairData;

public class ParallelJumpControl {
    private final EntityChairData chair;
    private boolean jump;

    public ParallelJumpControl(EntityChairData chair) {
        this.chair = chair;
    }

    public void jump() {
        this.jump = true;
    }

    public void tick() {
        if (this.jump && this.chair.onGroundFlag) {
            this.chair.velY = 0.42;
            this.chair.onGroundFlag = false;
        }
        this.jump = false;
    }
}
