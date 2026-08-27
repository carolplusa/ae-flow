package com.aeflowmonitor.menu;

import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.host.RateStateTerminalHost;
import com.aeflowmonitor.net.ModNetwork;
import com.aeflowmonitor.net.packet.FlowConfigSyncPacket;
import com.aeflowmonitor.net.packet.FlowSnapshotSyncPacket;
import com.aeflowmonitor.registry.ModMenus;
import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkDirection;

import java.util.List;

/**
 * RateStateTerminal 菜单。
 * 服务端构造时传入真实宿主（ME-Part）；客户端由 MenuType 工厂从网络包读取
 * 「电缆 BlockPos + Part 方向」，并尝试解析宿主。
 * 快照与配置每 2 tick（0.1 秒）推送一次；客户端宿主解析失败时由
 * ClientSnapshotCache / ClientConfigCache 的「最近一次」入口兜底。
 *
 * 终端注册 36 个玩家背包槽位：物品格页（G）下方直接显示玩家主背包与快捷栏，文本/柱状图页用不透明面板盖住。
 */
public class RateStateTerminalMenu extends AbstractContainerMenu {

    private final RateStateTerminalHost host;
    private final Player opener;
    private final BlockPos hostPos;
    private final Direction hostSide;
    private int syncCounter;

    public RateStateTerminalMenu(final int id, final Inventory playerInventory,
                                 final RateStateTerminalHost host) {
        this(id, playerInventory, host, hostPosOf(host), hostSideOf(host));
    }

    public RateStateTerminalMenu(final int id, final Inventory playerInventory,
                                 final RateStateTerminalHost host,
                                 final BlockPos hostPos, final Direction hostSide) {
        super(ModMenus.RATE_STATE_TERMINAL.get(), id);
        addPlayerInventorySlots(playerInventory);
        this.host = host;
        this.opener = playerInventory.player;
        this.hostPos = hostPos;
        this.hostSide = hostSide;
        // 服务端创建菜单时立即推送一次配置快照（客户端缓存兜底显示）。
        if (!opener.level().isClientSide() && opener instanceof ServerPlayer
                && host != null) {
            pushConfig();
        }
    }


    /** 玩家物品栏槽位：与 AE2 终端布局一致（主背包 3 行 + 快捷栏 1 行）。
     * 坐标为 GUI 相对坐标，AbstractContainerScreen 渲染时自动加 leftPos/topPos。
     * 客户端/服务端共用同一构造器，双方槽位顺序一致才能正常取放物品。 */
    private void addPlayerInventorySlots(final Inventory inv) {
        for (int row = 0; row < 3; ++row) {
            for (int col = 0; col < 9; ++col) {
                this.addSlot(new Slot(inv, col + row * 9 + 9,
                        8 + col * 18, 122 + row * 18));
            }
        }
        for (int col = 0; col < 9; ++col) {
            this.addSlot(new Slot(inv, col, 8 + col * 18, 180));
        }
    }

    public RateStateTerminalHost getHost() {
        return host;
    }

    public BlockPos getHostPos() {
        return hostPos;
    }

    public Direction getHostSide() {
        return hostSide;
    }

    @Override
    public boolean stillValid(final Player player) {
        return true; // 绕过 AE security
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (++syncCounter % 2 != 0) {
            return;
        }
        if (!(opener instanceof ServerPlayer serverPlayer) || host == null
                || opener.level().isClientSide()) {
            return;
        }
        // 服务端 host 已实现完整显示过滤链。
        final List<KeyRateSnapshot> snapshots = host.getDisplayedSnapshots();
        com.aeflowmonitor.AeFlowMonitorMod.LOGGER.debug(
                "RateStateTerminalMenu.broadcast pos={} side={} snapshots={}",
                hostPos, hostSide, snapshots.size());
        ModNetwork.getChannel().sendTo(
                new FlowSnapshotSyncPacket(hostPos, hostSide, snapshots),
                serverPlayer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
        pushConfig();
    }

    /** 配置快照推送：终端配置 + 显示模式/搜索/条数。 */
    private void pushConfig() {
        if (!(opener instanceof ServerPlayer serverPlayer) || host == null
                || opener.level().isClientSide()) {
            return;
        }
        ModNetwork.getChannel().sendTo(
                new FlowConfigSyncPacket(hostPos, hostSide,
                        FlowConfigSyncPacket.Kind.RATE_STATE_TERMINAL,
                        host.getConfig(), null,
                        host.getDisplayMode().ordinal(), host.getSearchText(),
                        host.getMaxDisplayEntries(),
                        host.isNetworkConnected(), false, 0L),
                serverPlayer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    private static BlockPos hostPosOf(final RateStateTerminalHost host) {
        if (host instanceof AEBasePart part && part.getBlockEntity() != null) {
            return part.getBlockEntity().getBlockPos();
        }
        return BlockPos.ZERO;
    }

    private static Direction hostSideOf(final RateStateTerminalHost host) {
        if (host instanceof AEBasePart part) {
            return part.getSide();
        }
        return Direction.UP;
    }

    @Override
    public ItemStack quickMoveStack(final Player player, final int index) {
        return ItemStack.EMPTY;
    }
}
