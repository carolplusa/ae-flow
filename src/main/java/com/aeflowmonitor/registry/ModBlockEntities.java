package com.aeflowmonitor.registry;

import com.aeflowmonitor.AeFlowMonitorMod;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * 组件 BlockEntity 注册骨架（当前为空）。
 *
 * 三个组件均为 ME-Part，不再注册独立 BlockEntity；
 * 遗留 BlockEntity 外壳类保留在 blockentity/ 包中仅作参考实现。
 */
public final class ModBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> REGISTER =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, AeFlowMonitorMod.MOD_ID);

    private ModBlockEntities() {
    }
}