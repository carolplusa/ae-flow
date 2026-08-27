package com.aeflowmonitor.alarm;

import net.minecraft.nbt.CompoundTag;

/**
 * 三路独立阈值配置：inflow-rate / consume-rate / net-rate。
 * 每路同时有 upper-limit 与 lower-limit。
 *
 * NBT 只持久化配置；时间序列样本绝不进入本类。
 */
public final class ThresholdConfig {

    public enum Metric {
        INFLOW_RATE("inflow"),
        CONSUME_RATE("consume"),
        NET_RATE("net");

        private final String tagSuffix;

        Metric(final String tagSuffix) {
            this.tagSuffix = tagSuffix;
        }
    }

    /** 上限 / 下限 / 是否启用。阈值单位跟随 GUI 的 per-tick|per-second 切换。 */
    public static final class Triple {
        private long upper;
        private long lower;
        private boolean enabled;

        public Triple() {
            this.upper = 0L;
            this.lower = 0L;
            this.enabled = false;
        }

        public Triple(final long upper, final long lower, final boolean enabled) {
            this.upper = upper;
            this.lower = lower;
            this.enabled = enabled;
        }

        public long getUpper() {
            return upper;
        }

        public void setUpper(final long upper) {
            this.upper = upper;
        }

        public long getLower() {
            return lower;
        }

        public void setLower(final long lower) {
            this.lower = lower;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(final boolean enabled) {
            this.enabled = enabled;
        }

        public void save(final CompoundTag tag) {
            tag.putLong("upper", upper);
            tag.putLong("lower", lower);
            tag.putBoolean("enabled", enabled);
        }

        public void load(final CompoundTag tag) {
            upper = tag.getLong("upper");
            lower = tag.getLong("lower");
            enabled = tag.getBoolean("enabled");
        }
    }

    private final Triple inflow = new Triple();
    private final Triple consume = new Triple();
    private final Triple net = new Triple();

    public Triple get(final Metric metric) {
        return switch (metric) {
            case INFLOW_RATE -> inflow;
            case CONSUME_RATE -> consume;
            case NET_RATE -> net;
        };
    }

    public CompoundTag save() {
        final CompoundTag tag = new CompoundTag();
        for (final Metric metric : Metric.values()) {
            final CompoundTag sub = new CompoundTag();
            get(metric).save(sub);
            tag.put(metric.tagSuffix, sub);
        }
        return tag;
    }

    public void load(final CompoundTag tag) {
        for (final Metric metric : Metric.values()) {
            if (tag.contains(metric.tagSuffix)) {
                get(metric).load(tag.getCompound(metric.tagSuffix));
            }
        }
    }
}