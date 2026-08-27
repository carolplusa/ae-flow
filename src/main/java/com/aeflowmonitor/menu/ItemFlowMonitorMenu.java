package com.aeflowmonitor.menu;

import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.grid.GridServiceManager;
import com.aeflowmonitor.host.FlowMonitorHost;
import com.aeflowmonitor.net.ModNetwork;
import com.aeflowmonitor.net.packet.FlowConfigSyncPacket;
import com.aeflowmonitor.net.packet.ComponentSourceSyncPacket;
import com.aeflowmonitor.net.packet.FlowSnapshotSyncPacket;
import com.aeflowmonitor.part.ItemFlowMonitorPart;
import com.aeflowmonitor.service.ComponentSourceCollector;
import com.aeflowmonitor.registry.ModMenus;
import appeng.api.inventories.InternalInventory;
import appeng.api.parts.IPart;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.UpgradeInventories;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.FakeSlot;
import appeng.menu.slot.IOptionalSlotHost;
import appeng.menu.slot.OptionalFakeSlot;
import appeng.menu.slot.RestrictedInputSlot;
import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.NetworkDirection;

import java.util.ArrayList;
import java.util.List;

/**
 * ItemFlowMonitor 菜单（过滤/升级页按“ME 输入总线”样式重做）。
 *
 * 布局（176x251，仿 storagebus 结构）：
 * - 过滤槽：3 列 x 6 行，起点 (8,29)。默认常开 2 行（6 格），
 *   每张容量卡解锁后续 1 行（3 格），最多 6 行 18 格；
 * - 升级槽：3 格竖排于右上侧 (139,6 / 26 / 46)，放模糊 / 反相 / 容量卡；
 * - 玩家背包：底部两段，保证“从背包拿起物品点过滤槽进行标记”可用。
 *
 * 交互要点：
 * - 过滤槽是 AE2 FakeSlot，点击走 AE2 InventoryActionPacket（支持背包标记、
 *   空手取走、右键单放），JEI 拖放由 ItemFlowMonitorJeiPlugin 提供各槽目标。
 * - 升级槽是 AE2 RestrictedInputSlot，只能放已注册到本机的三张升级卡。
 * - 槽坐标直接写在菜单上，与屏幕手动画出的格子一一对应，悬浮/点击不再错位。
 */
public class ItemFlowMonitorMenu extends AEBaseMenu implements IOptionalSlotHost {

    private final FlowMonitorHost host;
    private final Player opener;
    private final BlockPos hostPos;
    private final Direction hostSide;
    private int syncCounter;

    public ItemFlowMonitorMenu(final int id, final Inventory playerInventory,
                               final FlowMonitorHost host) {
        this(id, playerInventory, host, hostPosOf(host), hostSideOf(host));
    }

    public ItemFlowMonitorMenu(final int id, final Inventory playerInventory,
                               final FlowMonitorHost host,
                               final BlockPos hostPos, final Direction hostSide) {
        super(ModMenus.ITEM_FLOW_MONITOR.get(), id, playerInventory,
                menuTargetOf(host, playerInventory, hostPos));
        this.host = host;
        this.opener = playerInventory.player;
        this.hostPos = hostPos;
        this.hostSide = hostSide;

        // ===== 过滤槽：3 列 x 6 行 =====
        // 前 2 行是常开的 FakeSlot；后 4 行用 OptionalFakeSlot，
        // 由 isSlotEnabled(group)（容量卡数量 > group）决定是否解锁。
        final InternalInventory filterInv = host != null
                ? host.getFilterInventory() : InternalInventory.empty();
        for (int row = 0; row < 6; row++) {
            for (int col = 0; col < 3; col++) {
                final int index = row * 3 + col;
                final FakeSlot slot;
                if (row < 2) {
                    slot = new FakeSlot(filterInv, index);
                } else {
                    slot = new OptionalFakeSlot(filterInv, this, index, row - 2);
                }
                // 槽位坐标由 client/gui/style/item_flow_monitor.json 的 CONFIG 网格定义，
                // 1.20.1 Slot.x/y 是 final，不能在构造后赋值。
                addSlot(slot, SlotSemantics.CONFIG);
            }
        }

        // ===== 升级槽：3 格，右上竖排（模糊 / 反相 / 容量） =====
        final IUpgradeInventory upgradeInv = host instanceof IUpgradeableObject uo
                ? uo.getUpgrades() : UpgradeInventories.empty();
        for (int i = 0; i < 3; i++) {
            final RestrictedInputSlot slot = new RestrictedInputSlot(
                    RestrictedInputSlot.PlacableItemType.UPGRADES, upgradeInv, i);
            // 升级槽坐标由样式文件的 UPGRADE 语义定义，同上不手动赋值。
            addSlot(slot, SlotSemantics.UPGRADE);
        }

        // ===== 玩家背包（底部显示，用于“物品栏输入”标记过滤槽） =====
        for (int i = 9; i < playerInventory.items.size(); i++) {
            addSlot(new Slot(playerInventory, i,
                            8 + (i - 9) % 9 * 18, 115 + (i - 9) / 9 * 18),
                    SlotSemantics.PLAYER_INVENTORY);
        }
        for (int i = 0; i < 9; i++) {
            addSlot(new Slot(playerInventory, i, 8 + i * 18, 209),
                    SlotSemantics.PLAYER_HOTBAR);
        }

        // 服务端创建菜单时立即推送一次配置快照（客户端缓存兜底显示）。
        if (!opener.level().isClientSide() && opener instanceof ServerPlayer
                && host != null) {
            pushConfig();
        }
    }

    @Override
    public boolean isSlotEnabled(final int groupIndex) {
        return host instanceof ItemFlowMonitorPart part
                && part.isFilterSlotRowEnabled(groupIndex);
    }

    public FlowMonitorHost getHost() {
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
        final List<KeyRateSnapshot> snapshots = buildSnapshots();
        ModNetwork.getChannel().sendTo(
                new FlowSnapshotSyncPacket(hostPos, hostSide, snapshots),
                serverPlayer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
        // 每秒同时刷新配置与连接状态（含过滤/黑名单/组件过滤的展示）。
        pushConfig();
        sendComponentSources();
    }

    /** 支持切换查看不同 AEKey：发送活跃列表（按吞吐量降序）。 */
    private List<KeyRateSnapshot> buildSnapshots() {
        if (!(host instanceof ItemFlowMonitorPart part)) {
            return List.of();
        }
        final var node = part.getGridNode();
        if (node == null || node.getGrid() == null) {
            return List.of();
        }
        final var service = GridServiceManager.getServiceForGrid(node.getGrid());
        if (service == null) {
            return List.of();
        }
        final List<KeyRateSnapshot> out = new ArrayList<>();
        // 多槽过滤器判定：白名单显示命中项 / 黑名单排除命中项，反相卡反转。
        final List<LogicalAeKey> active = service.activeKeysSorted();
        final int cap = Math.min(200, Math.max(1, part.getEffectiveMaxDisplayEntries()));
        for (int i = 0; i < Math.min(cap, active.size()); i++) {
            final LogicalAeKey key = active.get(i);
            if (!part.isKeyAllowedByFilter(key)) {
                continue;
            }
            final var snapshot = service.buildSnapshot(key, 20);
            if (snapshot != null) {
                out.add(snapshot);
            }
        }
        return out;
    }

    /** 推送可过滤部件列表（组件过滤页的图标按钮数据源）。 */
    private void sendComponentSources() {
        if (!(opener instanceof ServerPlayer serverPlayer) || !(host instanceof ItemFlowMonitorPart part)) {
            return;
        }
        final var node = part.getGridNode();
        if (node == null || node.getGrid() == null) {
            return;
        }
        final var entries = ComponentSourceCollector.collect(node.getGrid());
        ModNetwork.getChannel().sendTo(
                new ComponentSourceSyncPacket(hostPos, hostSide,
                        entries.stream().map(e -> new ComponentSourceSyncPacket.ComponentSourceEntry(
                                e.id(), e.itemId())).toList()),
                serverPlayer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    private void pushConfig() {
        if (!(opener instanceof ServerPlayer serverPlayer) || host == null
                || opener.level().isClientSide()) {
            return;
        }
        if (host instanceof ItemFlowMonitorPart part) {
            part.refreshUpgradeSnapshot();
        }
        ModNetwork.getChannel().sendTo(
                new FlowConfigSyncPacket(hostPos, hostSide,
                        FlowConfigSyncPacket.Kind.ITEM_FLOW_MONITOR,
                        host.getConfig(), null, 0, "", 0,
                        host.isNetworkConnected(), false, 0L),
                serverPlayer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    private static BlockPos hostPosOf(final FlowMonitorHost host) {
        if (host instanceof AEBasePart part && part.getBlockEntity() != null) {
            return part.getBlockEntity().getBlockPos();
        }
        return BlockPos.ZERO;
    }

    private static Direction hostSideOf(final FlowMonitorHost host) {
        if (host instanceof AEBasePart part) {
            return part.getSide();
        }
        return Direction.UP;
    }

    /**
     * AEBaseMenu 构造要求 target 必须是 BlockEntity / IPart / ItemMenuHost 三者之一。
     * 优先用部件本体，解析失败时退回 CableBus 外壳 BE；两者都没有则视为数据错误。
     */
    private static Object menuTargetOf(final FlowMonitorHost host,
                                       final Inventory playerInventory,
                                       final BlockPos hostPos) {
        if (host instanceof IPart part) {
            return part;
        }
        if (host instanceof BlockEntity be) {
            return be;
        }
        if (hostPos != null && playerInventory.player != null) {
            final BlockEntity be = playerInventory.player.level().getBlockEntity(hostPos);
            if (be != null) {
                return be;
            }
        }
        //@MANUAL_REVIEW: 理论上玩家点击方块时客户端/服务端必能解析出 BE 或部件；此处为最后兜底。
        throw new IllegalArgumentException(
                "ItemFlowMonitorMenu: cannot resolve a menu target for host key pos=" + hostPos);
    }

    @Override
    public ItemStack quickMoveStack(final Player player, final int index) {
        return ItemStack.EMPTY; // 仅过滤/升级槽，无 shift 快速转移需求
    }
}
