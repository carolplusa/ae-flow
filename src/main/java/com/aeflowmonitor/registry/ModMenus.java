package com.aeflowmonitor.registry;

import com.aeflowmonitor.AeFlowMonitorMod;
import com.aeflowmonitor.host.FlowMonitorHost;
import com.aeflowmonitor.host.RateEmitterHost;
import com.aeflowmonitor.host.RateStateTerminalHost;
import com.aeflowmonitor.menu.ItemFlowMonitorMenu;
import com.aeflowmonitor.menu.RateEmitterMenu;
import com.aeflowmonitor.menu.RateStateTerminalMenu;
import appeng.api.parts.IPart;
import appeng.api.parts.IPartHost;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

/**
 * MenuType 注册。
 *
 * 服务端由 Part 创建菜单并写入「电缆 BlockPos + Part 方向」作为 extraData；
 * 客户端工厂先读取这一位置键并记录到菜单字段（不依赖宿主解析结果），
 * 再尝试把 BE/Part 解析为对应 Host 接口。这样快照缓存键始终一致。
 */
public final class ModMenus {

    public static final DeferredRegister<MenuType<?>> REGISTER =
            DeferredRegister.create(Registries.MENU, AeFlowMonitorMod.MOD_ID);

    public static final RegistryObject<MenuType<ItemFlowMonitorMenu>> ITEM_FLOW_MONITOR =
            REGISTER.register("item_flow_monitor",
                    () -> IForgeMenuType.create((id, inv, buf) -> {
                        final HostKey key = HostKey.from(buf);
                        final FlowMonitorHost host =
                                resolveHost(inv, key.pos, key.side, FlowMonitorHost.class);
                        return new ItemFlowMonitorMenu(id, inv, host, key.pos, key.side);
                    }));

    public static final RegistryObject<MenuType<RateStateTerminalMenu>> RATE_STATE_TERMINAL =
            REGISTER.register("rate_state_terminal",
                    () -> IForgeMenuType.create((id, inv, buf) -> {
                        final HostKey key = HostKey.from(buf);
                        final RateStateTerminalHost host =
                                resolveHost(inv, key.pos, key.side, RateStateTerminalHost.class);
                        return new RateStateTerminalMenu(id, inv, host, key.pos, key.side);
                    }));

    public static final RegistryObject<MenuType<RateEmitterMenu>> RATE_EMITTER =
            REGISTER.register("rate_emitter",
                    () -> IForgeMenuType.create((id, inv, buf) -> {
                        final HostKey key = HostKey.from(buf);
                        final RateEmitterHost host =
                                resolveHost(inv, key.pos, key.side, RateEmitterHost.class);
                        return new RateEmitterMenu(id, inv, host, key.pos, key.side);
                    }));

    private ModMenus() {
    }

    /** 网络包中的定位键：电缆方块位置 + Part 所在面。 */
    private record HostKey(BlockPos pos, Direction side) {
        static HostKey from(final FriendlyByteBuf buf) {
            if (buf == null) {
                AeFlowMonitorMod.LOGGER.warn("ModMenus: extraData buffer is null (menu opened via a path without Forge extra-data)");
                return new HostKey(BlockPos.ZERO, Direction.UP);
            }
            final int readable = buf.readableBytes();
            if (readable < 9) {
                AeFlowMonitorMod.LOGGER.warn("ModMenus: extraData too short, readable={} (expected >=9: blockpos+side)", readable);
                return new HostKey(BlockPos.ZERO, Direction.UP);
            }
            try {
                return new HostKey(buf.readBlockPos(), buf.readEnum(Direction.class));
            } catch (final Exception e) {
                AeFlowMonitorMod.LOGGER.debug("ModMenus: failed to read host key", e);
                return new HostKey(BlockPos.ZERO, Direction.UP);
            }
        }
    }

    /** 从物理宿主中解析对应 Host 接口：优先 ME-Part，其次旧 BlockEntity 外壳。 */
    private static <T> T resolveHost(final Inventory inv, final BlockPos pos,
                                     final Direction side, final Class<T> hostType) {
        if (pos == null || side == null || inv.player == null) {
            return null;
        }
        try {
            final var level = inv.player.level();
            final var be = level.getBlockEntity(pos);
            if (be instanceof IPartHost partHost) {
                final IPart part = partHost.getPart(side);
                if (part != null && hostType.isInstance(part)) {
                    return hostType.cast(part);
                }
                AeFlowMonitorMod.LOGGER.debug(
                        "ModMenus: part on side {} not instance of {} (part={})",
                        side, hostType.getSimpleName(), part);
            }
            if (be != null && hostType.isInstance(be)) {
                return hostType.cast(be);
            }
            AeFlowMonitorMod.LOGGER.debug(
                    "ModMenus: no host at {} side {} for {}",
                    pos, side, hostType.getSimpleName());
        } catch (final Exception e) {
            AeFlowMonitorMod.LOGGER.debug("ModMenus: resolveHost failed", e);
        }
        return null;
    }
}