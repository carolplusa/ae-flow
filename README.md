# AE Flow Monitor

一个用于 **Minecraft Forge 1.20.1** 的 **Applied Energistics 2（AE2）15.0.14** 附属模组：基于事件监听，实时观察 ME 网络中的物品/流体流动，并提供流速监控、速率终端与速率红石发射三种组件。

所有统计均通过 Mixin 对网格存储的读取实现，**只观测、不修改任何 AE2 原始逻辑与返回值**。

## 功能

- **事件式流量观测**：挂接 ME 网格的插入/提取事件，按 AEKey 统计。
- **流速监控器（ItemFlowMonitor）**：ME 线缆部件，显示指定物品流速并支持三项阈值报警（流入/流出/净速率），报警同时输出聊天消息与服务器日志；支持组件过滤、可热编辑黑名单、升级卡（模糊/反相/容量）与过滤槽。
- **速率状态终端（RateStateTerminal）**：ME 线缆部件（占用频道），列表与图表两种视图展示活跃物品的流速、来源与当前库存，支持搜索、排序、阈值配置面板。
- **速率发射器（RateEmitter）**：ME 线缆部件（不占用频道），按流速阈值输出布尔红石信号（强度 0/15），带过滤槽，支持 JEI 拖放与背包物品标记，不产生聊天/日志报警。
- **数据特性**：
  - 忽略 NBT 差异，将同名同“物”聚合为同一逻辑 AEKey；物品与流体均支持；
  - 单 AEKey 最多保留 125 个时间窗样本，超过后环形覆盖；
  - 连续 30 秒无事件自动释放该 AEKey 的全部样本；
  - 每个 tick 最多处理 20 个活跃 AEKey（时间片限流），统计不会明显拖慢服务器；
  - 黑名单支持物品 ID、Tag、通配符与正则，匹配结果按 AEKey 缓存。

> 说明：为让部件 GUI 的槽位布局与 AE2 风格一致，本模组还包含对
> `assets/ae2/screens/*.json` 的资源覆盖（仅改界面布局，不改任何 AE2 代码逻辑）。
- **开关与保护**：`enable_statistics` 全局总开关；可跳过“玩家从终端手动取物”和“存储磁盘拔出导致的库存跳变”两类干扰事件。
- **网格生命周期**：网格合并时丢弃双方全部历史样本（保留配置）；网格销毁/世界重载时数据完全丢弃，只保留方块侧配置。

## 组件外观与操作

| 组件 | 类型 | 说明 |
| --- | --- | --- |
| 流速监控器 | ME 线缆部件 | 单格/多格过滤、阈值报警、黑名单、升级卡 |
| 速率状态终端 | ME 线缆部件（占频道） | 活跃流速列表、来源展开、库存读取、阈值面板 |
| 速率发射器 | ME 线缆部件（不占频道） | 过滤槽、阈值条件、红石输出 0/15 |

## 依赖

- Minecraft **1.20.1**
- Forge **47.3.0**（`[47,)`）
- Applied Energistics 2 **15.0.14**（CurseForge 资源，构建时经 FG deobf 处理）
- GuideME **20.1.x**（AE2 15.0.14 的运行时依赖）
- JEI **15.2.0.27**（运行时可选；没有它时过滤槽的 JEI 拖放不可用，其余功能不受影响）

## 构建

需要 **JDK 17**，使用项目自带 Gradle Wrapper（不要依赖系统 gradle）：

```powershell
.\gradlew.bat build
```

离线构建（依赖已缓存时，如中国网络下下载耗时较长）：

```powershell
.\gradlew.bat build --offline
```

产物位于 `build/libs/ae-flow-monitor-0.1.0.jar`（已 reobf，可直接放入 mods 使用）。

## 安装与测试

1. 安装 Forge 1.20.1 与 AE2 15.0.14；
2. 将构建出的 jar 放入 `.minecraft/mods`；
3. 启动游戏即可；三件物品会出现在 AE2 创造标签页中。

开发调试：

```powershell
.\gradlew.bat runClient
.\gradlew.bat runServer
```

## 配置

全局配置在 `config/ae_flow_monitor-common.toml`：

- `enable_statistics`：总开关，关闭后 Mixin 仍加载但事件全部立即丢弃；
- `stat_window_seconds` / `max_samples_per_key` / `idle_release_seconds`：统计窗口、每 key 样本上限（默认 125）、空闲释放时间（默认 30 秒）；
- `tick_slice_budget`：单 tick 最多处理的活跃 AEKey 数（默认 20）；
- `skip_player_manual_extract` / `skip_storage_unplug_jump`：两类干扰事件的跳过开关。

## 项目结构

```
src/main/java/com/aeflowmonitor/
├── block*.java / part/       方块、BlockEntity 与 ME 部件
├── data/                     TimedTickSample / SourceStatistic / PerKeyStatistics
├── service/                  FlowStatisticsService、黑名单、来源解析
├── grid/                     Grid 生命周期挂接
├── mixin/                    IMemoryMixin（只读观测）
├── menu/ + client/gui/       菜单与界面
├── net/packet/               快照与配置同步
└── config/                   全局配置
src/main/resources/
├── assets/ae_flow_monitor/   模型、贴图、语言文件
├── data/ae_flow_monitor/     合成配方
└── META-INF/mods.toml
```

## 许可证

[MIT](LICENSE)（详见 LICENSE 文件）。
