package com.aeflowmonitor.config;

import com.aeflowmonitor.AeFlowMonitorMod;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig.Type;

/**
 * 全局安全开关与统计硬参数。
 *
 * 与方块界面可编辑的窗口秒数不同，这里的 max 样本数 / 最小窗口是硬限制。
 */
public final class ModConfig {

    /** 全局统计总开关。false 时 Mixin 仍会加载，但事件会立即丢弃。 */
    private static ForgeConfigSpec.BooleanValue enableStatistics;

    /** 统计时间窗口默认值（秒），最小 1 秒；界面修改也会被此下限约束。 */
    private static ForgeConfigSpec.IntValue statWindowSeconds;

    /** 每个逻辑 AEKey 的样本数量上限，业务硬性要求 125。 */
    private static ForgeConfigSpec.IntValue maxSamplesPerKey;

    /** 空闲释放阈值：AEKey 连续多少秒无事件就释放样本，业务要求 30 秒。 */
    private static ForgeConfigSpec.IntValue idleReleaseSeconds;

    /** 单 tick 时间片预算：每 tick 最多更新几个活跃 AEKey，默认 20（可按需配置）。 */
    private static ForgeConfigSpec.IntValue tickSliceBudget;
    /** 跳过玩家从终端手动取物产生的 extract 事件（业务规则：应保持 true）。 */
    private static ForgeConfigSpec.BooleanValue skipPlayerManualExtract;

    /** 跳过存储磁盘拔出/装入造成的库存跳变（mount / unmount jump）。 */
    private static ForgeConfigSpec.BooleanValue skipStorageUnplugJump;

    private static ForgeConfigSpec SPEC;

    private ModConfig() {
    }

    public static void register() {
        final ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        builder.comment("Global safety switches. Turning statistics off drops events immediately without doing any work.")
                .push("global");

        enableStatistics = builder
                .comment("Master statistic switch. The mixin still loads, but every event is dropped immediately when false.")
                .define("enable_statistics", true);

        statWindowSeconds = builder
                .comment("Stat time-window in seconds. Default 1, hard minimum 1.")
                .defineInRange("stat_window_seconds", 1, 1, 3600);

        maxSamplesPerKey = builder
                .comment("Hard limit of retained samples per logical AEKey. Business rule: 125.")
                .defineInRange("max_samples_per_key", 125, 1, 1024);

        idleReleaseSeconds = builder
                .comment("A key with zero events for this many seconds releases all samples.")
                .defineInRange("idle_release_seconds", 30, 1, 3600);

        tickSliceBudget = builder
                .comment("Maximum number of active AEKeys updated per single tick.")
                .defineInRange("tick_slice_budget", 20, 1, 1024);

        skipPlayerManualExtract = builder
                .comment("Skip flow events caused by a player manually taking items from a terminal.")
                .define("skip_player_manual_extract", true);

        skipStorageUnplugJump = builder
                .comment("Skip inventory jumps caused by inserting/removing storage cells (drive mount/unmount).")
                .define("skip_storage_unplug_jump", true);

        builder.pop();
        SPEC = builder.build();

        ModLoadingContext.get().registerConfig(Type.COMMON, SPEC);
        AeFlowMonitorMod.LOGGER.info("ModConfig registered (skeleton).");
    }

    public static boolean isStatisticsEnabled() {
        return enableStatistics.get();
    }

    public static int getStatWindowSeconds() {
        return Math.max(1, statWindowSeconds.get());
    }

    public static int getMaxSamplesPerKey() {
        return maxSamplesPerKey.get();
    }

    public static int getIdleReleaseSeconds() {
        return idleReleaseSeconds.get();
    }

    public static int getTickSliceBudget() {
        return tickSliceBudget.get();
    }

    public static boolean isSkipPlayerManualExtract() {
        return skipPlayerManualExtract.get();
    }

    public static boolean isSkipStorageUnplugJump() {
        return skipStorageUnplugJump.get();
    }
}

