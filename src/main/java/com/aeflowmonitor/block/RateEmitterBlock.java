package com.aeflowmonitor.block;

import appeng.api.parts.IPartHost;
import appeng.blockentity.networking.CableBusBlockEntity;
import appeng.parts.AEBasePart;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 遗留方块外壳（不再注册）。
 *
 * RateEmitter 现在是挂在 ME 电缆上的 AE2 Part，由 PartItem 放置（不占用 AE channel）；
 * 本类仅保留“点击已有 CableBus 时把点击转发给对应 Part”的参考逻辑，
 * 实际运行请走 com.aeflowmonitor.part.RateEmitterPart。
 */
public class RateEmitterBlock extends Block {

    public RateEmitterBlock(final Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(final BlockState state, final Level level, final BlockPos pos,
                                 final Player player, final InteractionHand hand,
                                 final BlockHitResult hit) {
        if (level.getBlockEntity(pos) instanceof CableBusBlockEntity cableBus) {
            final IPartHost host = cableBus;
            // //@MANUAL_REVIEW: 正式实现应使用 selectPartLocal(hit.getLocation()) 得到点击面；
            // 这里先用 hit 方向兜底，仅作参考逻辑。
            final var part = host.getPart(hit.getDirection());
            if (part instanceof AEBasePart basePart && basePart.onPartActivate(player, hand, hit.getLocation())) {
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }
        return InteractionResult.PASS;
    }
}