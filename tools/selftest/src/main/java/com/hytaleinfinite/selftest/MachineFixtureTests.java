package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Opposing heads exchange one machine through an actual world cell. Nothing else supplies a drop. */
record MachineFixtureTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BATTERY = "Circuitry_Battery", HIGH = "Circuitry_High_Capacity_Battery";
    private static final String PROCESSOR = "Circuitry_Pulverizer", GENERATOR = "Circuitry_Fuel_Generator";
    private static final String CHEST = "Furniture_Crude_Chest_Small", BENCH = "Bench_WorkBench";
    private static final List<Integer> HEADS = List.of(3, 8, 13, 18, 23);
    private static final List<String> OTHER_MACHINES = List.of("Large_Battery", "Large_Generator", "Bio_Generator",
        "Lava_Generator", "Cell_Reclaimer", "Charge_Station", "Fluid_Tank", "Solar_Panel", "Grinder", "Assembler",
        "Foundry", "Centrifuge", "Module_Splicer", "Steam_Turbine", "Refinery", "Tainted_Refinery", "Industrial_Chiller",
        "Atomic_Forge", "Research_Station", "Arcane_Research_Station", "Augmentation_Station");
    private static final int PLACE = 3, DIG = 5, GUARDED = 12, LASER = 19, HIT = LASER + 4;

    private String device(int dx) {
        return switch (dx) {
            case 3 -> BATTERY;
            case 8 -> HIGH;
            case 13 -> PROCESSOR;
            case 18 -> GENERATOR;
            default -> "Circuitry_Powered_Furnace";
        };
    }

    private String fixture(int dx) { return dx == 8 || dx == 13 ? BENCH : CHEST; }
    private FieldMachine head(int dx, int dz) { return FieldMachines.at(world, x + dx, y, z + dz); }
    private MiningMachine lens(int dx) { return MiningMachines.at(world, x + dx, y, z + LASER); }
    private ItemContainerBlock chest(int dx) {
        return BlockEntities.get(ItemContainerBlock.getComponentType(), world, x + dx, y, z + HIT);
    }
    private boolean is(int dx, int dz, String id) {
        var type = Blocks.withoutState(Blocks.type(world, x + dx, y, z + dz));
        return type != null && id.equals(type.getId());
    }

    private static RotationTuple north() {
        return java.util.Arrays.stream(RotationTuple.VALUES)
            .filter(turn -> Blocks.rotate(turn, 0, 1, 0).y == 1 && Blocks.rotate(turn, 0, 0, 1).z == -1)
            .findFirst().orElseThrow();
    }

    void run(PretendPlayer visitor, Runnable next) {
        var north = north();
        for (int dx : HEADS) {
            for (int dz : List.of(PLACE, DIG, GUARDED, LASER)) {
                var turn = dz == DIG ? north : RotationTuple.NONE;
                var id = dz == PLACE ? FieldMachines.PLACER : dz == LASER ? MiningMachines.LASER : FieldMachines.BREAKER;
                var cell = new Vector3i(x + dx, y, z + dz);
                visitor.stand(cell.x + .5, y, cell.z - 1.5);
                test.expect(visitor.place(new ItemStack(id), cell, turn), "install " + id + " at " + cell);
            }
            for (int dz : List.of(PLACE + 1, GUARDED + 1, HIT)) {
                test.place(x + dx, y - 1, z + dz, "Rock_Stone", Direction.UP);
            }
            test.place(x + dx - 1, y - 1, z + HIT, "Rock_Stone", Direction.UP);
            test.place(x + dx, y, z + GUARDED + 1, device(dx), Direction.UP);
            test.expect(HandFixtureTests.place(visitor, x + dx, y, z + HIT, fixture(dx), RotationTuple.NONE),
                "the laser operator pays for a hand-placed " + fixture(dx) + " at " + dx);
        }
        visitor.stand(x + .5, y, z + .5);
        test.later(6, () -> {
            for (int dx : HEADS) for (int dz : List.of(DIG, GUARDED, LASER)) {
                for (var part : Assemblies.of(world).missing(x + dx, y, z + dz)) {
                    test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
                }
            }
        });
        test.when(() -> HEADS.stream().allMatch(dx -> Assemblies.isReady(world, x + dx, y, z + LASER)
            && Assemblies.isReady(world, x + dx, y, z + DIG) && Assemblies.isReady(world, x + dx, y, z + GUARDED)),
            7 * world.getTps(), () -> protectedPlacement(visitor, next));
    }

    private MachinePermissions.Registration deny(UUID owner, MachinePermissions.Kind kind, Set<Integer> seen) {
        return MachinePermissions.register(contact -> {
            int dx = contact.x() - x;
            if (contact.world() == world && contact.kind() == kind && contact.y() == y
                    && contact.z() == z + PLACE + 1 && HEADS.contains(dx)) {
                if (owner.equals(contact.builder())) seen.add(dx);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
    }

    /** Lift the veto without refilling either the inventory or the power buffer. */
    private void protectedPlacement(PretendPlayer visitor, Runnable next) {
        var placements = new HashSet<Integer>();
        var policy = deny(visitor.ref().getUuid(), MachinePermissions.Kind.PLACE, placements);
        for (int dx : HEADS) {
            var stock = new ItemStack(device(dx));
            var port = ItemLookup.find(world, x + dx, y, z + PLACE, Direction.UP);
            test.expect(!head(dx, PLACE).takes(ItemEnergy.with(stock, 91, 1000)), "a charged " + device(dx) + " stays in inventory");
            test.expect(port != null && port.insert(stock, false) == 1, "a Placer accepts a fresh " + device(dx));
            head(dx, PLACE).setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            policy.close();
            for (int dx : HEADS) {
                var placer = head(dx, PLACE);
                test.expect(placements.contains(dx) && is(dx, PLACE + 1, BlockType.EMPTY_KEY) && placer.getAmount() == 400
                        && Containers.stacks(placer.input()).equals(List.of(new ItemStack(device(dx)))),
                    "a claim keeps the cell empty and the Placer retains 400 E and one " + device(dx));
            }
            supply(visitor, next);
        });
    }

    private void dig(int dx, int dz) {
        var breaker = head(dx, dz);
        if (breaker.crops()) breaker.toggleCrops();
        breaker.cycleMode();
        breaker.setEnergy(5240);
    }

    private void supply(PretendPlayer visitor, Runnable next) {
        var placer = head(3, PLACE);
        new ConstructionFixtureTests(test, world, x, y + 7, z).run();
        // Elevate the second set of Breakers so no head's side frames overlap another machine's build plan.
        for (int i = 0; i < OTHER_MACHINES.size(); i++) {
            roundTrip(x + HEADS.get(i % HEADS.size()), y + 16, z + 3 + 5 * (i / HEADS.size()),
                "Circuitry_" + OTHER_MACHINES.get(i));
        }
        for (String item : List.of("Creative_Power_Source", "Field_Rift")) {
            var stack = new ItemStack("Circuitry_" + item);
            test.expect(stack.isValid() && !placer.takes(stack), "refuse automated installation of " + item);
        }
        var sawFiller = new AtomicBoolean();
        var guard = MachinePermissions.register(contact -> {
            if (contact.world() == world && contact.x() == x + 12 && contact.y() == y && contact.z() == z + HIT
                    && contact.kind() == MachinePermissions.Kind.BREAK && contact.action().equals(MiningMachines.LASER)) {
                sawFiller.set(visitor.ref().getUuid().equals(contact.builder()));
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var coin = new ItemStack("Ore_Silver", 2);
        chest(23).getItemContainer().setItemStackForSlot((short) 0, coin);
        var inserted = new AtomicBoolean();
        var atContact = BreakGuard.observe(world, new Vector3i(x + 18, y, z + HIT), () -> {
            chest(18).getItemContainer().setItemStackForSlot((short) 0, coin);
            inserted.set(true);
        });
        int target = z + GUARDED + 1;
        Batteries.at(world, x + 3, y, target).setEnergy(137);
        Batteries.at(world, x + 8, y, target).socket().setItemStackForSlot((short) 0, coin, false);
        // Prevent the burning generator from feeding the Breaker while measuring its unspent reserve.
        BlockSides.setEnergy(world, x + 18, y, target, Direction.NORTH, SideMode.OFF);
        Generators.at(world, x + 18, y, target).fuel().setItemStackForSlot((short) 0, new ItemStack("Ingredient_Charcoal"), false);
        PoweredMachines.at(world, x + 23, y, target).output().setItemStackForSlot((short) 0, coin, false);
        for (int dx : HEADS) {
            dig(dx, GUARDED);
            lens(dx).setEnergy(MiningMachine.laserCost(fixture(dx)));
            visitor.stand(x + dx + .5, y + 1, z + LASER - 1.5);
            test.expect(QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
                "start a fixture cut at " + dx);
        }
        visitor.stand(x + .5, y, z + .5);
        test.when(() -> !lens(3).output().isEmpty() && !lens(8).output().isEmpty(), 3 * world.getTps(), () ->
            test.later(2, () -> test.expect(DroppedItems.within(world, new Vector3d(x, y - 3, z + LASER - 2),
                new Vector3d(x + 11, y + 4, z + HIT + 3)).isEmpty(),
                "the chest and bench cuts leave no loose second copy")));
        var removals = new HashSet<Integer>();
        var policy = deny(visitor.ref().getUuid(), MachinePermissions.Kind.BREAK, removals);
        test.later(world.getTps(), () -> {
            PoweredMachines.at(world, x + 13, y, target).input().setItemStackForSlot((short) 0, coin, false);
            for (int dx : HEADS) {
                var live = switch (dx) {
                    case 3, 8 -> Batteries.at(world, x + dx, y, z + PLACE + 1) != null;
                    case 18 -> Generators.at(world, x + dx, y, z + PLACE + 1) != null;
                    default -> PoweredMachines.at(world, x + dx, y, z + PLACE + 1) != null;
                };
                test.expect(live && is(dx, PLACE + 1, device(dx)) && head(dx, PLACE).input().isEmpty()
                        && head(dx, PLACE).getAmount() == 0, "one item and 400 E install a functional " + device(dx));
                if (live && dx == 3) {
                    var ref = BlockModule.getBlockEntity(world, x + dx, y, z + PLACE + 1);
                    ref.getStore().ensureAndGetComponent(ref, LaserEndpoint.getComponentType());
                }
                dig(dx, DIG);
            }
        });
        test.later(3 * world.getTps(), () -> {
            policy.close();
            for (int dx : HEADS) {
                var breaker = head(dx, DIG);
                test.expect(removals.contains(dx) && breaker.getAmount() == 5240 && breaker.output().isEmpty()
                        && is(dx, PLACE + 1, device(dx)),
                    "a claim keeps the Breaker at 5240 E with no drop and an intact " + device(dx));
            }
        });
        test.later(7 * world.getTps(), () -> {
            guard.close();
            atContact.close();
            for (int dx : HEADS) {
                var drops = Containers.stacks(head(dx, DIG).output());
                test.expect(is(dx, PLACE + 1, BlockType.EMPTY_KEY) && head(dx, DIG).getAmount() == 0
                        && drops.equals(List.of(new ItemStack(device(dx)))),
                    "one Dig stroke returns exactly one empty " + device(dx) + " for 5240 E, got " + drops + " " + head(dx, DIG).status());
                test.expect(is(dx, GUARDED + 1, device(dx)) && head(dx, GUARDED).getAmount() == 5240
                        && head(dx, GUARDED).output().isEmpty(), "Dig preserves a busy or loaded " + device(dx));
                var laser = lens(dx);
                if (dx == 3 || dx == 8) {
                    test.expect(is(dx, HIT, BlockType.EMPTY_KEY) && (dx != 8 || is(dx - 1, HIT, BlockType.EMPTY_KEY))
                            && laser.getAmount() == 0 && Containers.stacks(laser.output()).equals(List.of(new ItemStack(fixture(dx)))),
                        "one laser cut clears the entire empty " + fixture(dx) + " for one native item, got "
                            + Containers.stacks(laser.output()) + " " + laser.status());
                } else {
                    test.expect(is(dx, HIT, fixture(dx)) && laser.getAmount() == MiningMachine.laserCost(fixture(dx))
                            && laser.output().isEmpty(), "a blocked fixture cut preserves target, charge and output at " + dx);
                }
            }
            test.expect(Batteries.at(world, x + 3, y, target).getAmount() == 137
                    && coin.equals(Batteries.at(world, x + 8, y, target).socket().getItemStack((short) 0))
                    && coin.equals(PoweredMachines.at(world, x + 13, y, target).input().getItemStack((short) 0))
                    && coin.equals(PoweredMachines.at(world, x + 23, y, target).output().getItemStack((short) 0)),
                "energy, socket, late input and full products remain with their original machines");
            test.expect(sawFiller.get() && is(12, HIT, BENCH), "a claim on the bench filler vetoes the whole owner's cut");
            test.expect(inserted.get() && chest(18) != null && coin.equals(chest(18).getItemContainer().getItemStack((short) 0))
                    && coin.equals(chest(23).getItemContainer().getItemStack((short) 0)),
                "a deposit inside the break event and an earlier deposit both keep their chests");
            if (HEADS.stream().allMatch(dx -> is(dx, PLACE + 1, BlockType.EMPTY_KEY))
                    && is(3, HIT, BlockType.EMPTY_KEY) && is(8, HIT, BlockType.EMPTY_KEY)) hazards(visitor, next);
            else next.run();
        });
    }

    private void roundTrip(int px, int py, int pz, String item) {
        test.place(px, py - 1, pz, "Rock_Stone", Direction.UP);
        test.place(px, py, pz - 1, FieldMachines.PLACER, Direction.UP);
        test.place(px, py + 3, pz - 1, FieldMachines.BREAKER, Direction.UP);
        test.later(6, () -> {
            for (var part : Assemblies.of(world).missing(px, py + 3, pz - 1)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
        });
        test.when(() -> Assemblies.isReady(world, px, py + 3, pz - 1), 7 * world.getTps(), () -> {
            var placer = FieldMachines.at(world, px, py, pz - 1);
            var breaker = FieldMachines.at(world, px, py + 3, pz - 1);
            var port = ItemLookup.find(world, px, py, pz - 1, Direction.UP);
            var stock = new ItemStack(item);
            if (!test.expect(port != null && port.insert(stock, false) == 1, "accept a fresh " + item)) return;
            placer.setEnergy(400);
            test.later(world.getTps() * 2, () -> {
                var type = Blocks.withoutState(Blocks.type(world, px, py, pz));
                if (!test.expect(type != null && item.equals(type.getId()) && placer.getAmount() == 0
                        && placer.input().isEmpty() && BlockModule.getBlockEntity(world, px, py, pz) != null,
                        "install a live " + item)) return;
                if (breaker.crops()) breaker.toggleCrops();
                breaker.cycleMode();
                breaker.cycleMode();
                breaker.setEnergy(5240);
            });
            test.later(world.getTps() * 6, () -> {
                test.expect(Blocks.type(world, px, py, pz) == BlockType.EMPTY && breaker.getAmount() == 0
                        && Containers.stacks(breaker.output()).equals(List.of(stock)),
                    "recover one pristine " + item + " through the shaft, got " + breaker.status() + " "
                        + Containers.stacks(breaker.output()));
            });
        });
    }

    private void hazards(PretendPlayer visitor, Runnable next) {
        for (int dx : HEADS) {
            test.place(x + dx, y, z + PLACE + 1, device(dx), Direction.UP);
            head(dx, DIG).output().clear();
            head(dx, DIG).setEnergy(5240);
        }
        int row = z + PLACE + 1;
        test.expect(BlockSides.setEnergy(world, x + 8, y, row, Direction.NORTH, SideMode.OFF), "disable one battery input");
        var full = head(18, DIG).output();
        for (short i = 0; i < full.getCapacity(); i++) full.setItemStackForSlot(i, new ItemStack("Rock_Stone"), false);
        test.place(x + 23, y + 1, row, "Circuitry_Heating_Coil", Direction.UP);

        // The second model cell is outside a one-column quarry even though its base is inside.
        for (int dx = 7; dx <= 9; dx++) for (int dz = LASER + 2; dz <= HIT; dz++) {
            if (dx != 8 || dz != HIT - 1) test.place(x + dx, y, z + dz, WorkArea.MARKER, Direction.UP);
        }
        for (int dx = 7; dx <= 8; dx++) test.place(x + dx, y - 3, z + HIT - 1, "Rock_Stone", Direction.UP);
        test.place(x + 8, y - 2, z + HIT - 1, BENCH, Direction.UP);
        test.place(x + 3, y, z + HIT, CHEST, Direction.UP);
        test.expect(Blocks.place(world, x + 18, y, z + LASER - 1, "Circuitry_Quarry_Module",
            ModulePlacement.rotation(Direction.SOUTH)), "mount the moving sweep behind the fourth laser");
        var veto = BreakGuard.protect(world, new Vector3i(x + 12, y, z + HIT));
        for (int dx : List.of(3, 8, 13)) {
            visitor.stand(x + dx + .5, y + 1, z + LASER - 1.5);
            var laser = lens(dx);
            if (laser.running()) QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.STOP);
            laser.output().clear();
            if (dx == 3) for (short i = 0; i < laser.outputSlots(); i++) {
                laser.output().setItemStackForSlot(i, new ItemStack("Rock_Stone"), false);
            }
            laser.setEnergy(MiningMachine.laserCost(fixture(dx)));
            test.expect(QuarryWork.configure(world, x + dx, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
                "try a protected or obstructed fixture at " + dx);
        }
        visitor.stand(x + 3.5, y, row + 2.5);
        visitor.open(BatteryPage.open(visitor.ref(), BlockModule.getBlockEntity(world, x + 3, y, row)));
        test.later(5 * world.getTps() / 4, () -> {
            var ref = BlockModule.getBlockEntity(world, x + 13, y, row);
            test.expect(head(13, DIG).progressShare() > 0 && Blocks.reorient(world, x + 13, y, row, north())
                    && ref == BlockModule.getBlockEntity(world, x + 13, y, row),
                "turn the Pulverizer in place while its original stroke is underway");
        });
        test.later(2 * world.getTps(), () -> {
            float progress = head(13, DIG).progressShare();
            test.expect(progress > 0 && progress < .5, "the turned Pulverizer requires a fresh stroke before replacement");
            test.place(x + 13, y, row, "air", Direction.UP);
            test.place(x + 13, y, row, PROCESSOR, Direction.UP);
        });
        test.later(4 * world.getTps(), () -> {
            veto.close();
            test.expect(veto.denied() == 1 && visitor.ref().getUuid().equals(veto.actor())
                    && is(12, HIT, BENCH) && is(13, HIT, BENCH) && lens(13).output().isEmpty()
                    && lens(13).getAmount() == MiningMachine.laserCost(BENCH),
                "a native break listener on the second bench cell vetoes an otherwise valid cut");
            test.expect(lens(8).locked() && lens(8).output().isEmpty() && lens(8).getAmount() == MiningMachine.laserCost(BENCH)
                    && Blocks.base(world, x + 7, y - 2, z + HIT - 1) == BlockPos.pack(x + 8, y - 2, z + HIT - 1),
                "a locked quarry cannot dismantle a bench extending under its border");
            test.expect(lens(3).status() == MiningMachine.Status.FULL && is(3, HIT, CHEST)
                    && lens(3).getAmount() == MiningMachine.laserCost(CHEST), "an unavailable laser tray keeps the chest intact");
            test.expect(BlockScreen.viewedAt(world, x + 3, y, row) && Assemblies.isReady(world, x + 23, y, row)
                    && BlockSides.energy(world, x + 8, y, row, Direction.NORTH) == SideMode.OFF,
                "the open battery, changed side setting and assembled furnace remain live");
            for (int dx : HEADS) {
                test.expect(is(dx, PLACE + 1, device(dx)) && head(dx, DIG).getAmount() == 5240
                        && (dx != 18 ? head(dx, DIG).output().isEmpty() : Containers.stacks(full).size() == full.getCapacity()),
                    "no payment or drop for an open, changed, replaced, blocked or assembled shell at " + dx);
            }
            visitor.dismiss();
            lens(3).output().clear();
            test.when(() -> lens(3).progressShare() > 0, 2 * world.getTps(), () -> {
                test.expect(lens(3).progressShare() > 0, "the original chest has an optical stroke in progress");
                test.place(x + 3, y, z + HIT, "air", Direction.UP);
                test.place(x + 3, y, z + HIT, CHEST, Direction.UP);
            });
            if (chest(18) != null) chest(18).getItemContainer().clear();
            visitor.stand(x + 18.5, y + 1, z + LASER - 2.5);
            if (lens(18).running()) QuarryWork.configure(world, x + 18, y, z + LASER, visitor.ref(), QuarryWork.Action.STOP);
            test.expect(QuarryWork.configure(world, x + 18, y, z + LASER, visitor.ref(), QuarryWork.Action.FOLLOW)
                    && QuarryWork.configure(world, x + 18, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
                "acquire a now-empty chest as the centre of a moving sweep");
            var armed = new AtomicBoolean();
            var observer = BreakGuard.observe(world, new Vector3i(x + 13, y, row), () -> armed.set(true));
            var guard = MachinePermissions.register(contact -> {
                if (contact.world() == world && contact.x() == x + 13 && contact.y() == y && contact.z() == row
                        && armed.compareAndSet(true, false)) PoweredMachines.at(world, x + 13, y, row).setEnergy(101);
                return MachinePermissions.Decision.PASS;
            });
            test.later(4 * world.getTps(), () -> {
                observer.close();
                guard.close();
                test.expect(!lens(3).running() && lens(3).status() == MiningMachine.Status.PROTECTED
                        && is(3, HIT, CHEST) && lens(3).getAmount() == MiningMachine.laserCost(CHEST)
                        && lens(3).output().isEmpty(), "an identical replacement chest cannot inherit an active cut");
                test.expect(lens(18).follow() && is(18, HIT, BlockType.EMPTY_KEY) && lens(18).getAmount() == 0
                        && Containers.stacks(lens(18).output()).equals(List.of(new ItemStack(CHEST))),
                    "a moving sweep pays for and recovers the empty chest it first contacts");
                var processor = PoweredMachines.at(world, x + 13, y, row);
                test.expect(processor != null && processor.getAmount() == 101 && head(13, DIG).getAmount() == 5240
                        && head(13, DIG).output().isEmpty(), "a charge inserted by the final contact policy cancels the Dig stroke");
                test.expect(is(3, PLACE + 1, BlockType.EMPTY_KEY) && head(3, DIG).getAmount() == 0
                        && Containers.stacks(head(3, DIG).output()).equals(List.of(new ItemStack(BATTERY))),
                    "closing the menu lets the same battery be recovered exactly once");
                if (processor == null) {
                    next.run();
                    return;
                }
                processor.setEnergy(0);
                var speed = "Circuitry_Speed_Module";
                test.expect(Blocks.place(world, x + 14, y, row, speed, ModulePlacement.rotation(Direction.WEST)),
                    "mount a side module on an empty Pulverizer");
                drainDuringApproval(visitor, () -> {
                    test.expect(is(13, PLACE + 1, PROCESSOR) && is(14, PLACE + 1, speed)
                            && head(13, DIG).getAmount() == 5240 && head(13, DIG).output().isEmpty(),
                        "a mounted module and its support survive a full stroke");
                    next.run();
                });
            });
        });
    }

    /** Change the payer after the native event but before the final policy query returns. */
    private void drainDuringApproval(PretendPlayer visitor, Runnable next) {
        var laser = lens(23);
        if (chest(23) != null) chest(23).getItemContainer().clear();
        visitor.stand(x + 23.5, y + 1, z + LASER - 1.5);
        if (laser.running()) QuarryWork.configure(world, x + 23, y, z + LASER, visitor.ref(), QuarryWork.Action.STOP);
        var chestPos = new Vector3i(x + 23, y, z + HIT);
        var generator = new Vector3i(x + 18, y, z + PLACE + 1);
        var breaker = head(18, DIG);
        var armed = new AtomicBoolean();
        var laserEvent = BreakGuard.observe(world, chestPos, () -> armed.set(true));
        var policy = MachinePermissions.register(contact -> {
            if (contact.world() == world && contact.y() == y && contact.kind() == MachinePermissions.Kind.BREAK) {
                if (contact.x() == chestPos.x && contact.z() == chestPos.z && armed.getAndSet(false)) laser.setEnergy(0);
                if (contact.x() == generator.x && contact.z() == generator.z && armed.getAndSet(false)) breaker.setEnergy(0);
            }
            return MachinePermissions.Decision.PASS;
        });
        test.expect(QuarryWork.configure(world, x + 23, y, z + LASER, visitor.ref(), QuarryWork.Action.START),
            "start an empty chest cut with enough power for one stroke");
        test.when(() -> !laser.running(), 3 * world.getTps(), () -> {
            laserEvent.close();
            test.expect(laser.getAmount() == 0 && laser.output().isEmpty() && is(23, HIT, CHEST)
                    && laser.status() == MiningMachine.Status.PROTECTED,
                "losing power during final approval leaves the chest in place");
            var fieldEvent = BreakGuard.observe(world, generator, () -> armed.set(true));
            breaker.output().clear();
            test.later(4 * world.getTps(), () -> {
                fieldEvent.close();
                policy.close();
                test.expect(breaker.getAmount() == 0 && breaker.output().isEmpty() && is(18, PLACE + 1, GENERATOR),
                    "losing power during final approval leaves the uncharged generator in place");
                next.run();
            });
        });
    }
}
