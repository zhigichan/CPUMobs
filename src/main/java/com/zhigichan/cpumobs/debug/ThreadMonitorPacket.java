package com.zhigichan.cpumobs.debug;

import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.client.ThreadMonitorScreen;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ThreadMonitorPacket {

    public record RequestPayload(boolean active) implements CustomPacketPayload {
        public static final Type<RequestPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CpuMobs.MODID, "monitor_request"));

        public static final StreamCodec<ByteBuf, RequestPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, RequestPayload::active,
                RequestPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record CoreSnapshot(int coreId, int slots, float tps, float[] historyMs) {
        public static final StreamCodec<ByteBuf, CoreSnapshot> STREAM_CODEC = new StreamCodec<>() {
            @Override
            public CoreSnapshot decode(ByteBuf buf) {
                int id = buf.readInt();
                int slots = buf.readInt();
                float tps = buf.readFloat();
                int len = buf.readInt();
                float[] hist = new float[len];
                for (int i = 0; i < len; i++) {
                    hist[i] = buf.readFloat();
                }
                return new CoreSnapshot(id, slots, tps, hist);
            }

            @Override
            public void encode(ByteBuf buf, CoreSnapshot val) {
                buf.writeInt(val.coreId);
                buf.writeInt(val.slots);
                buf.writeFloat(val.tps);
                buf.writeInt(val.historyMs.length);
                for (float f : val.historyMs) {
                    buf.writeFloat(f);
                }
            }
        };
    }

    public record SyncPayload(List<CoreSnapshot> cores) implements CustomPacketPayload {
        public static final Type<SyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(CpuMobs.MODID, "monitor_sync"));

        public static final StreamCodec<ByteBuf, SyncPayload> STREAM_CODEC = StreamCodec.composite(
                CoreSnapshot.STREAM_CODEC.apply(ByteBufCodecs.list()), SyncPayload::cores,
                SyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static boolean canAccessMonitor(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        return server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2);
    }

    public static void handleRequestOnServer(RequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer && payload.active()) {
                if (!canAccessMonitor(serverPlayer)) {
                    return;
                }
                List<CoreSnapshot> list = new ArrayList<>();
                for (ThreadMetricsTracker.CoreMetrics m : ThreadMetricsTracker.getAll().values()) {
                    list.add(new CoreSnapshot(m.coreId, m.occupiedChairs, m.currentTps, m.getOrderedHistory()));
                }
                list.sort(Comparator.comparingInt(CoreSnapshot::coreId));
                PacketDistributor.sendToPlayer(serverPlayer, new SyncPayload(list));
            }
        });
    }

    public static void handleSyncOnClient(SyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientHandler.updateAndOpen(payload.cores()));
    }

    private static class ClientHandler {
        private static void updateAndOpen(List<CoreSnapshot> cores) {
            ThreadMonitorScreen.updateData(cores);
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen == null) {
                mc.setScreen(new ThreadMonitorScreen());
            }
        }
    }
}
