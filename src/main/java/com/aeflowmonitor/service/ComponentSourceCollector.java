package com.aeflowmonitor.service;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import appeng.api.parts.IPartItem;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 收集当前 ME 网格上所有可作为“组件过滤”来源的部件/机器。
 *
 * 与 AE2 内部具体类解耦：统一按“grid node owner”取物品，因此天然支持
 * 本模组三件套、AE2 原版部件，以及 EAE / EAEP 等第三方 AE 附加部件。
 */
public final class ComponentSourceCollector {

    private ComponentSourceCollector() {
    }

    public static List<ComponentSourceEntry> collect(final IGrid grid) {
        if (grid == null) {
            return List.of();
        }
        final Set<String> seen = new LinkedHashSet<>();
        final List<ComponentSourceEntry> out = new ArrayList<>();
        for (final IGridNode node : grid.getNodes()) {
            if (node == null || !node.isPowered()) {
                continue;
            }
            final Item item = toItemOf(node, node);
            if (item == null || item == Items.AIR) {
                continue;
            }
            final ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
            if (id == null || !seen.add(id.toString())) {
                continue;
            }
            out.add(new ComponentSourceEntry(id.toString(), id.toString()));
        }
        out.sort(java.util.Comparator.comparing(ComponentSourceEntry::id));
        return out;
    }

    /** 给任意“source owner”取部件物品注册 ID（没有则 null）。 */
    public static String componentIdOf(final Object ownerOrNode) {
        final Object owner = ownerOrNode instanceof IGridNode node ? node.getOwner() : ownerOrNode;
        final Item item = toItemOf(owner, ownerOrNode instanceof IGridNode n ? n : null);
        if (item == null || item == Items.AIR) {
            return null;
        }
        final ResourceLocation id = ForgeRegistries.ITEMS.getKey(item);
        return id == null ? null : id.toString();
    }

    private static Item toItemOf(final Object owner, final IGridNode node) {
        if (owner instanceof IPart part) {
            final IPartItem<?> partItem = part.getPartItem();
            return partItem == null ? null : partItem.asItem();
        }
        if (owner instanceof IPartHost partHost) {
            for (final Direction side : Direction.values()) {
                final IPart part = partHost.getPart(side);
                if (part != null && (node == null || part.getGridNode() == node)) {
                    final IPartItem<?> partItem = part.getPartItem();
                    if (partItem != null) {
                        return partItem.asItem();
                    }
                }
            }
            return null;
        }
        if (owner instanceof BlockEntity be) {
            final Block block = be.getBlockState().getBlock();
            return block == null ? null : block.asItem();
        }
        return null;
    }

    public record ComponentSourceEntry(String id, String itemId) {
    }
}
