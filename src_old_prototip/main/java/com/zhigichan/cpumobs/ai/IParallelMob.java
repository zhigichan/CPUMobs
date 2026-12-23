package com.zhigichan.cpumobs.engine;

import javax.annotation.Nullable;

public interface IParallelMob {
    boolean cpumobs$assignToCore(int coreId);

    void cpumobs$unseat();

    @Nullable
    EntityChairData cpumobs$getChair();

    int cpumobs$getAssignedCore();

    int cpumobs$getChairIndex();

    default void cpumobs$serverBridgeTick() {
    }

}
