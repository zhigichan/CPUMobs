package com.zhigichan.cpumobs.core;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.BitRandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

import java.util.concurrent.ThreadLocalRandom;

public final class FastThreadSafeRandom implements BitRandomSource {
    public static final FastThreadSafeRandom INSTANCE = new FastThreadSafeRandom();

    private FastThreadSafeRandom() {}

    @Override
    public RandomSource fork() {
        return INSTANCE;
    }

    @Override
    public PositionalRandomFactory forkPositional() {
        return net.minecraft.util.RandomSource.createThreadSafe().forkPositional();
    }

    @Override
    public void setSeed(long seed) {
        // Игнорируем сброс сида, так как ThreadLocalRandom локален для каждого ядра
    }

    @Override
    public int next(int bits) {
        return ThreadLocalRandom.current().nextInt() >>> (32 - bits);
    }

    @Override
    public int nextInt() {
        return ThreadLocalRandom.current().nextInt();
    }

    @Override
    public int nextInt(int bound) {
        return ThreadLocalRandom.current().nextInt(bound);
    }

    @Override
    public long nextLong() {
        return ThreadLocalRandom.current().nextLong();
    }

    @Override
    public boolean nextBoolean() {
        return ThreadLocalRandom.current().nextBoolean();
    }

    @Override
    public float nextFloat() {
        return ThreadLocalRandom.current().nextFloat();
    }

    @Override
    public double nextDouble() {
        return ThreadLocalRandom.current().nextDouble();
    }

    @Override
    public double nextGaussian() {
        return ThreadLocalRandom.current().nextGaussian();
    }
}
