package com.hytaleinfinite.api.interaction;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** Physical controls which explicitly accept an empty mechanical hand. Never dispatch a player's
 * general Use chain, inventory interactions, configuration pages, or administrative commands. */
public final class MachineControls {
    @FunctionalInterface
    public interface Control {
        boolean press(World world, int x, int y, int z);
    }

    private static final Map<String, Control> CONTROLS = new HashMap<>();

    private MachineControls() {}

    public static void register(String block, Control control) {
        if (CONTROLS.putIfAbsent(block, control) != null) {
            throw new IllegalArgumentException("Control already registered for " + block);
        }
    }

    @Nullable
    public static Control at(@Nullable BlockType block) {
        var base = Blocks.withoutState(block);
        return base == null ? null : CONTROLS.get(base.getId());
    }
}
