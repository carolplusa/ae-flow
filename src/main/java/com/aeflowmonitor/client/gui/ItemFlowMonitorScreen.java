package com.aeflowmonitor.client.gui;

import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.SourceSnapshot;
import com.aeflowmonitor.menu.ItemFlowMonitorMenu;
import com.aeflowmonitor.net.ModNetwork;
import com.aeflowmonitor.net.packet.ComponentSourceSyncPacket;
import com.aeflowmonitor.net.packet.ResetStatisticsPacket;
import com.aeflowmonitor.net.packet.ThresholdConfigPacket;
import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.style.StyleManager;
import appeng.menu.SlotSemantics;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ClickType;
import appeng.menu.slot.FakeSlot;
import appeng.helpers.InventoryAction;
import appeng.core.sync.packets.InventoryActionPacket;
import appeng.core.sync.network.NetworkHandler;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.List;

/**
 * ItemFlowMonitor GUI —— 按“ME 输入总线”样式重做。
 *
 * 窗口 176x251（AE2 generatedBackground）：
 * - 右上侧竖排 5 个图标按钮：上一个 / 下一个 / 重置 / 过滤与升级 / 组件过滤；
 * - 过滤/升级页：3 列 x 6 行过滤槽（默认 2 行，每张容量卡解锁 1 行），
 *   右侧 3 格升级槽（模糊 / 反相 / 容量），底部黑名单开关；
 * - 关闭过滤页时同一区域显示实时速率与来源列表；
 * - 底部显示玩家背包，支持“从背包拿物品点过滤槽”和 JEI 拖放。
 *
 * 槽位坐标完全交给 AE2 ScreenStyle（item_flow_monitor.json），
 * 与手动/原版渲染一一对应，不再出现“格子与背景错位”。
 */
public class ItemFlowMonitorScreen extends AEBaseScreen<ItemFlowMonitorMenu> {

    // ===== 过滤页几何（与 assets/ae2/screens/item_flow_monitor.json 保持一致） =====
    private static final int FILTER_GRID_X = 8;
    private static final int FILTER_GRID_Y = 29;
    private static final int FILTER_COLS = 3;
    private static final int FILTER_DEFAULT_ROWS = 2;
    private static final int FILTER_MAX_ROWS = 6;

    /** 页面面板：覆盖窗口左上区域（槽位背景）。 */
    private static final int PANEL_X = 4;
    private static final int PANEL_Y = 4;
    private static final int PANEL_W = 146;
    private static final int PANEL_H = 126;

    /** 右侧图标按钮列。 */
    private static final int RAIL_X = 154;
    private static final int RAIL_Y0 = 20;
    private static final int RAIL_GAP = 20;

    /** 组件过滤悬浮窗。 */
    private static final int COMP_X0 = 8;
    private static final int COMP_Y0 = 16;
    private static final int COMP_W = 160;
    private static final int COMP_H = 132;
    private static final int COMP_COLS = 6;
    private static final int COMP_PER_PAGE = 24;

    private AeButton prevButton;
    private AeButton nextButton;
    private AeButton resetButton;
    private AeButton filterButton;
    private AeButton compButton;
    private AeButton blacklistButton;
    private Button compPrevPage;
    private Button compNextPage;
    private Button compClose;

    private boolean filterOpen;
    private boolean compOpen;
    private int compPage;

    private FlowMonitorConfig config = new FlowMonitorConfig();
    private int seenCacheVersion = -1;
    private int selectedKeyIndex = -1;
    private List<KeyRateSnapshot> snapshots = List.of();
    private List<ComponentSourceSyncPacket.ComponentSourceEntry> componentSources = List.of();
    private final List<CompIconButton> compButtons = new ArrayList<>();

    public ItemFlowMonitorScreen(final ItemFlowMonitorMenu menu,
                                 final Inventory playerInventory,
                                 final Component title) {
        super(menu, playerInventory, title,
                StyleManager.loadStyleDoc("/screens/item_flow_monitor.json"));
        this.imageWidth = 176;
        this.imageHeight = 251;
    }

    @Override
    protected void init() {
        super.init();
        refreshFromCache();

        final int rx = leftPos + RAIL_X;
        prevButton = new AeButton(rx, topPos + RAIL_Y0, 16, 16, Component.literal("\u25C0"), b -> {
            selectedKeyIndex--;
            clampKeyIndex();
        });
        nextButton = new AeButton(rx, topPos + RAIL_Y0 + RAIL_GAP, 16, 16, Component.literal("\u25B6"), b -> {
            selectedKeyIndex++;
            clampKeyIndex();
        });
        resetButton = new AeButton(rx, topPos + RAIL_Y0 + RAIL_GAP * 2, 16, 16, Component.literal("\u21BA"), b ->
                ModNetwork.getChannel().sendToServer(new ResetStatisticsPacket(hostPos(), hostSide())));
        filterButton = new AeButton(rx, topPos + RAIL_Y0 + RAIL_GAP * 3, 16, 16, Component.literal("\u2699"), b -> {
            filterOpen = !filterOpen;
            if (filterOpen) {
                compOpen = false;
            }
            updateSlotVisibility();
        });
        compButton = new AeButton(rx, topPos + RAIL_Y0 + RAIL_GAP * 4, 16, 16, Component.literal("\u25A3"), b -> {
            compOpen = !compOpen;
            if (compOpen) {
                filterOpen = false;
                rebuildCompButtons();
            }
            updateSlotVisibility();
        });

        // 黑名单开关（过滤页右下角，位置在 render 里按可见槽行数动态摆放）。
        blacklistButton = new AeButton(0, 0, 128, 12, Component.literal("黑名单"), b -> {
            config.setBlacklistEnabled(!config.isBlacklistEnabled());
            sendThresholdConfig();
        });

        compPrevPage = new AeButton(leftPos + COMP_X0 + 12, topPos + COMP_Y0 + COMP_H - 22, 16, 12, Component.literal("\u25C0"), b -> {
            compPage--;
            rebuildCompButtons();
        });
        compNextPage = new AeButton(leftPos + COMP_X0 + COMP_W - 28, topPos + COMP_Y0 + COMP_H - 22, 16, 12, Component.literal("\u25B6"), b -> {
            compPage++;
            rebuildCompButtons();
        });
        compClose = new AeButton(leftPos + COMP_X0 + COMP_W - 26, topPos + COMP_Y0 + 4, 16, 12, Component.literal("X"), b -> {
            compOpen = false;
            updateSlotVisibility();
        });

        addRenderableWidget(prevButton);
        addRenderableWidget(nextButton);
        addRenderableWidget(resetButton);
        addRenderableWidget(filterButton);
        addRenderableWidget(compButton);
        addRenderableWidget(blacklistButton);
        addRenderableWidget(compPrevPage);
        addRenderableWidget(compNextPage);
        addRenderableWidget(compClose);

        updateSlotVisibility();
        clampKeyIndex();
    }

    /** 打开/关闭过滤页时，切换 CONFIG / UPGRADE 槽位的可见性。 */
    private void updateSlotVisibility() {
        final boolean visible = filterOpen && !compOpen;
        setSlotsHidden(SlotSemantics.CONFIG, !visible);
        setSlotsHidden(SlotSemantics.UPGRADE, !visible);
        compPrevPage.visible = compOpen && componentSources.size() > COMP_PER_PAGE;
        compNextPage.visible = compOpen && componentSources.size() > COMP_PER_PAGE;
        compClose.visible = compOpen;
        blacklistButton.visible = visible;
    }

    // ===== 缓存刷新 =====

    private void refreshFromCache() {
        final int version = ClientConfigCache.version();
        if (version == seenCacheVersion) {
            return;
        }
        seenCacheVersion = version;
        config = ClientConfigCache.monitorConfig(hostPos(), hostSide());
        componentSources = ClientConfigCache.componentSources(hostPos(), hostSide());
        rebuildCompButtons();
    }

    private void rebuildCompButtons() {
        for (final CompIconButton btn : compButtons) {
            removeWidget(btn);
        }
        compButtons.clear();
        if (!compOpen) {
            return;
        }
        final int total = componentSources.size();
        final int pages = Math.max(1, (total + COMP_PER_PAGE - 1) / COMP_PER_PAGE);
        compPage = Math.max(0, Math.min(compPage, pages - 1));
        final int start = compPage * COMP_PER_PAGE;
        for (int i = start; i < Math.min(start + COMP_PER_PAGE, total); i++) {
            final ComponentSourceSyncPacket.ComponentSourceEntry entry = componentSources.get(i);
            final int col = (i - start) % COMP_COLS;
            final int row = (i - start) / COMP_COLS;
            final CompIconButton btn = new CompIconButton(
                    leftPos + COMP_X0 + 12 + col * 22,
                    topPos + COMP_Y0 + 20 + row * 22,
                    entry, () -> config.getComponentFilter().isVisible(entry.id()), b -> {
                config.getComponentFilter().setVisible(entry.id(),
                        !config.getComponentFilter().isVisible(entry.id()));
                sendThresholdConfig();
            });
            compButtons.add(btn);
            addRenderableWidget(btn);
        }
    }

    // ===== 渲染 =====

    @Override
    public void drawBG(final GuiGraphics graphics, final int mouseX, final int mouseY,
                       final int bgX, final int bgY, final float partialTick) {
        super.drawBG(graphics, mouseX, mouseY, bgX, bgY, partialTick);
        // 统计页才画不透明面板；过滤页露出 storagebus 背景，背包槽位不再被盖住。
        if (!filterOpen && !compOpen) {
            graphics.fill(leftPos + PANEL_X, topPos + PANEL_Y,
                    leftPos + PANEL_X + PANEL_W, topPos + PANEL_Y + PANEL_H, 0xFF101216);
            graphics.fill(leftPos + PANEL_X + 1, topPos + PANEL_Y + 1,
                    leftPos + PANEL_X + PANEL_W - 1, topPos + PANEL_Y + PANEL_H - 1, 0xFF1E232B);
        }

        if (filterOpen && !compOpen) {
            drawLockedFilterRows(graphics);
        }
        if (compOpen) {
            // 组件过滤悬浮窗：完全不透明并盖住下层文字；窗口本身不画标题/页号/空提示文字。
            graphics.fill(leftPos + COMP_X0, topPos + COMP_Y0,
                    leftPos + COMP_X0 + COMP_W, topPos + COMP_Y0 + COMP_H, 0xFF101216);
            graphics.fill(leftPos + COMP_X0 + 1, topPos + COMP_Y0 + 1,
                    leftPos + COMP_X0 + COMP_W - 1, topPos + COMP_Y0 + COMP_H - 1, 0xFF1E232B);
        }
    }

    /** 显示仍未解锁的过滤行（锁住的格子），让“容量卡展开”一目了然。 */
    private void drawLockedFilterRows(final GuiGraphics graphics) {
        final int visible = visibleFilterRows();
        for (int row = visible; row < FILTER_MAX_ROWS; row++) {
            for (int col = 0; col < FILTER_COLS; col++) {
                final int sx = leftPos + FILTER_GRID_X + col * 18;
                final int sy = topPos + FILTER_GRID_Y + row * 18;
                graphics.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFF252A30);
                graphics.fill(sx, sy, sx + 16, sy + 16, 0xFF11151A);
            }
        }
    }

    @Override
    public void render(final GuiGraphics graphics, final int mouseX, final int mouseY,
                       final float partialTick) {
        refreshFromCache();
        updateFilterPageWidgets();
        super.render(graphics, mouseX, mouseY, partialTick);

        if (!filterOpen && !compOpen) {
            renderStats(graphics);
        }

        renderHoverTooltips(graphics, mouseX, mouseY);
        if (compOpen) {
            for (final CompIconButton btn : compButtons) {
                if (btn.isHoveredOrFocused()) {
                    graphics.renderTooltip(font, btn.tooltip(), mouseX, mouseY);
                    break;
                }
            }
        }
    }

    /** 黑名单按钮位置随可见过滤行数动态下移，避免页面留大片空白。 */
    private void updateFilterPageWidgets() {
        if (blacklistButton == null) {
            return;
        }
        final int rows = visibleFilterRows();
        final int by = topPos + FILTER_GRID_Y + rows * 18 + 4;
        blacklistButton.setX(leftPos + FILTER_GRID_X);
        blacklistButton.setY(by);
        blacklistButton.setMessage(Component.literal(
                config.isBlacklistEnabled() ? "黑名单：开" : "黑名单：关"));
    }

    private int visibleFilterRows() {
        return Math.min(FILTER_MAX_ROWS,
                FILTER_DEFAULT_ROWS + Math.max(0, config.getFilterCapacityCards()));
    }

    private void renderStats(final GuiGraphics graphics) {
        final List<KeyRateSnapshot> list = currentSnapshots();
        if (list.isEmpty()) {
            graphics.drawString(font, Component.literal("（当前无活跃流量）"),
                    leftPos + PANEL_X + 8, topPos + PANEL_Y + 18, 0xFF808080);
            return;
        }
        clampKeyIndex();
        final KeyRateSnapshot snapshot = list.get(selectedKeyIndex);
        graphics.drawString(font, Component.literal(snapshot.getKey().getDisplayName()),
                leftPos + PANEL_X + 8, topPos + PANEL_Y + 18, 0xFFE6B54A);
        graphics.drawString(font, Component.literal(
                        "当前 " + snapshot.getAveragePerSecond() + "/s   峰值 "
                                + snapshot.getPeakPerSecond() + "/s   净值 "
                                + snapshot.getNetPerSecond() + "/s"),
                leftPos + PANEL_X + 8, topPos + PANEL_Y + 32, 0xFFD0D0D0);
        graphics.drawString(font, Component.literal("来源设备（按吞吐降序）"),
                leftPos + PANEL_X + 8, topPos + PANEL_Y + 46, 0xFF9FA8B3);
        int y = topPos + PANEL_Y + 58;
        int shown = 0;
        for (final SourceSnapshot src : snapshot.getSources()) {
            if (!config.getComponentFilter().isVisible(src.getComponentId())) {
                continue;
            }
            graphics.drawString(font, Component.literal(
                            src.getSourceName() + " @ " + src.getBlockPos() + "  " + src.throughput()),
                    leftPos + PANEL_X + 8, y, 0xFF9FA8B3);
            y += 10;
            shown++;
            if (y > topPos + PANEL_Y + PANEL_H - 10) {
                break;
            }
        }
        if (shown == 0) {
            graphics.drawString(font, Component.literal("（按组件过滤隐藏全部来源）"),
                    leftPos + PANEL_X + 8, topPos + PANEL_Y + 58, 0xFF707070);
        }
    }

    private void renderHoverTooltips(final GuiGraphics graphics, final int mouseX, final int mouseY) {
        if (prevButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("上一个物品"), mouseX, mouseY);
        } else if (nextButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("下一个物品"), mouseX, mouseY);
        } else if (resetButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("重置统计（保留配置）"), mouseX, mouseY);
        } else if (filterButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("过滤 / 升级"), mouseX, mouseY);
        } else if (compButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("组件过滤"), mouseX, mouseY);
        }
    }

    private List<KeyRateSnapshot> currentSnapshots() {
        return ClientSnapshotCache.get(hostPos(), hostSide());
    }

    private void clampKeyIndex() {
        final List<KeyRateSnapshot> list = currentSnapshots();
        if (list.isEmpty()) {
            selectedKeyIndex = -1;
            return;
        }
        selectedKeyIndex = Math.max(0, Math.min(selectedKeyIndex, list.size() - 1));
    }

    /** JEI 拖放只应在过滤页打开时给出目标槽。 */
    public boolean isFilterPageOpen() {
        return filterOpen && !compOpen;
    }


    // ===== 过滤槽交互：左键用背包物品标记 / 清空，右键放入单个，兼容 JEI 拖放语义 =====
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

    private void sendThresholdConfig() {
        ModNetwork.getChannel().sendToServer(new ThresholdConfigPacket(
                hostPos(), hostSide(), config.writeToNbt()));
    }

    private BlockPos hostPos() {
        return menu.getHostPos();
    }

    private Direction hostSide() {
        return menu.getHostSide();
    }

    /** AE 风格深色按钮：激活时金色描边。 */
    private static class AeButton extends Button {
        private static final Button.CreateNarration NO_NARRATION = button -> Component.empty();
        private boolean active;

        private AeButton(final int x, final int y, final int width, final int height,
                         final Component message, final OnPress onPress) {
            super(x, y, width, height, message, onPress, NO_NARRATION);
        }

        public void setActive(final boolean active) {
            this.active = active;
        }

        @Override
        protected void renderWidget(final GuiGraphics graphics, final int mouseX, final int mouseY,
                                    final float partialTick) {
            final boolean hover = isHoveredOrFocused();
            final int frame = active ? 0xFFE6B54A : (hover ? 0xFF5A6B7C : 0xFF2B3238);
            final int bg = active ? 0xFF2E3321 : (hover ? 0xFF39434B : 0xFF1C2227);
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), frame);
            graphics.fill(getX() + 1, getY() + 1, getX() + getWidth() - 1, getY() + getHeight() - 1, bg);
            final var f = net.minecraft.client.Minecraft.getInstance().font;
            final int textX = getX() + (getWidth() - f.width(getMessage())) / 2;
            final int textY = getY() + (getHeight() - 8) / 2;
            graphics.drawString(f, getMessage(), textX, textY, 0xFFE2E6EA);
        }
    }

    /** 组件过滤：物品图标按钮，点击切换启用/禁用。 */
    private static final class CompIconButton extends Button {
        private static final Button.CreateNarration NO_NARRATION = button -> Component.empty();
        private final ComponentSourceSyncPacket.ComponentSourceEntry entry;
        private final java.util.function.BooleanSupplier enabled;

        private CompIconButton(final int x, final int y,
                               final ComponentSourceSyncPacket.ComponentSourceEntry entry,
                               final java.util.function.BooleanSupplier enabled,
                               final OnPress onPress) {
            super(x, y, 20, 20, Component.literal(entry.id()), onPress, NO_NARRATION);
            this.entry = entry;
            this.enabled = enabled;
        }

        public Component tooltip() {
            final ItemStack icon = icon();
            final String name = icon.isEmpty() ? entry.id()
                    : icon.getHoverName().getString();
            return Component.literal(name + (enabled.getAsBoolean() ? "（启用）" : "（禁用）"));
        }

        private ItemStack icon() {
            final ItemStack stack = stackOf(entry.itemId());
            return stack.isEmpty() ? stackOf(entry.id()) : stack;
        }

        private static ItemStack stackOf(final String id) {
            if (id == null || id.isBlank()) {
                return ItemStack.EMPTY;
            }
            final ResourceLocation loc = ResourceLocation.tryParse(id);
            if (loc == null) {
                return ItemStack.EMPTY;
            }
            final var item = ForgeRegistries.ITEMS.getValue(loc);
            return item == null || item == net.minecraft.world.item.Items.AIR
                    ? ItemStack.EMPTY : new ItemStack(item);
        }

        @Override
        protected void renderWidget(final GuiGraphics graphics, final int mouseX, final int mouseY,
                                    final float partialTick) {
            final boolean on = enabled.getAsBoolean();
            final boolean hover = isHoveredOrFocused();
            final int frame = on ? 0xFFE6B54A : (hover ? 0xFF5A6B7C : 0xFF2B3238);
            final int bg = on ? 0xFF2E3321 : (hover ? 0xFF39434B : 0xFF1C2227);
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), frame);
            graphics.fill(getX() + 1, getY() + 1, getX() + getWidth() - 1, getY() + getHeight() - 1, bg);
            final ItemStack icon = icon();
            if (!icon.isEmpty()) {
                graphics.renderItem(icon, getX() + 2, getY() + 2);
            }
        }
    }
}
