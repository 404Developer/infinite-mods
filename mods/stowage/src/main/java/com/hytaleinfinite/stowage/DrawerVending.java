package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.lang.ref.WeakReference;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** An armed Provider reserves a physical sample. Its live authority cannot travel in an item or save. */
final class DrawerVending {
    private DrawerVending() {}

    static final String REQUIRED = "Requires Creative mode and the operator supply permission.";
    private static final ItemStack PERMIT = new ItemStack(Supply.CREATIVE);

    static boolean permitted(PlayerRef player) { return Supply.permitted(PERMIT, player); }

    static final class Grant {
        private final WeakReference<PlayerRef> issuer;
        private final WeakReference<Object> placement;
        private final long pos;

        Grant(PlayerRef player, long pos, Object host) {
            issuer = new WeakReference<>(player);
            placement = new WeakReference<>(host);
            this.pos = pos;
        }

        boolean live(World world, long at, Object host) {
            if (world == null || !world.isInThread() || at != pos || host != placement.get()) return false;
            var player = issuer.get();
            var ref = player == null ? null : player.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
            var block = Blocks.type(world, x(pos), y(pos), z(pos));
            var rules = world.getGameplayConfig().getWorldConfig();
            if (block == null || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(block)
                    || !Wall.permitted(world, pos, null, player.getUuid())) return false;
            // Recheck the issuer's edit claim without firing a synthetic break event on every pipe stroke.
            if (MachinePermissions.registered()) for (var side : Direction.ALL) {
                var contact = new MachinePermissions.Contact(world, player.getUuid(), x(pos), y(pos), z(pos), side,
                    MachinePermissions.Kind.BREAK, block.getId(), block, ItemStack.EMPTY, "");
                if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return false;
            }
            return permitted(player);
        }
    }

    static String sample(Cabinet store, Cistern tank, int part) {
        if (tank != null) {
            var body = tank.body(part);
            var id = tank.sample(part);
            return body != null && body.amount() > 0 && tank.locked(part) && !id.startsWith("InfiniteXP:")
                && FluidContainers.supported(id) ? id : null;
        }
        var key = store.sample(part);
        return store.locked(part) && store.count(part) > 0 && plain(key) && store.allowsOutput(key)
            ? key.getItemId() : null;
    }

    static boolean plain(ItemStack key) {
        return Supply.accepts(PERMIT, key) && Disposal.eligible(key);
    }

    static ItemStack offer(World world, long pos, Cabinet store, DrawerUtility tool, int max) {
        if (max < 1 || tool == null || !tool.vending() || tool.grant() == null
                || !tool.grant().live(world, pos, store) || Cabinet.at(world, pos) != store || !store.available()
                || !store.fittings().contains(tool) || !tool.vendingSample().equals(sample(store, null, tool.cell()))) return null;
        var key = new ItemStack(tool.vendingSample());
        return key.withQuantity(Math.min(max, key.getItem().getMaxStack()));
    }

    static boolean liquid(World world, Cistern tank, DrawerUtility tool, String id) {
        return tool.grant() != null && tool.grant().live(world, tank.position(), tank)
            && Cistern.at(world, tank.position()) == tank && tank.fittings().contains(tool)
            && id.equals(tool.vendingSample()) && id.equals(sample(null, tank, tool.cell()));
    }
}
