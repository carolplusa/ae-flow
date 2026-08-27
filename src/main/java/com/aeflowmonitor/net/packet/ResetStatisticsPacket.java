package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.host.FlowMonitorHost;
import com.aeflowmonitor.menu.ItemFlowMonitorMenu;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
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
 * 手动重置统计包（client -> server）：只清时序样本，保留 GUI 配置。
 * 定位：BlockPos + Direction（ME-Part 所在电缆）；客户端 extraData 缺失时
 * 退回「打开中的菜单」宿主。
 */
public final class ResetStatisticsPacket {

    private final BlockPos pos;
    private final Direction side;

    public ResetStatisticsPacket(final BlockPos pos, final Direction side) {
        this.pos = pos;
        this.side = side;
    }

    public static void encode(final ResetStatisticsPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
    }

    public static ResetStatisticsPacket decode(final FriendlyByteBuf buf) {
        return new ResetStatisticsPacket(buf.readBlockPos(), buf.readEnum(Direction.class));
    }

    public static void handle(final ResetStatisticsPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            final var sender = ctx.get().getSender();
            if (sender == null || sender.level().isClientSide()) {
                return;
            }
            final FlowMonitorHost host = resolveHost(sender, msg.pos, msg.side);
            if (host == null) {
                AeFlowMonitorMod.LOGGER.warn("ResetStatisticsPacket: no host for {} {}", msg.pos, msg.side);
                return;
            }
            host.manualResetStatistics();
        });
        ctx.get().setPacketHandled(true);
    }

    private static FlowMonitorHost resolveHost(final ServerPlayer sender,
                                               final BlockPos pos, final Direction side) {
        final var be = sender.level().getBlockEntity(pos);
        if (be instanceof IPartHost partHost) {
            final var part = partHost.getPart(side);
            if (part instanceof FlowMonitorHost host) {
                return host;
            }
        }
        if (be instanceof FlowMonitorHost host) {
            return host;
        }
        // getHost() 的静态返回类型已是 Host 接口，直接返回即可，无需再 instanceof。
        if (sender.containerMenu instanceof ItemFlowMonitorMenu menu) {
            return menu.getHost();
        }
        if (sender.containerMenu instanceof RateStateTerminalMenu menu) {
            return menu.getHost();
        }
        return null;
    }
}