package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockBreakingDropType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyInteraction;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Machines that are built from parts: the powered furnace, and the large generator. */
final class AssemblyTests {
    private static final String FURNACE = "Circuitry_Powered_Furnace";
    private static final String GENERATOR = "Circuitry_Large_Generator";
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String COIL = "Circuitry_Heating_Coil";
    private static final String PISTON = "Circuitry_Piston";
    private static final String CHIMNEY = "Circuitry_Chimney";
    private static final String CABLE = "Circuitry_Cable";
    private static final String BATTERY = "Circuitry_Battery";
    private static final String BRICK = "Rock_Stone_Brick";
    private static final String CHARCOAL = "Ingredient_Charcoal";
    private static final String ORE = "Ore_Copper";

    /** How long each takes to unfold, in ticks; and a few more. */
    private static final int FURNACE_UNFOLDS = 36;
    private static final int GENERATOR_UNFOLDS = 90;
    private static final int GRACE = 4;

    // Where each rig is: its furnaces along X, then generators along Z.
    private static final int PLAIN = 0;
    private static final int BLOCKED = 3;
    private static final int OLD = 6;
    private static final int[] ROWS = {6, 12, 18, 24};
    /** How far along X each generator is, and how far down the two are that want the same block. */
    private static final int GX = 3;
    private static final int DOWN = -5;
    /** How far up the furnace is that's left standing for the next run of these tests. */
    private static final int KEPT_Y = 6;

    /** Which way the front of the generator in each row faces. */
    private static final Vector3i[] FRONT = {new Vector3i(0, 0, 1), new Vector3i(1, 0, 0), new Vector3i(0, 0, -1), new Vector3i(-1, 0, 0)};

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int oy;
    private final int oz;
    private long made;
    private double fuel;

    AssemblyTests(SelfTest test, World world, int ox, int oy, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(4, this::checkKept);
        test.step(from, this::placeBases);
        test.step(from + 2, this::checkUnbuilt);
        test.step(from + 2, this::putPartsIn);
        test.step(from + 5, this::checkUnfolding);
        test.step(from + 5, this::unblock);
        int built = from + 5 + FURNACE_UNFOLDS + GRACE;
        test.step(built, this::checkFurnaces);
        test.step(built + 2, () -> breakBlock(PLAIN, 1, 0));
        test.step(built + 5, this::checkFolded);
        test.step(built + 6, () -> place(PLAIN, 1, 0, COIL));
        test.step(built + 8, this::checkUnfoldsAgain);
        test.step(built + 6 + FURNACE_UNFOLDS + GRACE, this::checkGoesOn);

        int ready = from + 5 + GENERATOR_UNFOLDS + GRACE;
        test.step(ready, this::checkGenerators);
        test.step(ready + 4, this::checkJoined);
        test.step(ready + 34, this::checkMaking);
        test.step(ready + 36, this::breakGenerators);
        test.step(ready + 39, this::checkGeneratorsBroken);
        return ready + 40;
    }

    // --- building -----------------------------------------------------------------------------

    private void clear() {
        for (int x = ox - 2; x <= ox + 8; x++) {
            for (int y = oy + DOWN - 1; y < oy + KEPT_Y - 1; y++) {
                for (int z = oz - 1; z <= oz + 26; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                }
            }
        }
    }

    /** A machine that was built when the world was last saved still is. */
    private void checkKept() {
        int x = ox + PLAIN;
        int y = oy + KEPT_Y;
        if (is(PLAIN, KEPT_Y, 0, FURNACE)) {
            PoweredMachine furnace = PoweredMachines.at(world, x, y, oz);
            test.expect(Assemblies.isReady(world, x, y, oz) && Blocks.base(world, x, y + 1, oz) == BlockPos.pack(x, y, oz)
                    && Blocks.state(world, x, y + 1, oz).equals("BuiltPowered_Furnace_454R0"),
                "a furnace that was built when the world was last saved still is (" + Blocks.state(world, x, y, oz) + ")");
            test.expect(furnace != null && furnace.getAmount() == 77, "and has what it held (" + (furnace == null ? "nothing" : furnace.getAmount()) + ")");
        } else {
            test.log("there's no furnace yet from the last run");
        }
        Blocks.place(world, x, y, oz, "air", Direction.UP);
        Blocks.place(world, x, y + 1, oz, "air", Direction.UP);
    }

    private void placeBases() {
        place(PLAIN, 0, 0, FURNACE);
        place(BLOCKED, 0, 0, FURNACE);
        place(BLOCKED, 1, 0, BRICK);
        place(PLAIN, KEPT_Y, 0, FURNACE);
        place(PLAIN, KEPT_Y + 1, 0, COIL);

        // As furnaces were before they were built from parts: whole, two blocks high.
        place(OLD, 0, 0, FURNACE);
        BlockType old = Blocks.type(world, ox + OLD, oy, oz);
        BlockOperations.setBlock(world.getChunkStore(), Blocks.sectionRef(world, ox + OLD, oy + 1, oz), ox + OLD, oy + 1, oz,
            BlockType.getAssetMap().getIndex(FURNACE), old, RotationTuple.NONE_INDEX, FillerBlockUtil.pack(0, 1, 0), 0);
        test.expect(Blocks.origin(world, ox + OLD, oy + 1, oz) == BlockPos.pack(ox + OLD, oy, oz), "a furnace of the old kind is there, two blocks high");

        // Generators facing each way; and two that want the same blocks.
        for (int k = 0; k < ROWS.length; k++) {
            base(GX, 0, ROWS[k], k);
        }
        base(GX - 1, DOWN, ROWS[0], 0);
        base(GX + 1, DOWN, ROWS[0], 0);
        test.log("placed the bases of machines");
    }

    /** Puts a large generator's base down, its front facing as {@link #FRONT} says. */
    private void base(int x, int y, int z, int facing) {
        BlockType type = BlockType.getAssetMap().getAsset(GENERATOR);
        RotationTuple rotation = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Blocks.rotate(r, 0, 1, 0).equals(0, 1, 0) && Blocks.rotate(r, 0, 0, 1).equals(FRONT[facing]))
            .findFirst()
            .orElseThrow();
        BlockOperations.setBlock(world.getChunkStore(), Blocks.sectionRef(world, ox + x, oy + y, oz + z), ox + x, oy + y, oz + z,
            BlockType.getAssetMap().getIndex(GENERATOR), type, rotation.index(), FillerBlockUtil.NO_FILLER, 0);
    }

    private List<Assemblies.Missing> missing(int x, int y, int z) {
        return Assemblies.of(world).missing(ox + x, oy + y, oz + z);
    }

    private void checkUnbuilt() {
        for (String name : List.of("Powered_Furnace", "Large_Generator", "Grinder", "Assembler",
                "Foundry", "Centrifuge", "Solar_Panel")) {
            Item item = Item.getAssetMap().getAsset("Circuitry_" + name);
            String held = "Items/Infinite/Circuitry/" + name + "_Held";
            test.expect(item != null && (held + ".blockymodel").equals(item.getModel())
                && (held + ".png").equals(item.getTexture()) && item.getScale() > 0 && item.getScale() < 1,
                name + " loads a separate miniature and texture for the player's hand");
        }
        Set<String> noOutline = new HashSet<>();
        for (String part : List.of(FRAME, COIL, PISTON, CHIMNEY, "Circuitry_Solar_Cell")) {
            AssemblyPart found = AssemblyPart.of(BlockType.getAssetMap().getAsset(part));
            if (found == null || ParticleSystem.getAssetMap().getAsset(found.outline()) == null) {
                noOutline.add(part);
            }
        }
        test.expect(noOutline.isEmpty(), "every part has an outline that shows where it goes " + noOutline);
        test.expect(ParticleSystem.getAssetMap().getAsset("Infinite_Outline_In_The_Way") != null, "so does whatever's in the way of one");
        for (String machine : List.of(FURNACE, GENERATOR, "Circuitry_Solar_Panel")) {
            Assembly assembly = Assembly.of(BlockType.getAssetMap().getAsset(machine));
            test.expect(assembly != null && SoundEvent.getAssetMap().getAsset(assembly.sound()) != null, machine + " makes a sound as it unfolds");
            test.expect(assembly != null && (assembly.particles().isEmpty() || ParticleSystem.getAssetMap().getAsset(assembly.particles()) != null), "and what's seen then is there");
            test.expect(dropsItself(machine, Blocks.DEFAULT_STATE) && dropsItself(machine, Assembly.UNFOLD) && dropsItself(machine, Assembly.BUILT), "and drops itself alone, built or not");
        }
        for (String cue : List.of("SFX_Circuitry_Unfold_Solar", "SFX_Circuitry_Solar_Open", "SFX_Circuitry_Solar_Close")) {
            test.expect(SoundEvent.getAssetMap().getAsset(cue) != null, "solar motion has a sound " + cue);
        }
        test.expect(dropsItself("Circuitry_Solar_Cell", Assembly.BUILT), "a built solar cell drops as a loose cell");
        test.expect(dropsItself(COIL, Blocks.DEFAULT_STATE) && dropsItself(COIL, Assembly.BUILT) && dropsItself(FRAME, Assembly.BUILT), "as a part does");

        List<Assemblies.Missing> missing = missing(PLAIN, 0, 0);
        test.expect(missing.equals(List.of(new Assemblies.Missing(BlockPos.pack(ox + PLAIN, oy + 1, oz), COIL, true))), "a furnace needs a heating coil on top " + missing);
        test.expect(!Assemblies.isReady(world, ox + PLAIN, oy, oz) && PoweredMachines.at(world, ox + PLAIN, oy, oz) != null, "until then it isn't ready");
        test.expect(EnergyLookup.find(world, ox + PLAIN, oy, oz, Direction.WEST) == null && ItemLookup.find(world, ox + PLAIN, oy, oz, Direction.WEST) == null,
            "and takes no energy, nor items");
        List<String> lines = Inspector.inspect(world, ox + PLAIN, oy, oz);
        test.expect(lines.contains("Still needs: 1x Heating Coil"), "the probe says what it needs " + lines);
        missing = missing(BLOCKED, 0, 0);
        test.expect(missing.size() == 1 && !missing.getFirst().clear(), "with a brick on top, that's in the way " + missing);

        for (int k = 0; k < ROWS.length; k++) {
            checkBlueprint(k);
        }
        lines = Inspector.inspect(world, ox + GX, oy, oz + ROWS[0]);
        test.expect(lines.contains("Still needs: 10x Machine Frame, 1x Chimney, 6x Piston") || lines.contains("Still needs: 10x Machine Frame, 6x Piston, 1x Chimney"),
            "the probe says what a generator needs " + lines);
    }

    /** A large generator's parts go behind it, wherever it faces: three blocks wide, three deep, and two high. */
    private void checkBlueprint(int k) {
        List<Assemblies.Missing> missing = missing(GX, 0, ROWS[k]);
        Set<String> spots = new HashSet<>();
        int[] lo = {9, 9, 9};
        int[] hi = {-9, -9, -9};
        Vector3i front = FRONT[k];
        for (Assemblies.Missing part : missing) {
            int dx = BlockPos.x(part.pos()) - ox - GX;
            int dy = BlockPos.y(part.pos()) - oy;
            int dz = BlockPos.z(part.pos()) - oz - ROWS[k];
            // Across it, up it, and out of its front.
            int[] at = {dx * front.z - dz * front.x, dy, dx * front.x + dz * front.z};
            spots.add(Arrays.toString(at));
            for (int i = 0; i < 3; i++) {
                lo[i] = Math.min(lo[i], at[i]);
                hi[i] = Math.max(hi[i], at[i]);
            }
        }
        test.expect(missing.size() == 17 && spots.size() == 17 && !spots.contains("[0, 0, 0]") && Arrays.equals(lo, new int[] {-1, 0, -2}) && Arrays.equals(hi, new int[] {1, 1, 0}),
            "a generator that faces " + facing(k) + " has its 17 parts beside it and behind " + Arrays.toString(lo) + " " + Arrays.toString(hi) + " " + spots.size());
        long back = BlockPos.pack(ox + GX - 2 * front.x, oy + 1, oz + ROWS[k] - 2 * front.z);
        test.expect(missing.stream().filter(p -> p.part().equals(PISTON)).count() == 6 && missing.stream().filter(p -> p.part().equals(CHIMNEY)).map(Assemblies.Missing::pos).toList().equals(List.of(back)),
            "six pistons among them, and a chimney at the back");
    }

    private static String facing(int k) {
        return List.of("south", "east", "north", "west").get(k);
    }

    /** Puts in all that's needed; but for one block of the last generator, and what's in the way of a furnace. */
    private void putPartsIn() {
        place(PLAIN, 1, 0, COIL);
        for (int k = 0; k < ROWS.length; k++) {
            List<Assemblies.Missing> missing = missing(GX, 0, ROWS[k]);
            int count = k == ROWS.length - 1 ? missing.size() - 1 : missing.size();
            missing.stream().limit(count).forEach(this::putIn);
            if (count < missing.size()) {
                // Another part, where it's the wrong one.
                long pos = missing.get(count).pos();
                Blocks.place(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), COIL, Direction.UP);
            }
        }
        for (int x : new int[] {GX - 1, GX + 1}) {
            missing(x, DOWN, ROWS[0]).stream().filter(Assemblies.Missing::clear).forEach(this::putIn);
        }
        // A cable beside the first one's frames, with a battery at its other end.
        place(GX - 2, 0, ROWS[0] - 2, CABLE);
        place(GX - 3, 0, ROWS[0] - 2, BATTERY);
    }

    private void putIn(Assemblies.Missing part) {
        Blocks.place(world, BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
    }

    private void checkUnfolding() {
        expectState(PLAIN, 0, 0, Assembly.UNFOLD, "with its coil in place, a furnace unfolds");
        expectState(PLAIN, 1, 0, "BuiltPowered_Furnace_454R0", "and the coil is part of it");
        test.expect(Blocks.base(world, ox + PLAIN, oy + 1, oz) == BlockPos.pack(ox + PLAIN, oy, oz) && Blocks.spaces(world, ox + PLAIN, oy, oz).length == 2, "so that they count as one block");
        test.expect(!Assemblies.isReady(world, ox + PLAIN, oy, oz) && ItemLookup.find(world, ox + PLAIN, oy + 1, oz, Direction.UP) == null, "but it isn't ready till it has unfolded");

        test.expect(is(OLD, 1, 0, COIL) && Blocks.origin(world, ox + OLD, oy + 1, oz) == BlockPos.pack(ox + OLD, oy + 1, oz) && is(OLD, 0, 0, FURNACE),
            "a furnace of the old kind is given a coil for its upper half (" + Blocks.type(world, ox + OLD, oy + 1, oz).getId() + ")");
        expectState(OLD, 0, 0, Assembly.UNFOLD, "and unfolds");

        expectState(BLOCKED, 0, 0, Blocks.DEFAULT_STATE, "one with a brick on top doesn't");
        expectState(GX, 0, ROWS[0], Assembly.UNFOLD, "a generator with all its parts does");
        expectState(GX, 0, ROWS[3], Blocks.DEFAULT_STATE, "one with a wrong part among them doesn't");
        test.expect(missing(GX, 0, ROWS[3]).size() == 1 && !missing(GX, 0, ROWS[3]).getFirst().clear(), "that's in the way " + missing(GX, 0, ROWS[3]));

        Assemblies assemblies = Assemblies.of(world);
        boolean first = assemblies.isBuilt(ox + GX - 1, oy + DOWN, oz + ROWS[0]);
        boolean second = assemblies.isBuilt(ox + GX + 1, oy + DOWN, oz + ROWS[0]);
        test.expect(first != second, "of two generators that want the same blocks, one has them (" + first + ", " + second + ")");
    }

    private void unblock() {
        place(BLOCKED, 1, 0, "air");
        place(BLOCKED, 1, 0, COIL);
    }

    // --- the furnace --------------------------------------------------------------------------

    private void checkFurnaces() {
        for (int x : new int[] {PLAIN, BLOCKED, OLD}) {
            test.expect(Assemblies.isReady(world, ox + x, oy, oz), "a furnace that has unfolded is ready (" + x + ")");
            expectState(x, 0, 0, Assembly.BUILT, "and built");
        }
        ItemPort ore = ItemLookup.find(world, ox + PLAIN, oy + 1, oz, Direction.UP);
        test.expect(ore != null && ore.insert(new ItemStack(ORE, 5), false) == 5, "it takes ore at its coil");
        EnergyStorage energy = EnergyLookup.find(world, ox + PLAIN, oy + 1, oz, Direction.EAST);
        test.expect(energy != null && energy.insert(200, false) == 200, "and energy");
        List<String> lines = Inspector.inspect(world, ox + PLAIN, oy + 1, oz);
        test.expect(lines.stream().noneMatch(l -> l.startsWith("Still needs")) && lines.contains("Energy: 200 / 10,000 E"), "the probe says how it's doing, there too " + lines);
        PoweredMachine kept = PoweredMachines.at(world, ox + PLAIN, oy + KEPT_Y, oz);
        if (kept != null) {
            kept.setEnergy(77); // For the next run.
        }
    }

    private void checkFolded() {
        PoweredMachine furnace = PoweredMachines.at(world, ox + PLAIN, oy, oz);
        expectState(PLAIN, 0, 0, Blocks.DEFAULT_STATE, "a furnace whose coil is broken folds up");
        test.expect(!Assemblies.isReady(world, ox + PLAIN, oy, oz) && Blocks.spaces(world, ox + PLAIN, oy, oz).length == 1, "and stops");
        test.expect(furnace != null && furnace.contents().stream().anyMatch(s -> s.getItemId().equals(ORE) && s.getQuantity() == 5) && furnace.getAmount() > 0,
            "but keeps what it holds (" + (furnace == null ? "nothing" : furnace.contents() + ", " + furnace.getAmount() + " E") + ")");
        List<ItemStack> dropped = dropped(PLAIN, 0).stream().filter(s -> s.getItemId().startsWith("Circuitry_")).toList();
        test.expect(dropped.size() == 1 && dropped.getFirst().getItemId().equals(COIL) && dropped.getFirst().getQuantity() == 1, "the coil drops " + dropped);
    }

    private void checkUnfoldsAgain() {
        expectState(PLAIN, 0, 0, Assembly.UNFOLD, "with another, it unfolds again");
    }

    private void checkGoesOn() {
        PoweredMachine furnace = PoweredMachines.at(world, ox + PLAIN, oy, oz);
        test.expect(Assemblies.isReady(world, ox + PLAIN, oy, oz) && furnace != null && furnace.contents().stream().anyMatch(s -> s.getItemId().equals(ORE)), "and goes on with what it held");
        place(PLAIN, 0, 0, "air");
        test.later(3, () -> {
            expectState(PLAIN, 1, 0, Blocks.DEFAULT_STATE, "if the furnace goes, the coil's a block of its own again");
            test.expect(is(PLAIN, 1, 0, COIL) && Blocks.base(world, ox + PLAIN, oy + 1, oz) == BlockPos.pack(ox + PLAIN, oy + 1, oz), "still there");
        });
    }

    // --- the generator ------------------------------------------------------------------------

    private void checkGenerators() {
        for (int k = 0; k < ROWS.length - 1; k++) {
            int z = oz + ROWS[k];
            test.expect(Assemblies.isReady(world, ox + GX, oy, z) && Blocks.spaces(world, ox + GX, oy, z).length == 18, "a generator that faces " + facing(k) + " is built, 18 blocks big");
            test.expect(Arrays.stream(Assemblies.parts(world, BlockPos.pack(ox + GX, oy, z)))
                    .allMatch(p -> Blocks.state(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p))
                        .startsWith("BuiltLarge_Generator_")),
                "all its parts are hidden");
        }
        int z = oz + ROWS[0];
        ItemPort port = ItemLookup.find(world, ox + GX + 1, oy + 1, z - 2, Direction.UP);
        test.expect(port != null && port.insert(new ItemStack(BRICK, 1), false) == 0 && port.insert(new ItemStack(CHARCOAL, 250), false) == 250,
            "it takes fuel at its far corner, and only that");
        Generator generator = Generators.at(world, ox + GX, oy, z);
        test.expect(generator.fuelSlots() == 3 && generator.getCapacity() == 1_000_000,
            "it holds a million E, and has three slots for fuel (" + generator.getCapacity() + ", " + generator.fuelSlots() + ")");
        List<Integer> counts = new ArrayList<>();
        for (short slot = 0; slot < generator.fuel().getCapacity(); slot++) {
            ItemStack stack = generator.fuel().getItemStack(slot);
            counts.add(ItemStack.isEmpty(stack) ? 0 : stack.getQuantity());
        }
        test.expect(counts.equals(List.of(100, 100, 50, 0)), "they fill one after another " + counts);
        test.expect(port.insert(new ItemStack(CHARCOAL, 100), false) == 50 && port.insert(new ItemStack(CHARCOAL, 1), false) == 0, "and take no more than that");
        EnergyStorage side = EnergyLookup.find(world, ox + GX + 1, oy + 1, z - 2, Direction.EAST);
        test.expect(side != null && side.canExtract() && !side.canInsert(), "energy comes out there");
        test.expect(BlockSides.energy(world, ox + GX + 1, oy + 1, z - 2, Direction.EAST) == SideMode.EXPORT, "and its sides can be set");
    }

    private void checkJoined() {
        int z = oz + ROWS[0];
        String state = Blocks.state(world, ox + GX - 2, oy, z - 2);
        test.expect(state.endsWith("_WE"), "a cable beside one of its frames joins that, and a battery (" + state + ")");
        EnergyNetworks.Network network = EnergyNetworks.of(world).network(ox + GX - 2, oy, z - 2);
        test.expect(network != null && network.joined() == 2, "so do their energies (" + (network == null ? "no network" : network.joined()) + ")");
        Generator generator = Generators.at(world, ox + GX, oy, z);
        expectState(GX, 0, ROWS[0], Generators.BURNING, "a generator with fuel burns");
        // With its sides off it keeps all it makes, to be counted.
        for (Direction side : Direction.values()) {
            BlockSides.nextEnergy(world, ox + GX, oy, z, side);
        }
        test.later(2, () -> {
            made = generator.getAmount();
            fuel = generator.fuelLeft();
        });
    }

    private void checkMaking() {
        int z = oz + ROWS[0];
        Generator generator = Generators.at(world, ox + GX, oy, z);
        long more = generator.getAmount() - made;
        double perTick = 512 * 20.0 / world.getTps();
        long ticks = Math.round(more / perTick);
        test.expect(Math.abs(more - ticks * perTick) < 1 && ticks >= 26 && ticks <= 29,
            "it makes 10,240 E a second (" + ticks + " ticks of it)");
        test.expect(Math.abs(fuel - generator.fuelLeft() - ticks / (double) world.getTps()) < 0.02, "for a second of its fuel each second (" + (fuel - generator.fuelLeft()) + ")");
        test.expect(fuel > 440 && fuel < 450, "300 charcoal last seven and a half minutes (" + fuel + " s)");
        long battery = Batteries.at(world, ox + GX - 3, oy, z - 2).getAmount();
        test.expect(battery > 0, "some went to the battery (" + battery + ")");
        for (Direction side : Direction.values()) {
            BlockSides.nextEnergy(world, ox + GX, oy, z, side);
        }
    }

    /** Breaks a part of one, and the base of another; and one of two that want the same blocks. */
    private void breakGenerators() {
        breakBlock(GX + 1, 0, ROWS[0] - 1);
        breakBlock(GX, 0, ROWS[1]);
        boolean first = Assemblies.of(world).isBuilt(ox + GX - 1, oy + DOWN, oz + ROWS[0]);
        place(first ? GX - 1 : GX + 1, DOWN, ROWS[0], "air");
    }

    private void checkGeneratorsBroken() {
        int z = oz + ROWS[0];
        expectState(GX, 0, ROWS[0], Blocks.DEFAULT_STATE, "a generator with one of its frames broken folds up");
        expectState(GX + 1, 1, ROWS[0] - 1, Blocks.DEFAULT_STATE, "and its other parts show again");
        Generator generator = Generators.at(world, ox + GX, oy, z);
        test.expect(generator != null && generator.getAmount() > 0 && !generator.contents().isEmpty(), "it keeps its energy and fuel");
        String state = Blocks.state(world, ox + GX - 2, oy, z - 2);
        test.expect(state.endsWith("_W"), "a cable lets go of it (" + state + ")");
        expectState(GX, 1, ROWS[1], Blocks.DEFAULT_STATE, "one that's broken itself leaves its parts");
        Assemblies assemblies = Assemblies.of(world);
        test.expect(assemblies.isBuilt(ox + GX - 1, oy + DOWN, oz + ROWS[0]) != assemblies.isBuilt(ox + GX + 1, oy + DOWN, oz + ROWS[0]),
            "and when one of two that want the same blocks goes, the other has them");
    }

    // --- by hand ------------------------------------------------------------------------------

    /** Has a player build a furnace at x, y, z, near where they stand; then goes on. */
    void use(PretendPlayer player, int x, int y, int z, Runnable then) {
        Ref<EntityStore> entity = player.ref().getReference();
        Store<EntityStore> store = entity.getStore();
        InventoryComponent.Hotbar hotbar = store.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, entity, store);
        hotbar.getInventory().clear();
        test.place(x, y, z, FURNACE, Direction.UP);
        test.later(3, player::forgetParticles);
        test.later(45, () -> {
            test.expect(outlines(player).isEmpty(), "a player with empty hands sees no outlines " + outlines(player));
            hotbar.getInventory().setItemStackForSlot((short) 0, new ItemStack(COIL, 3));
        });
        test.later(90, () -> {
            Set<String> seen = outlines(player);
            test.expect(seen.equals(Set.of("Circuitry_Outline_Coil " + (x + 0.5) + " " + (y + 1.5) + " " + (z + 0.5))), "with a coil in hand, they see where it goes " + seen);
            hotbar.getInventory().clear();
            use(player, new Vector3i(x, y, z));
            test.expect(player.messages().equals(List.of("infinite.assembly.needs {parts=1x Heating Coil}")), "used with empty hands, the furnace says what it needs " + player.messages());
        });
        test.later(130, player::forgetParticles);
        test.later(175, () -> {
            test.expect(!outlines(player).isEmpty() && !outlinesLeft(player).isEmpty(), "and shows them, for a while " + outlines(player));
            hotbar.getInventory().setItemStackForSlot((short) 0, new ItemStack(COIL, 3));
            use(player, new Vector3i(x, y, z));
            test.expect(Blocks.withoutState(Blocks.type(world, x, y + 1, z)).getId().equals(COIL), "used with a coil in hand, it's put in " + player.messages());
            ItemStack left = hotbar.getInventory().getItemStack((short) 0);
            test.expect(left != null && left.getQuantity() == 2, "out of their hand (" + left + ")");
        });
        test.later(180, () -> {
            test.expect(Blocks.state(world, x, y, z).equals(Assembly.UNFOLD), "and the furnace unfolds (" + Blocks.state(world, x, y, z) + ")");
            test.expect(outlinesLeft(player).isEmpty(), "with no outline over it " + outlinesLeft(player));
            player.forgetParticles();
            use(player, new Vector3i(x, y + 1, z));
            test.expect(!player.hasPage() && Blocks.isClear(Blocks.type(world, x, y + 2, z)), "used as it does, it does nothing");
        });
        test.later(240, () -> {
            test.expect(outlines(player).isEmpty(), "they see no more outlines " + outlines(player));
            use(player, new Vector3i(x, y + 1, z));
            test.expect(player.hasPage(), "used at its coil once it's built, it opens its screen");
        });
        test.later(243, () -> {
            test.expect("Put something in to smelt".equals(player.text("Status")), "that of the furnace (" + player.text("Status") + ")");
            Blocks.place(world, x, y + 1, z, "air", Direction.UP);
        });
        test.later(275, () -> {
            test.expect(!player.hasPage(), "which closes if its coil is broken");
            hotbar.getInventory().clear();
            Blocks.place(world, x, y, z, "air", Direction.UP);
            then.run();
        });
    }

    /** What outlines a player has seen, and where. */
    private static Set<String> outlines(PretendPlayer player) {
        return player.particles().stream().filter(p -> p.contains("_Outline_")).collect(Collectors.toSet());
    }

    /** Those of them that they may still see. */
    private static Set<String> outlinesLeft(PretendPlayer player) {
        return player.particlesLeft().stream().filter(p -> p.contains("_Outline_")).collect(Collectors.toSet());
    }

    /** Has them use a block, as with the key for that. */
    private void use(PretendPlayer player, Vector3i block) {
        Ref<EntityStore> entity = player.ref().getReference();
        player.forgetMessages();
        entity.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (chunk.getReferenceTo(i).equals(entity)) {
                    InteractionManager manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                    InteractionContext context = InteractionContext.forInteraction(manager, entity, InteractionType.Use, buffer);
                    AssemblyInteraction.use(world, buffer, context, context.getHeldItem(), block);
                }
            }
        });
    }

    // --- helpers ------------------------------------------------------------------------------

    private void place(int x, int y, int z, String id) {
        test.place(ox + x, oy + y, oz + z, id, Direction.UP);
    }

    private boolean is(int x, int y, int z, String block) {
        BlockType type = Blocks.withoutState(Blocks.type(world, ox + x, oy + y, oz + z));
        return type != null && type.getId().equals(block);
    }

    private void expectState(int x, int y, int z, String expected, String what) {
        String actual = Blocks.state(world, ox + x, oy + y, oz + z);
        test.expect(expected.equals(actual), what + " (" + actual + ")");
    }

    /** Breaks a block as the game does for a player. */
    private void breakBlock(int x, int y, int z) {
        Vector3i at = new Vector3i(ox + x, oy + y, oz + z);
        BlockType type = Blocks.type(world, at.x, at.y, at.z);
        BlockSection section = Blocks.section(world, at.x, at.y, at.z);
        BlockBreakingDropType drops = type.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(
            at, type, section.getFiller(at.x, at.y, at.z), drops.getQuantity(), drops.getItemId(), drops.getDropListId(), 0,
            Blocks.sectionRef(world, at.x, at.y, at.z), world.getEntityStore().getStore(), world.getChunkStore().getStore());
    }

    /** Takes away the items lying about there, and returns them. */
    private List<ItemStack> dropped(int x, int z) {
        List<ItemStack> found = new ArrayList<>();
        DroppedItems.collect(world, new Vector3d(ox + x - 2, oy - 30, oz + z - 2), new Vector3d(ox + x + 3, oy + 4, oz + z + 3), new ItemPort() {
            @Override
            public int insert(@Nonnull ItemStack stack, boolean simulate) {
                found.add(stack);
                return stack.getQuantity();
            }

            @Override
            @Nullable
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return null;
            }
        });
        return found;
    }

    /** Whether a block in one of its states drops just the one thing: itself. */
    private static boolean dropsItself(String block, String state) {
        BlockType base = BlockType.getAssetMap().getAsset(block);
        BlockType type = state.equals(Blocks.DEFAULT_STATE) ? base : base.getBlockForState(state);
        BlockBreakingDropType breaking = type == null ? null : type.getGathering().getBreaking();
        List<ItemStack> drops = breaking == null ? List.of() : BlockHarvestUtils.getDrops(type, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
        return drops.size() == 1 && drops.getFirst().getItemId().equals(block) && drops.getFirst().getQuantity() == 1;
    }
}
