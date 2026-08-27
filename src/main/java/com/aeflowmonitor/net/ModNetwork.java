package com.aeflowmonitor.net;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.net.packet.BlacklistEditPacket;
import com.aeflowmonitor.net.packet.FlowConfigSyncPacket;
import com.aeflowmonitor.net.packet.FlowSnapshotSyncPacket;
import com.aeflowmonitor.net.packet.ResetStatisticsPacket;
import com.aeflowmonitor.net.packet.StockQueryPacket;
import com.aeflowmonitor.net.packet.StockSyncPacket;
import com.aeflowmonitor.net.packet.RateStateTerminalConfigPacket;
import com.aeflowmonitor.net.packet.RateEmitterConfigPacket;
import com.aeflowmonitor.net.packet.ThresholdConfigPacket;
import com.aeflowmonitor.net.packet.ComponentSourceSyncPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Forge SimpleChannel 网络骨架。
 *
 * 所有包都用“快照同步”语义：客户端不会直接访问服务端服务对象，
 * 只接收已算好的整数速率快照和配置。
 */
public final class ModNetwork {

    private static final String PROTOCOL_VERSION = "1";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(AeFlowMonitorMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals);

    private ModNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.registerMessage(id++, FlowConfigSyncPacket.class,
                FlowConfigSyncPacket::encode, FlowConfigSyncPacket::decode,
                FlowConfigSyncPacket::handle);
        CHANNEL.registerMessage(id++, FlowSnapshotSyncPacket.class,
                FlowSnapshotSyncPacket::encode, FlowSnapshotSyncPacket::decode,
                FlowSnapshotSyncPacket::handle);
        CHANNEL.registerMessage(id++, ThresholdConfigPacket.class,
                ThresholdConfigPacket::encode, ThresholdConfigPacket::decode,
                ThresholdConfigPacket::handle);
        CHANNEL.registerMessage(id++, BlacklistEditPacket.class,
                BlacklistEditPacket::encode, BlacklistEditPacket::decode,
                BlacklistEditPacket::handle);
        CHANNEL.registerMessage(id++, RateEmitterConfigPacket.class,
                RateEmitterConfigPacket::encode, RateEmitterConfigPacket::decode,
                RateEmitterConfigPacket::handle);
        CHANNEL.registerMessage(id++, RateStateTerminalConfigPacket.class,
                RateStateTerminalConfigPacket::encode, RateStateTerminalConfigPacket::decode,
                RateStateTerminalConfigPacket::handle);
        CHANNEL.registerMessage(id++, ResetStatisticsPacket.class,
                ResetStatisticsPacket::encode, ResetStatisticsPacket::decode,
                ResetStatisticsPacket::handle);
        CHANNEL.registerMessage(id++, StockQueryPacket.class,
                StockQueryPacket::encode, StockQueryPacket::decode,
                StockQueryPacket::handle);
        CHANNEL.registerMessage(id++, StockSyncPacket.class,
                StockSyncPacket::encode, StockSyncPacket::decode,
                StockSyncPacket::handle);
        CHANNEL.registerMessage(id++, ComponentSourceSyncPacket.class,
                ComponentSourceSyncPacket::encode, ComponentSourceSyncPacket::decode,
                ComponentSourceSyncPacket::handle);
    }

    public static SimpleChannel getChannel() {
        return CHANNEL;
    }

    /** 发送给打开某 GUI 的单个玩家。 */
    public static void sendToPlayer(final Object packet, final net.minecraft.server.level.ServerPlayer player) {
        CHANNEL.sendTo(packet, player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }
}
