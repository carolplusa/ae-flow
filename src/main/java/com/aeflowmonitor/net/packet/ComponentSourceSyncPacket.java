package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.client.gui.ClientConfigCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 服务器 -> 客户端：当前 ME 网格上可过滤的“部件来源”列表。
 *
 * 每个条目是部件/机器的物品注册 ID（itemId），客户端据此渲染物品图标按钮。
 * 支持本模组三件套、AE2 原版部件以及 EAE / EAEP 等第三方附加部件。
 */
public final class ComponentSourceSyncPacket {

    /** 一个可过滤部件。id 与 itemId 均为物品注册 ID（例如 ae2:level_emitter）。 */
    public record ComponentSourceEntry(String id, String itemId) {
    }

    private final BlockPos pos;
    private final Direction side;
    private final List<ComponentSourceEntry> entries;

    public ComponentSourceSyncPacket(final BlockPos pos, final Direction side,
                                     final List<ComponentSourceEntry> entries) {
        this.pos = pos == null ? BlockPos.ZERO : pos;
        this.side = side == null ? Direction.UP : side;
        this.entries = entries == null ? List.of() : entries;
    }

    public BlockPos getPos() {
        return pos;
    }

    public Direction getSide() {
        return side;
    }

    public List<ComponentSourceEntry> getEntries() {
        return entries;
    }

    public static void encode(final ComponentSourceSyncPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        buf.writeVarInt(msg.entries.size());
        for (final ComponentSourceEntry e : msg.entries) {
            buf.writeUtf(e.id());
            buf.writeUtf(e.itemId());
        }
    }

    public static ComponentSourceSyncPacket decode(final FriendlyByteBuf buf) {
        final BlockPos pos = buf.readBlockPos();
        final Direction side = buf.readEnum(Direction.class);
        final int count = buf.readVarInt();
        final List<ComponentSourceEntry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new ComponentSourceEntry(buf.readUtf(), buf.readUtf()));
        }
        return new ComponentSourceSyncPacket(pos, side, entries);
    }

    public static void handle(final ComponentSourceSyncPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            if (ctx.get().getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                ClientConfigCache.updateComponentSources(msg);
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
