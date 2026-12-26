package com.zhigichan.cpumobs.api;

public interface IParallelEntity {
    boolean cpumobs$isParallelManaged();
    void cpumobs$setParallelManaged(boolean managed);

    int cpumobs$getSlotId();
    void cpumobs$setSlotId(int slotId);

    long cpumobs$getGridKey();
    void cpumobs$setGridKey(long gridKey);

    boolean cpumobs$tryMarkSectionDirty();
    void cpumobs$clearSectionDirty();

    default Object cpumobs$getServerEntity() { return null; }
    default void cpumobs$setServerEntity(Object serverEntity) {}

}
