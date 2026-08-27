package com.aeflowmonitor.client.gui;

import com.aeflowmonitor.data.LogicalAeKey;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.HashMap;
import java.util.Map;

/**
 * 客户端“当前库存”缓存。
 *
 * RateStateTerminal 点击某条 AEKey 时，客户端向服务端发 StockQueryPacket；
 * 服务端通过 AE2 储存服务只读查询后回传 StockSyncPacket，本缓存按
 * “电缆 BlockPos + Part 方向 + 逻辑键”保存。GUI 只读缓存，不直达服务端对象。
 */
public final class ClientStockCache {

    /** 定位键：方块位置 + Part 方向 + 选中键。 */
    private record StockKey(BlockPos pos, Direction side, LogicalAeKey key) {
    }

    private static final Map<StockKey, Long> STOCKS = new HashMap<>();
    private static long latestStock;

    private ClientStockCache() {
    }

    public static void put(final BlockPos pos, final Direction side,
                           final LogicalAeKey key, final long stock) {
        if (pos == null || side == null || key == null) {
            return;
        }
        STOCKS.put(new StockKey(pos, side, key), Math.max(0L, stock));
        latestStock = Math.max(0L, stock);
    }

    public static boolean has(final BlockPos pos, final Direction side, final LogicalAeKey key) {
        return pos != null && side != null && key != null
                && STOCKS.containsKey(new StockKey(pos, side, key));
    }

    public static long get(final BlockPos pos, final Direction side, final LogicalAeKey key) {
        final Long exact = STOCKS.get(new StockKey(pos, side, key));
        return exact != null ? exact : latestStock;
    }
}