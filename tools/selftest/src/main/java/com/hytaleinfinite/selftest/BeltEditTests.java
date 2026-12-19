package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GateInteraction;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.gadgets.BeltTools;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import java.util.ArrayList;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Check the preview sent to a builder before and after a route changes in the world. */
record BeltEditTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String CLEAR = "Kinetic_Belt_Route";
    private static final String STOP = "Kinetic_Belt_Blocked";

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) 0, ref, store);
        bar.getInventory().setItemStackForSlot((short) 0, new ItemStack(BeltBuilder.ITEM, 3));
        for (int i = 0; i <= 5; i++) {
            test.place(x, y, z + i, i == 0 || i == 5 ? SHAFT : "air", Direction.EAST);
        }
        player.stand(x + 4.5, y, z + 5.5);
        var eye = BlockHit.eye(store, ref);
        store.getComponent(ref, HeadRotation.getComponentType()).setRotation(
            Rotation3f.lookAt(eye, new Vector3d(x + .5, y + .5, z + 5.5)));
        player.forgetParticles();
        test.expect(BeltBuilder.click(world, player.ref(), false, new Vector3i(x, y, z), key -> {})
            == BeltBuilder.Click.CHOSEN, "choose the first preview shaft");
        test.later(8, () -> {
            test.expect(markers(player, CLEAR) == 5 && markers(player, STOP) == 0, "green route reaches the other shaft");
            test.place(x, y, z + 2, "Rock_Stone", Direction.UP);
        });
        test.later(16, () -> {
            test.expect(markers(player, STOP) == 5 && markers(player, CLEAR) == 0, "a new obstruction redraws the path in red");
            test.place(x, y, z + 2, "air", Direction.UP);
        });
        test.later(24, () -> {
            test.expect(markers(player, CLEAR) == 5 && markers(player, STOP) == 0, "clearing the path restores the valid route");
            BeltBuilder.click(world, player.ref(), true, new Vector3i(x, y, z), key -> {});
        });
        test.later(30, () -> {
            test.expect(markers(player, CLEAR) == 0 && markers(player, STOP) == 0, "cancelling removes all the route markers");
            changes(player, then);
        });
    }

    private Vector3i here(int i) { return new Vector3i(x, y, z + i); }

    private boolean part(int i, Belt.Kind kind, int index, int length) {
        var b = Belts.at(world, x, y, z + i);
        return b != null && b.index() == index && b.kind() == kind && b.length() == length;
    }

    private static int count(ItemContainer stock, String id) {
        int result = 0;
        for (short slot = 0; slot < stock.getCapacity(); slot++) {
            var s = stock.getItemStack(slot);
            if (!ItemStack.isEmpty(s) && id.equals(s.getItemId())) result += s.getQuantity();
        }
        return result;
    }

    private void click(PretendPlayer player, int i, boolean extend) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) (extend ? 0 : 1), ref, store);
        player.stand(x + .5, y + 1, z + i + .5);
        boolean ok = extend ? BeltBuilder.click(world, player.ref(), false, here(i), key -> {}) == BeltBuilder.Click.EDIT
            : Gadgets.use(world, player.ref(), here(i), true);
        test.expect(ok, (extend ? "belt" : "wrench") + " action at " + i);
    }

    private void changes(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        var stock = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        stock.clear();
        stock.setItemStackForSlot((short) 0, new ItemStack(BeltBuilder.ITEM, 3));
        stock.setItemStackForSlot((short) 1, new ItemStack("Infinite_Wrench"));
        var cargo = new ItemStack("Ingredient_Bar_Copper", 7);
        for (int i = -2; i <= 10; i++) if (i != 0 && i != 5) test.place(x, y, z + i, i == 7 || i == 9 ? SHAFT : "air", Direction.EAST);
        BeltBuilder.build(world, BeltBuilder.plan(world, here(0), here(5)));
        BeltBuilder.build(world, BeltBuilder.plan(world, here(9), here(7)));
        test.expect(Belts.use(world, x, y, z + 8, cargo, new ArrayList<>()) == 7, "load the backwards belt");
        // Preserve the actual sub-block offset of a hand-fed stack when the run turns around.
        double projected = 10 - Belts.places(world, x, y, z + 9).getFirst();
        click(player, 5, true);
        test.later(5, () -> {
            test.expect(part(5, Belt.Kind.MIDDLE, 5, 7) && part(6, Belt.Kind.END, 6, 7)
                && count(stock, BeltBuilder.ITEM) == 3, "slide the end into air without creating a shaft or spending a spare belt");
            click(player, 6, true);
        });
        test.later(10, () -> {
            test.expect(part(6, Belt.Kind.PULLEY, 6, 10) && part(7, Belt.Kind.PULLEY, 7, 10) && part(9, Belt.Kind.END, 9, 10)
                && count(stock, BeltBuilder.ITEM) == 4, "join a backwards run, retaining both shafts and refunding one belt · " + count(stock, BeltBuilder.ITEM)
                + " belts, length " + Belts.at(world, x, y, z).length());
            test.expect(Belts.things(world, x, y, z).equals(java.util.List.of(cargo))
                && Belts.places(world, x, y, z).equals(java.util.List.of(projected)), "the cargo stays on the same block after a reversal " + Belts.places(world, x, y, z));
            click(player, 3, false);
        });
        test.later(15, () -> {
            test.expect(part(3, Belt.Kind.MIDDLE, 3, 10) && count(stock, BeltBuilder.ITEM) == 4, "missing shafts refuse a split without charging");
            stock.setItemStackForSlot((short) 2, new ItemStack(SHAFT, 2));
            click(player, 3, false);
        });
        test.later(20, () -> {
            test.expect(part(3, Belt.Kind.END, 3, 4) && part(4, Belt.Kind.START, 0, 6)
                && count(stock, BeltBuilder.ITEM) == 3 && count(stock, SHAFT) == 0, "split into two runs using exactly a belt and two shafts");
            test.expect(Belts.things(world, x, y, z).isEmpty() && Belts.things(world, x, y, z + 4).equals(java.util.List.of(cargo))
                && Belts.places(world, x, y, z + 4).equals(java.util.List.of(projected - 4)), "only the second run owns the original stack");
            click(player, 0, false);
        });
        test.later(25, () -> {
            test.expect(part(1, Belt.Kind.START, 0, 3) && Blocks.type(world, x, y, z) == BlockType.EMPTY, "shorten the start by sliding the pulley in");
            test.place(x, y, z, "Rock_Stone", Direction.UP);
            click(player, 1, true);
        });
        test.later(30, () -> {
            test.expect(part(1, Belt.Kind.START, 0, 3) && Blocks.type(world, x, y, z).getId().equals("Rock_Stone"), "the start cannot grow through a wall");
            test.place(x, y, z, SHAFT, Direction.EAST);
            click(player, 1, true);
        });
        test.later(35, () -> {
            test.expect(part(0, Belt.Kind.START, 0, 4) && part(1, Belt.Kind.PULLEY, 1, 4), "extend onto a spare shaft at the start");
            click(player, 0, false);
        });
        test.later(40, () -> {
            test.expect(Blocks.withoutState(Blocks.type(world, x, y, z)).getId().equals(SHAFT)
                && part(1, Belt.Kind.START, 0, 3), "shortening onto an existing pulley leaves the old shaft in place");
            click(player, 3, false);
        });
        test.later(45, () -> {
            test.expect(part(2, Belt.Kind.END, 1, 2), "a belt may be two blocks long");
            click(player, 2, false);
        });
        test.later(50, () -> {
            test.expect(Blocks.withoutState(Blocks.type(world, x, y, z + 1)).getId().equals(SHAFT)
                    && Blocks.withoutState(Blocks.type(world, x, y, z + 2)).getId().equals(SHAFT)
                    && count(stock, BeltBuilder.ITEM) == 4, "return the shortest belt and leave its two shafts");
            click(player, 9, false);
        });
        test.later(55, () -> {
            test.expect(part(8, Belt.Kind.END, 4, 5), "shorten an empty end up to the loaded block");
            click(player, 8, false);
        });
        test.later(60, () -> {
            test.expect(part(8, Belt.Kind.END, 4, 5) && Belts.things(world, x, y, z + 4).equals(java.util.List.of(cargo)),
                "a loaded end cannot be removed from under a stack");
            player.stand(x + .5, y + 1, z + 6.5);
            store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).setActiveSlot((byte) 0, ref, store);
            var wool = new ItemStack("Cloth_Block_Wool_Blue_Light", 5);
            stock.setItemStackForSlot((short) 0, wool);
            test.expect(BeltTools.decorate(world, player.ref(), here(6), wool), "use wool on a loaded belt");
        });
        test.later(65, () -> {
            for (int i = 4; i <= 8; i++) test.expect(Blocks.state(world, x, y, z + i).endsWith("TintBlueLight"),
                "wool colours every installed belt shape at " + i);
            test.expect(Belts.things(world, x, y, z + 4).equals(java.util.List.of(cargo))
                && count(stock, "Cloth_Block_Wool_Blue_Light") == 5, "colour keeps cargo and the wool sample");
            test.expect(BeltBuilder.setShaft(world, x, y, z + 5, true)
                && Blocks.state(world, x, y, z + 5).endsWith("TintBlueLight"), "a new pulley keeps its belt colour");
            stock.setItemStackForSlot((short) 0, new ItemStack(BeltBuilder.ITEM, 2));
            click(player, 8, true);
        });
        test.later(70, () -> {
            test.expect(part(9, Belt.Kind.END, 5, 6) && Blocks.state(world, x, y, z + 9).endsWith("TintBlueLight"),
                "the new end matches the old tread after an extension");
            var water = new ItemStack("Infinite_Canister_Water");
            stock.setItemStackForSlot((short) 0, water);
            test.expect(BeltTools.decorate(world, player.ref(), here(8), water), "rinse a dyed belt with water");
        });
        test.later(75, () -> {
            for (int i = 4; i <= 9; i++) test.expect(!Blocks.state(world, x, y, z + i).contains("Tint"),
                "the original tread returns at " + i);
            test.expect(Belts.things(world, x, y, z + 4).equals(java.util.List.of(cargo))
                && count(stock, "Infinite_Canister_Water") == 1, "washing leaves the water container and cargo in place");
            var casing = new ItemStack("Kinetic_Steel_Casing", 4);
            stock.setItemStackForSlot((short) 0, casing);
            test.expect(BeltTools.decorate(world, player.ref(), here(8), casing), "fit a steel guard under the cargo");
        });
        test.later(80, () -> {
            test.expect(Blocks.state(world, x, y, z + 8).endsWith("TintCaseSteel") && count(stock, "Kinetic_Steel_Casing") == 4
                && !Blocks.state(world, x, y, z + 7).contains("Case"), "the casing fits just one block and leaves the sample");
            var wool = new ItemStack("Cloth_Block_Wool_Red");
            stock.setItemStackForSlot((short) 0, wool);
            test.expect(BeltTools.decorate(world, player.ref(), here(8), wool), "redye the cased section");
        });
        test.later(85, () -> {
            test.expect(Blocks.state(world, x, y, z + 8).endsWith("TintRedCaseSteel"), "colour and casing coexist on a loaded section");
            player.stand(x + 3.5, y + 1, z + 8.5);
            test.place(x, y + 1, z + 8, "Kinetic_Belt_Tunnel", Direction.UP);
            test.place(x, y + 1, z + 6, "Kinetic_Sorting_Tunnel", Direction.UP);
            test.place(x, y + 1, z + 5, "Kinetic_Belt_Tunnel", Direction.UP);
        });
        test.later(94, () -> {
            stock.setItemStackForSlot((short) 0, new ItemStack("Infinite_Wrench"));
            var side = new Vector3i(x, y + 1, z + 8);
            store.getComponent(ref, HeadRotation.getComponentType()).setRotation(
                Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + .5, y + 1.5, z + 8.5)));
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) if (chunk.getReferenceTo(i).equals(ref))
                    test.expect(GateInteraction.wrench(world, buffer, ref, side), "wrench the side of a fitted tunnel");
            });
        });
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var old = motion.getMovementStates();
        test.later(99, () -> {
            player.stand(x + 3.5, y + 1, z + 6.5);
            store.getComponent(ref, HeadRotation.getComponentType()).setRotation(
                Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + .5, y + 1.5, z + 6.5)));
            var stance = new MovementStates();
            stance.crouching = true;
            motion.setMovementStates(stance);
            stock.setItemStackForSlot((short) 0, cargo);
            var sorter = BeltGate.at(world, x, y + 1, z + 6);
            test.expect(supply(player, new Vector3i(x, y + 1, z + 6))
                    && cargo.withQuantity(1).equals(sorter.samples().getItemStack((short) 1))
                    && ItemStack.isEmpty(sorter.samples().getItemStack((short) 0))
                    && ItemStack.isEmpty(sorter.samples().getItemStack((short) 2))
                    && ItemStack.isEmpty(sorter.samples().getItemStack((short) 3))
                    && cargo.equals(stock.getItemStack((short) 0)), "copy a sample straight onto the east exit");
            motion.setMovementStates(old);
            stock.setItemStackForSlot((short) 0, new ItemStack("Infinite_Wrench"));
        });
        test.later(110, () -> {
            test.expect(Blocks.state(world, x, y + 1, z + 8).startsWith("Open2"),
                "only the east-facing shutter retracts for the builder");
            test.expect(Blocks.state(world, x, y, z + 8).endsWith("TintRedCaseSteel")
                    && Blocks.state(world, x, y, z + 6).endsWith("TintRedAutoGilt")
                    && Blocks.state(world, x, y, z + 5).endsWith("TintRedAutoRiveted"),
                "tunnels cover bare treads in their own finish and respect a manual casing");
            for (int i : new int[]{5, 6, 8}) test.place(x, y + 1, z + i, "air", Direction.UP);
        });
        test.later(135, () -> {
            test.expect(Blocks.state(world, x, y, z + 8).endsWith("TintRedCaseSteel")
                    && Blocks.state(world, x, y, z + 6).endsWith("TintRedCaseGilt")
                    && Blocks.state(world, x, y, z + 5).endsWith("TintRedCaseRiveted"),
                "removed tunnels leave the original tint and a removable casing on each segment");
            var states = new MovementStates();
            states.crouching = true;
            motion.setMovementStates(states);
            click(player, 8, false);
        });
        test.later(140, () -> {
            motion.setMovementStates(old);
            test.expect(Blocks.state(world, x, y, z + 8).endsWith("TintRed") && part(8, Belt.Kind.MIDDLE, 4, 6)
                    && Belts.things(world, x, y, z + 4).equals(java.util.List.of(cargo)), "crouch-wrench lifts a casing without splitting the belt");
            stock.clear();
            var at = new Vector3i(x + 4, y + 1, z + 8);
            player.stand(at.x + .5, y + 1, at.z - 1.5);
            test.place(at.x, y, at.z, "Furniture_Crude_Chest_Small", Direction.UP);
            test.expect(Blocks.place(world, at.x, at.y, at.z, "Kinetic_Filtered_Funnel", GatePlacement.towards(Direction.DOWN)),
                "a filtered funnel lies on a chest");
            store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).setActiveSlot((byte) 0, ref, store);
            var gate = BeltGate.at(world, at.x, at.y, at.z);
            gate.sample(0, cargo);
            gate.amount(3);
            if (!gate.exact()) gate.toggleExact();
            var chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, at.x, y, at.z).getItemContainer();
            stock.setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick", 5));
            test.expect(!supply(player, at) && count(stock, "Ingredient_Stick") == 5 && count(chest, "Ingredient_Stick") == 0
                && gate.flow() == BeltGate.Flow.AUTO, "wrong hand cargo stays with the player and does not reverse the funnel");
            stock.setItemStackForSlot((short) 0, cargo.withQuantity(2));
            test.expect(!supply(player, at) && count(stock, cargo.getItemId()) == 2, "a short exact batch stays in the hand");
            stock.setItemStackForSlot((short) 0, cargo);
            test.expect(supply(player, at) && count(stock, cargo.getItemId()) == 4 && count(chest, cargo.getItemId()) == 3,
                "hand loading sends exactly one matching batch through a funnel into the chest");
            test.expect(supply(player, at) && count(stock, cargo.getItemId()) == 1 && count(chest, cargo.getItemId()) == 6,
                "two handoffs in one tick each respect the exact setting without waiting for extraction");
            test.expect(!supply(player, at) && count(stock, cargo.getItemId()) == 1, "a partial handoff stays in hand");
            stock.clear();
            stock.setItemStackForSlot((short) 0, new ItemStack("Infinite_Wrench"));
            var lip = new Vector3i(x, y + 1, z + 7);
            test.expect(Blocks.place(world, lip.x, lip.y, lip.z, "Kinetic_Funnel", GatePlacement.towards(Direction.EAST)),
                "stand a funnel above a loaded belt");
            var stance = new MovementStates();
            stance.crouching = true;
            motion.setMovementStates(stance);
            var sample = new ItemStack("Ingredient_Stick", 7);
            stock.setItemStackForSlot((short) 0, sample);
            test.expect(supply(player, at) && gate.exact() && gate.amount() == 3
                && gate.flow() == BeltGate.Flow.AUTO && sample.withQuantity(1).equals(gate.samples().getItemStack((short) 0))
                && sample.equals(stock.getItemStack((short) 0)) && count(chest, "Ingredient_Stick") == 0,
                "copy a filtered funnel rule without changing size, feeding it or reversing flow");
            store.getComponent(ref, HeadRotation.getComponentType()).setRotation(
                Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(at.x + .5, at.y + .5, at.z + .5)));
            test.expect(player.requestHotbar(0, 8) && gate.amount() == 4 && player.requestHotbar(0, 1)
                && gate.amount() == 3 && gate.exact() && gate.flow() == BeltGate.Flow.AUTO,
                "scroll the batch straight on the filtered funnel without changing direction");
            motion.setMovementStates(new MovementStates());
            test.expect(!player.requestHotbar(0, 1) && gate.amount() == 3, "standing returns the wheel to the hotbar");
            var up = Blocks.rotate(Blocks.rotation(world, at.x, at.y, at.z), 0, 1, 0);
            var label = new Vector3d(at.x + .5 + up.x * .25, at.y + .8125, at.z + .5 + up.z * .25);
            player.stand(label.x, at.y + 1, label.z);
            store.getComponent(ref, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), label));
            stock.setItemStackForSlot((short) 0, cargo);
            test.expect(supply(player, at) && cargo.withQuantity(1).equals(gate.samples().getItemStack((short) 0))
                    && gate.amount() == 3 && cargo.equals(stock.getItemStack((short) 0)) && count(chest, cargo.getItemId()) == 6,
                "the rotated front sample frame works while standing and never feeds the chest");
            motion.setMovementStates(stance);
            var card = new ItemStack("Kinetic_Item_Filter");
            stock.setItemStackForSlot((short) 0, card);
            test.expect(supply(player, at) && gate.exact() && gate.amount() == 3
                && card.equals(gate.samples().getItemStack((short) 0)), "a filter card keeps the existing batch size");
            stock.setItemStackForSlot((short) 0, new ItemStack("Infinite_Wrench"));
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) if (chunk.getReferenceTo(i).equals(ref))
                    test.expect(GateInteraction.wrench(world, buffer, ref, lip), "crouching with the wrench changes overhang");
            });
        });
        test.later(146, () -> {
            var lip = BeltGate.at(world, x, y + 1, z + 7);
            test.expect(Blocks.state(world, x, y + 1, z + 7).startsWith("Retracted")
                    && lip.flow() == BeltGate.Flow.AUTO && lip.clone().retracted(), "the visible lip stays retracted without reversing flow");
            motion.setMovementStates(old);
            stock.clear();
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            then.run();
        });
    }

    private boolean supply(PretendPlayer visitor, Vector3i at) {
        var ref = visitor.ref().getReference();
        boolean[] sent = new boolean[1];
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (chunk.getReferenceTo(i).equals(ref)) {
                var manager = buffer.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, buffer);
                sent[0] = GateInteraction.use(world, buffer, context, context.getHeldItem(), at);
            }
        });
        return sent[0];
    }

    private static long markers(PretendPlayer player, String effect) {
        return player.particlesLeft().stream().filter(p -> p.startsWith(effect + " ")).count();
    }
}
