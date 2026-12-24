package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A drive can carry two independent owner stamps. A plain neighbour can also carry
 * its only bond, which may be added after Dig has already checked the target. */
final class DriveOwnerTests {
    private final SelfTest test;
    private final World world;
    private final Rig hand, generated, marked, conflict, unbound, stone, nativeOnly;
    private final List<Rig> all;

    DriveOwnerTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        hand = survey.new Rig(0, "Kinetic_Shaft", 284);
        generated = survey.new Rig(1, "Kinetic_Shaft", 284);
        marked = survey.new Rig(2, "Kinetic_Shaft", 284);
        conflict = survey.new Rig(3, "Kinetic_Shaft", 284);
        unbound = survey.new Rig(4, "Kinetic_Shaft", 284);
        stone = survey.new Rig(17, "Rock_Stone", 284);
        nativeOnly = survey.new Rig(18, "Kinetic_Shaft", 284);
        all = List.of(hand, generated, marked, conflict, unbound, stone, nativeOnly);
    }

    void run(PretendPlayer owner) {
        all.forEach(r -> r.build(owner, r != unbound));
        test.later(6, () -> all.forEach(Rig::frame));
        test.when(() -> all.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> build(owner));
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }

    private KineticBlock part(Rig r) {
        return BlockEntities.get(KineticBlock.getComponentType(), world, r.px, r.py, r.pz);
    }

    private void stamp(Rig r, UUID id) {
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        ref.getStore().putComponent(ref, PlacedByInteractionComponent.getComponentType(), new PlacedByInteractionComponent(id));
    }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 5, r.pz + 2)).isEmpty();
    }

    private void build(PretendPlayer owner) {
        var id = owner.ref().getUuid();
        test.expect(owner.place(new ItemStack(hand.id), new Vector3i(hand.px, hand.py, hand.pz), RotationTuple.NONE),
            "pay for a normally hand-placed shaft");
        for (var r : List.of(generated, marked, conflict, unbound, stone, nativeOnly)) {
            test.place(r.px, r.py, r.pz, r.id, Direction.UP);
        }
        test.place(stone.px + 1, stone.py, stone.pz, "Kinetic_Shaft", Direction.UP);
        var ref = BlockModule.getBlockEntity(world, marked.px, marked.py, marked.pz);
        ref.getStore().ensureAndGetComponent(ref, LaserEndpoint.getComponentType());
        for (var r : List.of(marked, conflict, unbound)) part(r).installed(id, null);
        stamp(conflict, new UUID(0, 77));
        stamp(nativeOnly, id);
        test.later(world.getTps(), () -> check(id));
    }

    private void check(UUID id) {
        test.expect(id.equals(HandFixtureTests.owner(world, hand)) && id.equals(part(hand).builder()),
            "native placement stamps both the installer and drive authority");
        test.expect(HandFixtureTests.owner(world, generated) == null && part(generated).builder() == null,
            "a generated drive carries no attribution");
        var changed = new AtomicBoolean();
        long shaft = BlockPos.offset(pos(stone), Direction.EAST);
        var claims = MachinePermissions.register(c -> {
            if (c.world() == world && c.kind() == MachinePermissions.Kind.BREAK && FieldMachines.BREAKER.equals(c.action())
                    && id.equals(c.builder()) && BlockPos.pack(c.x(), c.y(), c.z()) == pos(stone)
                    && stone.breaker().progressShare() > .9 && !changed.get())
                changed.set(Bonds.join(world, pos(stone), shaft) == 1);
            return MachinePermissions.Decision.PASS;
        });
        all.forEach(r -> r.breaker().setEnergy(5240));
        test.later(4 * world.getTps(), () -> {
            claims.close();
            test.expect(changed.get() && Bonds.linked(world, pos(stone), shaft),
                "Dig keeps a drive bond added to the stone end during approval");
            for (var r : List.of(generated, marked, conflict, unbound, stone)) {
                test.expect(r.id.equals(Blocks.type(world, r.px, r.py, r.pz).getId()) && r.breaker().getAmount() == 5240
                        && r.breaker().output().isEmpty() && clean(r),
                    "retain untouched " + r.id + " at " + r.px + "/" + r.pz + " with all its budget");
            }
            for (var r : List.of(hand, nativeOnly)) recovered(r, r.id);
            Bonds.release(world, pos(stone));
            if (part(conflict) != null) stamp(conflict, id);
            test.later(4 * world.getTps(), () -> {
                recovered(conflict, conflict.id);
                recovered(stone, "Rock_Stone_Cobble");
                test.expect("Kinetic_Shaft".equals(Blocks.type(world, stone.px + 1, stone.py, stone.pz).getId()),
                    "releasing and digging ordinary stone leaves the adjacent shaft intact");
            });
        });
    }

    private void recovered(Rig r, String id) {
        var drops = Containers.stacks(r.breaker().output());
        test.expect(Blocks.type(world, r.px, r.py, r.pz) == BlockType.EMPTY && r.breaker().getAmount() == 0
                && drops.equals(List.of(new ItemStack(id))) && clean(r),
            "recover one " + id + " at " + r.px + "/" + r.pz + " · " + drops);
    }
}
