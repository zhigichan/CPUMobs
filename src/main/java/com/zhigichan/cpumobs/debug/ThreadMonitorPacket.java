package com.zhigichan.cpumobs.debug;

import com.zhigichan.cpumobs.CpuMobs;
import com.zhigichan.cpumobs.client.ThreadMonitorScreen;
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
                SubscribeCorePayload.class,
                SubscribeCorePayload::encode,
                SubscribeCorePayload::decode,
                SubscribeCorePayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_SERVER)
        );
        CHANNEL.registerMessage(
                id++,
                SubscribeListPayload.class,
                SubscribeListPayload::encode,
                SubscribeListPayload::decode,
                SubscribeListPayload::handle,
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
        CHANNEL.registerMessage(
                id++,
                TickSamplePayload.class,
                TickSamplePayload::encode,
                TickSamplePayload::decode,
                TickSamplePayload::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT)
        );
    }

    public static void sendSubscribeCore(int coreId, boolean active) {
        CHANNEL.sendToServer(new SubscribeCorePayload(coreId, active));
    }

    public static void sendSubscribeList(boolean masterEnabled, boolean fullSync, List<Integer> coreIds) {
        CHANNEL.sendToServer(new SubscribeListPayload(masterEnabled, fullSync, coreIds));
    }

    private static boolean canAccessMonitor(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        return server.isSingleplayerOwner(player.getGameProfile()) || player.hasPermissions(2);
    }

    public record SubscribeCorePayload(int coreId, boolean active) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeInt(this.coreId);
            buf.writeBoolean(this.active);
        }

        public static SubscribeCorePayload decode(FriendlyByteBuf buf) {
            return new SubscribeCorePayload(buf.readInt(), buf.readBoolean());
        }

        public static void handle(SubscribeCorePayload payload, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context context = ctxSupplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null && canAccessMonitor(player)) {
                    ThreadMetricsTracker.subscribeCore(player, payload.coreId(), payload.active());
                }
            });
            context.setPacketHandled(true);
        }
    }

    public record SubscribeListPayload(boolean masterEnabled, boolean fullSync, List<Integer> coreIds) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeBoolean(this.masterEnabled);
            buf.writeBoolean(this.fullSync);
            buf.writeInt(this.coreIds.size());
            for (int id : this.coreIds) {
                buf.writeInt(id);
            }
        }

        public static SubscribeListPayload decode(FriendlyByteBuf buf) {
            boolean master = buf.readBoolean();
            boolean full = buf.readBoolean();
            int len = buf.readInt();
            List<Integer> list = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                list.add(buf.readInt());
            }
            return new SubscribeListPayload(master, full, list);
        }

        public static void handle(SubscribeListPayload payload, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context context = ctxSupplier.get();
            context.enqueueWork(() -> {
                ServerPlayer player = context.getSender();
                if (player != null && canAccessMonitor(player)) {
                    ThreadMetricsTracker.applySubscriptions(player, payload.masterEnabled(), payload.coreIds());
                    if (payload.fullSync() && ThreadMetricsTracker.canSendFullSnapshot(player.getUUID())) {
                        List<CoreSnapshot> list = new ArrayList<>();
                        for (ThreadMetricsTracker.CoreMetrics m : ThreadMetricsTracker.getAll().values()) {
                            list.add(new CoreSnapshot(m.coreId, m.occupiedChairs, m.currentTps, m.getOrderedHistory()));
                        }
                        list.sort(Comparator.comparingInt(CoreSnapshot::coreId));
                        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new SyncPayload(list));
                    }
                }
            });
            context.setPacketHandled(true);
        }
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
            context.enqueueWork(() -> ThreadMonitorScreen.applyFullSnapshot(payload.cores()));
            context.setPacketHandled(true);
        }
    }

    public record TickSamplePayload(int coreId, int slots, float tps, float durationMs) {
        public void encode(FriendlyByteBuf buf) {
            buf.writeInt(this.coreId);
            buf.writeInt(this.slots);
            buf.writeFloat(this.tps);
            buf.writeFloat(this.durationMs);
        }

        public static TickSamplePayload decode(FriendlyByteBuf buf) {
            return new TickSamplePayload(buf.readInt(), buf.readInt(), buf.readFloat(), buf.readFloat());
        }

        public static void handle(TickSamplePayload payload, Supplier<NetworkEvent.Context> ctxSupplier) {
            NetworkEvent.Context context = ctxSupplier.get();
            context.enqueueWork(() -> ThreadMonitorScreen.appendTickSample(
                    payload.coreId(), payload.slots(), payload.tps(), payload.durationMs()
            ));
            context.setPacketHandled(true);
        }
    }
}
