package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.power.EnclosedDrives;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;

/** Exercise a known drive catalogue independently of inlet discovery. */
final class DriveFixtureTests {
    private final SelfTest test;
    private final World world;
    private final List<Rig> rigs = new ArrayList<>();

    DriveFixtureTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        for (var name : List.of("Shaft", "Encased_Shaft", "Cogwheel", "Encased_Cogwheel", "Large_Cogwheel",
                "Encased_Large_Cogwheel", "Gearbox", "Flywheel", "Gearshift", "Clutch", "Speed_Gauge", "Stress_Gauge")) {
            rigs.add(survey.new Rig(5 + rigs.size(), "Kinetic_" + name, 284));
        }
    }

    void run(PretendPlayer owner) {
        rigs.forEach(r -> r.build(owner));
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> supply(owner));
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private KineticBlock part(Rig r) {
        return BlockEntities.get(KineticBlock.getComponentType(), world, r.px, r.py, r.pz);
    }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 5, r.pz + 2)).isEmpty();
    }

    private void supply(PretendPlayer owner) {
        for (var name : List.of("Surprise_Clock", "Belt_Start", "Mounted_Copper_Backtank",
                "Mounted_Adamantite_Backtank")) {
            var stock = new ItemStack("Kinetic_" + name);
            test.expect(stock.isValid() && !rigs.getFirst().placer().takes(stock), "protect specialist drive " + name);
        }
        for (var r : rigs) {
            var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            var stock = new ItemStack(r.id);
            test.expect(port != null && port.insert(ItemEnergy.with(stock, 20, 60), false) == 0
                    && port.insert(stock, true) == 1 && r.placer().input().isEmpty() && port.insert(stock, false) == 1,
                "admit one plain " + r.id + " but no metadata");
            r.placer().setEnergy(400);
        }
        blockedPlacement(owner);
    }

    private static long offset(Rig r, int dx, int dy, int dz) { return BlockPos.offset(pos(r), dx, dy, dz); }

    private void put(Rig r, int dx, int dy, int dz, String id) {
        test.place(r.px + dx, r.py + dy, r.pz + dz, id, Direction.UP);
    }

    private void orbit(Rig r, int dx, boolean active) {
        KineticNetworks.of(world).reserveOrbit(offset(r, 0, 3, 0),
            active ? new long[] {offset(r, dx, 0, 0)} : new long[0]);
    }

    private void blockedPlacement(PretendPlayer owner) {
        var floor = rigs.get(0);
        var glued = rigs.get(1);
        var cog = rigs.get(2);
        var denied = rigs.get(3);
        var wide = rigs.get(4);
        var switchable = rigs.get(9);
        put(floor, 0, -1, 0, "air");
        put(glued, 0, -2, 0, "Rock_Stone");
        test.expect(Bonds.join(world, offset(glued, 0, -2, 0), offset(glued, 0, -1, 0)) == 1,
            "glue an ordinary stone foundation to the stone beneath it");
        put(cog, 1, 0, 1, "Kinetic_Large_Cogwheel");
        put(rigs.get(5), 1, 0, 1, "Rock_Stone");
        orbit(rigs.get(6), 0, true);
        orbit(rigs.get(7), 1, true);
        put(rigs.get(8), 1, 0, 0, "Signals_Constant");
        put(rigs.get(10), 0, 1, 0, "Kinetic_Shaft");
        put(rigs.get(11), 1, 0, 0, "Circuitry_Cable");
        var support = new AtomicBoolean();
        var rim = new AtomicBoolean();
        var changed = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.PLACER.equals(c.action())
                    || !owner.ref().getUuid().equals(c.builder())) return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(switchable) && switchable.placer().progressShare() > .9 && changed.compareAndSet(false, true))
                put(switchable, 1, 0, 0, "Signals_Constant");
            if (c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            if (cell == offset(denied, 0, -1, 0)) support.set(true);
            else if (cell == offset(wide, 1, 0, 1)) rim.set(true);
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        test.later(2 * world.getTps(), () -> {
            policy.close();
            test.expect(support.get() && rim.get() && changed.get(),
                "check protected support, clear rim and a last-moment connection before payment");
            for (var r : rigs) {
                test.expect(type(r) == BlockType.EMPTY && clean(r) && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))),
                    "hold one blocked " + r.id + " with its full placement budget");
            }
            put(floor, 0, -1, 0, "Rock_Stone");
            Bonds.release(world, offset(glued, 0, -1, 0));
            put(glued, 0, -2, 0, "air");
            put(cog, 1, 0, 1, "air");
            put(rigs.get(5), 1, 0, 1, "air");
            orbit(rigs.get(6), 0, false);
            orbit(rigs.get(7), 1, false);
            for (int i : List.of(8, 9, 11)) put(rigs.get(i), 1, 0, 0, "air");
            put(rigs.get(10), 0, 1, 0, "air");
            test.later(2 * world.getTps(), () -> inspect(owner));
        });
    }

    private void inspect(PretendPlayer owner) {
        boolean ready = true;
        for (var r : rigs) {
            var part = part(r);
            var node = KineticNetworks.of(world).node(r.px, r.py, r.pz);
            ready &= test.expect(r.id.equals(type(r).getId()) && part != null && part.front(Blocks.rotation(world, r.px, r.py, r.pz)) == Direction.UP
                    && owner.ref().getUuid().equals(part.builder()) && node != null && node.network().size() == 1
                    && r.placer().getAmount() == 0 && r.placer().input().isEmpty() && clean(r),
                "powered isolated " + r.id + " placed once · actual " + type(r).getId() + " · builder "
                    + (part == null ? null : part.builder()) + " · network " + (node == null ? null : node.network().status()));
            test.expect(FieldFixtures.player(world, pos(r), type(r), owner.ref().getUuid()) == null
                    && FieldFixtures.optical(world, pos(r), type(r), owner.ref().getUuid()) == null,
                "the automatic drive rule remains limited to Dig for " + r.id);
        }
        if (ready) blockDig(owner);
    }

    private void blockDig(PretendPlayer owner) {
        var glued = rigs.get(0);
        var stale = rigs.get(1);
        var cog = rigs.get(2);
        var cap = rigs.get(3);
        var large = rigs.get(4);
        var foreign = rigs.get(5);
        var turning = rigs.get(6);
        var wheel = rigs.get(7);
        var gearshift = rigs.get(8);
        var clutch = rigs.get(9);
        var gauge = rigs.get(10);
        var full = rigs.get(11);
        var network = KineticNetworks.of(world);
        var id = owner.ref().getUuid();
        test.expect(Bonds.join(world, offset(glued, 0, -1, 0), pos(glued)) == 1, "glue a stationary shaft to its stone floor");
        part(stale).installed(id, "another drive site");
        put(cog, 1, 0, 1, "Kinetic_Large_Cogwheel");
        test.expect(EnclosedDrives.toggle(world, cap.px, cap.py, cap.pz, Direction.UP), "change the encased gear's upper axle");
        part(foreign).installed(new UUID(5, 11), null);
        test.place(turning.px + 1, turning.py, turning.pz, "Kinetic_Creative_Motor", Direction.WEST);
        orbit(wheel, 1, true);
        test.expect(network.setShifted(gearshift.px, gearshift.py, gearshift.pz, true), "shift the unstressed drive");
        put(clutch, 1, 0, 0, "Signals_Constant");
        for (short i = 0; i < 4; i++) full.breaker().output().setItemStackForSlot(i, new ItemStack("Rock_Stone"), false);
        var rim = new AtomicBoolean();
        var changed = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.BREAKER.equals(c.action())
                    || !id.equals(c.builder())) return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(gauge) && gauge.breaker().progressShare() > .9 && !changed.get())
                changed.set(Bonds.join(world, offset(gauge, 0, -1, 0), pos(gauge)) == 1);
            if (c.kind() != MachinePermissions.Kind.USE || cell != offset(large, 1, 0, 1)) return MachinePermissions.Decision.PASS;
            rim.set(true);
            return MachinePermissions.Decision.DENY;
        });
        rigs.forEach(r -> r.breaker().setEnergy(5240));
        test.later(4 * world.getTps(), () -> {
            policy.close();
            test.expect(changed.get() && rim.get() && Bonds.group(world, pos(gauge)).length == 2,
                "a last-minute glue bond and protected wheel rim prevent the cut");
            var meshed = network.node(cog.px, cog.py, cog.pz);
            var motor = network.node(turning.px, turning.py, turning.pz);
            test.expect(meshed != null && meshed.network().size() == 2 && !meshed.isTurning()
                    && motor != null && motor.isTurning(), "one idle diagonal mesh and one active rotating gearbox");
            for (var r : rigs) {
                var drops = Containers.stacks(r.breaker().output());
                test.expect(Blocks.withoutState(type(r)).getId().equals(r.id) && r.breaker().getAmount() == 5240
                        && (r == full ? drops.size() == 4 && drops.stream().allMatch(s -> s.equals(new ItemStack("Rock_Stone")))
                            : drops.isEmpty()) && clean(r), "hold protected " + r.id + " without changing its outlet or payment");
            }
            Bonds.release(world, pos(glued));
            Bonds.release(world, pos(gauge));
            part(stale).installed(id, null);
            put(cog, 1, 0, 1, "air");
            EnclosedDrives.toggle(world, cap.px, cap.py, cap.pz, Direction.UP);
            part(foreign).installed(id, null);
            put(turning, 1, 0, 0, "air");
            orbit(wheel, 1, false);
            network.setShifted(gearshift.px, gearshift.py, gearshift.pz, false);
            put(clutch, 1, 0, 0, "air");
            full.breaker().output().clear();
            test.later(5 * world.getTps(), this::done);
        });
    }

    private void done() {
        for (var r : rigs) {
            var stock = Containers.stacks(r.breaker().output());
            test.expect(type(r) == BlockType.EMPTY && part(r) == null && r.breaker().getAmount() == 0
                    && stock.equals(List.of(new ItemStack(r.id))) && clean(r)
                    && KineticNetworks.of(world).node(r.px, r.py, r.pz) == null,
                "Dig returns one " + r.id + " for 5,240 E with no extra world copy · actual "
                    + type(r).getId() + " " + r.breaker().getAmount() + " " + stock);
        }
    }
}
