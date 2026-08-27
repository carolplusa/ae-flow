# 数据包内容（当前状态）

已实现：
- recipes/*.json：三个部件的合成配方。
- 创造模式标签注册位于 ModCreativeTabs.java。

说明：三个组件均为 ME-Part（挂载在 CableBus 容器内），没有独立方块实体掉落物，
因此不需要额外的 loot_table/blocks/*.json。
