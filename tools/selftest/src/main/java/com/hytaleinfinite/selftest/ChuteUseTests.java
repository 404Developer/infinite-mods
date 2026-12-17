package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.ChuteUse;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import org.joml.Vector3i;

/** A side tap follows the real stored stack. The remaining load can always be rescued by hand. */
record ChuteUseTests(SelfTest test, World world, int x, int y, int z) {
    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) 0, ref, store);
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        bag.clear();
        visitor.stand(x + .5, y, z - 1.5);
        for (int i : new int[]{0, 2}) {
            test.place(x + i, y - 1, z, "Rock_Stone", Direction.UP);
            test.place(x + i, y, z, i == 0 ? "Kinetic_Chute" : "Kinetic_Smart_Chute", Direction.UP);
        }
        var cargo = new ItemStack("Ingredient_Bar_Copper", 9).withMetadata("Mill", Codec.INTEGER, 61);
        var plain = Chutes.at(world, x, y, z);
        var smart = Chutes.at(world, x + 2, y, z);
        smart.amount(9);
        smart.toggleExact();
        smart.sample(cargo);
        var installed = smart.sample();
        for (int i : new int[]{0, 2}) {
            var inlet = ItemLookup.find(world, x + i, y, z, Direction.UP);
            test.expect(inlet != null && inlet.insert(cargo, false) == 9, "load a marked stack over a blocked floor " + i);
        }
        test.place(x + 3, y, z, "Signals_Constant", Direction.UP);
        test.place(x - 1, y, z, "Signals_Constant", Direction.UP);
        test.later(15, () -> {
            test.expect(!plain.powered() && smart.powered(), "only a Smart Chute responds to a signal");
            for (var side : new Direction[]{Direction.EAST, Direction.NORTH, Direction.WEST, Direction.SOUTH}) {
                var tap = ItemLookup.find(world, x, y, z, side);
                test.expect(tap != null && tap.canExtract() && cargo.withQuantity(2).equals(tap.extract(2, s -> true, true))
                    && tap.extract(2, s -> false, false) == null && cargo.equals(plain.items()), "preview withdrawal from " + side);
            }
            var side = ItemLookup.find(world, x, y, z, Direction.NORTH);
            test.expect(cargo.withQuantity(3).equals(side.extract(3, s -> true, false))
                && cargo.withQuantity(6).equals(plain.items()), "a machine takes exactly three from the side");
            test.expect(retrieve(visitor, x) && plain.isEmpty() && !retrieve(visitor, x), "empty-hand F releases the remaining cargo once");
        });
        test.later(20, () -> {
            test.expect(Containers.stacks(bag).equals(java.util.List.of(cargo.withQuantity(6))), "keep the original grade in the player's hand");
            bag.clear();
            var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
            var state = new MovementStates();
            state.crouching = true;
            movement.setMovementStates(state);
            test.expect(!smart.port(Direction.WEST).canExtract() && retrieve(visitor, x + 2) && smart.isEmpty()
                && smart.amount() == 9 && smart.exact() && smart.sample().equals(installed) && installed.getItemId().equals(cargo.getItemId()), "crouch-F clears a paused load and keeps the filter");
            movement.setMovementStates(new MovementStates());
        });
        test.later(25, () -> {
            test.expect(Containers.stacks(bag).equals(java.util.List.of(cargo)), "one complete Smart Chute load reaches the player");
            bag.clear();
            test.expect(Chutes.cover(world, x, y, z, Chute.Cover.WINDOW)
                && Chutes.cover(world, x + 2, y, z, Chute.Cover.WINDOW), "open both inspection windows");
            test.expect(plain.port(Direction.UP).insert(cargo, false) == 9, "send cargo into the window");
        });
        test.later(30, () -> {
            test.expect("Window".equals(Blocks.state(world, x, y, z))
                && "PausedWindow".equals(Blocks.state(world, x + 2, y, z))
                && Chutes.shown(world, x, y, z).size() == 1 && cargo.getItemId().equals(Chutes.shown(world, x, y, z).getFirst().getItemId()),
                "a real stack shows behind the open sides and a paused gate keeps its own indicator");
            var sample = new ItemStack("Kinetic_Steel_Casing", 3);
            bar.getInventory().setItemStackForSlot((short) 0, sample);
            test.expect(retrieve(visitor, x) && retrieve(visitor, x + 2) && sample.equals(bar.getInventory().getItemStack((short) 0)),
                "fit both steel casings without consuming the sample");
        });
        test.later(35, () -> {
            test.expect("Steel".equals(Blocks.state(world, x, y, z))
                && "PausedSteel".equals(Blocks.state(world, x + 2, y, z))
                && Chutes.shown(world, x, y, z).isEmpty() && ((Chute) plain.clone()).cover() == Chute.Cover.STEEL,
                "steel closes the window and survives a copy");
            test.expect(!plain.port(Direction.EAST).canInsert() && !plain.port(Direction.WEST).canExtract()
                && plain.port(Direction.UP).canInsert() && cargo.equals(plain.port(Direction.DOWN).extract(64, s -> true, true)),
                "a steel case seals both side directions without losing the vertical load");
            test.expect(Chutes.cover(world, x, y, z, Chute.Cover.OPEN) && cargo.equals(plain.port(Direction.SOUTH).extract(64, s -> true, false)),
                "removing the casing opens the sides again");
            bag.clear();
            then.run();
        });
    }

    private boolean retrieve(PretendPlayer visitor, int bx) {
        var ref = visitor.ref().getReference();
        boolean[] taken = new boolean[1];
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (chunk.getReferenceTo(i).equals(ref)) {
                var manager = buffer.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, buffer);
                taken[0] = ChuteUse.use(world, buffer, context, context.getHeldItem(), new Vector3i(bx, y, z));
            }
        });
        return taken[0];
    }
}
