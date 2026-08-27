package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.client.gui.ClientStockCache;
import com.aeflowmonitor.data.LogicalAeKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 库存回传包（server -> client）。
 *
 * 服务端 StockQueryPacket 处理完成后，把 AE2 只读查询到的库存值回给打开终端 GUI 的玩家。
 */
public final class StockSyncPacket {

    private final BlockPos pos;
    private final Direction side;
    private final LogicalAeKey key;
    private final long stock;

    public StockSyncPacket(final BlockPos pos, final Direction side,
                           final LogicalAeKey key, final long stock) {
        this.pos = pos == null ? BlockPos.ZERO : pos;
        this.side = side == null ? Direction.UP : side;
        this.key = key;
        this.stock = Math.max(0L, stock);
    }

    public static void sendTo(final ServerPlayer player,
                              final BlockPos pos, final Direction side,
                              final LogicalAeKey key, final long stock) {
        com.aeflowmonitor.net.ModNetwork.getChannel().sendTo(
                new StockSyncPacket(pos, side, key, stock),
                player.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    public static void encode(final StockSyncPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        encodeKey(msg.key, buf);
        buf.writeLong(msg.stock);
    }

    public static StockSyncPacket decode(final FriendlyByteBuf buf) {
        final BlockPos pos = buf.readBlockPos();
        final Direction side = buf.readEnum(Direction.class);
        final LogicalAeKey key = decodeKey(buf);
        final long stock = buf.readLong();
        return new StockSyncPacket(pos, side, key, stock);
    }

    public static void handle(final StockSyncPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            if (ctx.get().getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                ClientStockCache.put(msg.pos, msg.side, msg.key, msg.stock);
            }
        });
        ctx.get().setPacketHandled(true);
    }

    private static void encodeKey(final LogicalAeKey key, final FriendlyByteBuf buf) {
        buf.writeEnum(key.getType());
        buf.writeUtf(key.getRegistryName());
        buf.writeUtf(key.getDisplayName());
    }

    private static LogicalAeKey decodeKey(final FriendlyByteBuf buf) {
        return new LogicalAeKey(buf.readEnum(LogicalAeKey.KeyType.class),
                buf.readUtf(), buf.readUtf());
    }
}