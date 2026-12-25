package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.Frozen;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** What a piston does to plants, fittings, creatures and loose items in its way, in every direction. */
final class PistonParityTests {
    private static final String PISTON = "Signals_Piston";
    private static final String STICKY = "Signals_Sticky_Piston";
    private static final String HEAD = "Signals_Piston_Head";
    private static final String POWER = "Signals_Constant";
    private static final String OBSERVER = "Signals_Observer";
    private static final String NOTE = "Signals_Note_Block";
    private static final String PAD = "Signals_Target_Pad";
    private static final String STONE = "Rock_Stone";
    private static final String SOIL = "Soil_Dirt_Tilled";
    private static final String WALL = "Rock_Bedrock";
    private static final String STICK = "Ingredient_Stick";
    private static final String AIR = BlockType.EMPTY_KEY;
    private static final Direction[] TURNS = {EAST, SOUTH, WEST, NORTH};

    /** The base stands at -1 and its head comes out at 0. Power arrives at -2, or leaves for a pull. */
    private record Case(String what, boolean pull, Consumer<Rig> build, Consumer<Rig> late, Predicate<Rig> due) {}

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Case> cases = new ArrayList<>();
    private final Map<Rig, Ref<EntityStore>> marked = new HashMap<>();
    /** Something that only shows for a moment, by the name of its case. */
    private final Map<String, Predicate<Rig>> signs = new HashMap<>();
    private final Set<Rig> seen = new HashSet<>();

    PistonParityTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    private void push(String what, Consumer<Rig> build, Consumer<Rig> late, Predicate<Rig> due) {
        cases.add(new Case(what, false, build, late, due));
    }

    /** Something in front of the head, standing on a floor. */
    private void sweeps(String what, String floor, String id, String state, String drop) {
        push("a piston breaks " + what, rig -> {
            rig.put(0, -1, 0, floor);
            rig.put(0, 0, 0, id);
            if (state != null) Blocks.setState(world, rig.x(0, 0), rig.oy, rig.z(0, 0), state);
        }, null, rig -> rig.is(0, 0, 0, HEAD) && !rig.is(0, 1, 0, id) && dropped(rig, drop));
    }

    int schedule() {
        sweeps("ripe wheat", SOIL, "Plant_Crop_Wheat_Block", "StageFinal", "");
        sweeps("a ripe pumpkin", SOIL, "Plant_Crop_Pumpkin_Block", "StageFinal", "");
        sweeps("grass", STONE, "Plant_Grass_Lush", null, null);
        sweeps("a cactus", STONE, "Plant_Cactus_1", null, "");
        sweeps("a torch", STONE, "Furniture_Crude_Torch", null, "");
        sweeps("tall reeds", STONE, "Plant_Reeds_Wet", null, null);
        sweeps("Signal Wire", STONE, "Signals_Wire", null, "Signals_Wire");
        sweeps("a Signal Torch", STONE, "Signals_Torch", null, "Signals_Torch");
        push("a pushed stone breaks the pumpkin ahead of it", rig -> {
            rig.put(0, 0, 0, STONE);
            rig.put(1, -1, 0, SOIL);
            rig.put(1, 0, 0, "Plant_Crop_Pumpkin_Block");
            Blocks.setState(world, rig.x(1, 0), rig.oy, rig.z(1, 0), "StageFinal");
        }, null, rig -> rig.is(0, 0, 0, HEAD) && rig.is(1, 0, 0, STONE) && dropped(rig, ""));
        push("a pushed stone leaves its torch and lever behind as items", rig -> {
            rig.put(0, 0, 0, STONE);
            rig.put(0, 1, 0, "Furniture_Crude_Torch");
            rig.put(0, 0, 1, "Signals_Lever", NORTH);
        }, null, rig -> rig.is(1, 0, 0, STONE) && rig.is(0, 1, 0, AIR) && rig.is(0, 0, 1, AIR)
            && dropped(rig, "Furniture_Crude_Torch") && dropped(rig, "Signals_Lever"));
        push("a fence moves away from its neighbour", rig -> {
            rig.put(0, -1, 0, STONE);
            rig.put(1, -1, 0, STONE);
            rig.put(0, 0, 0, "Wood_Softwood_Fence");
            rig.put(0, 0, 1, "Wood_Softwood_Fence");
        }, null, rig -> rig.is(0, 0, 0, HEAD) && rig.is(1, 0, 0, "Wood_Softwood_Fence"));
        cases.add(new Case("a sticky piston leaves grass where it stands", true, rig -> {},
            rig -> {
                rig.put(1, -1, 0, STONE);
                rig.put(1, 0, 0, "Plant_Grass_Lush");
            }, rig -> rig.is(0, 0, 0, AIR) && rig.is(1, 0, 0, "Plant_Grass_Lush")));
        push("a piston that can't move its load breaks nothing", rig -> {
            rig.put(0, 0, 0, "Signals_Bonding_Block");
            rig.put(1, 0, 0, WALL);
            rig.put(0, 0, 1, STONE);
            rig.put(1, -1, 1, SOIL);
            rig.put(1, 0, 1, "Plant_Crop_Wheat_Block");
        }, null, rig -> rig.is(0, 0, 0, "Signals_Bonding_Block") && rig.is(1, 0, 1, "Plant_Crop_Wheat_Block"));
        push("a piston pushes a creature along", rig -> lane(rig, 3), rig -> chicken(rig, 0, 0),
            rig -> rig.is(0, 0, 0, HEAD) && ahead(rig) > 1);
        push("a pushed stone pushes the creature ahead of it", rig -> {
            lane(rig, 3);
            rig.put(0, 0, 0, STONE);
        }, rig -> chicken(rig, 1, 0), rig -> rig.is(1, 0, 0, STONE) && ahead(rig) > 2);
        push("a creature with nowhere to go doesn't stop a piston", rig -> {
            lane(rig, 0);
            rig.put(1, 0, 0, WALL);
            rig.put(0, 1, 0, WALL);
        }, rig -> chicken(rig, 0, 0), rig -> rig.is(0, 0, 0, HEAD) && marked.get(rig) != null && marked.get(rig).isValid());
        push("a piston facing up lifts the creature on its stone", rig -> {
            rig.put(1, -1, 1, PISTON);
            rig.put(1, 0, 1, STONE);
            for (int h = 1; h <= 2; h++) {
                for (int[] side : new int[][] {{0, 1}, {2, 1}, {1, 0}, {1, 2}}) rig.put(side[0], h, side[1], STONE);
            }
        }, rig -> {
            var at = rig.middle(1, 1.02, 1);
            chicken(rig, at);
            rig.put(1, -2, 1, POWER);
        }, rig -> rig.is(1, 0, 1, HEAD) && rig.is(1, 1, 1, STONE) && height(rig) > 1.9);
        push("a loose item with a wall behind it doesn't stop a piston", rig -> {
            lane(rig, 0);
            rig.put(1, 0, 0, WALL);
            Vector3d at = rig.middle(0, .3, 0);
            DroppedItems.drop(world, at.x, at.y, at.z, new ItemStack(STICK, 3));
        }, null, rig -> rig.is(0, 0, 0, HEAD) && dropped(rig, STICK));
        return Math.max(run(), pulses(cases.size() / 4 + 1));
    }

    /** Signal parts that travel with the load, the ones that break and the ones that stay put. */
    int moves() {
        for (var way : List.of(EAST, WEST, UP, NORTH)) {
            push("a piston pushes a piston facing " + way, rig -> rig.put(0, 0, 0, PISTON, way), null,
                rig -> rig.is(0, 0, 0, HEAD) && rig.is(1, 0, 0, PISTON) && facing(rig, 1) == rig.turn(way));
        }
        push("a piston pushes a sticky piston", rig -> rig.put(0, 0, 0, STICKY, UP), null,
            rig -> rig.is(0, 0, 0, HEAD) && rig.is(1, 0, 0, STICKY));
        push("a pushed observer sends a pulse", rig -> {
            rig.put(0, 0, 0, OBSERVER, UP);
            rig.put(1, -1, 0, "Signals_Lamp");
        }, null, rig -> rig.is(1, 0, 0, OBSERVER) && seen.contains(rig));
        signs.put("a pushed observer sends a pulse", rig -> "On".equals(state(rig, 1, -1)));
        push("a pushed note block keeps its tune", rig -> {
            rig.put(0, 0, 0, NOTE);
            Blocks.setState(world, rig.x(0, 0), rig.oy, rig.z(0, 0), "Pitch5");
        }, null, rig -> rig.is(1, 0, 0, NOTE) && "Pitch5".equals(state(rig, 1, 0)));
        push("a note block pushed onto power plays", rig -> {
            rig.put(0, 0, 0, NOTE);
            Blocks.setState(world, rig.x(0, 0), rig.oy, rig.z(0, 0), "Pitch5");
            rig.put(1, -1, 0, POWER);
        }, null, rig -> rig.is(1, 0, 0, NOTE) && "Lit5".equals(state(rig, 1, 0)));
        push("a piston pushes a Target Pad", rig -> rig.put(0, 0, 0, PAD), null,
            rig -> rig.is(0, 0, 0, HEAD) && rig.is(1, 0, 0, PAD));
        sweeps("a bell", STONE, "Signals_Bell", null, "Signals_Bell");
        sweeps("a repeater", STONE, "Signals_Repeater", null, "Signals_Repeater");
        sweeps("a lever", STONE, "Signals_Lever", null, "Signals_Lever");
        for (String id : List.of("Signals_Hopper", "Signals_Dropper", "Signals_Item_Tube", "Signals_Utility_Dispenser")) {
            push("a piston can't push " + id, rig -> rig.put(0, 0, 0, id), null, rig -> rig.is(0, 0, 0, id) && rig.is(1, 0, 0, AIR));
        }
        push("a piston can't push an extended piston", rig -> {
            rig.put(0, 0, 0, PISTON, UP);
            rig.put(0, -1, 0, POWER);
        }, null, rig -> rig.is(0, 0, 0, PISTON) && rig.is(0, 1, 0, HEAD) && rig.is(1, 0, 0, AIR));
        push("a piston moves the piston that fires at the same moment", rig -> rig.put(0, 0, 0, PISTON, UP),
            rig -> rig.put(0, -1, 0, POWER),
            rig -> rig.is(0, 0, 0, HEAD) && rig.is(1, 0, 0, PISTON) && rig.is(1, 1, 0, AIR) && rig.is(0, 1, 0, AIR));
        for (String id : List.of(OBSERVER, PISTON)) {
            cases.add(new Case("a sticky piston pulls back " + id, true, rig -> {}, rig -> rig.put(1, 0, 0, id, UP),
                rig -> rig.is(0, 0, 0, id) && rig.is(1, 0, 0, AIR)));
        }
        return run();
    }

    private static final String DOOR = "Furniture_Crude_Door", TALL = "Furniture_Human_Ruins_Door_Large",
        SLIDING = "Signals_Automatic_Door", TRAPDOOR = "Furniture_Crude_Trapdoor", GATE = "Wood_Softwood_Fence_Gate";

    /** A door breaks and drops. Trapdoors and gates travel, open or shut, and mind the power where they land. */
    int doors() {
        for (String id : List.of(DOOR, TALL, SLIDING)) {
            push("a piston breaks " + id, rig -> {
                rig.put(0, -1, 0, STONE);
                rig.aim(0, 0, 0, id, EAST);
            }, null, rig -> rig.is(0, 0, 0, HEAD) && rig.is(0, 1, 0, AIR) && once(rig, id));
            push("a pushed stone breaks " + id, rig -> {
                rig.put(0, 0, 0, STONE);
                rig.put(1, -1, 0, STONE);
                rig.aim(1, 0, 0, id, EAST);
            }, null, rig -> rig.is(1, 0, 0, STONE) && rig.is(1, 1, 0, AIR) && once(rig, id));
            cases.add(new Case("a sticky piston leaves " + id + " where it stands", true, rig -> {}, rig -> {
                rig.put(1, -1, 0, STONE);
                rig.aim(1, 0, 0, id, SOUTH);
            }, rig -> rig.is(0, 0, 0, AIR) && rig.is(1, 0, 0, id) && rig.is(1, 1, 0, id)));
        }
        push("a piston breaks a door by its upper half", rig -> rig.aim(0, -1, 0, DOOR, EAST), null,
            rig -> rig.is(0, 0, 0, HEAD) && rig.is(0, -1, 0, AIR) && once(rig, DOOR));
        for (String id : List.of(TRAPDOOR, GATE, "Signals_Trapdoor", "Signals_Gate", "Signals_Automatic_Gate")) {
            for (var way : id.equals(GATE) ? List.of(EAST, SOUTH, WEST) : List.of(EAST)) {
                push("a piston pushes a shut " + id + " facing " + way, rig -> rig.aim(0, 0, 0, id, way), null,
                    rig -> rig.is(0, 0, 0, HEAD) && travelled(rig, 1, id, way) && !open(rig, 1));
                push("a piston pushes an open " + id + " facing " + way, rig -> rig.aim(0, 0, 0, id, way),
                    rig -> swing(rig, 0), rig -> rig.is(0, 0, 0, HEAD) && travelled(rig, 1, id, way) && open(rig, 1));
            }
            cases.add(new Case("a sticky piston pulls back an open " + id, true, rig -> {}, rig -> {
                rig.aim(1, 0, 0, id, SOUTH);
                swing(rig, 1);
            }, rig -> rig.is(1, 0, 0, AIR) && travelled(rig, 0, id, SOUTH) && open(rig, 0)));
        }
        for (String id : List.of(TRAPDOOR, GATE, "Signals_Trapdoor", "Signals_Gate")) {
            push(id + " pushed away from its power shuts", rig -> {
                rig.aim(0, 0, 0, id, EAST);
                rig.put(0, 0, 1, POWER);
            }, rig -> test.expect(open(rig, 0), "power opens " + id + " · " + rig.where(0, 0, 0)),
                rig -> travelled(rig, 1, id, EAST) && !open(rig, 1));
            push(id + " pushed into power opens", rig -> {
                rig.aim(0, 0, 0, id, EAST);
                rig.put(1, 0, 1, POWER);
            }, null, rig -> travelled(rig, 1, id, EAST) && open(rig, 1));
        }
        push("an open gate's leaf gives way to a pushed stone", rig -> {
            rig.put(0, 0, 0, STONE);
            rig.aim(1, 0, 1, GATE, SOUTH);
        }, rig -> {
            for (String state : List.of("OpenDoorOut", "OpenDoorIn")) {
                Blocks.fitState(world, rig.x(1, 1), rig.oy, rig.z(1, 1), state);
                if (rig.is(1, 0, 0, GATE)) return;
            }
            test.fail("no leaf in the way at " + rig.where(1, 0, 0));
        }, rig -> rig.is(1, 0, 0, STONE) && rig.is(1, 0, 1, GATE)
            && Blocks.state(world, rig.x(1, 1), rig.oy, rig.z(1, 1)).startsWith("OpenDoor"));
        push("a Bonding Block takes a gate along", rig -> {
            rig.put(0, 0, 0, "Signals_Bonding_Block");
            rig.aim(0, 0, 1, GATE, SOUTH);
        }, null, rig -> rig.is(1, 0, 0, "Signals_Bonding_Block") && rig.is(1, 0, 1, GATE) && rig.is(0, 0, 1, AIR));
        return run();
    }

    private boolean open(Rig rig, int a) {
        String state = state(rig, a, 0);
        return state.startsWith("OpenDoor") || state.startsWith("Open") || state.equals("Manual") || state.equals("Moving");
    }

    /** By hand, which also keeps the sliding gate latched. */
    private void swing(Rig rig, int a) {
        int px = rig.x(a, 0), pz = rig.z(a, 0);
        if (rig.is(a, 0, 0, "Signals_Automatic_Gate")) {
            ControlInteraction.adjust(world, rig.pos(a, 0, 0), false);
            return;
        }
        if (rig.is(a, 0, 0, GATE)) {
            // Its leaf needs the one side that is free.
            for (String way : List.of("OpenDoorOut", "OpenDoorIn")) {
                Blocks.fitState(world, px, rig.oy, pz, way);
                if (Blocks.spaces(world, px, rig.oy, pz).length == cells(rig, GATE)) return;
            }
            test.fail("no room for the leaf at " + rig.where(a, 0, 0));
            return;
        }
        var control = MachineControls.at(Blocks.type(world, px, rig.oy, pz));
        if (control == null ? !LeverInteraction.use(world, px, rig.oy, pz) : !control.press(world, px, rig.oy, pz))
            test.fail("could not open " + state(rig, a, 0) + " at " + rig.where(a, 0, 0));
    }

    /** The same block the same way round, with every space it needs and nothing left behind or dropped. */
    private boolean travelled(Rig rig, int a, String id, Direction way) {
        int px = rig.x(a, 0), pz = rig.z(a, 0);
        var turned = rig.turn(way);
        if (!rig.is(a, 0, 0, id) || Blocks.rotation(world, px, rig.oy, pz).index() != SignalPlacement.along(turned.dx, turned.dz).index()
                || !items(rig).isEmpty()) return false;
        int cells = cells(rig, id);
        for (long space : Blocks.spaces(world, px, rig.oy, pz)) {
            if (Blocks.origin(world, BlockPos.x(space), BlockPos.y(space), BlockPos.z(space)) != rig.pos(a, 0, 0)) return false;
            cells--;
        }
        return cells == 0;
    }

    private int cells(Rig rig, String id) {
        int cells = 0;
        for (int i = -3; i <= 3; i++) for (int l = -3; l <= 3; l++) if (rig.is(i, 0, l, id)) cells++;
        return cells;
    }

    private boolean once(Rig rig, String id) { return items(rig).equals(List.of(id)); }

    private Direction facing(Rig rig, int a) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, rig.x(a, 0), rig.oy, rig.z(a, 0)), 0, 1, 0));
    }

    private String state(Rig rig, int a, int h) { return Blocks.state(world, rig.x(a, 0), rig.oy + h, rig.z(a, 0)); }

    private int run() {
        var rigs = new ArrayList<List<Rig>>();
        for (int k = 0; k < cases.size(); k++) {
            var turned = new ArrayList<Rig>();
            for (int n = 0; n < 4; n++) {
                turned.add(new Rig(test, world, x + 4 + n * 8, y + k / 4 * 6, z + 4 + k % 4 * 8, TURNS[n]));
            }
            rigs.add(turned);
        }
        test.step(4, () -> each(rigs, (c, rig) -> {
            // Items fall onto this floor, not into the rig below.
            for (int a = -3; a <= 3; a++) for (int l = -3; l <= 3; l++) rig.put(a, -2, l, STONE);
            c.build.accept(rig);
            rig.put(-1, 0, 0, c.pull ? STICKY : PISTON, EAST);
            if (c.pull) rig.put(-2, 0, 0, POWER);
        }));
        test.step(20, () -> each(rigs, (c, rig) -> {
            if (c.late != null) c.late.accept(rig);
            rig.put(-2, 0, 0, c.pull ? "air" : POWER);
        }));
        for (int tick = 21; tick < 44 && !signs.isEmpty(); tick++) {
            test.step(tick, () -> each(rigs, (c, rig) -> {
                var sign = signs.get(c.what);
                if (sign != null && sign.test(rig)) seen.add(rig);
            }));
        }
        test.step(44, () -> {
            for (int k = 0; k < cases.size(); k++) {
                var wrong = new ArrayList<Direction>();
                for (var rig : rigs.get(k)) if (!cases.get(k).due.test(rig)) wrong.add(rig.front);
                String detail = wrong.isEmpty() ? "" : " · not facing " + wrong + " · " + picture(rigs.get(k).get(List.of(TURNS).indexOf(wrong.getFirst())));
                test.expect(wrong.isEmpty(), cases.get(k).what + detail);
            }
            for (var bird : marked.values()) {
                if (bird != null && bird.isValid()) bird.getStore().removeEntity(bird, RemoveReason.REMOVE);
            }
        });
        return 45;
    }

    /** A pulse gate gives two steps of power, as short as an observer's. */
    private int pulses(int layer) {
        var rigs = new ArrayList<Rig>();
        for (int n = 0; n < 4; n++) rigs.add(new Rig(test, world, x + 4 + n * 8, y + layer * 6, z + 4, TURNS[n]));
        test.step(4, () -> {
            for (var rig : rigs) {
                rig.put(-2, -1, 0, STONE);
                rig.aim(-2, 0, 0, "Signals_Pulse_Gate", EAST);
                rig.put(-1, 0, 0, STICKY, EAST);
                rig.put(0, 0, 0, STONE);
            }
        });
        for (int pulse = 0; pulse < 4; pulse++) {
            int start = 20 + pulse * 32, at = pulse % 2 == 0 ? 1 : 0;
            String what = pulse % 2 == 0 ? "a short pulse leaves the stone out, pulse " : "the next one pulls it back, pulse ";
            int count = pulse + 1;
            test.step(start, () -> { for (var rig : rigs) rig.put(-3, 0, 0, POWER); });
            test.step(start + 16, () -> { for (var rig : rigs) rig.put(-3, 0, 0, "air"); });
            test.step(start + 30, () -> {
                var wrong = new ArrayList<Direction>();
                for (var rig : rigs) if (!rig.is(at, 0, 0, STONE) || !rig.is(1 - at, 0, 0, AIR)) wrong.add(rig.front);
                test.expect(wrong.isEmpty(), what + count + (wrong.isEmpty() ? "" : " · not facing " + wrong + " · " + picture(rigs.getFirst())));
            });
        }
        return 147;
    }

    private interface Step { void run(Case c, Rig rig); }

    private void each(List<List<Rig>> rigs, Step step) {
        for (int k = 0; k < rigs.size(); k++) for (var rig : rigs.get(k)) step.run(cases.get(k), rig);
    }

    /** A floor and two walls, so that a bird can only walk along the stroke. */
    private void lane(Rig rig, int length) {
        for (int a = 0; a <= length; a++) {
            rig.put(a, -1, 0, STONE);
            rig.put(a, 0, 1, STONE);
            rig.put(a, 0, -1, STONE);
        }
        if (length > 0) rig.put(length, 0, 0, STONE);
    }

    private void chicken(Rig rig, int a, int h) { chicken(rig, rig.middle(a, h + .02, 0)); }

    private void chicken(Rig rig, Vector3d at) {
        var config = world.getWorldConfig();
        boolean spawning = config.isSpawningNPC();
        config.setSpawningNPC(true);
        try {
            var bird = NPCPlugin.get().spawnNPC(world.getEntityStore().getStore(), "Chicken", null, at,
                new Rotation3f());
            if (bird == null) test.fail("no chicken in the rig at " + rig.where(0, 0, 0));
            else {
                // Only the stroke may move it.
                bird.first().getStore().ensureComponent(bird.first(), Frozen.getComponentType());
                marked.put(rig, bird.first());
            }
        } finally {
            config.setSpawningNPC(spawning);
        }
    }

    /** How far along the stroke the marked creature stands. */
    private double ahead(Rig rig) {
        var bird = marked.get(rig);
        if (bird == null || !bird.isValid()) return Double.NaN;
        var at = bird.getStore().getComponent(bird, TransformComponent.getComponentType()).getPosition();
        var from = rig.middle(0, 0, 0);
        return .5 + (at.x - from.x) * rig.front.dx + (at.z - from.z) * rig.front.dz;
    }

    private double height(Rig rig) {
        var bird = marked.get(rig);
        return bird == null || !bird.isValid() ? Double.NaN
            : bird.getStore().getComponent(bird, TransformComponent.getComponentType()).getPosition().y - rig.oy;
    }

    private List<String> items(Rig rig) {
        var low = new Vector3d(rig.ox - 3, rig.oy - 2, rig.oz - 3);
        var found = new ArrayList<String>();
        for (var ref : DroppedItems.within(world, low, new Vector3d(low).add(7, 6, 7))) {
            var stack = ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack();
            if (!ItemStack.isEmpty(stack)) found.add(stack.getItemId());
        }
        return found;
    }

    /** Null expects nothing in particular and an empty id expects any item. */
    private boolean dropped(Rig rig, String id) {
        return id == null || (id.isEmpty() ? !items(rig).isEmpty() : items(rig).contains(id));
    }

    private String picture(Rig rig) {
        var row = new ArrayList<String>();
        for (int a = -1; a < 3; a++) row.add(Blocks.type(world, rig.x(a, 0), rig.oy, rig.z(a, 0)).getId());
        return row + " items " + items(rig) + (marked.containsKey(rig) ? " bird at " + ahead(rig) : "")
            + " · " + Inspector.inspect(world, rig.x(-1, 0), rig.oy, rig.z(-1, 0));
    }
}
