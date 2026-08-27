package com.aeflowmonitor.blockentity;

import com.aeflowmonitor.alarm.AlarmManager;
import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.host.FlowMonitorHost;
import com.aeflowmonitor.menu.ItemFlowMonitorMenu;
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
 * ItemFlowMonitor 已经改为 ME-Part，挂载在 ME 电缆上，不再使用独立 BlockEntity。
 * 本类仅保留作为 FlowMonitorHost 的参考实现，并便于旧存档/旧方块代码平滑过渡；
 * 实际运行路径请走 com.aeflowmonitor.part.ItemFlowMonitorPart。
 */
public class ItemFlowMonitorBlockEntity extends AbstractFlowMonitorBlockEntity
        implements FlowMonitorHost {

    private final FlowMonitorConfig config = new FlowMonitorConfig();
    private final AlarmManager alarmManager = new AlarmManager();

    private boolean networkConnected;

    public ItemFlowMonitorBlockEntity(final BlockPos pos, final BlockState state) {
        // //@MANUAL_REVIEW: 本类不再是注册的 BlockEntity 类型；此处类型按需替换。
        this(null, pos, state);
    }

    public ItemFlowMonitorBlockEntity(final BlockEntityType<?> type,
                                      final BlockPos pos, final BlockState state) {
        super(type, pos, state);
    }

    @Override
    public FlowMonitorConfig getConfig() {
        return config;
    }

    @Override
    public AlarmManager getAlarmManager() {
        return alarmManager;
    }

    @Override
    public boolean isNetworkConnected() {
        return networkConnected;
    }

    public void setNetworkConnected(final boolean connected) {
        this.networkConnected = connected;
    }

    @Override
    public void onNetworkConnected() {
        networkConnected = true;
    }

    @Override
    public void onNetworkDisconnected() {
        networkConnected = false;
    }

    @Override
    public void manualResetStatistics() {
        // //@MANUAL_FILL: 调用 GridServiceManager 对应网格服务的 discardSamplesOnly();
    }

    @Override
    protected void writeConfig(final CompoundTag tag) {
        tag.put("flowMonitor", config.writeToNbt());
    }

    @Override
    protected void readConfig(final CompoundTag tag) {
        if (tag.contains("flowMonitor")) {
            config.readFromNbt(tag.getCompound("flowMonitor"));
        }
    }

    @Override
    public AbstractContainerMenu createMenu(final int id, final Inventory playerInventory,
                                            final Player player) {
        return new ItemFlowMonitorMenu(id, playerInventory, this);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.ae_flow_monitor.item_flow_monitor");
    }
}