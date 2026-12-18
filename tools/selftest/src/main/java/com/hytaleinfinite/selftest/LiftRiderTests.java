package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import org.joml.Vector3d;

/** An occupied three-wide elevator with a real chicken and a dropped stack. */
final class LiftRiderTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Ref<EntityStore> chicken, stack;
    private final ItemStack cargo = new ItemStack("Ingredient_Bar_Copper", 7);

    LiftRiderTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private void clear() {
        for (int i = -4; i <= 4; i++) for (int k = -2; k <= 2; k++) for (int h = -1; h <= 8; h++) {
            Blocks.place(world, x + i, y + h, z + k, "air", RotationTuple.NONE);
        }
    }

    private void build() {
        for (int dx = -3; dx <= 3; dx++) for (int dz = -1; dz <= 1; dz++) {
            test.place(x + dx, y - 1, z + dz, dx == 0 && dz == 0 ? Elevators.CONTROLS : Elevators.PLATFORM, Direction.UP);
        }
        test.place(x, y + 8, z, Elevators.PULLEY, Direction.UP);
        test.place(x - 1, y + 8, z, "Kinetic_Creative_Motor", Direction.EAST);
        test.place(x + 3, y, z, Elevators.GATE, Direction.EAST);
        test.place(x + 3, y + 1, z, Elevators.GATE, Direction.EAST);
        test.place(x + 4, y, z, Elevators.CONTACT, Direction.UP);
        test.place(x + 4, y + 5, z, Elevators.CONTACT, Direction.UP);
        KineticSource.set(world, x - 1, y + 8, z, 128);
    }

    private void board() {
        var store = world.getEntityStore().getStore();
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x - 2.5, y + .01, z + .5), new Rotation3f());
        chicken = bird == null ? null : bird.first();
        stack = DroppedItems.spawn(world, new Vector3d(x + 3.5, y + .15, z + 1.5), new Vector3d(), cargo);
        test.expect(chicken != null && chicken.isValid() && stack != null && stack.isValid(), "load an animal and loose items on the deck");
    }

    private double height(Ref<EntityStore> ref) {
        return ref == null || !ref.isValid() ? -1 : ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition().y;
    }

    private boolean gate(int h, boolean open) {
        for (int i = 0; i < 2; i++) {
            var type = Blocks.withoutState(Blocks.type(world, x + 3, y + h + i, z));
            if (type == null || !Elevators.GATE.equals(type.getId())
                || open != "Open".equals(Blocks.state(world, x + 3, y + h + i, z))) return false;
        }
        return true;
    }

    void schedule() {
        test.step(2, this::clear);
        test.step(8, this::build);
        test.step(18, this::board);
        test.step(24, () -> {
            test.expect(gate(0, true), "a double gate on the outermost panel opens before departure");
            Elevators.use(world, x + 4, y + 5, z, false);
        });
        test.step(24 + 3 * world.getTps() / 4, () -> {
            var lift = Elevator.at(world, x, y + 8, z);
            test.expect(gate(Math.floorDiv(lift.step() - 1, Elevator.STEPS) - y + 1, false),
                "both gates stay closed while their edge panel moves");
            test.expect(lift.height() > y + .3 && Math.abs(height(chicken) - lift.height()) < .15
                && Math.abs(height(stack) - lift.height()) < .35, "both riders follow a moving deck · " + lift.height()
                + " · chicken " + height(chicken) + " · cargo " + height(stack) + " · " + lift.status());
        });
        test.step(24 + 2 * world.getTps(), () -> test.when(() -> gate(5, true), world.getTps(), () -> {
            var lift = Elevator.at(world, x, y + 8, z);
            test.expect(gate(5, true) && Blocks.type(world, x + 3, y, z) == com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY,
                "the far gate opens at its destination and leaves no lower copy");
            test.expect(lift.floor() == 2 && Math.abs(height(chicken) - y - 5) < .2 && Math.abs(height(stack) - y - 5) < .35
                && cargo.equals(stack.getStore().getComponent(stack, ItemComponent.getComponentType()).getItemStack()),
                "the whole stack and animal reach the upper stop · " + lift.status() + " · " + height(chicken) + " · " + height(stack));
            if (chicken != null && chicken.isValid()) chicken.getStore().removeEntity(chicken, RemoveReason.REMOVE);
            if (stack != null && stack.isValid()) stack.getStore().removeEntity(stack, RemoveReason.REMOVE);
        }));
        test.step(30 + 3 * world.getTps(), this::clear);
    }
}
