package com.aeflowmonitor.menu;

import com.aeflowmonitor.host.RateEmitterHost;
import com.aeflowmonitor.net.ModNetwork;
import com.aeflowmonitor.net.packet.FlowConfigSyncPacket;
import com.aeflowmonitor.registry.ModMenus;
import appeng.api.inventories.InternalInventory;
import appeng.api.parts.IPart;
import appeng.menu.AEBaseMenu;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.FakeSlot;
import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.network.NetworkDirection;

/**
 * RateEmitter GUI 菜单骨架。
 *
 * 交互结构参考 AE2 原版 ME 发信器（StorageLevelEmitterMenu）：
 * - 继承 {@code appeng.menu.AEBaseMenu}：AE2 的 InventoryActionPacket（配置槽点击/拖拽）
 *   服务端只处理 AEBaseMenu 实例，普通 vanilla 菜单会让配置槽完全无响应；
 * - 过滤槽使用 FakeSlot + SlotSemantics.CONFIG，客户端点击/拖放由 AEBaseScreen 同类逻辑
 *   转换为 InventoryActionPacket 发往服务端；
 * - 玩家背包槽通过 AEBaseMenu.createPlayerInventorySlots() 注册，
 *   这样“从背包拿起物品放到过滤槽进行标记”才可用（原版点击路径对 FakeSlot 是禁用的）。
 *
 * //@MANUAL_REVIEW: 配置槽位置目前是 FakeSlot 默认 (0,0)，正式贴图阶段可设置槽坐标。
 */
public class RateEmitterMenu extends AEBaseMenu {

    private final RateEmitterHost host;
    private final Player opener;
    private final BlockPos hostPos;
    private final Direction hostSide;
    private int syncCounter;

    public RateEmitterMenu(final int id, final Inventory playerInventory,
                           final RateEmitterHost host) {
        this(id, playerInventory, host, hostPosOf(host), hostSideOf(host));
    }

    public RateEmitterMenu(final int id, final Inventory playerInventory,
                           final RateEmitterHost host,
                           final BlockPos hostPos, final Direction hostSide) {
        super(ModMenus.RATE_EMITTER.get(), id, playerInventory,
                menuTargetOf(host, playerInventory, hostPos));

        this.host = host;
        this.opener = playerInventory.player;
        this.hostPos = hostPos;
        this.hostSide = hostSide;

        // 过滤槽必须是槽 0（AE2 惯例：内容槽先于背包槽注册），
        // 服务端真实 ConfigInventory；客户端用部件本地库存或空库存占位，
        // 槽内容由容器同步，交互走 AE2 InventoryActionPacket。
        final InternalInventory filterInv = host != null
                ? host.getFilterInventory() : InternalInventory.empty();
        // 槽坐标由 AEBaseScreen 读取 assets/ae2/screens/rate_emitter.json 定位到 (137,40)。
        addSlot(new FakeSlot(filterInv, 0), SlotSemantics.CONFIG);

        // 玩家背包槽：AE2 的 createPlayerInventorySlots 把坐标全设为 (0,0)（依赖 ScreenStyle 定位），
        // 本项目是 vanilla 风格 Screen，必须手写标准坐标，否则背包槽会全部叠在过滤槽上。
        // 顺序：热键栏 0-8 在 142，主背包 9-35 在 84 起。
        for (int i = 9; i < playerInventory.items.size(); i++) {
            addSlot(new Slot(playerInventory, i,
                            8 + (i - 9) % 9 * 18, 84 + (i - 9) / 9 * 18),
                    SlotSemantics.PLAYER_INVENTORY);
        }
        for (int i = 0; i < 9; i++) {
            addSlot(new Slot(playerInventory, i, 8 + i * 18, 142),
                    SlotSemantics.PLAYER_HOTBAR);
        }

        // 服务端创建菜单时立即推送一次配置 / 运行状态快照。
        if (!opener.level().isClientSide() && opener instanceof ServerPlayer
                && host != null) {
            pushConfig();
        }
    }

    public RateEmitterHost getHost() {
        return host;
    }

    public BlockPos getHostPos() {
        return hostPos;
    }

    public Direction getHostSide() {
        return hostSide;
    }

    /**
     * AEBaseMenu 构造要求 target 必须是 BlockEntity / IPart / ItemMenuHost 三者之一。
     * 优先用部件本体，解析失败时退回 CableBus 外壳 BE；
     * 两者都没有（理论上不应发生）则视为打开菜单的数据错误。
     */
    private static Object menuTargetOf(final RateEmitterHost host,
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
                "RateEmitterMenu: cannot resolve a menu target for host key pos=" + hostPos);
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
        pushConfig();
    }

    /** 配置 + 红石/速率/网络状态快照推送。 */
    private void pushConfig() {
        if (!(opener instanceof ServerPlayer serverPlayer) || host == null
                || opener.level().isClientSide()) {
            return;
        }
        ModNetwork.getChannel().sendTo(
                new FlowConfigSyncPacket(hostPos, hostSide,
                        FlowConfigSyncPacket.Kind.RATE_EMITTER,
                        null, host.getConfig(), 0, "", 0,
                        host.isNetworkConnected(), host.getRedstoneOutput() > 0,
                        host.getCurrentRatePerSecond()),
                serverPlayer.connection.connection, NetworkDirection.PLAY_TO_CLIENT);
    }

    private static BlockPos hostPosOf(final RateEmitterHost host) {
        if (host instanceof AEBasePart part && part.getBlockEntity() != null) {
            return part.getBlockEntity().getBlockPos();
        }
        return BlockPos.ZERO;
    }

    private static Direction hostSideOf(final RateEmitterHost host) {
        if (host instanceof AEBasePart part) {
            return part.getSide();
        }
        return Direction.UP;
    }

    @Override
    public ItemStack quickMoveStack(final Player player, final int index) {
        return ItemStack.EMPTY; // 本项目暂无 shift 快速转移需求
    }
}
