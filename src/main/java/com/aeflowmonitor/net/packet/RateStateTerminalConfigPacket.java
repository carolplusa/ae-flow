package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.host.RateStateTerminalHost;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import com.aeflowmonitor.part.RateStateTerminalPart;
import appeng.api.parts.IPartHost;
import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * RateStateTerminal 显示配置同步包（client -> server）：
 * 显示模式（文本/柱状图）、搜索词、最大显示条数。
 * 服务端写回部件字段并持久化，下次快照推送即生效。
 * 若客户端 extraData 缺失导致位置为 (0,0,0)，退回「打开中的菜单」宿主应用。
 */
public final class RateStateTerminalConfigPacket {

    private final BlockPos pos;
    private final Direction side;
    private final int displayModeOrdinal;
    private final String searchText;
    private final int maxDisplayEntries;

    public RateStateTerminalConfigPacket(final BlockPos pos, final Direction side,
                                         final int displayModeOrdinal, final String searchText,
                                         final int maxDisplayEntries) {
        this.pos = pos;
        this.side = side;
        this.displayModeOrdinal = displayModeOrdinal;
        this.searchText = searchText == null ? "" : searchText;
        this.maxDisplayEntries = maxDisplayEntries;
    }

    public static void encode(final RateStateTerminalConfigPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        buf.writeVarInt(msg.displayModeOrdinal);
        buf.writeUtf(msg.searchText);
        buf.writeVarInt(msg.maxDisplayEntries);
    }

    public static RateStateTerminalConfigPacket decode(final FriendlyByteBuf buf) {
        return new RateStateTerminalConfigPacket(
                buf.readBlockPos(), buf.readEnum(Direction.class),
                buf.readVarInt(), buf.readUtf(), buf.readVarInt());
    }

    public static void handle(final RateStateTerminalConfigPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            final var sender = ctx.get().getSender();
            if (sender == null || sender.level().isClientSide()) {
                return;
            }
            final RateStateTerminalHost host = resolveHost(sender, msg.pos, msg.side);
            if (host == null) {
                AeFlowMonitorMod.LOGGER.warn(
                        "RateStateTerminalConfigPacket: no host for {} {}", msg.pos, msg.side);
                return;
            }
            final RateStateTerminalPart.DisplayMode[] modes =
                    RateStateTerminalPart.DisplayMode.values();
            final RateStateTerminalPart.DisplayMode mode =
                    msg.displayModeOrdinal >= 0 && msg.displayModeOrdinal < modes.length
                            ? modes[msg.displayModeOrdinal]
                            : RateStateTerminalPart.DisplayMode.TEXT_LIST;
            host.setDisplayMode(mode);
            host.setSearchText(msg.searchText);
            host.setMaxDisplayEntries(Math.max(1, Math.min(200, msg.maxDisplayEntries)));
            markSaved(host);
            AeFlowMonitorMod.LOGGER.debug("RateStateTerminal display config updated at {}", msg.pos);
        });
        ctx.get().setPacketHandled(true);
    }

    private static RateStateTerminalHost resolveHost(final ServerPlayer sender,
                                                     final BlockPos pos, final Direction side) {
        final var be = sender.level().getBlockEntity(pos);
        if (be instanceof IPartHost partHost) {
            final var part = partHost.getPart(side);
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

    private static void markSaved(final RateStateTerminalHost host) {
        if (host instanceof AEBasePart part && part.getHost() != null) {
            part.getHost().markForSave();
        } else if (host instanceof BlockEntity be) {
            be.setChanged();
        }
    }
}