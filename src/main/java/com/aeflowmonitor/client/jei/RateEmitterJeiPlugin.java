package com.aeflowmonitor.client.jei;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.client.gui.RateEmitterScreen;
import appeng.api.stacks.GenericStack;
import appeng.menu.slot.FakeSlot;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

import java.util.List;

/**
 * JEI 拖放集成：与 ME 发信器一致，允许从 JEI 直接拖物品/流体到发射器过滤槽。
 *
 * 拖放目标区域取过滤槽屏幕坐标；accept 时把拖入内容包装成 ItemStack，
 * 调用 FakeSlot.setFilterTo()（内部发 AE2 SET_FILTER 包，服务端落地到真实 ConfigInventory）。
 *
 * //@MANUAL_REVIEW: 若未来把过滤槽挪到其他坐标/尺寸，同步调整 getArea()。
 */
@JeiPlugin
public final class RateEmitterJeiPlugin implements IModPlugin {

    public static final ResourceLocation UID =
            new ResourceLocation(AeFlowMonitorMod.MOD_ID, "jei_plugin");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerGuiHandlers(final IGuiHandlerRegistration registration) {
        registration.addGhostIngredientHandler(
                RateEmitterScreen.class, new RateEmitterGhostHandler());
    }

    /** JEI 幽灵拖放处理器：只对发射器过滤槽生效。 */
    private static final class RateEmitterGhostHandler
            implements IGhostIngredientHandler<RateEmitterScreen> {

        @Override
        public <I> List<Target<I>> getTargetsTyped(final RateEmitterScreen screen,
                                                   final ITypedIngredient<I> ingredient,
                                                   final boolean doStart) {
            if (!(screen.getMenu().getSlot(0) instanceof FakeSlot slot)) {
                return List.of();
            }
            // 过滤槽视觉位置固定为 ME 发信器布局 (137,40)，FakeSlot 自身坐标仍是 (0,0)。
            final int x = screen.getGuiLeft() + 137;
            final int y = screen.getGuiTop() + 40;
            return List.of(new Target<>() {
                @Override
                public Rect2i getArea() {
                    return new Rect2i(x, y, 16, 16);
                }

                @Override
                public void accept(final I dropped) {
                    acceptDrop(slot, dropped);
                }
            });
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
