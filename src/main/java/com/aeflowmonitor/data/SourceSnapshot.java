package com.aeflowmonitor.data;

/**
 * 发送到 GUI 的单个来源条目（不可变快照）。
 */
public final class SourceSnapshot {

    private final String sourceName;
    private final String blockPos; // "x,y,z" 或 "Unknown Source"
    private final long insertAmount;
    private final long extractAmount;
    private final String componentId; // 来源部件物品注册 ID，用于组件过滤（null = 无法解析）

    public SourceSnapshot(final String sourceName, final String blockPos,
                          final long insertAmount, final long extractAmount,
                          final String componentId) {
        this.sourceName = sourceName;
        this.blockPos = blockPos;
        this.insertAmount = insertAmount;
        this.extractAmount = extractAmount;
        this.componentId = componentId;
    }

    public String getSourceName() {
        return sourceName;
    }

    public String getBlockPos() {
        return blockPos;
    }

    public long getInsertAmount() {
        return insertAmount;
    }

    public long getExtractAmount() {
        return extractAmount;
    }

    public String getComponentId() {
        return componentId;
    }

    public long throughput() {
        return Math.abs(insertAmount) + Math.abs(extractAmount);
    }
}