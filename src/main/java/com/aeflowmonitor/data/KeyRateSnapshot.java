package com.aeflowmonitor.data;

import java.util.ArrayList;
import java.util.List;

/**
 * 一个 AEKey 的界面快照（网络包承载的 DTO）。
 *
 * UI 输出整数：所有速率字段在发送前丢弃小数部分。
 * 新增 inflowPerSecond / consumePerSecond：报警三路（流入/消耗/净）分别使用，
 * 不能再用“总吞吐+净吞吐反推”，整数除法会丢失精度。
 */
public final class KeyRateSnapshot {

    private final LogicalAeKey key;
    private final long averagePerTick;
    private final long averagePerSecond;
    private final long peakPerTick;
    private final long peakPerSecond;
    private final long netPerSecond;
    private final long inflowPerSecond;
    private final long consumePerSecond;
    private final List<SourceSnapshot> sources = new ArrayList<>();

    public KeyRateSnapshot(final LogicalAeKey key,
                           final long averagePerTick,
                           final long averagePerSecond,
                           final long peakPerTick,
                           final long peakPerSecond,
                           final long netPerSecond) {
        this(key, averagePerTick, averagePerSecond, peakPerTick, peakPerSecond,
                netPerSecond, netPerSecond, 0L);
        // 旧 6 参构造器保留兼容；默认 inflow=net、consume=0，仅在旧调用点未更新时兜底。
        // //@MANUAL_REVIEW: 所有调用点应迁移到 8 参构造器，保证三路报警数值准确。
    }

    public KeyRateSnapshot(final LogicalAeKey key,
                           final long averagePerTick,
                           final long averagePerSecond,
                           final long peakPerTick,
                           final long peakPerSecond,
                           final long netPerSecond,
                           final long inflowPerSecond,
                           final long consumePerSecond) {
        this.key = key;
        this.averagePerTick = averagePerTick;
        this.averagePerSecond = averagePerSecond;
        this.peakPerTick = peakPerTick;
        this.peakPerSecond = peakPerSecond;
        this.netPerSecond = netPerSecond;
        this.inflowPerSecond = inflowPerSecond;
        this.consumePerSecond = consumePerSecond;
    }

    public LogicalAeKey getKey() {
        return key;
    }

    public long getAveragePerTick() {
        return averagePerTick;
    }

    public long getAveragePerSecond() {
        return averagePerSecond;
    }

    public long getPeakPerTick() {
        return peakPerTick;
    }

    public long getPeakPerSecond() {
        return peakPerSecond;
    }

    public long getNetPerSecond() {
        return netPerSecond;
    }

    public long getInflowPerSecond() {
        return inflowPerSecond;
    }

    public long getConsumePerSecond() {
        return consumePerSecond;
    }

    public void addSource(final SourceSnapshot source) {
        sources.add(source);
    }

    public List<SourceSnapshot> getSources() {
        return sources;
    }
}