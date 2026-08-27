package com.aeflowmonitor.part;

/**
 * AE2 ME-Part 抽象基类骨架。
 *
 * //@MANUAL_PORT: 必须反编译 appliedenergistics2-15.0.14-for-1.20.1.jar 的 IPart，
 * 补全 getCollisionBoxes / getLightLevel / onNeighborChanged / writeToNBT / readFromNBT
 * / getGridNode / getHost 等全部接口方法。本文件刻意不 implements IPart，
 * 避免用错误的 15.0.14 API 写死。
 */
public abstract class FlowPartBase {

    /** 挂载宿主（CableBus host）。类型待定，先保留 Object。 */
    private Object host;

    /** 网格节点。类型待定。 */
    private Object gridNode;

    protected FlowPartBase() {
    }

    public Object getHost() {
        return host;
    }

    public void setHost(final Object host) {
        this.host = host;
        //@MANUAL_REVIEW: host 变化后需要刷新网格连接/断开状态。
    }

    public Object getGridNode() {
        return gridNode;
    }

    /**
     * 网格连接成功：通知服务开始统计。
     * //@MANUAL_PORT: 在 AE2 的 GridNode 状态回调中调用。
     */
    public void onGridConnected() {
    }

    /** 网格断开：停止消耗统计并丢弃样本（BE 配置保留）。 */
    public void onGridDisconnected() {
    }

    /** 部件被移除。 */
    public void onRemoved() {
    }
}