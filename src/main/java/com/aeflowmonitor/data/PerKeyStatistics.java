package com.aeflowmonitor.data;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 单个逻辑 AEKey 的全部统计数据。
 *
 * 内存双保护：
 * 1. 每个事件 tick 对应一个 TimedTickSample，最多保留 maxSamples（业务硬性 125）；
 * 2. 窗口外的样本由服务在 tick 结算时自动修剪。
 *
 * 样本落地方式（原 MANUAL_FILL 已落实）：
 * - 服务端在事件入口传入真实 world tick；
 * - 同一 tick 的多次 insert/extract 累加到同一个样本；
 * - 不再依赖“下个 tick 正好滚动”的对齐，避免第一个事件 tick=0
 *   导致的样本永远无法入列的问题。
 *
 * 空闲释放规则由 FlowStatisticsService 执行，BE 配置不受影响。
 */
public final class PerKeyStatistics {

    private final LogicalAeKey key;
    private final int maxSamples;
    /** tick -> 该 tick 的速率样本；TreeMap 保证按时间排序并支持窗口修剪。 */
    private final TreeMap<Long, TimedTickSample> samplesByTick = new TreeMap<>();
    private final Map<Object, SourceStatistic> sources = new HashMap<>();

    /** 最后一次事件发生的 world tick；-1 表示从未有事件。 */
    private long lastEventTick = -1L;

    /** 是否已在时间片队列中，避免同一 tick 重复入队。 */
    private boolean queuedForTickSlice;

    public PerKeyStatistics(final LogicalAeKey key, final int maxSamples) {
        this.key = key;
        this.maxSamples = maxSamples;
    }

    public LogicalAeKey getKey() {
        return key;
    }

    /** 按 tick 升序的全部已入列样本（不含未结算概念；事件即入列）。 */
    public Collection<TimedTickSample> getSamples() {
        return samplesByTick.values();
    }

    public Map<Object, SourceStatistic> getSources() {
        return sources;
    }

    /** 窗口内最老样本的 tick；没有任何样本返回 -1。 */
    public long getOldestSampleTick() {
        return samplesByTick.isEmpty() ? -1L : samplesByTick.firstKey();
    }

    /** 窗口内插入总量。 */
    public long getTotalInsert() {
        long sum = 0L;
        for (final TimedTickSample s : samplesByTick.values()) {
            sum += s.getInsertSum();
        }
        return sum;
    }

    /** 窗口内提取总量。 */
    public long getTotalExtract() {
        long sum = 0L;
        for (final TimedTickSample s : samplesByTick.values()) {
            sum += s.getExtractSum();
        }
        return sum;
    }

    /** 窗口内总吞吐：|insert| + |extract|，用于速率与排序。 */
    public long getTotalThroughput() {
        long sum = 0L;
        for (final TimedTickSample s : samplesByTick.values()) {
            sum += s.totalDelta();
        }
        return sum;
    }

    /** 最近 windowTicks 个 tick 内的插入总量（只读，不修剪旧样本）。 */
    public long getTotalInsertSince(final long currentTick, final int windowTicks) {
        final long keepFrom = currentTick - windowTicks;
        return samplesByTick.tailMap(keepFrom + 1L).values().stream()
                .mapToLong(TimedTickSample::getInsertSum).sum();
    }

    /** 最近 windowTicks 个 tick 内的提取总量（只读，不修剪旧样本）。 */
    public long getTotalExtractSince(final long currentTick, final int windowTicks) {
        final long keepFrom = currentTick - windowTicks;
        return samplesByTick.tailMap(keepFrom + 1L).values().stream()
                .mapToLong(TimedTickSample::getExtractSum).sum();
    }

    /** 最近 windowTicks 个 tick 内的总吞吐（只读，不修剪旧样本）。 */
    public long getTotalThroughputSince(final long currentTick, final int windowTicks) {
        final long keepFrom = currentTick - windowTicks;
        return samplesByTick.tailMap(keepFrom + 1L).values().stream()
                .mapToLong(TimedTickSample::totalDelta).sum();
    }

    public long getLastEventTick() {
        return lastEventTick;
    }

    public void setLastEventTick(final long lastEventTick) {
        this.lastEventTick = lastEventTick;
    }

    public boolean isQueuedForTickSlice() {
        return queuedForTickSlice;
    }

    public void setQueuedForTickSlice(final boolean queuedForTickSlice) {
        this.queuedForTickSlice = queuedForTickSlice;
    }

    /** 记录一次插入事件。amount 可能为负（AE2 语义），原样累加。 */
    public void addInsert(final long tick, final long amount, final Object sourceId) {
        final TimedTickSample sample =
                samplesByTick.computeIfAbsent(tick, TimedTickSample::new);
        sample.addInsert(amount);
        sources.computeIfAbsent(sourceId, SourceStatistic::new).addInsert(amount);
        lastEventTick = tick;
        trimToMaxSamples();
    }

    /** 记录一次提取事件。 */
    public void addExtract(final long tick, final long amount, final Object sourceId) {
        final TimedTickSample sample =
                samplesByTick.computeIfAbsent(tick, TimedTickSample::new);
        sample.addExtract(amount);
        sources.computeIfAbsent(sourceId, SourceStatistic::new).addExtract(amount);
        lastEventTick = tick;
        trimToMaxSamples();
    }

    /**
     * 兼容保留：样本现在按事件 tick 直接落库，不再需要“tick 滚动”。
     * 调用方（服务）已不再依赖此方法；保留空实现避免外部误用。
     */
    public void rollCurrentTick(final long nextTick) {
        // no-op：事件样本已在 addInsert / addExtract 时按真实 tick 入列。
    }

    /** 强制 125 上限：超限时丢弃最旧的样本。 */
    private void trimToMaxSamples() {
        while (samplesByTick.size() > maxSamples) {
            samplesByTick.pollFirstEntry();
        }
    }

    /** 修剪窗口外样本（按 tick 数而不是真实时间）。 */
    public void pruneExpired(final long currentTick, final int windowTicks) {
        final long keepFrom = currentTick - windowTicks;
        samplesByTick.headMap(keepFrom + 1L).clear();
    }

    /** 丢弃全部时间序列，但保留配置（配置不属于本类）。 */
    public void discardSamples() {
        samplesByTick.clear();
        sources.clear();
        lastEventTick = -1L;
        queuedForTickSlice = false;
    }
}