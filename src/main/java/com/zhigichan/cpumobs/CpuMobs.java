package com.zhigichan.cpumobs;

import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import com.zhigichan.cpumobs.thread.CpuEngine;
import com.zhigichan.cpumobs.world.ParallelSpawner;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

import java.util.ArrayList;
import java.util.List;

@Mod(CpuMobs.MODID)
public class CpuMobs {
    public static final String MODID = "cpumobs";
    public static volatile List<ServerLevel> ACTIVE_LEVELS = List.of();

    public CpuMobs(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.COMMON, com.zhigichan.cpumobs.ModConfig.SERVER_SPEC);

        IEventBus modBus = context.getModEventBus();
        modBus.addListener(this::onCommonSetup);
        modBus.addListener(this::onConfigEvent);

        MinecraftForge.EVENT_BUS.addListener(CpuMobsCommands::register);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarting);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(this::onServerTickPre);
    }

    private void onCommonSetup(final FMLCommonSetupEvent event) {
        event.enqueueWork(ThreadMonitorPacket::register);
    }

    private void onConfigEvent(final ModConfigEvent event) {
        if (event.getConfig().getSpec() == com.zhigichan.cpumobs.ModConfig.SERVER_SPEC) {
            com.zhigichan.cpumobs.ModConfig.clearEntityFilterCache();
        }
    }

    public static boolean isWithinSimulationDistance(ServerLevel level, Entity entity) {
        if (!level.isPositionEntityTicking(entity.blockPosition())) {
            return false;
        }
        MinecraftServer server = level.getServer();
        if (server == null) return false;
        int simDist = server.getPlayerList().getSimulationDistance();
        int ecx = entity.chunkPosition().x;
        int ecz = entity.chunkPosition().z;
        List<ServerPlayer> players = level.players();
        for (int i = 0; i != players.size(); i++) {
            ServerPlayer player = players.get(i);
            int pcx = player.chunkPosition().x;
            int pcz = player.chunkPosition().z;
            if (Integer.compare(Math.abs(ecx - pcx), simDist) != 1 && Integer.compare(Math.abs(ecz - pcz), simDist) != 1) {
                return true;
            }
        }
        return level.getForcedChunks().contains(entity.chunkPosition().toLong());
    }

    public static void syncAllEntitiesWithConfig(MinecraftServer server) {
        if (server == null) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Player || entity instanceof HangingEntity || entity.isRemoved()) continue;
                if (!(entity instanceof IParallelEntity pe)) continue;

                boolean shouldBeParallel = com.zhigichan.cpumobs.ModConfig.isEntityAllowed(entity.getType())
                        && isWithinSimulationDistance(level, entity);
                boolean currentlyParallel = pe.cpumobs$isParallelManaged();

                if (shouldBeParallel && !currentlyParallel) {
                    pe.cpumobs$setParallelManaged(true);
                    ((IParallelWorld) level).cpumobs$getMobTable().allocate(entity);
                    SpatialGrid.updateEntityCell(entity);
                } else if (!shouldBeParallel && currentlyParallel) {
                    int slot = pe.cpumobs$getSlotId();
                    if (slot != -1) {
                        ((IParallelWorld) level).cpumobs$getMobTable().free(slot);
                    }
                    SpatialGrid.removeEntity(entity);
                    pe.cpumobs$setSlotId(-1);
                    pe.cpumobs$setParallelManaged(false);
                }
            }
        }
    }

    private void onServerStarting(final ServerStartingEvent event) {
        com.zhigichan.cpumobs.ModConfig.clearEntityFilterCache();
        CpuEngine.start(com.zhigichan.cpumobs.ModConfig.parseCores());
        syncAllEntitiesWithConfig(event.getServer());
    }

    private void onServerStopping(final ServerStoppingEvent event) {
        CpuEngine.stop();
        ACTIVE_LEVELS = List.of();
        ParallelSpawner.clear();
        WorldBlockCache.clearAll();
        ParallelEventQueues.clearAll();
        com.zhigichan.cpumobs.ModConfig.clearEntityFilterCache();
    }

    private void onServerTickPre(final TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        List<ServerLevel> levels = new ArrayList<>();
        boolean doCompact = (event.getServer().getTickCount() % 20) == 0;
        for (ServerLevel level : event.getServer().getAllLevels()) {
            levels.add(level);
            ParallelSpawner.flushSpawnsOnMainThread(level, 16);
            ParallelEventQueues.flushForLevel(level);

            if (doCompact) {
                ((IParallelWorld) level).cpumobs$getMobTable().compactIfNeeded(level);
            }
        }
        ACTIVE_LEVELS = levels;
        WorldBlockCache.capturePlayers(levels);
    }
}
