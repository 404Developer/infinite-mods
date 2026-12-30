package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Separate actions for an explicit use pulse and for an occupied drop outlet. */
public final class DispensedItems {
    public enum Result { PASS, BLOCKED, USED }

    @FunctionalInterface
    public interface Action {
        /** Commit the stack change in the original slot on success. Leave it untouched on refusal. */
        Result apply(World world, long dest, Direction front, ItemContainer source, short slot, ItemStack stack);
    }

    /** Use with a dedicated output tray. A refused exchange leaves both
     * inventories and the target unchanged. */
    @FunctionalInterface
    public interface Exchange {
        Result apply(World world, long dest, Direction front, ItemContainer source, short slot,
                     ItemStack stack, ItemContainer returns);
    }

    private static final List<Exchange> EXCHANGES = new CopyOnWriteArrayList<>();

    private static final List<Action> ACTIONS = new CopyOnWriteArrayList<>();

    private static final List<Action> USE_ACTIONS = new CopyOnWriteArrayList<>();

    private DispensedItems() {}

    /** Call the returned handle on plugin shutdown. */
    public static Runnable register(Action action) {
        ACTIONS.add(action);
        return () -> ACTIONS.remove(action);
    }

    /** Only the Use program invokes these actions, even when the outlet is clear.
     * Return PASS for unknown items to preserve the normal canister, seed and drop behavior. */
    public static Runnable registerUse(Action action) {
        USE_ACTIONS.add(action);
        return () -> USE_ACTIONS.remove(action);
    }

    public static Result use(World world, long dest, Direction front, ItemContainer source, short slot) {
        return dispatch(USE_ACTIONS, world, dest, front, source, slot);
    }

    /** Programs with no return inventory never attempt an exchange. */
    public static Runnable registerExchange(Exchange action) {
        EXCHANGES.add(action);
        return () -> EXCHANGES.remove(action);
    }

    public static Result use(World world, long dest, Direction front, ItemContainer source, short slot, ItemContainer returns) {
        var handled = use(world, dest, front, source, slot);
        if (handled != Result.PASS || returns == null || returns == source) return handled;
        var stack = source.getItemStack(slot);
        for (var exchange : EXCHANGES) {
            var result = exchange.apply(world, dest, front, source, slot, stack, returns);
            if (result != Result.PASS) return result;
        }
        return Result.PASS;
    }

    public static Result apply(World world, long dest, Direction front, ItemContainer source, short slot) {
        return dispatch(ACTIONS, world, dest, front, source, slot);
    }

    private static Result dispatch(List<Action> actions, World world, long dest, Direction front, ItemContainer source, short slot) {
        if (!world.isInThread() || source == null || slot < 0 || slot >= source.getCapacity()) return Result.BLOCKED;
        var stack = source.getItemStack(slot);
        if (ItemStack.isEmpty(stack)) return Result.BLOCKED;
        for (var action : actions) {
            var result = action.apply(world, dest, front, source, slot, stack);
            if (result != Result.PASS) return result;
        }
        return Result.PASS;
    }
}
