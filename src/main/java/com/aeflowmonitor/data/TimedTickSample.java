package com.aeflowmonitor.data;

/**
 * 单个 tick 的速率样本。
 *
 * 三个字段与需求一一对应：
 * - tick：世界 tick 时间戳；
 * - tickInsertSum：该 tick 内累加的插入量；
 * - tickExtractSum：该 tick 内累加的提取量。
 *
 * 峰值速率定义为：时间窗口内所有样本中，tickInsertSum / tickExtractSum 的最大值。
 * 滑动平均定义为：窗口内 tick 样本的离散平均，不是连续时间积分。
 */
public final class TimedTickSample {

    private final long tick;
    private long tickInsertSum;
    private long tickExtractSum;

    public TimedTickSample(final long tick) {
        this.tick = tick;
    }

    public long getTick() {
        return tick;
    }

    public long getInsertSum() {
        return tickInsertSum;
    }

    public long getExtractSum() {
        return tickExtractSum;
    }

    public void addInsert(final long amount) {
        this.tickInsertSum += amount;
    }

    public void addExtract(final long amount) {
        this.tickExtractSum += amount;
    }

    /** 该 tick 总吞吐（插入 + 提取的绝对值之和），用于排序等场景。 */
    public long totalDelta() {
        return Math.abs(tickInsertSum) + Math.abs(tickExtractSum);
    }

    @Override
    public String toString() {
        return "TimedTickSample{tick=" + tick
                + ", insert=" + tickInsertSum
                + ", extract=" + tickExtractSum + "}";
    }
}