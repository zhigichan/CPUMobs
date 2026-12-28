package com.zhigichan.cpumobs.debug;

import com.zhigichan.cpumobs.api.IParallelEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public final class VillagerDebugTracker {
    private static final Set<UUID> ACTIVE_PLAYERS = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, String> LAST_STATE = new ConcurrentHashMap<>();

    private VillagerDebugTracker() {}

    public static boolean toggle(UUID playerId) {
        if (!ACTIVE_PLAYERS.remove(playerId)) {
            ACTIVE_PLAYERS.add(playerId);
            LAST_STATE.remove(playerId);
            return true;
        }
        LAST_STATE.remove(playerId);
        return false;
    }

    public static void clear() {
        ACTIVE_PLAYERS.clear();
        LAST_STATE.clear();
    }

    public static void tick(MinecraftServer server) {
        if (ACTIVE_PLAYERS.isEmpty() || server == null) return;

        int tickCount = server.getTickCount();
        boolean spawnParticles = (tickCount % 10) == 0;

        for (UUID uuid : ACTIVE_PLAYERS) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null) continue;

            ServerLevel level = player.serverLevel();
            AABB searchBox = player.getBoundingBox().inflate(48.0);
            List<Villager> villagers = level.getEntitiesOfClass(Villager.class, searchBox);
            if (villagers.isEmpty()) {
                String emptyKey = "NONE";
                if (!emptyKey.equals(LAST_STATE.get(uuid))) {
                    LAST_STATE.put(uuid, emptyKey);
                    player.sendSystemMessage(Component.literal("§7[CpuMobs] Рядом (48 бл.) нет жителей"));
                }
                continue;
            }

            Villager nearest = villagers.stream()
                    .min(Comparator.comparingDouble(v -> v.distanceToSqr(player)))
                    .orElse(null);
            if (nearest == null) continue;

            boolean isAsync = nearest instanceof IParallelEntity pe && pe.cpumobs$isParallelManaged();
            Brain<Villager> brain = nearest.getBrain();

            String activityName = brain.getActiveNonCoreActivity()
                    .map(Activity::getName)
                    .orElse("core");

            String behaviors = brain.getRunningBehaviors().stream()
                    .map(BehaviorControl::debugString)
                    .map(s -> s.contains(".") ? s.substring(s.lastIndexOf('.') + 1) : s)
                    .collect(Collectors.joining(", "));
            if (behaviors.isEmpty()) behaviors = "нет";

            Optional<GlobalPos> homeOpt = brain.getMemory(MemoryModuleType.HOME);
            String homeStr = homeOpt
                    .map(gp -> gp.pos().getX() + "," + gp.pos().getY() + "," + gp.pos().getZ())
                    .orElse("нет");

            Optional<WalkTarget> walkOpt = brain.getMemory(MemoryModuleType.WALK_TARGET);
            String walkStr = walkOpt
                    .map(wt -> {
                        BlockPos bp = wt.getTarget().currentBlockPosition();
                        return bp.getX() + "," + bp.getY() + "," + bp.getZ();
                    })
                    .orElse("нет");

            String stateSignature = nearest.getId() + "|" + isAsync + "|" + activityName + "|" + behaviors + "|" + homeStr + "|" + walkStr;
            if (!stateSignature.equals(LAST_STATE.get(uuid))) {
                LAST_STATE.put(uuid, stateSignature);

                MutableComponent msg = Component.literal("§8[t=" + tickCount + "] ")
                        .append(Component.literal(isAsync ? "[ASYNC] " : "[MAIN] ")
                                .withStyle(isAsync ? ChatFormatting.AQUA : ChatFormatting.YELLOW))
                        .append(Component.literal("Режим: " + activityName + " | ").withStyle(ChatFormatting.WHITE))
                        .append(Component.literal("Задача: " + behaviors + " | ").withStyle(ChatFormatting.GREEN))
                        .append(Component.literal("Кровать: " + homeStr + " | ").withStyle(ChatFormatting.GOLD))
                        .append(Component.literal("Цель: " + walkStr).withStyle(ChatFormatting.LIGHT_PURPLE));

                player.sendSystemMessage(msg);
            }

            if (!spawnParticles) continue;

            level.sendParticles(player, ParticleTypes.NOTE, true,
                    nearest.getX(), nearest.getY() + nearest.getBbHeight() + 0.5, nearest.getZ(),
                    1, 0.0, 0.0, 0.0, 0.0);

            homeOpt.ifPresent(gp -> {
                if (gp.dimension() == level.dimension()) {
                    BlockPos hp = gp.pos();
                    level.sendParticles(player, ParticleTypes.END_ROD, true,
                            hp.getX() + 0.5, hp.getY() + 1.1, hp.getZ() + 0.5,
                            2, 0.1, 0.25, 0.1, 0.01);
                }
            });

            walkOpt.ifPresent(wt -> {
                Vec3 tp = wt.getTarget().currentPosition();
                level.sendParticles(player, ParticleTypes.HAPPY_VILLAGER, true,
                        tp.x, tp.y + 0.8, tp.z,
                        3, 0.15, 0.25, 0.15, 0.02);
            });

            Path path = nearest.getNavigation().getPath();
            if (path != null && !path.isDone()) {
                int count = path.getNodeCount();
                for (int i = path.getNextNodeIndex(); i < count; i++) {
                    Node node = path.getNode(i);
                    level.sendParticles(player, ParticleTypes.ELECTRIC_SPARK, true,
                            node.x + 0.5, node.y + 0.3, node.z + 0.5,
                            1, 0.05, 0.05, 0.05, 0.0);
                }
            }
        }
    }
}
