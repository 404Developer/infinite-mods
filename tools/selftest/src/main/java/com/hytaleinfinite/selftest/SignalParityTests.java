package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** The basic wiring rules a builder expects, each rig turned a quarter turn at a time. */
final class SignalParityTests {
    private static final String STONE = "Rock_Stone";
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";
    private static final String BUTTON = "Signals_Button";
    private static final String LAMP = "Signals_Lamp";
    private static final String TORCH = "Signals_Torch";
    private static final String PAD = "Signals_Target_Pad";
    private static final String STICK = "Ingredient_Stick";
    private static final Direction[] TURNS = {EAST, SOUTH, WEST, NORTH};

    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, z;

    SignalParityTests(SelfTest test, World world, int x, int z) {
        this.test = test;
        this.world = world;
        this.signals = SignalNetwork.of(world);
        this.x = x;
        this.z = z;
    }

    int schedule() {
        int last = switches();
        last = Math.max(last, hangingTorches());
        last = Math.max(last, sensors());
        last = Math.max(last, separateCircuits());
        last = Math.max(last, bends());
        last = Math.max(last, observers());
        last = Math.max(last, pads());
        last = Math.max(last, slopes());
        last = Math.max(last, gameDoors());
        last = Math.max(last, explosives());
        return last;
    }

    /** One copy of a rig. Local +ahead is east before turning, and left is seen from above. */
    private final class Rig {
        final int ox, oy, oz;
        final Direction front;

        Rig(int i, int y, int k, Direction front) {
            ox = x + i;
            oy = y;
            oz = z + k;
            this.front = front;
        }

        int x(int ahead, int left) { return ox + ahead * front.dx + left * front.dz; }
        int z(int ahead, int left) { return oz + ahead * front.dz - left * front.dx; }

        /** A direction given for the copy that faces east. */
        Direction turn(Direction d) {
            return d.dy != 0 ? d : Direction.of(d.dx * front.dx - d.dz * front.dz, 0, d.dx * front.dz + d.dz * front.dx);
        }

        void put(int a, int h, int l, String id, Direction normal) {
            test.place(x(a, l), oy + h, z(a, l), id, turn(normal));
        }

        void put(int a, int h, int l, String id) { put(a, h, l, id, UP); }

        /** Floor part with a stone below it. */
        void floor(int a, int h, int l, String id) {
            put(a, h - 1, l, STONE);
            put(a, h, l, id);
        }

        void aim(int a, int h, int l, String id, Direction to) {
            var d = turn(to);
            if (!Blocks.place(world, x(a, l), oy + h, z(a, l), id, SignalPlacement.along(d.dx, d.dz))) {
                test.fail("could not aim " + id + " " + d);
            }
        }

        void use(int a, int h, int l) {
            if (!LeverInteraction.use(world, x(a, l), oy + h, z(a, l))) test.fail("no switch at " + where(a, h, l));
        }

        int level(int a, int h, int l) { return signals.strength(x(a, l), oy + h, z(a, l)); }
        int input(int a, int h, int l) { return SignalInputs.level(world, x(a, l), oy + h, z(a, l)); }
        long pos(int a, int h, int l) { return BlockPos.pack(x(a, l), oy + h, z(a, l)); }
        Vector3d middle(int a, double h, int l) { return new Vector3d(x(a, l) + .5, oy + h, z(a, l) + .5); }
        String where(int a, int h, int l) { return x(a, l) + " " + (oy + h) + " " + z(a, l) + " facing " + front; }

        boolean is(int a, int h, int l, String id) {
            var type = Blocks.withoutState(Blocks.type(world, x(a, l), oy + h, z(a, l)));
            return type != null && id.equals(type.getId());
        }
    }

    // --- Switches on a wall ---------------------------------------------------------------------

    private static final List<String> RECEIVERS = List.of(WIRE, "Signals_Insulated_Red", "Signals_Junction",
        "Signals_Repeater", "Signals_Comparator", "Signals_NOT", "Signals_OR", "Signals_Latch", "Signals_Diode");

    private record Site(int ahead, int left, Direction away) {}
    // Looking out from the wall: to either side of the switch, then straight ahead.
    private static final List<Site> SITES = List.of(new Site(1, 1, NORTH), new Site(1, -1, SOUTH), new Site(2, 0, EAST));

    private record Mount(Rig rig, String control, String receiver) {}

    private int switches() {
        var mounts = new ArrayList<Mount>();
        for (String receiver : RECEIVERS) {
            for (var front : TURNS) {
                int n = mounts.size();
                String control = n % 2 == 0 ? LEVER : BUTTON;
                mounts.add(new Mount(new Rig(4 + n % 4 * 7, 196 + n / 16 * 6, 4 + n / 4 % 4 * 7, front), control, receiver));
            }
        }
        // The same rule on the other planes: a floor switch at the foot of a wall run.
        var corner = new Rig(4, 214, 4, EAST);
        var ceiling = new Rig(12, 214, 4, EAST);
        test.step(4, () -> {
            for (var m : mounts) {
                m.rig.put(0, 0, 0, STONE);
                for (var site : SITES) {
                    m.rig.put(site.ahead, -1, site.left, STONE);
                    switch (m.receiver) {
                        case WIRE, "Signals_Insulated_Red", "Signals_Junction" -> m.rig.put(site.ahead, 0, site.left, m.receiver);
                        // Both take a side input. Put the switch to the right of each one.
                        case "Signals_OR", "Signals_Latch" -> m.rig.aim(site.ahead, 0, site.left, m.receiver,
                            Direction.of(-site.away.dz, 0, site.away.dx));
                        default -> m.rig.aim(site.ahead, 0, site.left, m.receiver, site.away);
                    }
                }
                m.rig.put(1, 0, 0, m.control, EAST);
            }
            corner.floor(0, 0, 0, LEVER);
            corner.put(-1, 0, 1, STONE);
            corner.put(0, 0, 1, WIRE, EAST);
            ceiling.put(0, 1, 0, STONE);
            ceiling.put(0, 0, 0, LEVER, DOWN);
            ceiling.floor(0, 0, 1, WIRE);
        });
        test.step(12, () -> {
            readSwitches(mounts, false);
            for (var m : mounts) m.rig.use(1, 0, 0);
            corner.use(0, 0, 0);
            ceiling.use(0, 0, 0);
        });
        test.step(22, () -> {
            readSwitches(mounts, true);
            test.expect(corner.level(0, 0, 1) == 15, "a floor switch powers the wall run beside it");
            test.expect(ceiling.level(0, 0, 1) == 0, "a ceiling switch still ignores the floor run beside it");
            for (var m : mounts) if (m.control.equals(LEVER)) m.rig.use(1, 0, 0);
        });
        // The buttons release by themselves.
        test.step(52, () -> readSwitches(mounts, false));
        return 53;
    }

    private void readSwitches(List<Mount> mounts, boolean on) {
        for (String receiver : RECEIVERS) {
            var wrong = new ArrayList<String>();
            for (var m : mounts) {
                if (!m.receiver.equals(receiver)) continue;
                for (var site : SITES) {
                    int level = m.rig.level(site.ahead, 0, site.left);
                    // The latch stays set after the switch is released.
                    int due = receiver.equals("Signals_NOT") ? on ? 0 : 15
                        : on || receiver.equals("Signals_Latch") && latched ? 15 : 0;
                    if (level != due) wrong.add(m.rig.where(site.ahead, 0, site.left) + " has " + level);
                }
            }
            test.expect(wrong.isEmpty(), "a wall switch turned " + (on ? "on" : "off") + " reaches every " + receiver
                + " on the floor beside it" + (wrong.isEmpty() ? "" : " · " + wrong.size() + " of 12 wrong, first " + wrong.get(0)));
        }
        latched |= on;
    }

    private boolean latched;

    // --- Torches --------------------------------------------------------------------------------

    private int hangingTorches() {
        var saved = new Rig(4, 272, 4, EAST);
        var glass = new Rig(10, 272, 4, EAST);
        var wall = new Rig(16, 272, 4, EAST);
        test.step(4, () -> {
            for (var rig : List.of(saved, glass, wall)) {
                for (int a = -2; a <= 2; a++) for (int l = -2; l <= 2; l++) rig.put(a, -2, l, STONE);
                rig.put(0, 1, 0, STONE);
            }
            // Written directly, as an earlier save would have left it.
            saved.put(0, 0, 0, TORCH, DOWN);
            wall.put(1, 1, 0, TORCH, EAST);
        });
        test.step(24, () -> {
            var bag = new SimpleItemContainer((short) 4);
            DroppedItems.collect(world, new Vector3d(saved.ox - 2, 269, saved.oz - 2), new Vector3d(saved.ox + 3, 274, saved.oz + 3),
                ContainerPort.of(bag));
            int torches = 0;
            for (short i = 0; i < bag.getCapacity(); i++) {
                var stack = bag.getItemStack(i);
                if (!ItemStack.isEmpty(stack) && TORCH.equals(stack.getItemId())) torches += stack.getQuantity();
            }
            test.expect(!saved.is(0, 0, 0, TORCH) && torches == 1,
                "a torch saved under a block comes off as one item, found " + torches);
            test.expect(wall.is(1, 1, 0, TORCH) && wall.level(1, 1, 0) == 15, "a torch on a wall stays lit");
        });
        return 25;
    }

    /** Aim at the underside, a side and the top of a block with a torch in hand. */
    void use(PretendPlayer visitor, Runnable then) {
        var rig = new Rig(24, 272, 4, EAST);
        for (int a = -2; a <= 2; a++) for (int l = -2; l <= 2; l++) rig.put(a, -2, l, STONE);
        rig.put(0, 1, 0, STONE);
        visitor.stand(rig.ox + 1.5, 271, rig.oz + .5);
        test.later(8, () -> {
            aimTorch(visitor, rig, DOWN, new Vector3d(rig.ox + 1.5, 270.8, rig.oz + .5));
            aimTorch(visitor, rig, EAST, new Vector3d(rig.ox + 2.5, 271, rig.oz + .5));
            aimTorch(visitor, rig, UP, new Vector3d(rig.ox + 1.5, 274, rig.oz + .5));
            then.run();
        });
    }

    private void aimTorch(PretendPlayer visitor, Rig rig, Direction face, Vector3d feet) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        visitor.stand(feet.x, feet.y, feet.z);
        var target = new Vector3i(rig.ox + face.dx, rig.oy + 1 + face.dy, rig.oz + face.dz);
        var eye = BlockHit.eye(store, actor);
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var point = new Vector3d(rig.ox + .5 + .5 * face.dx, rig.oy + 1.5 + .5 * face.dy, rig.oz + .5 + .5 * face.dz);
        head.setRotation(Rotation3f.lookAt(point.sub(eye)));
        var seen = KineticPlacement.clicked(world, store, actor, target);
        if (!test.expect(new Vector3i(rig.ox, rig.oy + 1, rig.oz).equals(seen), "aim a torch at the " + face + " face, saw " + seen)) return;
        var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(TORCH, 1), target, RotationTuple.NONE);
        store.invoke(actor, event);
        test.expect(event.isCancelled() == (face == DOWN), face == DOWN ? "a torch is refused on the underside of a block"
            : "a torch still fits on the " + face + " face");
    }

    // --- Sensors that push down on their support ----------------------------------------------

    private static final class Trace {
        final String name;
        final Rig rig;
        final int ahead;
        int peak, wrong;

        Trace(String name, Rig rig, int ahead) {
            this.name = name;
            this.rig = rig;
            this.ahead = ahead;
        }
    }

    private int sensors() {
        var traces = new ArrayList<Trace>();
        String[] kinds = {"Signals_Light_Weighted_Pressure_Plate", "Signals_Heavy_Weighted_Pressure_Plate",
            "Signals_Trapped_Reader", "Signals_Vibration_Sensor", "Signals_Tripwire_Hook"};
        var spool = new UUID(24, 1212);
        test.step(4, () -> {
            for (int n = 0; n < kinds.length; n++) {
                for (int t = 0; t < 2; t++) {
                    var rig = new Rig(4 + t * 13, 230, 4 + n * 5, t == 0 ? EAST : SOUTH);
                    if (t == 1) rig = new Rig(17 + n * 3, 230, n == 4 ? 12 : 3 + n % 2 * 9, SOUTH);
                    build(rig, kinds[n]);
                    traces.add(new Trace(kinds[n], rig, 0));
                }
            }
        });
        test.step(14, () -> {
            for (var t : traces) {
                switch (t.name) {
                    case "Signals_Trapped_Reader" -> SensorInteraction.configure(world, t.rig.pos(0, 1, 0), new ItemStack(STICK, 1), false);
                    case "Signals_Tripwire_Hook" -> {
                        String first = SensorInteraction.select(world, spool, t.rig.pos(0, 1, 0));
                        String second = SensorInteraction.select(world, spool, t.rig.pos(3, 1, 0));
                        test.expect("armed".equals(second), "string a line between two hooks, " + first + " then " + second);
                    }
                    default -> { }
                }
            }
        });
        test.step(26, () -> {
            for (var t : traces) {
                switch (t.name) {
                    case "Signals_Trapped_Reader" -> BlockModule.getComponent(ItemContainerBlock.getComponentType(), world,
                        t.rig.x(-1, 0), t.rig.oy + 1, t.rig.z(-1, 0)).getItemContainer()
                        .setItemStackForSlot((short) 0, new ItemStack(STICK, 11), false);
                    case "Signals_Tripwire_Hook" -> drop(t.rig.middle(1, 1.3, 0), 1);
                    case "Signals_Vibration_Sensor" -> drop(t.rig.middle(-1, 3.5, 0), 1);
                    default -> drop(t.rig.middle(0, 1.3, 0), 20);
                }
            }
        });
        for (int tick = 27; tick <= 64; tick++) {
            test.step(tick, () -> {
                for (var t : traces) {
                    int level = t.rig.level(0, 1, 0);
                    t.peak = Math.max(t.peak, level);
                    if (t.rig.level(0, 0, 1) != level || t.rig.input(0, -1, 0) != level) t.wrong++;
                }
            });
        }
        test.step(65, () -> {
            for (var t : traces) {
                test.expect(t.peak > 0 && t.wrong == 0, t.name + " facing " + t.rig.front
                    + " powers wire and a machine through the block it sits on, peak " + t.peak + ", " + t.wrong + " of 38 readings wrong");
            }
        });
        return 66;
    }

    private void build(Rig rig, String kind) {
        rig.put(0, 0, 0, STONE);
        rig.put(0, -1, 0, "Signals_Display");
        rig.floor(0, 0, 1, WIRE);
        switch (kind) {
            case "Signals_Trapped_Reader" -> {
                rig.put(-1, 1, 0, "Furniture_Crude_Chest_Small");
                rig.aim(0, 1, 0, kind, EAST);
            }
            case "Signals_Tripwire_Hook" -> {
                for (int a = 1; a <= 3; a++) rig.put(a, 0, 0, STONE);
                rig.aim(0, 1, 0, kind, EAST);
                rig.aim(3, 1, 0, kind, WEST);
            }
            case "Signals_Vibration_Sensor" -> {
                rig.put(-1, 0, 0, STONE);
                rig.aim(0, 1, 0, kind, EAST);
            }
            default -> rig.aim(0, 1, 0, kind, EAST);
        }
    }

    private void drop(Vector3d at, int count) {
        DroppedItems.drop(world, at.x, at.y, at.z, new ItemStack(STICK, count));
    }

    // --- Independent circuits -------------------------------------------------------------------

    private int separateCircuits() {
        var busy = new Rig(4, 278, 4, EAST);
        var quiet = new Rig(4, 278, 20, EAST);
        long[] before = new long[2];
        test.step(4, () -> {
            for (var rig : List.of(busy, quiet)) {
                rig.floor(0, 0, 0, LEVER);
                for (int a = 1; a <= 3; a++) rig.floor(a, 0, 0, WIRE);
                rig.floor(4, 0, 0, LAMP);
            }
            quiet.use(0, 0, 0);
        });
        test.step(14, () -> {
            before[0] = signals.solveCount(busy.x(2, 0), 278, busy.z(2, 0));
            before[1] = signals.solveCount(quiet.x(2, 0), 278, quiet.z(2, 0));
        });
        for (int n = 0; n < 6; n++) test.step(15 + 4 * n, () -> busy.use(0, 0, 0));
        test.step(41, () -> {
            long worked = signals.solveCount(busy.x(2, 0), 278, busy.z(2, 0)) - before[0];
            long idle = signals.solveCount(quiet.x(2, 0), 278, quiet.z(2, 0)) - before[1];
            test.expect(worked >= 6 && idle == 0, "six switches re-solve only their own circuit, " + worked
                + " solves there and " + idle + " in a separate one");
            test.expect(quiet.level(3, 0, 0) == 13 && quiet.input(4, 0, 0) == 13 && busy.level(3, 0, 0) == 0,
                "the separate circuit keeps its levels");
        });
        return 42;
    }

    // --- Lines beside machines ------------------------------------------------------------------

    private int bends() {
        var rigs = new ArrayList<Rig>();
        for (int n = 0; n < 4; n++) rigs.add(new Rig(8 + n % 2 * 14, 238, 8 + n / 2 * 14, TURNS[n]));
        test.step(4, () -> {
            for (var rig : rigs) {
                rig.floor(0, 0, 0, LEVER);
                rig.floor(1, 0, 0, WIRE);
                rig.floor(2, 0, 0, WIRE);
                rig.put(3, 0, 0, STONE);
                rig.put(4, 0, 0, LAMP);
                rig.use(0, 0, 0);
            }
        });
        test.step(12, () -> {
            read(rigs, 14, "a straight line lights a lamp through the block at its end");
            for (var rig : rigs) rig.put(2, 0, 1, LAMP);
        });
        test.step(20, () -> {
            read(rigs, 14, "a lamp added beside the line leaves the first lamp lit");
            boolean both = true;
            for (var rig : rigs) both &= rig.input(2, 0, 1) == 14;
            test.expect(both, "the lamp beside the line lights too");
            for (var rig : rigs) {
                // Power this block from its far side, not from the line.
                rig.put(2, 0, -1, STONE);
                rig.put(2, 0, -2, LEVER, Direction.of(0, 0, 1));
                rig.use(2, 0, -2);
            }
        });
        test.step(28, () -> {
            read(rigs, 15, "a powered block beside the line feeds it without turning it");
            for (var rig : rigs) {
                rig.use(2, 0, -2);
                rig.floor(2, 0, 1, WIRE);
            }
        });
        test.step(36, () -> read(rigs, 0, "a real branch still turns the line away from the block"));
        return 37;
    }

    private void read(List<Rig> rigs, int due, String what) {
        var levels = new ArrayList<Integer>();
        for (var rig : rigs) levels.add(rig.input(4, 0, 0));
        test.expect(levels.stream().allMatch(v -> v == due), what + ", got " + levels);
    }

    // --- Observers ------------------------------------------------------------------------------

    private int observers() {
        var rigs = new ArrayList<Rig>();
        var pools = new ArrayList<Rig>();
        for (int n = 0; n < 4; n++) {
            rigs.add(new Rig(8 + n % 2 * 14, 260, 8 + n / 2 * 14, TURNS[n]));
            pools.add(new Rig(4 + n * 7, 266, 4, TURNS[n]));
        }
        int[][] peak = new int[2][4];
        test.step(4, () -> {
            for (var rig : rigs) {
                rig.floor(0, 0, 0, LEVER);
                for (int a = 1; a <= 4; a++) rig.floor(a, 0, 0, WIRE);
                rig.floor(2, 0, 1, LEVER);
                rig.put(5, 0, 0, "Signals_Observer", WEST);
                rig.use(0, 0, 0);
            }
            for (var pool : pools) {
                for (int l = -1; l <= 1; l++) pool.put(1, 0, l, l == 0 ? "air" : STONE);
                pool.put(2, 0, 0, STONE);
                pool.put(1, -1, 0, STONE);
                pool.put(0, 0, 0, "Signals_Observer", EAST);
            }
        });
        Runnable listen = () -> {
            for (int n = 0; n < 4; n++) {
                peak[0][n] = Math.max(peak[0][n], rigs.get(n).level(5, 0, 0));
                peak[1][n] = Math.max(peak[1][n], pools.get(n).level(0, 0, 0));
            }
        };
        test.step(29, () -> {
            for (var rig : rigs) test.expect(rig.level(4, 0, 0) == 12, "the watched wire starts at twelve");
        });
        for (int phase = 0; phase < 3; phase++) {
            int now = phase, start = 30 + 20 * phase;
            test.step(start, () -> {
                for (int[] p : peak) java.util.Arrays.fill(p, 0);
                if (now == 2) return;
                for (var rig : rigs) rig.use(2, 0, 1);
                for (var pool : pools) {
                    test.expect(Fluids.set(world, pool.x(1, 0), pool.oy, pool.z(1, 0), now == 0 ? "Water_Source" : null, now == 0 ? 1 : 0),
                        now == 0 ? "fill the watched pool" : "drain the watched pool");
                }
            });
            for (int t = 1; t < 18; t++) test.step(start + t, listen);
            test.step(start + 18, () -> {
                int due = now == 2 ? 0 : 15;
                String wire = now == 0 ? "a wire rising from twelve to thirteen" : now == 1 ? "a wire falling back to twelve" : "a steady wire";
                String water = now == 0 ? "water arriving" : now == 1 ? "water leaving" : "a steady empty pool";
                test.expect(all(peak[0], due), "an observer " + (due == 0 ? "ignores " : "sees ") + wire + ", got " + java.util.Arrays.toString(peak[0]));
                test.expect(all(peak[1], due), "an observer " + (due == 0 ? "ignores " : "sees ") + water + ", got " + java.util.Arrays.toString(peak[1]));
            });
        }
        return 89;
    }

    private static boolean all(int[] values, int due) {
        for (int v : values) if (v != due) return false;
        return true;
    }

    // --- Target Pads ----------------------------------------------------------------------------

    private int pads() {
        long[] first = new long[12], last = new long[12];
        var rig = new Rig(3, 268, 12, EAST);
        test.step(4, () -> {
            for (int n = 0; n < 12; n++) {
                rig.put(2 * (n % 6), -1, 3 * (n / 6), STONE);
                rig.aim(2 * (n % 6), 0, 3 * (n / 6), PAD, EAST);
                for (int k = 0; k < n / 4; k++) ControlInteraction.adjust(world, rig.pos(2 * (n % 6), 0, 3 * (n / 6)), true);
            }
            // The pad is an ordinary output. It never powers the block it stands on.
            rig.put(-1, -2, 0, STONE);
            rig.put(-1, -1, 0, WIRE);
        });
        for (int n = 0; n < 12; n++) {
            int pad = n;
            // Four ticks cover every offset between the 30 Hz world and the 20 Hz signal clock.
            test.step(14 + n % 4, () -> {
                int score = ControlInteraction.hit(world, rig.pos(2 * (pad % 6), 0, 3 * (pad / 6)),
                    new BlockHit(EAST, 15.5 / 32, 0, 0));
                if (score != 15) test.fail("hit the centre of pad " + pad + ", scored " + score);
            });
        }
        int[] leak = new int[1];
        for (int tick = 15; tick <= 116; tick++) {
            test.step(tick, () -> {
                for (int n = 0; n < 12; n++) {
                    int level = rig.level(2 * (n % 6), 0, 3 * (n / 6));
                    if (level > 0 && first[n] == 0) first[n] = signals.stepCount();
                    if (level == 0 && first[n] != 0 && last[n] == 0) last[n] = signals.stepCount();
                }
                leak[0] = Math.max(leak[0], rig.level(-1, -1, 0));
            });
        }
        test.step(117, () -> {
            for (int k = 0; k < 3; k++) {
                int due = new int[] {5, 20, 60}[k];
                var steps = new ArrayList<Long>();
                for (int n = 4 * k; n < 4 * k + 4; n++) steps.add(last[n] - first[n]);
                test.expect(steps.stream().allMatch(v -> v == due), "a target pulse lasts exactly " + due
                    + " signal steps whenever it is hit, got " + steps);
            }
            test.expect(leak[0] == 0, "a target pad does not power the block below it");
        });
        return 118;
    }

    // --- Slopes ---------------------------------------------------------------------------------

    private int slopes() {
        List<String> shapes = List.of("Rock_Stone_Brick_Half", "Rock_Stone_Brick_Stairs");
        var up = new ArrayList<Rig>();
        var down = new ArrayList<Rig>();
        for (int s = 0; s < 2; s++) {
            for (int n = 0; n < 4; n++) {
                up.add(new Rig(4 + n * 7, 244 + s * 5, 5, TURNS[n]));
                down.add(new Rig(4 + n * 7, 244 + s * 5, 18, TURNS[n]));
            }
        }
        test.step(4, () -> {
            for (int n = 0; n < 8; n++) {
                for (var rig : List.of(up.get(n), down.get(n))) {
                    invert(rig, shapes.get(n / 4));
                    rig.floor(0, 0, 0, WIRE);
                    rig.put(1, 1, 0, WIRE);
                }
                up.get(n).floor(-1, 0, 0, LEVER);
                up.get(n).use(-1, 0, 0);
                down.get(n).floor(2, 1, 0, LEVER);
                down.get(n).use(2, 1, 0);
            }
        });
        test.step(14, () -> {
            for (int s = 0; s < 2; s++) {
                var climbs = new ArrayList<Integer>();
                var falls = new ArrayList<Integer>();
                for (int n = 4 * s; n < 4 * s + 4; n++) {
                    climbs.add(up.get(n).level(1, 1, 0));
                    falls.add(down.get(n).level(1, 1, 0) == 15 ? down.get(n).level(0, 0, 0) : -1);
                }
                test.expect(climbs.stream().allMatch(v -> v == 14), "wire climbs an upside-down " + shapes.get(s) + ", got " + climbs);
                test.expect(falls.stream().allMatch(v -> v == 0), "power does not run back down an upside-down " + shapes.get(s) + ", got " + falls);
            }
        });
        return 15;
    }

    /** Find the native rotation that fills the top half of the cell, tall side toward the low wire. */
    private void invert(Rig rig, String id) {
        for (var rotation : RotationTuple.VALUES) {
            if (!Blocks.place(world, rig.x(1, 0), rig.oy, rig.z(1, 0), id, rotation)) continue;
            boolean top = false, bottom = false;
            for (var box : Blocks.boxes(world, rig.x(1, 0), rig.oy, rig.z(1, 0))) {
                top |= box.max.y > .99 && box.min.y > .4 && box.max.x - box.min.x > .99 && box.max.z - box.min.z > .99;
                bottom |= box.min.y < .01 && box.max.x - box.min.x > .99 && box.max.z - box.min.z > .99;
            }
            if (top && !bottom) return;
        }
        test.fail("no upside-down rotation for " + id);
    }

    // --- The game's own doors and explosives ----------------------------------------------------

    /** One door of the game in one setting. The line always arrives from behind it. */
    private record Doorway(Rig rig, String id, String setting) {
        private static final int AT = 2;

        void build(SignalParityTests tests) {
            int h = setting.equals("the top") ? id.endsWith("Large") ? 3 : id.endsWith("Medium") ? 2 : 1 : 0;
            for (int l = -3; l <= 3; l++) rig.put(AT, -1, l, STONE);
            if (setting.equals("a powered block")) {
                rig.put(1, 0, 0, STONE);
                rig.put(0, 0, 0, LEVER, WEST);
            } else {
                rig.floor(0, h, 0, LEVER);
                rig.floor(1, h, 0, WIRE);
                if (setting.equals("wire on both sides")) rig.floor(3, 0, 0, WIRE);
            }
            if (!setting.equals("a live wire")) rig.aim(AT, 0, 0, id, EAST);
        }

        void lever() { rig.use(0, setting.equals("the top") ? id.endsWith("Large") ? 3 : id.endsWith("Medium") ? 2 : 1 : 0, 0); }
        String state(World world) { return Blocks.state(world, rig.x(AT, 0), rig.oy, rig.z(AT, 0)); }
        boolean open(World world) { return state(world).startsWith("OpenDoor"); }

        /** The game won't let a hand open a door with something on both sides. */
        boolean handy() { return !setting.equals("wire on both sides"); }

        /** What a player's hand does to it, swinging away from the line. */
        void hand(World world, boolean open) {
            if (open(world) == open || open && !handy()) return;
            int x = rig.x(AT, 0), z = rig.z(AT, 0);
            boolean both = Blocks.type(world, x, rig.oy, z).getBlockForState("OpenDoorIn") != null;
            Blocks.setState(world, x, rig.oy, z, open ? both ? "OpenDoorIn" : "OpenDoorOut" : state(world).replace("Open", "Close"));
        }

        @Override public String toString() { return id + " beside " + setting + " facing " + rig.front; }
    }

    private int gameDoors() {
        String door = "Furniture_Crude_Door", trapdoor = "Furniture_Crude_Trapdoor", gate = "Wood_Softwood_Fence_Gate";
        String medium = "Furniture_Human_Ruins_Door_Medium", large = "Furniture_Human_Ruins_Door_Large";
        String[][] kinds = {
            {door, "a wire"}, {trapdoor, "a wire"}, {gate, "a wire"}, {medium, "a wire"},
            // The large ones need the room in the middle rows.
            {door, "the top"}, {large, "a wire"}, {large, "the top"}, {medium, "the top"},
            {door, "a powered block"}, {trapdoor, "a powered block"}, {door, "wire on both sides"}, {gate, "wire on both sides"},
            {door, "a live wire"}, {large, "a live wire"}, {trapdoor, "a live wire"}, {gate, "a live wire"}};
        var doors = new ArrayList<Doorway>();
        for (int k = 0; k < kinds.length; k++) {
            // Sixteen to a layer, each kind once in every direction.
            for (int n = 0; n < 4; n++) {
                int cell = k % 4 * 4 + n;
                doors.add(new Doorway(new Rig(4 + cell % 4 * 8, 290 + k / 4 * 7, 4 + cell / 4 * 8, TURNS[n]), kinds[k][0], kinds[k][1]));
            }
        }
        Runnable levers = () -> doors.forEach(Doorway::lever);
        test.step(4, () -> doors.forEach(d -> d.build(this)));
        test.step(12, () -> {
            doors(doors, false, "start closed");
            levers.run();
        });
        test.step(20, () -> {
            for (var d : doors) if (d.setting.equals("a live wire")) d.rig.aim(Doorway.AT, 0, 0, d.id, EAST);
        });
        test.step(28, () -> {
            doors(doors, true, "open while powered");
            levers.run();
        });
        test.step(36, () -> {
            doors(doors, false, "close when the power stops");
            doors.forEach(d -> d.hand(world, true));
        });
        test.step(44, () -> {
            doors(doors.stream().filter(Doorway::handy).toList(), true, "stay open when opened by hand");
            levers.run();
        });
        test.step(52, () -> {
            doors(doors, true, "stay open when power reaches an open door");
            levers.run();
        });
        test.step(60, () -> {
            doors(doors, false, "close after a pulse, even if opened by hand before it");
            levers.run();
        });
        test.step(68, () -> doors.forEach(d -> d.hand(world, false)));
        test.step(76, () -> {
            doors(doors, false, "stay shut by hand while the power is steady");
            levers.run();
        });
        test.step(84, levers);
        test.step(92, () -> {
            doors(doors, true, "open again on the next signal");
            var lost = new ArrayList<Doorway>();
            for (var d : doors) {
                if (!d.setting.equals("wire on both sides")) continue;
                if (d.rig.level(1, 0, 0) != 15 || signals.strength(d.rig.x(3, 0), d.rig.oy, d.rig.z(3, 0)) != 0
                    || !WIRE.equals(Blocks.withoutState(Blocks.type(world, d.rig.x(3, 0), d.rig.oy, d.rig.z(3, 0))).getId())) lost.add(d);
            }
            test.expect(lost.isEmpty(), "a door swinging over wire on both sides leaves the wire alone, not at " + lost);
            // Take the doors out from under steady power and put new ones in.
            for (var d : doors) test.place(d.rig.x(Doorway.AT, 0), d.rig.oy, d.rig.z(Doorway.AT, 0), "air", UP);
        });
        test.step(100, () -> {
            for (var d : doors) d.rig.aim(Doorway.AT, 0, 0, d.id, EAST);
        });
        test.step(108, () -> doors(doors, true, "open when placed beside live wiring"));
        return 109;
    }

    private void doors(List<Doorway> doors, boolean open, String what) {
        var wrong = new ArrayList<String>();
        for (var d : doors) if (!d.state(world).isEmpty() && d.open(world) != open && !(d.setting.equals("a live wire") && what.equals("start closed"))) {
            wrong.add(d + " is " + d.state(world));
        }
        test.expect(wrong.isEmpty(), "the game's doors, trapdoors and gates " + what + ", " + wrong.size() + " of " + doors.size()
            + " wrong" + (wrong.isEmpty() ? "" : ": " + wrong.subList(0, Math.min(4, wrong.size()))));
    }

    /** Each is taken away as soon as it is lit, before it can go off. */
    private int explosives() {
        String[] ids = {"Throwable_Explosive_Barrel", "Debug_Explosive"};
        var rigs = new ArrayList<Rig>();
        for (int n = 0; n < 8; n++) rigs.add(new Rig(4 + n % 4 * 8, 283, 6 + n / 4 * 12, TURNS[n % 4]));
        boolean[] early = new boolean[8], lit = new boolean[8];
        test.step(4, () -> {
            for (int n = 0; n < 8; n++) {
                var rig = rigs.get(n);
                rig.floor(0, 0, 0, LEVER);
                rig.floor(1, 0, 0, WIRE);
                rig.floor(2, 0, 0, ids[n / 4]);
            }
        });
        for (int tick = 5; tick <= 24; tick++) {
            int now = tick;
            test.step(tick, () -> {
                if (now == 12) for (var rig : rigs) rig.use(0, 0, 0);
                for (int n = 0; n < 8; n++) {
                    var rig = rigs.get(n);
                    if (!"Exploding".equals(Blocks.state(world, rig.x(2, 0), rig.oy, rig.z(2, 0)))) continue;
                    (now <= 12 ? early : lit)[n] = true;
                    test.place(rig.x(2, 0), rig.oy, rig.z(2, 0), "air", UP);
                }
            });
        }
        test.step(25, () -> {
            for (int k = 0; k < 2; k++) {
                int ready = 0;
                for (int n = 4 * k; n < 4 * k + 4; n++) if (lit[n] && !early[n]) ready++;
                test.expect(ready == 4, "a signal lights " + ids[k] + ", " + ready + " of 4");
            }
            for (var rig : rigs) test.place(rig.x(2, 0), rig.oy, rig.z(2, 0), "air", UP);
        });
        return 26;
    }
}
