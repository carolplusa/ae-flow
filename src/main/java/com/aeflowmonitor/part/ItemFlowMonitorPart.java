package com.aeflowmonitor.part;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.alarm.AlarmManager;
import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.grid.GridServiceManager;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.host.FlowMonitorHost;
import com.aeflowmonitor.menu.ItemFlowMonitorMenu;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.AEKey;
import appeng.util.ConfigInventory;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.api.networking.IManagedGridNode;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.upgrades.IUpgradeableObject;
import appeng.api.upgrades.UpgradeInventories;
import appeng.core.definitions.AEItems;
import com.aeflowmonitor.registry.ModItems;
import appeng.api.parts.BusSupport;
import appeng.api.parts.IPartCollisionHelper;
import appeng.api.parts.IPartItem;
import appeng.api.parts.IPartModel;
import appeng.api.util.AECableType;
import appeng.parts.AEBasePart;
import appeng.parts.PartModel;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.phys.Vec3;
import java.util.ArrayList;
import java.util.List;
import net.minecraftforge.network.NetworkHooks;

/**
 * ItemFlowMonitor 的真实 ME-Part 实现。
 * 业务规则:
 * - 必须物理连接 ME 电缆（作为 AE2 part 挂载），占用 AE 通道；
 * - 右键绕过 AE security，任意玩家可打开 GUI；
 * - 断开网格：停止统计消耗，丢弃时序样本，保留 GUI 配置；重连后重启统计；
 * - 配置持久化只保存 GUI 配置（窗口/阈值/黑名单/组件过滤），绝不保存时序样本。
 * //@MANUAL_REVIEW: 样式/碰撞箱应与 AE2 原版显示器(MONITOR)一致，当前为骨架尺寸。
 */
public final class ItemFlowMonitorPart extends AEBasePart
        implements MenuProvider, FlowMonitorHost, IGridTickable, IUpgradeableObject {

    private final FlowMonitorConfig config = new FlowMonitorConfig();
    private final AlarmManager alarmManager = new AlarmManager();

    /** 过滤槽：类型槽，支持 item 与 fluid AEKey（JEI 拖入 / 手打 / 背包标记）。 */
    private final ConfigInventory filterInventory =
            ConfigInventory.configTypes(18, () -> getHost().markForSave());
    // 过滤槽布局：3 列 x 6 行，默认显示 2 行（6 格），每张容量卡开启 1 行（3 格），最多 6 行（18 格）。
    /** 升级槽（3 格）：可放 AE2 模糊 / 反相 / 容量卡。 */
    private final IUpgradeInventory upgrades = UpgradeInventories.forMachine(
            ModItems.ITEM_FLOW_MONITOR.get(), 3, this::onUpgradesChanged);

    /** 网络连接状态：由网格节点状态回调维护。 */
    private boolean networkConnected;
    private boolean powered;
    private boolean hasChannel;

    /** 源列表最大显示条数（GUI 可调整）。 */
    private int maxDisplayEntries = 30;

    public ItemFlowMonitorPart(final IPartItem<?> partItem) {
        super(partItem);
        // AEBasePart 构造器已调用 createMainNode()，这里补配置。
        getMainNode().setIdlePowerUsage(0.5)
                .setFlags(GridFlags.REQUIRE_CHANNEL)
                .setTagName("itemFlowMonitor");
        // 注册为本网格周期 tick 服务：驱动报警的连续越限评估（观察统计服务，不改 AE2 逻辑）。
        getMainNode().addService(IGridTickable.class, this);
    }

    // ===== 网格生命周期 =====

    /** 构造器调用；AEBasePart 默认监听器会把状态变化转发到 onMainNodeStateChanged。 */
    @Override
    protected IManagedGridNode createMainNode() {
        return super.createMainNode();
    }

    @Override
    protected void onMainNodeStateChanged(final IGridNodeListener.State state) {
        super.onMainNodeStateChanged(state);
        final IGridNode node = getGridNode();
        final boolean online = node != null && node.isPowered() && node.meetsChannelRequirements();
        final boolean wasConnected = networkConnected;
        networkConnected = online;
        if (online && !wasConnected) {
            // 重连 / 首次连网：服务从当前 tick 重新统计，配置保留。
            AeFlowMonitorMod.LOGGER.info("ItemFlowMonitor part connected to ME grid.");
        } else if (!online && wasConnected) {
            // 断开：停止统计消耗，时序样本由网格服务丢弃；配置保留。
            AeFlowMonitorMod.LOGGER.info("ItemFlowMonitor part disconnected from ME grid.");
        }
    }

    // ===== 网格周期 tick：报警评估 =====

    /** 每 5 tick 评估一次活跃 key 的报警；不睡眠，保证断网后能立即复位报警状态。 */
    @Override
    public TickingRequest getTickingRequest(final IGridNode node) {
        return new TickingRequest(5, 5, false, false);
    }

    @Override
    public TickRateModulation tickingRequest(final IGridNode node, final int ticksSinceLastOperation) {
        if (node == null || !node.isPowered() || !node.meetsChannelRequirements()) {
            // 断网/无通道：报警状态全部丢弃，配置保留。
            alarmManager.resetAll();
            return TickRateModulation.SAME;
        }
        final Level level = node.getLevel();
        serverAlarmTick(level == null ? 0L : level.getGameTime());
        return TickRateModulation.SAME;
    }

    /** 服务端扫描活跃 key 并交给 AlarmManager 评估（不改动任何 AE2 返回值）。 */
    private void serverAlarmTick(final long currentTick) {
        final IGridNode node = getGridNode();
        if (node == null || node.getGrid() == null || node.getLevel() == null
                || node.getLevel().isClientSide()) {
            return;
        }
        final var service = GridServiceManager.getServiceForGrid(node.getGrid());
        if (service == null) {
            return;
        }
        final List<Object> receivers = collectChatReceivers(node);
        final List<LogicalAeKey> keys = service.activeKeysSorted();
        // 报警扫描走全活跃列表；超大网络时保留前 128 防止单 tick 过载。
        // //@MANUAL_REVIEW: 如需严格按“每 tick 最多 20 个 key（见 ModConfig.tick_slice_budget）”限流，可改用服务侧 time-slice 队列。
        for (int i = 0; i < Math.min(128, keys.size()); i++) {
            final LogicalAeKey key = keys.get(i);
            if (!isKeyAllowedByFilter(key)) {
                continue;
            }
            final var snapshot = service.buildSnapshot(key, 2);
            if (snapshot != null) {
                alarmManager.evaluate(keys.get(i), snapshot, currentTick, receivers);
            }
        }
    }

    /**
     * 收集报警 chat 接收者。
     * //@MANUAL_FILL: AE2-15.0.14 未公开“拥有网络访问权限玩家”的查询 API；当前先发给服务端
     * 全部在线玩家，正式版应接入 AE2 安全站权限位后再过滤。
     */
    private List<Object> collectChatReceivers(final IGridNode node) {
        final List<Object> out = new ArrayList<>();
        final ServerLevel serverLevel = node.getLevel();
        if (serverLevel != null && serverLevel.getServer() != null) {
            out.addAll(serverLevel.getServer().getPlayerList().getPlayers());
        }
        return out;
    }

    // ===== 升级卡（AE2 原版卡片：模糊 / 反相 / 容量） =====

    @Override
    public IUpgradeInventory getUpgrades() {
        return upgrades;
    }

    private void onUpgradesChanged() {
        syncUpgradeFlagsToConfig();
        if (getHost() != null) {
            getHost().markForSave();
        }
    }

    /** 菜单推送配置前调用：把卡片状态刷进配置快照。 */
    public void refreshUpgradeSnapshot() {
        syncUpgradeFlagsToConfig();
    }

    /** 把卡片状态刷进配置快照，跟随 FlowConfigSyncPacket 推给 GUI。 */
    private void syncUpgradeFlagsToConfig() {
        config.setFilterFuzzy(upgrades.isInstalled(AEItems.FUZZY_CARD.asItem()));
        config.setFilterInverted(upgrades.isInstalled(AEItems.INVERTER_CARD.asItem()));
        config.setFilterCapacityCards(
                Math.min(4, upgrades.getInstalledUpgrades(AEItems.CAPACITY_CARD.asItem())));
    }

    public boolean isFilterInverted() {
        return config.isFilterInverted();
    }

    public boolean isFilterFuzzy() {
        return config.isFilterFuzzy();
    }

    /** 显示条目上限（容量卡现在用于展开过滤槽行数，不再影响条目数）。 */
    public int getEffectiveMaxDisplayEntries() {
        return Math.max(1, maxDisplayEntries);
    }

    /** 容量卡展开的“额外过滤槽行”是否可用：第 0 行对应第 1 张容量卡。 */
    public boolean isFilterSlotRowEnabled(final int group) {
        return config.getFilterCapacityCards() > group;
    }

    /** 全部过滤槽中已设置的 AEKey（null 跳过）。 */
    public List<AEKey> getFilterKeys() {
        final List<AEKey> out = new ArrayList<>();
        for (int i = 0; i < filterInventory.size(); i++) {
            final AEKey key = filterInventory.getKey(i);
            if (key != null) {
                out.add(key);
            }
        }
        return out;
    }

    /**
     * 多槽过滤 + 反相卡 + 黑名单开关的统一判定：
     * - 未配置任何过滤槽：默认显示全部（黑名单模式同样不影响）。
     * - 白名单模式：显示“命中过滤槽”的 key；反相卡反转判定。
     * - 黑名单模式：隐藏“命中过滤槽”的 key；反相卡反转判定。
     */
    public boolean isKeyAllowedByFilter(final LogicalAeKey logical) {
        final boolean matched = matchesFilter(logical);
        final boolean inverted = config.isFilterInverted();
        if (config.isBlacklistEnabled()) {
            return inverted ? matched : !matched;
        }
        return getFilterKeys().isEmpty() || (inverted ? !matched : matched);
    }

    private boolean matchesFilter(final LogicalAeKey logical) {
        for (final AEKey filter : getFilterKeys()) {
            if (filter != null && LogicalAeKey.from(filter).equals(logical)) {
                return true;
            }
        }
        return false;
    }

    // ===== IPart 必需方法 / 形状模型 =====

    @Override
    public void getBoxes(final IPartCollisionHelper helper) {
        // //@MANUAL_REVIEW: 尺寸参考 AE2 AbstractReportingPart#getBoxes(面板风格)。
        // 面板本体：16x16 网格中的一块面板；背面小柱伸向电缆中心。
        // 碰撞箱与 part 模型一致：12x12 面板贴线缆，内部 8x8 薄基座。
        // 与 AE2 AbstractReportingPart#getBoxes 完全一致：碰撞盒沿线缆整段覆盖，
        // 后部小柱位于 z13-14，保证“可交互/预览轮廓”与渲染模型在同一端。
        helper.addBox(2.0, 2.0, 14.0, 14.0, 14.0, 16.0);
        helper.addBox(4.0, 4.0, 13.0, 12.0, 12.0, 14.0);
    }

    @Override
    public float getCableConnectionLength(final AECableType cableType) {
        return 3.0F;
    }

    @Override
    public boolean canBePlacedOn(final BusSupport what) {
        return what == BusSupport.CABLE;
    }

    @Override
    public AECableType getDesiredConnectionType() {
        return AECableType.NONE;
    }

    @Override
    public IPartModel getStaticModels() {
        // //@ART_REQUIRED: assets/ae_flow_monitor/models/part/item_flow_monitor.json
        // 以及配套 textures/part/item_flow_monitor_off.png / _on.png。
        return new PartModel(new ResourceLocation(AeFlowMonitorMod.MOD_ID, "part/item_flow_monitor_off"));
    }

    // ===== 右键打开 GUI（绕过 AE security） =====

    @Override
    public boolean onPartActivate(final Player player, final InteractionHand hand,
                                  final Vec3 pos) {
        if (!player.level().isClientSide()) {
            // 任意玩家可打开，不检查 AE2 security。
            NetworkHooks.openScreen((net.minecraft.server.level.ServerPlayer) player,
                    this, buf -> {
                        if (getBlockEntity() == null) {
                            AeFlowMonitorMod.LOGGER.warn("Part open: getBlockEntity() is null; extraData pos will be ZERO");
                            buf.writeBlockPos(net.minecraft.core.BlockPos.ZERO);
                        } else {
                            AeFlowMonitorMod.LOGGER.info("Part open -> extraData pos={} side={}",
                                    getBlockEntity().getBlockPos(), getSide());
                            buf.writeBlockPos(getBlockEntity().getBlockPos());
                        }
                        buf.writeEnum(getSide());
                    });
        }
        return true;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.ae_flow_monitor.item_flow_monitor");
    }

    @Override
    public AbstractContainerMenu createMenu(final int id, final Inventory inv,
                                            final Player player) {
        return new ItemFlowMonitorMenu(id, inv, this);
    }

    // ===== 配置持久化（NBT 只保存配置，不保存样本） =====

    @Override
    public void writeToNBT(final CompoundTag tag) {
        super.writeToNBT(tag);
        tag.put("flowMonitor", config.writeToNbt());
        tag.putInt("maxDisplayEntries", maxDisplayEntries);
        filterInventory.writeToChildTag(tag, "filterSlot");
        upgrades.writeToNBT(tag, "upgrades");
    }

    /** //@MANUAL_REVIEW: readFromNBT 也由内存卡(settings)路径调用；如需导入/导出区分，按需调整。 */
    @Override
    public void readFromNBT(final CompoundTag tag) {
        super.readFromNBT(tag);
        if (tag.contains("flowMonitor")) {
            config.readFromNbt(tag.getCompound("flowMonitor"));
        }
        maxDisplayEntries = Math.max(1, tag.getInt("maxDisplayEntries"));
        filterInventory.readFromChildTag(tag, "filterSlot");
        upgrades.readFromNBT(tag, "upgrades");
        syncUpgradeFlagsToConfig();
    }

    // ===== 客户端流数据（骨架：仅同步连接状态） =====

    @Override
    public void writeToStream(final FriendlyByteBuf data) {
        super.writeToStream(data);
        data.writeBoolean(powered);
        data.writeBoolean(hasChannel);
    }

    @Override
    public boolean readFromStream(final FriendlyByteBuf data) {
        boolean changed = super.readFromStream(data);
        final boolean p = data.readBoolean();
        final boolean c = data.readBoolean();
        if (p != powered || c != hasChannel) {
            powered = p;
            hasChannel = c;
            changed = true;
        }
        return changed;
    }

    // ===== AE2 标准 CONFIG 子库存（菜单过滤槽读取这里） =====

    @Override
    public InternalInventory getSubInventory(final ResourceLocation id) {
        if (appeng.api.inventories.ISegmentedInventory.CONFIG.equals(id)) {
            return filterInventory.createMenuWrapper();
        }
        return super.getSubInventory(id);
    }

    /** 供菜单注册 FakeSlot 使用。 */
    @Override
    public InternalInventory getFilterInventory() {
        return filterInventory.createMenuWrapper();
    }

    /** 当前过滤的 AEKey（null = 未配置过滤）。 */
    public AEKey getFilteredKey() {
        return filterInventory.getKey(0);
    }

    // ===== FlowMonitorHost =====

    @Override
    public FlowMonitorConfig getConfig() {
        return config;
    }

    @Override
    public boolean isNetworkConnected() {
        return networkConnected;
    }

    @Override
    public AlarmManager getAlarmManager() {
        return alarmManager;
    }

    @Override
    public void manualResetStatistics() {
        // //@MANUAL_FILL: 正式接入时仅清时序样本，保留配置。
        final IGridNode node = getGridNode();
        if (node != null) {
            final var service = GridServiceManager.getServiceForGrid(node.getGrid());
            if (service != null) {
                service.discardSamplesOnly();
            }
        }
    }

    public int getMaxDisplayEntries() {
        return maxDisplayEntries;
    }

    public void setMaxDisplayEntries(final int maxDisplayEntries) {
        this.maxDisplayEntries = Math.max(1, maxDisplayEntries);
    }

    // ===== 崩溃调试信息 =====

    @Override
    public void addEntityCrashInfo(final net.minecraft.CrashReportCategory category) {
        super.addEntityCrashInfo(category);
        category.setDetail("AEFlowMonitorPart", () ->
                "side=" + getSide() + ", powered=" + powered + ", channel=" + hasChannel);
    }
}
