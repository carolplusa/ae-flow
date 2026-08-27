package com.aeflowmonitor.service;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.config.ModConfig;
import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.data.PerKeyStatistics;
import com.aeflowmonitor.data.SourceSnapshot;
import com.aeflowmonitor.data.TimedTickSample;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridService;
import appeng.api.networking.IGridServiceProvider;
import appeng.api.networking.IGridStorage;
import net.minecraft.world.level.Level;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 每个 ME-Grid 一个的流程统计服务。
 *
 * 核心业务规则实现位置：
 * - 125 样本上限 + 窗口修剪：PerKeyStatistics；
 * - 窗口最小 1s，默认 1s：ModConfig + 本类窗口 tick 折算；
 * - 峰值速率 = 窗口内最大的单 tick 和；
 * - 滑动平均 = 窗口内总量 / 固定窗口 tick 数；
 * - 时间片：每 tick 最多处理 8 个活跃 key；
 * - 30 秒空闲释放样本；
 * - Grid merge / world reload 丢弃样本并重启统计。
 */
public final class FlowStatisticsService implements IGridService, IGridServiceProvider {

    /** 关联的 ME-Grid，由 AE2 GridServices 按网格实例化。 */
    private final IGrid grid;

    /** 最近一次服务端 Level 回调，用于在事件入口解析真实 world tick。 */
    private Level currentLevel;

    /** 已成功入账的 insert/extract 事件总数（仅用于低频验证日志）。 */
    private long eventCounter;

    private final Map<LogicalAeKey, PerKeyStatistics> statistics = new HashMap<>();

    /** 待时间片处理的 key 队列，让更新分散到多个 tick。 */
    private final Deque<LogicalAeKey> tickSliceQueue = new ArrayDeque<>();

    private long lastTick = -1L;

    public FlowStatisticsService(final IGrid grid) {
        this.grid = grid;
    }

    public IGrid getGrid() {
        return grid;
    }

    // ===== AE2 GridServiceProvider 生命周期 =====

    @Override
    public void onServerStartTick() {
        lastTick = -1L;
    }

    @Override
    public void onLevelStartTick(final Level level) {
        currentLevel = level;
    }

    @Override
    public void onLevelEndTick(final Level level) {
        // 每个服务端世界结束时结算一次；同一 gameTime 的重复调用会被 tick 去重。
        tick(level.getGameTime());
    }

    @Override
    public void onServerEndTick() {
    }

    @Override
    public void removeNode(final IGridNode node) {
    }

    @Override
    public void addNode(final IGridNode node) {
    }

    @Override
    public void addNode(final IGridNode node, final net.minecraft.nbt.CompoundTag tag) {
    }

    @Override
    public void saveNodeData(final IGridNode node, final net.minecraft.nbt.CompoundTag tag) {
    }

    // Grid 合并/分裂时 AE2 会调用这些回调；时间序列不跨网格保存，直接重启统计。
    @Override
    public void onSplit(final IGridStorage storage) {
        restartAfterGridLifecycle();
    }

    @Override
    public void onJoin(final IGridStorage storage) {
        restartAfterGridLifecycle();
    }

    @Override
    public void populateGridStorage(final IGridStorage storage) {
        // 时间序列样本永不写入 IGridStorage；留空是故意的。
    }

    public Map<LogicalAeKey, PerKeyStatistics> getStatisticsView() {
        return statistics;
    }

    public void recordInsert(final LogicalAeKey key, final long amount, final Object sourceId) {
        if (!ModConfig.isStatisticsEnabled()) {
            return;
        }
        final PerKeyStatistics perKey = ensureKey(key);
        perKey.addInsert(resolveEventTick(), amount, sourceId);
        enqueueIfNeeded(perKey);
        afterRecord();
    }

    public void recordExtract(final LogicalAeKey key, final long amount, final Object sourceId) {
        if (!ModConfig.isStatisticsEnabled()) {
            return;
        }
        final PerKeyStatistics perKey = ensureKey(key);
        perKey.addExtract(resolveEventTick(), amount, sourceId);
        enqueueIfNeeded(perKey);
        afterRecord();
    }

    /** 低频验证日志：首个事件与每 500 个事件输出一次汇总。 */
    private void afterRecord() {
        eventCounter++;
        if (eventCounter == 1L || eventCounter % 500L == 0L) {
            AeFlowMonitorMod.LOGGER.info("AE-Flow: {} flow events recorded, active keys={}",
                    eventCounter, statistics.size());
        }
    }
    /** 事件入口使用服务端真实 world tick；Level 回调或网格 pivot 都可用于取时。 */
    private long resolveEventTick() {
        if (currentLevel != null) {
            return currentLevel.getGameTime();
        }
        final IGridNode pivot = grid.getPivot();
        if (pivot != null && pivot.getLevel() != null) {
            return pivot.getLevel().getGameTime();
        }
        return 0L;

    }

    public void tick(final long currentGameTime) {
        if (!ModConfig.isStatisticsEnabled()) {
            return;
        }
        if (lastTick < 0L) {
            lastTick = currentGameTime;
            return;
        }
        if (currentGameTime == lastTick) {
            // 世界维度可能有多个 Level 在同一 gameTime 结算，去重避免重复时间片。
            return;
        }

        // 每 10 秒做一次全量空闲扫描：连续 30 秒无事件即释放样本。
        if (currentGameTime % 200L == 0L) {
            releaseIdleKeys(currentGameTime, ModConfig.getIdleReleaseSeconds() * 20L);
        }

        // 时间片：一次从队头取最多 tickSliceBudget 个（配置默认 20），处理后放回队尾，
        // 使活跃 key 的更新在多个 tick 之间轮转。
        final ArrayDeque<LogicalAeKey> pending = new ArrayDeque<>();
        final int budget = ModConfig.getTickSliceBudget();
        for (int i = 0; i < budget && !tickSliceQueue.isEmpty(); i++) {
            pending.addLast(tickSliceQueue.poll());
        }
        for (final LogicalAeKey key : pending) {
            final PerKeyStatistics perKey = statistics.get(key);
            if (perKey != null) {
                processOneKey(perKey, currentGameTime);
            }
            // 仍存活则放回队尾等下一轮时间片；空闲释放后不再回队。
            if (statistics.containsKey(key)) {
                perKey.setQueuedForTickSlice(true);
                tickSliceQueue.addLast(key);
            }
        }
        lastTick = currentGameTime;
    }

    /** 释放空闲超过 30 秒的 key（所有样本），保留方块侧配置。 */
    public void releaseIdleKeys(final long currentGameTime, final long idleTicks) {
        final List<LogicalAeKey> expired = new ArrayList<>();
        for (final Map.Entry<LogicalAeKey, PerKeyStatistics> entry : statistics.entrySet()) {
            final long lastEvent = entry.getValue().getLastEventTick();
            if (lastEvent >= 0L && currentGameTime - lastEvent > idleTicks) {
                expired.add(entry.getKey());
            }
        }
        for (final LogicalAeKey key : expired) {
            statistics.remove(key);
        }
    }

    /** 合并 / Grid 销毁 / 世界重载时调用：丢样本、清队列，从当前 tick 重算。 */
    public void restartAfterGridLifecycle() {
        statistics.clear();
        tickSliceQueue.clear();
        lastTick = -1L;
    }

    public void discardSamplesOnly() {
        for (final PerKeyStatistics perKey : statistics.values()) {
            perKey.discardSamples();
        }
    }

    private PerKeyStatistics ensureKey(final LogicalAeKey key) {
        return statistics.computeIfAbsent(key,
                k -> new PerKeyStatistics(k, ModConfig.getMaxSamplesPerKey()));
    }

    private void enqueueIfNeeded(final PerKeyStatistics perKey) {
        if (!perKey.isQueuedForTickSlice()) {
            perKey.setQueuedForTickSlice(true);
            tickSliceQueue.addLast(perKey.getKey());
        }
    }

    private void processOneKey(final PerKeyStatistics perKey, final long currentGameTime) {
        perKey.setQueuedForTickSlice(false);

        // 窗口修剪：只保留当前时间窗口内的样本。
        final int windowTicks = ModConfig.getStatWindowSeconds() * 20;
        perKey.pruneExpired(currentGameTime, windowTicks);

        // 空闲 30 秒释放。
        if (perKey.getLastEventTick() >= 0L
                && currentGameTime - perKey.getLastEventTick() > ModConfig.getIdleReleaseSeconds() * 20L) {
            statistics.remove(perKey.getKey());
            return;
        }

        // 样本已在事件入口按真实 tick 入列，不再需要滚动结算。
    }

    /**
     * 平均/峰值都是整数（丢弃小数部分）；平均=窗口总量 / 固定窗口 tick 数。
     */

    /** 即时显示窗口（tick）：默认取统计窗口的 1/4（1s 时=5 tick≈0.25s），最多 20 tick。 */
    private static long displayWindowTicks() {
        final long sec = Math.max(1L, ModConfig.getStatWindowSeconds());
        return Math.min(20L, Math.max(1L, sec * 20L / 4L));
    }

    /**
     * 提供给 RateEmitter / GUI 使用的“所选指标每秒速率”。
     * 口径与 buildSnapshot 一致：近端小窗口内总量 ÷ 固定窗口 tick 数 × 20。
     */
    public long getMetricRatePerSecond(final LogicalAeKey key,
                                       final com.aeflowmonitor.config.RateEmitterConfig.Metric metric) {
        final PerKeyStatistics perKey = statistics.get(key);
        if (perKey == null) {
            return 0L;

        }
        // 滑动窗口平均：分子是窗口内总量，分母固定为窗口 tick 数，
        // 不再用“距首个事件的跨度”折算，瞬时突发不会被放大成 20/s。
        final long statWindowTicks = Math.max(1L, ModConfig.getStatWindowSeconds() * 20L);
        final long recentWindowTicks = displayWindowTicks();
        final long now = resolveEventTick();

        // 修剪用配置窗口保证样本健康；取数用近端小窗口，减少界面 1s 级滞后。
        perKey.pruneExpired(now, (int) Math.max(statWindowTicks, recentWindowTicks));
        final long inflow = perKey.getTotalInsertSince(now, (int) recentWindowTicks) * 20L / recentWindowTicks;
        final long consume = perKey.getTotalExtractSince(now, (int) recentWindowTicks) * 20L / recentWindowTicks;
        final long net = inflow - consume;
        return switch (metric) {
            case INFLOW_RATE -> inflow;
            case CONSUME_RATE -> consume;
            case NET_RATE -> net;
        };
    }
    public KeyRateSnapshot buildSnapshot(final LogicalAeKey key, final int maxSources) {
        final PerKeyStatistics perKey = statistics.get(key);
        if (perKey == null) {
            return null;

        }
        // 界面使用近端小窗口：分子是近端窗口内总量，分母固定为窗口 tick 数，
        // 空 tick 按 0 计入，瞬时突发不会把平均抬成 20/s。
        final long statWindowTicks = Math.max(1L, ModConfig.getStatWindowSeconds() * 20L);
        final long recentWindowTicks = displayWindowTicks();
        final long now = resolveEventTick();

        // 修剪用配置窗口保证样本健康；取数用近端小窗口，减少界面 1s 级滞后。
        perKey.pruneExpired(now, (int) Math.max(statWindowTicks, recentWindowTicks));
        final long avgPerSecond = perKey.getTotalThroughputSince(now, (int) recentWindowTicks) * 20L / recentWindowTicks;
        final long avgPerTick = avgPerSecond / 20L;
        final long peakPerTick = peakPerTick(perKey);
        final long peakPerSecond = peakPerSecond(perKey); // 一秒滑动窗口，不把单 tick 突发乘以 20
        final long netPerSecond = (perKey.getTotalInsertSince(now, (int) recentWindowTicks)
                - perKey.getTotalExtractSince(now, (int) recentWindowTicks)) * 20L / recentWindowTicks;
        final long inflowPerSecond = perKey.getTotalInsertSince(now, (int) recentWindowTicks) * 20L / recentWindowTicks;
        final long consumePerSecond = perKey.getTotalExtractSince(now, (int) recentWindowTicks) * 20L / recentWindowTicks;
        final KeyRateSnapshot snapshot = new KeyRateSnapshot(
                key, avgPerTick, avgPerSecond, peakPerTick, peakPerSecond, netPerSecond,
                inflowPerSecond, consumePerSecond);

        final List<com.aeflowmonitor.data.SourceStatistic> sourceList =
                new ArrayList<>(perKey.getSources().values());
        sourceList.sort(Comparator.comparingLong(
                com.aeflowmonitor.data.SourceStatistic::absThroughput).reversed());

        for (int i = 0; i < Math.min(maxSources, sourceList.size()); i++) {
            final com.aeflowmonitor.data.SourceStatistic src = sourceList.get(i);
            if (src.getResolvedName() == null) {
                src.setResolvedName(SourceResolver.nameOf(src.getSourceId()));
            }
            snapshot.addSource(new SourceSnapshot(
                    src.uiSourceName(),
                    SourceResolver.posOf(src.getSourceId()),
                    src.getInsertAccum(),
                    src.getExtractAccum(),
                    ComponentSourceCollector.componentIdOf(src.getSourceId())));
        }
        return snapshot;
    }

    public List<LogicalAeKey> activeKeysSorted() {
        final List<LogicalAeKey> keys = new ArrayList<>(statistics.keySet());
        keys.sort(Comparator.comparingLong(this::absThroughput).reversed());
        return keys;
    }



    private long absThroughput(final LogicalAeKey key) {
        final PerKeyStatistics perKey = statistics.get(key);
        if (perKey == null) {
            return 0L;

        }
        return perKey.getSamples().stream().mapToLong(TimedTickSample::totalDelta).sum();
    }



    /**
     * 每秒峰值估计：取“连续 1 秒（20 tick）滑动合计”的最大值。
     * 不做“单 tick 突发 × 20”的夸张折算，避免无加速卡输入总线（真实 1 次/秒）
     * 被显示成 20/s。窗口默认 1s 时该值与窗口平均一致。
     */
    private static long peakPerSecond(final PerKeyStatistics perKey) {
        final List<TimedTickSample> samples = new ArrayList<>(perKey.getSamples());
        if (samples.isEmpty()) {
            return 0L;

        }
        long best = 0L;
        long sum = 0L;
        int tail = 0;
        for (int head = 0; head < samples.size(); head++) {
            final TimedTickSample current = samples.get(head);
            sum += current.totalDelta();
            while (tail < head
                    && current.getTick() - samples.get(tail).getTick() >= 20L) {
                sum -= samples.get(tail).totalDelta();
                tail++;
            }
            best = Math.max(best, sum);
        }
        return best;
    }
    private static long peakPerTick(final PerKeyStatistics perKey) {
        long peak = 0L;
        for (final TimedTickSample sample : perKey.getSamples()) {
            peak = Math.max(peak, sample.totalDelta());
        }
        return peak;
    }
}
