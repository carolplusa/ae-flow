package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.host.RateStateTerminalHost;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 库存查询包（client -> server）。
 *
 * RateStateTerminal 界面点击 AEKey 条目时发送；服务端解析对应 RateStateTerminalHost，
 * 通过 AE2 储存服务只读查询当前库存，并回复 StockSyncPacket。观察只读，不改动任何 AE2 逻辑。
 */
public final class StockQueryPacket {

    private final BlockPos pos;
    private final Direction side;
    private final LogicalAeKey key;

    public StockQueryPacket(final BlockPos pos, final Direction side, final LogicalAeKey key) {
        this.pos = pos == null ? BlockPos.ZERO : pos;
        this.side = side == null ? Direction.UP : side;
        this.key = key;
    }

    public BlockPos getPos() {
        return pos;
    }

    public Direction getSide() {
        return side;
    }

    public LogicalAeKey getKey() {
        return key;
    }

    public static void encode(final StockQueryPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        encodeKey(msg.key, buf);
    }

    public static StockQueryPacket decode(final FriendlyByteBuf buf) {
        final BlockPos pos = buf.readBlockPos();
        final Direction side = buf.readEnum(Direction.class);
        final LogicalAeKey key = decodeKey(buf);
        return new StockQueryPacket(pos, side, key);
    }

    public static void handle(final StockQueryPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            final ServerPlayer sender = ctx.get().getSender();
            if (sender == null || sender.level().isClientSide() || msg.key == null) {
                return;
            }
            final RateStateTerminalHost host = resolveHost(sender, msg.pos, msg.side);
            if (host == null) {
                AeFlowMonitorMod.LOGGER.warn(
                        "StockQueryPacket: no RateStateTerminalHost at {} side {}", msg.pos, msg.side);
                return;
            }
            final long stock = host.getCurrentStock(msg.key);
            AeFlowMonitorMod.LOGGER.debug("StockQueryPacket: {} -> {} stock={}",
                    msg.key, msg.pos, stock);
            StockSyncPacket.sendTo(sender, msg.pos, msg.side, msg.key, stock);
        });
        ctx.get().setPacketHandled(true);
    }

    private static RateStateTerminalHost resolveHost(final ServerPlayer sender,
                                                     final BlockPos pos, final Direction side) {
        final BlockEntity be = sender.level().getBlockEntity(pos);
        if (be instanceof IPartHost partHost) {
            final IPart part = partHost.getPart(side);
            if (part instanceof RateStateTerminalHost host) {
                return host;
            }
        }
        if (be instanceof RateStateTerminalHost host) {
            return host;
        }
        if (sender.containerMenu instanceof RateStateTerminalMenu menu) {
            return menu.getHost();
        }
        return null;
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