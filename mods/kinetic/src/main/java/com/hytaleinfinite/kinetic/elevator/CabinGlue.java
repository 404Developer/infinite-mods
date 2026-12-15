package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The deck defines the glue boundary. Shaft walls, landings and the winding drum stay fixed. */
public final class CabinGlue extends BlockInteraction {
    public static final String ID = "Kinetic_JoinCabin";
    public static final String ITEM = "Kinetic_Cabin_Glue";
    public static final BuilderCodec<CabinGlue> CODEC = BuilderCodec
        .builder(CabinGlue.class, CabinGlue::new, SimpleBlockInteraction.CODEC)
        .documentation("Join the walls and roof above a parked elevator floor. Crouch to release them.").build();
    private static final int WRONG = -1, MOVING = -2, UNSAFE = -3, FLOATING = -4, EMPTY = -5;

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        var hand = context.getHeldItemContainer();
        int slot = context.getHeldItemSlot();
        if (ref == null || hand == null || slot < 0 || slot >= hand.getCapacity() || ItemStack.isEmpty(held)
            || !ITEM.equals(held.getItemId()) || !held.equals(hand.getItemStack((short) slot))) return false;
        PlayerRef player = buffer.getComponent(ref, PlayerRef.getComponentType());
        var transform = buffer.getComponent(ref, TransformComponent.getComponentType());
        var center = new Vector3d(block.x + .5, block.y + .5, block.z + .5);
        if (player == null || transform == null || !(transform.getPosition().distanceSquared(center) <= 64)) return false;
        var movement = buffer.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean remove = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        long pos = BlockPos.pack(block.x, block.y, block.z);
        int result = apply(world, pos, remove);
        String key = switch (result) {
            case WRONG -> "controls";
            case MOVING -> "park";
            case UNSAFE -> "clear";
            case FLOATING -> "support";
            case EMPTY -> "empty";
            case 0 -> "released";
            default -> "joined";
        };
        player.sendMessage(Message.translation("kinetic.glue." + key).param("count", result));
        if (result < 0) return false;
        Elevators.sound(world, pos, remove ? "SFX_Kinetic_Toolbox_Open" : "SFX_Kinetic_Grip");
        for (int mask = glued(world, pos); mask != 0; mask &= mask - 1) {
            int bit = Integer.numberOfTrailingZeros(mask);
            var mark = new Vector3d(center).add(bit % 3 - 1, 1 + bit / 9, bit / 3 % 3 - 1);
            ParticleUtil.spawnParticleEffect("Kinetic_Blueprint_Outline", mark, List.of(ref), buffer);
        }
        return true;
    }

    public static int glued(World world, long controls) {
        var stop = ElevatorStop.at(world, controls);
        return stop == null ? 0 : stop.glue;
    }

    /** Return joined count, zero for release or a negative refusal. Failed edits preserve the previous bonds. */
    public static int apply(World world, long controls, boolean remove) {
        if (!world.isInThread() || !Elevators.CONTROLS.equals(Elevators.id(world, controls))) return WRONG;
        ElevatorStop panel = ElevatorStop.at(world, controls);
        if (panel == null || panel.carrier != ElevatorStop.NONE
            || Elevators.state(world, controls).startsWith("Sliding")) return MOVING;
        var drive = Elevators.at(world, panel.link);
        if (drive != null && drive.locked != 0) return MOVING;
        int mask = 0;
        if (!remove) {
            ElevatorDeck deck = ElevatorDeck.find(world, panel.link, controls);
            if (deck == null) return UNSAFE;
            for (int bit = 0; bit < 27; bit++) {
                int cell = bit % 9;
                if ((deck.mask() & (1 << cell)) == 0) continue;
                long pos = BlockPos.offset(ElevatorDeck.panel(controls, cell), 0, bit / 9 + 1, 0);
                var block = Elevators.type(world, pos);
                if (block == BlockType.EMPTY) continue;
                if (block == null || cell == 4 && bit < 18 || ElevatorDeck.ANCHOR.equals(block.getId()) != (bit == 22)
                    || !ElevatorCabin.movable(world, pos)) return UNSAFE;
                mask |= 1 << bit;
            }
            if (mask == 0) return EMPTY;
            if (ElevatorCabin.connected(mask, mask) != mask) return FLOATING;
        }
        panel.glue = mask;
        Elevators.dirty(world, controls);
        return Integer.bitCount(mask);
    }
}
