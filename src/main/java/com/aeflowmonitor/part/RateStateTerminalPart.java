package com.aeflowmonitor.part;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.alarm.AlarmManager;
import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.data.PerKeyStatistics;
import com.aeflowmonitor.grid.GridServiceManager;
import com.aeflowmonitor.host.RateStateTerminalHost;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.storage.IStorageService;
import appeng.api.parts.BusSupport;
import appeng.api.parts.IPartCollisionHelper;
import appeng.api.parts.IPartItem;
import appeng.api.parts.IPartModel;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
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
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.NetworkHooks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * RateStateTerminal 的真实 ME-Part 实现。
 *
 * 业务规则:
 * - ME 电缆部件，占用 1 个 AE channel（REQUIRE_CHANNEL）；
 * - 全局流视图终端：只显示最近 30 秒内有事件的 ACTIVE key；
 * - 黑名单命中的 key 彻底隐藏；支持搜索过滤、按吞吐量降序、可调显示条数；
 * - 点击条目弹出阈值配置面板（与 ItemFlowMonitor 相同）+ 来源设备列表；
 * - 库存值通过 AE2 API 只读查询（本类提供 getCurrentStock 骨架，//@MANUAL_REVIEW）；
 * - 空网络 / 离线：渲染空视图；
 * - 配置 NBT 只保存窗口/阈值/黑名单/显示模式/搜索词等，绝不保存时序样本。
 */
public final class RateStateTerminalPart extends AEBasePart
        implements MenuProvider, RateStateTerminalHost {

    public enum DisplayMode {
        TEXT_LIST,
        MINIMAL_BAR_CHART,
        SLOT_GRID
    }

    private DisplayMode displayMode = DisplayMode.SLOT_GRID;
    private final FlowMonitorConfig config = new FlowMonitorConfig();
    private String searchText = "";
    private int maxDisplayEntries = 50;

    /** 网格连接状态：由网格节点状态回调维护。 */
    private boolean networkConnected;

    public RateStateTerminalPart(final IPartItem<?> partItem) {
        super(partItem);
        getMainNode().setIdlePowerUsage(0.5)
                .setFlags(GridFlags.REQUIRE_CHANNEL)
                .setTagName("rateStateTerminal");
    }

    // ===== 网格生命周期 =====

    @Override
    protected void onMainNodeStateChanged(final IGridNodeListener.State state) {
        super.onMainNodeStateChanged(state);
        final IGridNode node = getGridNode();
        final boolean online = node != null && node.isPowered() && node.meetsChannelRequirements();
        final boolean wasConnected = networkConnected;
        networkConnected = online;
        if (online && !wasConnected) {
            AeFlowMonitorMod.LOGGER.info("RateStateTerminal part connected to ME grid.");
        } else if (!online && wasConnected) {
            // 断开网络：停止统计消耗，时序样本由网格服务丢弃；GUI 配置保留。
            AeFlowMonitorMod.LOGGER.info("RateStateTerminal part disconnected from ME grid.");
        }
    }

    // ===== IPart 必需方法 / 形状模型 =====

    @Override
    public void getBoxes(final IPartCollisionHelper helper) {
        // //@MANUAL_REVIEW: 终端面板样式/尺寸参考 AE2 原版 ItemTerminalPart，当前为骨架尺寸。
        // 碰撞箱与 part 模型一致：12x12 面板贴线缆，内部 8x8 薄基座。
        // 与 AE2 AbstractReportingPart#getBoxes 完全一致，交互范围与模型同侧。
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
        // //@ART_REQUIRED: assets/ae_flow_monitor/models/part/rate_state_terminal_off.json
        // 以及 textures/part/rate_state_terminal_off.png / _on.png。
        return new PartModel(new ResourceLocation(AeFlowMonitorMod.MOD_ID, "part/rate_state_terminal_off"));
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
        return Component.translatable("block.ae_flow_monitor.rate_state_terminal");
    }

    @Override
    public AbstractContainerMenu createMenu(final int id, final Inventory inv,
                                            final Player player) {
        return new RateStateTerminalMenu(id, inv, this);
    }

    // ===== 配置持久化（NBT 只保存配置，不保存样本） =====

    @Override
    public void writeToNBT(final CompoundTag tag) {
        super.writeToNBT(tag);
        tag.put("terminal", config.writeToNbt());
        tag.putString("displayMode", displayMode.name());
        tag.putString("searchText", searchText);
        tag.putInt("maxDisplayEntries", maxDisplayEntries);
    }

    /** //@MANUAL_REVIEW: 同 ItemFlowMonitorPart：readFromNBT 也由内存卡(settings)路径调用。 */
    @Override
    public void readFromNBT(final CompoundTag tag) {
        super.readFromNBT(tag);
        if (tag.contains("terminal")) {
            config.readFromNbt(tag.getCompound("terminal"));
        }
        if (tag.contains("displayMode")) {
            displayMode = DisplayMode.valueOf(tag.getString("displayMode"));
        }
        searchText = tag.getString("searchText");
        maxDisplayEntries = Math.max(1, tag.getInt("maxDisplayEntries"));
    }

    // ===== 客户端流数据（骨架：仅同步连接状态） =====

    @Override
    public void writeToStream(final FriendlyByteBuf data) {
        super.writeToStream(data);
        data.writeBoolean(networkConnected);
    }

    @Override
    public boolean readFromStream(final FriendlyByteBuf data) {
        boolean changed = super.readFromStream(data);
        final boolean c = data.readBoolean();
        if (c != networkConnected) {
            networkConnected = c;
            changed = true;
        }
        return changed;
    }

    // ===== RateStateTerminalHost =====

    @Override
    public DisplayMode getDisplayMode() {
        return displayMode;
    }

    @Override
    public void setDisplayMode(final DisplayMode displayMode) {
        this.displayMode = displayMode == null ? DisplayMode.TEXT_LIST : displayMode;
    }

    @Override
    public String getSearchText() {
        return searchText;
    }

    @Override
    public void setSearchText(final String searchText) {
        this.searchText = searchText == null ? "" : searchText;
    }

    @Override
    public int getMaxDisplayEntries() {
        return maxDisplayEntries;
    }

    @Override
    public void setMaxDisplayEntries(final int maxDisplayEntries) {
        this.maxDisplayEntries = Math.max(1, maxDisplayEntries);
    }

    @Override
    public FlowMonitorConfig getConfig() {
        return config;
    }

    @Override
    public boolean isNetworkConnected() {
        return networkConnected;
    }

    /** 终端不产生 chat/log 报警，仅复用阈值面板；此方法保留为空实现。 */
    @Override
    public AlarmManager getAlarmManager() {
        return null;
    }

    @Override
    public void manualResetStatistics() {
        // //@MANUAL_FILL: 与 ItemFlowMonitorPart 相同：仅清网格服务时序样本，保留配置。
        final IGridNode node = getGridNode();
        if (node != null) {
            final var service = GridServiceManager.getServiceForGrid(node.getGrid());
            if (service != null) {
                service.discardSamplesOnly();
            }
        }
    }

    /**
     * 当前应显示的活跃 key 快照列表。
     * 过滤链：ACTIVE 30s → 黑名单命中隐藏 → 搜索文本 → 按吞吐量降序 → maxDisplayEntries。
     * //@MANUAL_REVIEW: 快照在服务端每次 GUI 刷新时重建；若数据量大可改为服务端缓存。
     */
    @Override
    public List<KeyRateSnapshot> getDisplayedSnapshots() {
        final List<KeyRateSnapshot> result = new ArrayList<>();
        final IGridNode node = getGridNode();
        if (node == null || node.getGrid() == null) {
            return result;
        }
        final var service = GridServiceManager.getServiceForGrid(node.getGrid());
        if (service == null) {
            return result;
        }
        final Level level = getLevel();
        final long gameTime = level == null ? 0L : level.getGameTime();
        final var blacklist = GridServiceManager.getBlacklist();
        final String search = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);

        for (final PerKeyStatistics perKey : service.getStatisticsView().values()) {
            final LogicalAeKey key = perKey.getKey();

            // 只显示最近 30 秒内有事件的 ACTIVE key。
            final long last = perKey.getLastEventTick();
            if (last < 0L || level == null || gameTime - last > 30L * 20L) {
                continue;
            }
            // 黑名单命中的 key 彻底隐藏。
            if (blacklist.isBlacklisted(key)) {
                continue;
            }
            // 搜索过滤：匹配名称或注册名。
            if (!search.isEmpty()) {
                final String display = key.getDisplayName() == null
                        ? "" : key.getDisplayName().toLowerCase(Locale.ROOT);
                final String registry = key.getRegistryName() == null
                        ? "" : key.getRegistryName().toLowerCase(Locale.ROOT);
                if (!display.contains(search) && !registry.contains(search)) {
                    continue;
                }
            }

            final var snapshot = service.buildSnapshot(key, 30);
            if (snapshot != null) {
                result.add(snapshot);
            }
        }

        // 按吞吐量降序（业务口径：|流入| + |流出|，这里先用 avg per-second 的绝对值近似）。
        result.sort(Comparator.comparingLong((KeyRateSnapshot s) ->
                Math.abs(s.getAveragePerSecond())).reversed());
        // 只保留前 maxDisplayEntries 条。
        while (result.size() > maxDisplayEntries) {
            result.remove(result.size() - 1);
        }
        return result;
    }

    /**
     * 通过 AE2 存储服务只读查询当前库存。
     * 注意：业务上忽略 NBT 差异，这里按 LogicalAeKey 的 Registry 名做匹配（汇总同物品不同 NBT）。
     * //@MANUAL_REVIEW: 如 AE2 KeyCounter 提供更精确的按 key 查询，优先替换为 O(1) 查询。
     */
    @Override
    public long getCurrentStock(final LogicalAeKey key) {
        final IGridNode node = getGridNode();
        if (node == null || node.getGrid() == null) {
            return 0L;
        }
        final IGrid grid = node.getGrid();
        if (grid.getStorageService() == null) {
            return 0L;
        }
        final IStorageService storageService = grid.getStorageService();
        // 优先使用缓存库存，避免每次点击都触发全量重算（观察只读）。
        final KeyCounter counter = storageService.getCachedInventory();
        long stock = 0L;
        for (final var entry : counter) {
            final AEKey aeKey = entry.getKey();
            if (aeKey == null) {
                continue;
            }
            final LogicalAeKey logical = LogicalAeKey.from(aeKey);
            if (key.getType() == logical.getType()
                    && key.getRegistryName().equals(logical.getRegistryName())) {
                stock += entry.getLongValue();
            }
        }
        return stock;
    }

    // ===== 崩溃调试信息 =====

    @Override
    public void addEntityCrashInfo(final net.minecraft.CrashReportCategory category) {
        super.addEntityCrashInfo(category);
        category.setDetail("AERateStateTerminalPart", () ->
                "side=" + getSide() + ", connected=" + networkConnected);
    }
}
