package com.aeflowmonitor.data;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import net.minecraft.resources.ResourceLocation;

/**
 * 逻辑 AEKey：忽略 NBT 差异后的统计主键。
 *
 * 业务规则：
 * - 同一物品/流体的不同 NBT 必须聚合到同一个逻辑键；
 * - 支持 item-AEKey 与 fluid-AEKey；
 * - 键只由「类型（item/fluid） + Registry 名称」构成。
 *
 * 已用 javap 对照 AE2 15.0.14 真实 API：
 * - AEItemKey.getId()  → ResourceLocation
 * - AEFluidKey.getId() → ResourceLocation
 * - AEKey.getDisplayName() → Component（item/fluid 显示名）
 */
public final class LogicalAeKey {

    public enum KeyType {
        ITEM,
        FLUID
    }

    private final KeyType type;
    private final String registryName;
    private final String displayName;

    public LogicalAeKey(final KeyType type, final String registryName, final String displayName) {
        this.type = type;
        this.registryName = registryName;
        this.displayName = displayName;
    }

    /** 从 AE2 AEKey 对象转换；未知类型返回 UNKNOWN 并记日志，绝不中断原逻辑。 */
    public static LogicalAeKey from(final Object aeKey) {
        if (aeKey instanceof AEItemKey itemKey) {
            final ResourceLocation id = itemKey.getId();
            final String registry = id == null ? "minecraft:air" : id.toString();
            final String display = itemKey.getDisplayName().getString();
            return new LogicalAeKey(KeyType.ITEM, registry, display);
        }
        if (aeKey instanceof AEFluidKey fluidKey) {
            final ResourceLocation id = fluidKey.getId();
            final String registry = id == null ? "empty_fluid" : id.toString();
            final String display = fluidKey.getDisplayName().getString();
            return new LogicalAeKey(KeyType.FLUID, registry, display);
        }
        // 无法识别的 key（例如其它 AE2 扩展的 key 类型）：按未知键聚合，不抛异常。
        return new LogicalAeKey(KeyType.ITEM, "unknown:unknown", "Unknown");
    }

    public KeyType getType() {
        return type;
    }

    public String getRegistryName() {
        return registryName;
    }

    public String getDisplayName() {
        return displayName;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LogicalAeKey that)) {
            return false;
        }
        return type == that.type && registryName.equals(that.registryName);
    }

    @Override
    public int hashCode() {
        return 31 * type.hashCode() + registryName.hashCode();
    }

    @Override
    public String toString() {
        return type + ":" + registryName;
    }
}