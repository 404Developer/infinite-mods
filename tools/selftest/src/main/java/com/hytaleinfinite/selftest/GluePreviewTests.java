package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Real held-item changes and outbound, private marker packets for saved assemblies. */
record GluePreviewTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final double LIFT = 1.0 / 64;

    int schedule() {
        test.step(0, this::assets);
        test.step(2, this::prepare);
        test.step(12, this::join);
        return 14;
    }

    private void assets() {
        var glue = Item.getAssetMap().getAsset(CabinGlue.ITEM);
        var root = glue == null ? null : RootInteraction.getAssetMap().getAsset(glue.getInteractions().get(InteractionType.Secondary));
        test.expect(root != null && glue.getMaxStack() == 1 && root.toPacket().requireNewClick
            && root.getInteractionIds().length == 1
            && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof CabinGlue,
            "Assembly Glue takes one corner per right-click");
        for (String layer : List.of("Bond", "Select")) {
            for (String axis : List.of("X", "Y", "Z")) {
                for (String suffix : List.of("", "_4", "_16")) {
                    String id = "Kinetic_Glue_" + layer + "_" + axis + suffix;
                    test.expect(ParticleSystem.getAssetMap().getAsset(id) != null, "loaded edge effect " + id);
                }
            }
        }
    }

    private long pos(int dx, int dz) {
        return BlockPos.pack(x + dx, y + 3, z + dz);
    }

    private void prepare() {
        for (int dx : new int[]{3, 28}) {
            test.place(x + dx, y, z + 7, STONE, UP);
            for (int h = 1; h <= 3; h++) Blocks.place(world, x + dx, y + h, z + 7, "air", UP);
        }
        for (int dx = 2; dx <= 5; dx++) test.place(x + dx, y + 3, z + 3, STONE, UP);
        for (int dz = 2; dz <= 17; dz++) {
            test.place(x + 10, y + 3, z + dz, STONE, UP);
            test.place(x + 11, y + 3, z + dz, STONE, UP);
        }
        for (int dx = 13; dx <= 15; dx++) {
            for (int dz = 2; dz <= 4; dz++) {
                for (int h = 3; h <= 6; h++) Blocks.place(world, x + dx, y + h, z + dz, "air", UP);
            }
        }
        test.place(x + 14, y + 3, z + 3, Elevators.CONTROLS, UP);
        test.place(x + 15, y + 3, z + 3, Elevators.PLATFORM, UP);
        test.place(x + 15, y + 4, z + 3, STONE, UP);
    }

    private void join() {
        test.expect(Bonds.join(world, pos(2, 3), pos(3, 3)) == 1
                && Bonds.join(world, pos(4, 3), pos(5, 3)) == 1,
            "two separate glued pairs touch along an unbonded face");
        test.expect(Bonds.join(world, pos(10, 2), pos(11, 17)) == 46,
            "a sixteen-block seam has two exposed long edges");
        test.expect(CabinGlue.apply(world, pos(14, 3), false) == 1,
            "one wall is attached through the parked elevator's own saved mask");
    }

    private String seam(int dx) {
        return "Kinetic_Glue_Bond_Y " + (x + dx + .0) + " " + (y + 3.5) + " " + (z + 3 - LIFT);
    }

    private static boolean gold(PretendPlayer visitor) {
        return visitor.particlesLeft().stream().anyMatch(s -> s.startsWith("Kinetic_Glue_Select_"));
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var bag = bar.getInventory();
        var hand = bag.getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, ref, store);
        var glue = new ItemStack(CabinGlue.ITEM, 1);
        var other = new ItemStack(STONE, 1);
        bag.setItemStackForSlot(slot, other, false);
        visitor.stand(x + 3.5, y + 1, z + 7.5);
        visitor.forgetParticles();

        int wait = Math.max(1, world.getTps() / 5) + 4;
        int held = 2 * wait + world.getTps() + wait / 2;
        test.later(wait, () -> {
            test.expect(!visitor.particlesLeft().contains(seam(3)), "a viewer without glue sees no joints");
            bag.setItemStackForSlot(slot, glue, false);
        });
        test.later(2 * wait, () -> {
            var seen = visitor.particlesLeft();
            test.expect(seen.contains(seam(3)) && seen.contains(seam(5)) && !seen.contains(seam(4)) && !gold(visitor),
                "holding glue alone shows both exact seams and skips the loose contact");
            String edge = "Kinetic_Glue_Bond_Z_16 " + (x + 11.0) + " " + (y + 4 + LIFT) + " " + (z + 10.0);
            test.expect(seen.contains(edge), "a long straight edge is drawn with one centered stroke");
            String cabin = "Kinetic_Glue_Bond_X " + (x + 15.5) + " " + (y + 4.0) + " " + (z + 3 - LIFT);
            test.expect(seen.contains(cabin), "the tool also identifies an old-style cabin wall joint");
        });
        test.later(held, () -> {
            long count = visitor.particles().stream().filter(seam(3)::equals).count();
            test.expect(count >= 2 && count <= 3, "a stationary joint refreshes about once per second, saw " + count);
            test.expect(CabinGlue.use(world, ref, pos(2, 3), false) == 0 && CabinGlue.selected(world, ref, pos(2, 3)),
                "start a fresh selection on a glued block");
        });
        test.later(held + wait, () -> {
            test.expect(gold(visitor) && visitor.particlesLeft().contains(seam(3)),
                "the pending selection has its own colour and leaves the saved joint visible");
            bag.setItemStackForSlot(slot, other, false);
        });
        test.later(held + 2 * wait, () -> {
            test.expect(!gold(visitor) && !visitor.particlesLeft().contains(seam(3))
                && CabinGlue.selected(world, ref, pos(2, 3)), "stowing the tool hides both layers and retains the corner");
            bag.setItemStackForSlot(slot, glue, false);
        });
        test.later(held + 3 * wait, () -> {
            test.expect(gold(visitor) && visitor.particlesLeft().contains(seam(3)), "re-equipping restores both layers");
            CabinGlue.use(world, ref, pos(2, 3), false);
            visitor.stand(x + 28.5, y + 1, z + 7.5);
        });
        test.later(held + 4 * wait, () -> {
            test.expect(!gold(visitor) && !visitor.particlesLeft().contains(seam(3))
                    && visitor.particlesLeft().contains(seam(5)),
                "walking away keeps the seam just inside twenty-four blocks and hides its farther neighbour");
            visitor.stand(x + 3.5, y + 1, z + 7.5);
        });
        test.later(held + 5 * wait, () -> {
            test.expect(visitor.particlesLeft().contains(seam(3)) && !gold(visitor),
                "walking back shows the saved bond without creating a selection");
            test.expect(CabinGlue.use(world, ref, pos(2, 3), true) == 1, "release only the first pair");
        });
        test.later(held + 6 * wait, () -> {
            test.expect(!visitor.particlesLeft().contains(seam(3)) && visitor.particlesLeft().contains(seam(5))
                    && Bonds.linked(world, pos(4, 3), pos(5, 3)) && glue.equals(bag.getItemStack(slot)),
                "released edges disappear, the other pair stays visible and no glue is consumed");
            Bonds.release(world, pos(4, 3));
            Bonds.release(world, pos(10, 2));
            CabinGlue.apply(world, pos(14, 3), true);
            if (ItemStack.isEmpty(hand)) bag.removeItemStackFromSlot(slot, false);
            else bag.setItemStackForSlot(slot, hand, false);
            if (active < 0) bar.setActiveSlot(active, ref, store);
            visitor.stand(before.x, before.y, before.z);
            then.run();
        });
    }
}
