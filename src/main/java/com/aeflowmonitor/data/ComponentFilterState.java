package com.aeflowmonitor.data;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 组件过滤状态：按来源部件的“物品注册 ID”过滤，默认全部可见。
 *
 * 支持任意能挂上 ME 网格的部件/机器：本模组三件套、AE2 原版部件，
 * 以及 EAE/EAEP 等第三方附加部件（它们同样是 grid node 的 owner）。
 * GUI 中每个部件对应一个“物品图标按钮”，点击即可启用/禁用该部件类型。
 */
public final class ComponentFilterState {

    /** 被禁用的部件物品注册 ID（如 "ae2:level_emitter"、"ae_flow_monitor:item_flow_monitor"）。 */
    private final Set<String> disabledIds = new LinkedHashSet<>();

    public boolean isVisible(final String componentId) {
        if (componentId == null || componentId.isBlank()) {
            return true;
        }
        return !disabledIds.contains(componentId);
    }

    public void setVisible(final String componentId, final boolean visible) {
        if (componentId == null || componentId.isBlank()) {
            return;
        }
        if (visible) {
            disabledIds.remove(componentId);
        } else {
            disabledIds.add(componentId);
        }
    }

    public void setAllVisible() {
        disabledIds.clear();
    }

    public Set<String> copyDisabledIds() {
        return new LinkedHashSet<>(disabledIds);
    }

    public void writeToNbt(final CompoundTag tag) {
        final ListTag list = new ListTag();
        for (final String id : disabledIds) {
            list.add(StringTag.valueOf(id));
        }
        tag.put("disabledComponents", list);
    }

    public void readFromNbt(final CompoundTag tag) {
        disabledIds.clear();
        if (tag != null && tag.contains("disabledComponents")) {
            final ListTag list = tag.getList("disabledComponents", net.minecraft.nbt.Tag.TAG_STRING);
            for (final net.minecraft.nbt.Tag t : list) {
                disabledIds.add(t.getAsString());
            }
        }
    }
}
