package com.hytaleinfinite.api.interaction;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.interaction.DoorBlockUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3i;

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
        if (base == null) return null;
        var explicit = CONTROLS.get(base.getId());
        if (explicit != null) return explicit;
        // Only the game's ordinary door interactions are safe on an empty hand. Keep locks,
        // scripted doors and access-controlled variants under their own interaction chain.
        return ordinaryDoor(base) && ordinaryDoor(block) ? MachineControls::door : null;
    }

    private static boolean ordinaryDoor(BlockType type) {
        if (!type.isDoor() || type.getInteractions() == null) return false;
        var use = type.getInteractions().get(InteractionType.Use);
        return "Door".equals(use) || "Door_Horizontal".equals(use);
    }

    private static boolean door(World world, int x, int y, int z) {
        var type = Blocks.type(world, x, y, z);
        if (type == null || !ordinaryDoor(type) || Blocks.origin(world, x, y, z) != BlockPos.pack(x, y, z)) return false;
        var next = switch (Blocks.state(world, x, y, z)) {
            case "OpenDoorIn" -> "CloseDoorIn";
            case "OpenDoorOut" -> "CloseDoorOut";
            case Blocks.DEFAULT_STATE, "CloseDoorOut", "CloseDoorIn", "DoorBlocked" -> "OpenDoorOut";
            default -> null;
        };
        return next != null && type.getBlockForState(next) != null
            && DoorBlockUtils.canOpenDoor(world.getChunkStore(), new Vector3i(x, y, z), next)
            && Blocks.setState(world, x, y, z, next);
    }
}
