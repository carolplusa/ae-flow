package com.aeflowmonitor.client.jei;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.client.gui.ItemFlowMonitorScreen;
import appeng.api.stacks.GenericStack;
import appeng.menu.SlotSemantics;
import appeng.menu.slot.FakeSlot;
import appeng.menu.slot.OptionalFakeSlot;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import java.util.ArrayList;
import java.util.List;

/**
 * JEI 拖放集成：ItemFlowMonitor 的所有“当前可见过滤槽”都可作为拖放目标，
 * 与导入总线行为一致（默认 2 行 6 格；容量卡解锁更多行）。
 *
 * 目标坐标直接取自菜单槽位坐标，因此与格子渲染、点击区域完全一致。
 */
@JeiPlugin
public final class ItemFlowMonitorJeiPlugin implements IModPlugin {

    public static final ResourceLocation UID =
            new ResourceLocation(AeFlowMonitorMod.MOD_ID, "item_flow_monitor_jei");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerGuiHandlers(final IGuiHandlerRegistration registration) {
        registration.addGhostIngredientHandler(
                ItemFlowMonitorScreen.class, new ItemFlowMonitorGhostHandler());
    }

    private static final class ItemFlowMonitorGhostHandler
            implements IGhostIngredientHandler<ItemFlowMonitorScreen> {

        @Override
        public <I> List<Target<I>> getTargetsTyped(final ItemFlowMonitorScreen screen,
                                                   final ITypedIngredient<I> ingredient,
                                                   final boolean doStart) {
            if (!screen.isFilterPageOpen()) {
                return List.of();
            }
            final List<Target<I>> targets = new ArrayList<>();
            for (final Slot slot : screen.getMenu().getSlots(SlotSemantics.CONFIG)) {
                if (!(slot instanceof FakeSlot fake)) {
                    continue;
                }
                if (slot instanceof OptionalFakeSlot optional && !optional.isSlotEnabled()) {
                    continue; // 容量卡未解锁的行不接受拖放
                }
                final int x = screen.getGuiLeft() + slot.x;
                final int y = screen.getGuiTop() + slot.y;
                targets.add(new Target<>() {
                    @Override
                    public Rect2i getArea() {
                        return new Rect2i(x, y, 16, 16);
                    }

                    @Override
                    public void accept(final I dropped) {
                        acceptDrop(fake, dropped);
                    }
                });
            }
            return targets;
        }

        private static void acceptDrop(final FakeSlot slot, final Object dropped) {
            if (dropped instanceof ItemStack item && !item.isEmpty()) {
                final ItemStack copy = item.copy();
                copy.setCount(1);
                slot.setFilterTo(copy);
            } else if (dropped instanceof FluidStack fluid && !fluid.isEmpty()) {
                final GenericStack gs = GenericStack.fromFluidStack(fluid);
                if (gs != null) {
                    slot.setFilterTo(GenericStack.wrapInItemStack(gs));
                }
            }
        }

        @Override
        public void onComplete() {
            // 不需要收尾动作
        }
    }
}
