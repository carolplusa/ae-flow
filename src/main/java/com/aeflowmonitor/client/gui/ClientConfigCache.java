package com.aeflowmonitor.client.gui;

import com.aeflowmonitor.config.FlowMonitorConfig;
import com.aeflowmonitor.config.RateEmitterConfig;
import com.aeflowmonitor.net.packet.FlowConfigSyncPacket;
import com.aeflowmonitor.net.packet.ComponentSourceSyncPacket;
import com.aeflowmonitor.part.RateStateTerminalPart;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端 GUI 配置缓存。
 *
 * 背景：客户端无法可靠地从世界解析 ME-Part 宿主（extraData 可能为空），
 * 因此服务端在菜单打开/每秒广播时主动推送一份配置快照（FlowConfigSyncPacket）。
 * 界面按钮直接改缓存并回发配置包，服务端通过「打开中的菜单宿主」兜底应用，
 * 不再依赖客户端必须解析出 Part。
 *
 * 每个组件类型独立缓存；同一定位优先，缺省回退到最近一次推送（单屏场景足够）。
 */
public final class ClientConfigCache {

    /** 定位键：电缆方块位置 + Part 方向。 */
    public record PosSideKey(BlockPos pos, Direction side) {
    }

    /** RateStateTerminal 显示配置的不可变快照。 */
    public static final class TerminalState {
        private final FlowMonitorConfig config;
        private final RateStateTerminalPart.DisplayMode mode;
        private final String searchText;
        private final int maxDisplayEntries;
        private final boolean networkConnected;

        TerminalState(final FlowMonitorConfig config,
                      final RateStateTerminalPart.DisplayMode mode,
                      final String searchText, final int maxDisplayEntries,
                      final boolean networkConnected) {
            this.config = config;
            this.mode = mode == null ? RateStateTerminalPart.DisplayMode.TEXT_LIST : mode;
            this.searchText = searchText == null ? "" : searchText;
            this.maxDisplayEntries = Math.max(1, Math.min(200, maxDisplayEntries));
            this.networkConnected = networkConnected;
        }

        public FlowMonitorConfig getConfig() {
            return config;
        }

        public RateStateTerminalPart.DisplayMode getMode() {
            return mode;
        }

        public String getSearchText() {
            return searchText;
        }

        public int getMaxDisplayEntries() {
            return maxDisplayEntries;
        }

        public boolean isNetworkConnected() {
            return networkConnected;
        }
    }

    /** RateEmitter 配置 + 运行时状态快照。 */
    public static final class EmitterState {
        private final RateEmitterConfig config;
        private final boolean networkConnected;
        private final long currentRatePerSecond;
        private final int redstoneOutput;

        EmitterState(final RateEmitterConfig config, final boolean networkConnected,
                     final long currentRatePerSecond, final int redstoneOutput) {
            this.config = config == null ? new RateEmitterConfig() : config;
            this.networkConnected = networkConnected;
            this.currentRatePerSecond = Math.max(0L, currentRatePerSecond);
            this.redstoneOutput = redstoneOutput > 0 ? 15 : 0;
        }

        public RateEmitterConfig getConfig() {
            return config;
        }

        public boolean isNetworkConnected() {
            return networkConnected;
        }

        public long getCurrentRatePerSecond() {
            return currentRatePerSecond;
        }

        public int getRedstoneOutput() {
            return redstoneOutput;
        }
    }

    private static final Map<PosSideKey, FlowMonitorConfig> MONITOR_CONFIGS = new HashMap<>();
    private static final Map<PosSideKey, TerminalState> TERMINAL_STATES = new HashMap<>();
    private static final Map<PosSideKey, EmitterState> EMITTER_STATES = new HashMap<>();
    private static final Map<PosSideKey, List<ComponentSourceSyncPacket.ComponentSourceEntry>>
            COMPONENT_SOURCES = new HashMap<>();

    private static List<ComponentSourceSyncPacket.ComponentSourceEntry> latestComponentSources =
            List.of();

    public static void updateComponentSources(final ComponentSourceSyncPacket msg) {
        if (msg == null) {
            return;
        }
        final List<ComponentSourceSyncPacket.ComponentSourceEntry> entries =
                new java.util.ArrayList<>(msg.getEntries());
        COMPONENT_SOURCES.put(new PosSideKey(msg.getPos(), msg.getSide()), entries);
        latestComponentSources = entries;
        version++;
    }

    public static List<ComponentSourceSyncPacket.ComponentSourceEntry> componentSources(
            final BlockPos pos, final Direction side) {
        final var exact = COMPONENT_SOURCES.get(new PosSideKey(pos, side));
        return exact != null ? exact : latestComponentSources;
    }

    private static FlowMonitorConfig latestMonitorConfig;
    private static TerminalState latestTerminalState;
    private static EmitterState latestEmitterState;

    /** 每次服务端推送自增，Screen 用版本号避免覆盖正在编辑的文本。 */
    private static int version;

    private ClientConfigCache() {
    }

    /** 服务端配置包到达时的统一入口。 */
    public static void update(final FlowConfigSyncPacket msg) {
        if (msg == null) {
            return;
        }
        final PosSideKey key = new PosSideKey(msg.getPos(), msg.getSide());
        switch (msg.getKind()) {
            case ITEM_FLOW_MONITOR -> {
                final FlowMonitorConfig cfg = msg.getMonitorConfig();
                if (cfg == null) {
                    return;
                }
                MONITOR_CONFIGS.put(key, cfg);
                latestMonitorConfig = cfg;
            }
            case RATE_STATE_TERMINAL -> {
                final FlowMonitorConfig cfg = msg.getMonitorConfig();
                if (cfg == null) {
                    return;
                }
                final RateStateTerminalPart.DisplayMode[] modes =
                        RateStateTerminalPart.DisplayMode.values();
                final int ordinal = msg.getDisplayModeOrdinal();
                final RateStateTerminalPart.DisplayMode mode = ordinal >= 0 && ordinal < modes.length
                        ? modes[ordinal] : RateStateTerminalPart.DisplayMode.TEXT_LIST;
                final TerminalState state = new TerminalState(cfg, mode,
                        msg.getSearchText(), msg.getMaxDisplayEntries(),
                        msg.isNetworkConnected());
                TERMINAL_STATES.put(key, state);
                latestTerminalState = state;
            }
            case RATE_EMITTER -> {
                final RateEmitterConfig cfg = msg.getEmitterConfig();
                if (cfg == null) {
                    return;
                }
                final EmitterState state = new EmitterState(cfg, msg.isNetworkConnected(),
                        msg.getCurrentRatePerSecond(), msg.getRedstoneOutput());
                EMITTER_STATES.put(key, state);
                latestEmitterState = state;
            }
            default -> {
                return;
            }
        }
        version++;
    }

    public static int version() {
        return version;
    }

    /** ItemFlowMonitor / RateStateTerminal 共用 FlowMonitorConfig。 */
    public static FlowMonitorConfig monitorConfig(final BlockPos pos, final Direction side) {
        final var exact = MONITOR_CONFIGS.get(new PosSideKey(pos, side));
        return exact != null ? exact
                : (latestMonitorConfig != null ? latestMonitorConfig : new FlowMonitorConfig());
    }

    public static TerminalState terminalState(final BlockPos pos, final Direction side) {
        final var exact = TERMINAL_STATES.get(new PosSideKey(pos, side));
        return exact != null ? exact
                : (latestTerminalState != null ? latestTerminalState
                : new TerminalState(new FlowMonitorConfig(),
                RateStateTerminalPart.DisplayMode.TEXT_LIST, "", 50,
                false));
    }

    public static EmitterState emitterState(final BlockPos pos, final Direction side) {
        final var exact = EMITTER_STATES.get(new PosSideKey(pos, side));
        return exact != null ? exact
                : (latestEmitterState != null ? latestEmitterState
                : new EmitterState(new RateEmitterConfig(), false, 0L, 0));
    }
}
