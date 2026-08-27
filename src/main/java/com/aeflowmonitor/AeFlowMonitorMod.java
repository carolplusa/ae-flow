package com.aeflowmonitor;

import com.aeflowmonitor.client.gui.ModScreens;
import com.aeflowmonitor.config.ModConfig;
import com.aeflowmonitor.grid.GridServiceManager;
import com.aeflowmonitor.net.ModNetwork;
import com.aeflowmonitor.registry.ModBlockEntities;
import com.aeflowmonitor.registry.ModCreativeTabs;
import com.aeflowmonitor.registry.ModBlocks;
import com.aeflowmonitor.registry.ModItems;
import com.aeflowmonitor.registry.ModMenus;
import com.aeflowmonitor.registry.ModParts;
import appeng.api.parts.PartModels;
import appeng.api.upgrades.Upgrades;
import appeng.core.definitions.AEItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.registries.RegisterEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * AE Flow Monitor 主类骨架。
 *
 * 注册顺序：
 * 1. 方块 / 方块实体 / ME-Part（ItemFlowMonitor 与 RateStateTerminal 已注册为 PartItem）；
 * 2. 服务端与客户端网络通道；
 * 3. 全局配置；
 * 4. GridServiceManager 接入。
 */
@Mod(AeFlowMonitorMod.MOD_ID)
public final class AeFlowMonitorMod {

    /** 模组 ID：ae_flow_monitor。 */
    public static final String MOD_ID = "ae_flow_monitor";

    /** 报警消息、服务端日志统一使用此 Logger。 */
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    public AeFlowMonitorMod() {
        final IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();

        ModBlocks.REGISTER.register(modBus);
        ModBlockEntities.REGISTER.register(modBus);
        ModMenus.REGISTER.register(modBus);
        ModItems.REGISTER.register(modBus);
        ModCreativeTabs.REGISTER.register(modBus);
        ModParts.register(modBus);

        // 注册 Part 模型（必须在 AE2 冻结 pre-init 之前，模组构造阶段执行）。
        // 发射器按红石输出状态切换 off/on（见 RateEmitterPart.getStaticModels）。
        // @ART_REQUIRED 已满足：off/on 模型与贴图均已提供。
        PartModels.registerModels(
                new ResourceLocation(MOD_ID, "part/item_flow_monitor_off"),
                new ResourceLocation(MOD_ID, "part/rate_state_terminal_off"),
                new ResourceLocation(MOD_ID, "part/rate_emitter_off"),
                new ResourceLocation(MOD_ID, "part/rate_emitter_on"));
        // 为监控器注册 AE2 原版升级卡（模糊卡/反相卡/容量卡），
        // 之后 UpgradeInventories.forMachine 会自动只接受这三种卡片。
        // 升级卡关联必须在物品注册完成之后（RegisterEvent）再取 RegistryObject；
        // 若在 Mod 构造期直接调用 .get() 会触发 "Registry Object not present" 崩溃。
        modBus.addListener((RegisterEvent event) -> {
            if (!event.getRegistryKey().equals(ForgeRegistries.ITEMS.getRegistryKey())) {
                return;
            }
            Upgrades.add(ModItems.ITEM_FLOW_MONITOR.get(), AEItems.FUZZY_CARD.asItem(), 1,
                    "gui.ae_flow_monitor.upgrade.fuzzy");
            Upgrades.add(ModItems.ITEM_FLOW_MONITOR.get(), AEItems.INVERTER_CARD.asItem(), 1,
                    "gui.ae_flow_monitor.upgrade.inverter");
            Upgrades.add(ModItems.ITEM_FLOW_MONITOR.get(), AEItems.CAPACITY_CARD.asItem(), 4,
                    "gui.ae_flow_monitor.upgrade.capacity");
        });
        ModConfig.register();
        ModNetwork.register();

        // 客户端专用：Screen 注册；服务端不会加载 client 包。
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ModScreens.register(modBus));

        // //@MANUAL_PORT: AE2 Grid 生命周期挂接方式取决于 15.0.14 的 API；
        // 需要在这里接 IGridService / GridEvent 监听，而不是直接静态注册。
        GridServiceManager.register(modBus);
    }
}
