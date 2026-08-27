package com.aeflowmonitor.host;

import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.part.RateStateTerminalPart;

import java.util.List;

/**
 * RateStateTerminal 的 GUI 宿主公共接口。
 * 实际 ME-Part 与遗留 BlockEntity 外壳都实现该接口，
 * 让 Menu / Screen 只依赖终端特有的显示状态，不依赖具体物理宿主。
 */
public interface RateStateTerminalHost extends FlowMonitorHost {

    /** 两种显示模式：文本列表 / 简约柱状图。 */
    RateStateTerminalPart.DisplayMode getDisplayMode();

    void setDisplayMode(RateStateTerminalPart.DisplayMode displayMode);

    /** 搜索过滤文本。 */
    String getSearchText();

    void setSearchText(String searchText);

    /** 列表最大显示条数（GUI 可调）。 */
    int getMaxDisplayEntries();

    void setMaxDisplayEntries(int maxDisplayEntries);

    /** 当前应显示的活跃 key 快照列表（黑名单过滤 + 搜索 + 吞吐降序 + 条数限制）。 */
    List<KeyRateSnapshot> getDisplayedSnapshots();

    /** 点击某条 AEKey 时读取当前库存量（AE2 API，观察只读）。 */
    long getCurrentStock(LogicalAeKey key);
}