package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.workshop.CopperWork;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

record CopperTests(SelfTest test, World world, int x, int y, int z) {
    void build() {
        for (int i = 0; i < 7; i++) {
            int u = x + 3 * i;
            test.place(u, y, z, "Soil_Dirt", UP);
            test.place(u, y + 1, z, switch (i) {
                case 4 -> "Kinetic_Copperwork_Bright_Shingle";
                case 5 -> "Kinetic_Copperwork_Flecked_Tile_Stairs";
                case 6 -> "Kinetic_Copperwork_WaxedGreen_Shingle_Half";
                default -> CopperWork.BLOCK;
            }, UP);
            String stage = switch (i) {
                case 0 -> "WaxedGreen";
                case 1 -> "Dull";
                case 2 -> "Bright";
                default -> "WaxedFlecked";
            };
            if (i < 4) test.expect(Blocks.setState(world, u, y + 1, z, stage), "start the copper at " + stage);
            if (i >= 2 && i <= 4) {
                test.place(u, y + 3, z, "Kinetic_Spout", UP);
            } else {
                test.place(u, y + 3, z, Deployer.BLOCK, UP);
                test.place(u, y + 4, z, "Kinetic_Creative_Motor", DOWN);
                KineticSource.set(world, u, y + 4, z, 0);
            }
        }
    }

    void start() {
        for (int i = 0; i < 7; i++) {
            int u = x + 3 * i;
            if (i >= 2 && i <= 4) {
                var spout = Spout.at(world, u, y + 3, z);
                test.expect(spout != null && spout.insert("Water", 1000, false) == 1000, "water over casing " + i);
            } else {
                var hand = Deployer.at(world, u, y + 3, z);
                var item = i == 0 || i == 6 ? new ItemStack(WorkshopKit.CLOTH) : new ItemStack(CopperWork.WAX, 2);
                test.expect(hand != null && hand.insert(item, false) == item.getQuantity(), "load a copper tool " + i);
                KineticSource.set(world, u, y + 4, z, 128);
            }
        }
    }

    void check() {
        test.expect("Kinetic_Copperwork_Green_Shingle".equals(Blocks.type(world, x + 12, y + 1, z).getId())
            && Spout.at(world, x + 12, y + 3, z).amount() == 250, "age a shingle with three spout measures");
        test.expect("Kinetic_Copperwork_WaxedFlecked_Tile_Stairs".equals(Blocks.type(world, x + 15, y + 1, z).getId())
            && new ItemStack(CopperWork.WAX).equals(Deployer.at(world, x + 15, y + 3, z).hand()),
            "seal tile steps once with the deployer");
        test.expect("Kinetic_Copperwork_Bright_Shingle_Half".equals(Blocks.type(world, x + 18, y + 1, z).getId())
            && DepotTools.remaining(Deployer.at(world, x + 18, y + 3, z).hand()) == 4,
            "strip the seal and three layers from a shingle slab");
        String bare = Blocks.state(world, x, y + 1, z);
        String sealed = Blocks.state(world, x + 3, y + 1, z);
        int left = DepotTools.remaining(Deployer.at(world, x, y + 3, z).hand());
        test.expect(bare.equals("Bright") && left == 4, "polish off wax and three layers then stop · " + bare + " · " + left);
        test.expect(sealed.equals("WaxedDull") && new ItemStack(CopperWork.WAX).equals(Deployer.at(world, x + 3, y + 3, z).hand()),
            "a powered hand uses exactly one wax · " + sealed);
        int water = Spout.at(world, x + 6, y + 3, z).amount();
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 6, y + 1, z)) && water == 250,
            "three pours restore the green finish and stop with a spare measure · " + water);
        test.expect("WaxedFlecked".equals(Blocks.state(world, x + 9, y + 1, z))
            && Spout.at(world, x + 9, y + 3, z).amount() == 1000, "a sealed surface never requests water");
    }

    void hand(PretendPlayer visitor, int wait) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        var toward = new Vector3d(store.getComponent(ref, HeadRotation.getComponentType()).getDirection()).normalize();
        var at = new Vector3d(BlockHit.eye(store, ref)).fma(3.2, toward).floor();
        int u = (int) at.x, h = (int) at.y, v = (int) at.z;
        test.place(u, h, v, CopperWork.BLOCK, UP);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(CopperWork.WAX, 2), false);
        test.expect(WorkshopUse.activate(world, visitor.ref()) && "WaxedGreen".equals(Blocks.state(world, u, h, v))
            && new ItemStack(CopperWork.WAX).equals(bar.getInventory().getItemStack(slot)), "seal the aimed green casing once");
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(WorkshopKit.CLOTH), false);
        for (int i = 1; i <= 2; i++) {
            int n = i;
            test.later(wait * n, () -> {
                String expected = n == 1 ? Blocks.DEFAULT_STATE : "Flecked";
                test.expect(WorkshopUse.activate(world, visitor.ref()) && expected.equals(Blocks.state(world, u, h, v))
                    && DepotTools.remaining(bar.getInventory().getItemStack(slot)) == 8 - n, "hand polishing reaches " + expected);
                if (n == 2) Blocks.place(world, u, h, v, "air", UP);
            });
        }
    }
}
