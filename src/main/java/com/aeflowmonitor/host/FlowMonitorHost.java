package com.aeflowmonitor.host;

import appeng.api.inventories.InternalInventory;
import com.aeflowmonitor.alarm.AlarmManager;
import com.aeflowmonitor.config.FlowMonitorConfig;

/**
 * ItemFlowMonitor 的 GUI 宿主公共接口。
 * 实际 ME-Part 与旧的 BlockEntity 外壳都可以实现本接口，
 * 使 Menu / Screen 不依赖具体物理宿主类型。
 */
public interface FlowMonitorHost {

    /** 窗口 / 阈值 / 黑名单 / 组件过滤 配置（永不包含时序样本）。 */
    FlowMonitorConfig getConfig();

    /** 是否已连接 ME 网格（断开时停止统计，但保留 GUI 配置）。 */
    boolean isNetworkConnected();

    /** 报警管理器（仅 ItemFlowMonitor 使用）。 */
    AlarmManager getAlarmManager();

    /** GUI 手动重置：只清时间序列样本，保留配置。 */
    void manualResetStatistics();

    /** 过滤槽（类型槽，支持 item 与 fluid AEKey；没有过滤槽的宿主默认空槽）。 */
    default InternalInventory getFilterInventory() {
        return InternalInventory.empty();
    }
}