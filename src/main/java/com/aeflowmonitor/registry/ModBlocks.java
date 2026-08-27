package com.aeflowmonitor.registry;

import com.aeflowmonitor.AeFlowMonitorMod;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 组件 Block 注册骨架（当前为空）。
 *
 * ItemFlowMonitor / RateStateTerminal / RateEmitter 均已改为挂在 ME 电缆上的 PartItem，
 * 不再需要各自独立的 Block / BlockEntity 注册。
 * 遗留的 Block 外壳类保留在 block/ 包中仅作参考（点击 CableBus 转发给 Part）。
 */
public final class ModBlocks {

    public static final DeferredRegister<Block> REGISTER =
            DeferredRegister.create(ForgeRegistries.BLOCKS, AeFlowMonitorMod.MOD_ID);

    private ModBlocks() {
    }
}