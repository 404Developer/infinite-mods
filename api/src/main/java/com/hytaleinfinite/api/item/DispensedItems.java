package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Optional item actions at an occupied dispenser outlet. Ordinary open-air drops remain unchanged. */
public final class DispensedItems {
    public enum Result { PASS, BLOCKED, USED }

    @FunctionalInterface
    public interface Action {
        /** A successful action must consume the original slot itself. Leave it untouched on refusal. */
        Result apply(World world, long dest, Direction front, ItemContainer source, short slot, ItemStack stack);
    }

    private static final List<Action> ACTIONS = new CopyOnWriteArrayList<>();

    private DispensedItems() {}

    /** Call the returned handle on plugin shutdown. */
    public static Runnable register(Action action) {
        ACTIONS.add(action);
        return () -> ACTIONS.remove(action);
    }

    public static Result apply(World world, long dest, Direction front, ItemContainer source, short slot) {
        if (!world.isInThread() || source == null || slot < 0 || slot >= source.getCapacity()) return Result.BLOCKED;
        var stack = source.getItemStack(slot);
        if (ItemStack.isEmpty(stack)) return Result.BLOCKED;
        for (var action : ACTIONS) {
            var result = action.apply(world, dest, front, source, slot, stack);
            if (result != Result.PASS) return result;
        }
        return Result.PASS;
    }
}
