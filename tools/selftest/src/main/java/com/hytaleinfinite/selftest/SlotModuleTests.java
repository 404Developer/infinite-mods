package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.ui.ModuleControlPage;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import static com.hytaleinfinite.api.world.Direction.*;

/** Live, empty racks with an outward reader and a separately selected pipe connection. */
record SlotModuleTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CONTROL = "Circuitry_Control_Module", PORT = "Circuitry_Inventory_Module";
    private static final List<String> HOSTS = List.of("Block_Breaker", "Mining_Laser", "Block_Placer", "Fertilizer",
        "Large_Battery", "High_Capacity_Battery", "Industrial_Chiller", "Bio_Generator", "Lava_Generator", "Large_Generator");

    void schedule() {
        processor(x + 4, z + 26);
        for (int i = 0; i < HOSTS.size(); i++) {
            var rig = new Rig(HOSTS.get(i), x + 2 + (i % 4) * 8, z + 2 + (i / 4) * 9);
            test.step(2, rig::place);
            test.step(10, rig::build);
            int ready = 7 * world.getTps() + 16;
            test.step(ready, rig::fit);
            if (rig.name.equals("Block_Breaker") || rig.name.equals("Mining_Laser") || rig.name.equals("Large_Battery")) {
                test.step(ready + 5, rig::loadMissingSlot);
                test.step(ready + 10, rig::recoverSlot);
            }
            test.step(ready + 13, rig::check);
            if (rig.name.equals("Bio_Generator") || rig.name.equals("Industrial_Chiller")) {
                int start = ready + 20;
                test.step(start, rig::supply);
                test.step(start + 8, rig::release);
                for (int stage = 1; stage <= 3; stage++) {
                    test.step(start + 8 + stage * world.getTps() / 2, rig::running);
                }
            }
        }
        int ready = 7 * world.getTps() + 20;
        for (var rig : pipeRigs()) {
            test.step(2, rig::place);
            test.step(10, rig::build);
            test.step(ready, rig::fit);
            test.step(ready + 10, rig::feedPipe);
            test.step(ready + 15, rig::connect);
            test.step(ready + 15 + 2 * world.getTps(), rig::collected);
        }
    }

    int rotatedRigs() {
        int ready = 8 * world.getTps() + 20;
        int column = 0;
        for (var facing : List.of(NORTH, EAST, SOUTH, WEST)) {
            int row = 0;
            for (String machine : List.of("Block_Breaker", "Mining_Laser")) {
                var rig = new Rig(machine, x + 4 + column * 8, z + 6 + row++ * 14);
                test.step(2, () -> {
                    var rotation = SignalPlacement.along(facing.dx, facing.dz);
                    test.expect(Blocks.place(world, rig.a, y, rig.b, "Circuitry_" + machine, rotation)
                            && Blocks.rotation(world, rig.a, y, rig.b).index() == rotation.index(),
                        machine + " turns " + facing + " before fitting its slot controls");
                });
                test.step(10, rig::build);
                test.step(ready, rig::fit);
                test.step(ready + 10, rig::check);
                test.step(ready + 15, () -> {
                    test.place(rig.a - 1, y - 1, rig.b, "air", UP);
                    test.place(rig.a + 1, y - 1, rig.b, "air", UP);
                    rig.output().setItemStackForSlot((short) 0, ItemStack.EMPTY);
                });
                test.step(ready + 21, rig::fit);
                test.step(ready + 30, rig::check);
            }
            column++;
        }
        return ready + 31;
    }

    private void processor(int a, int b) {
        test.step(2, () -> {
            test.place(a, y, b, "Circuitry_Pulverizer", UP);
            test.place(a - 2, y - 1, b, "Rock_Stone", UP);
            test.place(a - 2, y, b, "Signals_Lever", UP);
        });
        test.step(9, () -> {
            for (var side : List.of(WEST, EAST, NORTH, SOUTH)) {
                test.expect(ModulePlacement.support(world, a + side.dx, y, b + side.dz, CONTROL, side.opposite()) == side.opposite()
                    && Blocks.place(world, a + side.dx, y, b + side.dz, CONTROL, ModulePlacement.rotation(side.opposite())),
                    "mount the " + side + " Control Module within one mill's existing sockets");
            }
        });
        test.step(18, () -> {
            var mill = PoweredMachines.at(world, a, y, b);
            var ore = new ItemStack("Ore_Copper");
            mill.setEnergy(25_000);
            test.expect(mill.controlModules() == 4 && mill.slotsUsed() == 4 && !mill.canFit(CONTROL)
                && mill.input().addItemStack(ore.withQuantity(ore.getItem().getMaxStack())).succeeded()
                && MachineModule.at(world, a - 1, y, b).select(world, a - 1, y, b, ControlMode.PULSE)
                && MachineModule.at(world, a, y, b - 1).select(world, a, y, b - 1, ControlMode.INPUT_1)
                && MachineModule.at(world, a, y, b + 1).select(world, a, y, b + 1, ControlMode.OUTPUT_1),
                "two meters and two gates consume four real sockets on the same processor");
            test.expect(LeverInteraction.use(world, a - 2, y, b), "order a stroke behind a closed second gate");
        });
        test.step(24, () -> {
            var mill = PoweredMachines.at(world, a, y, b);
            test.expect(mill.gated() && mill.getAmount() == 25_000 && MachineModule.at(world, a - 1, y, b).pulses() == 1
                && read(a, b - 1) == 15 && read(a, b + 1) == 0,
                "both stock meters remain readable with one pulse waiting and a closed gate");
            test.expect(MachineModule.at(world, a + 1, y, b).select(world, a + 1, y, b, ControlMode.LOW),
                "enable the second gate independently of the queued pulse");
        });
        test.step(25 + 4 * world.getTps(), () -> {
            var mill = PoweredMachines.at(world, a, y, b);
            test.expect(mill.gated() && mill.getAmount() == 25_000 - 50 * 32
                && MachineModule.at(world, a - 1, y, b).pulses() == 0 && read(a, b - 1) > 0 && read(a, b + 1) > 0,
                "both gates permit exactly one paid job and both stock outputs update");
            test.place(a, y, b - 1, "air", UP);
        });
        test.step(32 + 4 * world.getTps(), () -> {
            var mill = PoweredMachines.at(world, a, y, b);
            test.expect(mill.controlModules() == 3 && mill.gated() && read(a, b + 1) > 0 && mill.canFit(CONTROL),
                "removing one meter releases one socket and leaves both gates and the other meter intact");
        });
    }

    private int read(int a, int b) {
        var source = SignalOutputs.source(Blocks.type(world, a, y, b));
        return source == null ? -1 : source.sample(world, a, y, b).level();
    }

    private List<Rig> pipeRigs() {
        return List.of(new Rig("Block_Breaker", x + 18, z + 20), new Rig("Mining_Laser", x + 26, z + 20));
    }

    private List<Rig> savedRigs() {
        return List.of(new Rig("Block_Breaker", x + 5, z + 25), new Rig("Mining_Laser", x + 14, z + 25),
            new Rig("Drone_Station", x + 24, z + 25));
    }

    void prepareRestart() {
        for (var rig : savedRigs()) {
            rig.place();
            test.later(8, rig::build);
            test.later(6 * world.getTps() + 16, rig::fit);
        }
    }

    void restart(boolean resume) {
        for (var rig : savedRigs()) rig.saved(resume);
    }

    int screens(int start, PretendPlayer player) {
        int next = start;
        for (var rig : pipeRigs()) {
            test.step(next, () -> rig.open(player, false));
            test.step(next + 5, () -> player.click("Output" + rig.count()));
            test.step(next + 10, () -> {
                test.expect(player.hasPage() && player.seen().contains("#ChosenOutput" + rig.count())
                    && !player.seen().contains("#CardInput1") && !player.seen().contains("#CardOutput" + (rig.count() + 1)),
                    rig.name + " exposes every real output in the Control Module page");
                player.click("Input1");
                player.click(BlockScreen.CLOSE);
            });
            test.step(next + 15, () -> {
                test.expect(rig.control().mode() == ControlMode.valueOf("OUTPUT_" + rig.count()),
                    rig.name + " rejects a forged signal button");
                rig.open(player, true);
            });
            test.step(next + 20, () -> player.click("Output2"));
            test.step(next + 25, () -> player.click("Exchange"));
            test.step(next + 30, () -> {
                var p = rig.port();
                test.expect(player.hasPage() && player.seen().contains("#ChosenOutput2")
                    && player.seen().contains("#ChosenExchange") && p != null && p.canInsert() && p.canExtract()
                    && p.insert(new ItemStack("Rock_Stone"), false) == 1 && rig.output().getItemStack((short) 1) != null,
                    rig.name + " exposes deliberate two-way pipe access through F");
                player.stand(rig.a + 12.5, y, rig.b + .5);
            });
            test.step(next + 40, () -> test.expect(!player.hasPage(), "the slot page closes beyond local reach"));
            next += 45;
        }
        return next;
    }

    private final class Rig {
        final String name;
        final int a, b;
        Rig(String name, int a, int b) { this.name = name; this.a = a; this.b = b; }

        void place() {
            test.place(a, y, b, "Circuitry_" + name, UP);
        }

        void build() {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        }

        void fit() {
            if (!test.expect(Assemblies.isReady(world, a, y, b), name + " is ready for its fittings")) return;
            test.expect(ModulePlacement.support(world, a, y - 1, b, CONTROL, UP) == UP
                    && ModulePlacement.support(world, a, y - 1, b, PORT, UP) == UP,
                name + " permits an individual meter and inventory fitting on the controller");
            test.expect(Blocks.place(world, a, y - 1, b, "Circuitry_Extender_Module", ModulePlacement.rotation(UP)),
                name + " extends below for independently wired fittings");
            test.expect(ModulePlacement.support(world, a + 1, y - 1, b, CONTROL, WEST) == WEST
                    && ModulePlacement.support(world, a - 1, y - 1, b, PORT, EAST) == EAST,
                name + " offers the same controls through the extender");
            test.expect(Blocks.place(world, a + 1, y - 1, b, CONTROL, ModulePlacement.rotation(WEST))
                    && Blocks.place(world, a - 1, y - 1, b, PORT, ModulePlacement.rotation(EAST)),
                name + " mounts the meter and port with separate outward faces");
        }

        MachineModule control() { return MachineModule.at(world, a + 1, y - 1, b); }
        MachineModule inventory() { return MachineModule.at(world, a - 1, y - 1, b); }

        ItemPort oldPort;

        int missingSlot() { return name.equals("Mining_Laser") ? 14 : 4; }

        void loadMissingSlot() {
            oldPort = port();
            var saved = new BsonDocument("Slot", new BsonInt32(missingSlot()));
            if (!name.equals("Mining_Laser")) saved.append("Exchange", BsonBoolean.TRUE);
            test.expect(oldPort != null && CabinGlueTests.reload(world, BlockPos.pack(a - 1, y - 1, b),
                    ChunkStore.REGISTRY.getData().getComponentType("CircuitryModule"), saved),
                name + " restores a fitting from a machine with more slots");
        }

        void recoverSlot() {
            var mount = inventory();
            if (!test.expect(mount != null && oldPort != null && mount.selection() == missingSlot()
                    && port() == null && !oldPort.canExtract(),
                name + " does not silently redirect an unavailable slot")) return;
            try (var ignored = MachinePermissions.register(c -> c.world() == world && c.x() == a && c.y() == y - 1
                    && c.z() == b && c.kind() == MachinePermissions.Kind.USE
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                test.expect(InventoryModule.wrench(world, a - 1, y - 1, b) == null && mount.selection() == missingSlot(),
                    name + " a blocked wrench cannot recover a missing slot");
            }
            test.expect(InventoryModule.wrench(world, a - 1, y - 1, b) != null && mount.selection() == 0
                    && mount.exchange() == name.equals("Block_Breaker") && port() != null && !oldPort.canExtract(),
                name + " the wrench recovers the first slot and keeps only allowed settings");
            mount.route(world, a - 1, y - 1, b, 0, false);
        }

        void open(PretendPlayer player, boolean routing) {
            player.stand(a + .5, y, b + 2.5);
            var block = BlockModule.getBlockEntity(world, a + (routing ? -1 : 1), y - 1, b);
            var page = ModuleControlPage.placed(player.ref(), block);
            if (test.expect(page != null, name + " opens the " + (routing ? "Inventory" : "Control") + " Module through F")) {
                player.open(page);
            }
        }

        int count() {
            return name.equals("Block_Breaker") ? 4 : name.equals("Mining_Laser") ? 3 : 15;
        }

        SimpleItemContainer output() {
            return switch (name) {
                case "Block_Breaker" -> FieldMachines.at(world, a, y, b).output();
                case "Mining_Laser" -> MiningMachines.at(world, a, y, b).output();
                default -> Transmission.at(world, a, y, b).output();
            };
        }

        void saved(boolean resume) {
            boolean drone = name.equals("Drone_Station");
            int target = count() - 1;
            var mode = ControlMode.valueOf((drone ? "INPUT_" : "OUTPUT_") + count());
            if (!test.expect(control() != null && inventory() != null && port() != null,
                    name + " has both fitted modules " + (resume ? "after" : "before") + " shutdown")) return;
            var block = new ItemStack("Rock_Stone");
            var stack = block.withQuantity(block.getItem().getMaxStack());
            var tray = drone ? Transmission.at(world, a, y, b).input() : output();
            if (!resume) {
                test.expect(select(mode) && inventory().route(world, a - 1, y - 1, b, target, !drone)
                        && (!drone || control().toggleLiquid(world, a + 1, y - 1, b)),
                    name + " arm the last slot and its additional setting for disk save");
                test.expect(port().insert(stack, false) == stack.getQuantity(),
                    name + " writes the last slot through a mounted pipe before shutdown");
            }
            test.expect(control().mode() == mode && control().includeLiquid() == drone
                && inventory().selection() == target && inventory().exchange() == !drone && level() == 15
                && stack.equals(tray.getItemStack((short) target)) && stack.equals(port().extract(999, s -> true, true)),
                name + " preserves last slot, contents and route " + (resume ? "on disk" : "before shutdown"));
            if (resume) {
                int combined = aggregate();
                var removed = port().extract(999, s -> true, false);
                test.expect(stack.equals(removed) && tray.isEmpty()
                    && tray.addItemStackToSlot((short) 0, removed, false, true).succeeded()
                    && stack.equals(tray.getItemStack((short) 0)), name + " moves the restored stack to a different slot");
                test.expect(level() == 0 && aggregate() == combined && port().extract(999, s -> true, false) == null,
                    name + " ignores a full unselected stack on reboot");
                test.expect(tray.removeItemStackFromSlot((short) 0, stack.getQuantity()).succeeded()
                    && tray.isEmpty() && port().insert(stack, false) == stack.getQuantity() && aggregate() == combined,
                    name + " routes the original quantity back to its selected slot");
                test.expect(level() == 15 && stack.equals(port().extract(999, s -> true, false)) && level() == 0
                    && port().extract(999, s -> true, false) == null, name + " returns the restored cargo exactly once");
                if (!drone && test.expect(inventory().route(world, a - 1, y - 1, b, 0, false),
                        name + " reselects the first output after restoring the last")) {
                    outputs(tray, count(), combined);
                }
            }
            BlockEntities.markChanged(world, a, y, b);
        }

        void feedPipe() {
            test.place(a - 3, y - 2, b, "Rock_Stone", UP);
            test.place(a - 3, y - 1, b, "Furniture_Crude_Chest_Small", UP);
            test.place(a - 2, y - 1, b, "Circuitry_Item_Pipe", UP);
            output().setItemStackForSlot((short) 0, new ItemStack("Rock_Stone_Cobble"));
            output().setItemStackForSlot((short) (count() - 1), new ItemStack("Rock_Stone"));
            test.expect(inventory().route(world, a - 1, y - 1, b, count() - 1, false)
                && select(ControlMode.valueOf("OUTPUT_" + count())), name + " selects the last output for the automatic pipe");
        }

        void connect() {
            test.expect("circuitry.routing.pull".equals(PipeInteraction.adjust(world, a - 2, y - 1, b,
                new BlockHit(EAST, .45, 0, 0))), name + " configures the connected pipe at the live port");
        }

        void collected() {
            var chest = ItemLookup.find(world, a - 3, y - 1, b, EAST);
            test.expect(chest != null && new ItemStack("Rock_Stone").equals(chest.extract(64, s -> true, false))
                && chest.extract(64, s -> true, true) == null && level() == 0
                && new ItemStack("Rock_Stone_Cobble").equals(output().getItemStack((short) 0)),
                name + " pipe delivers only the selected item once and the signal falls");
            test.place(a - 2, y - 1, b, "air", UP);
        }

        boolean select(ControlMode mode) {
            var module = MachineModule.at(world, a + 1, y - 1, b);
            return module != null && module.select(world, a + 1, y - 1, b, mode);
        }

        ItemPort port() { return ItemLookup.find(world, a - 1, y - 1, b, WEST); }

        int level() {
            var source = SignalOutputs.source(Blocks.type(world, a + 1, y - 1, b));
            var reading = source == null ? null : source.sample(world, a + 1, y - 1, b);
            return reading == null || reading.face() != EAST ? -1 : reading.level();
        }

        int aggregate() {
            var reading = SignalReadings.read(world, a, y, b, Kind.ITEMS);
            return reading == null ? -1 : reading.level();
        }

        void check() {
            test.expect(SignalReadings.read(world, a, y, b, Kind.ITEMS) != null,
                name + " exposes a real empty inventory reading");
            if (name.endsWith("Generator") || name.endsWith("Chiller")) {
                test.expect(SignalReadings.read(world, a, y, b, Kind.PROGRESS) != null,
                    name + " provides a separate cycle meter");
            }
            boolean available = select(ControlMode.LOW) && select(ControlMode.HIGH) && select(ControlMode.CHARGE)
                && select(ControlMode.PROGRESS) && select(ControlMode.ACTIVE) && select(ControlMode.STOCK);
            if (!test.expect(available && level() == 0 && port() != null
                    && ItemLookup.find(world, a - 1, y - 1, b, EAST) == null,
                    name + " accepts real gate and meter selections and exposes its selected external slot")) return;
            switch (name) {
                case "Block_Breaker" -> outputs(FieldMachines.at(world, a, y, b).output(), 4, 4);
                case "Mining_Laser" -> outputs(MiningMachines.at(world, a, y, b).output(), 3, 5);
                case "Large_Battery", "High_Capacity_Battery" -> battery();
                case "Industrial_Chiller" -> test.expect(select(ControlMode.OUTPUT_1) && !select(ControlMode.INPUT_1)
                    && port().canExtract(), "the Chiller selects only its finished item tray");
                case "Lava_Generator" -> test.expect(select(ControlMode.INPUT_1) && select(ControlMode.OUTPUT_1)
                    && !select(ControlMode.OUTPUT_2), "the Lava Generator selects fuel and return independently");
                default -> test.expect(select(ControlMode.INPUT_1) && port().canInsert(), name + " accepts targeted supplies");
            }
        }

        double lastProgress;

        void supply() {
            test.expect(select(ControlMode.HIGH), name + " mounts a run-high gate with no signal");
            if (name.equals("Bio_Generator")) {
                test.expect(port().insert(new ItemStack("Plant_Crop_Wheat_Item"), false) == 1,
                    "the mounted slot can load a live Bio Generator");
            } else {
                var chiller = FluidProcessors.at(world, a, y, b);
                chiller.setEnergy(50_000);
                test.expect(chiller.select("ice") && chiller.inlet().insert("Water", 1000, false) == 1000,
                    "supply a complete batch to the gated Chiller");
            }
        }

        void release() {
            boolean preserved = name.equals("Bio_Generator")
                ? !CompactGenerators.at(world, a, y, b).fuel().isEmpty()
                : FluidProcessors.at(world, a, y, b).getAmount() == 50_000;
            var meter = SignalReadings.read(world, a, y, b, Kind.PROGRESS);
            test.expect(preserved && meter != null && meter.fraction() == 0 && select(ControlMode.LOW),
                name + " waits without spending fuel or power, then switches to run-low");
        }

        void running() {
            var meter = SignalReadings.read(world, a, y, b, Kind.PROGRESS);
            test.expect(meter != null && meter.fraction() > lastProgress && meter.fraction() < 1
                    && select(ControlMode.ACTIVE) && level() == 15 && select(ControlMode.PROGRESS) && level() == meter.level()
                    && level() < 15,
                name + " reports rising progress separately from activity after " + lastProgress);
            if (meter != null) lastProgress = meter.fraction();
        }

        void battery() {
            ItemStack drill = new ItemStack(Equipment.DRILL.id());
            var port = port();
            var energy = SignalReadings.read(world, a, y, b, Kind.ENERGY);
            test.expect(select(ControlMode.INPUT_1) && level() == 0
                && port.insert(new ItemStack("Rock_Stone"), false) == 0
                && port.insert(drill, true) == 1 && aggregate() == 0
                && port.insert(drill, false) == 1 && aggregate() == 15 && level() == 15
                && drill.equals(port.extract(1, s -> true, false)) && aggregate() == 0 && level() == 0
                && energy != null && energy.equals(SignalReadings.read(world, a, y, b, Kind.ENERGY)),
                name + " reads and exchanges the drill independently of stored energy");
            var products = port.outputsOnly();
            var charged = Equipment.charged(drill, Equipment.DRILL.capacity());
            var crystal = new ItemStack(Battery.CRYSTAL);
            test.expect(port.insert(drill, false) == 1 && products.extract(1, s -> true, true) == null
                    && drill.equals(port.extract(1, s -> true, false)) && port.insert(crystal, false) == 1
                    && products.extract(1, s -> true, true) == null && crystal.equals(port.extract(1, s -> true, false))
                    && port.insert(charged, false) == 1 && charged.equals(products.extract(1, s -> true, false))
                    && products.extract(1, s -> true, false) == null,
                name + " the module keeps partial charges and crystals for targeted pulls and offers completed tools");
        }

        void outputs(SimpleItemContainer tray, int slots, int aggregate) {
            var stone = new ItemStack("Rock_Stone");
            var full = stone.withQuantity(stone.getItem().getMaxStack());
            test.expect(!select(ControlMode.INPUT_1), name + " refuses a nonexistent input");
            for (short i = 0; i < slots; i++) {
                var mode = ControlMode.valueOf("OUTPUT_" + (i + 1));
                short next = (short) ((i + 1) % slots);
                tray.setItemStackForSlot(i, full);
                test.expect(select(mode) && level() == 15 && aggregate() == aggregate, name + " full output " + (i + 1));
                tray.setItemStackForSlot(i, ItemStack.EMPTY);
                tray.setItemStackForSlot(next, full);
                test.expect(level() == 0 && aggregate() == aggregate && port().extract(1, s -> true, false) == null,
                    name + " empty selection ignores the adjacent full stack " + (i + 1));
                tray.setItemStackForSlot(next, ItemStack.EMPTY);
                tray.setItemStackForSlot(i, full);
                ItemPort selected = port();
                test.expect(level() == 15 && aggregate() == aggregate && full.equals(selected.extract(512, s -> true, true))
                        && full.equals(tray.getItemStack(i)), name + " full again with non-mutating preview " + (i + 1));
                try (var ignored = MachinePermissions.register(c -> c.world() == world && c.x() == a && c.y() == y && c.z() == b
                        && c.kind() == MachinePermissions.Kind.USE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                    test.expect(selected.extract(4, s -> true, false) == null && !select(ControlMode.CHARGE)
                            && full.equals(tray.getItemStack(i)) && level() == 0,
                        name + " rechecks controller permission before a cached pull and meter change");
                }
                test.expect(stone.equals(selected.extract(1, s -> true, false)) && level() > 0 && level() < 15,
                    name + " drains exactly one and measures a partial stack");
                var before = tray.getItemStack(i);
                test.expect(selected.extract(1, s -> {
                    InventoryModule.cycle(world, a - 1, y - 1, b);
                    return true;
                }, false) == null && !selected.canExtract() && before.equals(tray.getItemStack(i)),
                    name + " rejects a selection change during an extraction filter");
                tray.setItemStackForSlot(i, ItemStack.EMPTY);
            }
            test.expect(inventory().route(world, a - 1, y - 1, b, 0, true)
                    && port().canInsertAll(List.of(stone, stone)) && !port().canInsertAll(List.of(full, stone))
                    && tray.isEmpty(), name + " exchange previews share a single output slot");
            guards(tray, stone);
        }

        void guards(SimpleItemContainer tray, ItemStack stone) {
            test.expect(inventory().route(world, a - 1, y - 1, b, 0, false) && select(ControlMode.OUTPUT_1),
                name + " reselects the first slot on both fittings");
            var held = port();
            tray.setItemStackForSlot((short) 0, stone);
            try (var ignored = MachinePermissions.register(c -> c.world() == world && c.x() == a && c.y() == y - 1
                    && c.z() == b && c.kind() == MachinePermissions.Kind.USE
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                int reading = level();
                var result = held.extract(1, s -> true, true);
                test.expect(!held.canExtract() && result == null && reading == 0 && !select(ControlMode.CHARGE)
                        && stone.equals(tray.getItemStack((short) 0)),
                    name + " a claim on just the extender protects both the meter and retained port");
            }
            test.expect(held.canExtract() && level() > 0, name + " unblocking the extender restores both fittings");
            for (boolean meter : List.of(true, false)) {
                var visits = new AtomicInteger();
                try (var ignored = MachinePermissions.register(c -> {
                    if (c.world() == world && c.x() == a && c.y() == y && c.z() == b
                            && c.action().equals(meter ? CONTROL : PORT)) {
                        // Bound a regression here before it exhausts the world thread's stack.
                        if (visits.incrementAndGet() > 1 || (meter ? level() > 0 : held.canExtract())) {
                            return MachinePermissions.Decision.DENY;
                        }
                    }
                    return MachinePermissions.Decision.PASS;
                })) {
                    boolean visible = meter ? level() > 0 : held.canExtract();
                    test.expect(visible && visits.get() == 1, name + " a read-only policy inspects the same "
                        + (meter ? "meter" : "port") + " without recursion or disclosure (" + visits + " visits)");
                }
            }
            var filtered = new AtomicBoolean();
            try (var ignored = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == a && c.y() == y && c.z() == b && PORT.equals(c.action())
                        && filtered.compareAndSet(true, false)) inventory().route(world, a - 1, y - 1, b, 1, false);
                return MachinePermissions.Decision.PASS;
            })) {
                var result = held.extract(1, s -> {
                    filtered.set(true);
                    return true;
                }, false);
                test.expect(result == null && inventory().selection() == 1 && stone.equals(tray.getItemStack((short) 0)),
                    name + " changing slots in the final permission check cancels withdrawal");
            }
            tray.setItemStackForSlot((short) 0, stone);
            inventory().route(world, a - 1, y - 1, b, 0, false);
            var current = port();
            try (var ignored = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == a && c.y() == y && c.z() == b && CONTROL.equals(c.action())) {
                    test.place(a, y - 1, b, "air", UP);
                }
                return MachinePermissions.Decision.PASS;
            })) {
                test.expect(level() == 0, name + " a support lost during a meter check invalidates that same reading");
            }
            test.expect(!current.canExtract() && current.extract(1, s -> true, false) == null
                    && !select(ControlMode.OUTPUT_1) && level() == 0 && stone.equals(tray.getItemStack((short) 0)),
                name + " severing an extender invalidates the meter and pipe together");
        }
    }
}
