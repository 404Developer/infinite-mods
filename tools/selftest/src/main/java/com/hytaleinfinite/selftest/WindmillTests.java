package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticShape;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.power.Windmills;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Windmills: bearings facing up, each with its sails flat on the plane over it, in a layer of their
 * own between the mixers and the fans' floor. One has a cross of seventeen sails; one five, too
 * few; one none; one a long row of twelve; one eight bare frames; and one eight sails with
 * a stone where they'd turn.
 */
final class WindmillTests {
    private static final String BEARING = "Kinetic_Windmill_Bearing";
    private static final String SAIL = "Kinetic_Sail";
    private static final String FRAME = "Kinetic_Sail_Frame";
    private static final String STONE = "Rock_Stone";
    private static final String GRASS = "Plant_Grass_Lush";
    private static final String MESSAGES = "kinetic.windmill.";
    private static final String CONNECT = "Connect";
    /** The longest a windmill here may take to start, in ticks. */
    private static final int STARTING = 60;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int y;
    private final int oz;
    /** Where the sails are: on the plane over the bearings. */
    private final int sy;
    private final Vector3i main;
    private final Vector3i few;
    private final Vector3i none;
    private final Vector3i far;
    private final Vector3i frames;
    private final Vector3i crowded;
    /** Where the stone is that's in the way of the crowded windmill's sails. */
    private final Vector3i stone;
    private final List<Vector3i> mainSails = new ArrayList<>();
    private final List<Vector3i> frameSails = new ArrayList<>();
    private final List<Vector3i> crowdedSails = new ArrayList<>();

    WindmillTests(SelfTest test, World world, int ox, int y, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.y = y;
        this.oz = oz;
        sy = y + 1;
        main = new Vector3i(ox + 8, y, oz + 8);
        few = new Vector3i(ox + 20, y, oz + 4);
        none = new Vector3i(ox + 26, y, oz + 4);
        far = new Vector3i(ox + 16, y + 3, oz + 16);
        frames = new Vector3i(ox + 20, y, oz + 22);
        crowded = new Vector3i(ox + 27, y, oz + 11);
        stone = new Vector3i(crowded.x + 2, sy, crowded.z);
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        KineticNetworks networks = KineticNetworks.of(world);
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 2, () -> {
            start();
            test.later(2, this::checkStarting);
            // Its networks turn it a moment after it takes its sails up.
            test.when(() -> carries(main) && carries(frames), STARTING, () -> test.later(3, () -> {
                checkTurning();
                reverse();
                test.later(3, () -> {
                    checkReversed();
                    breakSails();
                    test.when(() -> networks.speed(main.x, main.y, main.z) == 1, 50, () -> {
                        checkFewer();
                        stop();
                        test.later(3, this::checkStopped);
                    });
                });
                test.later(2, () -> {
                    breakBearing();
                    test.later(3, this::checkBearingGone);
                });
            }));
        });
        test.step(from + 4, this::startCrowded);
        return from + 220;
    }

    private boolean carries(Vector3i bearing) {
        return KineticNetworks.of(world).carrying(bearing.x, bearing.y, bearing.z) != null;
    }

    /** Takes away everything the last run left, the world being kept. */
    private void clear() {
        for (int x = ox; x <= ox + 31; x++) {
            for (int z = oz; z <= oz + 31; z++) {
                for (int dy = 0; dy <= 4; dy++) {
                    Blocks.place(world, x, y + dy, z, "air", Direction.UP);
                }
            }
        }
    }

    private void build() {
        checkData();
        test.place(main.x, main.y, main.z, BEARING, Direction.UP);
        mainSails.add(new Vector3i(main.x, sy, main.z));
        for (Direction d : new Direction[] {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH}) {
            for (int k = 1; k <= 4; k++) {
                mainSails.add(new Vector3i(main.x + d.dx * k, sy, main.z + d.dz * k));
            }
        }
        for (Vector3i sail : mainSails) {
            test.place(sail.x, sail.y, sail.z, SAIL, Direction.UP);
        }
        test.place(few.x, few.y, few.z, BEARING, Direction.UP);
        for (int k = 0; k < 5; k++) {
            test.place(few.x, sy, few.z + k, SAIL, Direction.UP);
        }
        test.place(none.x, none.y, none.z, BEARING, Direction.UP);
        test.place(far.x, far.y, far.z, BEARING, Direction.UP);
        for (int k = 0; k < 12; k++) {
            test.place(far.x + k, far.y + 1, far.z, SAIL, Direction.UP);
        }
        // Eight frames in a cross, one arm short: so that they turn clear of the others.
        test.place(frames.x, frames.y, frames.z, BEARING, Direction.UP);
        frameSails.add(new Vector3i(frames.x, sy, frames.z));
        for (Direction d : new Direction[] {Direction.EAST, Direction.WEST, Direction.NORTH, Direction.SOUTH}) {
            for (int k = 1; k <= (d == Direction.SOUTH ? 1 : 2); k++) {
                frameSails.add(new Vector3i(frames.x + d.dx * k, sy, frames.z + d.dz * k));
            }
        }
        for (Vector3i frame : frameSails) {
            test.place(frame.x, frame.y, frame.z, FRAME, Direction.UP);
        }
        // Eight sails, two by four, and a stone where they'd turn.
        test.place(crowded.x, crowded.y, crowded.z, BEARING, Direction.UP);
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 3; dz++) {
                crowdedSails.add(new Vector3i(crowded.x + dx, sy, crowded.z + dz));
            }
        }
        for (Vector3i sail : crowdedSails) {
            test.place(sail.x, sail.y, sail.z, SAIL, Direction.UP);
        }
        test.place(stone.x, stone.y, stone.z, STONE, Direction.UP);
        checkPlacement();
        test.log("built the windmills");
    }

    private void checkData() {
        KineticBlock bearing = KineticBlock.of(BlockType.getAssetMap().getAsset(BEARING));
        if (test.expect(bearing != null, "a windmill's bearing is kinetic")) {
            test.expect(bearing.shape() == KineticShape.BACK && bearing.capacity() == 512 && !bearing.carried(),
                "it drives what's behind it, 512 SU for each RPM it turns at (" + bearing.shape() + ", " + bearing.capacity() + ")");
            test.expect(KineticSource.hasOwnSpeed(BlockType.getAssetMap().getAsset(BEARING)), "and has a speed of its own");
        }
        for (String id : new String[] {SAIL, FRAME}) {
            BlockType type = BlockType.getAssetMap().getAsset(id);
            KineticBlock sail = KineticBlock.of(type);
            if (!test.expect(sail != null && sail.carried() && sail.shape() == KineticShape.NONE, id + " is carried round, and connects to nothing itself")) {
                continue;
            }
            List<String> missing = new ArrayList<>();
            for (int a = -KineticAnimation.ORBIT_REACH; a <= KineticAnimation.ORBIT_REACH; a++) {
                for (int b = -KineticAnimation.ORBIT_REACH; b <= KineticAnimation.ORBIT_REACH; b++) {
                    String state = KineticAnimation.orbitState(a, b);
                    if (type.getBlockForState(state) == null) {
                        missing.add(state);
                    }
                }
            }
            test.expect(missing.isEmpty(), id + " has a state for each place round the axis it can be carried at, the axis too " + missing.subList(0, Math.min(4, missing.size())));
            test.expect(type.getBlockForState(KineticAnimation.REVERSE_STATE) == null, "and no Reverse state: it's carried facing the way that turns it forward");
            BlockType connect = type.getBlockForState(CONNECT);
            BlockType hub = type.getBlockForState(KineticAnimation.orbitState(0, 0));
            BlockType orbit = type.getBlockForState(KineticAnimation.orbitState(3, -2));
            test.expect(connect != null && hub != null && orbit != null && Objects.equals(connect.getCustomModel(), hub.getCustomModel())
                    && !Objects.equals(hub.getCustomModel(), type.getCustomModel()) && !Objects.equals(orbit.getCustomModel(), type.getCustomModel())
                    && !Objects.equals(orbit.getCustomModel(), hub.getCustomModel()),
                "and on the axis it shows a hub, running its axle out once as a windmill starts; carried round, a model of its own ("
                    + (hub == null ? null : hub.getCustomModel()) + ", " + (orbit == null ? null : orbit.getCustomModel()) + ")");
        }
        test.expect("Orbit_3_M2".equals(KineticAnimation.orbitState(3, -2)) && "Orbit_M10_10".equals(KineticAnimation.orbitState(-10, 10))
                && "Orbit_0_0".equals(KineticAnimation.orbitState(0, 0)),
            "an orbit's state is named for where it is, an M for minus");
        test.expect(Blocks.isClear(BlockType.getAssetMap().getAsset(GRASS)) && Blocks.isClear(BlockType.getAssetMap().getAsset("Plant_Grass_Sharp"))
                && !Blocks.isClear(BlockType.getAssetMap().getAsset(STONE)),
            "grass leaves its space clear for sails to turn through; stone doesn't");
        test.expect(Windmills.speed(8, false) == 1 && Windmills.speed(15, false) == 1 && Windmills.speed(16, false) == 2
                && Windmills.speed(127, false) == 15 && Windmills.speed(128, false) == 16 && Windmills.speed(400, false) == 16
                && Windmills.speed(17, true) == -2,
            "a windmill turns 1 RPM for every 8 sails, up to 16, clockwise negative");
        List<CraftingRecipe> tinkering = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering");
        for (String made : new String[] {BEARING, SAIL, FRAME}) {
            test.expect(tinkering.stream().anyMatch(r -> r.getPrimaryOutput() != null && made.equals(r.getPrimaryOutput().getItemId())),
                "the Workbench makes a " + made);
        }
    }

    /** Which way sails put down face. */
    private void checkPlacement() {
        RotationTuple up = RotationTuple.get(Blocks.rotationFacing(Direction.UP));
        RotationTuple west = RotationTuple.get(Blocks.rotationFacing(Direction.WEST));
        Vector3i beside = new Vector3i(main.x + 1, sy, main.z + 1);
        KineticPlacement.Placement placed = decide(beside);
        test.expect(placed.refusal() == null && up.equals(placed.rotation()),
            "a sail put beside a sail, on its plane, faces the way it does (" + placed + ")");
        placed = decide(new Vector3i(none.x, sy, none.z));
        test.expect(placed.refusal() == null && up.equals(placed.rotation()),
            "and one put on a windmill's bearing faces the way it does (" + placed + ")");
        placed = decide(new Vector3i(main.x, sy + 1, main.z));
        test.expect(placed.refusal() == null && west.equals(placed.rotation()),
            "but one put on a sail's face, off its plane, faces the player (" + placed + ")");
    }

    private KineticPlacement.Placement decide(Vector3i target) {
        return decide(SAIL, target);
    }

    private KineticPlacement.Placement decide(String id, Vector3i target) {
        return KineticPlacement.decide(world, Objects.requireNonNull(BlockType.getAssetMap().getAsset(id)), target, RotationTuple.NONE,
            null, new Vector3d(1, 0, 0), false);
    }

    private void start() {
        Message started = Windmills.use(world, main.x, main.y, main.z);
        test.expect(started == null, "a windmill with seventeen sails starts (" + (started == null ? "" : started.getMessageId()) + ")");
        expectRefused(few, "fewSails", "five sails are too few");
        expectRefused(none, "noSails", "a bearing with nothing in front of it has nothing to turn it");
        var wide = Windmills.use(world, far.x, far.y, far.z);
        test.expect(wide == null, "a bare row extends past the built-in orbit states · " + wide);
        test.later(93, () -> {
            var mill = Windmills.at(world, far.x, far.y, far.z);
            test.expect(Windmills.displayed(world, far.x, far.y, far.z) == 12 && mill.sailCount() == 12
                    && Math.abs(KineticNetworks.of(world).speed(far.x, far.y, far.z)) == 1,
                "a twelve-panel row turns as one frame at 1 RPM");
            if (mill.isTurning()) Windmills.use(world, far.x, far.y, far.z);
            test.expect(Windmills.displayed(world, far.x, far.y, far.z) == 0
                    && SAIL.equals(Blocks.type(world, far.x + 11, far.y + 1, far.z).getId()),
                "the long tip returns to its original position");
        });
        test.expect(Windmills.use(world, frames.x, frames.y, frames.z) == null, "eight bare frames are enough");
    }

    /** A moment after it's used: its hub running its axle out, its sails not yet taken up. */
    private void checkStarting() {
        KineticNetworks networks = KineticNetworks.of(world);
        String hub = Blocks.state(world, main.x, sy, main.z);
        test.expect(Windmills.isStarting(world, main.x, main.y, main.z) && CONNECT.equals(hub) && !carries(main)
                && networks.speed(main.x, main.y, main.z) == 0 && !networks.isSwept(main.x + 3, sy, main.z + 3),
            "a windmill starting runs the axle out of the sail on its axis first, before it takes its sails up (" + hub + ")");
        List<String> lines = Inspector.inspect(world, main.x, main.y, main.z);
        test.expect(lines.stream().anyMatch(l -> l.startsWith("Starting: its 17 sails")), "and the probe says it's starting " + lines);
    }

    private void expectRefused(Vector3i at, String why, String what) {
        Message message = Windmills.use(world, at.x, at.y, at.z);
        var issue = Windmills.at(world, at.x, at.y, at.z).issue();
        test.expect(issue != null && Inspector.inspect(world, at.x, at.y, at.z).contains(issue.location()),
            "windmill probe keeps a location for " + why);
        String id = message == null ? null : message.getMessageId();
        test.expect((MESSAGES + why).equals(id) && KineticNetworks.of(world).carrying(at.x, at.y, at.z) == null
                && !Windmills.isStarting(world, at.x, at.y, at.z), what + " (" + id + ")");
    }

    private void checkTurning() {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Carry carry = networks.carrying(main.x, main.y, main.z);
        test.expect(carry != null && carry.blocks().length == 17, "it carries all seventeen (" + (carry == null ? 0 : carry.blocks().length) + ")");
        test.expectSpeed(main.x, main.y, main.z, -2, "seventeen sails turn it clockwise, from its front, at 2 RPM");
        KineticNetworks.Node node = networks.node(main.x, main.y, main.z);
        test.expect(node != null && Math.abs(node.network().capacity() - 1024) < 0.1, "carrying 512 SU for each (" + (node == null ? "none" : node.network().capacity()) + ")");
        checkSails(Direction.DOWN, 2, "clockwise");
        test.expectSpeed(frames.x, frames.y, frames.z, -1, "eight frames turn a bearing at 1 RPM");
        List<String> lines = Inspector.inspect(world, main.x, main.y, main.z);
        test.expect(lines.stream().anyMatch(l -> l.startsWith("Sails: 17, for 2 RPM clockwise")), "the probe tells how many sails it has, and what for " + lines);
        test.expect(Blocks.state(world, main.x, sy, main.z).equals(KineticAnimation.orbitState(0, 0)) && !Windmills.isStarting(world, main.x, main.y, main.z),
            "its hub turns on the axis, its axle out (" + Blocks.state(world, main.x, sy, main.z) + ")");
        checkSweep();
    }

    /**
     * Where the main windmill's sails sweep: its arms reach four blocks out, so they sweep a disc
     * four and a half across, on their plane; nothing can be built there but what leaves its space
     * clear.
     */
    private void checkSweep() {
        KineticNetworks networks = KineticNetworks.of(world);
        Vector3i inside = new Vector3i(main.x + 3, sy, main.z + 3);
        Vector3i outside = new Vector3i(main.x + 4, sy, main.z + 4);
        Vector3i above = new Vector3i(main.x + 1, sy + 1, main.z);
        test.expect(networks.isSwept(inside.x, inside.y, inside.z) && !networks.isSwept(outside.x, outside.y, outside.z)
                && !networks.isSwept(above.x, above.y, above.z) && !networks.isSwept(main.x + 4, sy, main.z),
            "its sails sweep the blocks they pass, between them, and not those beyond their reach, off their plane or their own");
        test.expect(BlockMotion.partOfLoad(world, BlockPos.pack(main.x, main.y, main.z))
                && BlockMotion.partOfLoad(world, BlockPos.pack(main.x + 4, sy, main.z))
                && BlockMotion.partOfLoad(world, BlockPos.pack(inside.x, inside.y, inside.z))
                && !BlockMotion.partOfLoad(world, BlockPos.pack(outside.x, outside.y, outside.z))
                && !BlockMotion.partOfLoad(world, BlockPos.pack(above.x, above.y, above.z)),
            "independent removal respects the rotor, its carried sails and their swept cells");
        KineticPlacement.Placement stoneIn = decide(STONE, inside);
        KineticPlacement.Placement grassIn = decide(GRASS, inside);
        KineticPlacement.Placement stoneOut = decide(STONE, outside);
        test.expect(KineticPlacement.SWEPT.equals(stoneIn.refusal()) && grassIn.refusal() == null && stoneOut.refusal() == null,
            "stone can't be built where they sweep, but grass can, and stone beyond them can (" + stoneIn.refusal() + ", " + grassIn.refusal() + ", " + stoneOut.refusal() + ")");
    }

    /**
     * Each of the main windmill's sails: carried, in its network, facing {@code facing}, turning
     * forward at {@code rpm}, in the state that shows it going round the axis from where it is, and
     * at the bearing's angle less where it picked it up.
     */
    private void checkSails(Direction facing, float rpm, String when) {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node bearing = networks.node(main.x, main.y, main.z);
        KineticNetworks.Carry carry = networks.carrying(main.x, main.y, main.z);
        if (!test.expect(bearing != null && carry != null, "the windmill is turning " + when)) {
            return;
        }
        double seconds = KineticAnimation.seconds();
        double bearingAngle = KineticAnimation.angle(bearing, Direction.UP, seconds);
        String wrong = null;
        for (Vector3i sail : mainSails) {
            KineticNetworks.Node node = networks.node(sail.x, sail.y, sail.z);
            RotationTuple rotation = Blocks.rotation(world, sail.x, sail.y, sail.z);
            KineticBlock block = KineticBlock.of(Blocks.type(world, sail.x, sail.y, sail.z));
            Direction front = block == null || rotation == null ? null : block.front(rotation);
            String state = Blocks.state(world, sail.x, sail.y, sail.z);
            if (node == null || node.network() != bearing.network() || !networks.isCarried(sail.x, sail.y, sail.z)) {
                wrong = "not carried at " + sail;
            } else if (front != facing || Math.abs(node.speed() - rpm) > 1.0e-3f) {
                wrong = "facing " + front + " at " + node.speed() + " RPM at " + sail;
            } else if (!showsWhere(state, rotation, sail.x - main.x, sail.z - main.z)) {
                wrong = "in state " + state + " at " + sail;
            } else {
                double off = KineticAnimation.angle(node, front, seconds) * front.sign() - (bearingAngle - carry.pickup());
                if (Math.abs(off - Math.rint(off)) > 1.0e-3) {
                    wrong = "at " + off + " turns from the bearing at " + sail;
                }
                double rate = test.animationRate(sail.x, sail.y, sail.z);
                if (Math.abs(rate - rpm / KineticAnimation.ANIMATION_RPM) > 1.0e-3) {
                    wrong = "played at " + rate + " at " + sail;
                }
            }
        }
        test.expect(wrong == null, "its sails turn with it " + when + ", each facing " + facing + ", forward, round its axis from where it was built (" + wrong + ")");
    }

    /**
     * Whether a sail's state moves its rotor onto the axis: its orbit, a and b along its model's X
     * and Z, turned the way it's placed, is where the sail is from the axis.
     */
    private static boolean showsWhere(String state, RotationTuple rotation, int dx, int dz) {
        String[] parts = state.split("_");
        if (parts.length != 3 || !parts[0].equals(KineticAnimation.ORBIT_STATE)) {
            return false;
        }
        int a = Integer.parseInt(parts[1].replace('M', '-'));
        int b = Integer.parseInt(parts[2].replace('M', '-'));
        Vector3i out = Blocks.rotate(rotation, a, 0, b);
        return out.x == dx && out.y == 0 && out.z == dz;
    }

    private void reverse() {
        Boolean clockwise = Windmills.reverse(world, main.x, main.y, main.z);
        test.expect(Boolean.FALSE.equals(clockwise), "a wrench turns a windmill the other way (" + clockwise + ")");
    }

    private void checkReversed() {
        test.expectSpeed(main.x, main.y, main.z, 2, "it turns counterclockwise now");
        checkSails(Direction.UP, 2, "the other way");
    }

    /** Breaks the main windmill's two sails at the ends of one arm. */
    private void breakSails() {
        Blocks.place(world, main.x + 4, sy, main.z, "air", Direction.UP);
        Blocks.place(world, main.x - 4, sy, main.z, "air", Direction.UP);
    }

    private void checkFewer() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(networks.carriedCount(main.x, main.y, main.z) == 15 && networks.speed(main.x, main.y, main.z) == 1,
            "with two sails broken, it has fifteen left, and turns at 1 RPM (" + networks.carriedCount(main.x, main.y, main.z) + ", " + networks.speed(main.x, main.y, main.z) + ")");
    }

    private void stop() {
        test.expect(Windmills.use(world, main.x, main.y, main.z) == null, "used again, it stops");
    }

    private void checkStopped() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(networks.carrying(main.x, main.y, main.z) == null && networks.speed(main.x, main.y, main.z) == 0,
            "and carries nothing now (" + networks.speed(main.x, main.y, main.z) + ")");
        String wrong = putDown(mainSails);
        test.expect(wrong == null, "its sails stand where they were built again, still, as they were built (" + wrong + ")");
        test.expect(!networks.isSwept(main.x + 3, sy, main.z + 3) && decide(STONE, new Vector3i(main.x + 3, sy, main.z + 3)).refusal() == null,
            "and where they swept, anything can be built again");
        test.expect(!BlockMotion.partOfLoad(world, BlockPos.pack(main.x, main.y, main.z))
                && !BlockMotion.partOfLoad(world, BlockPos.pack(main.x + 4, sy, main.z))
                && !BlockMotion.partOfLoad(world, BlockPos.pack(main.x + 3, sy, main.z + 3)),
            "stopping the rotor releases its base, its sails and the cells between them");
        List<String> lines = Inspector.inspect(world, main.x, main.y, main.z);
        test.expect(lines.stream().anyMatch(l -> l.startsWith("Stopped: use it")), "and the probe says how to start it " + lines);
    }

    /**
     * What's wrong with sails that should be put down: each still there in its default state, not
     * carried, still, and at no angle, as it was built. Null if nothing.
     */
    private String putDown(List<Vector3i> sails) {
        KineticNetworks networks = KineticNetworks.of(world);
        double seconds = KineticAnimation.seconds();
        String wrong = null;
        for (Vector3i sail : sails) {
            BlockType type = Blocks.type(world, sail.x, sail.y, sail.z);
            KineticBlock block = KineticBlock.of(type);
            if (type == BlockType.EMPTY || Blocks.isClear(type) || block == null) {
                continue; // broken
            }
            KineticNetworks.Node node = networks.node(sail.x, sail.y, sail.z);
            Direction front = block.front(Blocks.rotation(world, sail.x, sail.y, sail.z));
            double angle = node == null || front == null ? 0 : KineticAnimation.angle(node, front, seconds);
            if (!Blocks.DEFAULT_STATE.equals(Blocks.state(world, sail.x, sail.y, sail.z)) || networks.isCarried(sail.x, sail.y, sail.z)
                || node == null || node.speed() != 0 || node.rest() != 0 || Math.abs(angle - Math.rint(angle)) > 1.0e-6) {
                wrong = Blocks.state(world, sail.x, sail.y, sail.z) + " at " + sail
                    + (node == null ? "" : ", " + node.speed() + " RPM, rest " + node.rest() + ", at " + angle + " turns");
            }
        }
        return wrong;
    }

    private void breakBearing() {
        Blocks.place(world, frames.x, frames.y, frames.z, "air", Direction.UP);
    }

    private void checkBearingGone() {
        String wrong = putDown(frameSails);
        test.expect(!carries(frames) && wrong == null, "a broken bearing puts its sails down where they were built (" + wrong + ")");
    }

    /**
     * The crowded windmill: a stone where its sails would turn stops it starting; without it, it
     * starts; a stone put there while it turns stops it; and its bearing broken as it starts leaves
     * its sails as they were built.
     */
    private void startCrowded() {
        test.expect(Windmills.at(world, crowded.x, crowded.y, crowded.z).throughTerrain()
                && Boolean.FALSE.equals(Windmills.clearance(world, crowded.x, crowded.y, crowded.z)),
            "a new windmill turns through terrain until its builder requires a clear arc");
        Message refused = Windmills.use(world, crowded.x, crowded.y, crowded.z);
        String id = refused == null ? null : refused.getMessageId();
        test.expect((MESSAGES + "blocked").equals(id) && !carries(crowded) && !Windmills.isStarting(world, crowded.x, crowded.y, crowded.z)
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world, crowded.x, sy, crowded.z)),
            "a windmill won't start with a stone where its sails would turn (" + id + ")");
        var issue = Windmills.at(world, crowded.x, crowded.y, crowded.z).issue();
        test.expect(issue != null && issue.pos() == BlockPos.pack(stone.x, stone.y, stone.z) && STONE.equals(issue.block())
            && Inspector.inspect(world, crowded.x, crowded.y, crowded.z).contains(issue.location()), "the probe locates the obstructing stone");
        test.expect(Boolean.TRUE.equals(Windmills.clearance(world, crowded.x, crowded.y, crowded.z)),
            "allow the crowded windmill to pass through terrain");
        Message started = Windmills.use(world, crowded.x, crowded.y, crowded.z);
        test.expect(started == null && Windmills.isStarting(world, crowded.x, crowded.y, crowded.z),
            "the bearing starts with the stone still present");
        test.expect(Windmills.at(world, crowded.x, crowded.y, crowded.z).issue() == null, "a permitted restart clears the last fault");
        test.when(() -> carries(crowded), STARTING, () -> {
            test.expect(carries(crowded), "and takes its sails up");
            test.expect(Blocks.type(world, stone.x, stone.y, stone.z).getId().equals(STONE)
                && Boolean.FALSE.equals(Windmills.clearance(world, crowded.x, crowded.y, crowded.z)),
                "restore solid clearance without removing the stone");
            test.when(() -> !carries(crowded), 3 * Windmills.CHECK_EVERY, () -> test.later(3, () -> {
                String wrong = putDown(crowdedSails);
                test.expect(!carries(crowded) && KineticNetworks.of(world).speed(crowded.x, crowded.y, crowded.z) == 0 && wrong == null,
                    "restoring clearance stops it and puts the sails down as they were built (" + wrong + ")");
                Blocks.place(world, stone.x, stone.y, stone.z, "air", Direction.UP);
                test.expect(Windmills.use(world, crowded.x, crowded.y, crowded.z) == null, "it starts again, the stone gone");
                test.later(3, () -> {
                    Blocks.place(world, crowded.x, crowded.y, crowded.z, "air", Direction.UP);
                    test.later(3, () -> test.expect(putDown(crowdedSails) == null && !carries(crowded),
                        "its bearing broken as it starts, its hub's back as it was built (" + putDown(crowdedSails) + ")"));
                    test.later(STARTING, () -> test.expect(putDown(crowdedSails) == null && !carries(crowded),
                        "and nothing takes its sails up after (" + putDown(crowdedSails) + ")"));
                });
            }));
        });
    }
}
