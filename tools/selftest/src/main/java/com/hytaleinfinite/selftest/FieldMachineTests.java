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
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.HashMap;
import java.util.function.LongFunction;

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
        for (int dy = 4; dy >= -2; dy--) {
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
        treeBoundaries();
        resumedTrees();
        new TreeSurveyTests(test).run();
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
        // Trunks in grown trees continue below the cut. The second column and buried logs
        // must not be mistaken for an adjoining player build or another tree.
        put(12, -2, 1, DIRT);
        put(13, -2, 1, DIRT);
        put(12, -1, 1, LOG);
        put(13, -1, 1, LOG);
        put(13, 0, 1, LOG);
        put(13, 1, 1, LOG);
        put(12, 2, 1, LOG + "_Full");
        put(12, 3, 1, "Plant_Leaves_Oak");
        put(24, 0, 0, FieldMachines.PLACER);
        put(24, -1, 1, STONE);
        put(24, 0, 4, FieldMachines.BREAKER);
        put(23, 0, 4, FRAME);
        put(25, 0, 4, FRAME);
        put(24, -1, 5, STONE);
        put(24, -2, 5, "Rock_Bedrock");
        put(24, 0, SECOND, FieldMachines.PLACER);
        put(24, -1, SECOND + 1, DIRT);
        put(0, -1, 1, TILLED);
        put(0, 0, 1, CROP + "_Eternal");
        put(0, -1, SECOND + 1, DIRT);
        put(0, 0, SECOND + 1, STONE);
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

    private void treeBoundaries() {
        long root = BlockPos.pack(0, 0, 0);
        var cells = new HashMap<Long, String>();
        for (int dx : new int[]{0, 2}) {
            cells.put(BlockPos.pack(dx, -1, 0), DIRT);
            for (int dy = 0; dy <= 4; dy++) cells.put(BlockPos.pack(dx, dy, 0), LOG);
            cells.put(BlockPos.pack(dx, 5, 0), "Plant_Leaves_Oak");
        }
        cells.put(BlockPos.pack(1, 5, 0), "Plant_Leaves_Oak");
        var left = TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, ""));
        test.expect(left != null && left.wood().size() == 5 && left.foliage().size() == 1,
            "a shared canopy cannot lead into a neighbouring tree or take its leaves");
        for (int dy = -1; dy <= 1; dy++) cells.put(BlockPos.pack(-1, dy, -1), LOG + "_Full");
        var corner = TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, ""));
        test.expect(corner != null && corner.wood().size() == 5, "a separate diagonal trunk stays intact");
        cells.put(BlockPos.pack(1, 4, 0), LOG);
        test.expect(TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, "")) == null,
            "a high bridge between rooted trunks is unsafe");
        cells.remove(BlockPos.pack(1, 4, 0));
        cells.put(BlockPos.pack(1, 1, 0), LOG + "_Full");
        var joined = TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, ""));
        test.expect(joined != null && joined.wood().size() == 11, "two low roots can join just above the cut");
        cells.put(BlockPos.pack(-1, 1, 0), CHEST);
        test.expect(TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, "")) == null,
            "a chest attached to the trunk prevents the harvest");
        cells.clear();
        cells.put(BlockPos.pack(0, -1, 0), "Rock_Shale");
        for (int i = 0; i < 5; i++) cells.put(BlockPos.pack(0, i, 0), LOG);
        cells.put(BlockPos.pack(0, 3, 1), "Deco_Nest");
        cells.put(BlockPos.pack(0, 4, -1), "Rock_Crystal_Pink_Block");
        cells.put(BlockPos.pack(1, 5, 0), LOG);
        cells.put(BlockPos.pack(2, 5, 0), LOG);
        cells.put(BlockPos.pack(2, 6, 0), "Plant_Leaves_Oak");
        var arch = TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, ""));
        test.expect(arch != null && arch.wood().size() == 7 && arch.foliage().size() == 1
            && arch.wood().stream().allMatch(p -> LOG.equals(cells.get(p))),
            "a steep unsupported limb reaches its crown but the nest and crystal stay out of the cut list");
        for (int i = -2; i < 5; i++) cells.put(BlockPos.pack(2, i, 0), LOG);
        var separate = TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, ""));
        test.expect(separate != null && separate.wood().size() == 5 && separate.foliage().isEmpty(),
            "the diagonal limb cannot lead into a second rooted tree");
        for (int i = -2; i < 0; i++) cells.put(BlockPos.pack(0, i, 0), LOG);
        cells.put(BlockPos.pack(1, 4, 0), LOG);
        test.expect(TreeSurvey.scan(root, root, p -> cells.getOrDefault(p, "")) == null,
            "a high bridge stays unsafe even if both trunks have two deep roots");
    }

    private void resumedTrees() {
        long root = BlockPos.pack(0, 0, 0);
        long cutter = BlockPos.pack(-1, 0, 0);
        var cells = new HashMap<Long, String>();
        LongFunction<String> read = p -> cells.getOrDefault(p, "");
        // A short fork with four feet. The last foot is the end of a partly filled batch.
        for (int dx : new int[]{0, 2}) {
            cells.put(BlockPos.pack(dx, -1, 0), DIRT);
            for (int dy = 0; dy <= 2; dy++) cells.put(BlockPos.pack(dx, dy, 0), LOG);
        }
        cells.put(BlockPos.pack(1, 2, 0), LOG);
        cells.put(BlockPos.pack(2, 0, -1), LOG);
        cells.put(BlockPos.pack(2, 0, 1), LOG);
        cells.put(BlockPos.pack(0, 3, 0), "Plant_Leaves_Oak");
        var fork = TreeSurvey.forCutter(root, cutter, read, "");
        if (!test.expect(fork != null && fork.wood().size() == 9, "the four-foot tree has one common fork")) return;
        String saved = fork.remaining(1, read);
        fork.foliage().forEach(cells::remove);
        cells.remove(fork.wood().getLast());
        var rest = TreeSurvey.forCutter(root, cutter, read, saved);
        test.expect(TreeSurvey.forCutter(root, cutter, read, "") == null && rest != null
                && rest.wood().equals(fork.wood().subList(0, 8)),
            "only the cutter with a matching saved stroke can finish the stripped three-foot fork");
        cells.put(BlockPos.pack(1, 2, 0), LOG + "_Full");
        test.expect(TreeSurvey.forCutter(root, cutter, read, saved) == null,
            "a replacement trunk invalidates the saved stroke");
        cells.put(BlockPos.pack(1, 2, 0), LOG);
        cells.put(BlockPos.pack(0, 1, 1), CHEST);
        test.expect(TreeSurvey.forCutter(root, cutter, read, saved) == null,
            "a chest added during a pause still prevents the cut");
        cells.clear();
        // A nearby crystal trunk has its own foot. Losing the crown must not add it to the job.
        String crystal = "Wood_Crystal_Trunk";
        cells.put(BlockPos.pack(0, -1, 0), "Rock_Shale");
        cells.put(BlockPos.pack(1, -1, 1), "Rock_Shale");
        for (int dy = 0; dy <= 2; dy++) cells.put(BlockPos.pack(0, dy, 0), crystal);
        cells.put(BlockPos.pack(1, 0, 1), crystal);
        cells.put(BlockPos.pack(1, 1, 1), crystal);
        cells.put(BlockPos.pack(0, 3, 0), "Plant_Leaves_Crystal");
        var tree = TreeSurvey.forCutter(root, cutter, read, "");
        if (!test.expect(tree != null && tree.wood().size() == 3, "the crystal trunk has a separate neighbour")) return;
        saved = tree.remaining(0, read);
        tree.foliage().forEach(cells::remove);
        rest = TreeSurvey.forCutter(root, cutter, read, saved);
        test.expect(rest != null && rest.wood().equals(tree.wood()),
            "stripping the last crystal leaf does not extend the stroke to a nearby outcrop");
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
                && Math.abs(BlockPos.x(spot.pos()) - x) == 1 && BlockPos.y(spot.pos()) == y && BlockPos.z(spot.pos()) == z + row),
                "the breaker outlines one frame to either side");
            put(1, 0, row, FRAME);
            put(-1, 0, row, FRAME);
        }
        test.expect(Blocks.setState(world, x, y, z + 1, "StageFinal"), "ripen the perennial wheat");
    }

    private void sealed() {
        test.expect(EnergyLookup.find(world, x, y, z, UP) == null && port(1, 0, DOWN) == null,
            "an unfolding breaker cannot draw charge or expose drops");
        test.expect(at(6, 0).status() == Status.NEED_ITEM && at(19, 0).status() == Status.NEED_WATER,
            "the empty planter and dry fertilizer say what they need");
    }

    private void ports() {
        put(6, -1, 1, TILLED);
        put(7, -1, 3, TILLED);
        put(8, -1, 1, TILLED);
        put(6, -1, 3, TILLED);
        test.expect(at(1, 0) == at(0, 0) && at(-1, 0) == at(0, 0) && at(0, 0).crops() && at(0, 0).size() == 1,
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
        test.expect(BlockSides.nextEnergy(world, x - 1, y, z, WEST) == SideMode.OFF
            && EnergyLookup.find(world, x, y, z, WEST) == null
            && BlockSides.nextEnergy(world, x, y, z, WEST) == SideMode.IMPORT, "a frame and its controller share power settings");
        var inlet = FluidLookup.find(world, x + 19, y, z, WEST);
        test.expect(inlet != null && inlet.capacity() == 4000 && inlet.insert("Water", 6000, true) == 4000
            && inlet.amount() == 0 && inlet.insert("Lava", 250, false) == 0 && !inlet.canExtract()
            && FluidLookup.find(world, x + 19, y, z, UP) == null && FluidLookup.find(world, x + 6, y, z, WEST) == null,
            "only the fertilizer has a four-bucket side inlet for water or slurry");
        allFaces();
        var planter = port(6, 0, UP);
        test.expect(planter.insert(new ItemStack(CHEST), true) == 1 && planter.insert(new ItemStack(FRAME), true) == 1
            && planter.insert(new ItemStack(SEEDS + "_Eternal"), true) == 1 && at(6, 0).input().isEmpty(),
            "the planter accepts perennial seeds, plain storage and loose frames without consuming a simulated offer");
        test.expect(port(19, 0, UP).insert(new ItemStack(SEEDS), false) == 0, "seeds stay out of the fertilizer hopper");
    }

    private void allFaces() {
        for (int dx : new int[]{0, 6, 12, 19}) {
            var machine = at(dx, 0);
            boolean input = machine.inputSlots() > 0;
            machine.toggleFaces();
            boolean accessible = true;
            for (var side : Direction.ALL) {
                var port = port(dx, 0, side);
                accessible &= port != null && port.canInsert() == input && port.canExtract();
            }
            var saved = FieldMachine.CODEC.decode(FieldMachine.CODEC.encode(machine, new ExtraInfo()), new ExtraInfo());
            test.expect(accessible && machine.clone().allFaces() && saved.allFaces(),
                "All faces exposes the actual tray on every side and persists for " + machine.kind());
            var stale = port(dx, 0, NORTH);
            if (dx == 6) {
                var stone = new ItemStack("Rock_Stone", 3);
                test.expect(stale.insert(stone, false) == 3 && stone.equals(port(dx, 0, DOWN).extract(3, s -> true, false))
                        && machine.input().isEmpty(), "the Placer can load through the back and unload below");
            }
            if (dx == 19) {
                var feed = FluidLookup.find(world, x + dx, y, z, DOWN);
                var drain = FluidLookup.find(world, x + dx, y, z, UP);
                test.expect(feed != null && drain != null && feed.insert("MineralSlurry", 4000, false) == 4000
                        && drain.extract("MineralSlurry", 1250, false) == 1250 && feed.amount() == 2750
                        && FluidLookup.identity(feed) == FluidLookup.identity(drain) && FluidLookup.move(feed, drain, 250) == 0
                        && drain.insert("Water", 1, false) == 0 && drain.extract("MineralSlurry", 3000, false) == 2750,
                    "vertical fertilizer connections share one reservoir and cannot circulate the same liquid");
                machine.toggleFaces();
                test.expect(!feed.canInsert() && !drain.canExtract() && feed.insert("Water", 100, false) == 0
                        && machine.inlet().amount() == 0, "reverting to side feed closes cached vertical ports");
            } else machine.toggleFaces();
            test.expect(!stale.canInsert() && !stale.canExtract() && port(dx, 0, NORTH) == null,
                "reverting the face mode also disables retained tray handles on " + machine.kind());
        }
    }

    private void supply() {
        test.expect(is(6, 0, 1, BlockType.EMPTY_KEY) && is(7, 0, 3, BlockType.EMPTY_KEY)
            && is(6, -1, 1, TILLED) && is(7, -1, 3, TILLED), "the planter starts with two clear tilled beds");
        for (int row : new int[]{0, SECOND}) {
            EnergyLookup.find(world, x - 1, y, z + row, NORTH).insert(START, false);
            EnergyLookup.find(world, x + 12, y, z + row, DOWN).insert(4000, false);
            EnergyLookup.find(world, x + 6, y, z + row, UP).insert(START, false);
            EnergyLookup.find(world, x + 19, y, z + row, UP).insert(START, false);
            FluidLookup.find(world, x + 19, y, z + row, NORTH).insert("Water", row == 0 ? 250 : 239, false);
        }
        var second = at(0, SECOND);
        second.toggleCrops();
        test.expect(!reload(second).crops() && reload(second).digDepth() == 0,
            "terrain mode remains surface-only after reload");
        var digger = at(24, 4);
        digger.cycleMode();
        digger.cycleMode();
        digger.cycleMode();
        var saved = reload(digger);
        test.expect(saved.digDepth() == 8, "an eight-layer dig survives reload");
        saved.cycleMode();
        test.expect(saved.digDepth() == 64, "the next setting reaches 64 layers");
        saved.cycleMode();
        test.expect(saved.digDepth() == 512, "the last dig setting reaches the world floor");
        saved.cycleMode();
        test.expect(saved.crops() && saved.digDepth() == 0 && digger.digDepth() == 8,
            "cycling back to crops clears the depth only on the changed machine");
        for (int row : new int[]{0, 4, SECOND}) {
            EnergyLookup.find(world, x + 24, y, z + row, WEST).insert(START, false);
        }
        test.expect(port(24, 0, UP).insert(new ItemStack("Rock_Quartzite"), false) == 1
            && port(24, SECOND, UP).insert(new ItemStack("Plant_Sapling_Oak"), false) == 1,
            "placers accept building stone and saplings");
        for (short i = 0; i < 4; i++) {
            second.output().setItemStackForSlot(i, new ItemStack("Ingredient_Bar_Iron"), false);
        }
        at(6, 0).cycleSize();
        test.expect(port(6, 0, UP).insert(new ItemStack(SEEDS, 5), false) == 5
            && port(6, SECOND, UP).insert(new ItemStack(DIRT, 1), false) == 1,
            "supply the seed plot and the turned placer");
        test.expect(port(19, 0, UP).insert(new ItemStack(BOOST).withMaxDurability(5).withDurability(5), false) == 1,
            "accept a fertilizer bag with five uses");
        // This small tree can be entirely gone before the slower heads reach the usual inspection tick.
        test.when(() -> at(12, 0).working() && at(12, 0).progressShare() > 0, 14, () -> inspectWorking(12));
    }

    private static FieldMachine reload(FieldMachine m) {
        return FieldMachine.CODEC.decode(FieldMachine.CODEC.encode(m, new ExtraInfo()), new ExtraInfo());
    }

    private void inspectWorking(int dx) {
        var m = at(dx, 0);
        var saved = reload(m);
        var reading = SignalReadings.read(world, x + (dx == 0 ? 1 : dx), y, z, SignalReadings.Kind.ACTIVITY);
        test.expect(m.working() && m.progressShare() > 0 && reading != null && reading.level() == 15
            && "Working".equals(Blocks.state(world, x + dx, y, z))
            && Inspector.inspect(world, x + dx, y, z).stream().anyMatch(line -> line.contains("on completion")),
            "animation, Probe and activity agree at " + dx + " (" + m.status() + ")");
        test.expect(saved.getAmount() == m.getAmount() && saved.kind() == m.kind() && saved.size() == m.size()
            && saved.inlet().amount() == m.inlet().amount() && saved.progressShare() == m.progressShare(),
            "an interrupted field stroke can resume at " + dx);
    }

    private void running() {
        for (int dx : new int[]{0, 6, 19}) inspectWorking(dx);
        test.expect(at(0, SECOND).status() == Status.FULL && at(0, SECOND).getAmount() == START
            && is(0, 0, SECOND + 1, STONE), "a full output leaves both terrain and energy alone");
        test.expect(at(19, SECOND).status() == Status.NEED_WATER && at(19, SECOND).inlet().amount() == 239
                && at(19, SECOND).getAmount() == START,
            "239 mB cannot start a crop or spend any power");
        test.expect(LeverInteraction.use(world, x + 20, y, z), "pause the first fertilizer");
        put(7, 0, SECOND, CHEST);
    }

    private void paused() {
        var m = at(19, 0);
        float progress = m.progressShare();
        test.expect(m.status() == Status.PAUSED && progress > 0 && m.getAmount() == START && m.inlet().amount() == 250,
            "the lever freezes a stroke before any water or charge is spent");
        test.expect(reload(m).feedReturn().amount() == 10 && m.feedReturn().extract("Water", 250, false) == 10
                && m.inlet().amount() == 240 && m.feedReturn().amount() == 0,
            "a paused or reloaded stroke reserves exactly 240 mB and releases only the excess");
        test.step(3 * world.getTps() + 122, () -> test.expect(at(19, 0).progressShare() == progress
            && at(19, 0).input().getItemStack((short) 0).getDurability() == 5, "a paused sprinkler saves its dose and bag"));
    }

    private void resume() {
        test.expect(LeverInteraction.use(world, x + 20, y, z), "release the sprinkler");
        FluidLookup.find(world, x + 19, y, z + SECOND, EAST).insert("Water", 1, false);
        test.expect(is(7, 0, SECOND, CHEST) && at(6, SECOND).getAmount() == START && !at(6, SECOND).input().isEmpty(),
            "a chest installed mid-stroke wins the space and the placer keeps its block");
        put(7, 0, SECOND, "air");
        var out = port(1, SECOND, DOWN);
        for (int i = 0; i < 4; i++) {
            test.expect(out.extract(1, s -> true, false) != null, "drain blocked slot " + i + " through the right frame");
        }
    }

    private static int count(FieldMachine m, String id) {
        return Containers.stacks(m.output()).stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void results() {
        test.expect(is(24, 0, 1, "Rock_Quartzite") && at(24, 0).getAmount() == START - 400
            && is(24, 0, SECOND + 1, "Plant_Sapling_Oak") && at(24, SECOND).getAmount() == START - 400,
            "a placer lays quartzite and another plants an oak sapling in dirt");
        test.expect(is(24, -1, 5, BlockType.EMPTY_KEY) && is(24, -2, 5, "Rock_Bedrock")
            && count(at(24, 4), "Rock_Stone_Cobble") == 1 && at(24, 4).getAmount() == START - 5240,
            "a deeper breaker reaches through air, takes one stone and stops at bedrock");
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
        test.expect(count(cutter, LOG) + count(cutter, LOG + "_Full") == 5 && cutter.getAmount() == 3490
            && is(12, 0, 1, BlockType.EMPTY_KEY) && is(13, 0, 1, BlockType.EMPTY_KEY)
            && is(12, -1, 1, LOG) && is(13, -1, 1, LOG)
            && is(12, 3, 1, BlockType.EMPTY_KEY), "a wide oak leaves the buried stump and gives five logs for 510 E, got "
            + Containers.stacks(cutter.output()) + ", reserve " + cutter.getAmount() + ", stumps "
            + Blocks.type(world, x + 12, y - 1, z + 1).getId() + " / " + Blocks.type(world, x + 13, y - 1, z + 1).getId());
        test.expect(is(12, 0, SECOND + 1, LOG) && at(12, SECOND).getAmount() == 4000 && at(12, SECOND).output().isEmpty(),
            "a bare timber post stays standing");
        for (int dx = 11; dx <= 13; dx++) {
            for (int dz = SECOND + 1; dz <= SECOND + 3; dz++) {
                if (dx == 12 && dz == SECOND + 1) continue; // The original bare post is still here.
                put(dx, -1, dz, DIRT);
                for (int h = 0; h < 3; h++) put(dx, h, dz, LOG);
            }
        }
        put(12, 3, SECOND + 2, "Plant_Leaves_Oak");
        test.expect("Stage2".equals(Blocks.state(world, x + 19, y, z + 1))
            && "Stage1".equals(Blocks.state(world, x + 19, y, z + SECOND + 1))
            && at(19, 0).input().getItemStack((short) 0).getDurability() == 4, "one bag use adds one extra wheat stage");
        for (int row : new int[]{0, SECOND}) {
            var irrigator = at(19, row);
            test.expect(irrigator.getAmount() == START - 2640 && irrigator.inlet().amount() == 0,
                "one crop costs 2,640 E and 240 mB at row " + row);
        }
        var breaker = at(0, 0);
        test.expect(count(breaker, "Plant_Crop_Wheat_Item") >= 1 && breaker.getAmount() == START - 5240
            && is(0, 0, 1, CROP + "_Eternal") && "Stage1".equals(Blocks.state(world, x, y, z + 1)),
            "the breaker stores the harvest once and leaves perennial wheat regrowing");
        var reading = SignalReadings.read(world, x - 1, y, z, SignalReadings.Kind.ITEMS);
        test.expect(reading != null && reading.level() > 0 && count(reload(breaker), "Plant_Crop_Wheat_Item") > 0,
            "stored produce survives reload and is visible through the left frame");
        test.expect(at(0, SECOND).working() && at(0, SECOND).progressShare() > 0, "the cleared terrain breaker starts working");
        put(-1, 0, SECOND, "air");
        breaker.toggleCrops();
        breaker.cycleSize();
        put(1, -1, 3, DIRT);
        put(1, 0, 3, STONE);
        put(-1, -1, 3, DIRT);
        put(-1, 0, 3, STONE);
        put(-1, 1, 3, CHEST);
    }

    private void folded() {
        var second = at(0, SECOND);
        test.expect(!Assemblies.isReady(world, x, y, z + SECOND) && port(0, SECOND, DOWN) == null
            && EnergyLookup.find(world, x, y, z + SECOND, EAST) == null && second.getAmount() == START
            && second.progressShare() > 0 && !reload(second).crops(), "an incomplete breaker keeps its mode, progress and charge");
    }

    private void refit() {
        test.expect(is(0, 0, SECOND + 1, STONE), "the disconnected breaker never edits its plot");
        put(-1, 0, SECOND, FRAME);
    }

    private void finish() {
        var cutter = at(12, SECOND);
        test.expect(count(cutter, LOG) == 27 && cutter.getAmount() == 1290 && is(12, 0, SECOND + 1, BlockType.EMPTY_KEY),
            "the cutter finishes a 27-log tree after the first stroke removes its only leaf, logs "
                + count(cutter, LOG) + ", reserve " + cutter.getAmount());
        for (int row : new int[]{0, SECOND}) {
            var m = at(0, row);
            test.expect(count(m, "Rock_Stone_Cobble") == 1 && m.getAmount() == START - (row == 0 ? 2 : 1) * 5240,
                "one exposed stone yields one cobble for exactly one charge after restart at row " + row
                    + ", contents " + Containers.stacks(m.output()) + ", reserve " + m.getAmount());
            var out = port(-1, row, DOWN);
            test.expect(out.extract(20, s -> s.getItemId().equals("Rock_Stone_Cobble"), true) != null
                && out.extract(20, s -> s.getItemId().equals("Rock_Stone_Cobble"), false) != null
                && out.extract(20, s -> s.getItemId().equals("Rock_Stone_Cobble"), false) == null,
                "a simulated extraction and two real requests can take only the single cobble");
        }
        test.expect(is(-1, 0, 3, STONE) && is(-1, 1, 3, CHEST) && is(0, 0, 1, CROP + "_Eternal"),
            "terrain mode preserves a chest, its support and the young crop");
        var copy = at(0, 0).clone();
        copy.cycleSize();
        test.expect(copy.size() == 5 && reload(copy).size() == 5 && at(0, 0).size() == 3, "a larger plot saves independently");
        copy.cycleSize();
        test.expect(copy.size() == 1, "the largest plot cycles back to a single square");
    }
}
