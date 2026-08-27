package com.aeflowmonitor.service;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.config.ModConfig;
import com.aeflowmonitor.data.LogicalAeKey;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import com.aeflowmonitor.grid.GridServiceManager;

import java.util.Locale;

/**
 * Mixin 与统计服务之间的观测桥接层。
 *
 * 设计约束：
 * - IActionSource 可能为 null，所有入口做 null 安全；
 * - 只观测，绝不修改返回值；
 * - 不追踪单个 item batch 的身份，只把 insert / extract 动作按 key 聚合；
 * - 玩家在终端手动取物、磁盘拔出造成的库存跳变，在桥接层直接跳过。
 */
public final class FlowEventListener {

    private FlowEventListener() {
    }

    /**
     * Mixin 在 insert 成功返回后调用（RETURN 注入，读取实际成功量）。
     *
     * @param aeKey         原参数 AEKey 对象
     * @param amount        本次插入量
     * @param actionSource  原 IActionSource，可能为 null
     */
    public static void onInsert(final Object aeKey, final long amount, final Object actionSource) {
        if (!ModConfig.isStatisticsEnabled()) {
            return;
        }
        if (skipEvent(actionSource, false, amount)) {
            return;
        }
        final LogicalAeKey key = LogicalAeKey.from(aeKey);
        if (GridServiceManager.getBlacklist().isBlacklisted(key)) {
            return;
        }
        final FlowStatisticsService service = GridServiceManager.getServiceFor(actionSource);
        if (service != null) {
            service.recordInsert(key, amount, resolveSourceId(actionSource));
        } else {
            AeFlowMonitorMod.LOGGER.debug("AE-Flow insert dropped: no grid service for source {}", actionSource);
        }
    }

    /** 与 onInsert 对称；手动取物判定只作用于 extract。 */
    public static void onExtract(final Object aeKey, final long amount, final Object actionSource) {
        if (!ModConfig.isStatisticsEnabled()) {
            return;
        }
        if (skipEvent(actionSource, true, amount)) {
            return;
        }
        final LogicalAeKey key = LogicalAeKey.from(aeKey);
        if (GridServiceManager.getBlacklist().isBlacklisted(key)) {
            return;
        }
        final FlowStatisticsService service = GridServiceManager.getServiceFor(actionSource);
        if (service != null) {
            service.recordExtract(key, amount, resolveSourceId(actionSource));
        } else {
            AeFlowMonitorMod.LOGGER.debug("AE-Flow extract dropped: no grid service for source {}", actionSource);
        }
    }

    /**
     * 事件丢弃判定：
     * 1) 玩家从终端手动取物：extract 事件同时带 player 与 machine（终端），业务上跳过；
     *    insert（玩家手动放入物品）仍计入统计。
     * 2) 磁盘拔出/装入造成的库存跳变：来源为存储设备（驱动器/ME 箱子/存储元件）时跳过。
     *    按 owner 类名启发式匹配，//@MANUAL_REVIEW 需实机验证类名清单，
     *    单次 amount 保留在参数里，便于后续实测后补充“大额单笔”阈值兜底。
     */
    private static boolean skipEvent(final Object actionSource, final boolean isExtract,
                                     final long amount) {
        if (!(actionSource instanceof IActionSource source)) {
            return false;
        }
        if (isExtract && ModConfig.isSkipPlayerManualExtract()
                && source.player().isPresent() && source.machine().isPresent()) {
            return true;
        }
        if (ModConfig.isSkipStorageUnplugJump() && isLikelyStorageDevice(source)) {
            return true;
        }
        return false;
    }

    /**
     * 依据机器 owner 的类名识别“存储设备”来源（驱动器、ME 箱子、存储元件容器）。
     * 故意不匹配 “storage” 单词，避免误伤输入/输出总线等存储相关部件。
     */
    private static boolean isLikelyStorageDevice(final IActionSource source) {
        if (source == null || source.machine().isEmpty()) {
            return false;
        }
        final Object owner = source.machine()
                .map(IActionHost::getActionableNode)
                .map(IGridNode::getOwner)
                .orElse(null);
        if (owner == null) {
            return false;
        }
        final String simple = owner.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        return simple.contains("drive") || simple.contains("chest") || simple.contains("cell");
    }

    private static Object resolveSourceId(final Object actionSource) {
        if (!(actionSource instanceof IActionSource source)) {
            return "UNKNOWN";
        }
        // 使用机器节点的 owner 作为来源身份（例如 BlockEntity / Part）。
        return source.machine()
                .map(IActionHost::getActionableNode)
                .map(node -> node.getOwner())
                .orElse("UNKNOWN");
    }
}