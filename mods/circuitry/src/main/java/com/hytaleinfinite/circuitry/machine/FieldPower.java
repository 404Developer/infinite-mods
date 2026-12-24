package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import com.hytaleinfinite.circuitry.machine.FieldWork.Job;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

/** The portable battery has one canonical charged item. No other machine or setting travels this way. */
final class FieldPower {
    private FieldPower() {}

    static boolean portable(BlockType block) {
        return block != null && Batteries.HIGH_CAPACITY.equals(Blocks.withoutState(block).getId());
    }

    /** KeepEnergy labels a detached battery with its previous fitted capacity. The actual
     * transferable amount must fit the portable case even before any upgrades are reinstalled. */
    static boolean valid(BlockType block, ItemStack stack) {
        if (!portable(block) || stack.getQuantity() != 1) return false;
        var component = block.getBlockEntity();
        var schema = component.getArchetype();
        for (int i = schema.getMinIndex(); i < schema.length(); i++) {
            var type = schema.get(i);
            if (type == null || !(component.getComponent(type) instanceof Battery defaults)) continue;
            var display = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            if (display == null || display.getDescription() == null) return false;
            var fields = display.getDescription().getFormattedMessage().params;
            if (fields == null || !(fields.get("capacity") instanceof StringParamValue text) || text.value == null) return false;
            try {
                long charge = ItemEnergy.get(stack);
                long capacity = Long.parseLong(text.value.replace(",", ""));
                return charge > 0 && charge <= capacity && capacity >= defaults.getCapacity()
                    && capacity <= defaults.portableCapacity()
                    && stack.equals(ItemEnergy.with(new ItemStack(block.getId()), charge, capacity));
            } catch (NumberFormatException badLabel) {
                return false;
            }
        }
        return false;
    }

    @Nullable
    static ItemStack payload(World world, Cell cell) {
        var battery = Batteries.at(world, cell.x(), cell.y(), cell.z());
        if (battery == null || !battery.socket().isEmpty()) return null;
        long charge = battery.getAmount();
        var casing = new ItemStack(Batteries.HIGH_CAPACITY);
        if (charge == 0) return casing;
        if (charge < 0 || charge > battery.portableCapacity() || battery.capacitors() != 0
                || battery.acceptors() != 0 || battery.extenders() != 0) return null;
        for (var side : Direction.ALL) {
            int x = cell.x() + side.dx, y = cell.y() + side.dy, z = cell.z() + side.dz;
            var other = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (other == null || other.isUnknown() || EnergyLookup.find(world, x, y, z, side.opposite()) != null) return null;
        }
        return ItemEnergy.with(casing, charge, battery.getCapacity());
    }

    static boolean install(World world, Job job, FieldMachine machine, BooleanSupplier mayConnect) {
        var cell = job.at();
        var connection = job.mount().connection();
        var fitting = StockFitting.of(job.change());
        var builder = machine.builder;
        if (fitting instanceof StockFitting.Selected && (connection == null || builder == null)) return false;
        if (!PlacedBlockTracker.install(world, cell, job.change(), job.offered(), builder, job.mount().turn())) return false;
        if (connection != null) {
            // A block-add observer can still deny use of the original rail. Recheck the
            // payment, both claims and the complete mounting geometry before touching it.
            var current = Cell.read(world, cell.pos(), FieldWork.block(world, cell.pos()));
            if (current.block() != BlockType.getAssetMap().getAsset(job.change())) return true;
            boolean allowed = mayConnect.getAsBoolean();
            // Never bind or duplicate an installation moved or claimed by another system.
            if (!current.unchanged(world) || !FieldFixtures.anchor(world, current, builder)) return true;
            var mount = job.mount();
            if (allowed && mount.equals(FieldMount.placement(world, cell, current.block(), mount.front(), builder))
                    && connection.commit(world, cell.pos(), builder)) return true;
            // A lost selection or changed endpoint leaves the original rail untouched. Refund
            // only after withdrawing this pristine post without producing a second drop.
            return !Blocks.place(world, cell.x(), cell.y(), cell.z(), "air", Direction.UP);
        }
        if (DriveFixtures.candidate(job.change())) DriveFixtures.bind(world, cell, job.change(), machine.builder);
        return true;
    }

    static boolean carrying(Job job) { return "PortableBattery".equals(job.change()); }

    static boolean fits(FieldMachine machine, Job job) {
        return ContainerPort.of(machine.output()).insert(job.offered(), true) == 1;
    }

    /** Suppress native drop handling. The tray is the sole recipient of the
     * already approved payload even if an empty battery has been dropped next to the machine. */
    static int collect(World world, FieldMachine machine, Job job, FieldDrops.Tray tray) {
        var at = job.at();
        if (!fits(machine, job) || !at.unchanged(world) || !job.offered().equals(payload(world, at))) return 0;
        return FieldDrops.recover(world, machine, job, job.offered(), tray);
    }
}
