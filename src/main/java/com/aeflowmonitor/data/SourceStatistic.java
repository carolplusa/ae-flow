package com.aeflowmonitor.data;

/**
 * 单个事件来源的累计统计。
 *
 * //@MANUAL_REVIEW: SourceId 的类型最终由 IActionSource 中的上下文决定，
 * 可能是 BlockPos、机器主机、或 pattern-provider 聚合身份。
 * Pattern provider 必须聚合整块 provider，不能按单个 pattern task 拆分。
 */
public final class SourceStatistic {

    private final Object sourceId;
    private long insertAccum;
    private long extractAccum;
    private String resolvedName;

    public SourceStatistic(final Object sourceId) {
        this.sourceId = sourceId;
        this.resolvedName = null;
    }

    public Object getSourceId() {
        return sourceId;
    }

    public String getResolvedName() {
        return resolvedName;
    }

    public void setResolvedName(final String resolvedName) {
        this.resolvedName = resolvedName;
    }

    public long getInsertAccum() {
        return insertAccum;
    }

    public long getExtractAccum() {
        return extractAccum;
    }

    public void addInsert(final long amount) {
        this.insertAccum += amount;
    }

    public void addExtract(final long amount) {
        this.extractAccum += amount;
    }

    /** 排序键：|inflow| + |extract|，按你定义的绝对值求和降序。 */
    public long absThroughput() {
        return Math.abs(insertAccum) + Math.abs(extractAccum);
    }

    /** 未解析来源在 UI 显示为 "Unknown Source"。 */
    public String uiSourceName() {
        return resolvedName != null ? resolvedName : "Unknown Source";
    }

    @Override
    public String toString() {
        return "SourceStatistic{source=" + sourceId
                + ", insert=" + insertAccum
                + ", extract=" + extractAccum + "}";
    }
}