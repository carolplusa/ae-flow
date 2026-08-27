package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.client.gui.ClientConfigCache;
import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.config.RateEmitterConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 配置同步包（server -> client）。
 *
 * 菜单打开瞬间与每秒广播时由服务端主机推送，客户端写入 ClientConfigCache。
 * 这样即使客户端无法从 world 解析 ME-Part，GUI 仍能显示阈值/黑名单/指标/红石状态，
 * 按钮改动仍可通过 C2S 包回发（服务端用「打开中的菜单宿主」兜底应用）。
 *
 * 不使用原始配置对象引用（客户端无法直达服务端对象），只传 NBT 快照。
 */
public final class FlowConfigSyncPacket {

    /** 三种 GUI 宿主类型。 */
    public enum Kind {
        ITEM_FLOW_MONITOR,
        RATE_STATE_TERMINAL,
        RATE_EMITTER
    }

    private final BlockPos pos;
    private final Direction side;
    private final Kind kind;
    private final FlowMonitorConfig monitorConfig;
    private final RateEmitterConfig emitterConfig;
    private final int displayModeOrdinal;
    private final String searchText;
    private final int maxDisplayEntries;
    private final boolean networkConnected;
    private final int redstoneOutput;
    private final long currentRatePerSecond;

    public FlowConfigSyncPacket(final BlockPos pos, final Direction side, final Kind kind,
                                final FlowMonitorConfig monitorConfig,
                                final RateEmitterConfig emitterConfig,
                                final int displayModeOrdinal, final String searchText,
                                final int maxDisplayEntries,
                                final boolean networkConnected, final boolean redstoneOutput,
                                final long currentRatePerSecond) {
        this.pos = pos == null ? BlockPos.ZERO : pos;
        this.side = side == null ? Direction.UP : side;
        this.kind = kind == null ? Kind.ITEM_FLOW_MONITOR : kind;
        this.monitorConfig = monitorConfig;
        this.emitterConfig = emitterConfig;
        this.displayModeOrdinal = Math.max(0, displayModeOrdinal);
        this.searchText = searchText == null ? "" : searchText;
        this.maxDisplayEntries = Math.max(1, Math.min(200, maxDisplayEntries));
        this.networkConnected = networkConnected;
        this.redstoneOutput = redstoneOutput ? 15 : 0;
        this.currentRatePerSecond = Math.max(0L, currentRatePerSecond);
    }

    public BlockPos getPos() {
        return pos;
    }

    public Direction getSide() {
        return side;
    }

    public Kind getKind() {
        return kind;
    }

    public FlowMonitorConfig getMonitorConfig() {
        return monitorConfig;
    }

    public RateEmitterConfig getEmitterConfig() {
        return emitterConfig;
    }

    public int getDisplayModeOrdinal() {
        return displayModeOrdinal;
    }

    public String getSearchText() {
        return searchText;
    }

    public int getMaxDisplayEntries() {
        return maxDisplayEntries;
    }

    public boolean isNetworkConnected() {
        return networkConnected;
    }

    public boolean isRedstoneOutput() {
        return redstoneOutput > 0;
    }

    public int getRedstoneOutput() {
        return redstoneOutput;
    }

    public long getCurrentRatePerSecond() {
        return currentRatePerSecond;
    }

    public static void encode(final FlowConfigSyncPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        buf.writeEnum(msg.kind);
        buf.writeBoolean(msg.monitorConfig != null);
        if (msg.monitorConfig != null) {
            buf.writeNbt(msg.monitorConfig.writeToNbt());
        }
        buf.writeBoolean(msg.emitterConfig != null);
        if (msg.emitterConfig != null) {
            buf.writeNbt(msg.emitterConfig.writeToNbt());
        }
        buf.writeVarInt(msg.displayModeOrdinal);
        buf.writeUtf(msg.searchText);
        buf.writeVarInt(msg.maxDisplayEntries);
        buf.writeBoolean(msg.networkConnected);
        buf.writeBoolean(msg.redstoneOutput > 0);
        buf.writeLong(msg.currentRatePerSecond);
    }

    public static FlowConfigSyncPacket decode(final FriendlyByteBuf buf) {
        final BlockPos pos = buf.readBlockPos();
        final Direction side = buf.readEnum(Direction.class);
        final Kind kind = buf.readEnum(Kind.class);
        FlowMonitorConfig monitorConfig = null;
        if (buf.readBoolean()) {
            final CompoundTag tag = buf.readNbt();
            if (tag != null) {
                monitorConfig = new FlowMonitorConfig();
                monitorConfig.readFromNbt(tag);
            }
        }
        RateEmitterConfig emitterConfig = null;
        if (buf.readBoolean()) {
            final CompoundTag tag = buf.readNbt();
            if (tag != null) {
                emitterConfig = new RateEmitterConfig();
                emitterConfig.readFromNbt(tag);
            }
        }
        final int modeOrdinal = buf.readVarInt();
        final String searchText = buf.readUtf();
        final int maxDisplayEntries = buf.readVarInt();
        final boolean connected = buf.readBoolean();
        final boolean redstone = buf.readBoolean();
        final long currentRate = buf.readLong();
        return new FlowConfigSyncPacket(pos, side, kind, monitorConfig, emitterConfig,
                modeOrdinal, searchText, maxDisplayEntries,
                connected, redstone, currentRate);
    }

    public static void handle(final FlowConfigSyncPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            if (ctx.get().getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                ClientConfigCache.update(msg);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}