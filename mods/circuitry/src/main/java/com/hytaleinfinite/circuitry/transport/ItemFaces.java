package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A controller's opt-in item routing. Older saves keep their separate loading and collection faces. */
public final class ItemFaces {
    @Nullable private final UUID operator;
    private boolean checking;

    public ItemFaces(@Nullable UUID operator) { this.operator = operator; }
    @Nullable public UUID operator() { return operator; }
    public boolean all() { return operator != null; }
    public ItemFaces next(@Nonnull UUID user) { return new ItemFaces(all() ? null : user); }

    public interface Controller extends ItemPorts {
        ItemFaces itemFaces();
        boolean changeFaces(ItemFaces shown, UUID user);
        boolean installed(World world, int x, int y, int z);

        @Override @Nullable
        default ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
            var mode = itemFaces();
            var port = port(side);
            if (port == null || !mode.all()) return port;
            long base = BlockPos.pack(x, y, z);
            long[] parts = Assemblies.parts(world, base);
            return new Checked(port, () -> mode == itemFaces()
                && mode.permitted(world, x, y, z, side)
                && mode == itemFaces() && installed(world, x, y, z)
                && Assemblies.parts(world, base) == parts && Assemblies.isReady(world, x, y, z));
        }
    }

    /** A handle remembers the exact setting, even if the player switches away and back. */
    public ItemPort bind(Controller host, ItemPort port) {
        return new Checked(port, () -> this == host.itemFaces() && !checking);
    }

    private boolean permitted(World world, int x, int y, int z, @Nullable Direction side) {
        if (checking || !world.isAlive() || !world.isInThread()) return false;
        if (!MachinePermissions.registered()) return true;
        var target = Blocks.type(world, x, y, z);
        var block = Blocks.withoutState(target);
        if (block == null || block.isUnknown()) return false;
        checking = true;
        try {
            return MachinePermissions.check(new MachinePermissions.Contact(world, operator, x, y, z,
                side == null ? Direction.DOWN : side.opposite(), MachinePermissions.Kind.USE,
                block.getId(), target, ItemStack.EMPTY, "")) != MachinePermissions.Decision.DENY;
        } finally {
            checking = false;
        }
    }

    private record Checked(ItemPort port, BooleanSupplier current) implements ItemPort {
        @Override public boolean canInsert() { return current.getAsBoolean() && port.canInsert(); }
        @Override public boolean canExtract() { return current.getAsBoolean() && port.canExtract(); }
        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
            return current.getAsBoolean() ? port.insert(stack, simulate) : 0;
        }
        @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
            return current.getAsBoolean() && port.canInsertAll(stacks);
        }
        @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return current.getAsBoolean() ? port.extract(max,
                stack -> current.getAsBoolean() && filter.test(stack) && current.getAsBoolean(), simulate) : null;
        }
        @Override @Nonnull public ItemPort outputsOnly() {
            var products = port.outputsOnly();
            return products == port ? this : new Checked(products, current);
        }
    }
}
