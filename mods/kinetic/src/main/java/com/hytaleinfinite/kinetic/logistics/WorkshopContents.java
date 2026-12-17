package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import java.util.function.Consumer;

/** Inspect visible stock, including stacks reserved by a working machine. Never extract or roll loot. */
public final class WorkshopContents {
    private WorkshopContents() {}

    public static boolean visit(World world, int x, int y, int z, Direction side, Consumer<ItemStack> see) {
        var chain = ChainNode.at(world, x, y, z);
        if (chain != null) {
            if (chain.station()) {
                chain.received().forEach(see);
                chain.pending().forEach(see);
            } else {
                for (var load : chain.loads()) see.accept(load.cargo());
            }
            return true;
        }
        var basin = Basins.at(world, x, y, z);
        if (basin != null) {
            basin.contents().forEach(see);
            return true;
        }
        var crafter = MechanicalCrafter.at(world, x, y, z);
        if (crafter != null) {
            if (!ItemStack.isEmpty(crafter.item())) see.accept(crafter.item());
            return true;
        }
        var box = Toolbox.at(world, x, y, z);
        if (box != null) {
            box.contents().forEach(see);
            return true;
        }
        if (Handling.visitPad(world, x, y, z, see)) return true;
        var open = ItemLookup.open(world, x, y, z);
        if (open != null) {
            for (var load : open.lying()) see.accept(load.stack());
            return true;
        }
        var port = ItemLookup.find(world, x, y, z, side);
        if (port == null || !port.canExtract()) return false;
        // Refuse each candidate in a simulated request to continue into every offered slot.
        port.extract(1, stack -> {
            see.accept(stack);
            return false;
        }, true);
        return true;
    }
}
