package com.aeflowmonitor.client.gui;

import com.aeflowmonitor.registry.ModMenus;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/**
 * 客户端 Screen 注册骨架。需要在 mod bus 上监听 RegisterMenuScreensEvent。
 */
public final class ModScreens {

    private ModScreens() {
    }

    public static void register(final IEventBus modBus) {
        //@MANUAL_REVIEW: Forge 1.20.1-47.3.0 没有 RegisterMenuScreensEvent，
        // 用客户端 FMLClientSetupEvent + MenuScreens.register 注册。
        modBus.addListener(ModScreens::onClientSetup);
    }

    private static void onClientSetup(final FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            MenuScreens.register(ModMenus.ITEM_FLOW_MONITOR.get(), ItemFlowMonitorScreen::new);
            MenuScreens.register(ModMenus.RATE_STATE_TERMINAL.get(), RateStateTerminalScreen::new);
            MenuScreens.register(ModMenus.RATE_EMITTER.get(), RateEmitterScreen::new);
        });
    }
}