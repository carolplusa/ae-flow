package com.aeflowmonitor.blockentity;

import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.host.RateStateTerminalHost;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import com.aeflowmonitor.part.RateStateTerminalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 遗留外壳（不再注册）。
 *
 * RateStateTerminal 已改为 ME-Part，挂载在 ME 电缆上，不再使用独立 BlockEntity。
 * 本类仅保留作为 RateStateTerminalHost 的参考实现。
 */
public class RateStateTerminalBlockEntity extends AbstractFlowMonitorBlockEntity
        implements RateStateTerminalHost {

    private final FlowMonitorConfig config = new FlowMonitorConfig();
    private RateStateTerminalPart.DisplayMode displayMode = RateStateTerminalPart.DisplayMode.TEXT_LIST;
    private String searchText = "";
    private int maxDisplayEntries = 50;
    private boolean networkConnected;

    public RateStateTerminalBlockEntity(final BlockPos pos, final BlockState state) {
        this(null, pos, state);
    }

    public RateStateTerminalBlockEntity(final BlockEntityType<?> type,
                                        final BlockPos pos, final BlockState state) {
        super(type, pos, state);
    }

    @Override
    public FlowMonitorConfig getConfig() {
        return config;
    }

    @Override
    public boolean isNetworkConnected() {
        return networkConnected;
    }

    @Override
    public com.aeflowmonitor.alarm.AlarmManager getAlarmManager() {
        return null; // 终端不产生报警
    }

    @Override
    public void manualResetStatistics() {
        // //@MANUAL_FILL: 调用 GridServiceManager 对应网格服务的 discardSamplesOnly();
    }

    @Override
    public RateStateTerminalPart.DisplayMode getDisplayMode() {
        return displayMode;
    }

    @Override
    public void setDisplayMode(final RateStateTerminalPart.DisplayMode displayMode) {
        this.displayMode = displayMode == null ? RateStateTerminalPart.DisplayMode.TEXT_LIST : displayMode;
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
    public java.util.List<com.aeflowmonitor.data.KeyRateSnapshot> getDisplayedSnapshots() {
        //@MANUAL_FILL: 与 RateStateTerminalPart#getDisplayedSnapshots 相同的过滤链（网格服务取值 + 黑名单 + 搜索 + 排序 + 截断）。
        return java.util.Collections.emptyList();
    }

    @Override
    public long getCurrentStock(final LogicalAeKey key) {
        //@MANUAL_FILL: 与 RateStateTerminalPart#getCurrentStock 相同（通过 IStorageService 只读查询）。
        return 0L;
    }

    @Override
    protected void writeConfig(final CompoundTag tag) {
        tag.put("terminal", config.writeToNbt());
        tag.putString("displayMode", displayMode.name());
        tag.putString("searchText", searchText);
        tag.putInt("maxDisplayEntries", maxDisplayEntries);
    }

    @Override
    protected void readConfig(final CompoundTag tag) {
        if (tag.contains("terminal")) {
            config.readFromNbt(tag.getCompound("terminal"));
        }
        if (tag.contains("displayMode")) {
            displayMode = RateStateTerminalPart.DisplayMode.valueOf(tag.getString("displayMode"));
        }
        searchText = tag.getString("searchText");
        maxDisplayEntries = Math.max(1, tag.getInt("maxDisplayEntries"));
    }

    @Override
    public AbstractContainerMenu createMenu(final int id, final Inventory playerInventory,
                                            final Player player) {
        return new RateStateTerminalMenu(id, playerInventory, this);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.ae_flow_monitor.rate_state_terminal");
    }
}