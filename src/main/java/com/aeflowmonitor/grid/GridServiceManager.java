package com.aeflowmonitor.grid;

import appeng.api.networking.GridServices;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.service.BlacklistMatcher;
import com.aeflowmonitor.service.FlowStatisticsService;
import net.minecraftforge.eventbus.api.IEventBus;

/**
 * GridServiceManager：负责把统计服务注册成 AE2 网格服务。
 *
 * AE2 15.4.10 的真实机制（已用 javap 核对）：
 * - GridServices.register(publicInterface, implementation) 注册服务；
 * - 每个 ME-Grid 会自动实例化一个 FlowStatisticsService；
 * - 通过 grid.getService(FlowStatisticsService.class) 获取；
 * - 生命周期由 IGridServiceProvider 回调：onLevelEndTick / onSplit / onJoin 等。
 *
 * 时间序列样本不跨网格保存，因此 Grid 合并/分裂时直接在服务侧重启统计，
 * 方块侧配置不受影响。
 */
public final class GridServiceManager {

    private static final BlacklistMatcher GLOBAL_BLACKLIST = new BlacklistMatcher();

    private GridServiceManager() {
    }

    public static void register(final IEventBus modBus) {
        // AE2 会按“每个 IGrid 一个实例”来构造 FlowStatisticsService(IGrid)。
        GridServices.register(FlowStatisticsService.class, FlowStatisticsService.class);
        AeFlowMonitorMod.LOGGER.info("FlowStatisticsService registered as an AE2 GridService.");
    }

    public static BlacklistMatcher getBlacklist() {
        return GLOBAL_BLACKLIST;
    }

    public static FlowStatisticsService getServiceForGrid(final IGrid grid) {
        if (grid == null) {
            return null;
        }
        return grid.getService(FlowStatisticsService.class);
    }

    /**
     * 从 Mixin 传来的 Object（真实类型 IActionSource）反查所属网格服务。
     * actionSource 可能为 null，必须 null 安全。
     */
    public static FlowStatisticsService getServiceFor(final Object actionSource) {
        if (!(actionSource instanceof IActionSource source)) {
            return null;
        }

        IGridNode node = source.machine().map(IActionHost::getActionableNode).orElse(null);
        if (node == null) {
            node = source.context(IGridNode.class).orElse(null);
        }
        if (node == null || node.getGrid() == null) {
            return null;
        }
        return getServiceForGrid(node.getGrid());
    }
}