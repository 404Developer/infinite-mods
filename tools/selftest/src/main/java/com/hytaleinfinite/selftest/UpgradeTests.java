package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.Arrays;
import org.joml.Vector3d;

/** Compare real jobs, plug and unplug modules, then take apart and rebuild an upgraded assembler. */
record UpgradeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MILL = "Circuitry_Pulverizer";
    private static final String SPEED = "Circuitry_Speed_Module";
    private static final String EFFICIENCY = "Circuitry_Efficiency_Module";
    private static final String CAPACITOR = "Circuitry_Capacitor";
    private static final String PISTON = "Circuitry_Piston";
    private static final String CONTROL = "Circuitry_Control_Module";
    private static final String SPLICED = "Circuitry_Spliced_Module";
    private static final int PLAIN = 2, FAST = 5, LEAN = 8, BUFFER = 12;

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::build);
        test.step(20, this::shared);
        test.step(24, this::startAssembly);
        test.step(32, this::charge);
        test.step(40, this::startJobs);
        test.step(50, this::oneCapacitor);
        test.step(56, this::working);
        test.step(70, this::unplugged);
        test.step(90, this::normalCost);
        test.step(130, this::finished);
        test.step(145, this::secondBatch);
        test.step(160, this::drained);
        test.step(175, this::removeSpeed);
        test.step(185, this::assembled);
        test.step(205, this::fifthModule);
        test.step(212, this::shortByOne);
        test.step(225, this::makeCoils);
        test.step(235, () -> test.expect(ground(mill(LEAN), 2) && ground(mill(PLAIN), 2),
            "changing speed twice consumes the second ore once and makes exactly the second batch"));
        test.step(235, () -> bracket(8, 10, EFFICIENCY, Direction.WEST, true));
        test.step(260, this::upperRows);
        test.step(300, this::takeApart);
        test.step(492, this::stacked);
        return 500;
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, Direction.UP);
    }

    private void fit(int dx, int dy, int dz, String id, Direction support) {
        Direction mount = ModulePlacement.support(world, x + dx, y + dy, z + dz, id, support);
        test.expect(mount == support, "the clicked face owns " + id + " at " + dx + "," + dy + "," + dz);
        test.expect(Blocks.place(world, x + dx, y + dy, z + dz, id, ModulePlacement.rotation(support)),
            "mount " + id + " against " + support);
    }

    private boolean faces(int dx, int dy, int dz, Direction outward) {
        var rotation = Blocks.rotation(world, x + dx, y + dy, z + dz);
        return Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == outward && Blocks.rotate(rotation, 0, 0, -1).y == 1;
    }

    private PoweredMachine mill(int dx) {
        return PoweredMachines.at(world, x + dx, y, z + 3);
    }

    private PoweredMachine bench() {
        return PoweredMachines.at(world, x + 10, y, z + 10);
    }

    private static int modules(PoweredMachine m) {
        return m.speedModules() + m.efficiencyModules() + m.capacitors();
    }

    private void clear() {
        for (int dx = 1; dx <= 13; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = 2; dz <= 11; dz++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                }
            }
        }
    }

    private void build() {
        for (int dx : new int[] {PLAIN, FAST, LEAN, BUFFER}) {
            put(dx, 0, 3, MILL);
        }
        // No horizontal contact with the control machine.
        put(PLAIN, 1, 3, SPEED);
        put(PLAIN, -1, 3, EFFICIENCY);
        put(PLAIN - 1, 0, 2, CAPACITOR);
        put(FAST - 1, 0, 3, SPEED);
        put(LEAN + 1, 0, 3, EFFICIENCY);
        put(BUFFER - 1, 0, 3, CAPACITOR);
        put(BUFFER + 1, 0, 3, CAPACITOR);
        put(BUFFER, 0, 2, SPEED);
        put(BUFFER, 0, 4, EFFICIENCY);

        put(2, 0, 9, MILL);
        put(4, 0, 9, MILL);
        put(12, 0, 7, "Circuitry_Powered_Furnace");
        put(12, 1, 7, "Circuitry_Heating_Coil");
        put(2, 0, 7, PoweredMachine.CENTRIFUGE);
        put(6, 0, 7, "Circuitry_Grinder");
        put(9, 0, 7, "Circuitry_Foundry");

        // A module on the controller, one on each frame and one beside the missing piston.
        test.expect(Blocks.place(world, x + 10, y, z + 10, "Circuitry_Assembler", RotationTuple.NONE),
            "place the assembler with its two frames to the west");
        put(9, 0, 10, "Circuitry_Machine_Frame");
        put(9, 1, 10, "Circuitry_Machine_Frame");
        put(11, 0, 10, SPEED);
        put(8, 1, 10, EFFICIENCY);
        put(9, 0, 11, CAPACITOR);
        put(10, 1, 9, CAPACITOR);
    }

    private void shared() {
        test.expect(Blocks.isClear(Blocks.type(world, x + PLAIN, y + 1, z + 3))
                && Blocks.isClear(Blocks.type(world, x + PLAIN - 1, y, z + 2))
                && !Blocks.isClear(Blocks.type(world, x + 10, y + 1, z + 9)),
            "isolated upright fittings come off while a legacy socket waits for its missing piston");
        test.expect(ModulePlacement.support(world, x + 3, y, z + 9, SPEED, Direction.WEST) == Direction.WEST,
            "a module between two processors can be mounted to the western one");
        test.expect(ModulePlacement.support(world, x + 2, y, z + 8, CAPACITOR, Direction.DOWN) == Direction.SOUTH,
            "aiming at the floor beside a machine snaps to its side");
        test.expect(ModulePlacement.support(world, x + 2, y, z + 7, SPEED, Direction.DOWN) == null,
            "a loose upgrade cannot be placed on open ground");
        fit(3, 0, 9, SPEED, Direction.EAST);
        test.later(8, () -> {
            test.expect(PoweredMachines.at(world, x + 2, y, z + 9).speedModules() == 0
                && PoweredMachines.at(world, x + 4, y, z + 9).speedModules() == 1 && faces(3, 0, 9, Direction.WEST),
                "only the clicked machine receives the upgrade, with the turbine facing out");
            put(4, 0, 9, "air");
        });
        test.later(20, () -> test.expect(PoweredMachines.at(world, x + 2, y, z + 9).speedModules() == 0
            && Blocks.isClear(Blocks.type(world, x + 3, y, z + 9)), "breaking its host releases the module without swapping machines"));
    }

    private void startAssembly() {
        test.expect(!Assemblies.isReady(world, x + 10, y, z + 10) && modules(bench()) == 0
            && bench().getCapacity() == 50_000, "a packed assembler cannot use nearby upgrades");
        put(10, 1, 10, PISTON);
        for (int dx : new int[]{2, 6, 9}) {
            for (var part : Assemblies.of(world).missing(x + dx, y, z + 7)) {
                long pos = part.pos();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.part(), Direction.UP);
            }
        }
    }

    private void charge() {
        var m = mill(BUFFER);
        test.expect(m.speedModules() == 1 && m.efficiencyModules() == 1 && m.capacitors() == 2
            && m.getCapacity() == 4_025_000, "all four horizontal faces work and both capacitors add storage");
        test.expect(faces(BUFFER - 1, 0, 3, Direction.WEST) && faces(BUFFER + 1, 0, 3, Direction.EAST)
            && faces(BUFFER, 0, 2, Direction.NORTH) && faces(BUFFER, 0, 4, Direction.SOUTH),
            "legacy upright upgrades snap to their host on all four sides");
        m.setEnergy(22_000);
        var port = EnergyLookup.find(world, x + BUFFER, y, z + 3, Direction.UP);
        test.expect(port != null && port.insert(10_000, true) == 4_256 && m.getAmount() == 22_000
            && port.insert(10_000, false) == 4_256 && m.getAmount() == 26_256,
            "each capacitor adds 2,000 E of input and simulated charging leaves the reserve untouched");
        put(BUFFER - 1, 0, 3, "air");
        put(BUFFER, 0, 2, "air");
        put(BUFFER, 0, 4, "air");
    }

    private void oneCapacitor() {
        var m = mill(BUFFER);
        test.expect(modules(m) == 1 && m.capacitors() == 1 && m.getCapacity() == 2_025_000
            && m.insert(10_000, true) == 2_256 && m.getAmount() == 26_256,
            "one remaining capacitor keeps its own storage and input bonus");
        put(BUFFER + 1, 0, 3, "air");
    }

    @SuppressWarnings("deprecation")
    private void unplugged() {
        var m = mill(BUFFER);
        test.expect(modules(m) == 0 && m.insert(1, true) == 0 && m.insert(1, false) == 0 && m.getAmount() == 26_256,
            "unplugging the last capacitor protects surplus charge and blocks new input");
        var saved = PoweredMachine.CODEC.decode(PoweredMachine.CODEC.encode(m));
        if (test.expect(saved != null, "a pulverizer with surplus charge loads from its saved data")) {
            saved.copySettingsFrom(m);
            test.expect(saved.getAmount() == 26_256 && saved.insert(1, false) == 0,
                "reloading machine settings preserves charge above the bare capacity");
        }
        feed(BUFFER);
    }

    private void drained() {
        var m = mill(BUFFER);
        test.expect(ground(m, 1) && m.getAmount() == 24_656 && m.getCapacity() == 25_000 && m.insert(10_000, true) == 256,
            "the next job spends the surplus and charging resumes at the original limit");
    }

    private void feed(int dx) {
        var port = ItemLookup.find(world, x + dx, y, z + 3, Direction.NORTH);
        test.expect(port != null && port.insert(new ItemStack("Ore_Copper", 1), false) == 1,
            "feed one copper ore to pulverizer " + dx);
    }

    private void startJobs() {
        var plain = mill(PLAIN);
        var fast = mill(FAST);
        var lean = mill(LEAN);
        test.expect(modules(plain) == 0 && plain.speedFactor() == 1 && plain.workCost() == 32 && plain.getCapacity() == 25_000,
            "modules above, below and diagonally adjacent do not affect a pulverizer");
        test.expect(fast.speedModules() == 1 && fast.speedFactor() == 1.5f && fast.workCost() == 57,
            "a speed module increases the work rate and still costs energy");
        test.expect(lean.efficiencyModules() == 1 && lean.workCost() == 26 && lean.speedFactor() == 1,
            "an efficiency module reduces the cost of a working tick");
        for (int dx : new int[] {PLAIN, FAST, LEAN}) {
            mill(dx).setEnergy(25_000);
            feed(dx);
        }
        test.when(() -> !mill(FAST).output().isEmpty(), 80, () ->
            test.expect(ground(mill(FAST), 1) && mill(PLAIN).output().isEmpty(), "the faster machine delivers its dust first"));
    }

    private void working() {
        var plain = mill(PLAIN);
        var fast = mill(FAST);
        var lean = mill(LEAN);
        long ticks = Math.round((25_000 - plain.getAmount()) * world.getTps() / (32.0 * 20));
        test.expect(ticks > 0 && fast.progressShare() > plain.progressShare()
            && fast.getAmount() == 25_000 - ticks * fast.workCost() * 20 / world.getTps(), "faster progress pays the indicated energy each tick");
        test.expect(lean.progressShare() > 0 && lean.getAmount() > plain.getAmount()
            && lean.getAmount() == 25_000 - ticks * lean.workCost() * 20 / world.getTps(), "efficiency saves actual energy during the same job");
        put(LEAN + 1, 0, 3, "air");
    }

    private void normalCost() {
        var lean = mill(LEAN);
        long before = lean.getAmount();
        test.expect(lean.efficiencyModules() == 0 && lean.workCost() == 32 && lean.progressShare() > 0,
            "removing efficiency mid-job restores the base cost while the batch runs");
        long control = mill(PLAIN).getAmount();
        test.later(6, () -> test.expect(before > mill(LEAN).getAmount()
            && before - mill(LEAN).getAmount() == control - mill(PLAIN).getAmount(),
            "the two unmodified drives now spend the same energy"));
    }

    private static boolean ground(PoweredMachine m, int ores) {
        return m.input().isEmpty() && count(m, "Circuitry_Dust_Copper") == ores && count(m, "Circuitry_Dust_Small_Copper") == 3 * ores;
    }

    private static int count(PoweredMachine m, String id) {
        return m.contents().stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void finished() {
        test.expect(ground(mill(PLAIN), 1) && ground(mill(FAST), 1) && ground(mill(LEAN), 1),
            "each upgrade path consumes one ore and delivers exactly the same dust");
        test.expect(mill(PLAIN).getAmount() == 23_400 && mill(LEAN).getAmount() > mill(PLAIN).getAmount(),
            "unplugging efficiency keeps the savings earned before removal");
    }

    private void secondBatch() {
        feed(PLAIN);
        feed(LEAN);
        test.later(10, () -> {
            test.expect(mill(LEAN).progressShare() > 0 && mill(LEAN).progressShare() == mill(PLAIN).progressShare(),
                "the second batches start together at normal speed");
            fit(LEAN + 1, 0, 3, SPEED, Direction.WEST);
        });
    }

    private void removeSpeed() {
        var m = mill(LEAN);
        test.expect(m.speedModules() == 1 && m.progressShare() > mill(PLAIN).progressShare(),
            "adding speed to a running machine puts the same batch ahead");
        test.expect(faces(LEAN + 1, 0, 3, Direction.EAST) && "On".equals(Blocks.state(world, x + LEAN + 1, y, z + 3)),
            "the spinning turbine keeps its outward rotation");
        put(LEAN + 1, 0, 3, "air");
        test.later(20, () -> {
            var normal = mill(LEAN);
            test.expect(normal.speedModules() == 0 && normal.speedFactor() == 1 && normal.workCost() == 32
                && (ground(normal, 2) || normal.progressShare() > mill(PLAIN).progressShare()),
                "removing speed restores the normal rate without losing the work already paid for");
        });
    }

    private void shortByOne() {
        long cost = mill(FAST).nextCost(world.getTps());
        mill(FAST).setEnergy(cost - 1);
        feed(FAST);
        test.later(8, () -> {
            var m = mill(FAST);
            test.expect(m.status() == PoweredMachine.Status.NO_ENERGY && m.progressShare() == 0 && m.getAmount() == cost - 1,
                "the faster pulverizer waits when it lacks even one unit of energy");
            test.expect(m.insert(1, false) == 1, "top up to the cost of one upgraded tick");
        });
        test.later(16, () -> {
            var m = mill(FAST);
            test.expect(m.status() == PoweredMachine.Status.NO_ENERGY && m.getAmount() == 0
                && m.progressShare() > 0 && count(m, "Ore_Copper") == 1,
                "one paid tick advances the upgraded batch and leaves its ore in place");
        });
    }

    private void assembled() {
        bracket(8, 10, EFFICIENCY, Direction.WEST, false);
        bracket(10, 9, CAPACITOR, Direction.NORTH, false);
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 11, y, z + 10))
            && ModulePlacement.support(world, x + 9, y + 1, z + 10, SPEED, Direction.EAST) == null,
            "the lower case has a direct socket and the upper frame cannot itself be occupied");
        fit(12, -1, 7, EFFICIENCY, Direction.UP);
        var m = bench();
        test.expect(Assemblies.isReady(world, x + 10, y, z + 10) && m.speedModules() == 1 && m.efficiencyModules() == 1
            && m.capacitors() == 2, "controller, upper frame, lower frame and piston each contribute a module");
        var top = EnergyLookup.find(world, x + 9, y + 1, z + 10, Direction.UP);
        test.expect(top != null && top.getCapacity() == 4_050_000 && top.insert(10_000, true) == 5_024,
            "the upper frame exposes the upgraded capacity and input limit");
        fit(9, 0, 9, SPEED, Direction.SOUTH);
    }

    private void fifthModule() {
        var furnace = PoweredMachines.at(world, x + 12, y, z + 7);
        test.expect(furnace.efficiencyModules() == 1
            && Direction.of(Blocks.rotate(Blocks.rotation(world, x + 12, y - 1, z + 7), 0, 1, 0)) == Direction.DOWN,
            "the furnace can accept a module on its underside with the regulator facing down");
        test.expect(modules(bench()) == 4, "the entire assembler shares a four-module limit");
        put(11, 0, 10, "air");
    }

    private void makeCoils() {
        var m = bench();
        test.expect(m.speedModules() == 1 && m.efficiencyModules() == 1 && m.capacitors() == 2,
            "the frame-mounted speed module replaces the one removed from the controller");
        m.setEnergy(50_000);
        var port = ItemLookup.find(world, x + 10, y + 1, z + 10, Direction.UP);
        test.expect(port != null && port.insert(new ItemStack("Ingredient_Bar_Copper", 3), false) == 3
            && port.insert(new ItemStack("Ingredient_Bar_Iron", 1), false) == 1, "load an upgraded assembler through its piston");
    }

    private void bracket(int dx, int dz, String id, Direction outward, boolean active) {
        int mx = x + dx, my = y + 1, mz = z + dz;
        var block = Blocks.type(world, mx, my, mz);
        String name = id.substring("Circuitry_".length());
        String model = "/" + name + (active ? "_On" : "") + "_Braced.blockymodel";
        if (!test.expect(block != null && (active ? "BracedOn" : "Braced").equals(Blocks.state(world, mx, my, mz))
                && block.getCustomModel() != null && block.getCustomModel().endsWith(model) && faces(dx, 1, dz, outward)
                && (!active || block.getCustomModelAnimation() != null
                    && block.getCustomModelAnimation().endsWith("/" + name + "_On.blockyanim")),
                "the deck clamp stays upright on " + model + " facing " + outward)) {
            return;
        }
        double sx = .5 - outward.dx * 15 / 32., sz = .5 - outward.dz * 15 / 32.;
        test.expect(Blocks.spaces(world, mx, my, mz).length == 1
            && block.getHitboxTypeIndex() == block.getInteractionHitboxTypeIndex()
            && Arrays.stream(Blocks.boxes(world, mx, my, mz)).anyMatch(box -> box.containsPosition(sx, 1 / 32., sz)),
            "the latch is solid and selectable at the lower edge of its own cell on " + id);
        var breaking = block.getGathering().getBreaking();
        var drops = BlockHarvestUtils.getDrops(block, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
        test.expect(drops.size() == 1 && id.equals(drops.getFirst().getItemId()) && drops.getFirst().getQuantity() == 1,
            "harvesting a braced " + id + " returns one original module");
    }

    private void upperRows() {
        fit(2, 1, 6, "Circuitry_Fluid_Module", Direction.SOUTH);
        fit(6, 1, 8, "Circuitry_Mastery_Module", Direction.NORTH);
        fit(8, 1, 7, CONTROL, Direction.EAST);
        fit(11, 1, 7, SPEED, Direction.EAST);
        test.later(8, () -> {
            bracket(2, 6, "Circuitry_Fluid_Module", Direction.NORTH, false);
            bracket(6, 8, "Circuitry_Mastery_Module", Direction.SOUTH, false);
            bracket(8, 7, CONTROL, Direction.WEST, false);
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 11, y + 1, z + 7)),
                "the enclosed furnace upper row keeps its direct socket");
            var module = MachineModule.at(world, x + 8, y + 1, z + 7);
            test.expect(module != null && module.select(world, x + 8, y + 1, z + 7, ControlMode.LOW),
                "the control on the upper foundry can change mode");
        });
        test.later(16, () -> bracket(8, 7, CONTROL, Direction.WEST, true));
    }

    private void stacked() {
        bracket(8, 10, EFFICIENCY, Direction.WEST, false);
        put(8, 1, 10, "air");
        fit(8, 1, 10, SPLICED, Direction.EAST);
        fit(8, 0, 10, SPEED, Direction.EAST);
        test.later(5, () -> {
            bracket(8, 10, SPLICED, Direction.WEST, false);
            test.expect(bench().slotsUsed() == 4 && faces(8, 0, 10, Direction.WEST)
                    && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 8, y, z + 10)),
                "the upper splice clears the lower turbine even with an extra saved fitting");
            // Leave the original rack for the visitor's live menu and removal checks.
            put(8, 0, 10, "air");
            put(8, 1, 10, "air");
            fit(8, 1, 10, EFFICIENCY, Direction.EAST);
        });
    }

    private void takeApart() {
        long energy = bench().getAmount();
        test.expect(energy < 50_000 && bench().input().isEmpty() && count(bench(), "Circuitry_Heating_Coil") == 2,
            "the upgraded assembler completes one batch of coils");
        put(10, 0, 9, "Rock_Stone");
        put(10, 1, 10, "air");
        test.later(20, () -> {
            test.expect(!Assemblies.isReady(world, x + 10, y, z + 10) && modules(bench()) == 0 && bench().getAmount() == energy,
                "breaking the piston releases all upgrades and keeps unspent energy");
            test.expect(Blocks.isClear(Blocks.type(world, x + 10, y + 1, z + 9))
                && faces(8, 1, 10, Direction.WEST), "only the attachment on the missing piston comes off");
            var bag = new SimpleItemContainer((short) 2);
            int items = DroppedItems.collect(world, new Vector3d(x + 10, y, z + 9),
                new Vector3d(x + 11, y + 3, z + 10), ContainerPort.of(bag));
            test.expect(items == 1 && CAPACITOR.equals(Containers.stacks(bag).getFirst().getItemId())
                    && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 8, y + 1, z + 10)),
                "one original capacitor drops and the loose frame sheds its deck clamp");
            put(10, 0, 9, "air");
            put(10, 1, 10, PISTON);
        });
        test.later(180, () -> fit(10, 1, 9, CAPACITOR, Direction.SOUTH));
        test.later(190, () -> test.expect(Assemblies.isReady(world, x + 10, y, z + 10)
            && modules(bench()) == 4 && bench().getCapacity() == 4_050_000 && bench().getAmount() == energy
            && count(bench(), "Circuitry_Heating_Coil") == 2, "rebuilding restores upgrades without duplicating coils or energy"));
    }
}
