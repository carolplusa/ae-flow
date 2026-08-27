package com.aeflowmonitor.blockentity;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 组件 BlockEntity 公共骨架。
 *
 * 持久化契约：只保存配置；时间序列样本永远不写入 NBT。
 * 断开 ME 网格时丢弃样本、保留配置；重连后由 Grid 服务重新开始统计。
 */
public abstract class AbstractFlowMonitorBlockEntity extends BlockEntity implements MenuProvider {

    protected AbstractFlowMonitorBlockEntity(final BlockEntityType<?> type,
                                             final BlockPos pos, final BlockState state) {
        super(type, pos, state);
    }

    @Override
    protected void saveAdditional(final CompoundTag tag) {
        super.saveAdditional(tag);
        writeConfig(tag);
    }

    @Override
    public void load(final CompoundTag tag) {
        super.load(tag);
        readConfig(tag);
    }

    /** 只写配置字段，禁止写样本。 */
    protected abstract void writeConfig(CompoundTag tag);

    /** 只读配置字段，禁止读样本。 */
    protected abstract void readConfig(CompoundTag tag);

    /** 统计上下文在断网/重连时由派生类触发。 */
    public void onNetworkConnected() {
    }

    public void onNetworkDisconnected() {
    }
}