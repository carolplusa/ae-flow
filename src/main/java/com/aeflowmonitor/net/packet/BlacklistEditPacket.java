package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.grid.GridServiceManager;
import com.aeflowmonitor.host.FlowMonitorHost;
import com.aeflowmonitor.menu.ItemFlowMonitorMenu;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import com.aeflowmonitor.service.BlacklistEntry;
import com.aeflowmonitor.service.BlacklistMatcher;
import appeng.api.parts.IPartHost;
import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 黑名单热编辑包：条目列表以 "TYPE|pattern" 字符串传输。
 *
 * 携带当前 GUI 的 BlockPos + Direction，服务端把新列表写回对应部件的
 * FlowMonitorConfig（NBT 持久化），并调用 BlacklistMatcher.reload(...)——这是
 * 唯一允许黑名单匹配缓存失效的位置。
 * 若客户端位置键缺失（extraData 问题），退回「打开中的菜单」宿主应用。
 */
public final class BlacklistEditPacket {

    private final BlockPos pos;
    private final Direction side;
    private final List<String> entries;

    public BlacklistEditPacket(final BlockPos pos, final Direction side,
                               final List<String> entries) {
        this.pos = pos;
        this.side = side;
        this.entries = entries == null ? List.of() : entries;
    }

    public BlockPos getPos() {
        return pos;
    }

    public Direction getSide() {
        return side;
    }

    public List<String> getEntries() {
        return entries;
    }

    public static void encode(final BlacklistEditPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        buf.writeVarInt(msg.entries.size());
        for (final String entry : msg.entries) {
            buf.writeUtf(entry);
        }
    }

    public static BlacklistEditPacket decode(final FriendlyByteBuf buf) {
        final BlockPos pos = buf.readBlockPos();
        final Direction side = buf.readEnum(Direction.class);
        final int size = buf.readVarInt();
        final List<String> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(buf.readUtf());
        }
        return new BlacklistEditPacket(pos, side, entries);
    }

    public static void handle(final BlacklistEditPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            final var sender = ctx.get().getSender();
            if (sender == null || sender.level().isClientSide()) {
                return;
            }
            final List<BlacklistEntry> parsed = new ArrayList<>();
            for (final String line : msg.entries) {
                if (line == null || line.isBlank()) {
                    continue;
                }
                final int split = line.indexOf('|');
                if (split <= 0) {
                    continue;
                }
                try {
                    final BlacklistEntry.MatchType type =
                            BlacklistEntry.MatchType.valueOf(line.substring(0, split));
                    parsed.add(new BlacklistEntry(type, line.substring(split + 1)));
                } catch (final IllegalArgumentException ignored) {
                    // 非法类型行跳过，不影响其它条目。
                }
            }

            final FlowMonitorHost host = resolveHost(sender, msg.pos, msg.side);
            if (host == null) {
                AeFlowMonitorMod.LOGGER.warn("BlacklistEditPacket: no host for {} {}", msg.pos, msg.side);
                return;
            }
            host.getConfig().getBlacklist().clear();
            host.getConfig().getBlacklist().addAll(parsed);
            markSaved(host);

            // 全局匹配器重载；黑名单缓存由此失效并重建。
            final BlacklistMatcher matcher = GridServiceManager.getBlacklist();
            matcher.reload(parsed);
            AeFlowMonitorMod.LOGGER.info(
                    "Blacklist hot-edited by {}: {} entries.", sender.getGameProfile().getName(), parsed.size());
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

    private static void markSaved(final FlowMonitorHost host) {
        if (host instanceof AEBasePart part && part.getHost() != null) {
            part.getHost().markForSave();
        } else if (host instanceof BlockEntity be) {
            be.setChanged();
        }
    }
}