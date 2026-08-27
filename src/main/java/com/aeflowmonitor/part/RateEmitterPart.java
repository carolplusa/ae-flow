package com.aeflowmonitor.part;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.config.RateEmitterConfig;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.grid.GridServiceManager;
import com.aeflowmonitor.host.RateEmitterHost;
import com.aeflowmonitor.menu.RateEmitterMenu;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridNodeListener;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.networking.ticking.TickRateModulation;
import appeng.api.networking.ticking.TickingRequest;
import appeng.api.parts.BusSupport;
import appeng.api.parts.IPartCollisionHelper;
import appeng.api.parts.IPartItem;
import appeng.api.parts.IPartModel;
import appeng.api.stacks.AEKey;
import appeng.api.util.AECableType;
import appeng.parts.AEBasePart;
import appeng.parts.PartModel;
import appeng.util.ConfigInventory;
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
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkHooks;

/**
 * RateEmitter 的真实 ME-Part 实现。
 *
 * 业务规则:
 * - ME 电缆部件，但【不占用 AE channel】（区别于 ItemFlowMonitor / RateStateTerminal）；
 * - 过滤槽：单个类型槽，支持 item 与 fluid AEKey，全局忽略 NBT 差异，不需要模糊卡；
 * - GUI 可选指标 inflow / consume / net，阈值与大于/小于条件；
 * - 触发逻辑：连续超过阈值才触发（过滤短脉冲），10 秒冷却；
 * - 过滤 AEKey 进入 30 秒空闲：速率按 0 处理，但仍保持阈值计算激活；
 * - 红石输出布尔化：只有 0 或 15；
 * - 黑名单命中过滤 key：跳过评估，红石强制 0；
 * - ME 网络断开：红石强制 0；
 * - 不产生 chat / log 报警，只输出硬件红石信号。
 *
 * //@MIXIN_MANUAL_REQUIRED 与此组件无关；本组件的速率数据来自 FlowStatisticsService，
 * 而该服务的样本由 IMEMemory mixin 采集（观察专用，不改 AE2 返回值）。
 */
public final class RateEmitterPart extends AEBasePart
        implements MenuProvider, RateEmitterHost, IGridTickable {

    /** 连续超过阈值的最短 tick 数（正式值建议配置化，骨架先用 40 tick=2s）。 */
    private static final long REQUIRED_CONTINUOUS_TICKS = 40L;

    /** 10 秒冷却 = 200 tick。 */
    private static final long COOLDOWN_TICKS = 200L;

    private final RateEmitterConfig config = new RateEmitterConfig();

    /** 过滤类型槽：ConfigInventory 支持 item + fluid AEKey。 */
    private final ConfigInventory filterInventory =
            ConfigInventory.configTypes(1, () -> getHost().markForSave());

    private boolean redstoneOutput;
    private long lastFiredTick = Long.MIN_VALUE;
    private long overSinceTick = Long.MIN_VALUE;
    private boolean networkConnected;

    public RateEmitterPart(final IPartItem<?> partItem) {
        super(partItem);
        // 不设置 REQUIRE_CHANNEL：RateEmitter 不占用 AE channel。
        getMainNode().setIdlePowerUsage(0.5)
                .setTagName("rateEmitter");
        // 注册为网格周期 tick 服务，供本组件主动评估阈值（AE2 标准做法，同原版
        // AnnihilationPlane / StorageBus 等部件；仅观察统计服务，不改动 AE2 逻辑）。
        getMainNode().addService(IGridTickable.class, this);
    }

    // ===== AE2 网格周期 tick =====

    /** 每 20 tick（1 秒）评估一次阈值；不睡眠，保证 30 秒空闲时按速率 0 继续计算。 */
    @Override
    public TickingRequest getTickingRequest(final IGridNode node) {
        return new TickingRequest(20, 20, false, false);
    }

    @Override
    public TickRateModulation tickingRequest(final IGridNode node, final int ticksSinceLastOperation) {
        if (node == null || !node.isPowered()) {
            // 断网/未通电：红石强制 0，跳过评估。
            setConnectedAndNotify(false);
            return TickRateModulation.SAME;
        }
        setConnectedAndNotify(true);
        final long currentTick =
                node.getLevel() == null ? 0L : node.getLevel().getGameTime();
        AeFlowMonitorMod.LOGGER.debug("RateEmitter tickingRequest: tick={}, connected={}",
                currentTick, networkConnected);
        serverTick(currentTick);
        return TickRateModulation.SAME;
    }

    // ===== 网格生命周期 =====

    @Override
    protected void onMainNodeStateChanged(final IGridNodeListener.State state) {
        super.onMainNodeStateChanged(state);
        final IGridNode node = getGridNode();
        final boolean online = node != null && node.isPowered();
        if (online != networkConnected) {
            setConnectedAndNotify(online);
        }
    }

    /** 更新连接状态；断开时红石强制 0，并通知邻居刷新。 */
    private void setConnectedAndNotify(final boolean online) {
        final boolean wasConnected = networkConnected;
        networkConnected = online;
        if (online && !wasConnected) {
            AeFlowMonitorMod.LOGGER.info("RateEmitter part connected to ME grid (no channel consumed).");
        } else if (!online && wasConnected) {
            // 断网：红石强制 0，统计样本由网格服务丢弃，配置保留。
            AeFlowMonitorMod.LOGGER.info("RateEmitter part disconnected from ME grid, redstone forced 0.");
            redstoneOutput = false;
            notifyRedstoneChanged();
        }
    }

    // ===== IPart 必需方法 / 形状模型 =====

    @Override
    public void getBoxes(final IPartCollisionHelper helper) {
        // //@MANUAL_REVIEW: 发射器外观参考 AE2 原版 LevelEmitter，当前为骨架尺寸。
        // 碰撞箱与 AE2 LevelEmitter 模型一致：2x2 支柱伸出 5px。
        // 与 AE2 LevelEmitterPart 完全一致：主体位于 z11-16（线缆末端一侧）。
        helper.addBox(7.0, 7.0, 11.0, 9.0, 9.0, 16.0);
    }

    @Override
    public float getCableConnectionLength(final AECableType cableType) {
        return 16.0F;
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
        // 红石输出为 true 时使用“点亮”模型，否则使用熄灭模型。
        // Assets: models/part/rate_emitter_on.json + textures/part/rate_emitter_on.png
        return redstoneOutput
                ? new PartModel(new ResourceLocation(AeFlowMonitorMod.MOD_ID, "part/rate_emitter_on"))
                : new PartModel(new ResourceLocation(AeFlowMonitorMod.MOD_ID, "part/rate_emitter_off"));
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
        return Component.translatable("block.ae_flow_monitor.rate_emitter");
    }

    @Override
    public AbstractContainerMenu createMenu(final int id, final Inventory inv,
                                            final Player player) {
        return new RateEmitterMenu(id, inv, this);
    }

    // ===== 过滤槽（item + fluid，类型槽） =====

    /** AE2 标准 CONFIG 子库存位置，菜单过滤槽读取这里。 */
    @Override
    public InternalInventory getSubInventory(final ResourceLocation id) {
        if (appeng.api.inventories.ISegmentedInventory.CONFIG.equals(id)) {
            return filterInventory.createMenuWrapper();
        }
        return super.getSubInventory(id);
    }

    /** 供服务端 tick 读取当前过滤的 AEKey（null = 未配置过滤）。 */
    public AEKey getFilteredKey() {
        return filterInventory.getKey(0);
    }

    // ===== 红石输出（0/15 布尔） =====

    @Override
    public boolean canConnectRedstone() {
        return true;
    }

    @Override
    public int isProvidingStrongPower() {
        return redstoneOutput ? 15 : 0;
    }

    @Override
    public int isProvidingWeakPower() {
        return redstoneOutput ? 15 : 0;
    }

    public boolean isRedstoneActive() {
        return redstoneOutput;
    }

    @Override
    public int getRedstoneOutput() {
        return redstoneOutput ? 15 : 0;
    }

    // ===== 阈值评估 =====

    /**
     * 每 tick 评估红石状态。
     *
     * @param currentTick   world game time
     * @param connected     是否已连接 ME 网格
     * @param isBlacklisted 过滤 key 是否命中黑名单
     * @param ratePerSecond 当前所选指标速率；空闲 30 秒按 0 传入
     */
    public void evaluate(final long currentTick, final boolean connected, final boolean isBlacklisted,
                         final long ratePerSecond) {
        if (!connected || isBlacklisted) {
            redstoneOutput = false;
            overSinceTick = Long.MIN_VALUE;
            lastFiredTick = Long.MIN_VALUE;
            return;
        }

        final boolean over = switch (config.getCondition()) {
            case GREATER_THAN -> ratePerSecond > config.getThreshold();
            case LESS_THAN -> ratePerSecond < config.getThreshold();
        };

        // 连续超过阈值计时；未超过立即清零（过滤短脉冲尖峰）。
        if (over) {
            if (overSinceTick == Long.MIN_VALUE) {
                overSinceTick = currentTick;
            }
            if (currentTick - overSinceTick >= REQUIRED_CONTINUOUS_TICKS) {
                // 首次触发时 lastFiredTick 为 Long.MIN_VALUE，直接相减会溢出成负数，恒不满足冷却；必须先判未触发过。
                if (lastFiredTick == Long.MIN_VALUE
                        || currentTick - lastFiredTick >= COOLDOWN_TICKS) {
                    redstoneOutput = true;
                    lastFiredTick = currentTick;
                }
            }
        } else {
            overSinceTick = Long.MIN_VALUE;
            redstoneOutput = false;
        }
    }

    /**
     * 服务端周期性评估入口（由 IGridTickable 每 20 tick 驱动一次）。
     * //@MANUAL_REVIEW: 当前每 1 秒评估；若要更精确的“本 tick 速率”，可把 TickingRequest 改为每 tick。
     */
    public void serverTick(final long currentTick) {
        if (getLevel() == null || getLevel().isClientSide()) {
            return;
        }
        final AEKey filteredKey = getFilteredKey();
        final boolean blacklisted = filteredKey != null
                && GridServiceManager.getBlacklist().isBlacklisted(LogicalAeKey.from(filteredKey));
        final long rate = filteredKey == null ? 0L : getCurrentRatePerSecond();
        AeFlowMonitorMod.LOGGER.debug("RateEmitter eval: filter={}, blacklisted={}, rate={}/s, threshold={}, cond={}, redstone={}",
                filteredKey, blacklisted, rate, config.getThreshold(), config.getCondition(), redstoneOutput);

        final boolean before = redstoneOutput;
        evaluate(currentTick, networkConnected, blacklisted, rate);
        if (redstoneOutput != before) {
            notifyRedstoneChanged();
        }
    }

    /** 红石输出变化时：刷新 part 渲染，并通知方块邻居重新计算红石信号。 */
    private void notifyRedstoneChanged() {
        if (getHost() != null) {
            getHost().markForUpdate();
        }
        final BlockEntity be = getBlockEntity();
        if (be != null && be.getLevel() != null) {
            final var level = be.getLevel();
            final var pos = be.getBlockPos();
            level.updateNeighborsAt(pos, level.getBlockState(pos).getBlock());
        }
    }

    // ===== RateEmitterHost =====

    @Override
    public RateEmitterConfig getConfig() {
        return config;
    }

    @Override
    public InternalInventory getFilterInventory() {
        return filterInventory.createMenuWrapper();
    }

    @Override
    public boolean isNetworkConnected() {
        return networkConnected;
    }

    /** 当前过滤 key 在所选指标下的每秒速率（无事件/空闲按 0；30 秒空闲也按 0）。 */
    @Override
    public long getCurrentRatePerSecond() {
        final AEKey filteredKey = getFilteredKey();
        if (filteredKey == null) {
            return 0L;
        }
        final IGridNode node = getGridNode();
        if (node == null || node.getGrid() == null) {
            return 0L;
        }
        final var service = GridServiceManager.getServiceForGrid(node.getGrid());
        if (service == null) {
            return 0L;
        }
        final LogicalAeKey logicalKey = LogicalAeKey.from(filteredKey);
        return service.getMetricRatePerSecond(logicalKey, config.getMetric());
    }

    // ===== 配置持久化（NBT 只保存配置，不保存样本） =====

    @Override
    public void writeToNBT(final CompoundTag tag) {
        super.writeToNBT(tag);
        tag.put("rateEmitter", config.writeToNbt());
        filterInventory.writeToChildTag(tag, "filterSlot");
    }

    /** //@MANUAL_REVIEW: 同前两个 Part：readFromNBT 也由内存卡(settings)路径调用。 */
    @Override
    public void readFromNBT(final CompoundTag tag) {
        super.readFromNBT(tag);
        if (tag.contains("rateEmitter")) {
            config.readFromNbt(tag.getCompound("rateEmitter"));
        }
        filterInventory.readFromChildTag(tag, "filterSlot");
    }

    // ===== 客户端流数据（骨架：红石状态 + 网络状态） =====

    @Override
    public void writeToStream(final FriendlyByteBuf data) {
        super.writeToStream(data);
        data.writeBoolean(networkConnected);
        data.writeBoolean(redstoneOutput);
    }

    @Override
    public boolean readFromStream(final FriendlyByteBuf data) {
        boolean changed = super.readFromStream(data);
        final boolean c = data.readBoolean();
        final boolean r = data.readBoolean();
        if (c != networkConnected || r != redstoneOutput) {
            networkConnected = c;
            redstoneOutput = r;
            changed = true;
        }
        return changed;
    }

    // ===== 崩溃调试信息 =====

    @Override
    public void addEntityCrashInfo(final net.minecraft.CrashReportCategory category) {
        super.addEntityCrashInfo(category);
        category.setDetail("AERateEmitterPart", () ->
                "side=" + getSide() + ", connected=" + networkConnected
                        + ", redstone=" + redstoneOutput);
    }
}