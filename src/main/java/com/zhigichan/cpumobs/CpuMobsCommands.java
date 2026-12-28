package com.zhigichan.cpumobs;

import com.zhigichan.cpumobs.api.IParallelEntity;
import com.zhigichan.cpumobs.api.IParallelWorld;
import com.zhigichan.cpumobs.debug.VillagerDebugTracker;
import com.zhigichan.cpumobs.engine.SpatialGrid;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Collection;

public final class CpuMobsCommands {
    private CpuMobsCommands() {}

    public static void register(final RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("cpumobs")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("reload")
                                .executes(ctx -> {
                                    ModConfig.clearEntityFilterCache();
                                    CpuMobs.syncAllEntitiesWithConfig(ctx.getSource().getServer());
                                    ctx.getSource().sendSuccess(() -> Component.literal("Фильтры CpuMobs обновлены и применены ко всем сущностям!"), false);
                                    return 1;
                                })
                        )
                        .then(Commands.literal("debugvillager")
                                .executes(ctx -> {
                                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                                    boolean enabled = VillagerDebugTracker.toggle(player.getUUID());
                                    ctx.getSource().sendSuccess(() -> Component.literal(
                                            enabled ? "Дебаг ближайшего жителя: ВКЛЮЧЕН" : "Дебаг ближайшего жителя: ВЫКЛЮЧЕН"
                                    ), false);
                                    return 1;
                                })
                        )
                        .then(Commands.literal("switch")
                                .then(Commands.argument("targets", EntityArgument.entities())
                                        .executes(ctx -> {
                                            Collection<? extends Entity> targets = EntityArgument.getEntities(ctx, "targets");
                                            int switched = 0;
                                            for (Entity e : targets) {
                                                if (e instanceof Player) continue;
                                                if (e instanceof IParallelEntity pe && e.level() instanceof ServerLevel sl) {
                                                    boolean next = !pe.cpumobs$isParallelManaged();
                                                    if (next) {
                                                        pe.cpumobs$setParallelManaged(true);
                                                        ((IParallelWorld) sl).cpumobs$getMobTable().allocate(e);
                                                        SpatialGrid.updateEntityCell(e);
                                                    } else {
                                                        int slot = pe.cpumobs$getSlotId();
                                                        if (slot >= 0) {
                                                            ((IParallelWorld) sl).cpumobs$getMobTable().free(slot);
                                                        }
                                                        SpatialGrid.removeEntity(e);
                                                        pe.cpumobs$setSlotId(-1);
                                                        pe.cpumobs$setParallelManaged(false);
                                                    }
                                                    switched++;
                                                }
                                            }
                                            final int count = switched;
                                            ctx.getSource().sendSuccess(() -> Component.literal("Переключен поток для сущностей: " + count), false);
                                            return count;
                                        })
                                )
                        )
        );
    }
}
