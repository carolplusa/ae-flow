package com.aeflowmonitor.alarm;

import com.aeflowmonitor.data.LogicalAeKey;

import java.util.HashMap;
import java.util.Map;

/**
 * 单个 key 的报警状态机：持续时限要求 + 10 秒冷却。
 *
 * - 每个指标（inflow/consume/net）与方向（upper/lower）各自独立累计“已超过阈值
 *   的起始 tick”，互不干扰；
 * - 冷却期以“最后触发 tick”为准，冷却 10 秒内抑制重复报警；
 * - markFired 后清空所有持续计时，下一次报警必须重新满足持续时限，避免冷却结束
 *   瞬间再次刷屏。
 */
public final class AlarmState {

    /** 冷却固定 10 秒 = 200 tick（与 RateEmitter 同步）。 */
    public static final long COOLDOWN_TICKS = 200L;

    private final Map<String, Long> overSinceTick = new HashMap<>();
    private long lastFiredTick = Long.MIN_VALUE;

    /**
     * 是否处于冷却窗口内。
     * 注意 Long.MIN_VALUE 溢出陷阱：从未触发时不能做减法，否则
     * currentTick - Long.MIN_VALUE 会发生溢出并恒小于 200，导致“永远在冷却”。
     */
    public boolean isInCooldown(final long currentTick) {
        if (lastFiredTick == Long.MIN_VALUE) {
            return false;
        }
        return currentTick - lastFiredTick < COOLDOWN_TICKS;
    }

    public void markFired(final long currentTick) {
        lastFiredTick = currentTick;
        overSinceTick.clear();
    }

    /** 记录某一路指标开始持续越限的 tick；首次越限才记录。 */
    public void noteOver(final String metric, final long currentTick) {
        overSinceTick.putIfAbsent(metric, currentTick);
    }

    /** 该指标已经连续越限达到 requiredTicks 以上。 */
    public boolean hasExceededFor(final String metric, final long currentTick, final long requiredTicks) {
        final Long since = overSinceTick.get(metric);
        return since != null && currentTick - since >= requiredTicks;
    }

    public void clear(final String metric) {
        overSinceTick.remove(metric);
    }

    /** 丢弃该 key 的全部报警状态（网格合并/断开/重置时调用）。 */
    public void discard() {
        overSinceTick.clear();
        lastFiredTick = Long.MIN_VALUE;
    }

    /** 每个 active key 一个状态实例；网格合并/销毁时全部丢弃。 */
    public static Map<LogicalAeKey, AlarmState> createEmptyMap() {
        return new HashMap<>();
    }
}