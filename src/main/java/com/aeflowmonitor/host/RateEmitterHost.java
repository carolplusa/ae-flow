package com.aeflowmonitor.host;

import com.aeflowmonitor.config.RateEmitterConfig;
import appeng.api.inventories.InternalInventory;

/**
 * RateEmitter 的 GUI 宿主公共接口。
 * 实际 ME-Part 与遗留 BlockEntity 外壳都实现该接口，
 * 让 Menu / Screen 只依赖发射器特有状态，不依赖具体物理宿主。
 */
public interface RateEmitterHost {

    /** 速率发射器配置：指标 / 阈值 / 比较条件 / 过滤 key。 */
    RateEmitterConfig getConfig();

    /** 过滤槽（类型槽，支持 item 与 fluid AEKey；全局忽略 NBT，无需模糊卡）。 */
    InternalInventory getFilterInventory();

    /** 是否已连接 ME 网格（断网时红石强制 0）。 */
    boolean isNetworkConnected();

    /** 当前过滤 key 的实时速率（GUI 显示用，0 表示无数据或空闲）。 */
    long getCurrentRatePerSecond();

    /** 当前红石输出 0 或 15（业务规则：布尔输出）。 */
    int getRedstoneOutput();
}