package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockBreakingDropType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Cables, and the sides of blocks, in a section of the world of their own. Each rig stands in a row of its own, along X. */
final class CableTests {
    private static final String CABLE = "Circuitry_Cable";
    /** Another kind of cable: it takes 100 E at once and holds 50, and has none of the states that show its sides. */
    private static final String THIN = "SelfTest_Thin_Cable";
    private static final String BATTERY = "Circuitry_Battery";
    /** Holds 10,000 E, and gives it out. */
    private static final String STORE = "SelfTest_Store";
    /** The same, but two blocks tall. */
    private static final String TALL = "SelfTest_Tall_Store";
    /** Holds 300 E, which it uses. */
    private static final String MACHINE = "SelfTest_Machine";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    /** Where a cable's models and textures are, and the animation that shows its signs. */
    private static final String LOOKS = "Blocks/Infinite/Circuitry/Cable/";
    private static final String SIGNS = LOOKS + "Cable_Signs.blockyanim";
    /** The letters a cable's sides are called by in those, and the kinds of sign, as SideMode has them. */
    private static final String LETTERS = "DUNSWE";
    private static final List<String> SIGN_KINDS = List.of("Import_", "Export_", "Both_");
    /** How much a cable holds. */
    private static final int HOLDS = 200;

    // Where each row is, along Z.
    private static final int LINE = 0;
    private static final int DYNAMO = 4;
    private static final int SHARED = 8;
    private static final int KINDS = 12;
    private static final int TWO_HIGH = 16;
    private static final int PLACED = 20;
    private static final int SIDES = 24;
    /** Where batteries that share their energy stand, along X: past the ends of those rows. */
    private static final int LINKED = 10;
    /** Where the batteries to break stand, along X: past the ends of the other rows. */
    private static final int BROKEN = 18;
    /** How far along X the world isn't loaded. */
    private static final int FAR = 100_000;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int oy;
    private final int oz;

    private long walks;
    private long charge;
    private long held;
    private long shared;
    private ItemStack kept;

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
        test.step(from + 5, this::checkDefaultSides);
        test.step(from + 5, this::link);
        test.step(from + 9, this::checkRules);
        test.step(from + 9, this::setToExport);
        test.step(from + 9, this::breakBatteries);
        test.step(from + 10, () -> place(2, 0, LINE, "air"));
        test.step(from + 12, this::checkDropped);
        test.step(from + 12, this::checkLinked);
        test.step(from + 13, this::checkBroken);
        test.step(from + 13, this::placeBack);
        test.step(from + 16, this::checkPlacedBack);
        test.step(from + 14, this::mend);
        test.step(from + 17, this::checkMended);
        test.step(from + 18, () -> place(4, 0, LINE, "air"));
        test.step(from + 18, () -> place(2, 0, TWO_HIGH, "air"));
        test.step(from + 18, this::checkFed);
        test.step(from + 19, this::checkExported);
        test.step(from + 21, this::checkMachineGone);
        test.step(from + 22, () -> place(0, 0, PLACED, CABLE));
        test.step(from + 23, this::checkOff);
        test.step(from + 24, this::checkStillOff);
        test.step(from + 25, this::checkPlacedBeside);
        test.step(from + 28, this::checkKept);
        test.step(from + 28, this::checkTaken);
        test.step(from + 31, this::checkCutUp);
        test.step(from + 34, this::checkImported);
        test.step(from + 35, this::checkOldBattery);
        test.step(from + 36, this::checkPointing);
        test.step(from + 37, this::checkAllLinked);
        test.step(from + 40, this::startMeasuring);
        test.step(from + 60, this::checkCharged);
        test.step(from + 62, this::buildWrenchRuns);
        for (int phase = 0; phase <= 8; phase++) {
            int step = phase;
            test.step(from + 65 + 3 * phase, () -> checkWrenchRuns(step));
        }
        test.step(from + 100, this::checkFull);
        test.step(from + 100, this::checkEven);
        test.step(from + 135, this::checkHeld);
        test.step(from + 135, this::checkEmptied);
        test.step(from + 170, this::checkDark);
        test.step(from + 174, this::checkSignsGone);
        return from + 175;
    }

    /** Takes away everything the last run left: the world is kept. */
    private void clear() {
        dropped(LINE);
        dropped(DYNAMO);
        for (int x = ox - 2; x <= ox + BROKEN + 2; x++) {
            for (int y = oy - 2; y <= oy + 4; y++) {
                for (int z = oz - 2; z <= oz + SIDES + 2; z++) {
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
        place(2, 0, LINE + 1, CHEST);

        // A cable on its side, and a machine at what is then its top.
        test.place(ox + 8, oy, oz + LINE, CABLE, Direction.EAST);
        place(9, 0, LINE, MACHINE);

        // A dynamo on a motor, and cables from it round a corner and up to a battery.
        test.place(ox, oy, oz + DYNAMO, "Kinetic_Creative_Motor", Direction.EAST);
        test.place(ox + 1, oy, oz + DYNAMO, "Kinetic_Dynamo", Direction.WEST);
        place(2, 0, DYNAMO, CABLE);
        place(3, 0, DYNAMO, CABLE);
        place(3, 1, DYNAMO, CABLE);
        place(3, 2, DYNAMO, BATTERY);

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

        // Two batteries with a cable between them, and a machine on that. And another, on its side.
        place(2, 0, SIDES, BATTERY);
        place(3, 0, SIDES, CABLE);
        place(4, 0, SIDES, BATTERY);
        place(3, 1, SIDES, MACHINE);
        test.place(ox + 8, oy, oz + SIDES, BATTERY, Direction.EAST);

        // Two batteries with cables between them; two that touch; and two with two kinds of cable between them.
        place(LINKED, 0, SHARED, BATTERY);
        for (int x = 1; x <= 3; x++) {
            place(LINKED + x, 0, SHARED, CABLE);
        }
        place(LINKED + 4, 0, SHARED, BATTERY);
        place(LINKED, 0, KINDS, BATTERY);
        place(LINKED + 1, 0, KINDS, BATTERY);
        place(LINKED, 0, TWO_HIGH, BATTERY);
        place(LINKED + 1, 0, TWO_HIGH, CABLE);
        place(LINKED + 2, 0, TWO_HIGH, THIN);
        place(LINKED + 3, 0, TWO_HIGH, BATTERY);

        // Catch drops from the two battery tests even during a slow physics step on a fresh server.
        for (int row : new int[]{LINE, DYNAMO}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) place(BROKEN + dx, -1, row + dz, "Rock_Stone");
            }
        }
        // Two batteries to break, one of which will hold energy.
        place(BROKEN, 0, LINE, BATTERY);
        place(BROKEN, 0, DYNAMO, BATTERY);
        test.log("built the cables");
    }

    // --- joining and carrying -----------------------------------------------------------------

    private void checkJoined() {
        checkStates();
        checkSigns();
        long walked = networks().walkCount() - walks;
        test.expect(walked == 12, "twelve new networks of cables are each worked out once (" + walked + ")");
        expectNetwork(1, 0, LINE, 4, 2, "cables side by side join into one network, with the stores at its ends");
        expectState(1, 0, LINE, "Sides_WE", "a cable between a store and a cable joins both");
        expectState(2, 0, LINE, "Sides_UWE", "a cable joins those on three sides of it, but not the chest on a fourth");
        expectState(3, 0, LINE, "Sides_WE", "a cable between a cable and a store joins both");
        expectState(2, 1, LINE, "Sides_D", "a cable over a cable joins it");
        expectState(8, 0, LINE, "Flow_U", "a cable that was put down on its side joins what's at its top");
        expectSigns(8, 0, LINE, takes(Direction.UP), "with a sign there: a machine takes energy in");
        expectState(6, 0, SHARED, "Flow_WE", "a cable between a store and a machine joins both");
        expectSigns(6, 0, SHARED, takes(Direction.EAST), "with a sign only at the machine: a store both takes and gives");
        expectState(1, 0, KINDS, "Sides_UWE", "cables of two kinds join");
        expectState(2, 0, KINDS, Blocks.DEFAULT_STATE, "a cable with no states to show its sides by stays as it is");

        // Energy put in at the top of the line.
        test.expect(into(2, 1, LINE, Direction.UP, 1000, true) == 1000 && stored(0, 0, LINE) == 0 && stored(4, 0, LINE) == 0,
            "a cable says how much it could carry, and carries none");
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 1000 && stored(0, 0, LINE) == 500 && stored(4, 0, LINE) == 500,
            "energy put into a cable is split between the stores it's joined to (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        test.expect(into(1, 0, LINE, Direction.WEST, 1000, false) == 0 && stored(0, 0, LINE) == 500 && stored(4, 0, LINE) == 500 && held(1, 0, LINE) == 0,
            "a store that takes energy from cables gives none by them to other stores (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        store(0, 0, LINE, 9_900);
        store(4, 0, LINE, 0);
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 1000 && stored(0, 0, LINE) == 10_000 && stored(4, 0, LINE) == 900,
            "what one store has no room for goes to the other (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        test.expect(held(1, 0, LINE) == 0, "and cables hold none themselves as long as something takes it (" + held(1, 0, LINE) + ")");
        store(4, 0, LINE, 10_000);
        long simulated = into(2, 1, LINE, Direction.UP, 1000, true);
        test.expect(simulated == 4 * HOLDS && held(1, 0, LINE) == 0, "cables joined only to full stores say they'd hold 200 E each (" + simulated + " in four)");
        long taken = into(2, 1, LINE, Direction.UP, 1000, false);
        test.expect(taken == 4 * HOLDS && held(1, 0, LINE) == 4 * HOLDS, "and do (" + taken + ", of which they hold " + held(1, 0, LINE) + ")");
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 0, "full, they take no more");
        test.expect(EnergyLookup.find(world, ox + 2, oy + 1, oz + LINE, Direction.UP).extract(1000, false) == 0, "and nothing comes out of one");

        test.expect(into(1, 0, SHARED + 1, Direction.EAST, 1000, false) == 1000 && stored(0, 0, SHARED) == 500 && stored(2, 0, SHARED) == 500,
            "a store that cables touch twice gets one share (" + stored(0, 0, SHARED) + " and " + stored(2, 0, SHARED) + ")");
        test.expect(into(6, 0, SHARED, Direction.UP, 1000, false) == 1000 && stored(7, 0, SHARED) == 300 && stored(5, 0, SHARED) == 700,
            "a machine gets what it needs before a store gets the rest (" + stored(7, 0, SHARED) + " and " + stored(5, 0, SHARED) + ")");
        store(7, 0, SHARED, 50);
        test.expect(into(6, 0, SHARED, Direction.WEST, 1000, false) == 250 && stored(7, 0, SHARED) == 300,
            "a store gives to a machine on the cables it takes energy from, and no more than that uses (" + stored(7, 0, SHARED) + ")");
        test.expect(into(0, 0, KINDS, Direction.WEST, 1000, false) == 100 + 3 * HOLDS + 100 && stored(4, 0, KINDS) == 100
                && held(0, 0, KINDS) == 3 * HOLDS && held(2, 0, KINDS) == 100,
            "a cable hands on to another kind no more than that kind carries, and what's left is held in both (" + stored(4, 0, KINDS) + ", "
                + held(0, 0, KINDS) + " and " + held(2, 0, KINDS) + ")");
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
            for (int look = 0; look < 4; look++) {
                boolean live = (look & 1) != 0;
                boolean signs = (look & 2) != 0;
                String state = EnergyCable.state(sides, live, signs);
                String name = state.substring(state.indexOf('_') + 1);
                BlockType type = cable.getBlockForState(state);
                boolean lit = live && sides != 0;
                boolean signed = signs && sides != 0;
                if (type == null
                    || !type.getCustomModel().equals(LOOKS + (signed ? "Cable_Flow_" : "Cable_") + name + ".blockymodel")
                    || !type.getHitboxType().equals("Circuitry_Cable_" + name)
                    || type.getCustomModelTexture()[0].getTexture().endsWith("/Cable_Live.png") != lit
                    || (signed
                        ? !SIGNS.equals(type.getCustomModelAnimation()) || type.getCustomModelAnimationSpeed() != 0 || !type.isLooping()
                        : type.getCustomModelAnimation() != null)
                    || EnergyCable.of(type) == null) {
                    wrong.add(state);
                } else if (!dropsOnly(type, CABLE)) {
                    lost.add(state);
                }
            }
        }
        test.expect(wrong.isEmpty(), "a cable has a look for every set of sides it can join, dark and lit, with signs and without " + wrong);
        test.expect(lost.isEmpty(), "and drops itself, whatever it looks like " + lost);
    }

    /** The models with signs have them on each side they join, and their animation shows the right ones of those. */
    private void checkSigns() {
        List<String> wrong = new ArrayList<>();
        for (int sides = 1; sides < EnergyCable.SIDE_SETS; sides++) {
            String state = EnergyCable.state(sides, false, true);
            Set<String> expected = new TreeSet<>();
            for (Direction side : Direction.ALL) {
                if ((sides & EnergyCable.bit(side)) != 0) {
                    for (String kind : SIGN_KINDS) {
                        expected.add(kind + LETTERS.charAt(side.ordinal()));
                    }
                }
            }
            Set<String> signs = new TreeSet<>();
            findSigns(asset(LOOKS + "Cable_" + state + ".blockymodel").get("nodes"), signs);
            if (!signs.equals(expected)) {
                wrong.add(state + " has " + signs);
            }
        }
        test.expect(wrong.isEmpty(), "a cable with signs has every kind on each side it joins, not to be seen at first " + wrong);

        BsonDocument tracks = asset(SIGNS).getDocument("nodeAnimations");
        // When each kind of sign is seen, on each side.
        List<List<BitSet>> seen = new ArrayList<>();
        for (Direction side : Direction.ALL) {
            List<BitSet> kinds = new ArrayList<>();
            for (String kind : SIGN_KINDS) {
                kinds.add(seen(tracks, kind + LETTERS.charAt(side.ordinal())));
            }
            seen.add(kinds);
        }
        wrong.clear();
        int sets = 0;
        for (int set = 0; set < EnergyCable.SIGN_SETS; set++) { // Each of six sides can have any kind of sign, or none.
            SideMode[] modes = new SideMode[Direction.ALL.length];
            int signs = 0;
            for (int i = 0, rest = set; i < modes.length; i++, rest /= SideMode.values().length) {
                modes[i] = SideMode.values()[rest % SideMode.values().length];
                signs += EnergyCable.sign(Direction.ALL[i], modes[i]);
            }
            int frame = (int) EnergyCable.frame(signs);
            boolean right = true;
            for (int i = 0; i < modes.length; i++) {
                for (int kind = 0; kind < SIGN_KINDS.size(); kind++) {
                    BitSet frames = seen.get(i).get(kind);
                    boolean shown = modes[i] == SideMode.values()[kind];
                    right &= frames.get(frame - 1) == shown && frames.get(frame) == shown && frames.get(frame + 1) == shown;
                }
            }
            sets++;
            if (!right) {
                wrong.add(List.of(modes).toString());
            }
        }
        test.expect(sets == 4096 && wrong.isEmpty(), "and shows the right ones, whatever the blocks it joins do (" + sets + " ways) " + wrong);
        test.expect(seen.stream().flatMap(List::stream).noneMatch(frames -> frames.get(0)), "and none until it's told which");
    }

    private static void findSigns(BsonValue nodes, Set<String> found) {
        for (BsonValue value : nodes.asArray()) {
            BsonDocument node = value.asDocument();
            String name = node.getString("name").getValue();
            if (SIGN_KINDS.stream().anyMatch(name::startsWith)) {
                found.add(node.getDocument("shape").getBoolean("visible").getValue() ? name + " to be seen at once" : name);
            }
            if (node.containsKey("children")) {
                findSigns(node.get("children"), found);
            }
        }
    }

    /** The frames an animation shows a node at. */
    private static BitSet seen(BsonDocument tracks, String node) {
        BitSet seen = new BitSet();
        for (BsonValue value : tracks.getDocument(node).getArray("shapeVisible")) {
            BsonDocument key = value.asDocument();
            // Until the next key, if any.
            seen.set(key.getNumber("time").intValue(), EnergyCable.SIGN_SETS * EnergyCable.SIGN_FRAMES, key.getBoolean("delta").getValue());
        }
        return seen;
    }

    /** One of Circuitry's models or animations. */
    private static BsonDocument asset(String path) {
        try (InputStream in = Battery.class.getResourceAsStream("/Common/" + path)) {
            if (in == null) {
                throw new IllegalStateException("there's no " + path);
            }
            return BsonDocument.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void checkLit() {
        expectState(1, 0, LINE, "Live_WE", "cables light up when energy goes through them");
        expectState(2, 1, LINE, "Live_D", "all those of the network");
    }

    /**
     * The game's own rules, which a player's game follows as a cable is placed, come to what the mod
     * makes of it. Only for cables that stand as players place them, and not beside the upper half
     * of a tall store: that's nothing to the game's rules, and is joined a tick later.
     */
    private void checkRules() {
        List<String> wrong = new ArrayList<>();
        int checked = 0;
        for (int x = ox - 2; x <= ox + 14; x++) {
            for (int y = oy - 2; y <= oy + 4; y++) {
                for (int z = oz - 2; z <= oz + SIDES + 2; z++) {
                    BlockType type = Blocks.type(world, x, y, z);
                    RotationTuple rotation = Blocks.rotation(world, x, y, z);
                    if (type == null || !CABLE.equals(Blocks.withoutState(type).getId()) || rotation.index() != RotationTuple.NONE_INDEX) {
                        continue;
                    }
                    checked++;
                    String ruled = ConnectedBlocksUtil
                        .getDesiredConnectedBlockType(world.getChunkStore(), new Vector3i(x, y, z), type, rotation.index(), new Vector3i(0, 1, 0), false)
                        .map(ConnectedBlocksUtil.ConnectedBlockResult::blockTypeKey)
                        .orElse("nothing");
                    if (!ruled.equals(type.getId())) {
                        wrong.add(type.getId() + " ruled " + ruled);
                    }
                }
            }
        }
        test.expect(checked >= 14 && wrong.isEmpty(), "the game's own rules join cables as the mod does (" + checked + " of them) " + wrong);
    }

    private void checkBroken() {
        expectState(1, 0, LINE, "Live_W", "a cable whose neighbour is broken lets go of it, still lit");
        expectState(3, 0, LINE, "Live_E", "and so does the one on the other side");
        expectState(2, 1, LINE, "Sides_None", "and the one over it, which nothing else joins");
        expectNetwork(1, 0, LINE, 1, 1, "what's left is a network on each side");
        test.expect(held(1, 0, LINE) == HOLDS && held(3, 0, LINE) == HOLDS && held(2, 1, LINE) == HOLDS,
            "each cable keeps what it held (" + held(1, 0, LINE) + ", " + held(3, 0, LINE) + " and " + held(2, 1, LINE) + ")");
        store(0, 0, LINE, 0);
        store(4, 0, LINE, 0);
        test.expect(into(1, 0, LINE, Direction.UP, 1000, false) == 1000 && stored(0, 0, LINE) == 1000 && stored(4, 0, LINE) == 0,
            "energy can't cross the gap (" + stored(0, 0, LINE) + " and " + stored(4, 0, LINE) + ")");
        test.expect(into(2, 1, LINE, Direction.UP, 1000, false) == 0, "and a full cable joined to nothing takes none");
        test.expect(stored(4, 0, KINDS) == 900 && held(0, 0, KINDS) == 0 && held(2, 0, KINDS) == 0,
            "what cables hold goes on to a store that has room (" + stored(4, 0, KINDS) + ")");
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
        long total = stored(0, 0, LINE) + stored(4, 0, LINE) + stored(2, 2, LINE);
        test.expect(total == 1000 + 3 * HOLDS && held(3, 0, LINE) == 0, "the stores get what the cables held (" + total + " in all)");
        store(0, 0, LINE, 0);
        store(4, 0, LINE, 0);
        store(2, 2, LINE, 0);
        test.expect(into(3, 0, LINE, Direction.UP, 3000, false) == 3000
                && stored(0, 0, LINE) == 1000 && stored(4, 0, LINE) == 1000 && stored(2, 2, LINE) == 1000,
            "which shares energy between its three stores");

        test.expect(Blocks.base(world, ox + 2, oy + 1, oz + TWO_HIGH) == BlockPos.pack(ox + 2, oy, oz + TWO_HIGH), "a tall store fills two block spaces");
        expectState(1, 0, TWO_HIGH, "Sides_UWE", "a cable joins a tall store put down beside it");
        expectState(1, 1, TWO_HIGH, "Sides_DE", "and so does one beside its upper half");
        expectNetwork(1, 0, TWO_HIGH, 2, 2, "which is one machine, however many cables join it");
        test.expect(into(1, 1, TWO_HIGH, Direction.UP, 1000, false) == 1000 && stored(0, 0, TWO_HIGH) == 500 && stored(2, 1, TWO_HIGH) == 500,
            "and gets one share of their energy (" + stored(0, 0, TWO_HIGH) + " and " + stored(2, 1, TWO_HIGH) + ")");
        test.expect(into(1, 1, TWO_HIGH, Direction.EAST, 1000, false) == 0 && stored(0, 0, TWO_HIGH) == 500 && stored(2, 0, TWO_HIGH) == 500,
            "it's known by its upper half, too, for a store that takes energy from them (" + stored(0, 0, TWO_HIGH) + " and " + stored(2, 0, TWO_HIGH) + ")");
    }

    private void checkMachineGone() {
        expectState(3, 0, LINE, "Live_W", "a cable lets go of a store that's broken");
        expectNetwork(3, 0, LINE, 4, 2, "and so does its network");
        expectState(1, 1, TWO_HIGH, "Live_D", "a cable lets go of a tall store's upper half when that's broken");
        expectNetwork(1, 1, TWO_HIGH, 2, 1, "and so does its network");
    }

    // --- placing ------------------------------------------------------------------------------

    /** One put down beside another, the way a player does it. */
    private void checkPlacedBeside() {
        expectState(0, 0, PLACED, "Sides_None", "a cable on its own is joined to nothing");
        test.expect(into(0, 0, PLACED, Direction.UP, 1000, false) == HOLDS && held(0, 0, PLACED) == HOLDS,
            "but takes 200 E, and holds it (" + held(0, 0, PLACED) + ")");
        placeAsPlayer(1, 0, PLACED);
        expectState(1, 0, PLACED, "Sides_W", "a cable is joined to the one it's placed beside at once, by the game's own rules");
        expectState(0, 0, PLACED, "Sides_E", "and that one to it");
    }

    private void checkKept() {
        test.expect(held(0, 0, PLACED) == HOLDS && held(1, 0, PLACED) == HOLDS, "a cable keeps its energy as the game reshapes it (" + held(1, 0, PLACED) + ")");
        expectState(0, 0, PLACED, "Live_E", "cables that hold energy are lit");
        expectState(1, 0, PLACED, "Live_W", "both of them");
        placeAsPlayer(2, 0, PLACED);
        expectState(1, 0, PLACED, "Live_WE", "and stay lit as another is placed beside one");
        expectState(2, 0, PLACED, "Sides_W", "which joins it");
    }

    private void checkCutUp() {
        EnergyNetworks.Network network = networks().network(ox, oy, oz + PLACED);
        test.expect(network != null && network.capacity() == 3 * HOLDS && network.energy() == HOLDS, "more cables hold more: 600 E for three");
        test.expect(into(2, 0, PLACED, Direction.EAST, 1000, false) == 2 * HOLDS && held(0, 0, PLACED) == 3 * HOLDS, "and fill up");
        place(1, 0, PLACED, "air");
    }

    // --- sides --------------------------------------------------------------------------------

    private void checkDefaultSides() {
        Map<String, Direction> seen = BatteryPage.sides(Direction.NORTH);
        test.expect(seen.get("FrontSide") == Direction.SOUTH && seen.get("BackSide") == Direction.NORTH
                && seen.get("RightSide") == Direction.EAST && seen.get("LeftSide") == Direction.WEST,
            "a battery's screen names its sides as someone looking north at it sees them " + seen);
        boolean all = true;
        for (Direction side : Direction.ALL) {
            EnergyStorage storage = EnergyLookup.find(world, ox + 2, oy, oz + SIDES, side);
            all &= sideOf(2, SIDES, side) == SideMode.IMPORT && storage != null && storage.canInsert() && !storage.canExtract()
                && storage.extract(1, true) == 0;
        }
        test.expect(all, "every side of a battery takes energy in until it's set otherwise");
        EnergyStorage battery = EnergyLookup.find(world, ox + 2, oy, oz + SIDES, null);
        for (int i = 0; i < 5; i++) {
            battery.insert(1000, false);
        }
        expectState(3, 0, SIDES, "Flow_UWE", "cables join batteries and machines");
        expectSigns(3, 0, SIDES, takes(Direction.UP) + takes(Direction.WEST) + takes(Direction.EAST), "with a sign at each, that energy goes in there");
        test.expect(BlockSides.energy(world, ox + 3, oy, oz + SIDES, Direction.UP) == null && BlockSides.energy(world, ox, oy, oz + LINE, Direction.UP) == null,
            "and neither a cable nor a block that doesn't say so has sides to set");
        test.expect(sideOf(1, DYNAMO, Direction.EAST) == SideMode.EXPORT, "a dynamo's sides give energy out");
        test.expect(BlockSides.nextEnergy(world, ox + 1, oy, oz + DYNAMO, Direction.UP) == SideMode.OFF
                && BlockSides.nextEnergy(world, ox + 1, oy, oz + DYNAMO, Direction.UP) == SideMode.EXPORT,
            "each can only be turned off, and on again: a dynamo takes none in");
    }

    /** By now the battery has had energy for a while, with all its sides set to import. */
    private void setToExport() {
        test.expect(stored(2, 0, SIDES) == 5000 && stored(4, 0, SIDES) == 0 && stored(3, 1, SIDES) == 0,
            "a battery with no side set to export gives nothing out (" + stored(2, 0, SIDES) + ")");
        test.expect(use(2, SIDES, Direction.EAST, 0.5, 0, 0) == SideMode.EXPORT && sideOf(2, SIDES, Direction.EAST) == SideMode.EXPORT
                && sideOf(2, SIDES, Direction.WEST) == SideMode.IMPORT,
            "a wrench sets the side it's used on to export, and no other");
    }

    private void checkExported() {
        test.expect(stored(2, 0, SIDES) == 0 && stored(3, 1, SIDES) == 300 && stored(4, 0, SIDES) == 4700,
            "the battery's energy goes out by that side, to a machine and then another battery (" + stored(2, 0, SIDES) + ", " + stored(3, 1, SIDES) + " and "
                + stored(4, 0, SIDES) + ")");
        expectState(3, 0, SIDES, "LiveFlow_UWE", "and lights the cable on the way");
        expectSigns(3, 0, SIDES, takes(Direction.UP) + gives(Direction.WEST) + takes(Direction.EAST), "which shows that it comes out there");
        Battery from = Batteries.at(world, ox + 2, oy, oz + SIDES);
        Battery to = Batteries.at(world, ox + 4, oy, oz + SIDES);
        test.expect(from.outPerTick() == 166.7f && to.inPerTick() == 156.7f && to.outPerTick() == 0,
            "the batteries tell how much went out of one and into the other each tick, in the last second (" + from.outPerTick() + " and " + to.inPerTick() + ")");
        List<String> lines = Inspector.inspect(world, ox + 2, oy, oz + SIDES);
        test.expect(lines.equals(List.of("Energy: 0 / 100,000 E", "Import: bottom, top, north, south, west", "Export: east")),
            "the probe tells what a battery's sides do " + lines);
        test.expect(use(3, SIDES, Direction.UP, -0.3, 0.1, 0) == SideMode.BOTH && sideOf(2, SIDES, Direction.EAST) == SideMode.BOTH,
            "a wrench used on a cable's end sets the side it runs to: next, to in and out");
        test.expect(use(3, SIDES, Direction.UP, -0.3, 0.1, 0) == SideMode.OFF && sideOf(2, SIDES, Direction.EAST) == SideMode.OFF, "and then to off");
        test.expect(sideOf(4, SIDES, Direction.WEST) == SideMode.IMPORT, "and not the one at its other end");
        test.expect(EnergyLookup.find(world, ox + 2, oy, oz + SIDES, Direction.EAST) == null, "no energy goes through a side that's off");
        test.expect(use(2, LINE + 1, Direction.UP, 0, 0.5, 0) == null && use(3, LINE, Direction.UP, 0, 0.1, 0) == null,
            "a wrench does nothing to a chest, nor to a cable beside nothing with sides to set");
    }

    private void checkOff() {
        expectState(3, 0, SIDES, "LiveFlow_UE", "a cable lets go of a side that's off");
        expectSigns(3, 0, SIDES, takes(Direction.UP) + takes(Direction.EAST), "and has no sign there");
        walks = networks().walkCount();
    }

    private void checkStillOff() {
        expectState(3, 0, SIDES, "LiveFlow_UE", "and stays so");
        test.expect(use(3, SIDES, Direction.UP, -0.1, 0.1, 0) == SideMode.IMPORT, "a wrench used there again sets it back to import");
        test.expect(BlockSides.nextEnergy(world, ox + 4, oy, oz + SIDES, Direction.WEST) == SideMode.EXPORT, "the other battery is set to export");
    }

    private void checkImported() {
        expectState(3, 0, SIDES, "LiveFlow_UWE", "a cable joins a side again that was off");
        expectSigns(3, 0, SIDES, takes(Direction.UP) + takes(Direction.WEST) + gives(Direction.EAST), "and its signs show what both batteries do now");
        test.expect(stored(2, 0, SIDES) == 4700 && stored(4, 0, SIDES) == 0,
            "and the energy goes back the other way (" + stored(2, 0, SIDES) + " and " + stored(4, 0, SIDES) + ")");
    }

    /** A battery placed before batteries had sides to set; and one that's turned. */
    private void checkOldBattery() {
        Ref<ChunkStore> entity = BlockModule.getBlockEntity(world, ox + 8, oy, oz + SIDES);
        world.getChunkStore().getStore().removeComponent(entity, BlockSides.getComponentType());
        test.expect(sideOf(8, SIDES, Direction.WEST) == SideMode.IMPORT, "an older battery's sides are as a new one's");
        test.expect(BlockSides.nextEnergy(world, ox + 8, oy, oz + SIDES, Direction.WEST) == SideMode.EXPORT
                && BlockEntities.get(BlockSides.getComponentType(), world, ox + 8, oy, oz + SIDES) != null,
            "and can be set, which gives it sides of its own");
        int exports = 0;
        for (Direction side : Direction.ALL) {
            exports += sideOf(8, SIDES, side) == SideMode.EXPORT ? 1 : 0;
        }
        test.expect(sideOf(8, SIDES, Direction.WEST) == SideMode.EXPORT && exports == 1, "the side that's set is the one facing that way, though it's turned");

        BsonDocument saved = BlockSides.CODEC.encode(BlockEntities.get(BlockSides.getComponentType(), world, ox + 8, oy, oz + SIDES)).asDocument();
        test.expect(saved.getDocument("Energy").size() == 6 && saved.toJson().split("Export", -1).length == 2
                && saved.equals(BlockSides.CODEC.encode(BlockSides.CODEC.decode(saved))),
            "and the sides are saved with the battery " + saved.toJson());
        EnergyCable cable = BlockEntities.get(EnergyCable.getComponentType(), world, ox, oy, oz + PLACED);
        saved = EnergyCable.CODEC.encode(cable).asDocument();
        test.expect(saved.getInt64("Energy").getValue() == HOLDS && saved.equals(EnergyCable.CODEC.encode(EnergyCable.CODEC.decode(saved))),
            "and a cable's energy with the cable " + saved.toJson());
    }

    /** Where someone points on a block, by their line of sight. */
    private void checkPointing() {
        BlockHit side = hit(2, SIDES, new Vector3d(-3, 0.2, 0.1), new Vector3d(1, 0, 0));
        double window = 12.0 / 32;
        test.expect(side.face() == Direction.WEST && near(side.x(), -window) && near(side.y(), 0.2) && near(side.z(), 0.1),
            "someone looking east points at the west battery window " + side);
        BlockHit top = hit(2, SIDES, new Vector3d(0.2, 3, -0.3), new Vector3d(0, -1, 0));
        test.expect(top.face() == Direction.UP && near(top.x(), 0.2) && near(top.y(), 28.0 / 32 - .5)
            && near(top.z(), -.3), "and looking down, at the battery crown " + top);
        double far = Math.sqrt(0.5);
        BlockHit slant = hit(2, SIDES, new Vector3d(0.1, 2, 2.2), new Vector3d(0, -far, -far));
        test.expect(slant.face() == Direction.SOUTH && near(slant.z(), window) && near(slant.y(), window - .2),
            "a slanting ray meets the inset window below the crown " + slant);
        BlockHit arm = hit(3, SIDES, new Vector3d(0.4, 3, 0), new Vector3d(0, -1, 0));
        test.expect(arm.face() == Direction.UP && near(arm.x(), 0.4) && arm.y() > 0.1 && arm.y() < 0.2, "on a cable, at the arm they see " + arm);
        BlockHit miss = hit(2, SIDES, new Vector3d(0, 0, 3), new Vector3d(0, 0, 1));
        test.expect(miss.face() == Direction.NORTH, "and looking past one, at the side toward them " + miss);
    }

    // Three isolated, double-ended runs. The cable, the two machines and the outside world
    // deliberately disagree on which way is up. One more run has an export-only machine.
    private static final Direction[] AXES = {Direction.EAST, Direction.UP, Direction.SOUTH};
    private static final SideMode[] CYCLE = {SideMode.IMPORT, SideMode.EXPORT, SideMode.BOTH, SideMode.OFF};
    private static final String ADVANCED = "Circuitry_Advanced_Cable";
    // The large generator screen test occupies the lower level at the east end of this row.
    private static final int WRENCH_Y = 3;

    private void buildWrenchRuns() {
        for (Direction axis : AXES) {
            int z = oz + KINDS + 4 * axis.axis();
            test.place(ox + BROKEN, oy + WRENCH_Y, z, axis == Direction.UP ? CABLE : ADVANCED, axis.opposite());
            for (Direction end : List.of(axis, axis.opposite())) {
                test.place(ox + BROKEN + end.dx, oy + WRENCH_Y + end.dy, z + end.dz, BATTERY, end);
            }
        }
        test.place(ox + 14, oy + 1, oz + PLACED, "Kinetic_Dynamo", Direction.WEST);
        place(15, 1, PLACED, ADVANCED);
    }

    private void checkWrenchRuns(int phase) {
        for (Direction axis : AXES) {
            int z = KINDS + 4 * axis.axis();
            Vector3i cable = new Vector3i(ox + BROKEN, oy + WRENCH_Y, oz + z);
            Direction selected = phase < 4 ? axis : axis.opposite();
            SideMode current = CYCLE[phase % 4];
            int signs = 0;
            for (Direction end : List.of(selected, selected.opposite())) {
                SideMode expected = end == selected ? current : SideMode.IMPORT;
                int x = cable.x + end.dx, y = cable.y + end.dy, at = cable.z + end.dz;
                Direction socket = end.opposite();
                EnergyStorage port = EnergyLookup.find(world, x, y, at, socket);
                boolean physical = port == null ? expected == SideMode.OFF
                    : port.canInsert() == expected.in() && port.canExtract() == expected.out();
                for (Direction face : Direction.ALL) {
                    physical &= BlockSides.energy(world, x, y, at, face) == (face == socket ? expected : SideMode.IMPORT);
                }
                test.expect(physical, "wrench phase " + phase + " preserves every other port at " + end + ", expects " + expected);
                signs += EnergyCable.sign(localEnd(cable, end), expected);
            }
            expectSigns(BROKEN, WRENCH_Y, z, signs, "rotated cable shows both independent port roles on " + axis + " at " + phase);
            expectNetwork(BROKEN, WRENCH_Y, z, 1, current == SideMode.OFF ? 1 : 2, "disconnect only the chosen end on " + axis);
            if (phase < 8) {
                SideMode next = CYCLE[(phase + 1) % 4];
                boolean direct = phase == 1 || phase == 4 || phase == 6;
                SideMode got = wrenchEnd(cable, selected, direct, current == SideMode.OFF);
                test.expect(got == next, "wrench " + (direct ? "machine face " : "cable end ") + selected
                    + " from " + current + " to " + next + ", got " + got);
            }
        }
        if (phase <= 4) {
            Vector3i cable = new Vector3i(ox + 15, oy + 1, oz + PLACED);
            boolean open = phase % 2 == 0;
            expectSigns(15, 1, PLACED, open ? gives(Direction.WEST) : 0, "isolated output ring at step " + phase);
            expectNetwork(15, 1, PLACED, 1, open ? 1 : 0, "output-only cable retracts and rejoins at step " + phase);
            if (phase < 4) {
                SideMode got = wrenchEnd(cable, Direction.WEST, phase == 1 || phase == 2, !open);
                test.expect(got == (open ? SideMode.OFF : SideMode.EXPORT), "only off and export are possible, got " + got);
            }
        }
    }

    private Direction localEnd(Vector3i cable, Direction end) {
        var rotation = Blocks.rotation(world, cable.x, cable.y, cable.z);
        for (Direction local : Direction.ALL) {
            if (Direction.of(Blocks.rotate(rotation, local.dx, local.dy, local.dz)) == end) return local;
        }
        throw new IllegalStateException("Missing cable end " + end);
    }

    private SideMode wrenchEnd(Vector3i cable, Direction end, boolean direct, boolean retracted) {
        if (direct) {
            return WrenchInteraction.use(world, cable.x + end.dx, cable.y + end.dy, cable.z + end.dz,
                new BlockHit(end.opposite(), -.5 * end.dx, -.5 * end.dy, -.5 * end.dz));
        }
        // Look across the arm. Once it retracts, target its half of the remaining hub.
        Direction view = end.dy == 0 ? Direction.UP : Direction.SOUTH;
        double aim = retracted ? .0625 : .375;
        Vector3d eye = new Vector3d(cable).add(.5, .5, .5)
            .add(aim * end.dx + 2 * view.dx, aim * end.dy + 2 * view.dy, aim * end.dz + 2 * view.dz);
        BlockHit hit = BlockHit.of(world, cable, eye, new Vector3d(-view.dx, -view.dy, -view.dz));
        test.expect(hit.face() == view && near(hit.x() * end.dx + hit.y() * end.dy + hit.z() * end.dz, aim),
            "right click reaches " + end + (retracted ? " half of hub " : " arm ") + hit);
        return WrenchInteraction.use(world, cable.x, cable.y, cable.z, hit);
    }

    // --- sharing energy -------------------------------------------------------------------------

    /** Sets the sides of batteries that face each other to let energy in and out, and gives the first of each two some. */
    private void link() {
        for (int[] pair : new int[][] {{4, SHARED}, {1, KINDS}, {3, TWO_HIGH}}) {
            int z = oz + pair[1];
            BlockSides.setEnergy(world, ox + LINKED, oy, z, Direction.EAST, SideMode.BOTH);
            BlockSides.setEnergy(world, ox + LINKED + pair[0], oy, z, Direction.WEST, SideMode.BOTH);
        }
        charge(0, SHARED, 5_000);
        charge(0, KINDS, 1_001);
        charge(0, TWO_HIGH, 1_000);
    }

    private void checkLinked() {
        EnergyStorage side = EnergyLookup.find(world, ox + LINKED, oy, oz + SHARED, Direction.EAST);
        test.expect(side != null && side.canInsert() && side.canExtract(), "energy goes both in and out of a side that's set to");
        test.expect(charge(0, SHARED) == 2_500 && charge(4, SHARED) == 2_500,
            "two batteries joined by such sides share what one had (" + charge(0, SHARED) + " and " + charge(4, SHARED) + ")");
        expectState(LINKED + 2, 0, SHARED, "Live_WE", "by cables that are lit");
        expectState(LINKED + 1, 0, SHARED, "LiveFlow_WE", "all of them");
        expectSigns(LINKED + 1, 0, SHARED, both(Direction.WEST), "with a sign at one, that energy goes both ways");
        expectSigns(LINKED + 3, 0, SHARED, both(Direction.EAST), "and at the other");
        test.expect(charge(0, KINDS) == 501 && charge(1, KINDS) == 500,
            "and so do two that touch (" + charge(0, KINDS) + " and " + charge(1, KINDS) + ")");
        test.expect(charge(0, TWO_HIGH) == 1_000 && charge(3, TWO_HIGH) == 0,
            "but not over two kinds of cable: they'd pass it back and forth (" + charge(0, TWO_HIGH) + " and " + charge(3, TWO_HIGH) + ")");
        List<String> lines = Inspector.inspect(world, ox + LINKED + 2, oy, oz + SHARED);
        test.expect(lines.size() == 5 && lines.get(2).equals("Shared: 5,000 / 200,000 E")
                && lines.getLast().equals("Cable limit: 25,000 E per transfer"),
            "the probe tells what they share and the cable limit " + lines);
        lines = Inspector.inspect(world, ox + LINKED, oy, oz + SHARED);
        test.expect(lines.contains("In and out: east"), "and which sides do " + lines);

        test.expect(into(LINKED + 2, 0, SHARED, Direction.UP, 1_011, true) == 1_011 && charge(0, SHARED) == 2_500, "energy put in on the way is for both");
        test.expect(into(LINKED + 2, 0, SHARED, Direction.UP, 1_011, false) == 1_011 && charge(0, SHARED) + charge(4, SHARED) == 6_011
                && Math.abs(charge(0, SHARED) - charge(4, SHARED)) == 1,
            "evenly (" + charge(0, SHARED) + " and " + charge(4, SHARED) + ")");
        charge(0, SHARED, 5_011);
        charge(4, SHARED, 1_000);
        test.expect(into(LINKED + 2, 0, SHARED, Direction.UP, 1_000, false) == 1_000 && charge(0, SHARED) == 5_011 && charge(4, SHARED) == 2_000,
            "or to the emptier first (" + charge(0, SHARED) + " and " + charge(4, SHARED) + ")");
        charge(4, SHARED, 1_000);
        place(LINKED + 2, 1, SHARED, MACHINE);
    }

    /** By now a machine has been put on the cables between them. */
    private void checkFed() {
        test.expect(stored(LINKED + 2, 1, SHARED) == 300 && charge(0, SHARED) + charge(4, SHARED) == 5_711 && Math.abs(charge(0, SHARED) - charge(4, SHARED)) <= 1,
            "a machine on the way gets what it needs, from both (" + stored(LINKED + 2, 1, SHARED) + ", and " + charge(0, SHARED) + " and " + charge(4, SHARED) + ")");
        place(LINKED + 2, 0, SHARED + 1, BATTERY);
    }

    /** By now so has another battery, which only takes energy in. */
    private void checkTaken() {
        test.expect(charge(2, SHARED + 1) == 5_711 && charge(0, SHARED) == 0 && charge(4, SHARED) == 0,
            "a battery on the way that's set to import takes all they have (" + charge(2, SHARED + 1) + ", and " + charge(0, SHARED) + " and " + charge(4, SHARED) + ")");
        BlockSides.setEnergy(world, ox + LINKED + 2, oy, oz + SHARED + 1, Direction.NORTH, SideMode.BOTH);
    }

    private void checkAllLinked() {
        long least = Math.min(charge(2, SHARED + 1), Math.min(charge(0, SHARED), charge(4, SHARED)));
        long most = Math.max(charge(2, SHARED + 1), Math.max(charge(0, SHARED), charge(4, SHARED)));
        shared = charge(0, SHARED) + charge(4, SHARED) + charge(2, SHARED + 1);
        test.expect(shared == 5_711 && most - least <= 1, "until it's set to in and out, and shares it too (" + least + " to " + most + ")");
    }

    /** Long after anything changed. */
    private void checkEven() {
        Battery first = Batteries.at(world, ox + LINKED, oy, oz + SHARED);
        Battery last = Batteries.at(world, ox + LINKED + 4, oy, oz + SHARED);
        Battery touching = Batteries.at(world, ox + LINKED, oy, oz + KINDS);
        test.expect(charge(0, SHARED) + charge(4, SHARED) + charge(2, SHARED + 1) == shared, "none is lost (" + shared + ")");
        test.expect(first.inPerTick() == 0 && first.outPerTick() == 0 && last.inPerTick() == 0 && last.outPerTick() == 0
                && touching.inPerTick() == 0 && touching.outPerTick() == 0,
            "and once they're even, none goes to and fro (" + first.inPerTick() + ", " + first.outPerTick() + ", " + last.inPerTick() + ", " + last.outPerTick() + ", "
                + touching.inPerTick() + " and " + touching.outPerTick() + ")");
        expectState(LINKED + 1, 0, SHARED, "LiveFlow_WE", "but the cables stay lit, as there's some to be had");
        charge(0, SHARED, 0);
        charge(4, SHARED, 0);
        Batteries.at(world, ox + LINKED + 2, oy, oz + SHARED + 1).setEnergy(0);
    }

    private void checkEmptied() {
        expectState(LINKED + 1, 0, SHARED, "Flow_WE", "until they're all empty");
    }

    /** What one of the batteries that share holds. */
    private long charge(int x, int z) {
        return Batteries.at(world, ox + LINKED + x, oy, oz + z).getAmount();
    }

    private void charge(int x, int z, long energy) {
        Batteries.at(world, ox + LINKED + x, oy, oz + z).setEnergy(energy);
    }

    // --- breaking batteries ---------------------------------------------------------------------

    private void breakBatteries() {
        EnergyStorage battery = EnergyLookup.find(world, ox + BROKEN, oy, oz + LINE, null);
        for (int i = 0; i < 45; i++) {
            battery.insert(1000, false);
        }
        breakBattery(LINE);
        breakBattery(DYNAMO);
        test.expect(Batteries.at(world, ox + BROKEN, oy, oz + LINE) == null && Batteries.at(world, ox + BROKEN, oy, oz + DYNAMO) == null,
            "two batteries are broken, one with 45,000 E in it");
    }

    /** Breaks a battery as the game does one whose support is gone. */
    private void breakBattery(int z) {
        Vector3i at = new Vector3i(ox + BROKEN, oy, oz + z);
        BlockType type = Blocks.type(world, at.x, at.y, at.z);
        BlockBreakingDropType drops = type.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(
            at, type, 0, drops.getQuantity(), drops.getItemId(), drops.getDropListId(), 0,
            Blocks.sectionRef(world, at.x, at.y, at.z), world.getEntityStore().getStore(), world.getChunkStore().getStore());
    }

    /** Picks up what lies round a battery that was broken, and returns the batteries: something from elsewhere may have flown there. */
    private List<ItemStack> dropped(int z) {
        List<ItemStack> found = new ArrayList<>();
        DroppedItems.collect(world, new Vector3d(ox + BROKEN - 2, oy - 30, oz + z - 1), new Vector3d(ox + BROKEN + 3, oy + 4, oz + z + 2), new ItemPort() {
            @Override
            public int insert(@Nonnull ItemStack stack, boolean simulate) {
                found.add(stack);
                return stack.getQuantity();
            }

            @Override
            public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return null;
            }
        });
        found.removeIf(stack -> !stack.getItemId().equals(BATTERY));
        return found;
    }

    private void checkDropped() {
        List<ItemStack> empty = dropped(DYNAMO);
        test.expect(empty.equals(List.of(new ItemStack(BATTERY))), "an empty battery drops as a new one " + empty);
        List<ItemStack> charged = dropped(LINE);
        boolean one = charged.size() == 1 && charged.getFirst().getItemId().equals(BATTERY) && charged.getFirst().getQuantity() == 1;
        if (!test.expect(one && ItemEnergy.get(charged.getFirst()) == 45_000, "a battery with energy drops as one that holds it " + charged)) {
            return;
        }
        kept = charged.getFirst();
        ItemMetadataValidation.requireValid(kept.getMetadata());
        test.expect(kept.equals(ItemStack.CODEC.decode(ItemStack.CODEC.encode(kept))), "which is saved with it " + kept.getMetadata().toJson());
        ItemStack fuller = ItemEnergy.with(new ItemStack(BATTERY), 46_000, 100_000);
        test.expect(kept.isStackableWith(ItemEnergy.with(new ItemStack(BATTERY), 45_000, 100_000)) && !kept.isStackableWith(fuller) && !kept.isStackableWith(new ItemStack(BATTERY)),
            "it stacks with those that hold the same, and no others");
        String tooltip = kept.getDisplayDescription().getMessageId();
        test.expect("circuitry.items.Circuitry_Battery.name".equals(kept.getDisplayName().getMessageId()) && "infinite.energy.held".equals(tooltip)
                && I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, tooltip) != null,
            "its tooltip calls it a battery, and says what it holds (" + kept.getDisplayName().getMessageId() + " and " + tooltip + ")");
    }

    /** Both batteries are placed again from the one that holds energy; but a player isn't let place the second. */
    private void placeBack() {
        PlaceBlockEvent event = placing(LINE);
        KeepEnergy.place(world, event);
        PlaceBlockEvent refused = placing(DYNAMO);
        KeepEnergy.place(world, refused);
        refused.setCancelled(true);
        place(BROKEN, 0, LINE, BATTERY);
        place(BROKEN, 0, DYNAMO, BATTERY);
        KeepEnergy.place(world, placing(LINE)); // where there's a battery already
    }

    private PlaceBlockEvent placing(int z) {
        return new PlaceBlockEvent(null, kept, new Vector3i(ox + BROKEN, oy, oz + z), RotationTuple.NONE);
    }

    private void checkPlacedBack() {
        test.expect(stored(BROKEN, 0, LINE) == 45_000, "placed again, it has its energy back, once (" + stored(BROKEN, 0, LINE) + ")");
        expectState(BROKEN, 0, LINE, "Charge_4", "and shows it");
        test.expect(Batteries.at(world, ox + BROKEN, oy, oz + LINE).inPerTick() == 0, "but doesn't say that's going in");
        test.expect(stored(BROKEN, 0, DYNAMO) == 0, "and one that wasn't to be placed has none (" + stored(BROKEN, 0, DYNAMO) + ")");
    }

    // --- going on ------------------------------------------------------------------------------

    /** By now the dynamo's network has carried energy, without a break, for longer than it's measured over. */
    private void startMeasuring() {
        test.expect(held(0, 0, PLACED) == HOLDS && held(2, 0, PLACED) == HOLDS,
            "cables keep their own share of what they held when one between them is broken (" + held(0, 0, PLACED) + " and " + held(2, 0, PLACED) + ")");
        walks = networks().walkCount();
        charge = stored(3, 2, DYNAMO);
        expectState(2, 0, DYNAMO, "LiveFlow_WE", "cables from a dynamo to a battery are lit while it charges");
        expectState(3, 0, DYNAMO, "Live_UW", "round the corner");
        expectState(3, 1, DYNAMO, "LiveFlow_DU", "and up to the battery");
        expectSigns(2, 0, DYNAMO, gives(Direction.WEST), "a sign shows that energy comes out of the dynamo");
        expectSigns(3, 0, DYNAMO, 0, "there's none between cables");
        expectSigns(3, 1, DYNAMO, takes(Direction.UP), "and one that it goes into the battery");
        List<String> lines = Inspector.inspect(world, ox + 2, oy, oz + DYNAMO);
        test.expect(lines.equals(List.of("Energy: 0 / 600 E", "Network: 3 cables, joining 2 machines", "Carrying: 8 E per tick",
                "Cable limit: 25,000 E per transfer")),
            "the probe tells what a cable's network holds and carries " + lines);
    }

    /** Then the battery's filled to the top. */
    private void checkCharged() {
        long gained = stored(3, 2, DYNAMO) - charge;
        test.expect(gained == 20 * 8, "a battery gets all that a dynamo makes, through cables: 160 E in 20 ticks (" + gained + ")");
        long walked = networks().walkCount() - walks;
        test.expect(walked == 0, "cables aren't worked out again while nothing changes (" + walked + ")");
        EnergyStorage battery = EnergyLookup.find(world, ox + 3, oy + 2, oz + DYNAMO, null);
        for (int i = 0; i < 100; i++) {
            battery.insert(1000, false);
        }
        test.expect(battery.getAmount() == battery.getCapacity(), "the battery is full (" + battery.getAmount() + ")");
    }

    /** Long after any energy reached the battery. */
    private void checkFull() {
        held = held(2, 0, DYNAMO);
        test.expect(held == 40 * 8, "with the battery full, the cables hold what the dynamo makes (" + held + ")");
        expectState(2, 0, DYNAMO, "LiveFlow_WE", "and stay lit");
        expectState(3, 1, DYNAMO, "LiveFlow_DU", "all the way to the battery");
        List<String> lines = Inspector.inspect(world, ox + 2, oy, oz + DYNAMO);
        test.expect(lines.equals(List.of("Energy: 320 / 600 E", "Network: 3 cables, joining 2 machines", "Carrying: nothing",
                "Cable limit: 25,000 E per transfer")), "and the probe says so " + lines);
        test.place(ox, oy, oz + DYNAMO, "air", Direction.UP);
    }

    /** Long after the dynamo stopped. Then some of the battery's energy is used. */
    private void checkHeld() {
        held = held(2, 0, DYNAMO);
        test.expect(held >= 40 * 8, "the cables still hold it once the dynamo stops (" + held + ")");
        expectState(2, 0, DYNAMO, "LiveFlow_WE", "and are still lit");
        long taken = EnergyLookup.find(world, ox + 3, oy + 2, oz + DYNAMO, null).extract(1000, false);
        test.expect(taken == 1000, "some of the battery's energy is used (" + taken + ")");
    }

    private void checkDark() {
        test.expect(held(2, 0, DYNAMO) == 0 && stored(3, 2, DYNAMO) == 99_000 + held,
            "the battery gets what the cables held as soon as it has room (" + stored(3, 2, DYNAMO) + ")");
        expectState(2, 0, DYNAMO, "Flow_WE", "and they go dark, with none left");
        expectState(3, 1, DYNAMO, "Flow_DU", "all along the line");
        expectState(1, 0, LINE, "Sides_WE", "and others, long since still");
        expectSigns(2, 0, DYNAMO, gives(Direction.WEST), "but keep their signs");
        List<String> lines = Inspector.inspect(world, ox + 3, oy + 1, oz + DYNAMO);
        test.expect(lines.equals(List.of("Energy: 0 / 600 E", "Network: 3 cables, joining 2 machines", "Carrying: nothing",
                "Cable limit: 25,000 E per transfer")), "and the probe says so " + lines);
        place(3, 2, DYNAMO, "air");
        place(2, 0, DYNAMO, "air");
        BlockFrames.of(world).hold(ox + FAR, oy, oz, 10);
    }

    private void checkSignsGone() {
        expectState(3, 1, DYNAMO, "Sides_D", "a cable lets go of a battery that's broken");
        expectSigns(3, 1, DYNAMO, 0, "and has no sign there");
        expectSigns(2, 0, DYNAMO, 0, "nor is there anything left of the one on a cable that's broken");
        test.expect(BlockFrames.of(world).frame(ox + FAR, oy, oz) == -1 && Blocks.sectionRef(world, ox + FAR, oy, oz) == null,
            "a block isn't held where the world isn't loaded, nor is it loaded for that");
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

    /** Puts a cable down as the game does for a player: by its rules for what it joins. */
    private void placeAsPlayer(int x, int y, int z) {
        place(x, y, z, CABLE);
        int wx = ox + x;
        int wy = oy + y;
        int wz = oz + z;
        ConnectedBlocksUtil.setConnectedBlockAndNotifyNeighbors(
            world.getChunkStore(), BlockType.getAssetMap().getIndex(CABLE), RotationTuple.NONE, new Vector3i(0, 1, 0), new Vector3i(wx, wy, wz),
            Blocks.sectionRef(world, wx, wy, wz), Blocks.section(world, wx, wy, wz));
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

    /** What the cables of a network hold. */
    private long held(int x, int y, int z) {
        EnergyNetworks.Network network = networks().network(ox + x, oy + y, oz + z);
        return network == null ? -1 : network.energy();
    }

    private void store(int x, int y, int z, long energy) {
        TestStorage storage = BlockEntities.get(TestStorage.type, world, ox + x, oy + y, oz + z);
        if (storage == null) {
            test.fail("there's no store at " + x + " " + y + " " + z);
        } else {
            storage.energy = energy;
        }
    }

    private SideMode sideOf(int x, int z, Direction side) {
        return BlockSides.energy(world, ox + x, oy, oz + z, side);
    }

    /** Uses a wrench on a block, pointing at this side of it, and there from its middle. */
    private SideMode use(int x, int z, Direction face, double hitX, double hitY, double hitZ) {
        return WrenchInteraction.use(world, ox + x, oy, oz + z, new BlockHit(face, hitX, hitY, hitZ));
    }

    /** Where someone points on a block, their eye there from its middle. */
    private BlockHit hit(int x, int z, Vector3d eye, Vector3d look) {
        Vector3i block = new Vector3i(ox + x, oy, oz + z);
        return BlockHit.of(world, block, eye.add(block.x + 0.5, block.y + 0.5, block.z + 0.5), look);
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1.0e-4;
    }

    private void expectState(int x, int y, int z, String expected, String what) {
        String actual = Blocks.state(world, ox + x, oy + y, oz + z);
        test.expect(expected.equals(actual), what + " (" + actual + ")");
    }

    /** The sign on a cable's end for a block that takes energy in there. */
    private static int takes(Direction side) {
        return EnergyCable.sign(side, SideMode.IMPORT);
    }

    /** And for one that gives it out. */
    private static int gives(Direction side) {
        return EnergyCable.sign(side, SideMode.EXPORT);
    }

    /** And for one that does both. */
    private static int both(Direction side) {
        return EnergyCable.sign(side, SideMode.BOTH);
    }

    /** Expects a cable to show these signs, or to have none if that's 0. */
    private void expectSigns(int x, int y, int z, int signs, String what) {
        float frame = BlockFrames.of(world).frame(ox + x, oy + y, oz + z);
        OptionalDouble speed = BlockAnimationModule.get().getBlockAnimationSpeedOverride(world.getChunkStore(), ox + x, oy + y, oz + z);
        test.expect(signs == 0 ? frame == -1 : frame == EnergyCable.frame(signs) && speed.isPresent() && speed.getAsDouble() == 0,
            what + " (frame " + frame + ", speed " + speed + ")");
    }

    private void expectNetwork(int x, int y, int z, int cables, int machines, String what) {
        EnergyNetworks.Network network = networks().network(ox + x, oy + y, oz + z);
        test.expect(network != null && network.size() == cables && network.joined() == machines,
            what + " (" + (network == null ? "none" : network.size() + " cables, joining " + network.joined()) + ")");
    }
}
