package com.aeflowmonitor.registry;

import com.aeflowmonitor.AeFlowMonitorMod;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.RegisterEvent;

/**
 * ME-Part 注册说明。
 *
 * 实际状态（已核对）：三个部件由 ModItems 里的 PartItem 注册，
 * 本类只保留 RegisterEvent 监听占位，避免主类注册流程改动；
 * 若 AE2 15.0.14 未来改用独立 part registry，再在此处补注册逻辑。
 */
public final class ModParts {

    private ModParts() {
    }

    public static void register(final IEventBus modBus) {
        modBus.addListener(ModParts::onRegisterEvent);
    }

    private static void onRegisterEvent(final RegisterEvent event) {
        // 三个部件均已通过 ModItems 注册 PartItem；此处仅记录注册事件供调试。
        if (event.getRegistryKey().location().getPath().equals("items")) {
            AeFlowMonitorMod.LOGGER.info("ModParts#onRegisterEvent called (parts registered via ModItems).");
        }
    }
}