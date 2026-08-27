package com.aeflowmonitor.client.gui;

import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import com.aeflowmonitor.net.ModNetwork;
import com.aeflowmonitor.net.packet.RateStateTerminalConfigPacket;
import com.aeflowmonitor.net.packet.StockQueryPacket;
import com.aeflowmonitor.part.RateStateTerminalPart;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * RateStateTerminal GUI：常态显示 AE 终端物品格 + 玩家背包；
 * 侧边仅保留一个柱状图按钮，点击后弹出独立竖向柱状图窗口，再点按钮或窗口外关闭。
 *
 * 布局（195x204，AE2 终端贴图自然高度）：
 * - 0-17    标题条 + 搜索框
 * - 18-107  顶部物品格（9x5，可滚轮翻页，只有有条目的格子才有高亮与悬浮文本）
 * - 107-121 信息行：显示条数 -/+ 按钮；左侧“选中条目”，右侧“背包”
 * - 122-200 玩家主背包 3 行 + 快捷栏 1 行（真实可交互背包槽）
 * - 弹窗：竖向柱状图，居窗口中部，柱子可点击选中，X 或点击弹窗外关闭
 */
public class RateStateTerminalScreen extends AbstractContainerScreen<RateStateTerminalMenu> {

    private static final int GRID_COLS = 9;
    private static final int GRID_ROWS = 5;
    private static final int GRID_SLOT_SIZE = 18;
    private static final int GRID_X = 8;
    private static final int GRID_Y = 18;

    /** AE2 原版终端 GUI 贴图（terminal.png，256x256 图集）。 */
    private static final ResourceLocation TEXTURE_TERMINAL =
            new ResourceLocation("ae2", "textures/guis/terminal.png");

    /** 竖向柱状图弹窗参数。 */
    private static final int POPUP_W = 180;
    private static final int POPUP_H = 130;
    private static final int POPUP_TITLE_H = 16;
    private static final int POPUP_X0 = 16;      // 柱子区左边距（相对弹窗）
    private static final int POPUP_BOTTOM = 114; // 基线（相对弹窗）
    private static final int POPUP_MAX_H = 76;
    private static final int POPUP_COL_W = 10;
    private static final int POPUP_COL_STEP = 13;
    private static final int POPUP_COLS = 12;

    private Button modeBarButton;
    private Button maxLessButton;
    private Button maxMoreButton;
    private EditBox searchBox;
    private int selectedIndex = -1;
    private LogicalAeKey selectedKey;
    private int gridScroll;
    private boolean networkConnected;

    /** 本地编辑用的显示配置（由客户端缓存刷新）。 */
    private RateStateTerminalPart.DisplayMode displayMode = RateStateTerminalPart.DisplayMode.SLOT_GRID;
    private boolean chartOpen;
    private String searchText = "";
    private int maxDisplayEntries = 50;
    private FlowMonitorConfig config = new FlowMonitorConfig();
    private int seenCacheVersion = -1;

    public RateStateTerminalScreen(final RateStateTerminalMenu menu, final Inventory playerInventory,
                                   final Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = 195;
        this.imageHeight = 204;
    }

    @Override
    protected void init() {
        super.init();
        com.aeflowmonitor.AeFlowMonitorMod.LOGGER.debug(
                "RateStateTerminalScreen.init pos={} side={}", hostPos(), hostSide());
        refreshFromCache();
        // 侧边只保留一个柱状图按钮（B），点击打开/关闭弹窗。
        final int sx = leftPos - 22;
        modeBarButton = new AeButton(sx, topPos + 18, 18, 18, Component.literal("B"), b -> {
                    toggleChart();
                });

        // 搜索框放进 AE 终端头部（base_terminal.json 的位置 80,4 / 89x12）。
        searchBox = new EditBox(font, leftPos + 80, topPos + 4, 89, 12, Component.literal("搜索"));
        searchBox.setMaxLength(32);
        searchBox.setHint(Component.literal("搜索过滤"));
        searchBox.setValue(searchText);
        searchBox.setResponder(v -> {
            // 缓存刷新回填搜索框时值未变，不重复发包；只有玩家真正改动才回发。
            if (v != null && v.equals(searchText)) {
                return;
            }
            searchText = v == null ? "" : v;
            sendDisplayConfig();
        });

        maxLessButton = new AeButton(leftPos + 8, topPos + 108, 12, 12, Component.literal("-"), b -> {
                    maxDisplayEntries = Math.max(1, maxDisplayEntries - 1);
                    sendDisplayConfig();
                });
        maxMoreButton = new AeButton(leftPos + 22, topPos + 108, 12, 12, Component.literal("+"), b -> {
                    maxDisplayEntries = Math.min(200, maxDisplayEntries + 1);
                    sendDisplayConfig();
                });

        addRenderableWidget(modeBarButton);
        addRenderableWidget(searchBox);
        addRenderableWidget(maxLessButton);
        addRenderableWidget(maxMoreButton);
    }

    /** AE 风格深色图标按钮，不使用原版灰色按钮贴图。 */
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

    /** 服务端配置包到达时刷新本地显示配置（版本号避免覆盖正在编辑的输入框）。 */
    private void refreshFromCache() {
        final int v = ClientConfigCache.version();
        if (v == seenCacheVersion) {
            return;
        }
        seenCacheVersion = v;
        final var state = ClientConfigCache.terminalState(hostPos(), hostSide());
        displayMode = state.getMode();
        chartOpen = displayMode == RateStateTerminalPart.DisplayMode.MINIMAL_BAR_CHART;
        searchText = state.getSearchText();
        maxDisplayEntries = state.getMaxDisplayEntries();
        networkConnected = state.isNetworkConnected();
        config = state.getConfig();
        if (searchBox != null && !searchBox.isFocused()) {
            searchBox.setValue(searchText);
        }
    }

    private void toggleChart() {
        chartOpen = !chartOpen;
        displayMode = chartOpen
                ? RateStateTerminalPart.DisplayMode.MINIMAL_BAR_CHART
                : RateStateTerminalPart.DisplayMode.SLOT_GRID;
        sendDisplayConfig();
    }

    private void closeChart() {
        if (chartOpen) {
            chartOpen = false;
            displayMode = RateStateTerminalPart.DisplayMode.SLOT_GRID;
            sendDisplayConfig();
        }
    }

    private void sendDisplayConfig() {
        ModNetwork.getChannel().sendToServer(new RateStateTerminalConfigPacket(
                hostPos(), hostSide(), displayMode.ordinal(), searchText, maxDisplayEntries));
    }

    /** 位置键直接来自菜单（服务端 extraData），客户端缓存按同键写、最近一次兜底。 */
    private BlockPos hostPos() {
        return menu.getHostPos();
    }

    private Direction hostSide() {
        return menu.getHostSide();
    }

    @Override
    public boolean mouseClicked(final double mouseX, final double mouseY, final int button) {
        if (modeBarButton != null && modeBarButton.isMouseOver(mouseX, mouseY)) {
            // 侧边柱状图按钮自己处理，避免被“点击弹窗外关闭”抢先吃掉。
            toggleChart();
            return true;
        }
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        final List<KeyRateSnapshot> list = currentSnapshots();
        if (chartOpen) {
            // 弹窗打开时，搜索框和条数 -/+ 按钮仍可操作，不触发关闭。
            if ((searchBox != null && searchBox.isMouseOver(mouseX, mouseY))
                    || maxLessButton.isMouseOver(mouseX, mouseY)
                    || maxMoreButton.isMouseOver(mouseX, mouseY)) {
                return super.mouseClicked(mouseX, mouseY, button);
            }
        }
        if (chartOpen) {
            if (!insidePopup(mouseX, mouseY)) {
                // 点击弹窗外部：关闭弹窗，不落到主界面，避免误选背包槽。
                closeChart();
                return true;
            }
            if (insideCloseButton(mouseX, mouseY)) {
                closeChart();
                return true;
            }
            final int column = columnAt(mouseX, mouseY);
            if (column >= 0 && column < list.size()) {
                selectedIndex = column;
                selectKey(list.get(column).getKey());
            }
            return true;
        }
        // 顶部物品格始终可点（可先滚轮翻页再点）。
        final int slot = gridSlotAt(mouseX, mouseY);
        if (slot >= 0 && slot < list.size()) {
            selectedIndex = slot;
            selectKey(list.get(slot).getKey());
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 主界面顶部物品格：把坐标换算成列表下标；不在格子内或该格没有条目时返回 -1。 */
    private int gridSlotAt(final double mouseX, final double mouseY) {
        final double relX = mouseX - (leftPos + GRID_X);
        final double relY = mouseY - (topPos + GRID_Y);
        if (relX < 0 || relY < 0
                || relX >= GRID_COLS * GRID_SLOT_SIZE
                || relY >= GRID_ROWS * GRID_SLOT_SIZE) {
            return -1;
        }
        final int col = (int) (relX / GRID_SLOT_SIZE);
        final int visRow = (int) (relY / GRID_SLOT_SIZE);
        final int index = gridScroll + visRow * GRID_COLS + col;
        return index < currentSnapshots().size() ? index : -1;
    }

    /** 柱状图弹窗：判断鼠标是否在弹窗内。 */
    private boolean insidePopup(final double mouseX, final double mouseY) {
        final int px = popupX();
        final int py = popupY();
        return mouseX >= px && mouseX < px + POPUP_W
                && mouseY >= py && mouseY < py + POPUP_H;
    }

    private boolean insideCloseButton(final double mouseX, final double mouseY) {
        final int px = popupX();
        final int py = popupY();
        return mouseX >= px + POPUP_W - 16 && mouseX < px + POPUP_W - 4
                && mouseY >= py + 2 && mouseY < py + 14;
    }

    /** 柱状图弹窗：把鼠标坐标换算成柱子下标；不在柱子区返回 -1。 */
    private int columnAt(final double mouseX, final double mouseY) {
        if (!chartOpen) {
            return -1;
        }
        final double relX = mouseX - (popupX() + POPUP_X0);
        final double relY = mouseY - (popupY() + POPUP_BOTTOM);
        if (relX < 0 || relY > 1 || relY < -POPUP_MAX_H - 4) {
            return -1;
        }
        final int col = (int) (relX / POPUP_COL_STEP);
        if (col < 0 || col >= POPUP_COLS) {
            return -1;
        }
        return col;
    }

    @Override
    public boolean mouseScrolled(final double mouseX, final double mouseY, final double delta) {
        // 顶部物品格始终可滚；柱状图弹窗只展示排序后的前若干条目。
        final int max = Math.max(0, currentSnapshots().size() - GRID_COLS * GRID_ROWS);
        final int shift = (int) -Math.signum(delta);
        gridScroll = Math.max(0, Math.min(max, gridScroll + shift));
        return true;
    }

    /** 切换选中 AEKey：记录当前键并向服务端请求当前库存。 */
    private void selectKey(final LogicalAeKey key) {
        selectedKey = key;
        if (key != null && !ClientStockCache.has(hostPos(), hostSide(), key)) {
            ModNetwork.getChannel().sendToServer(
                    new StockQueryPacket(hostPos(), hostSide(), key));
        }
    }

    private List<KeyRateSnapshot> currentSnapshots() {
        return ClientSnapshotCache.get(hostPos(), hostSide());
    }

    private int popupX() {
        return leftPos + (imageWidth - POPUP_W) / 2;
    }

    private int popupY() {
        return topPos + 38;
    }

    @Override
    protected void renderBg(final GuiGraphics graphics, final float partialTick,
                            final int mouseX, final int mouseY) {
        // 底色兜底
        graphics.fill(leftPos, topPos, leftPos + imageWidth, topPos + imageHeight, 0xFF15171B);
        // AE2 终端背景条（header / firstRow / row x3 / lastRow / bottom，来源 base_terminal.json）
        graphics.blit(TEXTURE_TERMINAL, leftPos, topPos, imageWidth, 17,
                0, 0, imageWidth, 17, 256, 256);
        graphics.blit(TEXTURE_TERMINAL, leftPos, topPos + 17, imageWidth, 18,
                0, 17, imageWidth, 18, 256, 256);
        graphics.blit(TEXTURE_TERMINAL, leftPos, topPos + 35, imageWidth, 18,
                0, 35, imageWidth, 18, 256, 256);
        graphics.blit(TEXTURE_TERMINAL, leftPos, topPos + 53, imageWidth, 18,
                0, 35, imageWidth, 18, 256, 256);
        graphics.blit(TEXTURE_TERMINAL, leftPos, topPos + 71, imageWidth, 18,
                0, 35, imageWidth, 18, 256, 256);
        graphics.blit(TEXTURE_TERMINAL, leftPos, topPos + 89, imageWidth, 18,
                0, 53, imageWidth, 18, 256, 256);
        graphics.blit(TEXTURE_TERMINAL, leftPos, topPos + 107, imageWidth, 97,
                0, 71, imageWidth, 97, 256, 256);

        // 顶部物品格滚动条
        final int maxScroll = Math.max(0, currentSnapshots().size() - GRID_COLS * GRID_ROWS);
        if (maxScroll > 0) {
            final int trackH = 127;
            final int thumbH = Math.max(24, trackH * (GRID_COLS * GRID_ROWS) / currentSnapshots().size());
            final int thumbY = topPos + 18 + (trackH - thumbH) * gridScroll / maxScroll;
            graphics.fill(leftPos + 175, thumbY, leftPos + 193, thumbY + thumbH, 0xFF4A5562);
        }
    }

    private int renderLogTick;

    @Override
    public void render(final GuiGraphics graphics, final int mouseX, final int mouseY,
                       final float partialTick) {
        // 先画标准暗色底（JEI 会检查这层，否则警告 GUI 背后不发暗）。
        this.renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        refreshFromCache();
        if ((++renderLogTick & 0xF) == 0) {
            com.aeflowmonitor.AeFlowMonitorMod.LOGGER.debug(
                    "RateStateTerminalScreen.render list={} selected={} chartOpen={}",
                    currentSnapshots().size(), selectedIndex, chartOpen);
        }
        renderEntries(graphics, mouseX, mouseY);
        // 侧边柱状图按钮：悬停时显示名称。
        if (modeBarButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("竖向柱状图"), mouseX, mouseY);
        } else if (maxLessButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("减少显示条目数"), mouseX, mouseY);
        } else if (maxMoreButton.isHoveredOrFocused()) {
            graphics.renderTooltip(font, Component.literal("增加显示条目数"), mouseX, mouseY);
        }
    }

    /** 常态主界面：顶部物品格 + 玩家背包；柱状图弹窗打开时额外绘制在最上层。 */
    private void renderEntries(final GuiGraphics graphics, final int mouseX, final int mouseY) {
        final List<KeyRateSnapshot> list = currentSnapshots();
        renderSlotGrid(graphics, mouseX, mouseY, list);
        renderGridPage(graphics, list);
        if (chartOpen) {
            renderChartPopup(graphics, mouseX, mouseY, list);
        }
    }

    /** 常态信息行：左侧“选中条目”，右侧“背包”标签。 */
    private void renderGridPage(final GuiGraphics graphics, final List<KeyRateSnapshot> list) {
        graphics.drawString(font, Component.literal("背包"),
                leftPos + 160, topPos + 110, 0xFF9FA8B3);
        if (selectedIndex >= 0 && selectedIndex < list.size()) {
            final KeyRateSnapshot s = list.get(selectedIndex);
            final String line = "选中 " + s.getKey().getDisplayName();
            final String text = font.width(Component.literal(line)) > 84
                    ? font.plainSubstrByWidth(line, 78) + "…" : line;
            graphics.drawString(font, Component.literal(text),
                    leftPos + 60, topPos + 110, 0xFFE6B54A);
        }
    }

    /** 竖向柱状图弹窗：覆盖在终端中部，X 或点击弹窗外关闭。 */
    private void renderChartPopup(final GuiGraphics graphics, final int mouseX, final int mouseY,
                                  final List<KeyRateSnapshot> list) {
        final int px = popupX();
        final int py = popupY();
        // 弹窗边框 + 底色
        graphics.fill(px, py, px + POPUP_W, py + POPUP_H, 0xFF1A1D22);
        graphics.fill(px + 1, py + 1, px + POPUP_W - 1, py + POPUP_H - 1, 0xFF2E3238);
        // 标题栏
        graphics.fill(px + 1, py + 1, px + POPUP_W - 1, py + POPUP_TITLE_H, 0xFF23272C);
        graphics.drawString(font, Component.literal("竖向柱状图 · 当前吞吐(/s)"),
                px + 6, py + 4, 0xFFE2E6EA);
        // 关闭按钮 X（右上角）
        graphics.fill(px + POPUP_W - 16, py + 2, px + POPUP_W - 4, py + 14, 0xFF39434B);
        graphics.drawString(font, Component.literal("X"),
                px + POPUP_W - 13, py + 4, 0xFFE2E6EA);

        int shown = Math.min(list.size(), POPUP_COLS);
        long maxAbs = 1L;
        for (int i = 0; i < shown; i++) {
            maxAbs = Math.max(maxAbs, Math.abs(list.get(i).getAveragePerSecond()));
        }

        // 选中条目信息行
        if (selectedIndex >= 0 && selectedIndex < list.size()) {
            final KeyRateSnapshot s = list.get(selectedIndex);
            final String sel = "选中 " + s.getKey().getDisplayName() + "  当前 "
                    + s.getAveragePerSecond() + "/s  峰值 " + s.getPeakPerSecond() + "/s";
            graphics.drawString(font, Component.literal(font.plainSubstrByWidth(sel, 150)),
                    px + 6, py + POPUP_TITLE_H + 3, 0xFFE6B54A);
        }

        if (shown == 0) {
            graphics.drawString(font, Component.literal("暂无流动数据，等待 ME 网络事件。"),
                    px + 24, py + 70, 0xFF707070);
            return;
        }

        final int baseline = py + POPUP_BOTTOM;
        graphics.fill(px + 8, baseline, px + POPUP_W - 8, baseline + 1, 0xFF5A6B7C);
        int hovered = -1;
        for (int i = 0; i < shown; i++) {
            final KeyRateSnapshot s = list.get(i);
            final long avg = s.getAveragePerSecond();
            final int x = px + POPUP_X0 + i * POPUP_COL_STEP;
            final long hL = avg == 0 ? 0L : Math.max(2L, POPUP_MAX_H * Math.abs(avg) / maxAbs);
            final int h = (int) hL;
            final int top = baseline - h;
            final boolean hover = mouseX >= x && mouseX < x + POPUP_COL_W
                    && mouseY >= top - 2 && mouseY < baseline + 1;
            if (hover) {
                hovered = i;
            }
            final boolean selected = i == selectedIndex;
            graphics.fill(x + 1, top, x + POPUP_COL_W - 1, baseline, 0xFF3FA24F);
            if (selected || hover) {
                final int border = selected ? 0xFFE6B54A : 0xFFC6C6C6;
                graphics.fill(x, top, x + POPUP_COL_W, top + 1, border);
                graphics.fill(x, baseline - 1, x + POPUP_COL_W, baseline, border);
                graphics.fill(x, top, x + 1, baseline, border);
                graphics.fill(x + POPUP_COL_W - 1, top, x + POPUP_COL_W, baseline, border);
            }
            if (selected && h >= 12) {
                graphics.drawString(font, Component.literal(Long.toString(avg)),
                        x + 1, top - 9, 0xFFE6B54A);
            }
        }
        if (hovered >= 0 && hovered < list.size()) {
            final KeyRateSnapshot s = list.get(hovered);
            graphics.renderTooltip(font,
                    Component.literal(s.getKey().getDisplayName() + "  当前 "
                            + s.getAveragePerSecond() + "/s  峰值 " + s.getPeakPerSecond() + "/s"),
                    mouseX, mouseY);
        }
    }

    /** 9x5 物品格渲染：只有有条目的格子才高亮、显示图标与悬浮文本；空格完全无提示。 */
    private void renderSlotGrid(final GuiGraphics graphics, final int mouseX, final int mouseY,
                                final List<KeyRateSnapshot> list) {
        final int maxScroll = Math.max(0, list.size() - GRID_COLS * GRID_ROWS);
        gridScroll = Math.max(0, Math.min(maxScroll, gridScroll));
        int hovered = -1;
        final boolean grey = !networkConnected;
        for (int vis = 0; vis < GRID_COLS * GRID_ROWS; vis++) {
            final int index = gridScroll + vis;
            final int col = vis % GRID_COLS;
            final int row = vis / GRID_COLS;
            final int x = leftPos + GRID_X + col * GRID_SLOT_SIZE;
            final int y = topPos + GRID_Y + row * GRID_SLOT_SIZE;
            final boolean hasItem = index < list.size();
            final boolean selected = hasItem && index == selectedIndex;
            final boolean isHover = hasItem && mouseX >= x && mouseX < x + GRID_SLOT_SIZE
                    && mouseY >= y && mouseY < y + GRID_SLOT_SIZE;
            if (isHover) {
                hovered = index;
            }
            if (grey) {
                // 无网络：灰色格子遮罩盖住贴图，不显示图标也不响应高亮。
                graphics.fill(x, y, x + GRID_SLOT_SIZE, y + GRID_SLOT_SIZE, 0xFF2B2F34);
                graphics.fill(x + 1, y + 1, x + GRID_SLOT_SIZE - 1, y + GRID_SLOT_SIZE - 1, 0xFF17191D);
                continue;
            }
            // 有网络：格子区域直接透出 terminal.png 原色；只有有条目的格子才描边。
            if (selected || isHover) {
                final int border = selected ? 0xFFE6B54A : 0xFFC6C6C6;
                graphics.fill(x, y, x + GRID_SLOT_SIZE, y + 1, border);
                graphics.fill(x, y + GRID_SLOT_SIZE - 1, x + GRID_SLOT_SIZE, y + GRID_SLOT_SIZE, border);
                graphics.fill(x, y, x + 1, y + GRID_SLOT_SIZE, border);
                graphics.fill(x + GRID_SLOT_SIZE - 1, y, x + GRID_SLOT_SIZE, y + GRID_SLOT_SIZE, border);
            }
            if (hasItem) {
                graphics.renderItem(iconOf(list.get(index).getKey()), x + 1, y + 1);
            }
        }
        if (hovered >= 0 && hovered < list.size()) {
            final KeyRateSnapshot s = list.get(hovered);
            graphics.renderTooltip(font,
                    Component.literal(s.getKey().getDisplayName() + "  "
                            + s.getAveragePerSecond() + "/s  峰值 "
                            + s.getPeakPerSecond() + "/s"),
                    mouseX, mouseY);
        }
    }

    private ItemStack iconOf(final LogicalAeKey key) {
        if (key == null || key.getType() == LogicalAeKey.KeyType.FLUID) {
            return new ItemStack(Items.BUCKET);
        }
        final ResourceLocation id = ResourceLocation.tryParse(key.getRegistryName());
        if (id == null) {
            return new ItemStack(Items.BARRIER);
        }
        final var item = BuiltInRegistries.ITEM.get(id);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return new ItemStack(Items.BARRIER);
        }
        return new ItemStack(item);
    }

    @Override
    protected void renderLabels(final GuiGraphics graphics, final int mouseX, final int mouseY) {
        graphics.drawString(font, Component.literal("流速终端"), 8, 6, 0xFFE0E0E0);
        // 显示条数文本放在 +/- 按钮右侧（按钮位于 leftPos+8 / leftPos+22, topPos+108）。
        graphics.drawString(font, Component.literal(Integer.toString(maxDisplayEntries)),
                38, 110, 0xFFE0E0E0);
    }
}
