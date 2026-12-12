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
 * few; one none; one a row of twelve, too far out; one eight bare frames.
 */
final class WindmillTests {
    private static final String BEARING = "Kinetic_Windmill_Bearing";
    private static final String SAIL = "Kinetic_Sail";
    private static final String FRAME = "Kinetic_Sail_Frame";
    private static final String MESSAGES = "kinetic.windmill.";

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
    private final List<Vector3i> mainSails = new ArrayList<>();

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
        far = new Vector3i(ox + 2, y, oz + 16);
        frames = new Vector3i(ox + 20, y, oz + 20);
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 2, this::start);
        test.step(from + 5, this::checkTurning);
        test.step(from + 6, this::reverse);
        test.step(from + 9, this::checkReversed);
        test.step(from + 10, () -> {
            breakSails();
            KineticNetworks networks = KineticNetworks.of(world);
            test.when(() -> networks.speed(main.x, main.y, main.z) == 1, 50, () -> {
                checkFewer();
                stop();
                test.later(3, this::checkStopped);
            });
        });
        test.step(from + 12, this::breakBearing);
        test.step(from + 15, this::checkBearingGone);
        return from + 80;
    }

    /** Takes away everything the last run left, the world being kept. */
    private void clear() {
        for (int x = ox; x <= ox + 31; x++) {
            for (int z = oz; z <= oz + 31; z++) {
                for (int dy = 0; dy <= 2; dy++) {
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
            test.place(far.x + k, sy, far.z, SAIL, Direction.UP);
        }
        test.place(frames.x, frames.y, frames.z, BEARING, Direction.UP);
        for (int k = 0; k < 8; k++) {
            test.place(frames.x + k, sy, frames.z, FRAME, Direction.UP);
        }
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
                    if (!(a == 0 && b == 0) && type.getBlockForState(state) == null) {
                        missing.add(state);
                    }
                }
            }
            test.expect(missing.isEmpty(), id + " has a state for each place round the axis it can be carried at " + missing.subList(0, Math.min(4, missing.size())));
            test.expect(type.getBlockForState(KineticAnimation.REVERSE_STATE) == null, "and no Reverse state: it's carried facing the way that turns it forward");
        }
        test.expect("Orbit_3_M2".equals(KineticAnimation.orbitState(3, -2)) && "Orbit_M10_10".equals(KineticAnimation.orbitState(-10, 10))
                && Blocks.DEFAULT_STATE.equals(KineticAnimation.orbitState(0, 0)),
            "an orbit's state is named for where it is, an M for minus, and the axis is the default state");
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
        return KineticPlacement.decide(world, Objects.requireNonNull(BlockType.getAssetMap().getAsset(SAIL)), target, RotationTuple.NONE,
            null, new Vector3d(1, 0, 0), false);
    }

    private void start() {
        Message started = Windmills.use(world, main.x, main.y, main.z);
        test.expect(started == null, "a windmill with seventeen sails starts (" + (started == null ? "" : started.getMessageId()) + ")");
        expectRefused(few, "fewSails", "five sails are too few");
        expectRefused(none, "noSails", "a bearing with nothing in front of it has nothing to turn it");
        expectRefused(far, "tooFar", "a sail eleven blocks out is too far");
        test.expect(Windmills.use(world, frames.x, frames.y, frames.z) == null, "eight bare frames are enough");
    }

    private void expectRefused(Vector3i at, String why, String what) {
        Message message = Windmills.use(world, at.x, at.y, at.z);
        String id = message == null ? null : message.getMessageId();
        test.expect((MESSAGES + why).equals(id) && KineticNetworks.of(world).carrying(at.x, at.y, at.z) == null, what + " (" + id + ")");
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
        if (Blocks.DEFAULT_STATE.equals(state)) {
            return dx == 0 && dz == 0;
        }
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
        String wrong = null;
        for (Vector3i sail : mainSails) {
            if (Blocks.type(world, sail.x, sail.y, sail.z) == BlockType.EMPTY || Blocks.isClear(Blocks.type(world, sail.x, sail.y, sail.z))) {
                continue; // broken
            }
            KineticNetworks.Node node = networks.node(sail.x, sail.y, sail.z);
            if (!Blocks.DEFAULT_STATE.equals(Blocks.state(world, sail.x, sail.y, sail.z)) || networks.isCarried(sail.x, sail.y, sail.z)
                || node == null || node.speed() != 0 || node.rest() != 0) {
                wrong = Blocks.state(world, sail.x, sail.y, sail.z) + " at " + sail + (node == null ? "" : ", " + node.speed() + " RPM, rest " + node.rest());
            }
        }
        test.expect(wrong == null, "its sails stand where they were built again, still (" + wrong + ")");
        List<String> lines = Inspector.inspect(world, main.x, main.y, main.z);
        test.expect(lines.stream().anyMatch(l -> l.startsWith("Stopped: use it")), "and the probe says how to start it " + lines);
    }

    private void breakBearing() {
        Blocks.place(world, frames.x, frames.y, frames.z, "air", Direction.UP);
    }

    private void checkBearingGone() {
        KineticNetworks networks = KineticNetworks.of(world);
        String wrong = null;
        for (int k = 0; k < 8; k++) {
            int x = frames.x + k;
            if (!Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, sy, frames.z)) || networks.isCarried(x, sy, frames.z)) {
                wrong = Blocks.state(world, x, sy, frames.z) + " at " + BlockPos.pack(x, sy, frames.z);
            }
        }
        test.expect(networks.carrying(frames.x, frames.y, frames.z) == null && wrong == null,
            "a broken bearing puts its sails down where they were built (" + wrong + ")");
    }
}
