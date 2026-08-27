package com.aeflowmonitor.registry;

import com.aeflowmonitor.AeFlowMonitorMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * AE Flow Monitor 创造物品栏注册。
 *
 * 三个 ME-Part 部件统一放在一个专属标签页：
 * - ItemFlowMonitor（单物品流量监控）
 * - RateStateTerminal（速率状态终端）
 * - RateEmitter（速率发射器）
 *
 * //@RECIPE_REQUIRED 已满足：recipes/*.json 与创造标签同时注册，
 * 玩家可在创造模式搜索或合成获取。
 */
public final class ModCreativeTabs {

    public static final DeferredRegister<CreativeModeTab> REGISTER =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, AeFlowMonitorMod.MOD_ID);

    public static final RegistryObject<CreativeModeTab> AE_FLOW_MONITOR =
            REGISTER.register("ae_flow_monitor",
                    () -> CreativeModeTab.builder()
                            .title(Component.translatable("itemGroup.ae_flow_monitor"))
                            .icon(() -> new ItemStack(ModItems.ITEM_FLOW_MONITOR.get()))
                            .displayItems((params, output) -> {
                                // 顺序即创造标签页内的展示顺序。
                                output.accept(ModItems.ITEM_FLOW_MONITOR.get());
                                output.accept(ModItems.RATE_STATE_TERMINAL.get());
                                output.accept(ModItems.RATE_EMITTER.get());
                            })
                            .build());

    private ModCreativeTabs() {
    }
}