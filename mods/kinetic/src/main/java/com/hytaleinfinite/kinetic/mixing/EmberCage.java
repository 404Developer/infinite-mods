package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** A lit cage changes passing air without providing recipe heat or using a burner entity. */
public final class EmberCage {
    public static final String ID = "Kinetic_Ember_Cage";
    public static final String SMOKE = "Coals";
    public static final String VEIL = "Veil";

    private EmberCage() {}

    public static boolean at(World world, int x, int y, int z) {
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        return type != null && ID.equals(type.getId());
    }

    public static boolean light(World world, int x, int y, int z, @Nullable ItemStack held) {
        if (!world.isInThread() || !at(world, x, y, z)) return false;
        String next = ItemStack.isEmpty(held) ? Blocks.DEFAULT_STATE : switch (held.getItemId()) {
            case "Ingredient_Charcoal" -> SMOKE;
            case "Ingredient_Void_Essence" -> VEIL;
            default -> null;
        };
        return next != null && !next.equals(Blocks.state(world, x, y, z))
            && Blocks.setState(world, x, y, z, next);
    }
}
