package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockBreakingDropType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.ArrayList;
import java.util.List;

/** Cables, in a section of the world of their own. Each rig stands in a row of its own, along X. */
final class CableTests {
    private static final String CABLE = "Circuitry_Cable";
    /** Another kind of cable: it takes 100 E at once, and has none of the states that show its sides. */
    private static final String THIN = "SelfTest_Thin_Cable";
    /** Holds 10,000 E, and gives it out. */
    private static final String STORE = "SelfTest_Store";
    /** The same, but two blocks tall. */
    private static final String TALL = "SelfTest_Tall_Store";
    /** Holds 300 E, which it uses. */
    private static final String MACHINE = "SelfTest_Machine";

    // Where each row is, along Z.
    private static final int LINE = 0;
    private static final int DYNAMO = 4;
    private static final int SHARED = 8;
    private static final int KINDS = 12;
    private static final int TWO_HIGH = 16;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int oy;
    private final int oz;

    private long walks;
    private long charge;

    CableTests(SelfTest test, World world, int ox, int oy, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 3, this::checkJoined);
        test.step(from + 4, this::checkLit);
        test.step(from + 10, () -> place(2, 0, LINE, "air"));
        test.step(from + 13, this::checkBroken);
        test.step(from + 14, this::mend);
        test.step(from + 17, this::checkMended);
        test.step(from + 18, () -> place(4, 0, LINE, "air"));
        test.step(from + 18, () -> place(2, 0, TWO_HIGH, "air"));
        test.step(from + 21, this::checkMachineGone);
        test.step(from + 40, this::startMeasuring);
        test.step(from + 60, this::checkCharged);
        test.step(from + 110, this::checkDark);
        return from + 111;
    }

    /** Takes away everything the last run left: the world is kept. */
    private void clear() {
        for (int x = ox - 2; x <= ox + 12; x++) {
            for (int y = oy - 2; y <= oy + 4; y++) {
                for (int z = oz - 2; z <= oz + 20; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                    Fluids.set(world, x, y, z, null, 0);
                }
            }
        }
    }

    private void build() {
        walks = networks().walkCount();
        // Two stores with cables between them, one cable off up from the middle, and a chest beside it.
        place(0, 0, LINE, STORE);
        for (int x = 1; x <= 3; x++) {
            place(x, 0, LINE, CABLE);
        }
        place(4, 0, LINE, STORE);
        place(2, 1, LINE, CABLE);
        place(2, 0, LINE + 1, "Furniture_Crude_Chest_Small");

        // A cable on its side, and a store at what is then its top.
        test.place(ox + 8, oy, oz + LINE, CABLE, Direction.EAST);
        place(9, 0, LINE, STORE);

        // A dynamo on a motor, and cables from it round a corner and up to a battery.
        test.place(ox, oy, oz + DYNAMO, "Kinetic_Creative_Motor", Direction.EAST);
        test.place(ox + 1, oy, oz + DYNAMO, "Kinetic_Dynamo", Direction.WEST);
        place(2, 0, DYNAMO, CABLE);
        place(3, 0, DYNAMO, CABLE);
        place(3, 1, DYNAMO, CABLE);
        place(3, 2, DYNAMO, "Circuitry_Battery");

        // A store that cables touch on two sides, and another they touch on one.
        place(0, 0, SHARED, STORE);
        place(1, 0, SHARED, CABLE);
        place(1, 0, SHARED + 1, CABLE);
        place(0, 0, SHARED + 1, CABLE);
        place(2, 0, SHARED, STORE);

        // A store, and a machine that uses energy.
        place(5, 0, SHARED, STORE);
        place(6, 0, SHARED, CABLE);
        place(7, 0, SHARED, MACHINE);

        // Two kinds of cable that touch in two places, and a store at the end of one.
        place(0, 0, KINDS, CABLE);
        place(1, 0, KINDS, CABLE);
        place(1, 1, KINDS, CABLE);
        place(2, 0, KINDS, THIN);
        place(2, 1, KINDS, THIN);
        place(3, 0, KINDS, THIN);
        place(4, 0, KINDS, STORE);

        // A cable over a cable, and a store. One two blocks tall goes beside both later.
        place(0, 0, TWO_HIGH, STORE);
        place(1, 0, TWO_HIGH, CABLE);
        place(1, 1, TWO_HIGH, CABLE);
        test.log("built the cables");
    }

    private void checkJoined() {
        checkStates();
        long walked = networks().walkCount() - walks;
        test.expect(walked == 8, "eight new networks of cables are each worked out once (" + walked + ")");
        expectNetwork(1, 0, LINE, 4, 2, "cables side by side join into one network, with the stores at its ends");
        expectState(1, 0, LINE, "Sides_WE", "a cable between a store and a cable joins both");
        expectState(2, 0, LINE, "Sides_UWE", "a cable joins those on three sides of it, but not the chest on a fourth");
        expectState(3, 0, LINE, "Sides_WE", "a cable between a cable and a store joins both");
        expectState(2, 1, LINE, "Sides_D", "a cable over a cable joins it");
        expectState(8, 0, LINE, "Sides_U", "a cable that was put down on its side joins what's at its top");
        expectState(1, 0, KINDS, "Sides_UWE", "cables of two kinds join");
        expectState(2, 0, KINDS, Blocks.DEFAULT_STATE, "a cable with no states to show its sides by stays as it is");

        // Energy put in at the top of the line.
        test.expect(into(2, 1, LINE, Direction.UP, 1000, true) == 1000 && stored(0, 0, LINE) == 0 && stored(4, 0, LINE) == 0,
            "a cable says how much it could carry, and carries none");
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 1000 && stored(0, 0, LINE) == 500 && stored(4, 0, LINE) == 500,
            "energy put into a cable is split between the stores it's joined to (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        test.expect(into(1, 0, LINE, Direction.WEST, 1000, false) == 1000 && stored(0, 0, LINE) == 500 && stored(4, 0, LINE) == 1500,
            "energy a store puts in doesn't come back to it (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        store(0, 0, LINE, 9_900);
        store(4, 0, LINE, 0);
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 1000 && stored(0, 0, LINE) == 10_000 && stored(4, 0, LINE) == 900,
            "what one store has no room for goes to the other (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        store(4, 0, LINE, 10_000);
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 0, "cables joined only to full stores take nothing");
        test.expect(EnergyLookup.find(world, ox + 2, oy + 1, oz + LINE, Direction.UP).extract(1000, false) == 0, "and nothing comes out of one");

        test.expect(into(1, 0, SHARED + 1, Direction.EAST, 1000, false) == 1000 && stored(0, 0, SHARED) == 500 && stored(2, 0, SHARED) == 500,
            "a store that cables touch twice gets one share (" + stored(0, 0, SHARED) + " and " + stored(2, 0, SHARED) + ")");
        test.expect(into(6, 0, SHARED, Direction.UP, 1000, false) == 1000 && stored(7, 0, SHARED) == 300 && stored(5, 0, SHARED) == 700,
            "a machine gets what it needs before a store gets the rest (" + stored(7, 0, SHARED) + " and " + stored(5, 0, SHARED) + ")");
        test.expect(into(0, 0, KINDS, Direction.WEST, 1000, false) == 100 && stored(4, 0, KINDS) == 100,
            "a cable hands on to another kind no more than that kind carries (" + stored(4, 0, KINDS) + ")");
        test.expect(into(3, 0, KINDS, Direction.UP, 1000, false) == 100 && stored(4, 0, KINDS) == 200,
            "and takes no more itself, with none going round and round (" + stored(4, 0, KINDS) + ")");
    }

    /** Every state a cable can show is there, with its own model and hitbox. */
    private void checkStates() {
        BlockType cable = BlockType.getAssetMap().getAsset(CABLE);
        if (!test.expect(cable != null, "there are cables")) {
            return;
        }
        List<String> wrong = new ArrayList<>();
        List<String> lost = new ArrayList<>();
        for (int sides = 0; sides < EnergyCable.SIDE_SETS; sides++) {
            for (boolean live : new boolean[] {false, true}) {
                String state = EnergyCable.state(sides, live);
                String name = state.substring(state.indexOf('_') + 1);
                BlockType type = cable.getBlockForState(state);
                boolean lit = live && sides != 0;
                if (type == null
                    || !type.getCustomModel().equals("Blocks/Infinite/Circuitry/Cable/Cable_" + name + ".blockymodel")
                    || !type.getHitboxType().equals("Circuitry_Cable_" + name)
                    || type.getCustomModelTexture()[0].getTexture().endsWith("/Cable_Live.png") != lit
                    || EnergyCable.of(type) == null) {
                    wrong.add(state);
                } else if (!dropsOnly(type, CABLE)) {
                    lost.add(state);
                }
            }
        }
        test.expect(wrong.isEmpty(), "a cable has a look for every set of sides it can join, dark and lit " + wrong);
        test.expect(lost.isEmpty(), "and drops itself, whatever it looks like " + lost);
    }

    private void checkLit() {
        expectState(1, 0, LINE, "Live_WE", "cables light up when energy goes through them");
        expectState(2, 1, LINE, "Live_D", "all those of the network");
    }

    private void checkBroken() {
        expectState(1, 0, LINE, "Live_W", "a cable whose neighbour is broken lets go of it, still lit for now");
        expectState(3, 0, LINE, "Live_E", "and so does the one on the other side");
        expectState(2, 1, LINE, "Sides_None", "and the one over it, which nothing else joins");
        expectNetwork(1, 0, LINE, 1, 1, "what's left is a network on each side");
        store(0, 0, LINE, 0);
        store(4, 0, LINE, 0);
        test.expect(into(1, 0, LINE, Direction.UP, 1000, false) == 1000 && stored(0, 0, LINE) == 1000 && stored(4, 0, LINE) == 0,
            "energy can't cross the gap (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 0, "and a cable joined to nothing takes none");
    }

    /** The cable is put back, and a store put on top of the one over it; and the tall store put down. */
    private void mend() {
        place(2, 0, LINE, CABLE);
        place(2, 2, LINE, STORE);
        place(2, 0, TWO_HIGH, TALL);
    }

    private void checkMended() {
        expectState(2, 0, LINE, "Live_UWE", "a cable put back joins the networks round it");
        expectState(2, 1, LINE, "Live_DU", "a store put down beside a cable is joined to it");
        expectNetwork(3, 0, LINE, 4, 3, "and they're all one network again");
        store(0, 0, LINE, 0);
        test.expect(into(3, 0, LINE, Direction.UP, 3000, false) == 3000
                && stored(0, 0, LINE) == 1000 && stored(4, 0, LINE) == 1000 && stored(2, 2, LINE) == 1000,
            "which shares energy between its three stores");

        test.expect(Blocks.base(world, ox + 2, oy + 1, oz + TWO_HIGH) == BlockPos.pack(ox + 2, oy, oz + TWO_HIGH), "a tall store fills two block spaces");
        expectState(1, 0, TWO_HIGH, "Sides_UWE", "a cable joins a tall store put down beside it");
        expectState(1, 1, TWO_HIGH, "Sides_DE", "and so does one beside its upper half");
        expectNetwork(1, 0, TWO_HIGH, 2, 2, "which is one machine, however many cables join it");
        test.expect(into(1, 1, TWO_HIGH, Direction.UP, 1000, false) == 1000 && stored(0, 0, TWO_HIGH) == 500 && stored(2, 1, TWO_HIGH) == 500,
            "and gets one share of their energy (" + stored(0, 0, TWO_HIGH) + " and " + stored(2, 1, TWO_HIGH) + ")");
        test.expect(into(1, 1, TWO_HIGH, Direction.EAST, 1000, false) == 1000 && stored(0, 0, TWO_HIGH) == 1500 && stored(2, 0, TWO_HIGH) == 500,
            "what it puts in by its upper half doesn't come back to it by its lower (" + stored(0, 0, TWO_HIGH) + " and " + stored(2, 0, TWO_HIGH) + ")");
    }

    private void checkMachineGone() {
        expectState(3, 0, LINE, "Live_W", "a cable lets go of a store that's broken");
        expectNetwork(3, 0, LINE, 4, 2, "and so does its network");
        expectState(1, 1, TWO_HIGH, "Live_D", "a cable lets go of a tall store's upper half when that's broken");
        expectNetwork(1, 1, TWO_HIGH, 2, 1, "and so does its network");
    }

    /** By now the dynamo's network has carried energy, without a break, for longer than it's measured over. */
    private void startMeasuring() {
        walks = networks().walkCount();
        charge = stored(3, 2, DYNAMO);
        expectState(2, 0, DYNAMO, "Live_WE", "cables from a dynamo to a battery are lit while it charges");
        expectState(3, 0, DYNAMO, "Live_UW", "round the corner");
        expectState(3, 1, DYNAMO, "Live_DU", "and up to the battery");
        List<String> lines = Inspector.inspect(world, ox + 2, oy, oz + DYNAMO);
        test.expect(lines.equals(List.of("Network: 3 cables, joining 2 machines", "Carrying: 8 E per tick")),
            "the probe tells what a cable's network carries " + lines);
    }

    private void checkCharged() {
        long gained = stored(3, 2, DYNAMO) - charge;
        test.expect(gained == 20 * 8, "a battery gets all that a dynamo makes, through cables: 160 E in 20 ticks (" + gained + ")");
        long walked = networks().walkCount() - walks;
        test.expect(walked == 0, "cables aren't worked out again while nothing changes (" + walked + ")");
        test.place(ox, oy, oz + DYNAMO, "air", Direction.UP);
    }

    private void checkDark() {
        expectState(2, 0, DYNAMO, "Sides_WE", "cables go dark when no more energy comes");
        expectState(3, 1, DYNAMO, "Sides_DU", "all along the line");
        expectState(1, 0, LINE, "Sides_WE", "and others, long since still");
        List<String> lines = Inspector.inspect(world, ox + 3, oy + 1, oz + DYNAMO);
        test.expect(lines.equals(List.of("Network: 3 cables, joining 2 machines", "Carrying: nothing")), "and the probe says so " + lines);
    }

    // --- helpers ------------------------------------------------------------------------------

    /** Whether a block drops one of an item, and nothing else, when a player breaks it. */
    private static boolean dropsOnly(BlockType type, String item) {
        BlockBreakingDropType breaking = type.getGathering().getBreaking();
        List<ItemStack> drops = BlockHarvestUtils.getDrops(type, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
        return drops.size() == 1 && drops.getFirst().getItemId().equals(item) && drops.getFirst().getQuantity() == 1;
    }

    private EnergyNetworks networks() {
        return EnergyNetworks.of(world);
    }

    private void place(int x, int y, int z, String id) {
        test.place(ox + x, oy + y, oz + z, id, Direction.UP);
    }

    /** Puts energy into a cable from one side of it; returns how much it took, or -1 if there's no cable. */
    private long into(int x, int y, int z, Direction side, long amount, boolean simulate) {
        EnergyStorage cable = EnergyLookup.find(world, ox + x, oy + y, oz + z, side);
        return cable == null ? -1 : cable.insert(amount, simulate);
    }

    private long stored(int x, int y, int z) {
        EnergyStorage storage = EnergyLookup.find(world, ox + x, oy + y, oz + z, null);
        return storage == null ? -1 : storage.getAmount();
    }

    private void store(int x, int y, int z, long energy) {
        TestStorage storage = BlockEntities.get(TestStorage.type, world, ox + x, oy + y, oz + z);
        if (storage == null) {
            test.fail("there's no store at " + x + " " + y + " " + z);
        } else {
            storage.energy = energy;
        }
    }

    private void expectState(int x, int y, int z, String expected, String what) {
        String actual = Blocks.state(world, ox + x, oy + y, oz + z);
        test.expect(expected.equals(actual), what + " (" + actual + ")");
    }

    private void expectNetwork(int x, int y, int z, int cables, int machines, String what) {
        EnergyNetworks.Network network = networks().network(ox + x, oy + y, oz + z);
        test.expect(network != null && network.size() == cables && network.joined() == machines,
            what + " (" + (network == null ? "none" : network.size() + " cables, joining " + network.joined()) + ")");
    }
}
