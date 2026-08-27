package com.aeflowmonitor.net.packet;

import com.aeflowmonitor.client.gui.ClientSnapshotCache;
import com.aeflowmonitor.data.KeyRateSnapshot;
import com.aeflowmonitor.data.LogicalAeKey;
import com.aeflowmonitor.data.SourceSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 活跃 AEKey 快照同步包（server -> client）。
 *
 * 只传：key 身份、平均/峰值/净速率（整数）、top-N 来源。
 * 不传原始样本、不传未命中窗口的旧数据。
 * 定位：所在电缆的 BlockPos + Direction，客户端据此更新对应 GUI 缓存。
 */
public final class FlowSnapshotSyncPacket {

    private final BlockPos pos;
    private final Direction side;
    private final List<KeyRateSnapshot> snapshots;

    public FlowSnapshotSyncPacket(final BlockPos pos, final Direction side,
                                  final List<KeyRateSnapshot> snapshots) {
        this.pos = pos;
        this.side = side;
        this.snapshots = snapshots;
    }

    public BlockPos getPos() {
        return pos;
    }

    public Direction getSide() {
        return side;
    }

    public List<KeyRateSnapshot> getSnapshots() {
        return snapshots;
    }

    public static void encode(final FlowSnapshotSyncPacket msg, final FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeEnum(msg.side);
        buf.writeVarInt(msg.snapshots.size());
        for (final KeyRateSnapshot snapshot : msg.snapshots) {
            encodeKey(snapshot.getKey(), buf);
            buf.writeLong(snapshot.getAveragePerTick());
            buf.writeLong(snapshot.getAveragePerSecond());
            buf.writeLong(snapshot.getPeakPerTick());
            buf.writeLong(snapshot.getPeakPerSecond());
            buf.writeLong(snapshot.getNetPerSecond());
            buf.writeLong(snapshot.getInflowPerSecond());
            buf.writeLong(snapshot.getConsumePerSecond());
            final List<SourceSnapshot> sources = snapshot.getSources();
            buf.writeVarInt(sources.size());
            for (final SourceSnapshot src : sources) {
                buf.writeUtf(src.getSourceName());
                buf.writeUtf(src.getBlockPos());
                buf.writeLong(src.getInsertAmount());
                buf.writeLong(src.getExtractAmount());
                buf.writeBoolean(src.getComponentId() != null);
                if (src.getComponentId() != null) {
                    buf.writeUtf(src.getComponentId());
                }
            }
        }
    }

    public static FlowSnapshotSyncPacket decode(final FriendlyByteBuf buf) {
        final BlockPos pos = buf.readBlockPos();
        final Direction side = buf.readEnum(Direction.class);
        final int count = buf.readVarInt();
        final List<KeyRateSnapshot> snapshots = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            final LogicalAeKey key = decodeKey(buf);
            final long avgTick = buf.readLong();
            final long avgSecond = buf.readLong();
            final long peakTick = buf.readLong();
            final long peakSecond = buf.readLong();
            final long netSecond = buf.readLong();
            final long inflowSecond = buf.readLong();
            final long consumeSecond = buf.readLong();
            final KeyRateSnapshot snapshot = new KeyRateSnapshot(
                    key, avgTick, avgSecond, peakTick, peakSecond, netSecond,
                    inflowSecond, consumeSecond);
            final int sourceCount = buf.readVarInt();
            for (int s = 0; s < sourceCount; s++) {
                final String srcName = buf.readUtf();
                final String srcPos = buf.readUtf();
                final long srcIns = buf.readLong();
                final long srcExt = buf.readLong();
                final String srcComp = buf.readBoolean() ? buf.readUtf() : null;
                snapshot.addSource(new SourceSnapshot(
                        srcName, srcPos, srcIns, srcExt, srcComp));
            }
            snapshots.add(snapshot);
        }
        return new FlowSnapshotSyncPacket(pos, side, snapshots);
    }

    public static void handle(final FlowSnapshotSyncPacket msg,
                              final Supplier<NetworkEvent.Context> ctx) {
        ctx.get().enqueueWork(() -> {
            // 只在客户端方向生效：写入 GUI 缓存，打开对应菜单的 Screen 读取。
            if (ctx.get().getDirection() == NetworkDirection.PLAY_TO_CLIENT) {
                ClientSnapshotCache.put(msg.pos, msg.side, msg.snapshots);
            }
        });
        ctx.get().setPacketHandled(true);
    }

    private static void encodeKey(final LogicalAeKey key, final FriendlyByteBuf buf) {
        buf.writeEnum(key.getType());
        buf.writeUtf(key.getRegistryName());
        buf.writeUtf(key.getDisplayName());
    }

    private static LogicalAeKey decodeKey(final FriendlyByteBuf buf) {
        return new LogicalAeKey(buf.readEnum(LogicalAeKey.KeyType.class),
                buf.readUtf(), buf.readUtf());
    }
}