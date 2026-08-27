package com.aeflowmonitor.client.gui;

import com.aeflowmonitor.data.KeyRateSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端 GUI 快照缓存：服务端 FlowSnapshotSyncPacket 写入，
 * 打开的 ItemFlowMonitor / RateStateTerminal 界面按「定位键」读取。
 *
 * Menu 的定位键来自 extraData；若 extraData 缺失（当前已知问题），
 * 定位键会变成 (0,0,0,UP)，因此这里同时保留「最近一次快照」兜底：
 * 精确键未命中时回退到最近一次推送，保证界面仍能显示。
 */
public final class ClientSnapshotCache {

    /** 定位键：电缆方块位置 + Part 方向。 */
    public record PosSideKey(BlockPos pos, Direction side) {
    }

    private static final Map<PosSideKey, List<KeyRateSnapshot>> SNAPSHOTS = new HashMap<>();

    /** 最近一次成功写入的快照（单屏场景足够，多屏同时打开时仍以精确键优先）。 */
    private static List<KeyRateSnapshot> latest = List.of();

    private ClientSnapshotCache() {
    }

    /** 服务端快照包到达时写入。 */
    public static void put(final BlockPos pos, final Direction side,
                           final List<KeyRateSnapshot> snapshots) {
        final List<KeyRateSnapshot> safe = snapshots == null ? List.of() : snapshots;
        SNAPSHOTS.put(new PosSideKey(pos, side), safe);
        latest = safe;
    }

    /** 供 Screen 读取；精确键未命中时回退最近一次快照，再退为空列表。 */
    public static List<KeyRateSnapshot> get(final BlockPos pos, final Direction side) {
        final List<KeyRateSnapshot> exact = SNAPSHOTS.get(new PosSideKey(pos, side));
        return exact != null ? exact : latest;
    }

    /** GUI 关闭时清除该定位的缓存，防止菜单重开时显示旧数据。 */
    public static void remove(final BlockPos pos, final Direction side) {
        SNAPSHOTS.remove(new PosSideKey(pos, side));
    }
}