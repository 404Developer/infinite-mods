package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.building.Cladding;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.GardenVessel;
import com.hytaleinfinite.kinetic.fluid.ItemDrain;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.instruments.Frequency;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Opposing paid heads for stock that must remain disconnected and at its factory settings. */
final class IdlePartTests {
    private static final List<String> PARTS = List.of(
        "Kinetic_Cladding_Block", "Kinetic_Cladding_Panel", "Kinetic_Cladding_Bars", "Kinetic_Cladding_Step",
        "Kinetic_Fluid_Pipe", "Kinetic_Encased_Fluid_Pipe", "Kinetic_Filtered_Fluid_Pipe",
        "Kinetic_Glass_Fluid_Pipe", "Kinetic_Industrial_Filter", "Kinetic_Analog_Lever",
        "Kinetic_Pulse_Repeater", "Kinetic_Pulse_Extender", "Kinetic_Powered_Latch", "Kinetic_Toggle_Latch",
        "Kinetic_Number_Tube", "Kinetic_Indicator_Lamp", "Kinetic_Control_Stand", "Kinetic_Outfit_Stand",
        "Kinetic_Item_Placard", "Kinetic_Workshop_Sign", "Kinetic_Workshop_Bell", "Kinetic_Veil_Bell",
        "Kinetic_Basin", "Kinetic_Burner", "Kinetic_Chute", "Kinetic_Smart_Chute", "Kinetic_Spout",
        "Kinetic_Item_Drain", "Kinetic_Apiary", "Kinetic_Cauldron", "Kinetic_Fan_Nozzle",
        "Kinetic_Threshold_Switch", "Kinetic_Boiler_Gauge", "Kinetic_Steam_Whistle", "Kinetic_Mobile_Chest",
        "Kinetic_Mobile_Tank", "Kinetic_Mobile_Drill", "Kinetic_Mobile_Saw", "Kinetic_Mobile_Harvester",
        "Kinetic_Mobile_Deployer", "Kinetic_Mobile_Plough", "Kinetic_Mobile_Roller",
        "Kinetic_Portable_Item_Interface", "Kinetic_Portable_Fluid_Interface", "Kinetic_Item_Hatch",
        "Kinetic_Belt_Tunnel", "Kinetic_Sorting_Tunnel", "Kinetic_Funnel", "Kinetic_Filtered_Funnel",
        "Kinetic_Display_Link", "Kinetic_Wireless_Link", "Kinetic_Smart_Observer", "Kinetic_Crafting_Plan",
        "Kinetic_Symmetry_Mirror", "Kinetic_Blueprint_Printer", "Kinetic_Chain_Station", "Kinetic_Contact",
        "Kinetic_Sticker", "Kinetic_Motion_Control", "Kinetic_Extension_Pole");
    private final ConstructionCatalogueTests plot;
    private final SelfTest test;
    private final World world;
    private final List<Rig> parts = new ArrayList<>();

    IdlePartTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 64);
        for (String id : PARTS) parts.add(plot.new Rig(parts.size(), id, 295 - 10 * (parts.size() / 20)));
    }

    static boolean stock(String id) { return PARTS.contains(id); }
    private long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private long floor(Rig r) { return BlockPos.offset(pos(r), Direction.DOWN); }
    private Rig part(String key) { return parts.get(PARTS.indexOf("Kinetic_" + key)); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private int loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 5, r.pz + 2)).size();
    }

    void run(PretendPlayer owner, Runnable done) {
        var loaded = PeerWorld.prepare(world, plot.x(), 264, plot.z(), () -> true)
            .thenCombine(PeerWorld.prepare(world, plot.x(), 296, plot.z(), () -> true), (a, b) -> a && b);
        test.when(loaded::isDone, 30 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load detached workshop fittings")) {
                done.run();
                return;
            }
            var ref = owner.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            owner.stand(plot.x() + 1.5, 300, plot.z() + 1.5);
            test.later(12, () -> build(owner, () -> {
                Player.setGameMode(ref, mode, store);
                owner.stand(start.x, start.y, start.z);
                done.run();
            }));
        });
    }

    private void build(PretendPlayer owner, Runnable done) {
        parts.forEach(r -> r.build(owner));
        test.later(6, () -> parts.forEach(Rig::frame));
        test.when(() -> parts.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            for (var r : parts) {
                var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                var item = new ItemStack(r.id);
                test.expect(port != null && port.insert(ItemEnergy.with(item, 1, 2), false) == 0
                    && port.insert(item, true) == 1 && r.placer().input().isEmpty()
                    && port.insert(item, false) == 1, "catalogue inlet " + r.id);
                r.placer().setEnergy(400);
            }
            test.later(5 * world.getTps(), () -> installed(owner, done));
        });
    }

    private void installed(PretendPlayer owner, Runnable done) {
        for (var r : parts) {
            test.expect(r.id.equals(Blocks.withoutState(type(r)).getId()) && r.placer().input().isEmpty()
                    && r.placer().getAmount() == 0 && loose(r) == 0
                    && owner.ref().getUuid().equals(HandFixtureTests.owner(world, r))
                    && Blocks.rotate(Blocks.rotation(world, r.px, r.py, r.pz), 0, 1, 0).y == 1,
                "catalogue install " + r.id + " got " + type(r).getId() + " " + r.placer().status());
            if (FluidPipe.isPipe(r.id)) {
                var pipe = FluidPipe.at(world, r.px, r.py, r.pz);
                test.expect(pipe != null && owner.ref().getUuid().equals(pipe.owner()),
                    "a powered installation sets the real pipe owner for " + r.id);
            }
            if (type(r) != BlockType.EMPTY) r.breaker().setEnergy(5240);
        }
        test.later(4 * world.getTps(), () -> {
            for (var r : parts) {
                var drops = Containers.stacks(r.breaker().output());
                int count = loose(r);
                test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                        && drops.equals(List.of(new ItemStack(r.id))) && count == 0
                        && "Rock_Stone".equals(Blocks.type(world, r.px, r.py - 1, r.pz).getId()),
                    "catalogue recover " + r.id + " as " + r.id + " got " + type(r).getId()
                        + " " + r.breaker().status() + " " + drops + " loose " + count);
            }
            if (parts.stream().allMatch(r -> type(r) == BlockType.EMPTY)) hand(owner, done);
            else done.run();
        });
    }

    private void hand(PretendPlayer owner, Runnable done) {
        for (var r : parts) {
            r.placer().setEnergy(0);
            r.breaker().output().clear();
            r.breaker().setEnergy(0);
            test.expect(owner.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                "hand fit disconnected " + r.id);
        }
        test.later(8, () -> {
            for (var r : parts) {
                test.expect(owner.ref().getUuid().equals(HandFixtureTests.owner(world, r)), "paid hand stamp " + r.id);
                r.breaker().setEnergy(5240);
            }
            test.later(5 * world.getTps(), () -> {
                for (var r : parts) {
                    test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0 && loose(r) == 0
                            && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id))),
                        "Dig recovers one hand-fitted " + r.id + " · " + type(r).getId());
                }
                if (parts.stream().allMatch(r -> type(r) == BlockType.EMPTY)) protect(owner, done);
                else done.run();
            });
        });
    }

    private void protect(PretendPlayer owner, Runnable done) {
        var finish = part("Cladding_Block");
        var glued = part("Cladding_Bars");
        var changed = part("Cladding_Step");
        var linked = part("Fluid_Pipe");
        var denied = part("Filtered_Fluid_Pipe");
        var late = part("Industrial_Filter");
        var tuned = part("Pulse_Extender");
        var memory = part("Toggle_Latch");
        var stranger = part("Workshop_Bell");
        var basin = part("Basin");
        var heat = part("Burner");
        var bend = part("Chute");
        var filter = part("Smart_Chute");
        var drain = part("Item_Drain");
        var spout = part("Spout");
        var pot = part("Cauldron");
        var sensor = part("Threshold_Switch");
        var hive = part("Apiary");
        var chest = part("Mobile_Chest");
        var tank = part("Mobile_Tank");
        var tool = part("Mobile_Deployer");
        var dock = part("Portable_Item_Interface");
        var hatch = part("Item_Hatch");
        var gate = part("Filtered_Funnel");
        var radar = part("Smart_Observer");
        var radio = part("Wireless_Link");
        var printer = part("Blueprint_Printer");
        var pole = part("Extension_Pole");
        var held = List.of(finish, glued, changed, linked, denied, late, tuned, memory, stranger, basin,
            heat, bend, filter, drain, spout, pot, sensor, hive, chest, tank, tool, dock, hatch, gate, radar,
            radio, printer, pole);
        for (var r : held) {
            r.breaker().output().clear();
            test.expect(owner.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                "install a protected " + r.id);
        }
        test.later(9, () -> {
            var hand = new SimpleItemContainer((short) 1);
            hand.setItemStackForSlot((short) 0, new ItemStack("Rock_Basalt"));
            Cladding.use(world, pos(finish), false, hand, (short) 0);
            test.expect(hand.isEmpty() && "Rock_Basalt".equals(Cladding.at(world, pos(finish)).material()),
                "a real finish is held inside the frame");
            test.expect(Bonds.join(world, floor(glued), pos(glued)) == 1, "glue an unused frame to its floor");
            test.place(linked.px + 1, linked.py, linked.pz, linked.id, Direction.UP);
            Controls.configure(world, tuned.px, tuned.py, tuned.pz, 35);
            test.expect(Controls.flip(world, memory.px, memory.py, memory.pz), "set an unconnected latch");
            var ref = BlockModule.getBlockEntity(world, stranger.px, stranger.py, stranger.pz);
            ref.getStore().putComponent(ref, PlacedByInteractionComponent.getComponentType(),
                new PlacedByInteractionComponent(UUID.randomUUID()));
            var stone = new ItemStack("Rock_Basalt");
            test.expect(Basins.at(world, basin.px, basin.py, basin.pz).insert(stone, false) == 1
                    && Burners.at(world, heat.px, heat.py, heat.pz).feed(new ItemStack("Ingredient_Fire_Essence"), false),
                "a basin ingredient and a burning ember are real contents");
            test.place(bend.px + 1, bend.py + 2, bend.pz, bend.id, Direction.UP);
            var smart = Chutes.at(world, filter.px, filter.py, filter.pz);
            smart.sample(stone);
            var gauge = ThresholdSwitch.at(world, sensor.px, sensor.py, sensor.pz);
            gauge.configure(17, 42, false, gauge.kind());
            var supply = Spout.at(world, spout.px, spout.py, spout.pz);
            var bowl = GardenVessel.at(world, pot.px, pot.py, pot.pz).fluidPort(null);
            test.expect(bowl.insert("Water", 17, false) == 17 && supply.insert("Water", 17, false) == 17,
                "separate tiny charges in the cauldron and Spout");
            test.place(hive.px + 2, hive.py - 1, hive.pz, "Soil_Grass", Direction.UP);
            test.place(hive.px + 2, hive.py, hive.pz, "Plant_Flower_Bushy_Red", Direction.UP);
            var box = MobileHold.at(world, chest.px, chest.py, chest.pz);
            var valve = MobileHold.at(world, tank.px, tank.py, tank.pz).fluidPort(null);
            var arm = MobileTool.at(world, pos(tool));
            arm.thrownUntil(world.getTick() + 20 * world.getTps());
            test.expect(box.port(null).insert(stone, false) == 1 && valve.insert("Water", 1, false) == 1,
                "store one block and a single mB in two independent mobile holds");
            test.place(dock.px + 2, dock.py, dock.pz, dock.id, Direction.UP);
            var access = HandlingUnit.at(world, hatch.px, hatch.py, hatch.pz);
            var sorter = BeltGate.at(world, gate.px, gate.py, gate.pz);
            sorter.sample(0, stone);
            var observer = Instrument.at(world, radar.px, radar.py, radar.pz);
            test.expect(access.configureFilter(HandlingFilter.read(new ItemStack("Kinetic_Item_Filter")).sample(stone))
                    && observer.observe(Instrument.Mode.ITEMS, stone)
                    && Instruments.tune(world, radio.px, radio.py, radio.pz, Frequency.numbered(9)),
                "set an item hatch filter, a funnel sample, an observer rule and a radio frequency");
            var bench = BlueprintStation.at(world, printer.px, printer.py, printer.pz);
            bench.nextCraft(world.getTick() + 20 * world.getTps());
            test.place(pole.px, pole.py + 1, pole.pz, pole.id, Direction.UP);
            boolean[] hit = new boolean[4];
            var watch = MachinePermissions.register(c -> {
                if (c.world() != world || !FieldMachines.BREAKER.equals(c.action())
                        || !owner.ref().getUuid().equals(c.builder())) return MachinePermissions.Decision.PASS;
                long cell = BlockPos.pack(c.x(), c.y(), c.z());
                if (cell == floor(denied) && c.kind() == MachinePermissions.Kind.USE) {
                    hit[0] = true;
                    return MachinePermissions.Decision.DENY;
                }
                if (cell == pos(changed) && !hit[1] && changed.breaker().progressShare() > .9) {
                    hit[1] = Bonds.join(world, floor(changed), cell) == 1;
                }
                if (cell == pos(late) && !hit[2] && late.breaker().progressShare() > .9) {
                    test.place(late.px + 1, late.py, late.pz, "Kinetic_Fluid_Pipe", Direction.UP);
                    hit[2] = true;
                }
                if (cell == BlockPos.offset(pos(drain), Direction.UP) && c.kind() == MachinePermissions.Kind.USE) {
                    hit[3] = true;
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            held.forEach(r -> r.breaker().setEnergy(5240));
            test.later(4 * world.getTps(), () -> {
                watch.close();
                test.expect(hit[0] && hit[1] && hit[2] && hit[3], "recheck floor claims, late glue and late pipe connections");
                for (var r : held) {
                    test.expect(Blocks.withoutState(type(r)).getId().equals(r.id)
                            && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty() && loose(r) == 0,
                        "leave the protected fitting, charge and output alone · " + r.id);
                    r.breaker().setEnergy(0);
                }
                test.expect(Controls.setting(world, tuned.px, tuned.py, tuned.pz) == 35
                        && Controls.output(world, memory.px, memory.py, memory.pz) == 15
                        && "Rock_Basalt".equals(Cladding.at(world, pos(finish)).material()),
                    "the protected finish, timer setting and latch memory survive");
                test.expect(gauge.low() == 17 && gauge.high() == 42 && stone.equals(smart.sample())
                        && supply.amount() == 17 && bowl.amount() == 17
                        && Basins.at(world, basin.px, basin.py, basin.pz).contents().contains(stone)
                        && Burners.at(world, heat.px, heat.py, heat.pz).left() > 0
                        && ItemDrain.at(world, drain.px, drain.py, drain.pz).item() == null,
                    "preserve a live burner, switches, samples, supplies, inputs and the protected grate");
                test.expect(box.contents().contains(stone) && valve.amount() == 1 && !arm.canThrow(world.getTick())
                        && bench.nextCraft() > world.getTick() && access.filter() != null
                        && stone.equals(sorter.samples().getItemStack((short) 0)) && observer.mode() == Instrument.Mode.ITEMS
                        && Instrument.at(world, radio.px, radio.py, radio.pz).frequency().equals(Frequency.numbered(9)),
                    "preserve mobile cargo, pending operations, filter samples and disconnected instrument settings");
                Bonds.release(world, pos(glued));
                Bonds.release(world, pos(changed));
                test.expect(valve.extract("Water", 1, false) == 1, "drain the last mB before collecting a mobile tank");
                var output = tank.breaker().output();
                for (short i = 0; i < output.getCapacity(); i++) output.setItemStackForSlot(i, stone);
                tank.breaker().setEnergy(5240);
                test.later(3 * world.getTps(), () -> {
                    test.expect(type(tank) != BlockType.EMPTY && tank.breaker().getAmount() == 5240
                            && Containers.stacks(output).size() == output.getCapacity() && loose(tank) == 0,
                        "a full Breaker leaves the drained tank and provider refund in place");
                    output.removeItemStackFromSlot((short) 1, 1);
                    test.later(4 * world.getTps(), () -> {
                        test.expect(type(tank) == BlockType.EMPTY && tank.breaker().getAmount() == 0
                                && Containers.stacks(output).size() == output.getCapacity()
                                && new ItemStack(tank.id).equals(output.getItemStack((short) 1)) && loose(tank) == 0,
                            "one free cell catches the only tank refund without a world drop");
                        done.run();
                    });
                });
            });
        });
    }
}
