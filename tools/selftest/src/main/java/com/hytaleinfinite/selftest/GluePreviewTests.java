package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSpawner;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Real held-item changes and outbound, private marker packets for saved assemblies. */
record GluePreviewTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final double LIFT = 1.0 / 32;
    private static final int LAWN_X = 5, LAWN_Z = 11;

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
        for (String layer : List.of("Bond", "Rim", "Select")) {
            for (String axis : List.of("X", "Y", "Z")) {
                for (int length : new int[]{1, 4, 16}) {
                    String id = "Kinetic_Glue_" + layer + "_" + axis + (length == 1 ? "" : "_" + length);
                    var system = ParticleSystem.getAssetMap().getAsset(id);
                    test.expect(system != null && capped(system, length, layer.equals("Bond") ? LIFT : 2 * LIFT),
                        "both planes reach the lifted corners at the intended width for " + id);
                }
            }
        }
    }

    /** Strokes are centred on exact grid runs. Their caps must cover both outward offsets. */
    private static boolean capped(ParticleSystem system, int length, double width) {
        var groups = system.getSpawners();
        if (groups == null || groups.length != 2 || system.getBoundingRadius() < length * .5 + LIFT
                || system.getCullDistance() < Bonds.VIEW_RANGE) return false;
        for (var group : groups) {
            var spawner = ParticleSpawner.getAssetMap().getAsset(group.getSpawnerId());
            if (spawner == null || spawner.getParticle() == null || !spawner.isParticleRotateWithSpawner()
                    || spawner.getParticleLifeSpan() == null || spawner.getParticleLifeSpan().min <= 1) return false;
            var frame = spawner.getParticle().getInitialAnimationFrame();
            var scale = frame == null ? null : frame.getScale();
            if (scale == null || scale.x == null || scale.y == null) return false;
            var along = scale.x.min > scale.y.min ? scale.x : scale.y;
            var across = along == scale.x ? scale.y : scale.x;
            if (along.min < length + 2 * LIFT || along.max > length + .1
                    || across.min != width || across.max != width) return false;
        }
        return true;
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
        // An unselected grass border hides the sides, just like a selection flush with the ground.
        for (int i = -1; i <= 3; i++) for (int j = -1; j <= 3; j++) {
            int bx = x + LAWN_X + i, bz = z + LAWN_Z + j;
            test.place(bx, y + 2, bz, STONE, UP);
            test.place(bx, y + 3, bz, "Soil_Grass", UP);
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

    private static boolean hidden(PretendPlayer visitor) {
        return visitor.particlesLeft().stream().noneMatch(s -> s.startsWith("Kinetic_Glue_"));
    }

    private String mark(String layer, char axis, double u, double h, double v) {
        return "Kinetic_Glue_" + layer + "_" + axis + " " + (x + LAWN_X + u)
            + " " + (y + 3 + h) + " " + (z + LAWN_Z + v);
    }

    /** Three rows and columns, shortened at the far corner after the last block is removed. */
    private Set<String> border(String layer, boolean notch) {
        var edges = new HashSet<String>();
        double top = 1 + LIFT, far = 3 + LIFT, step = 2 + LIFT;
        for (int i = 0; i < 3; i++) {
            double end = notch && i == 2 ? step : far;
            edges.add(mark(layer, 'X', i + .5, top, -LIFT));
            edges.add(mark(layer, 'X', i + .5, top, end));
            edges.add(mark(layer, 'Z', -LIFT, top, i + .5));
            edges.add(mark(layer, 'Z', end, top, i + .5));
        }
        edges.add(mark(layer, 'Y', -LIFT, .5, -LIFT));
        edges.add(mark(layer, 'Y', -LIFT, .5, far));
        edges.add(mark(layer, 'Y', far, .5, -LIFT));
        if (notch) {
            edges.add(mark(layer, 'Y', step, .5, far));
            edges.add(mark(layer, 'Y', step, .5, step));
            edges.add(mark(layer, 'Y', far, .5, step));
        } else {
            edges.add(mark(layer, 'Y', far, .5, far));
        }
        return edges;
    }

    private Set<String> joints(boolean notch) {
        var joins = new HashSet<String>();
        for (int seam = 1; seam <= 2; seam++) {
            int span = notch && seam == 2 ? 2 : 3;
            for (int i = 0; i < span; i++) {
                joins.add(mark("Bond", 'X', i + .5, 1 + LIFT, seam));
                joins.add(mark("Bond", 'Z', seam, 1 + LIFT, i + .5));
            }
            joins.add(mark("Bond", 'Y', seam, .5, -LIFT));
            joins.add(mark("Bond", 'Y', -LIFT, .5, seam));
            if (span == 3) {
                joins.add(mark("Bond", 'Y', seam, .5, 3 + LIFT));
                joins.add(mark("Bond", 'Y', 3 + LIFT, .5, seam));
            }
        }
        return joins;
    }

    /** Compare the actual top and upright packets still visible after cancellations. */
    private void checkLayer(PretendPlayer visitor, String layer, Set<String> expected) {
        var actual = new HashSet<String>();
        for (String effect : visitor.particlesLeft()) {
            if (!effect.startsWith("Kinetic_Glue_" + layer + "_")) continue;
            String[] parts = effect.split(" ");
            double u = Double.parseDouble(parts[1]) - x - LAWN_X;
            double h = Double.parseDouble(parts[2]) - y - 3;
            double v = Double.parseDouble(parts[3]) - z - LAWN_Z;
            if (u >= -1 && u <= 4 && v >= -1 && v <= 4 && h > .25 && h < 1.25) actual.add(effect);
        }
        String detail = "";
        if (!actual.equals(expected)) {
            var missing = new HashSet<>(expected);
            missing.removeAll(actual);
            var extra = new HashSet<>(actual);
            extra.removeAll(expected);
            detail = " missing " + missing + " extra " + extra;
        }
        test.expect(actual.equals(expected), "grass " + layer + " matches " + expected.size()
            + " exact top and side strokes" + detail);
    }

    private void lawn(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        visitor.stand(x + LAWN_X + 1.5, y + 4, z + LAWN_Z + 3.5);
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (!test.expect(head != null && eye != null, "the visitor can look down onto the grass")) {
            then.run();
            return;
        }
        var original = new Rotation3f(head.getRotation());
        long first = pos(LAWN_X, LAWN_Z), last = pos(LAWN_X + 2, LAWN_Z + 2);
        long across = pos(LAWN_X, LAWN_Z + 2);
        // The aim update and saved view can run on different ticks.
        int wait = 2 * Math.max(1, world.getTps() / 5) + 4;
        head.setRotation(Rotation3f.lookAt(new Vector3d(x + LAWN_X + 2.5, y + 4, z + LAWN_Z + 2.5).sub(eye)));
        test.expect(CabinGlue.use(world, ref, first, false) == 0 && CabinGlue.selected(world, ref, first),
            "aim across a three by three square flush with surrounding grass");
        test.later(wait, () -> {
            checkLayer(visitor, "Select", border("Select", false));
            checkLayer(visitor, "Rim", Set.of());
            test.expect(Bonds.group(world, first).length == 1 && CabinGlue.use(world, ref, last, false) == 12,
                "the preview leaves the lawn untouched until the second click joins twelve faces");
        });
        test.later(2 * wait, () -> {
            checkLayer(visitor, "Select", Set.of());
            checkLayer(visitor, "Rim", border("Rim", false));
            checkLayer(visitor, "Bond", joints(false));
            test.place(x + LAWN_X + 2, y + 3, z + LAWN_Z + 2, "air", UP);
        });
        test.later(3 * wait, () -> {
            checkLayer(visitor, "Rim", border("Rim", true));
            checkLayer(visitor, "Bond", joints(true));
            head.setRotation(Rotation3f.lookAt(new Vector3d(x + LAWN_X + 2.5, y + 4, z + LAWN_Z + .5).sub(eye)));
            test.expect(Bonds.group(world, first).length == 8 && CabinGlue.use(world, ref, across, false) == 0,
                "select across the other diagonal with one grass corner missing");
        });
        test.later(4 * wait, () -> {
            checkLayer(visitor, "Select", border("Select", true));
            checkLayer(visitor, "Rim", Set.of());
            checkLayer(visitor, "Bond", joints(true));
            test.expect(CabinGlue.use(world, ref, across, false) == 0 && !CabinGlue.selected(world, ref, across),
                "cancel just the overlaid gold preview");
        });
        test.later(5 * wait, () -> {
            checkLayer(visitor, "Select", Set.of());
            checkLayer(visitor, "Rim", border("Rim", true));
            test.expect(CabinGlue.use(world, ref, first, true) == 10,
                "cancelling the preview preserves exactly ten saved joins for release");
        });
        test.later(6 * wait, () -> {
            for (String layer : List.of("Select", "Rim", "Bond")) checkLayer(visitor, layer, Set.of());
            head.setRotation(original);
            then.run();
        });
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
            test.expect(hidden(visitor), "a viewer without glue sees no outlines or joints");
            bag.setItemStackForSlot(slot, glue, false);
        });
        test.later(2 * wait, () -> {
            var seen = visitor.particlesLeft();
            test.expect(seen.contains(seam(3)) && seen.contains(seam(5)) && !seen.contains(seam(4)) && !gold(visitor),
                "holding glue alone shows both exact seams and skips the loose contact");
            String front = " " + (z + 3 - LIFT);
            String span = "Kinetic_Glue_Rim_X_4 " + (x + 4.0) + " ";
            String upright = " " + (y + 3.5) + front;
            test.expect(seen.containsAll(List.of(
                span + (y + 3 - LIFT) + front, span + (y + 4 + LIFT) + front,
                "Kinetic_Glue_Rim_Y " + (x + 2 - LIFT) + upright,
                "Kinetic_Glue_Rim_Y " + (x + 4.0) + upright,
                "Kinetic_Glue_Rim_Y " + (x + 6 + LIFT) + upright)),
                "the exposed side has a closed four-block outline and a bright divider at the loose contact");
            String edge = "Kinetic_Glue_Bond_Z_16 " + (x + 11.0) + " " + (y + 4 + LIFT) + " " + (z + 10.0);
            String rim = "Kinetic_Glue_Rim_Z_16 " + (x + 10 - LIFT) + " " + (y + 4 + LIFT) + " " + (z + 10.0);
            test.expect(seen.contains(edge) && seen.contains(rim),
                "one centred sixteen-block stroke per long seam and outside edge");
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
            test.expect(hidden(visitor) && CabinGlue.selected(world, ref, pos(2, 3)),
                "stowing the tool hides the outline, joins and preview and retains the corner");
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
            lawn(visitor, () -> {
                if (ItemStack.isEmpty(hand)) bag.removeItemStackFromSlot(slot, false);
                else bag.setItemStackForSlot(slot, hand, false);
                if (active < 0) bar.setActiveSlot(active, ref, store);
                visitor.stand(before.x, before.y, before.z);
                for (int i = -1; i <= 3; i++) for (int j = -1; j <= 3; j++) {
                    int bx = x + LAWN_X + i, bz = z + LAWN_Z + j;
                    Blocks.place(world, bx, y + 3, bz, "air", UP);
                    Blocks.place(world, bx, y + 2, bz, "air", UP);
                }
                then.run();
            });
        });
    }
}
