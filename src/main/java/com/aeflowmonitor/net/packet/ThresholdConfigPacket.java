package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.host.FlowMonitorHost;
import com.aeflowmonitor.menu.ItemFlowMonitorMenu;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import appeng.api.parts.IPartHost;
import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 阈值配置包：client -> server 提交。
 * 以整帧配置 NBT 传输，最终落在 FlowMonitorConfig。
 *
 * 定位优先 BlockPos + Direction；若客户端 extraData 缺失导致位置为 (0,0,0)，
 * 自动回退到「发件人当前打开中的菜单」的宿主，确保配置仍能写回真实部件。
 */
public final class ThresholdConfigPacket {

    private final BlockPos pos;
    private final Direction side;
    private final CompoundTag configTag;

    public ThresholdConfigPacket(final BlockPos pos, final Direction side,
                                 final CompoundTag configTag) {
        this.pos = pos;
        this.side = side;
        this.configTag = configTag;
    }

    public BlockPos getPos() {
        return pos;
    }

    public Direction getSide() {
        return side;
    }

    public CompoundTag getConfigTag() {
        return configTag;
    }

    public static void encode(final ThresholdConfigPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        buf.writeNbt(msg.configTag);
    }

    public static ThresholdConfigPacket decode(final FriendlyByteBuf buf) {
        return new ThresholdConfigPacket(buf.readBlockPos(),
                buf.readEnum(Direction.class), buf.readNbt());
    }

    public static void handle(final ThresholdConfigPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            final var sender = ctx.get().getSender();
            if (sender == null || sender.level().isClientSide() || msg.configTag == null) {
                return;
            }
            final FlowMonitorHost host = resolveHost(sender, msg.pos, msg.side);
            if (host == null) {
                AeFlowMonitorMod.LOGGER.warn("ThresholdConfigPacket: no host for {} {}", msg.pos, msg.side);
                return;
            }
            host.getConfig().readFromNbt(msg.configTag);
            markSaved(host);
            AeFlowMonitorMod.LOGGER.info("Threshold config applied at {}", msg.pos);
        });
        ctx.get().setPacketHandled(true);
    }

    /** 世界解析失败时退回「打开中的菜单」宿主（菜单服务端侧持有真实 Part）。 */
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

    private static void markSaved(final FlowMonitorHost host) {
        if (host instanceof AEBasePart part && part.getHost() != null) {
            part.getHost().markForSave();
        } else if (host instanceof BlockEntity be) {
            be.setChanged();
        }
    }
}