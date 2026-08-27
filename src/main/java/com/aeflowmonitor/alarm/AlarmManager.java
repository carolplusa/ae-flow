package com.aeflowmonitor.alarm;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.data.SourceSnapshot;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;

/**
 * ItemFlowMonitor 使用的报警管理器。RateEmitter 不走这里。
 *
 * 业务规则（全部实现于本类）：
 * - 三路独立阈值：inflow-rate / consume-rate / net-rate，每路同时有 upper 与 lower；
 * - 触发条件：速率必须“连续超过阈值”达到 REQUIRED_CONTINUOUS_TICKS，过滤短脉冲尖峰；
 * - 报警冷却固定 10 秒（200 tick），冷却窗口内抑制重复报警；
 * - 输出：chat-message 与服务端 log 使用完全相同的文本；
 * - chat 接收者：只包括拥有 ME 网络访问权限的玩家。
 *   //@VERSION_CONFIRMED: 已核对 AE2-15.0.14 jar，公开 API 中不存在安全站/权限服务
 *   （appeng.api.networking.security 包内仅有 IActionSource / IActionHost）。
 *   因此“只发给拥有网络权限的玩家”在此版本只能近似为服务端在线玩家；
 *   若后续 AE2 版本恢复安全站 API，再接入真正的权限过滤。
 */
public final class AlarmManager {

    /** 连续越限的最短 tick 时长（骨架值 40 tick = 2s；正式值建议配置化）。 */
    public static final long REQUIRED_CONTINUOUS_TICKS = 40L;

    /** 冷却 10 秒 = 200 tick。 */
    public static final long COOLDOWN_TICKS = 200L;

    private final Map<LogicalAeKey, AlarmState> states = AlarmState.createEmptyMap();
    private final ThresholdConfig config = new ThresholdConfig();

    public ThresholdConfig getConfig() {
        return config;
    }

    /**
     * 每 tick 评估一个活跃 key 的报警。snapshot 由调用方提供（含三路每秒速率与 top-N 来源）。
     * 任一 enabled 阈值连续越限满足时限后触发一次报警；同 key 在冷却期内不再重复触发。
     */
    public void evaluate(final LogicalAeKey key, final KeyRateSnapshot snapshot, final long currentTick,
                         final List<Object> authorizedPlayers) {
        if (key == null || snapshot == null) {
            return;
        }
        final AlarmState state = states.computeIfAbsent(key, k -> new AlarmState());

        evaluateMetric(state, key, snapshot, currentTick,
                ThresholdConfig.Metric.INFLOW_RATE, snapshot.getInflowPerSecond(), authorizedPlayers);
        evaluateMetric(state, key, snapshot, currentTick,
                ThresholdConfig.Metric.CONSUME_RATE, snapshot.getConsumePerSecond(), authorizedPlayers);
        evaluateMetric(state, key, snapshot, currentTick,
                ThresholdConfig.Metric.NET_RATE, snapshot.getNetPerSecond(), authorizedPlayers);
    }

    /** 评估单路指标：记录持续越限或清除；满足连续时限且不在冷却时触发。 */
    private void evaluateMetric(final AlarmState state, final LogicalAeKey key,
                                final KeyRateSnapshot snapshot, final long currentTick,
                                final ThresholdConfig.Metric metric, final long rate,
                                final List<Object> authorizedPlayers) {
        final ThresholdConfig.Triple cfg = config.get(metric);
        if (cfg == null || !cfg.isEnabled()) {
            state.clear(metric + ":upper");
            state.clear(metric + ":lower");
            return;
        }

        final boolean overUpper = rate > cfg.getUpper();
        final boolean underLower = rate < cfg.getLower();
        if (overUpper) {
            state.noteOver(metric + ":upper", currentTick);
        } else {
            state.clear(metric + ":upper");
        }
        if (underLower) {
            state.noteOver(metric + ":lower", currentTick);
        } else {
            state.clear(metric + ":lower");
        }

        if (overUpper && state.hasExceededFor(metric + ":upper", currentTick, REQUIRED_CONTINUOUS_TICKS)) {
            fire(state, key, snapshot, currentTick, metric, rate, cfg.getUpper(), "OVER_UPPER", authorizedPlayers);
        }
        if (underLower && state.hasExceededFor(metric + ":lower", currentTick, REQUIRED_CONTINUOUS_TICKS)) {
            fire(state, key, snapshot, currentTick, metric, rate, cfg.getLower(), "UNDER_LOWER", authorizedPlayers);
        }
    }

    /** 触发一次报警：日志 + chat，文本完全一致；随后进入 10 秒冷却。 */
    private void fire(final AlarmState state, final LogicalAeKey key, final KeyRateSnapshot snapshot,
                      final long currentTick, final ThresholdConfig.Metric metric,
                      final long rate, final long thresholdValue, final String direction,
                      final List<Object> authorizedPlayers) {
        if (state.isInCooldown(currentTick)) {
            return;
        }
        final String message = buildMessage(key, snapshot, metric, rate, thresholdValue, direction);
        state.markFired(currentTick);

        // 日志与 chat 完全一致：服务端日志始终输出；chat 只发给授权玩家。
        AeFlowMonitorMod.LOGGER.info(message);
        if (authorizedPlayers != null) {
            for (final Object p : authorizedPlayers) {
                if (p instanceof ServerPlayer sp && sp.connection != null) {
                    sp.sendSystemMessage(Component.literal(message));
                }
            }
        }
    }

    /** 报警消息字段：物品/流体名、平均速率、tick 峰值、阈值、越限方向、top-2 来源坐标。 */
    private static String buildMessage(final LogicalAeKey key, final KeyRateSnapshot snapshot,
                                       final ThresholdConfig.Metric metric,
                                       final long rate, final long thresholdValue,
                                       final String direction) {
        final String metricName = switch (metric) {
            case INFLOW_RATE -> "流入速率";
            case CONSUME_RATE -> "消耗速率";
            case NET_RATE -> "净速率";
        };
        final String directionName = "OVER_UPPER".equals(direction) ? "超过上限" : "低于下限";
        final StringBuilder sb = new StringBuilder();
        sb.append("[AE-Flow-Monitor] ").append(key.getDisplayName())
                .append(" ").append(metricName).append(" ")
                .append(rate).append("/s")
                .append(" ").append(directionName).append(" 阈值=").append(thresholdValue).append("/s")
                .append(" 平均=").append(snapshot.getAveragePerSecond()).append("/s")
                .append(" tick峰值=").append(snapshot.getPeakPerTick()).append("/t");

        final List<SourceSnapshot> sources = snapshot.getSources();
        final int count = Math.min(2, sources.size());
        if (count > 0) {
            sb.append(" Top来源=");
            for (int i = 0; i < count; i++) {
                final SourceSnapshot src = sources.get(i);
                sb.append(src.getSourceName()).append("@").append(src.getBlockPos());
                if (i + 1 < count) {
                    sb.append(",");
                }
            }
        }
        return sb.toString();
    }

    /** 玩家手动复位：丢弃全部报警状态（保留阈值配置）。 */
    public void resetAll() {
        states.values().forEach(AlarmState::discard);
        states.clear();
    }
}