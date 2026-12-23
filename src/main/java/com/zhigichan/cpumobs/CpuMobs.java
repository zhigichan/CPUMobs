package com.zhigichan.cpumobs;

import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.core.ParallelEventQueues;
import com.zhigichan.cpumobs.debug.ThreadMonitorPacket;
import com.zhigichan.cpumobs.thread.CpuEngine;
import com.zhigichan.cpumobs.world.ParallelSpawner;
import com.zhigichan.cpumobs.world.WorldBlockCache;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;

@Mod(CpuMobs.MODID)
public class CpuMobs {
    public static final String MODID = "cpumobs";
    public static volatile List<ServerLevel> ACTIVE_LEVELS = List.of();

    public CpuMobs(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, com.zhigichan.cpumobs.ModConfig.SERVER_SPEC);

        modBus.addListener(this::registerPayloads);
        NeoForge.EVENT_BUS.addListener(this::onServerAboutToStart);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onServerTickPre);
    }

    private void registerPayloads(final RegisterPayloadHandlersEvent event) {
        // optional() позволяет клиентам БЕЗ мода спокойно заходить на сервер с установленным CpuMobs
        final PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToServer(
                ThreadMonitorPacket.RequestPayload.TYPE,
                ThreadMonitorPacket.RequestPayload.STREAM_CODEC,
                ThreadMonitorPacket::handleRequestOnServer
        );
        registrar.playToClient(
                ThreadMonitorPacket.SyncPayload.TYPE,
                ThreadMonitorPacket.SyncPayload.STREAM_CODEC,
                ThreadMonitorPacket::handleSyncOnClient
        );
    }

    private void onServerAboutToStart(final ServerAboutToStartEvent event) {
        event.getServer().execute(() -> CpuEngine.start(com.zhigichan.cpumobs.ModConfig.parseCores()));
    }

    private void onServerStopping(final ServerStoppingEvent event) {
        CpuEngine.stop();
        ACTIVE_LEVELS = List.of();
        ParallelSpawner.clear();
        WorldBlockCache.clearAll();
        ParallelEventQueues.clearAll();

    }

    private void onServerTickPre(final ServerTickEvent.Pre event) {
        List<ServerLevel> levels = new ArrayList<>();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            levels.add(level);
            ParallelSpawner.flushSpawnsOnMainThread(level, 16);
            ParallelEventQueues.flushForLevel(level);

            if ((event.getServer().getTickCount() % 20) == 0) {
                inspectNearestMobForPlayers(level);
            }

            if ((event.getServer().getTickCount() % 20) == 0) {
                ((IParallelWorld) level).cpumobs$getMobTable().compactIfNeeded(level);
            }
        }
        ACTIVE_LEVELS = levels;
        WorldBlockCache.capturePlayers(levels);
    }


    private static void inspectNearestMobForPlayers(ServerLevel level) {
        for (net.minecraft.server.level.ServerPlayer player : level.players()) {
            net.minecraft.world.entity.Mob nearest = level.getNearestEntity(
                    net.minecraft.world.entity.Mob.class,
                    net.minecraft.world.entity.ai.targeting.TargetingConditions.forNonCombat().range(12.0),
                    player,
                    player.getX(), player.getY(), player.getZ(),
                    player.getBoundingBox().inflate(12.0)
            );

            if (nearest == null) {
                continue;
            }

            com.zhigichan.cpumobs.api.IParallelEntity pe = (com.zhigichan.cpumobs.api.IParallelEntity) nearest;
            String mode = pe.cpumobs$isParallelManaged() ? "§aПАРАЛЛ #" + pe.cpumobs$getSlotId() : "§cВАНИЛЬ";

            net.minecraft.world.entity.LivingEntity aggro = nearest.getTarget();
            String targetStr = (aggro != null) ? aggro.getName().getString() : "нет";

            String goalStr = nearest.goalSelector.getAvailableGoals().stream()
                    .filter(net.minecraft.world.entity.ai.goal.WrappedGoal::isRunning)
                    .map(g -> g.getGoal().getClass().getSimpleName())
                    .findFirst()
                    .orElse("простой");

            net.minecraft.world.level.pathfinder.Path path = nearest.getNavigation().getPath();
            String pathStr = (path == null || path.isDone())
                    ? "пути нет"
                    : "точка " + path.getNextNodeIndex() + "/" + path.getNodeCount();

            int sky = level.getBrightness(net.minecraft.world.level.LightLayer.SKY, nearest.blockPosition());
            int blk = level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, nearest.blockPosition());

            boolean onGround = nearest.onGround();
            boolean canSee = (aggro != null) && nearest.getSensing().hasLineOfSight(aggro);
            boolean hasPath = nearest.getNavigation().getPath() != null;
            String info = String.format(
                    "§6%s §7[%s§7] | Цель: §e%s §7| ИИ: §b%s §7| onGround=%s see=%s path=%s §7| §d%s",
                    nearest.getName().getString(), mode, targetStr, goalStr,
                    onGround, canSee, hasPath,
                    com.zhigichan.cpumobs.world.ParallelPathFinder.LAST_DEBUG_REASON
            );
            player.displayClientMessage(net.minecraft.network.chat.Component.literal(info), false);

        }
    }

}
