package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Status;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.signals.LeverInteraction;

import static com.hytaleinfinite.api.world.Direction.*;

/** Four live displays and a second row for interrupted work, protected blocks and scarce supplies. */
record FieldMachineTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String DIRT = "Soil_Dirt";
    private static final String TILLED = "Soil_Dirt_Tilled";
    private static final String STONE = "Rock_Stone";
    private static final String LOG = "Wood_Oak_Trunk";
    private static final String CROP = "Plant_Crop_Wheat_Block";
    private static final String SEEDS = "Plant_Seeds_Wheat";
    private static final String BOOST = "Tool_Fertilizer";
    private static final int SECOND = 8;
    private static final long START = 20_000;

    int schedule() {
        int tps = world.getTps();
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(12, this::assemble);
        test.step(27, this::sealed);
        int t = 3 * tps + 65;
        test.step(t - 21, this::ports);
        test.step(t, this::supply);
        test.step(t + 14, this::running);
        test.step(t + 27, this::paused);
        test.step(t + 68, this::resume);
        test.step(t + 4 * tps + 10, this::results);
        test.step(t + 4 * tps + 28, this::folded);
        test.step(t + 6 * tps + 36, this::refit);
        int end = t + 12 * tps + 64;
        test.step(end, this::finish);
        return end + 1;
    }

    private void clear() {
        for (int dy = 4; dy >= -1; dy--) {
            for (int dx = -2; dx <= 26; dx++) {
                for (int dz = -2; dz <= 12; dz++) {
                    // Seedlings have empty collision material and must still be cleared on a replay.
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                    if (Fluids.fluid(world, x + dx, y + dy, z + dz) != null) {
                        Fluids.set(world, x + dx, y + dy, z + dz, null, 0);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String block) {
        test.place(x + dx, y + dy, z + dz, block, UP);
    }

    private void build() {
        for (int row : new int[]{0, SECOND}) {
            put(0, 0, row, FieldMachines.BREAKER);
            put(12, 0, row, FieldMachines.CUTTER);
            put(19, 0, row, FieldMachines.FERTILIZER);
            put(12, -1, row + 1, DIRT);
            for (int h = 0; h < 3; h++) {
                put(12, h, row + 1, LOG);
            }
            put(19, -1, row + 1, TILLED);
            put(19, 0, row + 1, CROP);
        }
        put(12, 3, 1, "Plant_Leaves_Oak");
        put(0, -1, 2, TILLED);
        put(0, 0, 2, CROP + "_Eternal");
        put(0, -1, SECOND + 2, DIRT);
        put(0, 0, SECOND + 2, STONE);
        put(6, 0, 0, FieldMachines.PLACER);
        put(5, -1, 1, DIRT);
        put(6, -1, 2, STONE);
        put(6, 0, 2, CHEST);
        put(20, -1, 0, STONE);
        put(20, 0, 0, "Signals_Lever");
        put(7, -1, SECOND, STONE);
        for (var rotation : RotationTuple.VALUES) {
            if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Blocks.rotate(rotation, 0, 0, 1).x == 1) {
                test.expect(Blocks.place(world, x + 6, y, z + SECOND, FieldMachines.PLACER, rotation),
                    "turn the second placer east");
                break;
            }
        }
    }

    private FieldMachine at(int dx, int dz) {
        return FieldMachines.at(world, x + dx, y, z + dz);
    }

    private ItemPort port(int dx, int dz, Direction side) {
        return ItemLookup.find(world, x + dx, y, z + dz, side);
    }

    private boolean is(int dx, int dy, int dz, String id) {
        var type = Blocks.withoutState(Blocks.type(world, x + dx, y + dy, z + dz));
        return type != null && type.getId().equals(id);
    }

    private void assemble() {
        // Plot size changes the area the head tends, never the structure needed to run it.
        for (int dx : new int[]{6, 12, 19}) {
            var head = Blocks.type(world, x + dx, y, z);
            test.expect(head != null && at(dx, 0) != null && Assembly.of(head) == null,
                "the field head at " + dx + " is a complete single block");
        }
        for (int row : new int[]{0, SECOND}) {
            var missing = Assemblies.of(world).missing(x, y, z + row);
            test.expect(missing.size() == 2 && missing.stream().allMatch(spot -> spot.part().equals(FRAME)
                && BlockPos.x(spot.pos()) == x && BlockPos.y(spot.pos()) == y && Math.abs(BlockPos.z(spot.pos()) - z - row) == 1),
                "the breaker outlines one frame in front and one behind");
            put(0, 0, row + 1, FRAME);
            put(0, 0, row - 1, FRAME);
        }
        test.expect(Blocks.setState(world, x, y, z + 2, "StageFinal"), "ripen the perennial wheat");
    }

    private void sealed() {
        test.expect(EnergyLookup.find(world, x, y, z, UP) == null && port(0, 1, DOWN) == null,
            "an unfolding breaker cannot draw charge or expose drops");
        test.expect(at(6, 0).status() == Status.NEED_ITEM && at(19, 0).status() == Status.NEED_WATER,
            "the empty planter and dry fertilizer say what they need");
    }

    private void ports() {
        put(6, -1, 1, TILLED);
        put(7, -1, 3, TILLED);
        put(8, -1, 1, TILLED);
        put(6, -1, 3, TILLED);
        test.expect(at(0, 1) == at(0, 0) && at(0, -1) == at(0, 0) && at(0, 0).crops() && at(0, 0).size() == 1,
            "either frame opens the same single-square, crop-safe breaker");
        for (int dx : new int[]{0, 6, 12, 19}) {
            var power = EnergyLookup.find(world, x + dx, y, z, WEST);
            int limit = dx == 12 ? 4000 : 50_000;
            test.expect(power != null && power.insert(Long.MAX_VALUE, true) == limit && power.extract(1, false) == 0
                && power.getAmount() == 0 && !power.canExtract(), "power input limit and simulation at field machine " + dx);
            boolean input = dx == 6 || dx == 19;
            var items = port(dx, 0, input ? UP : DOWN);
            test.expect(items != null && items.canInsert() == input && items.canExtract() != input
                && port(dx, 0, input ? DOWN : UP) == null && port(dx, 0, NORTH) == null, "vertical item routing at " + dx);
        }
        test.expect(BlockSides.nextEnergy(world, x, y, z + 1, WEST) == SideMode.OFF
            && EnergyLookup.find(world, x, y, z, WEST) == null
            && BlockSides.nextEnergy(world, x, y, z, WEST) == SideMode.IMPORT, "a frame and its controller share power settings");
        var inlet = FluidLookup.find(world, x + 19, y, z, WEST);
        test.expect(inlet != null && inlet.capacity() == 4000 && inlet.insert("Water", 6000, true) == 4000
            && inlet.amount() == 0 && inlet.insert("Lava", 250, false) == 0 && !inlet.canExtract()
            && FluidLookup.find(world, x + 19, y, z, UP) == null && FluidLookup.find(world, x + 6, y, z, WEST) == null,
            "only the fertilizer has a four-bucket, water-only side inlet");
        var planter = port(6, 0, UP);
        test.expect(planter.insert(new ItemStack(CHEST), false) == 0 && planter.insert(new ItemStack(FRAME), true) == 0
            && planter.insert(new ItemStack(SEEDS + "_Eternal"), true) == 1 && at(6, 0).input().isEmpty(),
            "the planter accepts perennial seeds and rejects storage blocks and assembly parts");
        test.expect(port(19, 0, UP).insert(new ItemStack(SEEDS), false) == 0, "seeds stay out of the fertilizer hopper");
    }

    private void supply() {
        test.expect(is(6, 0, 1, BlockType.EMPTY_KEY) && is(7, 0, 3, BlockType.EMPTY_KEY)
            && is(6, -1, 1, TILLED) && is(7, -1, 3, TILLED), "the planter starts with two clear tilled beds");
        for (int row : new int[]{0, SECOND}) {
            EnergyLookup.find(world, x, y, z + row - 1, NORTH).insert(START, false);
            EnergyLookup.find(world, x + 12, y, z + row, DOWN).insert(4000, false);
            EnergyLookup.find(world, x + 6, y, z + row, UP).insert(START, false);
            EnergyLookup.find(world, x + 19, y, z + row, UP).insert(START, false);
            FluidLookup.find(world, x + 19, y, z + row, NORTH).insert("Water", row == 0 ? 250 : 249, false);
        }
        var second = at(0, SECOND);
        second.toggleCrops();
        for (short i = 0; i < 4; i++) {
            second.output().setItemStackForSlot(i, new ItemStack("Ingredient_Bar_Iron"), false);
        }
        at(6, 0).cycleSize();
        test.expect(port(6, 0, UP).insert(new ItemStack(SEEDS, 5), false) == 5
            && port(6, SECOND, UP).insert(new ItemStack(DIRT, 1), false) == 1,
            "supply the seed plot and the turned placer");
        test.expect(port(19, 0, UP).insert(new ItemStack(BOOST).withMaxDurability(5).withDurability(5), false) == 1,
            "accept a fertilizer bag with five uses");
    }

    private static FieldMachine reload(FieldMachine m) {
        return FieldMachine.CODEC.decode(FieldMachine.CODEC.encode(m, new ExtraInfo()), new ExtraInfo());
    }

    private void running() {
        for (int dx : new int[]{0, 6, 12, 19}) {
            var m = at(dx, 0);
            var saved = reload(m);
            var reading = SignalReadings.read(world, x + dx, y, z + (dx == 0 ? 1 : 0), SignalReadings.Kind.ACTIVITY);
            test.expect(m.working() && m.progressShare() > 0 && reading != null && reading.level() == 15
                && "Working".equals(Blocks.state(world, x + dx, y, z))
                && Inspector.inspect(world, x + dx, y, z).stream().anyMatch(line -> line.contains("on completion")),
                "animation, Probe and activity agree at " + dx + " (" + m.status() + ")");
            test.expect(saved.getAmount() == m.getAmount() && saved.kind() == m.kind() && saved.size() == m.size()
                && saved.inlet().amount() == m.inlet().amount() && saved.progressShare() == m.progressShare(),
                "an interrupted field stroke can resume at " + dx);
        }
        test.expect(at(0, SECOND).status() == Status.FULL && at(0, SECOND).getAmount() == START
            && is(0, 0, SECOND + 2, STONE), "a full output leaves both terrain and energy alone");
        test.expect(at(19, SECOND).status() == Status.NEED_WATER && at(19, SECOND).inlet().amount() == 249,
            "a partial dose cannot start a crop");
        test.expect(LeverInteraction.use(world, x + 20, y, z), "pause the first fertilizer");
        put(7, 0, SECOND, CHEST);
    }

    private void paused() {
        var m = at(19, 0);
        float progress = m.progressShare();
        test.expect(m.status() == Status.PAUSED && progress > 0 && m.getAmount() == START && m.inlet().amount() == 250,
            "the lever freezes a stroke before any water or charge is spent");
        test.step(3 * world.getTps() + 122, () -> test.expect(at(19, 0).progressShare() == progress
            && at(19, 0).input().getItemStack((short) 0).getDurability() == 5, "a paused sprinkler saves its dose and bag"));
    }

    private void resume() {
        test.expect(LeverInteraction.use(world, x + 20, y, z), "release the sprinkler");
        FluidLookup.find(world, x + 19, y, z + SECOND, EAST).insert("Water", 1, false);
        test.expect(is(7, 0, SECOND, CHEST) && at(6, SECOND).getAmount() == START && !at(6, SECOND).input().isEmpty(),
            "a chest installed mid-stroke wins the space and the placer keeps its block");
        put(7, 0, SECOND, "air");
        var out = port(0, SECOND + 1, DOWN);
        for (int i = 0; i < 4; i++) {
            test.expect(out.extract(1, s -> true, false) != null, "drain blocked slot " + i + " through the forward frame");
        }
    }

    private static int count(FieldMachine m, String id) {
        return Containers.stacks(m.output()).stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void results() {
        var planter = at(6, 0);
        test.expect(is(6, 0, 1, CROP) && is(7, 0, 3, CROP) && is(5, 0, 1, BlockType.EMPTY_KEY)
            && is(8, 0, 1, BlockType.EMPTY_KEY) && is(6, 0, 3, BlockType.EMPTY_KEY) && is(6, 0, 2, CHEST)
            && planter.getAmount() == START - 800 && planter.input().getItemStack((short) 0).getQuantity() == 3,
            "two of five seeds reach open tilled beds in the plot, leaving the chest, its far side and outside beds alone"
                + " (beds " + Blocks.type(world, x + 6, y - 1, z + 1).getId() + ", "
                + Blocks.type(world, x + 7, y - 1, z + 3).getId() + ", reserve " + planter.getAmount() + ")");
        test.expect(is(7, 0, SECOND, DIRT) && at(6, SECOND).input().isEmpty() && at(6, SECOND).getAmount() == START - 400,
            "the turned placer spends one block and 400 E after its space clears");
        FieldMachine cutter = at(12, 0);
        test.expect(count(cutter, LOG) == 3 && cutter.getAmount() == 3690 && is(12, 0, 1, BlockType.EMPTY_KEY)
            && is(12, 3, 1, BlockType.EMPTY_KEY), "one leafy oak gives exactly three logs for 310 E, got "
            + Containers.stacks(cutter.output()) + ", reserve " + cutter.getAmount());
        test.expect(is(12, 0, SECOND + 1, LOG) && at(12, SECOND).getAmount() == 4000 && at(12, SECOND).output().isEmpty(),
            "a bare timber post stays standing");
        test.expect("Stage2".equals(Blocks.state(world, x + 19, y, z + 1))
            && "Stage1".equals(Blocks.state(world, x + 19, y, z + SECOND + 1))
            && at(19, 0).input().getItemStack((short) 0).getDurability() == 4, "one bag use adds one extra wheat stage");
        for (int row : new int[]{0, SECOND}) {
            var irrigator = at(19, row);
            test.expect(irrigator.getAmount() == START - 2640 && irrigator.inlet().amount() == 0,
                "one crop costs 2,640 E and 250 mB at row " + row);
        }
        var breaker = at(0, 0);
        test.expect(count(breaker, "Plant_Crop_Wheat_Item") >= 1 && breaker.getAmount() == START - 5240
            && is(0, 0, 2, CROP + "_Eternal") && "Stage1".equals(Blocks.state(world, x, y, z + 2)),
            "the breaker stores the harvest once and leaves perennial wheat regrowing");
        var reading = SignalReadings.read(world, x, y, z - 1, SignalReadings.Kind.ITEMS);
        test.expect(reading != null && reading.level() > 0 && count(reload(breaker), "Plant_Crop_Wheat_Item") > 0,
            "stored produce survives reload and is visible through the rear frame");
        test.expect(at(0, SECOND).working() && at(0, SECOND).progressShare() > 0, "the cleared terrain breaker starts working");
        put(0, 0, SECOND - 1, "air");
        breaker.toggleCrops();
        breaker.cycleSize();
        put(1, -1, 4, DIRT);
        put(1, 0, 4, STONE);
        put(-1, -1, 4, DIRT);
        put(-1, 0, 4, STONE);
        put(-1, 1, 4, CHEST);
    }

    private void folded() {
        var second = at(0, SECOND);
        test.expect(!Assemblies.isReady(world, x, y, z + SECOND) && port(0, SECOND, DOWN) == null
            && EnergyLookup.find(world, x, y, z + SECOND, EAST) == null && second.getAmount() == START
            && second.progressShare() > 0 && !reload(second).crops(), "an incomplete breaker keeps its mode, progress and charge");
    }

    private void refit() {
        test.expect(is(0, 0, SECOND + 2, STONE), "the disconnected breaker never edits its plot");
        put(0, 0, SECOND - 1, FRAME);
    }

    private void finish() {
        for (int row : new int[]{0, SECOND}) {
            var m = at(0, row);
            test.expect(count(m, "Rock_Stone_Cobble") == 1 && m.getAmount() == START - (row == 0 ? 2 : 1) * 5240,
                "one exposed stone yields one cobble for exactly one charge after restart at row " + row
                    + ", contents " + Containers.stacks(m.output()) + ", reserve " + m.getAmount());
            var out = port(0, row - 1, DOWN);
            test.expect(out.extract(20, s -> s.getItemId().equals("Rock_Stone_Cobble"), true) != null
                && out.extract(20, s -> s.getItemId().equals("Rock_Stone_Cobble"), false) != null
                && out.extract(20, s -> s.getItemId().equals("Rock_Stone_Cobble"), false) == null,
                "a simulated extraction and two real requests can take only the single cobble");
        }
        test.expect(is(-1, 0, 4, STONE) && is(-1, 1, 4, CHEST) && is(0, 0, 2, CROP + "_Eternal"),
            "terrain mode preserves a chest, its support and the young crop");
        var copy = at(0, 0).clone();
        copy.cycleSize();
        test.expect(copy.size() == 5 && reload(copy).size() == 5 && at(0, 0).size() == 3, "a larger plot saves independently");
        copy.cycleSize();
        test.expect(copy.size() == 1, "the largest plot cycles back to a single square");
    }
}
