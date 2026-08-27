package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.config.RateEmitterConfig;
import com.aeflowmonitor.host.RateEmitterHost;
import com.aeflowmonitor.menu.RateEmitterMenu;
import appeng.api.parts.IPart;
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
 * RateEmitter 配置同步包（client -> server）：指标、阈值、条件（大于/小于）。
 * 过滤槽内容走普通容器能力同步，不在此包重复。
 *
 * 定位优先 BlockPos + Direction；若客户端 extraData 缺失导致位置为 (0,0,0)，
 * 自动回退到「发件人当前打开中的 RateEmitter 菜单」的宿主。
 */
public final class RateEmitterConfigPacket {

    private final BlockPos pos;
    private final Direction side;
    private final int metricOrdinal;
    private final int conditionOrdinal;
    private final long threshold;

    public RateEmitterConfigPacket(final BlockPos pos, final Direction side,
                                   final int metricOrdinal, final int conditionOrdinal,
                                   final long threshold) {
        this.pos = pos;
        this.side = side;
        this.metricOrdinal = metricOrdinal;
        this.conditionOrdinal = conditionOrdinal;
        this.threshold = threshold;
    }

    public BlockPos getPos() {
        return pos;
    }

    public Direction getSide() {
        return side;
    }

    public int getMetricOrdinal() {
        return metricOrdinal;
    }

    public int getConditionOrdinal() {
        return conditionOrdinal;
    }

    public long getThreshold() {
        return threshold;
    }

    public static void encode(final RateEmitterConfigPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        buf.writeVarInt(msg.metricOrdinal);
        buf.writeVarInt(msg.conditionOrdinal);
        buf.writeLong(msg.threshold);
    }

    public static RateEmitterConfigPacket decode(final FriendlyByteBuf buf) {
        return new RateEmitterConfigPacket(
                buf.readBlockPos(),
                buf.readEnum(Direction.class),
                buf.readVarInt(),
                buf.readVarInt(),
                buf.readLong());
    }

    public static void handle(final RateEmitterConfigPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            final var sender = ctx.get().getSender();
            if (sender == null || sender.level().isClientSide()) {
                return;
            }
            final RateEmitterHost host = resolveHost(sender, msg.pos, msg.side);
            if (host == null) {
                AeFlowMonitorMod.LOGGER.warn("RateEmitterConfigPacket: no host for {} {}", msg.pos, msg.side);
                return;
            }
            final RateEmitterConfig config = host.getConfig();
            final RateEmitterConfig.Metric[] metrics = RateEmitterConfig.Metric.values();
            final RateEmitterConfig.Condition[] conditions = RateEmitterConfig.Condition.values();
            if (msg.metricOrdinal >= 0 && msg.metricOrdinal < metrics.length) {
                config.setMetric(metrics[msg.metricOrdinal]);
            }
            if (msg.conditionOrdinal >= 0 && msg.conditionOrdinal < conditions.length) {
                config.setCondition(conditions[msg.conditionOrdinal]);
            }
            // 阈值只取非负整数，截断异常大值防止配置破坏。
            config.setThreshold(Math.max(0L, Math.min(99_999_999L, msg.threshold)));
            markSaved(host);
            AeFlowMonitorMod.LOGGER.info("RateEmitter config updated at {}", msg.pos);
        });
        ctx.get().setPacketHandled(true);
    }

    private static RateEmitterHost resolveHost(final ServerPlayer sender,
                                               final BlockPos pos, final Direction side) {
        final var be = sender.level().getBlockEntity(pos);
        if (be instanceof IPartHost partHost) {
            final IPart part = partHost.getPart(side);
            if (part instanceof RateEmitterHost host) {
                return host;
            }
        }
        if (be instanceof RateEmitterHost host) {
            return host;
        }
        if (sender.containerMenu instanceof RateEmitterMenu menu) {
            return menu.getHost();
        }
        return null;
    }

    private static void markSaved(final RateEmitterHost host) {
        if (host instanceof AEBasePart part && part.getHost() != null) {
            part.getHost().markForSave();
        } else if (host instanceof BlockEntity be) {
            be.setChanged();
        }
    }
}