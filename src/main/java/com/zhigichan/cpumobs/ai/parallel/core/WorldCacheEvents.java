package com.zhigichan.cpumobs.ai.parallel.core;

import com.zhigichan.cpumobs.CpuMobs;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@EventBusSubscriber(modid = CpuMobs.MODID) // или подставь свою константу MODID
public final class WorldCacheEvents {
    private WorldCacheEvents() {
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!event.getLevel().isClientSide() && event.getChunk() instanceof LevelChunk chunk) {
            ParallelWorldCache.getOrCreateDimension((Level) event.getLevel()).loadChunk(chunk);
        }
    }

    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (!event.getLevel().isClientSide()) {
            ParallelWorldCache.getOrCreateDimension((Level) event.getLevel()).unloadChunk(event.getChunk().getPos());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ParallelWorldCache.clearAll();
    }
}
