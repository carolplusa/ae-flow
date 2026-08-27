package com.aeflowmonitor.config;

import net.minecraft.nbt.CompoundTag;

/**
 * RateEmitter 的持久化配置：过滤槽、指标、阈值、比较条件。
 * 红石逻辑和统计逻辑不在本配置类中。
 */
public final class RateEmitterConfig {

    public enum Metric {
        INFLOW_RATE("inflow"),
        CONSUME_RATE("consume"),
        NET_RATE("net");

        private final String tag;

        Metric(final String tag) {
            this.tag = tag;
        }
    }

    public enum Condition {
        GREATER_THAN("gt"),
        LESS_THAN("lt");

        private final String tag;

        Condition(final String tag) {
            this.tag = tag;
        }
    }

    private Metric metric = Metric.INFLOW_RATE;
    private Condition condition = Condition.GREATER_THAN;
    private long threshold = 0L;

    /** 过滤槽保存的 AEKey；NBT 如何序列化由 @MANUAL_PORT 决定。 */
    private String filteredKeyRegistryName = "";

    public Metric getMetric() {
        return metric;
    }

    public void setMetric(final Metric metric) {
        this.metric = metric;
    }

    public Condition getCondition() {
        return condition;
    }

    public void setCondition(final Condition condition) {
        this.condition = condition;
    }

    public long getThreshold() {
        return threshold;
    }

    public void setThreshold(final long threshold) {
        this.threshold = threshold;
    }

    public String getFilteredKeyRegistryName() {
        return filteredKeyRegistryName;
    }

    public void setFilteredKeyRegistryName(final String filteredKeyRegistryName) {
        this.filteredKeyRegistryName = filteredKeyRegistryName;
    }

    public CompoundTag writeToNbt() {
        final CompoundTag tag = new CompoundTag();
        tag.putString("metric", metric.name());
        tag.putString("condition", condition.name());
        tag.putLong("threshold", threshold);
        tag.putString("filteredKey", filteredKeyRegistryName);
        return tag;
    }

    public void readFromNbt(final CompoundTag tag) {
        if (tag.contains("metric")) {
            metric = Metric.valueOf(tag.getString("metric"));
        }
        if (tag.contains("condition")) {
            condition = Condition.valueOf(tag.getString("condition"));
        }
        threshold = tag.getLong("threshold");
        if (tag.contains("filteredKey")) {
            filteredKeyRegistryName = tag.getString("filteredKey");
        }
    }
}