package com.hytaleinfinite.api.world;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import java.util.List;

/**
 * Opt-in for a single storage component whose normal codec and clone retain both
 * slots and settings. The caller owns the world-thread swap and rollback. No
 * live ports or player windows transfer between instances.
 */
public interface CarriedInventory {
    /** Match the exact placed block and check slot layout on a decoded snapshot. */
    boolean validCargo(String blockId);

    /** Include every stored stack, even when automation is disabled. */
    List<ItemStack> contents();

    /** Refuse open, attached or otherwise occupied devices before mutating any slots. */
    boolean readyToLift(World world, long pos);

    /** Revoke old ports and empty the captured component before removal. */
    boolean releaseCargo(World world, long pos);
}
