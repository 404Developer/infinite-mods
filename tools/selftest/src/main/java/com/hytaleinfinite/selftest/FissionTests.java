package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.forge.ForgeRecipe;
import com.hytaleinfinite.circuitry.reactor.FissionCharge;
import com.hytaleinfinite.circuitry.reactor.FissionGrid;
import com.hytaleinfinite.circuitry.reactor.FissionGrid.Part;
import com.hytaleinfinite.circuitry.reactor.FissionPlants;
import com.hytaleinfinite.circuitry.reactor.FissionPort;
import com.hytaleinfinite.circuitry.reactor.FissionReactor;
import com.hytaleinfinite.circuitry.reactor.UraniteDeposits;
import com.hytaleinfinite.circuitry.ui.FissionPage;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.Arrays;
import java.util.List;
import org.bson.BsonDouble;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise a complete five-storey installation and two isolated emergency fixtures. */
final class FissionTests {
    private static final String[] PLAN = {"2A2A2", "12A21", "A2A2A", "11111", "2A2A2"};
    private static final String FUEL = "Circuitry_Uranium_Pellet";
    private final SelfTest test;
    private final World world;
    private final ScreenTests screens;
    private final int x, y, z;
    private long reserve;
    private EnergyStorage handle;
    private MachinePermissions.Registration protection;
    private final ReactorInputTests reactorInputs;

    FissionTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.screens = screens;
        this.x = x;
        this.y = y;
        this.z = z;
        reactorInputs = new ReactorInputTests(test, world, x + 15, y, z + 7);
    }

    int schedule() {
        reactorInputs.schedule();
        new ReactorIgnitionTests(test, world, x + 10, y + 40, z + 9).schedule();
        test.step(1, this::shapes);
        test.step(2, this::ore);
        test.step(3, this::fuelChain);
        test.step(5, this::construct);
        test.step(17, () -> {
            var base = Blocks.type(world, x, y, z);
            test.expect("Unfold".equals(Blocks.state(world, x, y, z)) && base != null
                    && !base.isLooping() && base.getCustomModelAnimation() != null
                    && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y+6, z)),
                "pressure plates move once at the foot of a newly sealed shell before the roof");
        });
        test.step(45, this::feed);
        test.step(64, () -> {
            for (int[] p : new int[][]{{1,6,1}, {2,6,1}, {6,1,2}, {0,1,1}, {0,6,0}}) {
                int a = x+p[0], b = y+p[1], c = z+p[2];
                var type = Blocks.type(world, a, b, c);
                test.expect(type != null && "Unfold".equals(Blocks.state(world, a, b, c))
                        && type.getCustomModelAnimation() != null && !type.isLooping(),
                    "the wave reaches the " + structure(p[0], p[1], p[2], 7, PLAN).label);
            }
        });
        test.step(70, this::producing);
        test.step(76, () -> {
            put(0, 2, 3, "air");
            test.expect(handle != null && !handle.canExtract() && handle.getCapacity() == 0 && handle.extract(1, false) == 0,
                "a retained outlet becomes inert in the same tick the shell opens");
        });
        test.step(80, this::opened);
        test.step(86, () -> put(0, 2, 3, Part.WINDOW.id));
        test.step(126, this::repaired);
        return 130;
    }

    private static Part column(char symbol) {
        return switch (symbol) {
            case '1' -> Part.SINGLE;
            case '2' -> Part.DOUBLE;
            case '4' -> Part.QUAD;
            case 'A' -> Part.SINK;
            case 'V' -> Part.VENT;
            case 'H' -> Part.PIPE;
            case 'R' -> Part.MIRROR;
            default -> Part.EMPTY;
        };
    }

    private static Part structure(int dx, int dy, int dz, int size, String[] layout) {
        if (dx < 0 || dy < 0 || dz < 0 || dx >= size || dy >= size || dz >= size) return Part.EMPTY;
        if (dy == 1 && dz == 0 && dx == 1) return Part.PANEL;
        int edge = size - 1;
        if (size == 7 && dx == edge && dy == 1 && (dz == 2 || dz == 4)) return Part.OUTLET;
        if (size == 7 && dx == 0 && dy == 1 && dz == 1) return Part.SENSOR;
        if (dx == 0 || dz == 0 || dx == edge || dz == edge || dy == 0) return Part.WALL;
        Part part = column(layout[(dz-1) % layout.length].charAt((dx-1) % layout[0].length()));
        if (dy < edge) return part;
        return part.rods > 0 ? Part.FUEL : part == Part.SINK ? Part.COOLANT : Part.WALL;
    }

    private static FissionGrid grid(int size, String... layout) {
        return FissionGrid.inspect((x, y, z) -> structure(x, y, z, size, layout), BlockPos.pack(1, 1, 0)).grid();
    }

    private void shapes() {
        long panel = BlockPos.pack(1, 1, 0);
        var largest = grid(66, "1");
        test.expect(largest != null && largest.size() == 4096 && largest.height() == 64 && grid(67, "1") == null,
            "64 by 64 columns fit between the outer walls, and an edge of 67 fails");
        for (var wrong : new Part[]{Part.EMPTY, Part.WALL, null}) {
            int height = wrong == Part.WALL ? 6 : 3;
            var result = FissionGrid.inspect((x, y, z) -> x == 2 && z == 1 && y == height
                ? wrong : structure(x, y, z, 7, PLAN), panel);
            test.expect(result.grid() == null, "reject a missing column, port or sleeping chunk · " + result.message());
        }
        var small = grid(3, "1");
        test.expect(small.step((i, n, allow) -> n == 1 && allow, true, false) == 128
            && small.peak() == 4 && small.radius() == 9, "a single rod uses one fuel unit for a pulse and four heat");
        test.expect(small.thermalState().equals("Stable") && small.heatProduction() == 4,
            "a cool single rod reports four heat per step");
        for (int i = 1; i <= 425; i++) {
            small.step((index, units, allow) -> true, true, false);
            if (i == 24 || i == 299 || i == 424) {
                String state = i == 24 ? "Heating up" : i == 299 ? "Unstable" : "Critical heat";
                test.expect(small.thermalState().equals(state), state + " starts at " + small.peak());
            }
        }
        small.step((i, n, allow) -> false, false, false);
        test.expect(small.peak() > 0 && small.thermalState().equals("Idle") && small.heatProduction() == 0
                && small.internalPulses(0) == 0 && small.columnPower(0) == 0,
            "a spent rod retains its heat without reporting another pulse or generating energy");
        var limits = new FissionReactor();
        limits.setAlarm(-1);
        test.expect(limits.alarm() == 0, "alarm cannot go below zero");
        limits.setAlarm(Integer.MAX_VALUE);
        test.expect(limits.alarm() == 3000 && FissionGrid.MAX_HEAT == 2000, "high alarm settings leave the safety limit intact");
        var roof = FissionGrid.inspect((x, y, z) -> {
            if (x == 2 && y == 3 && z == 1) return Part.PANEL;
            var part = structure(x, y, z, 4, new String[]{"1V"});
            return part == Part.PANEL ? Part.WALL : part;
        }, BlockPos.pack(2, 3, 1));
        test.expect(roof.grid() != null && roof.grid().rods() == 2, "a roof controller can sit over a vent");
        var medium = grid(5, "2R1", "4HV", "1A1");
        long energy = medium.step((i, n, allow) -> true, true, false);
        test.expect(medium.pulses(0) == 10 && medium.delta(0) == 54 && medium.delta(4) > 0
                && medium.delta(5) > 0 && medium.delta(7) > 0 && energy > 0 && medium.radius() == 14,
            "rod neighbours and reflectors add pulses, heat pipes share heat, vents and absorbers cool the stacks");
        test.expect(medium.heatProduction() == 187 && medium.internalPulses(0) == 4 && medium.receivedPulses(0) == 6
                && medium.columnPower(0) == 3840, "rod heat excludes transfers and pulses distinguish reflection and neighbours");
        medium.step((i, n, allow) -> i == 0, false, true);
        test.expect(medium.heatProduction() == 54 && medium.columnPower(0) == 0 && medium.receivedPulses(2) == 0,
            "the cooling lock reports leftover fuel heat but no electric output or unfuelled pulses");
        var design = grid(7, PLAN);
        long generated = 0;
        for (int i = 0; i < 1200; i++) generated += design.step((index, units, allow) -> true, true, false);
        test.expect(generated == 60L * 1_152_000 && design.peak() < 2_000 && design.radius() == 20,
            "the 7 × 7 × 7 plant generates 1,152,000 E/s for a minute without a meltdown, got "
                + generated / 60 + " E/s at peak " + design.peak());
        test.expect(FissionPort.fuel("Circuitry_Small_Uranium_Pellet") == 400 && FissionPort.fuel(FUEL) == 4000
                && FissionPort.fuel("Circuitry_Small_Plutonium_Pellet") == 4000
                && FissionPort.fuel("Circuitry_Plutonium_Pellet") == 40_000 && FissionPort.fuel("Rock_Stone") == 0,
            "the four pellet grades carry the right charges");
    }

    private void ore() {
        int stone = BlockType.getAssetMap().getIndexOrDefault("Rock_Stone", -1);
        var first = new BlockSection();
        var second = new BlockSection();
        for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) {
            first.set(i, stone, 0, 0);
            second.set(i, stone, 0, 0);
        }
        int total = 0;
        for (int sx = 0; sx < 32 && total == 0; sx++) {
            total = UraniteDeposits.generate(32, sx, 1, -4, first, null, null);
            UraniteDeposits.generate(32, sx, 1, -4, second, null, null);
        }
        boolean match = true;
        int richer = 0;
        int crystal = BlockType.getAssetMap().getIndexOrDefault("Circuitry_Uranite_Crystal", -1);
        for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) {
            match &= first.get(i) == second.get(i);
            if (first.get(i) == crystal) richer++;
        }
        test.expect(total >= 5 && match && richer == 1
                && UraniteDeposits.generate(32, 1, 3, -4, first, null, null) == 0,
            "natural uranium has a deterministic rich centre and leaves high rock alone");
        if ("reactor".equals(System.getProperty("infinite.test"))) naturalOre(stone, crystal);
    }

    /** Inspect the untouched lower sections of this suite's loaded world before building the test rigs. */
    private void naturalOre(int stone, int crystal) {
        var ore = BlockType.getAssetMap().getIndexOrDefault("Circuitry_Uranium_Ore", -1);
        int deposits = 0, rocks = 0, loaded = 0;
        for (int column = -12; column <= 12; column++) for (int level = 0; level < 3; level++) {
            var section = Blocks.section(world, x + column * ChunkUtil.SIZE, level * ChunkUtil.SIZE, z);
            if (section == null) continue;
            loaded++;
            for (int i = 0; i < ChunkUtil.SIZE_BLOCKS; i++) {
                int id = section.get(i);
                if (id == stone) rocks++;
                if (id == ore || id == crystal) deposits++;
            }
        }
        test.expect(deposits > 0, "untouched world generation contains " + deposits + " uranium blocks in "
            + loaded + " loaded sections with " + rocks + " stone blocks");
    }

    private FissionReactor plant() { return FissionPlants.reactor(world, x + 1, y + 1, z); }

    private void fuelChain() {
        wallRecipes();
        for (var part : new Part[]{Part.SINGLE, Part.DOUBLE, Part.QUAD}) {
            var base = BlockType.getAssetMap().getAsset(part.id);
            for (var state : new String[]{Blocks.DEFAULT_STATE, "Working"}) {
                var type = Blocks.DEFAULT_STATE.equals(state) ? base : base.getBlockForState(state);
                if (!test.expect(type != null && type.getGathering() != null && type.getGathering().getBreaking() != null,
                        "the " + state + " " + part.label + " supports harvesting")) continue;
                test.expect("Working".equals(state)
                        ? type.getCustomModelAnimation() != null && type.isLooping()
                        : type.getCustomModelAnimation() == null,
                    "only the working " + part.label + " has a looping fuel pulse · " + state);
                var breaking = type.getGathering().getBreaking();
                var drops = BlockHarvestUtils.getDrops(type, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
                test.expect(drops.equals(List.of(new ItemStack(part.id))), "breaking the " + state + " "
                    + part.label + " returns one ordinary rod " + drops);
            }
        }
        var raw = new ItemStack("Circuitry_Raw_Uranium");
        for (String stone : List.of("Circuitry_Uranium_Ore", "Circuitry_Uranite_Crystal")) {
            var type = BlockType.getAssetMap().getAsset(stone);
            var breaking = type.getGathering().getBreaking();
            var drops = BlockHarvestUtils.getDrops(type, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
            test.expect(drops.equals(List.of(raw)), "mining " + stone + " gives raw uranium");
        }
        var grinder = MachineRecipes.find("Circuitry_Grinder", raw);
        test.expect(grinder != null && MachineRecipes.possible(grinder).equals(List.of(
            new ItemStack("Circuitry_Dust_Uranium", 2), new ItemStack("Circuitry_Dust_Small_Plutonium"))),
            "the grinder separates two uranium dust and a plutonium fragment from raw ore");
        var trace = MachineRecipes.find("Circuitry_Centrifuge", new ItemStack("Ingredient_Crystal_Red"));
        test.expect(trace != null && MachineRecipes.possible(trace).equals(List.of(new ItemStack("Circuitry_Dust_Small_Uranium"))),
            "a red crystal offers a separate starting point for established worlds");
        for (String input : List.of(raw.getItemId(), "Circuitry_Dust_Uranium")) {
            test.expect(ForgeRecipe.ALL.stream().anyMatch(r -> r.product().equals("Circuitry_Uranium_Gem")
                && r.ingredient(0).equals("Circuitry_Dust_Copper") && r.ingredient(1).equals(input)
                && r.ingredient(2).equals(input) && r.water() == 250 && r.energy() == 102_400),
                "a forge charge can make a uranium gem with " + input);
        }
        for (String material : List.of("Uranium", "Plutonium")) {
            String dust = "Circuitry_Dust_" + material;
            String pellet = "Circuitry_" + material + "_Pellet";
            String small = "Circuitry_Small_" + material + "_Pellet";
            test.expect(bench(new ItemStack("Circuitry_Dust_Small_" + material, 9), new ItemStack(dust))
                    && bench(new ItemStack(pellet), new ItemStack(small, 9))
                    && bench(new ItemStack(small, 9), new ItemStack(pellet)),
                "the workbench combines " + material + " dust and splits and combines pellets");
            var charge = new ItemStack(material.equals("Uranium") ? "Circuitry_Uranium_Gem" : dust, 2);
            int yield = 2;
            for (String grade : List.of("Steel", "Carbide", "Cerametal")) {
                var parts = List.of(charge, new ItemStack("Circuitry_Plastic"), new ItemStack("Circuitry_Ingot_" + grade));
                var product = new ItemStack(pellet, yield++);
                test.expect(MachineRecipes.of("Circuitry_Assembler").stream().anyMatch(r ->
                        MachineRecipes.take(MachineRecipes.ingredients(r), parts) != null
                        && MachineRecipes.possible(r).equals(List.of(product))) && FissionPort.fuel(pellet) > 0,
                    grade + " and " + material + " assemble into " + product.getQuantity() + " usable pellets");
            }
        }
    }

    private void wallRecipes() {
        var benchInputs = List.of(new ItemStack("Circuitry_Ingot_Steel", 3), new ItemStack("Ingredient_Bar_Copper", 2),
            new ItemStack("Rock_Stone", 4));
        test.expect(MachineRecipes.crafted("Workbench").stream().anyMatch(r -> r.getPrimaryOutput() != null
                && new ItemStack(Part.WALL.id, 8).equals(r.getPrimaryOutput().toItemStack())
                && Arrays.equals(MachineRecipes.take(MachineRecipes.ingredients(r), benchInputs), new int[]{3, 2, 4})),
            "eight reactor walls remain available directly from the workbench");
        for (String finish : List.of("Enamel", "Graphite", "Hazard", "Jade", "Marine", "Violet")) {
            var feed = List.of(new ItemStack("Circuitry_Dust_Copper", 20), new ItemStack("Circuitry_Ingot_Steel", 20),
                new ItemStack("Circuitry_" + finish + "_Casing", 20));
            var orders = MachineRecipes.of("Circuitry_Assembler").stream()
                .filter(r -> MachineRecipes.take(MachineRecipes.ingredients(r), feed) != null).toList();
            test.expect(orders.size() == 1 && orders.getFirst().getTimeSeconds() == 3.2f
                    && Arrays.equals(MachineRecipes.take(MachineRecipes.ingredients(orders.getFirst()), feed), new int[]{1, 1, 2})
                    && MachineRecipes.possible(orders.getFirst()).equals(List.of(new ItemStack(Part.WALL.id, 3))),
                finish + " casing, steel and copper dust uniquely assemble three reactor walls even with full inputs");
        }
    }

    private static boolean bench(ItemStack input, ItemStack output) {
        return MachineRecipes.crafted("Workbench").stream().anyMatch(r -> r.getPrimaryOutput() != null
            && output.equals(r.getPrimaryOutput().toItemStack())
            && MachineRecipes.take(MachineRecipes.ingredients(r), List.of(input)) != null);
    }
    private void put(int dx, int dy, int dz, String id) { test.place(x + dx, y + dy, z + dz, id, UP); }

    static boolean rod(World world, int x, int y, int z, Part part, boolean burning) {
        var block = Blocks.type(world, x, y, z);
        if (block == null || Blocks.withoutState(block) != BlockType.getAssetMap().getAsset(part.id)) return false;
        var light = block.getLight();
        return light != null && light.green == (burning ? 15 : 3)
            && (burning ? "Working" : Blocks.DEFAULT_STATE).equals(Blocks.state(world, x, y, z));
    }

    private boolean stackLights(boolean burning) {
        for (int i = 0; i < 25; i++) {
            var part = column(PLAN[i / 5].charAt(i % 5));
            if (part.rods == 0) continue;
            for (int layer = 1; layer <= 5; layer++) {
                if (!rod(world, x + 1 + i % 5, y + layer, z + 1 + i / 5, part, burning)) return false;
            }
        }
        return true;
    }

    private void construct() {
        for (int dx = 0; dx < 7; dx++) {
            for (int dy = 0; dy < 7; dy++) {
                for (int dz = 0; dz < 7; dz++) put(dx, dy, dz, structure(dx, dy, dz, 7, PLAN).id);
            }
        }
        // Same facing on every wall reproduces the old edge-on, opaque window. A closed roof
        // can also have an inspection pane above its rim, leaving all feeding columns intact.
        for (var face : Direction.ALL) {
            int dx = face == UP ? 0 : 3 + 3 * face.dx;
            int dy = face.dy == 0 ? 2 : 3 + 3 * face.dy;
            int dz = 3 + 3 * face.dz;
            put(dx, dy, dz, Part.WINDOW.id);
            var glass = Blocks.type(world, x + dx, y + dy, z + dz);
            var boxes = Blocks.boxes(world, x + dx, y + dy, z + dz);
            test.expect(glass != null && Part.WINDOW.id.equals(glass.getId()) && glass.getOpacity() == Opacity.Transparent
                    && !glass.toPacket().requiresAlphaBlending && boxes.length == 1
                    && glass.getInteractionHitboxTypeIndex() == glass.getHitboxTypeIndex()
                    && boxes[0].containsPosition(.5, .5, .5) && boxes[0].containsPosition(.99, .99, .99),
                "glazed " + face + " seals the shell independently of the client's alpha mode");
        }
        put(10, 0, 0, FissionCharge.LARGE);
        if ("reactor".equals(System.getProperty("infinite.test"))) new StepRateTests(test, world, x + 13, y, z).build();
    }

    private void feed() {
        var plant = plant();
        var panel = Blocks.type(world, x+1, y+1, z);
        test.expect(panel != null && "Sealed".equals(Blocks.state(world, x+1, y+1, z))
                && panel.getCustomModelAnimation() != null && !panel.isLooping(),
            "a sealed unpowered controller seats its catches once");
        test.expect(stackLights(false), "idle single and double rods glow softly across all five layers");
        if (!test.expect(plant != null && plant.grid() != null && plant.grid().rods() == 17 && plant.outlets() == 2,
                "controller discovers the real assembly " + (plant == null ? "missing" : plant.status()))) return;
        boolean loaded = true;
        for (int i = 0; i < 25; i++) {
            boolean fuel = plant.grid().part(i).rods > 0;
            // Each ice block has a quarter of the fuel reserve. Keep the operator's running panel
            // below the failure threshold so its extended range control is intentionally available.
            int count = fuel ? 2 : 8;
            var item = new ItemStack(fuel ? FUEL : "Rock_Ice", count);
            var port = ItemLookup.find(world, x + 1 + i % 5, y + 6, z + 1 + i / 5, UP);
            loaded &= port != null && port.insert(new ItemStack(fuel ? "Rock_Ice" : FUEL), true) == 0
                && port.insert(item, true) == count && port.insert(item, false) == count;
        }
        test.expect(loaded, "25 real roof ports accept only their assigned feed through the item network");
        var viewer = InstrumentSnapshot.viewer();
        screens.checkFeed("a reactor monitor", FissionPage.open(viewer, world, new Vector3i(x, y+1, z+1)), false);
        screens.checkFeed("a roof inlet", FissionPage.open(viewer, world, new Vector3i(x+1, y+6, z+1)), false);
        screens.checkFeed("a charge switch", FissionPage.open(viewer, world, new Vector3i(x+10, y, z)), false);
        plant.setSafety(true);
        plant.setEnabled(true);
    }

    private void producing() {
        var plant = plant();
        if (plant == null || plant.grid() == null) return;
        test.expect(stackLights(true), "every paid rod in all 17 columns emits the working light");
        var panel = Blocks.type(world, x+1, y+1, z);
        test.expect(panel != null && "Working".equals(Blocks.state(world, x+1, y+1, z))
                && panel.getCustomModelAnimation() != null && panel.isLooping(),
            "the operating controller circulates its charge indicators");
        test.expect(plant.production() == 57_600 && plant.grid().active() == 17 && plant.stored() > 50_000,
            "the loaded machine produces exactly 57,600 E per step");
        screens.checkFeed("an operating fission controller", FissionPage.open(InstrumentSnapshot.viewer(),
            world, new Vector3i(x+1, y+1, z)), true);
        var screen = InstrumentSnapshot.read(FissionPage.open(InstrumentSnapshot.viewer(), world,
            new Vector3i(x+1, y+1, z)));
        var labels = screen.labels();
        test.expect(screen.controls().contains("#Run") && screen.controls().contains("#Safety")
                && !screen.controls().contains("#Replay") && !labels.containsKey("#ReplayText"),
            "the controller offers operating controls only");
        test.expect("+276 heat/step".equals(labels.get("#HeatMade"))
                && "Pulses 4 own + 1 received".equals(labels.get("#Pulse"))
                && "3,200 E/step · 5 high".equals(labels.get("#ColumnPower"))
                && labels.getOrDefault("#Reserve", "").endsWith(" / 4,000"),
            "the live controller shows heat generated, selected rod pulses, stack power and pellet capacity");
        var outlet = EnergyLookup.find(world, x + 6, y + 1, z + 2, EAST);
        handle = outlet;
        var second = EnergyLookup.find(world, x + 6, y + 1, z + 4, EAST);
        long before = plant.stored();
        test.expect(outlet != null && second != null && EnergyLookup.find(world, x+6, y+1, z+2, WEST) == null
                && outlet.extract(100_000, true) == 25_000 && outlet.extract(100_000, false) == 25_000
                && outlet.extract(1, true) == 0 && second.extract(25_000, false) == 25_000 && plant.stored() == before - 50_000,
            "outward faces share stored energy but each outlet supplies 25,000 E per tick");
        var port = plant.feed(0);
        var saved = FissionPort.CODEC.decode(FissionPort.CODEC.encode(port, new ExtraInfo()), new ExtraInfo());
        var copy = FissionReactor.CODEC.decode(FissionReactor.CODEC.encode(plant, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.remaining() == port.remaining() && saved.capacity() == 4000 && saved.remaining() < 4000
            && saved.input().getItemStack((short) 0).getQuantity() == 1 && copy.stored() == plant.stored() && copy.safety(),
            "fuel reserve, waiting pellet, safety and energy survive a save");
        var data = FissionReactor.CODEC.encode(plant, new ExtraInfo()).asDocument();
        data.put("Phase", new BsonDouble(.625));
        var partial = FissionReactor.CODEC.decode(data, new ExtraInfo());
        var restored = FissionReactor.CODEC.encode(partial.clone(), new ExtraInfo()).asDocument();
        test.expect(new BsonDouble(.625).equals(restored.get("Phase")),
            "an incomplete fission step keeps the same normalized phase through save and clone");
        data.remove("Phase");
        var legacy = FissionReactor.CODEC.decode(data, new ExtraInfo());
        var migrated = FissionReactor.CODEC.encode(legacy, new ExtraInfo()).asDocument();
        test.expect(new BsonDouble(0).equals(migrated.get("Phase")) && legacy.stored() == plant.stored(),
            "a plant saved before phase tracking retains its power without retroactive pulses");
        var mode = FissionPlants.port(world, BlockPos.pack(x, y+1, z+1));
        mode.advanceMeter();
        var signal = SignalOutputs.source(Blocks.type(world, x, y+1, z+1)).sample(world, x, y+1, z+1);
        test.expect(signal.level() == 15 && signal.face() == WEST, "a monitor reports burning columns to the outside");
    }

    private void opened() {
        var plant = plant();
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z))
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x+3, y+2, z))
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x+1, y+6, z+1))
                && !plant.assembling(), "an opening stops assembly and releases the wall, pane and port");
        test.expect(stackLights(false), "an opening restores every rod to idle light");
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x+1, y+1, z))
                && Blocks.type(world, x+1, y+1, z).getCustomModelAnimation() == null,
            "removing a window opens the catches and stops the controller animation");
        test.expect(plant.grid() == null && handle != null && handle.extract(1, false) == 0,
            "an opening stops the plant and invalidates an existing outlet");
        reserve = plant.stored();
    }

    private void repaired() {
        var plant = plant();
        if (plant == null || plant.grid() == null) {
            test.expect(false, "the repaired shell returns to service");
            return;
        }
        test.expect(plant.stored() > reserve && plant.feed(0).remaining() < 4_000,
            "the repaired shell returns to service without replacing its pellets");
        test.expect(plant.assembling() && "Unfold".equals(Blocks.state(world, x, y, z)),
            "closing a real breach starts the pressure wave");
        test.expect(stackLights(true), "repair relights prepaid columns without a new pellet");
        plant.setEnabled(false);
    }

    private void largeShell(int a, int b, int c) {
        test.step(10, () -> {
            for (int dx = 0; dx < 3; dx++) for (int dy = 0; dy < 67; dy++) for (int dz = 0; dz < 3; dz++) {
                Part part = dy == 0 || dx != 1 || dz != 1 ? Part.WALL : dy == 66 ? Part.FUEL : Part.SINGLE;
                if (dx == 1 && dz == 0 && dy == 1) part = Part.PANEL;
                test.place(a + dx, b + dy, c + dz, part.id, UP);
            }
        });
        test.step(49, () -> {
            var plant = FissionPlants.reactor(world, a + 1, b + 1, c);
            test.expect(plant != null && plant.grid() == null && plant.status().contains("66"),
                "a real 67-block column crossing section borders fails inspection");
            for (int dx = 0; dx < 3; dx++) for (int dz = 0; dz < 3; dz++)
                test.place(a + dx, b + 66, c + dz, "air", UP);
            test.place(a + 1, b + 65, c + 1, Part.FUEL.id, UP);
        });
        test.step(96, () -> {
            var plant = FissionPlants.reactor(world, a + 1, b + 1, c);
            if (!test.expect(plant != null && plant.grid() != null && plant.grid().height() == 64,
                    "shortening the shell to 66 blocks binds a rod across three sections")) return;
            plant.feed(0).input().addItemStack(new ItemStack(FUEL));
            plant.setSafety(true);
            plant.setEnabled(true);
        });
        test.step(112, () -> {
            var plant = FissionPlants.reactor(world, a + 1, b + 1, c);
            test.expect(rod(world, a + 1, b + 1, c + 1, Part.SINGLE, true)
                    && rod(world, a + 1, b + 64, c + 1, Part.SINGLE, true),
                "a tall rod lights the top and bottom of its stack across section borders");
            test.expect(plant != null && plant.grid() != null && plant.grid().radius() == 20 && plant.production() == 8192,
                "a 64-high rod produces 8,192 E per step with the largest failure category");
            test.place(a + 1, b + 32, c + 1, Part.DOUBLE.id, UP);
        });
        test.step(119, () -> {
            var plant = FissionPlants.reactor(world, a + 1, b + 1, c);
            test.expect(plant != null && plant.grid() == null && plant.production() == 0,
                "a mismatched middle layer halts a real 66-block shell");
            test.expect(rod(world, a + 1, b + 1, c + 1, Part.SINGLE, false)
                    && rod(world, a + 1, b + 32, c + 1, Part.DOUBLE, false)
                    && rod(world, a + 1, b + 64, c + 1, Part.SINGLE, false),
                "the invalid stack dims without replacing its changed middle block");
            if (plant == null) return;
            test.place(a + 1, b + 32, c + 1, Part.SINGLE.id, UP);
            test.when(() -> plant.grid() != null && plant.grid().active() == 1
                    && FissionReactor.CODEC.encode(plant, new ExtraInfo()).asDocument().getDouble("Phase").getValue()
                    + 20.0 / world.getTps() >= 1 - 1e-9, 100, () -> resize(a, b, c, plant));
        });
    }

    /** A shorter hot stack at the same floor must still retire the taller one's lights. */
    private void resize(int a, int b, int c, FissionReactor plant) {
        test.expect(rod(world, a + 1, b + 64, c + 1, Part.SINGLE, true),
            "the repaired tall plant relights before a resize");
        test.place(a, b + 6, c, "air", UP);
        test.place(a + 1, b + 5, c + 1, Part.FUEL.id, UP);
        var port = FissionPlants.port(world, BlockPos.pack(a + 1, b + 5, c + 1));
        if (!test.expect(port != null && port.port(UP).insert(new ItemStack(FUEL), false) == 1,
                "a replacement roof port accepts one pellet before the next step")) return;
        test.later(5, () -> {
            test.expect(plant.grid() != null && plant.grid().height() == 4 && plant.production() == 512
                    && rod(world, a + 1, b + 4, c + 1, Part.SINGLE, true),
                "the new four-layer column runs on its own port");
            test.expect(rod(world, a + 1, b + 6, c + 1, Part.SINGLE, false)
                    && rod(world, a + 1, b + 64, c + 1, Part.SINGLE, false),
                "the old rods above the replacement roof return to idle light");
        });
    }

    void emergency(int px, int py, int pz) {
        // The dedicated world also has room for the full legacy socket and machine-head fixtures.
        new ReactorPortTests(test, world, x, y - 16, z).schedule();
        new ReactorAssemblyTests(test, world, x, y - 46, z).schedule();
        new ReactorWaveTests(test, world, px, py + 64, pz).schedule();
        largeShell(x + 20, 100, z + 20);
        test.step(10, () -> {
            for (int i : new int[]{0, 6}) {
                for (int dx = 0; dx < 3; dx++) for (int dy = 0; dy < 3; dy++) for (int dz = 0; dz < 3; dz++) {
                    test.place(px + dx + i, py + dy + (i == 0 ? 32 : 0), pz + dz, structure(dx, dy, dz, 3, new String[]{"4"}).id, UP);
                }
            }
            protection = MachinePermissions.register(c -> c.world() == world && c.x() == px + 16 && c.y() == py + 32
                && c.z() == pz ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            test.place(px + 16, py + 32, pz, FissionCharge.SMALL, UP);
            test.place(px + 17, py + 32, pz, "Signals_Constant", UP);
            for (int dx = 0; dx < 3; dx++) for (int dy = 0; dy < 5; dy++) for (int dz = 0; dz < 3; dz++) {
                var part = structure(dx, dy == 0 ? 0 : dy == 4 ? 2 : 1, dz, 3, new String[]{"4"});
                if (dy != 1 && part == Part.PANEL) part = Part.WALL;
                test.place(px + 10 + dx, py + 32 + dy, pz + dz, part.id, UP);
            }
        });
        test.step(48, () -> {
            for (int i : new int[]{0, 6}) {
                var plant = FissionPlants.reactor(world, px+1+i, py+1 + (i == 0 ? 32 : 0), pz);
                if (!test.expect(plant != null && plant.grid() != null, "isolated hot plant online")) continue;
                plant.setSafety(i == 0);
                if (i == 0) plant.setAlarm(3000);
                plant.feed(0).input().addItemStack(new ItemStack("Circuitry_Plutonium_Pellet"));
                plant.setEnabled(true);
            }
            var protectedCharge = FissionPlants.charge(world, px+16, py + 32, pz);
            test.expect(protectedCharge != null && protectedCharge.fuse() > 0, "the constant signal starts a second fuse");
            var tall = FissionPlants.reactor(world, px + 11, py + 33, pz);
            if (!test.expect(tall != null && tall.grid() != null, "the tall plant comes online")) return;
            tall.setAlarm(1);
            tall.feed(0).input().addItemStack(new ItemStack("Circuitry_Small_Uranium_Pellet", 3));
            tall.setEnabled(true);
        });
        test.step(48 + 3 * world.getTps(), () -> {
            var tall = FissionPlants.reactor(world, px + 11, py + 33, pz);
            test.expect(rod(world, px + 11, py + 33, pz + 1, Part.QUAD, true),
                "a paid quad stack glows while burning");
            var panel = Blocks.type(world, px + 11, py + 33, pz);
            test.expect(panel != null && "Warning".equals(Blocks.state(world, px + 11, py + 33, pz))
                    && panel.isLooping() && panel.getCustomModelAnimation() != null
                    && panel.getCustomModelAnimation().endsWith("_Warning.blockyanim"),
                "an overheated controller switches to the warning dial");
            test.expect(tall != null && tall.grid() != null && tall.feed(0).remaining() % 12 == 800 % 12,
                "a three-storey quad rod retains unspent units from the first pellet");
        });
        test.step(55 + 5 * world.getTps(), () -> {
            protection.close();
            var protectedCharge = FissionPlants.charge(world, px+16, py + 32, pz);
            test.expect(protectedCharge != null && protectedCharge.fuse() == 0
                    && Blocks.DEFAULT_STATE.equals(Blocks.state(world, px + 16, py + 32, pz)),
                "a denied blast disarms and waits for the constant signal to drop");
            test.expect(rod(world, px + 11, py + 33, pz + 1, Part.QUAD, false),
                "the last spent pellet dims the quad stack");
            test.expect("Sealed".equals(Blocks.state(world, px + 11, py + 33, pz)),
                "stopped fuel leaves a closed controller with no running indicator");
            var tall = FissionPlants.reactor(world, px + 11, py + 33, pz);
            if (tall != null && tall.feed(0) != null) tall.feed(0).input().addItemStack(new ItemStack(FUEL));
        });
        test.step(55 + 6 * world.getTps(), () -> {
            test.expect(rod(world, px + 11, py + 35, pz + 1, Part.QUAD, true), "fuel resumes lighting the stack");
            test.place(px + 11, py + 33, pz, "air", UP);
        });
        test.step(64 + 6 * world.getTps(), () -> test.expect(rod(world, px + 11, py + 35, pz + 1, Part.QUAD, false),
            "removing a live controller releases its rod lights"));
        test.step(48 + 34 * world.getTps(), () -> {
            var safe = FissionPlants.reactor(world, px+1, py+33, pz);
            test.expect(safe != null && safe.trip() > 2200 && safe.trip() <= 2400 && safe.production() == 0 && safe.alarm() == 3000,
                "a high warning setting still trips after 30 s over the heat limit and locks for 120 s");
            var cooling = Blocks.type(world, px+1, py+33, pz);
            test.expect(safe != null && !safe.assembling() && cooling != null && cooling.isLooping()
                    && "Cooling".equals(Blocks.state(world, px+1, py+33, pz))
                    && cooling.getCustomModelAnimation().endsWith("_Cooling.blockyanim"),
                "the cooldown dial stays visible through the safety lock");
            test.expect(FissionPlants.reactor(world, px+7, py+1, pz) == null, "the exposed reactor melts down after 30 s");
        });
    }

    void controls(PretendPlayer player, Runnable done) {
        new StepRateTests(test, world, x + 13, y, z).start(plant(), () -> panel(player, done));
    }

    private void panel(PretendPlayer player, Runnable done) {
        var ignition = new ReactorIgnitionTests(test, world, x + 10, y + 40, z + 9);
        var visit = new Visit(player, done);
        var controls = new ReactorControlTests(test, world, x + 10, y, z, player, visit, ignition);
        reactorInputs.shoot(player);
        if (!test.expect(visit.open(world, FissionPage.ID, new Vector3i(x+1, y+1, z)), "open controller controls")) {
            visit.finish();
            return;
        }
        test.later(3, () -> player.click("Lower"));
        test.later(6, () -> player.click("Cell1"));
        test.later(9, () -> player.click("Run"));
        test.later(13, () -> {
            test.expect(plant().enabled() && plant().alarm() == 1500 && player.text("CellName").startsWith("Absorber"),
                "a player changes the alarm, inspects an absorber and starts fresh fuel");
            plant().setAlarm(2925);
            player.click("AlarmStep");
        });
        test.later(17, () -> player.click("Raise"));
        test.later(21, () -> {
            test.expect(plant().alarm() == 2975 && player.text("AlarmStepText").endsWith("±50"),
                "the warning control switches to 50-unit adjustments above the physical heat limit");
            player.click("AlarmStep");
        });
        test.later(25, () -> player.click("Raise"));
        test.later(29, () -> {
            var saved = FissionReactor.CODEC.decode(FissionReactor.CODEC.encode(plant(), new ExtraInfo()), new ExtraInfo());
            test.expect(plant().alarm() == 3000 && saved.alarm() == 3000 && player.text("AlarmStepText").endsWith("±25"),
                "a 25-unit adjustment reaches 3,000 and the chosen warning survives a save");
            player.click("Lower");
        });
        test.later(33, () -> {
            test.expect(plant().alarm() == 2975, "the fine adjustment also applies when lowering the alarm");
            plant().setAlarm(1500);
            controls.panel(plant(), () -> {
                if (!test.expect(visit.open(world, FissionPage.ID, new Vector3i(x+1, y+6, z+1)), "open a fuel port")) {
                    visit.finish();
                    return;
                }
                visit.give(0, new ItemStack(FUEL, 3));
                test.later(4, () -> player.click("Storage", 0, false));
                test.later(9, () -> {
                    test.expect(visit.count(FUEL) == 0 && !plant().feed(0).input().isEmpty(),
                        "the player loads pellets through the real roof menu");
                    player.click(BlockScreen.CLOSE);
                    test.later(4, controls::device);
                });
            });
        });
    }
}
