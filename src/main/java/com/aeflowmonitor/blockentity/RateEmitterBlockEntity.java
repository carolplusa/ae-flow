package com.aeflowmonitor.blockentity;

import com.aeflowmonitor.config.RateEmitterConfig;
import com.aeflowmonitor.host.RateEmitterHost;
import com.aeflowmonitor.menu.RateEmitterMenu;
import appeng.api.inventories.InternalInventory;
import appeng.api.stacks.AEKey;
import appeng.util.ConfigInventory;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 遗留外壳（不再注册）。
 *
 * RateEmitter 的真实组件已改为 ME-Part（com.aeflowmonitor.part.RateEmitterPart），
 * 本类仅保留作为 RateEmitterHost 的参考实现，便于旧存档/旧方块代码平滑过渡；
 * 实际运行路径请走 RateEmitterPart。
 *
 * @see com.aeflowmonitor.part.RateEmitterPart
 */
public class RateEmitterBlockEntity extends AbstractFlowMonitorBlockEntity
        implements RateEmitterHost {

    private final RateEmitterConfig config = new RateEmitterConfig();

    /** 过滤类型槽（item + fluid AEKey），与 Part 实现保持一致。 */
    private final ConfigInventory filterInventory =
            ConfigInventory.configTypes(1, this::setChanged);

    private boolean networkConnected;

    public RateEmitterBlockEntity(final BlockPos pos, final BlockState state) {
        // //@MANUAL_REVIEW: 本类不再是注册的 BlockEntity 类型；此处类型按需替换。
        this(null, pos, state);
    }

    public RateEmitterBlockEntity(final net.minecraft.world.level.block.entity.BlockEntityType<?> type,
                                  final BlockPos pos, final BlockState state) {
        super(type, pos, state);
    }

    // ===== RateEmitterHost（参考实现，逻辑与 Part 一致） =====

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

    @Override
    public long getCurrentRatePerSecond() {
        final AEKey filteredKey = filterInventory.getKey(0);
        if (filteredKey == null || level == null || level.isClientSide) {
            return 0L;
        }
        // //@MANUAL_REVIEW: 参考外壳不承载网格节点，无法直接取 Grid 服务；
        // 真实网格访问与阈值评估见 RateEmitterPart.getCurrentRatePerSecond()。
        return 0L;
    }

    /** 对外直接给方块 getSignal 用的 0/15 强度。 */
    @Override
    public int getRedstoneOutput() {
        //@MANUAL_FILL: 由 RateEmitterPart（或本类内联逻辑）计算后返回 0/15。
        return 0;
    }

    public void serverTick(final net.minecraft.world.level.Level level,
                           final net.minecraft.core.BlockPos pos,
                           final BlockState state) {
        if (level.isClientSide) {
            return;
        }
        //@MANUAL_FILL: 从过滤槽得到 LogicalAeKey；
        // 从 Grid 服务取当前速率；黑名单命中/断网强制 0。
        // 参考实现见 RateEmitterPart.serverTick(currentTick)。
    }

    // ===== 配置持久化（NBT 只保存配置，不保存样本） =====

    @Override
    protected void writeConfig(final CompoundTag tag) {
        tag.put("rateEmitter", config.writeToNbt());
        filterInventory.writeToChildTag(tag, "filterSlot");
    }

    @Override
    protected void readConfig(final CompoundTag tag) {
        if (tag.contains("rateEmitter")) {
            config.readFromNbt(tag.getCompound("rateEmitter"));
        }
        filterInventory.readFromChildTag(tag, "filterSlot");
    }

    @Override
    public AbstractContainerMenu createMenu(final int id, final Inventory playerInventory,
                                            final Player player) {
        return new RateEmitterMenu(id, playerInventory, this);
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.ae_flow_monitor.rate_emitter");
    }
}