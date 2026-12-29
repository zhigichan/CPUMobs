package com.zhigichan.cpumobs.debug;

import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.client.ThreadMonitorScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

public class ThreadMonitorPacket {

    private static final String PROTOCOL_VERSION = "1";
    @SuppressWarnings("removal")
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(CpuMobs.MODID, "monitor"),
            () -> PROTOCOL_VERSION,
            clientVersion -> true,
            serverVersion -> true
    );

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(
                id++,
                RequestPayload.class,
                RequestPayload::encode,
                RequestPayload::decode,
                RequestPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        CHANNEL.registerMessage(
                id++,
                SyncPayload.class,
                SyncPayload::encode,
                SyncPayload::decode,
                SyncPayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
    }

    public static void sendToServer(boolean active) {
        CHANNEL.sendToServer(new RequestPayload(active));
    }

    private static boolean canAccessMonitor(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        return server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2);
    }

    public record CoreSnapshot(int coreId, int slots, float tps, float[] historyMs) {
        public static CoreSnapshot decode(FriendlyByteBuf buf) {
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

        public void encode(FriendlyByteBuf buf) {
            buf.writeInt(this.coreId);
            buf.writeInt(this.slots);
            buf.writeFloat(this.tps);
            buf.writeInt(this.historyMs.length);
            for (float f : this.historyMs) {
                buf.writeFloat(f);
            }
        }
    }

    public record RequestPayload(boolean active) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(this.active);
        }

        public static RequestPayload decode(FriendlyByteBuf buf) {
            return new RequestPayload(buf.readBoolean());
        }

        public static void handle(RequestPayload payload, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context context = ctxSupplier.get();
            context.enqueueWork(() -> {
                ServerPlayer serverPlayer = context.getSender();
                if (serverPlayer != null && payload.active()) {
                    if (!canAccessMonitor(serverPlayer)) {
                        return;
                    }
                    List<CoreSnapshot> list = new ArrayList<>();
                    for (ThreadMetricsTracker.CoreMetrics m : ThreadMetricsTracker.getAll().values()) {
                        list.add(new CoreSnapshot(m.coreId, m.occupiedChairs, m.currentTps, m.getOrderedHistory()));
                    }
                    list.sort(Comparator.comparingInt(CoreSnapshot::coreId));
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> serverPlayer), new SyncPayload(list));
                }
            });
            context.setPacketHandled(true);
        }
    }

    public record SyncPayload(List<CoreSnapshot> cores) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeInt(this.cores.size());
            for (CoreSnapshot snap : this.cores) {
                snap.encode(buf);
            }
        }

        public static SyncPayload decode(FriendlyByteBuf buf) {
            int size = buf.readInt();
            List<CoreSnapshot> list = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                list.add(CoreSnapshot.decode(buf));
            }
            return new SyncPayload(list);
        }

        public static void handle(SyncPayload payload, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context context = ctxSupplier.get();
            context.enqueueWork(() -> ClientHandler.updateAndOpen(payload.cores()));
            context.setPacketHandled(true);
        }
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
