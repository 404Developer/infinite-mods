package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.RotaryStock;
import java.util.List;
import java.util.Set;

/** A wrench fits or removes the end of the axle on the face being pointed at. */
public final class EnclosedDrives {
    private EnclosedDrives() {}

    private static final Set<String> PARTS = Set.of("Kinetic_Shaft", "Kinetic_Cogwheel", "Kinetic_Large_Cogwheel",
        "Kinetic_Gearbox", "Kinetic_Encased_Shaft", "Kinetic_Encased_Cogwheel", "Kinetic_Encased_Large_Cogwheel",
        "Kinetic_Flywheel", "Kinetic_Clutch", "Kinetic_Gearshift", "Kinetic_Speed_Gauge", "Kinetic_Stress_Gauge");

    public static boolean transmission(BlockType type) {
        var base = Blocks.withoutState(type);
        return base != null && PARTS.contains(base.getId());
    }

    public static void setup() {
        // Axle caps, cases and lever positions live in the rotated block state.
        // KineticSystem disconnects the old cells and solves the new neighbours.
        for (String part : PARTS) {
            BlockMotion.registerRebuildable(part);
            KineticBlock.registerStock(part, Bonds::detached);
        }
        RotaryStock.setup();
        GearAxles.registerCover("Kinetic_Shaft");
        GearAxles.registerCover("Kinetic_Cogwheel");
        GearAxles.registerCover("Kinetic_Large_Cogwheel");
        GearAxles.register("Kinetic_Encased_Cogwheel");
        GearAxles.register("Kinetic_Encased_Large_Cogwheel");
        Inspector.register(EnclosedDrives::inspect);
        WrenchInteraction.register((world, buffer, player, block) -> {
            var type = Blocks.type(world, block.x, block.y, block.z);
            var motion = buffer.getComponent(player, com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent.getComponentType());
            if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) return false;
            if (GearAxles.of(type) == GearAxles.FIXED) {
                return false;
            }
            BlockHit hit = BlockHit.of(world, buffer, player, block);
            return hit != null && toggle(world, block.x, block.y, block.z, hit.face());
        });
    }

    public static boolean toggle(World world, int x, int y, int z, Direction face) {
        BlockType type = Blocks.type(world, x, y, z);
        GearAxles axles = GearAxles.of(type);
        KineticBlock block = KineticBlock.of(type);
        if (axles == GearAxles.FIXED || block == null) {
            return false;
        }
        Direction front = block.front(Blocks.rotation(world, x, y, z));
        if (front == null || face.axis() != front.axis()) {
            return false;
        }
        GearAxles next = axles.toggle(face == front);
        String reverse = KineticAnimation.REVERSE_STATE;
        String state = (Blocks.state(world, x, y, z).startsWith(reverse) ? reverse : "")
            + GearAxles.fitting(type) + next.variant();
        if (!Blocks.setState(world, x, y, z, state.isEmpty() ? Blocks.DEFAULT_STATE : state)) {
            return false;
        }
        KineticNetworks.of(world).controlChanged(x, y, z);
        ShiftInteraction.sound(world, x, y, z, next.allows(face == front));
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        BlockType type = Blocks.type(world, x, y, z);
        GearAxles axles = GearAxles.of(type);
        if (GearAxles.fitted(type)) {
            var style = GearAxles.fitting(type).substring("Fitted".length());
            String finish = style.startsWith("Girder_") ? style.split("_")[1] + " girder"
                : style.startsWith("Bracket_") ? style.substring("Bracket_".length()) + " bracket"
                : (style.isEmpty() ? "Riveted" : style) + " cover";
            lines.add(finish + " · Crouch and wrench to remove");
        }
        if (axles == GearAxles.FIXED) {
            return;
        }
        KineticBlock block = KineticBlock.of(type);
        Direction front = block == null ? null : block.front(Blocks.rotation(world, x, y, z));
        if (front != null) {
            lines.add("Axle " + front + (axles.allows(true) ? " open" : " capped")
                + " · " + front.opposite() + (axles.allows(false) ? " open" : " capped"));
        }
    }
}
