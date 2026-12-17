package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

record ArmRouteTests(SelfTest test, World world, int x, int y, int z) {
    private static final ItemStack ARM = new ItemStack(Handling.ARM);

    private void look(PretendPlayer visitor, int dx, boolean sneak) {
        visitor.stand(x + dx + .5, y + 2, z + .5);
        var ref = visitor.ref().getReference();
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        var down = new Rotation3f();
        down.setPitch((float) (-Math.PI / 2));
        head.setRotation(down);
        if (head.getDirection().y > -.99) {
            down.setPitch((float) (Math.PI / 2));
            head.setRotation(down);
        }
        var motion = new MovementStates();
        motion.crouching = sneak;
        ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType()).setMovementStates(motion);
    }

    private PlaceBlockEvent place(PretendPlayer visitor, int dx, boolean mark) {
        look(visitor, dx, mark);
        var ref = visitor.ref().getReference();
        var event = new PlaceBlockEvent(world.getChunkStore(), ARM, new Vector3i(x + dx, y + (mark ? 1 : 0), z), RotationTuple.NONE);
        ref.getStore().invoke(ref, event);
        return event;
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) 0, ref, store);
        bar.getInventory().setItemStackForSlot((short) 0, ARM);
        test.place(x, y - 1, z, "Kinetic_Creative_Motor", UP);
        test.place(x + 2, y - 1, z, "Rock_Stone", UP);
        for (int dx : new int[]{-3, 1, 3}) test.place(x + dx, y, z, "Kinetic_Depot", UP);
        test.expect(place(visitor, -3, true).isCancelled() && place(visitor, 3, true).isCancelled()
            && place(visitor, 3, true).isCancelled() && ARM.equals(bar.getInventory().getItemStack((short) 0)),
            "draft a remote pickup and delivery without consuming the arm");
        test.expect(place(visitor, 1, true).isCancelled(), "mark another input");
        look(visitor, 1, false);
        var spare = new Vector3i(x + 1, y, z);
        var type = Blocks.type(world, spare.x, y, z);
        var damage = new DamageBlockEvent(world.getChunkStore(), ARM, spare, type, 0, 1);
        store.invoke(ref, damage);
        test.expect(damage.isCancelled(), "a left-click removes the mark without damaging that depot");
        test.expect(place(visitor, 1, true).isCancelled(), "mark the spare again");
        look(visitor, 1, false);
        var strike = new BreakBlockEvent(world.getChunkStore(), ARM, spare, type);
        store.invoke(ref, strike);
        test.expect(strike.isCancelled(), "an instant break also removes only the mark");
        test.expect(place(visitor, 2, false).isCancelled(), "a target five blocks away prevents placement");
        visitor.forgetParticles();
        int delay = world.getTps() / 2 + 5;
        test.later(delay, () -> {
            test.expect(visitor.particles().stream().anyMatch(s -> s.startsWith("Infinite_Outline_In_The_Way ")),
                "show an unreachable pickup in red");
            place(visitor, 0, false).setCancelled(true);
            visitor.forgetParticles();
        });
        test.later(2 * delay, () -> {
            test.expect(both(visitor), "pickup and delivery previews survive cancelled placement");
            var event = place(visitor, 0, false);
            test.expect(!event.isCancelled() && Blocks.place(world, x, y, z, Handling.ARM, event.getRotation()),
                "place the arm within reach of both ports");
            visitor.forgetParticles();
            bar.getInventory().setItemStackForSlot((short) 0, new ItemStack(WrenchInteraction.ID));
        });
        test.later(3 * delay, () -> {
            var unit = HandlingUnit.at(world, x, y, z);
            test.expect(unit != null && unit.pickupCount() == 1 && unit.deliveryCount() == 1
                && unit.inputs() == 0 && unit.outputs() == 0 && both(visitor), "wrench outlines the installed route and no default ports remain");
            test.place(x - 3, y + 1, z, "Rock_Stone", UP);
            test.place(x + 3, y + 1, z, "Rock_Stone", UP);
            var sticks = new ItemStack("Ingredient_Stick", 8);
            var input = ItemLookup.find(world, x - 3, y, z, UP);
            var output = ItemLookup.find(world, x + 3, y, z, UP);
            if (!test.expect(input != null && output != null && input.insert(sticks, false) == 8, "load the selected pickup")) {
                then.run();
                return;
            }
            KineticSource.set(world, x, y - 1, z, 128);
            test.when(() -> sticks.equals(output.extract(64, s -> true, true)), 130, () -> {
                test.expect(sticks.equals(output.extract(64, s -> true, false)) && input.extract(64, s -> true, true) == null,
                    "the chosen route moves one whole stack between covered depots");
                bar.getInventory().clear();
                then.run();
            });
        });
    }

    private boolean both(PretendPlayer visitor) {
        return visitor.particles().stream().anyMatch(s -> s.startsWith("Kinetic_Blueprint_Outline "))
            && visitor.particles().stream().anyMatch(s -> s.startsWith("Kinetic_Outline_Shaft "));
    }
}
