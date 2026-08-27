package com.aeflowmonitor.registry;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.part.ItemFlowMonitorPart;
import com.aeflowmonitor.part.RateEmitterPart;
import com.aeflowmonitor.part.RateStateTerminalPart;
import appeng.items.parts.PartItem;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * 物品注册骨架。
 *
 * ItemFlowMonitor 与 RateStateTerminal 均已注册为真正的 AE2 ME-Part 物品，
 * 放置路径统一走 AE2 PartPlacement（右键 ME 电缆）。
 * RateEmitter 的物品在后续步骤再加。
 *
 * //@RECIPE_REQUIRED: 尚未注册 creative tab / item group，测试时用 /give 获取。
 */
public final class ModItems {

    public static final DeferredRegister<Item> REGISTER =
            DeferredRegister.create(ForgeRegistries.ITEMS, AeFlowMonitorMod.MOD_ID);

    /** ME 电缆上的 ItemFlowMonitor 部件物品。 */
    public static final RegistryObject<PartItem<ItemFlowMonitorPart>> ITEM_FLOW_MONITOR =
            REGISTER.register("item_flow_monitor",
                    () -> new PartItem<>(new Item.Properties(),
                            ItemFlowMonitorPart.class,
                            ItemFlowMonitorPart::new));

    /** ME 电缆上的 RateStateTerminal 部件物品（占用 1 个 AE channel）。 */
    public static final RegistryObject<PartItem<RateStateTerminalPart>> RATE_STATE_TERMINAL =
            REGISTER.register("rate_state_terminal",
                    () -> new PartItem<>(new Item.Properties(),
                            RateStateTerminalPart.class,
                            RateStateTerminalPart::new));

    /** ME 电缆上的 RateEmitter 部件物品（不占用 AE channel）。 */
    public static final RegistryObject<PartItem<RateEmitterPart>> RATE_EMITTER =
            REGISTER.register("rate_emitter",
                    () -> new PartItem<>(new Item.Properties(),
                            RateEmitterPart.class,
                            RateEmitterPart::new));

    private ModItems() {
    }
}