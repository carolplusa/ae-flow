package com.aeflowmonitor.client.gui;

import com.aeflowmonitor.config.RateEmitterConfig;
import com.aeflowmonitor.menu.RateEmitterMenu;
import com.aeflowmonitor.net.ModNetwork;
import com.aeflowmonitor.net.packet.RateEmitterConfigPacket;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.style.StyleManager;
import appeng.core.sync.network.NetworkHandler;
import appeng.core.sync.packets.InventoryActionPacket;
import appeng.helpers.InventoryAction;
import appeng.menu.slot.FakeSlot;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;


/**
 * RateEmitter GUI：过滤槽 + 指标选择 + 阈值 + 状态条 + 背包区。
 *
 * 过滤槽交互与 ME 发信器一致：背包拿起物品左键标记、空手左键清除、右键减少/替换，
 * 也可从 JEI 直接拖入（见 client/jei/RateEmitterJeiPlugin）。
 *
 * 布局（176x184，ME 发信器背景）：
 * - 0-17   标题 + 右侧状态文字
 * - 22-36  指标三选（流入 / 消耗 / 净值）
 * - 44-56  阈值输入
 * - 66-80  大于/小于条件
 * - 86-184 背包区
 */
public class RateEmitterScreen extends AEBaseScreen<RateEmitterMenu> {

    private Button metricInflow;
    private Button metricConsume;
    private Button metricNet;
    private Button conditionButton;
    private EditBox thresholdBox;

    /** 本地编辑用的配置副本（由客户端缓存刷新）。 */
    private RateEmitterConfig config = new RateEmitterConfig();
    private int seenCacheVersion = -1;

    public RateEmitterScreen(final RateEmitterMenu menu, final Inventory playerInventory,
                             final Component title) {
        super(menu, playerInventory, title,
                StyleManager.loadStyleDoc("/screens/rate_emitter.json"));
        this.imageWidth = 176;
        this.imageHeight = 184;
    }

    @Override
    protected void init() {
        super.init();
        refreshFromCache();

        // 布局对齐 ME 发信器：阈值面板 20,17 - 158,79，过滤槽 137,40（见 level_emitter.json）。
        // 三行控件上下拉开：指标 22-36、阈值 44-56、条件 66-80，行间留 8-10px 空隙。
        final int x = leftPos + 23;
        metricInflow = new AeButton(x, topPos + 22, 42, 14,
                Component.literal("流入"),
                b -> { config.setMetric(RateEmitterConfig.Metric.INFLOW_RATE); sendConfig(); });
        metricConsume = new AeButton(x + 46, topPos + 22, 42, 14,
                Component.literal("消耗"),
                b -> { config.setMetric(RateEmitterConfig.Metric.CONSUME_RATE); sendConfig(); });
        metricNet = new AeButton(x + 92, topPos + 22, 42, 14,
                Component.literal("净值"),
                b -> { config.setMetric(RateEmitterConfig.Metric.NET_RATE); sendConfig(); });

        conditionButton = new AeButton(x, topPos + 66, 134, 14,
                Component.literal(conditionLabel(config)),
                        b -> {
                            config.setCondition(config.getCondition() == RateEmitterConfig.Condition.GREATER_THAN
                                    ? RateEmitterConfig.Condition.LESS_THAN
                                    : RateEmitterConfig.Condition.GREATER_THAN);
                            conditionButton.setMessage(Component.literal(conditionLabel(config)));
                            sendConfig();
                        });

        thresholdBox = new EditBox(font, x, topPos + 44, 103, 12, Component.literal("阈值"));
        thresholdBox.setMaxLength(9);
        thresholdBox.setValue(Long.toString(config.getThreshold()));
        thresholdBox.setFilter(s -> s.matches("[0-9]*"));
        // 输入框内容变化且能解析为数字时立即发配置（对齐发信器“输入即生效”的习惯）。
        thresholdBox.setResponder(v -> {
            if (v == null || v.isBlank()) {
                return;
            }
            try {
                final long parsed = Long.parseLong(v);
                if (parsed != config.getThreshold()) {
                    config.setThreshold(parsed);
                    sendConfig();
                }
            } catch (final NumberFormatException ignored) {
                // 半输入状态（如清空、负号未完成）不发送。
            }
        });

        addRenderableWidget(metricInflow);
        addRenderableWidget(metricConsume);
        addRenderableWidget(metricNet);
        addRenderableWidget(conditionButton);
        addRenderableWidget(thresholdBox);
    }

    // ===== 配置槽交互（参考 AEBaseScreen 对 FakeSlot 的处理） =====

    @Override
    protected void slotClicked(final Slot slot, final int slotIdx,
                               final int mouseButton, final ClickType clickType) {
        if (slot instanceof FakeSlot) {
            if (slotIdx < 0) {
                return;
            }
            final InventoryAction action = mouseButton == 1
                    ? InventoryAction.SPLIT_OR_PLACE_SINGLE
                    : InventoryAction.PICKUP_OR_SET_DOWN;
            NetworkHandler.instance().sendToServer(
                    new InventoryActionPacket(action, slotIdx, 0));
            return;
        }
        super.slotClicked(slot, slotIdx, mouseButton, clickType);
    }

    // ===== 配置同步 =====

    private void refreshFromCache() {
        final int v = ClientConfigCache.version();
        if (v == seenCacheVersion) {
            return;
        }
        seenCacheVersion = v;
        config = ClientConfigCache.emitterState(hostPos(), hostSide()).getConfig();
        if (thresholdBox != null && !thresholdBox.isFocused()) {
            thresholdBox.setValue(Long.toString(config.getThreshold()));
        }
        if (conditionButton != null) {
            conditionButton.setMessage(Component.literal(conditionLabel(config)));
        }
    }

    private static String conditionLabel(final RateEmitterConfig config) {
        return config.getCondition() == RateEmitterConfig.Condition.GREATER_THAN
                ? "条件：大于阈值"
                : "条件：小于阈值";
    }

    private void sendConfig() {
        ModNetwork.getChannel().sendToServer(new RateEmitterConfigPacket(
                hostPos(), hostSide(),
                config.getMetric().ordinal(),
                config.getCondition().ordinal(),
                config.getThreshold()));
    }

    private BlockPos hostPos() {
        return menu.getHostPos();
    }

    private Direction hostSide() {
        return menu.getHostSide();
    }

    /** AE 风格按钮：同色系深色底 + 悬停提亮，不使用原版灰色按钮贴图。 */
    private static final class AeButton extends Button {
        private static final Button.CreateNarration NO_NARRATION = button -> Component.empty();

        private AeButton(final int x, final int y, final int width, final int height,
                         final Component message, final OnPress onPress) {
            super(x, y, width, height, message, onPress, NO_NARRATION);
        }

        @Override
        protected void renderWidget(final GuiGraphics graphics, final int mouseX, final int mouseY,
                                    final float partialTick) {
            final boolean hover = isHoveredOrFocused();
            final int frame = hover ? 0xFF5A6B7C : 0xFF2B3238;
            final int bg = hover ? 0xFF39434B : 0xFF1C2227;
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), frame);
            graphics.fill(getX() + 1, getY() + 1, getX() + getWidth() - 1, getY() + getHeight() - 1, bg);
            final var f = net.minecraft.client.Minecraft.getInstance().font;
            final int textX = getX() + (getWidth() - f.width(getMessage())) / 2;
            final int textY = getY() + (getHeight() - 8) / 2;
            graphics.drawString(f, getMessage(), textX, textY, 0xFFE2E6EA);
        }
    }

    // ===== 绘制 =====

    @Override
    public void render(final GuiGraphics graphics, final int mouseX, final int mouseY,
                       final float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        refreshFromCache();
        // 除标题与状态一行外不画多余裸文字；状态行右对齐，保证不超出 UI。
        final var state = ClientConfigCache.emitterState(hostPos(), hostSide());
        final boolean redstone = state.getRedstoneOutput() > 0;
        final long rate = state.getCurrentRatePerSecond();
        final Component status = Component.literal(
                "流速 " + rate + "/s   红石" + (redstone ? "15" : "0"));
        final int statusX = leftPos + imageWidth - 6 - font.width(status);
        graphics.drawString(font, status, statusX, topPos + 5,
                redstone ? 0x55FF55 : 0xFFE0E0E0);
    }
}
