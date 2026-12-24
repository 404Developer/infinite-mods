package com.hytaleinfinite.api.interaction;

import com.hypixel.hytale.protocol.ChangeStateInteraction;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.interaction.DoorBlockUtils;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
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

    private static final Map<String, Control> CONTROLS = Registrations.table();

    private MachineControls() {}

    public static void register(String block, Control control) {
        if (!Registrations.add(CONTROLS, block, control)) {
            throw new IllegalArgumentException("Control already registered for " + block);
        }
    }

    @Nullable
    public static Control at(@Nullable BlockType block) {
        var base = Blocks.withoutState(block);
        if (base == null) return null;
        var explicit = CONTROLS.get(base.getId());
        if (explicit != null) return explicit;
        if (lightChange(block) != null) return MachineControls::light;
        // Only the game's ordinary door interactions are safe on an empty hand. Keep locks,
        // scripted doors and access-controlled variants under their own interaction chain.
        return ordinaryDoor(base) && ordinaryDoor(block) ? MachineControls::door : null;
    }

    /** Read only the simple on/off transition of an ordinary fixture. No scripted follow-up actions. */
    @Nullable
    public static String lightChange(@Nullable BlockType block) {
        if (block == null || block.getInteractions() == null || block.getBlockEntity() != null) return null;
        // Determine the fixture from its light and the exact interaction, including lamps
        // whose item name says nothing about their function. Stateful machines own their use.
        var base = Blocks.withoutState(block);
        if (base == null || base.getLight() == null
                || base.getBlockEntity() != null || base.getBench() != null || base.isDoor()
                || base.getExplosionConfig() != null || base.getDamageToEntities() > 0) return null;
        String use = block.getInteractions().get(InteractionType.Use);
        var root = use == null ? null : RootInteraction.getAssetMap().getAsset(use);
        if (root == null || root.getInteractionIds() == null || root.getInteractionIds().length != 1) return null;
        var interaction = Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        if (interaction == null || !(interaction.toPacket() instanceof ChangeStateInteraction change)
                || change.next >= 0 || change.failed >= 0 || change.stateChanges == null) return null;
        String state = block.isState() ? block.getCurrentInteractionState() : Blocks.DEFAULT_STATE;
        if (state == null) return null;
        String next = change.stateChanges.get(state);
        boolean turningOn = "Off".equals(state) && ("On".equals(next) || Blocks.DEFAULT_STATE.equals(next));
        boolean turningOff = (Blocks.DEFAULT_STATE.equals(state) || "On".equals(state)) && "Off".equals(next);
        if (!turningOn && !turningOff) return null;
        var after = block.getBlockForState(next);
        return after != null && after.getBlockEntity() == null && after.getBench() == null && !after.isDoor()
            && after.getExplosionConfig() == null && after.getDamageToEntities() <= 0 ? next : null;
    }

    private static boolean light(World world, int x, int y, int z) {
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || Blocks.origin(world, x, y, z) != BlockPos.pack(x, y, z)) return false;
        String next = lightChange(Blocks.type(world, x, y, z));
        return next != null && Blocks.setState(world, x, y, z, next);
    }

    /** One of the game's plain doors, trapdoors or gates, without a lock or a script of its own. */
    public static boolean ordinaryDoor(BlockType type) {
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
