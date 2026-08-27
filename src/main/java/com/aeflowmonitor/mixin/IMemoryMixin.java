package com.aeflowmonitor.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.me.storage.NetworkStorage;
import com.aeflowmonitor.service.FlowEventListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2 15.0.14 网格内存观测 Mixin（已通过 javap 对照实际 jar 核对）。
 *
 * 核对结果：
 * - 旧版名称 IMEMemory 在 15.0.14 中已不存在；
 * - 接口：appeng.api.storage.MEStorage；
 * - 网格实现：appeng.me.storage.NetworkStorage；
 * - 真实签名：
 *     public long insert(AEKey what, long amount, Actionable mode, IActionSource source)
 *     public long extract(AEKey what, long amount, Actionable mode, IActionSource source)
 *
 * 注入点选择：
 * - 使用 @At("RETURN") 而不是 HEAD，读取实际成功插入/提取量；
 * - cancellable = false，绝不修改原方法返回值；
 * - SIMULATE 动作只做可行性推算，不参与统计。
 */
@Mixin(NetworkStorage.class)
public abstract class IMemoryMixin {

    @Inject(method = "insert", at = @At("RETURN"), cancellable = false, remap = false)
    private void aeFlowMonitor$onInsert(final AEKey what, final long amount,
                                        final Actionable mode, final IActionSource source,
                                        final CallbackInfoReturnable<Long> cir) {
        final Long actual = cir.getReturnValue();
        if (mode != Actionable.MODULATE || actual == null || actual == 0L) {
            return;
        }
        FlowEventListener.onInsert(what, actual, source);
    }

    @Inject(method = "extract", at = @At("RETURN"), cancellable = false, remap = false)
    private void aeFlowMonitor$onExtract(final AEKey what, final long amount,
                                         final Actionable mode, final IActionSource source,
                                         final CallbackInfoReturnable<Long> cir) {
        final Long actual = cir.getReturnValue();
        if (mode != Actionable.MODULATE || actual == null || actual == 0L) {
            return;
        }
        FlowEventListener.onExtract(what, actual, source);
    }
}