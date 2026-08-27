package com.aeflowmonitor.service;

import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 把 Mixin 捕获到的机器来源对象解析成 UI 可读的名称与方块坐标。
 *
 * AE2 的 IActionSource.machine() 返回 IActionHost，其网格节点的 owner 通常是部件本身
 * （例如 ImportBusPart / PatternProviderPart），因此这里优先识别 AEBasePart：
 * - 名称直接用部件的 Nameable.getName()（对应 AE2 本地化名，如“输入总线”）；
 * - 坐标用部件所在的 CableBus BlockEntity 坐标。
 * 若 owner 是普通 BlockEntity（少数独立方块/其他来源），则回退到方块显示名。
 */
public final class SourceResolver {

    private static final String UNKNOWN = "Unknown Source";

    private SourceResolver() {
    }

    /**
     * 解析来源显示名。
     * 无法解析时返回 "Unknown Source"，与需求中的兜底文案一致。
     */
    public static String nameOf(final Object sourceId) {
        if (sourceId == null || "UNKNOWN".equals(sourceId)) {
            return UNKNOWN;
        }
        if (sourceId instanceof AEBasePart part) {
            try {
                final var display = part.getName();
                if (display != null) {
                    final String s = display.getString();
                    if (!s.isEmpty()) {
                        return s;
                    }
                }
            } catch (final RuntimeException ignored) {
                // 部件尚未加入世界时 getName 可能不可用，继续走兜底。
            }
            return part.getPartItem().asItem().getName(part.getPartItem().asItem().getDefaultInstance()).getString();
        }
        if (sourceId instanceof BlockEntity be) {
            final Block block = be.getBlockState().getBlock();
            if (block != null) {
                return block.getName().getString();
            }
            return UNKNOWN;
        }
        if (sourceId instanceof Block block) {
            return block.getName().getString();
        }
        if (sourceId instanceof String s) {
            return s.isEmpty() ? UNKNOWN : s;
        }
        return sourceId.getClass().getSimpleName();
    }

    /**
     * 解析来源方块坐标（"x,y,z"）。解析不到时返回 "Unknown Source"。
     */
    public static String posOf(final Object sourceId) {
        if (sourceId instanceof AEBasePart part) {
            final BlockEntity be = part.getBlockEntity();
            if (be != null) {
                return pos(be.getBlockPos());
            }
            return UNKNOWN;
        }
        if (sourceId instanceof BlockEntity be) {
            return pos(be.getBlockPos());
        }
        if (sourceId instanceof BlockPos p) {
            return pos(p);
        }
        if (sourceId instanceof String s) {
            return s.isEmpty() ? UNKNOWN : s;
        }
        return UNKNOWN;
    }

    private static String pos(final BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }
}

//@MANUAL_REVIEW: 若实测发现 grid-node owner 不是部件而是 CableBus BE，
// 可在 posOf/nameOf 里根据 IPartHost 按部件面再解析出真实部件。
