package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.blueprint.SymmetryCompass;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;
import org.joml.Vector3i;

record CompassTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final RotationTuple TURN = RotationTuple.NONE;

    private static ItemStack reload(ItemStack item) {
        return ItemStack.CODEC.decode(ItemStack.CODEC.encode(item, new ExtraInfo()), new ExtraInfo());
    }

    private boolean rock(int dx, int dy, int dz) {
        return STONE.equals(Blocks.type(world, x + dx, y + dy, z + dz).getId());
    }

    private int corners() {
        int count = 0;
        for (int i : new int[]{-1, 1}) for (int j : new int[]{-1, 1}) for (int k : new int[]{-1, 1}) {
            if (rock(i, j, k)) count++;
        }
        return count;
    }

    private void remove(PretendPlayer visitor, boolean cancel, boolean remove) {
        var actor = visitor.ref().getReference();
        var source = new Vector3i(x + 1, y + 1, z + 1);
        var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(source),
            Blocks.type(world, source.x, source.y, source.z));
        actor.getStore().invoke(actor, event);
        if (cancel) event.setCancelled(true);
        if (remove) Blocks.place(world, source.x, source.y, source.z, "air", TURN);
    }

    void run(PretendPlayer visitor, ItemContainer all, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        var bag = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        byte active = hotbar.getActiveSlot();
        short other = (short) (bar.getCapacity() - 1);
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var old = new Rotation3f(head.getRotation());
        all.clear();
        visitor.stand(x + .5, y - 1, z + 3.5);
        Blocks.place(world, x, y, z, STONE, TURN);
        var pivot = new Vector3i(x, y, z);
        head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + .5, y + .5, z + .5)));
        var blank = new ItemStack(SymmetryCompass.ID);
        bar.setItemStackForSlot((short) 0, blank);
        if (active != 0) hotbar.setActiveSlot((byte) 0, ref, store);
        test.later(20, () -> {
            test.expect(WorkshopUse.activate(world, visitor.ref()) && !blank.equals(bar.getItemStack((short) 0)),
                "point the compass at a block to anchor an independent reflection");
        });
        test.later(35, () -> {
            var anchored = bar.getItemStack((short) 0);
            test.expect(WorkshopUse.primary(world, visitor.ref()) && !anchored.equals(bar.getItemStack((short) 0)),
                "primary cycles a handheld mirror without hitting the block");
            var tool = bar.getItemStack((short) 0);
            for (int i = 0; i < 3; i++) tool = SymmetryCompass.adjust(world, tool, null, true, false).item();
            var restored = reload(tool);
            test.expect(restored.equals(tool) && SymmetryCompass.adjust(world, restored, pivot, false, false).message()
                .startsWith("X + Y + Z"), "the eight-way setting survives an item save");
            bar.clear();
            bar.setItemStackForSlot(other, restored);
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 8));
            test.expect(BuilderEdits.place(world, visitor.ref(), new Vector3i(x + 1, y + 1, z + 1), TURN, bag,
                (short) 0, true, () -> true), "place into a cube with the compass in another slot");
        });
        test.later(41, () -> {
            test.expect(corners() == 8 && bag.isEmpty(), "three planes buy exactly seven extra blocks");
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 9));
            test.expect(BuilderEdits.place(world, visitor.ref(), new Vector3i(x + 2, y, z), TURN, bag,
                (short) 0, true, () -> true), "place directly on two planes");
        });
        test.later(47, () -> {
            test.expect(rock(-2, 0, 0) && new ItemStack(STONE, 7).equals(bag.getItemStack((short) 0)),
                "overlapping copies cost just one spare");
            bag.setItemStackForSlot((short) 1, bar.getItemStack(other));
            bar.clear();
            test.expect(BuilderEdits.place(world, visitor.ref(), new Vector3i(x, y + 2, z), TURN, bag,
                (short) 0, true, () -> true), "stow the compass and place a final source");
        });
        test.later(54, () -> {
            test.expect(!rock(0, -2, 0) && new ItemStack(STONE, 6).equals(bag.getItemStack((short) 0)),
                "a compass outside the hotbar does no work");
            bar.setItemStackForSlot(other, bag.getItemStack((short) 1));
            bag.removeItemStackFromSlot((short) 1);
            remove(visitor, false, true);
        });
        test.later(59, () -> {
            test.expect(corners() == 7, "the compass starts in build-only mode");
            Blocks.place(world, x + 1, y + 1, z + 1, STONE, TURN);
            var change = SymmetryCompass.adjust(world, bar.getItemStack(other), null, true, true);
            test.expect(change.message().contains("Break on"), "crouch-primary opts into matching breaks");
            bar.setItemStackForSlot(other, reload(change.item()));
            remove(visitor, true, true);
        });
        test.later(64, () -> {
            test.expect(corners() == 7, "a late cancellation prevents every reflected removal");
            Blocks.place(world, x + 1, y + 1, z + 1, STONE, TURN);
            remove(visitor, false, false);
        });
        test.later(69, () -> {
            test.expect(corners() == 8, "a break request with an intact source cannot erase copies");
            Blocks.place(world, x - 1, y - 1, z - 1, "Rock_Basalt", TURN);
            remove(visitor, false, true);
            Blocks.place(world, x - 1, y + 1, z - 1, "Rock_Sandstone", TURN);
        });
        test.later(75, () -> {
            test.expect(corners() == 0 && "Rock_Basalt".equals(Blocks.type(world, x - 1, y - 1, z - 1).getId())
                    && "Rock_Sandstone".equals(Blocks.type(world, x - 1, y + 1, z - 1).getId()),
                "one successful break removes five matches, leaving both a different and a changed block · " + corners());
            for (int i : new int[]{-1, 1}) for (int j : new int[]{-1, 1}) for (int k : new int[]{-1, 1}) {
                Blocks.place(world, x + i, y + j, z + k, "air", TURN);
            }
            for (int d : new int[]{-2, 0, 2}) {
                Blocks.place(world, x + d, y, z, "air", TURN);
                Blocks.place(world, x, y + d, z, "air", TURN);
            }
            bag.clear();
            fixtures(visitor, bag, () -> wheel(visitor, bar, () -> eightfold(visitor, bag, () -> {
                head.setRotation(old);
                all.clear();
                if (active != 0) hotbar.setActiveSlot(active, ref, store);
                then.run();
            })));
        });
    }

    private void wheel(PretendPlayer visitor, ItemContainer bar, Runnable then) {
        var slot = (short) 0;
        var pivot = new Vector3i(x, y, z);
        var mark = SymmetryCompass.adjust(world, new ItemStack(SymmetryCompass.ID), pivot, false, false);
        var compass = SymmetryCompass.adjust(world, mark.item(), null, true, true).item();
        bar.setItemStackForSlot(slot, compass);
        visitor.keepUp(true);
        var key = "Kinetic_Toolbox_Wheel";
        visitor.input(key, InputActionTrigger.Started);
        test.later(6, () -> {
            test.expect(visitor.hasPage(), "hold the tool key for the thirteen compass modes");
            visitor.hover("Plane5", true);
        });
        test.later(11, () -> {
            test.expect(compass.equals(bar.getItemStack(slot)), "pointing at a compass mode alone changes nothing");
            visitor.hover("Plane1", false);
            visitor.input(key, InputActionTrigger.Completed);
        });
        test.later(21, () -> {
            var selected = bar.getItemStack(slot);
            test.expect(!visitor.hasPage() && SymmetryCompass.mode(selected) == 5
                    && SymmetryCompass.location(world, selected).equals(SymmetryCompass.location(world, compass))
                    && SymmetryCompass.choose(world, selected, 5).message().contains("Break on"),
                "release over X + Y + Z without moving the centre or changing matching breaks");
            visitor.input(key, InputActionTrigger.Started);
        });
        test.later(26, () -> {
            visitor.hover("Plane4", true);
            visitor.input(key, InputActionTrigger.Canceled);
        });
        test.later(36, () -> {
            test.expect(!visitor.hasPage() && SymmetryCompass.mode(bar.getItemStack(slot)) == 5,
                "canceling a held compass choice leaves the previous mode in place");
            visitor.ref().setLanguage("zh-CN");
            visitor.input(key, InputActionTrigger.Started);
        });
        test.later(40, () -> visitor.hover("Plane13", true));
        test.later(43, () -> {
            test.expect("XZ 八重对称".equals(visitor.text("Selected")), "the compass wheel resolves the selected plane in Chinese");
            visitor.click("Plane13");
        });
        test.later(48, () -> {
            visitor.ref().setLanguage("en-US");
            var selected = reload(bar.getItemStack(slot));
            test.expect(!visitor.hasPage() && SymmetryCompass.mode(selected) == 13
                && SymmetryCompass.location(world, selected).equals(SymmetryCompass.location(world, compass)),
                "select the horizontal eightfold mode without moving the pivot");
            // Clicking commits the selection while the physical shortcut is still down.
            // End this press before the same player uses the shared tool key again.
            visitor.input(key, InputActionTrigger.Completed);
        });
        test.later(52, () -> visitor.input(key, InputActionTrigger.Started));
        test.later(58, () -> {
            test.expect(visitor.hasPage(), "a click followed by key-up leaves the tool shortcut ready to open again");
            visitor.input(key, InputActionTrigger.Canceled);
        });
        test.later(65, () -> {
            test.expect(!visitor.hasPage() && SymmetryCompass.mode(bar.getItemStack(slot)) == 13,
                "reopening and cancelling the compass keeps the chosen mode");
            then.run();
        });
    }

    private void eightfold(PretendPlayer visitor, ItemContainer bag, Runnable then) {
        var source = new Vector3i(x + 2, y + 1, z + 1);
        var ring = new java.util.ArrayList<Vector3i>();
        for (int dx : new int[]{-2, -1, 1, 2}) for (int dz : new int[]{-2, -1, 1, 2}) {
            if (Math.abs(dx) != Math.abs(dz)) ring.add(new Vector3i(x + dx, y + 1, z + dz));
        }
        bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 8));
        test.expect(BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true),
            "build one off-axis block above the pivot");
        test.later(6, () -> {
            test.expect(bag.isEmpty() && ring.stream().allMatch(p -> rock(p.x - x, 1, p.z - z)
                && !rock(p.x - x, -1, p.z - z)), "all eight placements stay on one level and spend exactly eight blocks");
            var actor = visitor.ref().getReference();
            var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(source),
                Blocks.type(world, source.x, source.y, source.z));
            actor.getStore().invoke(actor, event);
            Blocks.place(world, source.x, source.y, source.z, "air", TURN);
        });
        test.later(11, () -> {
            test.expect(ring.stream().noneMatch(p -> rock(p.x - x, 1, p.z - z)),
                "the same seven partners follow a matching break");
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 8));
            test.expect(BuilderEdits.place(world, visitor.ref(), new Vector3i(x + 1, y + 1, z + 1), TURN,
                bag, (short) 0, true, () -> true), "place directly on a diagonal");
        });
        test.later(16, () -> {
            test.expect(corners() == 4 && new ItemStack(STONE, 4).equals(bag.getItemStack((short) 0)),
                "diagonal overlaps buy only three spares");
            for (int dx : new int[]{-1, 1}) for (int dz : new int[]{-1, 1})
                Blocks.place(world, x + dx, y + 1, z + dz, "air", TURN);
            then.run();
        });
    }

    private void fixtures(PretendPlayer visitor, ItemContainer bag, Runnable then) {
        String[] parts = {"Kinetic_Shaft", "Kinetic_Cogwheel", "Kinetic_Large_Cogwheel", "Kinetic_Water_Wheel",
            "Kinetic_Chain_Conveyor", "Kinetic_Seat", "Kinetic_Hose_Pulley", "Kinetic_Factory_Gauge",
            "Kinetic_Stock_Requester", "Signals_Lamp", "Furniture_Crude_Stool", "Wood_Softwood_Fence",
            "Furniture_Crude_Ladder", "Kinetic_Toolbox_Blue"};
        var source = new Vector3i(x + 3, y, z);
        var copy = new Vector3i(x - 3, y, z);
        for (var p : java.util.List.of(source, copy)) Blocks.place(world, p.x, y - 1, z, STONE, TURN);
        for (int i = 0; i < parts.length; i++) {
            String id = parts[i];
            int tick = 2 + i * 7;
            test.later(tick, () -> {
                bag.setItemStackForSlot((short) 0, new ItemStack(id));
                bag.setItemStackForSlot((short) 1, new ItemStack(id));
                test.expect(BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true),
                    "place a plain live building item " + id);
            });
            test.later(tick + 5, () -> {
                var type = Blocks.withoutState(Blocks.type(world, copy.x, y, z));
                test.expect(bag.isEmpty() && type != null && id.equals(type.getId()),
                    "one additional plain item pays for the reflected " + id + " · " + (type == null ? "missing" : type.getId()));
                Blocks.place(world, source.x, y, z, "air", TURN);
                Blocks.place(world, copy.x, y, z, "air", TURN);
                bag.clear();
            });
        }
        test.later(3 + 7 * parts.length, () -> {
            var named = new ItemStack("Kinetic_Hose_Pulley").withMetadata("BenchMark", com.hypixel.hytale.codec.Codec.INTEGER, 19);
            bag.setItemStackForSlot((short) 0, named);
            test.expect(!BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true)
                && named.equals(bag.getItemStack((short) 0)), "do not spend customized equipment as plain stock");
            bag.setItemStackForSlot((short) 0, new ItemStack("Kinetic_Belt_Start"));
            test.expect(!BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true),
                "a hidden belt end cannot be minted as a single machine");
            for (var p : java.util.List.of(source, copy)) Blocks.place(world, p.x, y - 1, z, "air", TURN);
            bag.clear();
            furniture(visitor, bag, then);
        });
    }

    private void furniture(PretendPlayer visitor, ItemContainer bag, Runnable then) {
        var source = new Vector3i(x + 4, y, z);
        String bench = "Bench_WorkBench";
        for (int column : new int[]{-4, -3, 3, 4}) Blocks.place(world, x + column, y - 1, z, STONE, TURN);
        var item = new ItemStack(bench);
        bag.setItemStackForSlot((short) 0, item);
        bag.setItemStackForSlot((short) 1, item);
        test.expect(BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true),
            "place a workbench from physical stock");
        test.later(7, () -> {
            test.expect(bag.isEmpty() && bench.equals(Blocks.type(world, x - 3, y, z).getId())
                    && Blocks.base(world, x - 4, y, z) == com.hytaleinfinite.api.world.BlockPos.pack(x - 3, y, z),
                "a two-cell bench mirrors about its bounds and costs one spare item");
            Blocks.place(world, x + 4, y, z, "air", TURN);
            Blocks.place(world, x - 3, y, z, "air", TURN);
            Blocks.place(world, x - 4, y, z, STONE, TURN);
            bag.setItemStackForSlot((short) 0, item);
            bag.setItemStackForSlot((short) 1, item);
            test.expect(BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true),
                "place across from an obstructed filler");
        });
        test.later(14, () -> {
            test.expect(item.equals(bag.getItemStack((short) 1)) && rock(-4, 0, 0)
                    && Blocks.isClear(Blocks.type(world, x - 3, y, z)),
                "the whole bench requires clearance before purchasing the reflection");
            Blocks.place(world, x + 4, y, z, "air", TURN);
            Blocks.place(world, x - 4, y, z, "air", TURN);
            bag.clear();
            bag.setItemStackForSlot((short) 0, new ItemStack("Furniture_Crude_Door", 2));
            test.expect(BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true),
                "place an upright door as a single item");
        });
        test.later(21, () -> {
            test.expect(bag.isEmpty() && Blocks.base(world, x - 4, y + 1, z)
                    == com.hytaleinfinite.api.world.BlockPos.pack(x - 4, y, z),
                "both cells of a reflected door share the second anchor");
            for (int column : new int[]{-4, -3, 3, 4}) {
                Blocks.place(world, x + column, y, z, "air", TURN);
                Blocks.place(world, x + column, y - 1, z, "air", TURN);
            }
            wall(visitor, bag, then);
        });
    }

    private void wall(PretendPlayer visitor, ItemContainer bag, Runnable then) {
        var shelf = new ItemStack("Furniture_Feran_Shelf");
        var source = new Vector3i(x + 3, y, z);
        bag.clear();
        bag.setItemStackForSlot((short) 0, shelf);
        bag.setItemStackForSlot((short) 1, shelf);
        test.expect(!BuilderEdits.place(world, visitor.ref(), source, TURN, bag, (short) 0, true, () -> true)
                && shelf.equals(bag.getItemStack((short) 0)), "a floating shelf is refused without charging");
        Blocks.place(world, source.x, y, z - 1, STONE, TURN);
        test.later(4, () -> test.expect(BuilderEdits.place(world, visitor.ref(), source, TURN, bag,
            (short) 0, true, () -> true), "a shelf can use its actual wall support"));
        test.later(10, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, x - 3, y, z)) && shelf.equals(bag.getItemStack((short) 1)),
                "a missing wall behind the copy preserves the spare shelf");
            Blocks.place(world, x + 3, y, z, "air", TURN);
            Blocks.place(world, x - 3, y, z - 1, STONE, TURN);
            bag.setItemStackForSlot((short) 0, shelf);
        });
        test.later(14, () -> test.expect(BuilderEdits.place(world, visitor.ref(), source, TURN, bag,
            (short) 0, true, () -> true), "both walls support the new pair of shelves"));
        test.later(20, () -> {
            test.expect(bag.isEmpty() && shelf.getItemId().equals(Blocks.type(world, x - 3, y, z).getId()),
                "a wall-mounted shelf reaches the reflected support");
            for (int dx : new int[]{-3, 3}) {
                Blocks.place(world, x + dx, y, z, "air", TURN);
                Blocks.place(world, x + dx, y, z - 1, "air", TURN);
            }
            then.run();
        });
    }
}
