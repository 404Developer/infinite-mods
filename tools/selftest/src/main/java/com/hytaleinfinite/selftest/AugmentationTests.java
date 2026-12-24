package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.Arrays;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.circuitry.augmentation.Augment.CONDUIT;
import static com.hytaleinfinite.circuitry.augmentation.Augment.MAGNET;
import static com.hytaleinfinite.circuitry.augmentation.Augment.PROSPECTOR;
import static com.hytaleinfinite.circuitry.augmentation.Augment.RECYCLER;
import static com.hytaleinfinite.circuitry.augmentation.Augmentations.FIT_COST;

/** Two independent labs and two fitters, close enough to compete for the same wearer's sockets. */
record AugmentationTests(SelfTest test, World world, int x, int y, int z) {
    private static final int BASIC = 4, FAST = 10, LEFT = 14, RIGHT = 20;
    private static final String PRISM = "Circuitry_Core_Prism";
    private static final short FIRST = 0;

    int schedule() {
        int second = world.getTps();
        int ready = 3 * second + 45;
        int active = ready + second + 8;
        int resume = active + 34;
        int end = resume + 7 * second + 26;
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(12, this::assemble);
        test.step(22, () -> test.expect(ItemLookup.find(world, x + BASIC, y, z + 5, UP) == null
                && EnergyLookup.find(world, x + LEFT, y, z + 14, UP) == null,
            "unfolding labs do not expose item or power ports"));
        test.step(ready, this::load);
        test.step(ready + 8, this::power);
        test.step(active, this::compare);
        test.step(active + 10, this::pause);
        test.step(active + 21, this::interrupt);
        test.step(resume, this::rebuild);
        test.step(end, this::delivery);
        test.step(end + 10, this::cancel);
        return Math.max(end + 11, controlMessages(second));
    }

    /** Follow the instructions on a copper mill, including a held lever after one complete pulse. */
    private int controlMessages(int second) {
        int bx = x + 4, bz = z + 23;
        Runnable flip = () -> test.expect(LeverInteraction.use(world, bx - 2, y, bz), "press F on the mill lever");
        Runnable wrench = () -> test.expect(MachineModule.cycle(world, bx - 1, y, bz) != null, "cycle the Control Module");
        test.step(0, () -> {
            for (int dx = -2; dx <= 0; dx++) {
                for (int dy = 1; dy >= -1; dy--) {
                    Blocks.place(world, bx + dx, y + dy, bz, "air", UP);
                }
            }
        });
        test.step(5, () -> {
            test.place(bx - 2, y - 1, bz, "Rock_Stone", UP);
            test.place(bx - 2, y, bz, "Signals_Lever", UP);
            test.place(bx, y, bz, PulverizerPage.ID, UP);
        });
        test.step(12, () -> test.expect(Blocks.place(world, bx - 1, y, bz, "Circuitry_Control_Module",
            ModulePlacement.rotation(EAST)), "mount the control between lever and mill"));
        test.step(20, () -> {
            var port = ItemLookup.find(world, bx, y, bz, UP);
            test.expect(port != null && port.insert(new ItemStack("Ore_Copper", 4), false) == 4, "load four copper ore");
            panel(bx, bz, "Run high", "signal on", "F on lever");
            flip.run();
        });
        test.step(25, wrench);
        test.step(30, () -> {
            panel(bx, bz, "Run low", "signal off", "F on lever");
            flip.run();
        });
        test.step(35, wrench);
        test.step(40, () -> {
            panel(bx, bz, "Pulse", "One cycle per pulse", "F once");
            flip.run();
        });
        test.step(45, () -> {
            panel(bx, bz, "Pulse", "needs more energy");
            PoweredMachines.at(world, bx, y, bz).setEnergy(25_000);
        });
        int cycle = (5 * second + 1) / 2 + 8;
        int held = 45 + cycle;
        test.step(held, () -> {
            panel(bx, bz, "Pulse", "One cycle per pulse", "F twice", "off, then on");
            var mill = PoweredMachines.at(world, bx, y, bz);
            var probe = Inspector.inspect(world, bx, y, bz);
            test.expect(mill.gated() && count(mill, "Ore_Copper") == 3
                    && probe.stream().anyMatch(s -> s.contains("F twice"))
                    && probe.stream().anyMatch(s -> s.contains("Run high") && s.contains("Infinite Wrench"))
                    && Inspector.inspect(world, bx - 1, y, bz).stream().anyMatch(s -> s.contains("F twice")),
                "one held pulse finishes one ore and both Probe readings explain how to restart");
            test.place(bx, y + 1, bz, "Signals_Constant", UP);
        });
        test.step(held + 6, () -> {
            panel(bx, bz, "Pulse", "direct signal");
            test.place(bx, y + 1, bz, "air", UP);
            flip.run();
        });
        test.step(held + 12, () -> {
            panel(bx, bz, "Pulse", "F once");
            flip.run();
        });
        test.step(held + 18, flip);
        int released = held + 12 + cycle;
        test.step(released, () -> {
            panel(bx, bz, "Pulse", "F once");
            var mill = PoweredMachines.at(world, bx, y, bz);
            test.expect(mill.gated() && count(mill, "Ore_Copper") == 2,
                "following the two-press prompt runs exactly one more cycle");
            test.place(bx, y + 1, bz, "Signals_Constant", UP);
        });
        test.step(released + 5, wrench);
        test.step(released + 10, () -> {
            panel(bx, bz, "Meter", "direct signal");
            for (int i = 0; i < 4; i++) {
                wrench.run();
            }
            test.place(bx, y + 1, bz, "air", UP);
        });
        test.step(released + 15, () -> {
            panel(bx, bz, "Run high", "signal on");
            flip.run();
        });
        int finished = released + 15 + 2 * cycle;
        test.step(finished, () -> {
            var mill = PoweredMachines.at(world, bx, y, bz);
            // Nine small pieces combine into one full dust on the third ore.
            test.expect(mill.status() == PoweredMachine.Status.IDLE && mill.input().isEmpty()
                    && count(mill, "Circuitry_Dust_Copper") == 5 && count(mill, "Circuitry_Dust_Small_Copper") == 3,
                "leaving the lever on in Run high processes both remaining ore");
            flip.run();
        });
        return finished + 1;
    }

    private static int count(PoweredMachine mill, String id) {
        return mill.contents().stream().filter(stack -> id.equals(stack.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void panel(int bx, int bz, String mode, String... prompts) {
        var page = PulverizerPage.open(InstrumentSnapshot.viewer(), BlockModule.getBlockEntity(world, bx, y, bz));
        if (test.expect(page != null, "open the controlled Pulverizer")) {
            var labels = InstrumentSnapshot.read(page).labels();
            String message = labels.getOrDefault("#Status", "");
            test.expect(mode.equals(labels.get("#CapacitorsLabel")) && Arrays.stream(prompts).allMatch(message::contains),
                "mill shows " + mode + " and " + String.join(", ", prompts) + " (got " + message + ")");
        }
    }

    private void clear() {
        for (int dx = 2; dx <= 22; dx++) {
            for (int dz = 3; dz <= 18; dz++) {
                if (dz > 7 && (dx < 12 || dz < 12)) {
                    continue;
                }
                for (int dy = 3; dy >= -1; dy--) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                }
            }
        }
    }

    private void build() {
        for (int dx : new int[]{BASIC, FAST, LEFT, RIGHT}) {
            String id = dx < LEFT ? Augmentations.RESEARCH : Augmentations.AUGMENTATION;
            test.expect(Blocks.place(world, x + dx, y, row(dx), id, RotationTuple.NONE), "place " + id);
        }
        // A covered spot for the visitor's repair test. Even at noon, only the bank pays.
        for (int dx = 16; dx <= 18; dx++) {
            for (int dz = 16; dz <= 18; dz++) {
                test.place(x + dx, y - 1, z + dz, "Rock_Stone", UP);
                test.place(x + dx, y + 3, z + dz, "Rock_Stone", UP);
            }
        }
        for (Augment chip : Augment.values()) {
            var ingredients = chip.ingredients();
            boolean exists = Item.getAssetMap().getAsset(chip.item()) != null;
            for (var item : ingredients) {
                exists &= Item.getAssetMap().getAsset(item.getItemId()) != null;
            }
            test.expect(exists && ingredients.length == 3 && chip.cost() > FIT_COST,
                chip.title() + " has a physical chip and a complete research recipe");
        }
    }

    private int row(int dx) {
        return z + (dx < LEFT ? 5 : 14);
    }

    private Lab lab(int dx) {
        return Augmentations.at(world, x + dx, y, row(dx));
    }

    private void assemble() {
        for (int dx : new int[]{BASIC, FAST, LEFT, RIGHT}) {
            var sites = Assemblies.of(world).missing(x + dx, y, row(dx));
            test.expect(sites.size() == (dx < LEFT ? 3 : 10)
                    && sites.stream().allMatch(s -> s.clear() && s.accepts(PRISM) && s.accepts(Cores.FRAME)),
                "station " + dx + " accepts either grade in every required outline");
            for (var site : sites) {
                long pos = site.pos();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), dx == BASIC ? Cores.FRAME : PRISM, UP);
            }
        }
    }

    private void load() {
        test.expect(lab(BASIC).research() && lab(BASIC).input().getCapacity() == 3
                && !lab(LEFT).research() && lab(LEFT).input().getCapacity() == 1
                && Assemblies.isReady(world, x + RIGHT, y, row(RIGHT)),
            "stations agree on controller type, trays and completion");
        var socket = ItemLookup.find(world, x + LEFT, y, row(LEFT), UP);
        var board = PROSPECTOR.ingredients()[0];
        test.expect(socket != null && socket.insert(board, true) == 1 && !lab(LEFT).takes(0, board)
                && lab(LEFT).acceptsStock(board) && socket.insert(new ItemStack("Rock_Stone"), true) == 0
                && socket.insert(new ItemStack(MAGNET.item()), true) == 1 && lab(LEFT).input().isEmpty()
                && lab(LEFT).stock().isEmpty(),
            "calibration accepts chips only, stock accepts logic boards and simulations leave both empty");
        var locked = lab(FAST).clone();
        for (var stack : CONDUIT.ingredients()) {
            locked.port(UP).insert(stack, false);
        }
        test.expect(!locked.startResearch(CONDUIT, new AugmentProfile()) && !locked.busy()
                && locked.input().getItemStack((short) 1).getQuantity() == 2 && lab(FAST).input().isEmpty(),
            "a clean character cannot research a dependent chip and cloned trays are independent");
        for (int dx : new int[]{BASIC, FAST}) {
            var machine = lab(dx);
            var port = ItemLookup.find(world, x + dx, y + 1, row(dx), UP);
            test.expect(port != null && port.canInsert() && !port.canExtract()
                    && port.insert(new ItemStack(MAGNET.item()), false) == 0
                    && Augmentations.at(world, x + dx, y + 1, row(dx)) == machine,
                "research inputs through a fitted upper core reject stray chips");
            Augment design = dx == BASIC ? PROSPECTOR : MAGNET;
            for (var item : design.ingredients()) {
                test.expect(port.insert(item, false) == item.getQuantity(), "research tray feeds " + item.getItemId());
            }
            test.expect(machine.startResearch(design, new AugmentProfile())
                    && !machine.startResearch(design, new AugmentProfile()),
                "one request owns the supplied recipe");
        }
    }

    private void power() {
        for (int tps : new int[]{20, 30, 60}) {
            test.expect(Math.abs(tps * Lab.stepsPerTick(tps, 1) * 128 - 2560) < 1e-8
                    && Math.abs(tps * Lab.stepsPerTick(tps, 7) * 64 - 2048) < 1e-8,
                "research and calibration reserve the same energy per second at " + tps + " ticks/s");
        }
        for (int dx : new int[]{BASIC, FAST}) {
            Lab machine = lab(dx);
            var power = EnergyLookup.find(world, x + dx, y + 1, row(dx), UP);
            test.expect(machine.status() == Lab.Status.NO_ENERGY && machine.progressShare() == 0
                    && power != null && !power.canExtract() && power.insert(5000, true) == machine.inputLimit()
                    && machine.getAmount() == 0 && power.insert(5000, false) == machine.inputLimit()
                    && power.insert(1, false) == 0,
                "no work without power and a single shared input budget through the frame");
            machine.setEnergy(machine.cost() + 17);
        }
    }

    private void compare() {
        var basic = lab(BASIC);
        var fast = lab(FAST);
        var activity = SignalReadings.read(world, x + BASIC, y + 1, row(BASIC), SignalReadings.Kind.ACTIVITY);
        test.expect(basic.working() && fast.working() && fast.progressShare() > basic.progressShare()
                && basic.progressShare() > 0 && activity != null && activity.level() == 15
                && "Working".equals(Blocks.state(world, x + BASIC, y, row(BASIC)))
                && Inspector.inspect(world, x + BASIC, y + 1, row(BASIC)).stream().anyMatch(line -> line.contains("Prospector")),
            "prism research overtakes a cheaper recipe and reports work through Probe and signals");
        var saved = Lab.CODEC.encode(basic, new ExtraInfo());
        var copy = Lab.CODEC.decode(saved, new ExtraInfo()).clone();
        var previous = saved.asDocument().clone();
        previous.put("Wearer", new org.bson.BsonString(""));
        var resumed = Lab.CODEC.decode(previous, new ExtraInfo());
        test.expect(resumed.job() == PROSPECTOR && resumed.progressShare() == basic.progressShare(),
            "a saved research station with an empty wearer ID resumes its paid job");
        test.expect(copy.job() == PROSPECTOR && copy.progressShare() == basic.progressShare()
                && copy.getAmount() == basic.getAmount() && copy.input().getItemStack((short) 1).getQuantity() == 2
                && saved.equals(Lab.CODEC.encode(copy, new ExtraInfo())),
            "reserved energy, active recipe and exact ingredients survive a save and clone");
        test.place(x + BASIC, y, row(BASIC) + 1, "Signals_Constant", UP);
    }

    private void pause() {
        Lab lab = lab(BASIC);
        float progress = lab.progressShare();
        test.expect(lab.status() == Lab.Status.PAUSED && !lab.working() && progress > 0,
            "a high signal pauses research");
        lab.output().setItemStackForSlot(FIRST, new ItemStack(RECYCLER.item()));
        test.place(x + BASIC, y, row(BASIC) + 1, "air", UP);
        test.later(6, () -> test.expect(lab.status() == Lab.Status.FULL && lab.progressShare() == progress
                && lab.getAmount() == PROSPECTOR.cost() + 17 && lab.input().getItemStack((short) 1).getQuantity() == 2,
            "a blocked destination preserves all work, power and inputs"));
    }

    private void interrupt() {
        test.place(x + BASIC, y + 1, row(BASIC), "air", UP);
    }

    private void rebuild() {
        Lab machine = lab(BASIC);
        test.expect(!Assemblies.isReady(world, x + BASIC, y, row(BASIC))
                && machine.status() == Lab.Status.PAUSED && machine.job() == PROSPECTOR
                && EnergyLookup.find(world, x + BASIC, y, row(BASIC), DOWN) == null,
            "a removed core suspends a still-owned job and closes ports");
        machine.output().removeItemStackFromSlot(FIRST);
        test.place(x + BASIC, y + 1, row(BASIC), Cores.FRAME, UP);
    }

    private void delivery() {
        for (int dx : new int[]{BASIC, FAST}) {
            var machine = lab(dx);
            var design = dx == BASIC ? PROSPECTOR : MAGNET;
            var output = ItemLookup.find(world, x + dx, y, row(dx), DOWN);
            var reading = SignalReadings.read(world, x + dx, y, row(dx), SignalReadings.Kind.ITEMS);
            test.expect(machine.getAmount() == 17 && machine.input().isEmpty() && !machine.busy()
                    && reading != null && reading.level() > 0 && output != null && !output.canInsert() && output.canExtract(),
                design.title() + " consumes exactly its materials and energy and offers output below");
            var chip = output.extract(64, stack -> true, false);
            test.expect(!ItemStack.isEmpty(chip) && design.item().equals(chip.getItemId()) && chip.getQuantity() == 1
                    && output.extract(64, stack -> true, false) == null,
                "one chip per research cycle with no repeated extraction");
            if (dx == FAST && !ItemStack.isEmpty(chip)) {
                test.expect(lab(LEFT).port(UP).insert(chip, false) == 1, "a researched chip feeds the fitting station");
            }
        }
        for (var item : MAGNET.ingredients()) {
            lab(FAST).port(UP).insert(item, false);
        }
        lab(FAST).setEnergy(MAGNET.cost());
        lab(FAST).startResearch(MAGNET, new AugmentProfile());
        test.later(5, () -> lab(FAST).input().removeItemStackFromSlot((short) 1));
    }

    private void cancel() {
        var machine = lab(FAST);
        test.expect(!machine.busy() && machine.status() == Lab.Status.MISSING && machine.output().isEmpty()
                && machine.getAmount() == MAGNET.cost() && !ItemStack.isEmpty(machine.input().getItemStack(FIRST)),
            "taking a required material stops its job without losing charge or the other materials");
        for (int dx : new int[]{LEFT, RIGHT}) {
            lab(dx).setEnergy(3L * FIT_COST);
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        var player = visitor.ref();
        var ref = player.getReference();
        var original = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        var previous = motion.getMovementStates();
        var standing = new MovementStates();
        standing.onGround = true;
        motion.setMovementStates(standing);
        Runnable finish = () -> {
            motion.setMovementStates(previous);
            visitor.stand(original.x, original.y, original.z);
            then.run();
        };
        visitor.stand(x + 3.5, y, z + 17.5);
        fit(LEFT, player, MAGNET);
        test.expect(!lab(LEFT).busy(), "a stale remote fit request has no effect");
        stand(visitor);
        fit(LEFT, player, MAGNET);
        test.expect(lab(LEFT).job() == MAGNET, "a nearby player starts a personal calibration");
        test.later(5, () -> {
            var saved = Lab.CODEC.encode(lab(LEFT), new ExtraInfo());
            var loaded = Lab.CODEC.decode(saved, new ExtraInfo());
            test.expect(loaded.job() == MAGNET && loaded.progressShare() > 0
                    && Lab.CODEC.encode(loaded, new ExtraInfo()).equals(saved),
                "a save keeps a pending calibration bound to the same wearer");
            visitor.stand(x + 3.5, y, z + 17.5);
        });
        test.later(9, () -> {
            test.expect(!lab(LEFT).busy() && lab(LEFT).getAmount() == 3L * FIT_COST
                    && !lab(LEFT).input().isEmpty() && !Augmentations.fitted(player, MAGNET),
                "leaving an active calibration keeps the physical chip and every unit of power");
            stand(visitor);
            lab(RIGHT).input().setItemStackForSlot(FIRST, new ItemStack(MAGNET.item()));
            fit(LEFT, player, MAGNET);
            fit(RIGHT, player, MAGNET);
            test.expect(lab(LEFT).busy() && lab(RIGHT).busy(), "two stations begin independently for one wearer");
            test.when(() -> !lab(LEFT).busy() && !lab(RIGHT).busy(), 3 * world.getTps(),
                () -> compete(player, () -> scan(visitor, finish)));
        });
    }

    private void stand(PretendPlayer visitor) {
        visitor.stand(x + 17.5, y, z + 17.5);
    }

    private void fit(int dx, PlayerRef player, Augment design) {
        Augmentations.fit(world, x + dx, y, row(dx), player, design);
    }

    private void compete(PlayerRef player, Runnable then) {
        var a = lab(LEFT);
        var b = lab(RIGHT);
        test.expect(Augmentations.count(player) == 1 && Augmentations.fitted(player, MAGNET)
                && Augmentations.unlocked(player, MAGNET) && a.input().isEmpty() != b.input().isEmpty()
                && a.getAmount() + b.getAmount() == 5L * FIT_COST,
            "only the first completion installs, consumes a chip and spends energy");
        for (int dx : new int[]{LEFT, RIGHT}) {
            var next = dx == LEFT ? RECYCLER : CONDUIT;
            lab(dx).input().setItemStackForSlot(FIRST, new ItemStack(next.item()));
            fit(dx, player, next);
        }
        test.when(() -> !a.busy() && !b.busy(), 3 * world.getTps(), () -> sockets(player, then));
    }

    private void sockets(PlayerRef player, Runnable then) {
        var station = lab(LEFT);
        var profile = Augmentations.profile(player);
        if (!test.expect(profile != null && profile.count() == 3 && profile.fitted(RECYCLER) && profile.fitted(CONDUIT),
                "learning Magnet permits both dependent upgrades")) {
            then.run();
            return;
        }
        var saved = AugmentProfile.CODEC.encode(profile, new ExtraInfo());
        var copy = AugmentProfile.CODEC.decode(saved, new ExtraInfo()).clone();
        test.expect(copy.count() == 3 && copy.unlocked(RECYCLER) && copy.fitted(MAGNET)
                && saved.equals(AugmentProfile.CODEC.encode(copy, new ExtraInfo())) && new AugmentProfile().count() == 0,
            "the saved character retains all sockets while a new character has none");
        station.input().setItemStackForSlot(FIRST, new ItemStack(PROSPECTOR.item()));
        station.setEnergy(FIT_COST);
        fit(LEFT, player, PROSPECTOR);
        test.expect(station.busy(), "a fourth chip can be fitted alongside the first three");
        test.when(() -> !station.busy(), 3 * world.getTps(), () -> {
            test.expect(Augmentations.count(player) == 4 && station.input().isEmpty(),
                "a fourth calibration consumes exactly one chip");
            eject(player, PROSPECTOR);
            checkRemoval(player, copy, then);
        });
    }

    private void checkRemoval(PlayerRef player, AugmentProfile copy, Runnable then) {
        var station = lab(LEFT);
        station.output().setItemStackForSlot(FIRST, new ItemStack(CONDUIT.item()));
        remove(player, MAGNET);
        test.expect(Augmentations.fitted(player, MAGNET), "an occupied output prevents ejection without losing a chip");
        station.output().removeItemStackFromSlot(FIRST);
        eject(player, MAGNET);
        eject(player, CONDUIT);
        test.expect(copy.count() == 3 && Augmentations.count(player) == 1 && Augmentations.unlocked(player, MAGNET),
            "ejection preserves knowledge, independent saved copies and fitted dependants");
        repair(player, then);
    }

    private void remove(PlayerRef player, Augment design) {
        Augmentations.remove(world, x + LEFT, y, row(LEFT), player, design);
    }

    private void eject(PlayerRef player, Augment design) {
        remove(player, design);
        var out = lab(LEFT).port(DOWN);
        var chip = out.extract(4, stack -> true, false);
        remove(player, design);
        test.expect(chip != null && chip.getItemId().equals(design.item()) && chip.getQuantity() == 1
                && lab(LEFT).output().isEmpty() && !Augmentations.fitted(player, design),
            "only one " + design.title() + " chip can be returned from a socket");
    }

    private void repair(PlayerRef player, Runnable then) {
        var ref = player.getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var inventory = bar.getInventory();
        byte initial = bar.getActiveSlot();
        // Other tour stops may have left rechargeable tools which would draw on the same bank.
        var carried = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var previous = new SimpleItemContainer(carried.getCapacity());
        Containers.copy(carried, previous);
        carried.clear();
        var hatchet = new ItemStack("Tool_Hatchet_Iron").withMaxDurability(50).withDurability(49);
        inventory.setItemStackForSlot(FIRST, hatchet, false);
        inventory.setItemStackForSlot((short) 1, Equipment.charged(new ItemStack(Equipment.BANK.id()), 128), false);
        bar.setActiveSlot((byte) 0, ref, ref.getStore());
        test.later(world.getTps() + 5, () -> {
            test.expect(inventory.getItemStack(FIRST).getDurability() == 50
                    && Equipment.energy(inventory.getItemStack((short) 1)) == 0,
                "Recycler uses the last 128 E from a hotbar bank to restore one point on the held gathering tool");
            carried.clear();
            Containers.copy(previous, carried);
            bar.setActiveSlot(initial, ref, ref.getStore());
            eject(player, RECYCLER);
            then.run();
        });
    }

    private void scan(PretendPlayer visitor, Runnable then) {
        var player = visitor.ref();
        lab(LEFT).setEnergy(FIT_COST);
        lab(LEFT).input().setItemStackForSlot(FIRST, new ItemStack(PROSPECTOR.item()));
        fit(LEFT, player, PROSPECTOR);
        test.when(() -> !lab(LEFT).busy(), 3 * world.getTps(), () -> {
            var ref = player.getReference();
            var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
            test.place(x + 19, y, z + 17, "Ore_Iron_Stone", UP);
            visitor.forgetMessages();
            motion.getMovementStates().crouching = true;
            test.later(world.getTps() / 2 + 6, () -> {
                test.expect(visitor.messages().stream().filter(s -> s.startsWith("circuitry.augmentation.ore ")).count() == 1,
                    "one crouch reports the nearby ore exactly once");
                motion.getMovementStates().crouching = false;
                test.place(x + 19, y, z + 17, "Circuitry_Uranium_Ore", UP);
                test.later(world.getTps() * 2, () -> {
                    visitor.forgetMessages();
                    motion.getMovementStates().crouching = true;
                    test.later(world.getTps() / 2 + 6, () -> {
                        test.expect(visitor.messages().stream().filter(s -> s.startsWith("circuitry.augmentation.ore ")).count() == 1,
                            "a fresh crouch highlights nearby Circuitry uranium in the Prospector chip");
                        motion.getMovementStates().crouching = false;
                        test.place(x + 19, y, z + 17, "air", UP);
                        eject(player, PROSPECTOR);
                        test.expect(Augmentations.count(player) == 0, "the visitor leaves with all upgrade sockets empty");
                        then.run();
                    });
                });
            });
        });
    }
}
