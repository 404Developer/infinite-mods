package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.Drills;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.SpeedController;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;

/** No inventory migration. Leave a configured, working, protected or linked machine intact. */
final class RotaryGuardTests {
    private final SelfTest test;
    private final World world;
    private final List<Rig> rigs = new ArrayList<>();

    RotaryGuardTests(ConstructionCatalogueTests plot) {
        test = plot.test();
        world = plot.world();
        for (var name : List.of("Millstone", "Press", "Drill", "Mechanical_Pump", "Deployer",
                "Crushing_Wheel", "Large_Water_Wheel", "Rotation_Speed_Controller", "Chain_Conveyor", "Chain_Junction",
                "Dynamo", "Fan", "Valve_Handle", "Mixer", "Mechanical_Saw", "Chain_Drive", "Windmill_Bearing",
                "Sequenced_Gearshift", "Mechanical_Piston", "Weighted_Ejector")) {
            rigs.add(plot.new Rig(rigs.size(), "Kinetic_" + name, 246));
        }
        for (int i = 0; i < 4; i++) rigs.add(plot.new Rig(i, "Kinetic_Rope_Pulley", 236));
    }

    void run(PretendPlayer owner, Runnable next) {
        rigs.forEach(r -> r.build(owner));
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 20 * world.getTps(), () ->
            supply(owner.ref().getUuid(), next));
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private static long offset(Rig r, int dx, int dy, int dz) { return BlockPos.offset(pos(r), dx, dy, dz); }
    private BlockType type(Rig r) { return Blocks.withoutState(Blocks.type(world, r.px, r.py, r.pz)); }
    private KineticBlock part(Rig r) {
        return BlockEntities.get(KineticBlock.getComponentType(), world, r.px, r.py, r.pz);
    }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    private void put(Rig r, int dx, int dy, int dz, String id) {
        test.place(r.px + dx, r.py + dy, r.pz + dz, id, Direction.UP);
    }

    private void supply(UUID owner, Runnable next) {
        var mill = rigs.get(0);
        var press = rigs.get(1);
        var crusher = rigs.get(5);
        var wheel = rigs.get(6);
        var piston = rigs.get(18);
        var ejector = rigs.get(19);
        for (var r : rigs) {
            var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            test.expect(port != null && port.insert(new ItemStack(r.id), false) == 1, "load rotary guard " + r.id);
            r.placer().setEnergy(400);
        }
        var deniedWall = new AtomicBoolean();
        var deniedDrop = new AtomicBoolean();
        // The wall must lie beyond the three-row stroke or a blocked job can
        // legitimately find a second mount beside the test target.
        for (int i = 20; i < 24; i++) {
            if (i != 20) put(rigs.get(i), 0, 0, 1, "Rock_Stone");
            if (i != 21) put(rigs.get(i), 0, -1, 0, "air");
        }
        var intake = new AtomicBoolean();
        var connection = new AtomicBoolean();
        var flow = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.PLACER.equals(c.action()) || !owner.equals(c.builder()))
                return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(press) && press.placer().progressShare() > .9 && connection.compareAndSet(false, true))
                put(press, 1, 0, 0, "Kinetic_Shaft");
            if (c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            if (cell == offset(rigs.get(22), 0, 0, 1)) deniedWall.set(true);
            else if (cell == offset(rigs.get(23), 0, -2, 0)) deniedDrop.set(true);
            else if (cell == offset(mill, 0, 1, 0)) intake.set(true);
            else if (cell == offset(wheel, 2, 0, 1)) flow.set(true);
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        put(crusher, 2, 0, 0, crusher.id);
        put(piston, 0, -1, 0, "air");
        put(ejector, 0, 1, 0, "Rock_Stone");
        test.later(2 * world.getTps(), () -> {
            policy.close();
            test.expect(intake.get() && flow.get() && connection.get(),
                "check the pickup and outer flow cells and recheck the press shaft before payment");
            test.expect(deniedWall.get() && deniedDrop.get(), "check the pulley wall and clear run before installation");
            for (var r : List.of(mill, press, crusher, wheel, piston, ejector, rigs.get(20), rigs.get(21), rigs.get(22), rigs.get(23))) {
                test.expect(type(r) == BlockType.EMPTY && clean(r) && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))),
                    "blocked Placer keeps one " + r.id + " and its entire budget");
            }
            put(rigs.get(20), 0, 0, 1, "Rock_Stone");
            put(rigs.get(21), 0, -1, 0, "air");
            put(press, 1, 0, 0, "air");
            put(crusher, 2, 0, 0, "air");
            put(piston, 0, -1, 0, "Rock_Stone");
            put(ejector, 0, 1, 0, "air");
            test.later(2 * world.getTps(), () -> {
                boolean ready = true;
                for (var r : rigs) ready &= test.expect(r.id.equals(type(r).getId()) && part(r) != null
                        && owner.equals(part(r).builder()) && r.placer().input().isEmpty() && r.placer().getAmount() == 0
                        && clean(r), "one paid rotary installation after clearance " + r.id);
                if (ready) protect(owner, next);
                else next.run();
            });
        });
    }

    private void protect(UUID owner, Runnable next) {
        var mill = rigs.get(0);
        var press = rigs.get(1);
        var drill = rigs.get(2);
        var pump = rigs.get(3);
        var arm = rigs.get(4);
        var crusher = rigs.get(5);
        var wheel = rigs.get(6);
        var speed = rigs.get(7);
        var conveyor = rigs.get(8);
        var junction = rigs.get(9);
        var dynamo = rigs.get(10);
        var fan = rigs.get(11);
        var valve = rigs.get(12);
        var mixer = rigs.get(13);
        var saw = rigs.get(14);
        var chain = rigs.get(15);
        var bearing = rigs.get(16);
        var shifter = rigs.get(17);
        var piston = rigs.get(18);
        var ejector = rigs.get(19);

        test.expect(Bonds.join(world, pos(press), offset(press, 0, -1, 0)) == 1, "bond the stationary press to its floor");
        put(drill, 0, 0, 1, "Rock_Stone");
        test.expect(Drills.sample(world, drill.px, drill.py, drill.pz), "sample a drill target");
        put(drill, 0, 0, 1, "air");
        var drive = MechanicalPump.at(world, pump.px, pump.py, pump.pz);
        var hand = Deployer.at(world, arm.px, arm.py, arm.pz);
        test.expect(drive != null && owner.equals(drive.owner()) && hand != null && owner.equals(hand.owner()),
            "both working components carry the paid installer's UUID");
        test.expect(MechanicalPumps.reverse(world, pump.px, pump.py, pump.pz) && hand.configure(null, true),
            "reverse the pump and enable a striking arm");
        put(crusher, 2, 0, 0, crusher.id);
        test.expect(SpeedController.set(world, speed.px, speed.py, speed.pz, 77), "set a saved RPM");
        var spools = new SimpleItemContainer((short) 1);
        spools.setItemStackForSlot((short) 0, new ItemStack(ChainConveyors.SPOOL, 16), false);
        test.expect(ChainConveyors.link(world, pos(conveyor), pos(junction), spools, (short) 0).startsWith("Linked"),
            "link a conveyor and junction across the gap using actual spools");
        test.expect(BlockSides.setEnergy(world, dynamo.px, dynamo.py, dynamo.pz, Direction.UP, SideMode.OFF),
            "close a dynamo socket");
        test.place(fan.px, fan.py, fan.pz - 1, "Kinetic_Creative_Motor", Direction.SOUTH);
        test.expect(ValveHandle.configure(world, valve.px, valve.py, valve.pz, 90), "set the valve handle throw");
        part(mixer).installed(new UUID(3, 33), null);
        for (short i = 0; i < 4; i++) saw.breaker().output().setItemStackForSlot(i, new ItemStack("Rock_Stone"), false);
        put(chain, 1, 0, 0, "Signals_Constant");
        var network = KineticNetworks.of(world);
        network.reserveOrbit(offset(bearing, 0, 3, 0), new long[] {pos(bearing)});
        var step = Sequencer.get(world, shifter.px, shifter.py, shifter.pz).step(0);
        test.expect(Sequencer.set(world, shifter.px, shifter.py, shifter.pz, 0, step.adjust(1)),
            "edit a stopped sequencer");
        put(piston, 1, 0, 0, "Kinetic_Shaft");
        put(rigs.get(20), 0, 0, 1, "air");
        put(rigs.get(21), 0, -1, 0, "Rock_Stone");
        var intake = new AtomicBoolean();
        var deniedWall = new AtomicBoolean();
        var changedDrop = new AtomicBoolean();

        var changed = new AtomicBoolean();
        var flow = new AtomicBoolean();
        var hay = new ItemStack("Ingredient_Hay");
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.BREAKER.equals(c.action()) || !owner.equals(c.builder()))
                return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(mill) && mill.breaker().progressShare() > .9 && !changed.get())
                changed.set(Millstones.use(world, mill.px, mill.py, mill.pz, hay, new ArrayList<>()) == 1);
            var line = rigs.get(23);
            if (cell == pos(line) && line.breaker().progressShare() > .9 && changedDrop.compareAndSet(false, true))
                put(line, 0, -2, 0, "Rock_Stone");
            if (c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            if (cell == offset(ejector, 0, 1, 0)) intake.set(true);
            else if (cell == offset(rigs.get(22), 0, 0, 1)) deniedWall.set(true);
            else if (cell == offset(wheel, 2, 0, 1)) flow.set(true);
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        rigs.forEach(r -> r.breaker().setEnergy(5240));
        test.later(4 * world.getTps(), () -> {
            policy.close();
            test.expect(changed.get() && flow.get() && intake.get(), "late mill cargo, protected outer wheel flow and ejector intake all prevent Dig");
            test.expect(deniedWall.get() && changedDrop.get(), "recheck the wall and the newly obstructed cable before Dig");
            var motor = network.node(fan.px, fan.py, fan.pz);
            test.expect(motor != null && motor.isTurning(), "the guarded fan is actually running");
            for (var r : rigs) {
                var output = Containers.stacks(r.breaker().output());
                test.expect(type(r).getId().equals(r.id) && r.breaker().getAmount() == 5240
                        && (r == saw ? output.size() == 4 && output.stream().allMatch(s -> s.equals(new ItemStack("Rock_Stone")))
                            : output.isEmpty()) && clean(r), "Dig preserves protected " + r.id + " with its outlet and budget");
            }
            var taken = new ArrayList<ItemStack>();
            Millstones.use(world, mill.px, mill.py, mill.pz, null, taken);
            test.expect(taken.equals(List.of(hay)), "withdraw exactly the original mill cargo after the held job");
            Bonds.release(world, pos(press));
            Drills.sample(world, drill.px, drill.py, drill.pz);
            MechanicalPumps.reverse(world, pump.px, pump.py, pump.pz);
            hand.configure(null, false);
            put(crusher, 2, 0, 0, "air");
            SpeedController.set(world, speed.px, speed.py, speed.pz, 16);
            BlockSides.setEnergy(world, dynamo.px, dynamo.py, dynamo.pz, Direction.UP, SideMode.EXPORT);
            put(fan, 0, 0, -1, "air");
            ValveHandle.configure(world, valve.px, valve.py, valve.pz, 45);
            part(mixer).installed(owner, null);
            saw.breaker().output().clear();
            put(chain, 1, 0, 0, "air");
            network.reserveOrbit(offset(bearing, 0, 3, 0), new long[0]);
            Sequencer.set(world, shifter.px, shifter.py, shifter.pz, 0, step);
            put(piston, 1, 0, 0, "air");
            put(rigs.get(20), 0, 0, 1, "Rock_Stone");
            put(rigs.get(23), 0, -2, 0, "air");
            test.later(5 * world.getTps(), () -> {
                for (var r : rigs) {
                    if (r == rigs.get(21)) {
                        test.expect(GantryDisplays.mounted(world, offset(r, 0, -1, 0)) && r.id.equals(type(r).getId())
                                && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty() && clean(r),
                            "a pulley with a real mounted floor stays intact even while stopped");
                        r.breaker().setEnergy(0);
                    } else if (r == conveyor || r == junction) {
                        var chainNode = ChainNode.at(world, r.px, r.py, r.pz);
                        test.expect(chainNode != null && chainNode.connections() == 1 && r.breaker().getAmount() == 5240
                                && r.breaker().output().isEmpty() && clean(r), "persistent linked " + r.id + " stays intact");
                        r.breaker().setEnergy(0);
                    } else {
                        test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0 && clean(r)
                                && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id))),
                            "clear and recover " + r.id + " exactly once after the held job");
                    }
                }
                next.run();
            });
        });
    }
}
