package com.aeflowmonitor.config;

import com.aeflowmonitor.alarm.ThresholdConfig;
import com.aeflowmonitor.data.ComponentFilterState;
import com.aeflowmonitor.service.BlacklistEntry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

import java.util.ArrayList;
import java.util.List;

/**
 * ItemFlowMonitor / RateStateTerminal 的持久化配置。
 *
 * 持久化范围：窗口配置、阈值配置、黑名单正则/通配符列表、组件过滤复选框状态。
 * 绝不持久化时间序列样本。
 */
public final class FlowMonitorConfig {

    private int windowSeconds = 1;
    private final ThresholdConfig thresholds = new ThresholdConfig();
    private final List<BlacklistEntry> blacklist = new ArrayList<>();
    private final ComponentFilterState componentFilter = new ComponentFilterState();
    /** 升级卡生效快照（Part 每次推送配置前刷新）：反相卡 / 模糊卡 / 容量卡数量。 */
    private boolean filterInverted;
    private boolean filterFuzzy;
    private int filterCapacityCards;
    /** 黑名单开关：开 = 过滤槽匹配的条目从统计/显示中排除（类似 AE2 存储总线黑名单模式）。 */
    private boolean blacklistEnabled;

    public int getWindowSeconds() {
        return Math.max(1, windowSeconds);
    }

    public void setWindowSeconds(final int windowSeconds) {
        this.windowSeconds = Math.max(1, windowSeconds);
    }

    public ThresholdConfig getThresholds() {
        return thresholds;
    }

    public List<BlacklistEntry> getBlacklist() {
        return blacklist;
    }

    public ComponentFilterState getComponentFilter() {
        return componentFilter;
    }

    public boolean isFilterInverted() {
        return filterInverted;
    }

    public void setFilterInverted(final boolean filterInverted) {
        this.filterInverted = filterInverted;
    }

    public boolean isFilterFuzzy() {
        return filterFuzzy;
    }

    public void setFilterFuzzy(final boolean filterFuzzy) {
        this.filterFuzzy = filterFuzzy;
    }

    public int getFilterCapacityCards() {
        return filterCapacityCards;
    }

    public void setFilterCapacityCards(final int filterCapacityCards) {
        this.filterCapacityCards = Math.max(0, filterCapacityCards);
    }

    public boolean isBlacklistEnabled() {
        return blacklistEnabled;
    }

    public void setBlacklistEnabled(final boolean blacklistEnabled) {
        this.blacklistEnabled = blacklistEnabled;
    }

    /** 写 NBT：只写配置。 */ 
    public CompoundTag writeToNbt() {
        final CompoundTag tag = new CompoundTag();
        tag.putInt("windowSeconds", windowSeconds);
        tag.put("thresholds", thresholds.save());
        tag.put("componentFilter", componentFilterTag());
        tag.put("blacklist", blacklistTag());
        tag.putBoolean("filterInverted", filterInverted);
        tag.putBoolean("filterFuzzy", filterFuzzy);
        tag.putInt("filterCapacityCards", filterCapacityCards);
        tag.putBoolean("blacklistEnabled", blacklistEnabled);
        return tag;
    }

    /** 读 NBT：只读配置，样本永远不在这里出现。 */
    public void readFromNbt(final CompoundTag tag) {
        if (tag.contains("windowSeconds")) {
            windowSeconds = Math.max(1, tag.getInt("windowSeconds"));
        }
        if (tag.contains("thresholds")) {
            thresholds.load(tag.getCompound("thresholds"));
        }
        if (tag.contains("componentFilter")) {
            loadComponentFilter(tag.getCompound("componentFilter"));
        }
        if (tag.contains("blacklist")) {
            loadBlacklist(tag.getList("blacklist", net.minecraft.nbt.Tag.TAG_STRING));
        }
        if (tag.contains("filterInverted")) {
            filterInverted = tag.getBoolean("filterInverted");
        }
        if (tag.contains("filterFuzzy")) {
            filterFuzzy = tag.getBoolean("filterFuzzy");
        }
        if (tag.contains("filterCapacityCards")) {
            filterCapacityCards = Math.max(0, tag.getInt("filterCapacityCards"));
        }
        if (tag.contains("blacklistEnabled")) {
            blacklistEnabled = tag.getBoolean("blacklistEnabled");
        }
    }

    private CompoundTag componentFilterTag() {
        final CompoundTag tag = new CompoundTag();
        componentFilter.writeToNbt(tag);
        return tag;
    }

    private void loadComponentFilter(final CompoundTag tag) {
        componentFilter.readFromNbt(tag);
    }

    private ListTag blacklistTag() {
        final ListTag list = new ListTag();
        for (final BlacklistEntry entry : blacklist) {
            list.add(StringTag.valueOf(entry.getType().name() + "|" + entry.getPattern()));
        }
        return list;
    }

    private void loadBlacklist(final ListTag list) {
        blacklist.clear();
        for (final net.minecraft.nbt.Tag tag : list) {
            final String line = tag.getAsString();
            final int split = line.indexOf('|');
            if (split <= 0) {
                continue;
            }
            final BlacklistEntry.MatchType type =
                    BlacklistEntry.MatchType.valueOf(line.substring(0, split));
            blacklist.add(new BlacklistEntry(type, line.substring(split + 1)));
        }
    }
}
