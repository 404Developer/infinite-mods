package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Ordinary cuts on a short stem, a shared crown and a leaf touching a building. */
record TreeGearTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                     short slot, Vector3i face) {
    private static final String STEM = "Wood_Oak_Trunk";
    private static final String LEAF = "Plant_Leaves_Oak";

    private void put(int dx, int dy, int dz, String id) {
        test.place(face.x + dx, face.y + dy, face.z + dz, id, Direction.UP);
    }

    private boolean is(int dx, int dy, int dz, String id) {
        return id.equals(Blocks.type(world, face.x + dx, face.y + dy, face.z + dz).getId());
    }

    private void tree(boolean plant) {
        for (int dx : new int[]{0, 4}) {
            put(dx, -1, 0, plant ? "Soil_Dirt" : "air");
            for (int dy = 0; dy < (dx == 0 ? 3 : 4); dy++) put(dx, dy, 0, plant ? STEM : "air");
        }
        put(-4, 3, 0, plant ? "Rock_Stone" : "air");
        for (int dx : new int[]{-3, 3}) put(dx, 3, 0, plant ? LEAF : "air");
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            for (int dy = 3; dy <= 4; dy++) put(dx, dy, dz, plant ? LEAF : "air");
        }
    }

    private void hold(ItemStack stack) { bar.getInventory().setItemStackForSlot(slot, stack, false); }
    private ItemStack hand() { return bar.getInventory().getItemStack(slot); }

    void run(Runnable done) {
        tree(true);
        var saw = Equipment.toggle(EquipmentTests.item(Equipment.FORESTRY, 5_000));
        hold(saw);
        var estimate = EquipmentWork.preview(world, saw, face);
        int before = fibre();
        var leaf = new Vector3i(face).add(0, 3, 0);
        try (var watch = BreakGuard.observe(world, leaf, () -> {})) {
            test.expect(estimate.blocks() > 30 && EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary)
                    && player.ref().getUuid().equals(watch.actor()) && Equipment.energy(hand()) == 5_000 - estimate.cost(),
                "tree mode charges for the timber and sends leaf breaks through its actual player " + estimate);
        }
        check("powered saw");
        test.later(3, () -> {
            int produced = fibre() - before;
            test.expect(produced > 0 && produced <= estimate.blocks() - 3,
                "the oak's soft drop table supplied fibre once per successful roll, found " + produced);
            tree(false);
        });
        int wait = world.getTps();
        test.later(wait, () -> {
            tree(true);
            hold(saw);
            try (var guard = BreakGuard.protect(world, leaf)) {
                test.expect(EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary)
                        && guard.denied() == 1 && is(0, 3, 0, LEAF) && is(0, 2, 0, STEM)
                        && Equipment.energy(hand()) == 5_000 - (estimate.cost() - 10),
                    "a leaf veto stops further cuts and refunds uncut timber");
            }
            tree(false);
        });
        test.later(2 * wait, () -> {
            tree(true);
            hold(new ItemStack(FieldTools.AXE));
            try (var denied = BreakGuard.protect(world, face)) {
                test.expect(!FieldTools.activate(world, player.ref(), InteractionType.Primary) && denied.denied() == 1
                        && is(0, 0, 0, STEM) && is(0, 3, 0, LEAF),
                    "denying the first trunk prevents the axe from starting a crown");
            }
            tree(false);
        });
        test.later(3 * wait, () -> {
            tree(true);
            hold(new ItemStack(FieldTools.AXE));
            test.expect(FieldTools.activate(world, player.ref(), InteractionType.Primary) && is(0, 0, 0, STEM),
                "a queued axe leaves the stem standing until the crown is harvested");
            hold(saw);
            test.later(3, () -> {
                test.expect(is(0, 0, 0, STEM) && is(0, 3, 0, LEAF), "changing the held axe cancels its queued work");
                tree(false);
            });
        });
        test.later(4 * wait, () -> {
            tree(true);
            // Mark the wall leaf as a player's decoration. Ordinary unsupported leaves
            // can disappear to native physics during a multi-tick axe job.
            int wall = face.x - 3, height = face.y + 3;
            BlockPhysics.markDeco(world.getChunkStore().getStore(), Blocks.sectionRef(world, wall, height, face.z),
                wall, height, face.z);
            hold(new ItemStack(FieldTools.AXE));
            var watch = BreakGuard.observe(world, leaf, () -> {});
            test.expect(FieldTools.activate(world, player.ref(), InteractionType.Primary),
                "Starsteel axe starts the same protected crown");
            test.later(10, () -> {
                watch.close();
                test.expect(player.ref().getUuid().equals(watch.actor()), "queued leaf breaks retain the axe user's identity");
                check("Starsteel axe");
                tree(false);
            });
        });
        test.later(5 * wait, () -> {
            tree(true);
            hold(new ItemStack(FieldTools.AXE));
            test.expect(FieldTools.activate(world, player.ref(), InteractionType.Primary), "queue a marked axe swap");
            hold(new ItemStack(FieldTools.AXE).withMetadata("OtherAxe", com.hypixel.hytale.codec.Codec.INTEGER, 1));
            test.later(3, () -> {
                test.expect(is(0, 0, 0, STEM) && is(0, 3, 0, LEAF),
                    "swapping to another axe of the same type cannot inherit a queued harvest");
                tree(false);
            });
        });
        test.later(6 * wait, () -> crystal(saw, true));
        test.later(7 * wait, () -> crystal(saw, false));
        test.later(8 * wait + 2, done);
    }

    private void crystal(ItemStack saw, boolean veto) {
        String wood = "Wood_Crystal_Trunk";
        String bush = "*Plant_Crop_Berry_Winter_Block_State_Definitions_StageFinal";
        put(0, -1, 0, "Soil_Dirt");
        for (int h = 0; h <= 2; h++) put(0, h, 0, wood);
        put(0, 3, 0, "Plant_Leaves_Crystal");
        put(1, 1, 0, wood);
        put(1, 2, 0, bush);
        put(2, -1, 0, "Soil_Dirt");
        put(2, 0, 0, bush);
        hold(saw);
        var fruit = new Vector3i(face).add(1, 2, 0);
        var estimate = EquipmentWork.preview(world, saw, face);
        try (var watch = veto ? BreakGuard.protect(world, fruit) : BreakGuard.observe(world, fruit, () -> {})) {
            boolean worked = EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary);
            test.expect(estimate.blocks() >= 5 && worked && player.ref().getUuid().equals(watch.actor())
                    && is(2, 0, 0, bush), "only a fruit growing on crystal timber receives the player's break event " + estimate);
            if (veto) {
                test.expect(watch.denied() == 1 && is(1, 2, 0, bush) && is(1, 1, 0, wood)
                        && Equipment.energy(hand()) > 5_000 - estimate.cost(), "a denied shrub retains its branch and unspent charge");
            } else {
                test.expect(is(1, 2, 0, "Empty") && is(1, 1, 0, "Empty") && is(0, 2, 0, "Empty")
                        && Equipment.energy(hand()) == 5_000 - estimate.cost(), "take the permitted winter fruit before its log");
            }
        }
        put(2, 0, 0, "air");
        put(2, -1, 0, "air");
        put(1, 2, 0, "air");
        put(1, 1, 0, "air");
        for (int h = 3; h >= -1; h--) put(0, h, 0, "air");
    }

    private int fibre() {
        var store = world.getEntityStore().getStore();
        int total = 0;
        for (var ref : DroppedItems.within(world, new Vector3d(face).add(-4, -2, -4), new Vector3d(face).add(5, 7, 5))) {
            var item = store.getComponent(ref, ItemComponent.getComponentType());
            if (item != null && "Ingredient_Fibre".equals(item.getItemStack().getItemId())) total += item.getItemStack().getQuantity();
        }
        return total;
    }

    private void check(String tool) {
        test.expect(is(0, 0, 0, "Empty") && is(0, 2, 0, "Empty") && is(0, 3, 0, "Empty")
                && is(3, 3, 0, LEAF) && is(4, 3, 0, STEM) && is(-3, 3, 0, LEAF) && is(-4, 3, 0, "Rock_Stone"),
            tool + " clears its own foliage while keeping the other crown and leaves touching a building");
    }
}
