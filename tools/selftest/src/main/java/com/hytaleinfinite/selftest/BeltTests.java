package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hytaleinfinite.kinetic.workshop.DivingSuit;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.BeltChange;
import com.hytaleinfinite.kinetic.belt.BeltPath;
import com.hytaleinfinite.kinetic.belt.Belts;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Belts: how they're put up between two shafts, what they carry and where that goes, and how they
 * come down. Each rig's belt starts at the same z and runs south from there, a row of them side by
 * side in a section of the world of their own.
 */
final class BeltTests {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STONE = "Rock_Stone";
    private static final String PRESS = "Kinetic_Press";
    private static final String STICK = "Ingredient_Stick";
    private static final String WHEAT = "Plant_Crop_Wheat_Item";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String IRON_PLATE = "Kinetic_Plate_Iron";
    private static final String OUTLINE = "Kinetic_Outline_Shaft";
    private static final String EMPTY = BlockType.EMPTY_KEY;
    private static final String[] PARTS = {"Start", "Middle", "Pulley", "End", "Start_Bare", "End_Bare",
        "Slope_Low", "Slope_Middle", "Slope_Pulley", "Slope_High"};
    /** How far a belt that turns at 64 RPM goes in a tick, in blocks. */
    private static final double SLOW = 64 * Belts.BLOCKS_PER_TURN / 60 / 30;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int y;
    private final int oz;
    /** Where every rig's belt starts, in z. */
    private final int z0;
    /** And in x, rig by rig. */
    private final int line;
    private final int blocked;
    private final int off;
    private final int back;
    private final int pressed;
    private final int slope;
    private final int pulley;
    private final int broken;
    private final int built;
    /** The row of shafts that can't be joined, in z. */
    private final int zr;

    private double lineWas;
    private double slopeWas;

    BeltTests(SelfTest test, World world, int ox, int y, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.y = y;
        this.oz = oz;
        z0 = oz + 2;
        line = ox + 2;
        blocked = ox + 5;
        off = ox + 8;
        back = ox + 11;
        pressed = ox + 14;
        slope = ox + 17;
        pulley = ox + 20;
        broken = ox + 23;
        built = ox + 26;
        zr = oz + 11;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 2, this::speedUp);
        test.step(from + 4, () -> {
            checkBuilt();
            checkRefused();
            checkPulley();
        });
        test.step(from + 5, this::fill);
        test.step(from + 6, () -> {
            lineWas = first(Belts.places(world, line, y, z0));
            slopeWas = first(Belts.places(world, slope, y, z0));
            test.when(this::underPress, 60, this::checkUnderPress);
        });
        test.step(from + 9, () -> insert(blocked, STICK, 1));
        test.step(from + 13, () -> insert(blocked, STICK, 1));
        test.step(from + 16, () -> {
            checkCarried();
            checkSlope();
        });
        test.step(from + 20, () -> insert(broken, WHEAT, 2));
        test.step(from + 26, this::checkLoose);
        test.step(from + 30, this::checkQueued);
        test.step(from + 31, this::breakOne);
        test.step(from + 36, this::checkBroken);
        test.step(from + 45, this::checkPickedUp);
        test.step(from + 46, this::checkUse);
        test.step(from + 50, this::checkOffTheEnds);
        test.step(from + 51, () -> test.when(() -> inChest(line, y, z0 + 6, WHEAT) == 4 && inChest(line, y, z0 + 6, STICK) == 1, 200, this::checkIntoChest));
        test.step(from + 52, () -> test.when(() -> inChest(slope, y + 3, z0 + 4, STICK) == 1, 200, this::checkUpTheSlope));
        test.step(from + 53, () -> test.when(() -> inChest(pressed, y, z0 + 5, IRON_PLATE) == 3, 400, this::checkPressed));
        test.step(from + 8, () -> {
            var grain = new ItemStack(WHEAT, 7);
            var top = ItemLookup.find(world, ox + 19, y, zr + 5, Direction.UP);
            test.expect(com.hytaleinfinite.kinetic.machine.Crushers.fromBelt(world, ox + 19, y, zr + 7,
                    Direction.NORTH, grain) == -1, "a belt running against the wheels can pass the gap");
            test.expect(top != null && top.insert(grain, false) == 7, "load a belt under two horizontal crushing wheels");
            crush(WHEAT, 7);
        });
        test.step(from + 23, () -> crush(WHEAT, 7));
        test.step(from + 38, () -> crush("Signals_Lever", 1));
        test.step(from + 210, () -> {
            int across = inChest(ox + 19, y, zr + 10, "Ingredient_Flour");
            int left = inChest(ox + 19, y, zr + 10, WHEAT);
            test.expect(across == 1 && left == 2,
                "flat wheels draw from the belt and drop the result ahead · " + across + " flour, " + left + " grain");
            int flour = inChest(ox + 14, y, zr + 10, "Ingredient_Flour");
            int grain = inChest(ox + 14, y, zr + 10, WHEAT);
            test.expect(flour == 2 && grain == 4 && inChest(ox + 14, y, zr + 10, "Signals_Lever") == 1,
                "overhead wheels return flour and unused wheat once while unrelated cargo passes · " + flour + " flour, " + grain + " grain");
        });
        test.step(from + 69, () -> test.expect(Blocks.state(world, ox + 8, y + 2, zr + 6).startsWith("Extended"),
            "a side-facing belt funnel reaches out above the incline"));
        test.step(from + 73, () -> test.expect(inChest(ox + 9, y + 2, zr + 6, STICK) == 4,
            "a side funnel collects on the incline before the load reaches the top"));
        test.step(from + 80, () -> test.expect(inChest(ox + 26, y + 1, zr + 7, WHEAT) == 5
            && Belts.things(world, ox + 25, y, zr + 5).isEmpty(), "a rising chute lifts the remaining stack from a moving belt into its side chest"));
        test.step(from + 96, () -> BeltRiderTests.run(test, world, line, back, y, z0));
        test.step(from + 132, () -> insert(line, "Signals_Lever", 1));
        test.step(from + 144, () -> insert(line, "Signals_Button", 1));
        test.step(from + 148, () -> {
            List<String> displays = shown(line);
            for (String id : List.of("Signals_Lever", "Signals_Button")) {
                test.expect(displays.stream().anyMatch(item -> item.startsWith(id + " ")),
                    "the moving belt displays the original " + id + " item");
            }
        });
        test.step(from + 228, () -> test.expect(inChest(line, y, z0 + 6, "Signals_Lever") == 1
            && inChest(line, y, z0 + 6, "Signals_Button") == 1, "both displayed switches reach the chest once"));
        return from + 229;
    }

    /** Takes away everything the last run left, the world being kept; and lays a floor. */
    private void clear() {
        for (int x = ox; x <= ox + 29; x++) {
            for (int z = oz - 1; z <= oz + 27; z++) {
                for (int dy = 0; dy <= 6; dy++) {
                    Blocks.place(world, x, y + dy, z, "air", Direction.UP);
                    Fluids.set(world, x, y + dy, z, null, 0);
                }
                Blocks.place(world, x, y - 1, z, STONE, Direction.UP);
            }
        }
    }

    private void build() {
        DroppedItems.collect(world, new Vector3d(ox - 2, y - 4, oz - 3), new Vector3d(ox + 32, y + 8, oz + 30), new Count(true));
        checkData();

        // Into a chest, with a shaft past its end that it turns.
        motor(line);
        belt(line, y, z0, y, z0 + 5);
        test.place(line, y, z0 + 6, CHEST, Direction.UP);
        test.place(line + 1, y, z0 + 5, SHAFT, Direction.EAST);
        // Up against a block; off into the open; and turned backward, off its start.
        motor(blocked);
        belt(blocked, y, z0, y, z0 + 3);
        test.place(blocked, y, z0 + 4, STONE, Direction.UP);
        motor(off);
        belt(off, y, z0, y, z0 + 3);
        motor(back);
        belt(back, y, z0, y, z0 + 3);
        // Under a press, into a chest.
        motor(pressed);
        belt(pressed, y, z0, y, z0 + 4);
        test.place(pressed, y, z0 + 5, CHEST, Direction.UP);
        test.place(pressed, y + 2, z0 + 2, PRESS, Direction.UP);
        test.place(pressed + 1, y + 2, z0 + 2, MOTOR, Direction.WEST);
        // Up a slope, into a chest at its top.
        motor(slope);
        belt(slope, y, z0, y + 3, z0 + 3);
        test.place(slope, y + 3, z0 + 4, CHEST, Direction.UP);
        // Round a shaft between its ends.
        motor(pulley);
        test.place(pulley, y, z0 + 2, SHAFT, Direction.EAST);
        belt(pulley, y, z0, y, z0 + 4);
        // To be broken.
        motor(broken);
        belt(broken, y, z0, y, z0 + 4);
        // The shafts a player joins.
        test.place(built, y, z0, SHAFT, Direction.EAST);
        test.place(built, y, z0 + 3, SHAFT, Direction.EAST);

        // Shafts that can't be joined: by what's there, how they lie, or how far apart they are.
        test.place(ox + 1, y, zr, STONE, Direction.UP);
        test.place(ox + 1, y, zr + 2, SHAFT, Direction.EAST);
        test.place(ox + 3, y, zr, SHAFT, Direction.EAST);
        test.place(ox + 3, y, zr + 2, SHAFT, Direction.SOUTH);
        test.place(ox + 5, y, zr, SHAFT, Direction.EAST);
        test.place(ox + 6, y, zr + 2, SHAFT, Direction.EAST);
        test.place(ox + 5, y + 1, zr + 3, SHAFT, Direction.EAST);
        test.place(ox + 8, y, zr, SHAFT, Direction.UP);
        test.place(ox + 10, y, zr + 2, SHAFT, Direction.UP);
        test.place(ox + 12, y, zr, MOTOR, Direction.EAST);
        test.place(ox + 13, y, zr, SHAFT, Direction.EAST);
        test.place(ox + 12, y, zr + 3, MOTOR, Direction.EAST);
        test.place(ox + 13, y, zr + 3, SHAFT, Direction.EAST);
        test.place(ox + 16, y, zr, SHAFT, Direction.EAST);
        test.place(ox + 16, y, zr + 1, STONE, Direction.UP);
        test.place(ox + 16, y, zr + 3, SHAFT, Direction.EAST);
        test.place(ox + 22, y, zr, SHAFT, Direction.EAST);
        test.place(ox + 22, y, zr + 2, SHAFT, Direction.SOUTH);
        test.place(ox + 22, y, zr + 3, SHAFT, Direction.EAST);
        test.place(ox + 1, y, oz + 23, SHAFT, Direction.SOUTH);
        test.place(ox + 21, y, oz + 23, SHAFT, Direction.SOUTH);
        test.place(ox + 1, y, oz + 25, SHAFT, Direction.SOUTH);
        test.place(ox + 20, y, oz + 25, SHAFT, Direction.SOUTH);
        // One that runs straight up, and only turns shafts.
        test.place(ox + 18, y, zr, MOTOR, Direction.EAST);
        belt(ox + 19, y, zr, y + 3, zr);
        // A part of a belt on its own.
        test.place(ox + 25, y, zr, "Kinetic_Belt_Middle", Direction.UP);
        // A fan over a chute lifts passing cargo straight into a side chest.
        test.place(ox + 24, y, zr + 5, MOTOR, Direction.EAST);
        belt(ox + 25, y, zr + 5, y, zr + 9);
        test.place(ox + 25, y + 1, zr + 7, "Kinetic_Chute", Direction.UP);
        test.place(ox + 25, y + 2, zr + 7, "Kinetic_Fan", Direction.DOWN);
        test.place(ox + 25, y + 3, zr + 7, MOTOR, Direction.DOWN);
        test.place(ox + 26, y + 1, zr + 7, CHEST, Direction.UP);
        test.place(ox + 7, y, zr + 5, MOTOR, Direction.EAST);
        belt(ox + 8, y, zr + 5, y + 3, zr + 8);
        test.place(ox + 9, y + 2, zr + 6, CHEST, Direction.UP);
        test.expect(Blocks.place(world, ox + 8, y + 2, zr + 6, "Kinetic_Funnel",
            com.hytaleinfinite.kinetic.belt.GatePlacement.towards(Direction.EAST)), "attach a side funnel to the middle of a slope");
        test.place(ox + 13, y, zr + 5, MOTOR, Direction.EAST);
        belt(ox + 14, y, zr + 5, y, zr + 9);
        for (int i : new int[]{13, 15}) {
            test.place(ox + i, y + 1, zr + 6, MOTOR, Direction.SOUTH);
            test.place(ox + i, y + 1, zr + 7, "Kinetic_Crushing_Wheel", Direction.SOUTH);
        }
        test.place(ox + 14, y, zr + 10, CHEST, Direction.UP);
        test.place(ox + 18, y, zr + 5, MOTOR, Direction.EAST);
        belt(ox + 19, y, zr + 5, y, zr + 9);
        for (int i : new int[]{18, 20}) {
            test.place(ox + i, y, zr + 7, MOTOR, Direction.UP);
            test.place(ox + i, y + 1, zr + 7, "Kinetic_Crushing_Wheel", Direction.UP);
        }
        test.place(ox + 19, y, zr + 10, CHEST, Direction.UP);
        test.log("built the belts");
    }

    private void motor(int x) {
        test.place(x - 1, y, z0, MOTOR, Direction.EAST);
    }

    /** Puts shafts at two places, and a belt between them. */
    private void belt(int x, int y1, int z1, int y2, int z2) {
        Vector3i first = new Vector3i(x, y1, z1);
        Vector3i second = new Vector3i(x, y2, z2);
        test.place(first.x, first.y, first.z, SHAFT, Direction.EAST);
        test.place(second.x, second.y, second.z, SHAFT, Direction.EAST);
        BeltBuilder.Plan plan = BeltBuilder.plan(world, first, second);
        BeltPath path = plan.path();
        if (!test.expect(plan.refusal() == null && path != null, "a belt can join the shafts at " + x + " " + y1 + " " + z1 + " and " + y2 + " " + z2 + " (" + plan.refusal() + ")")) {
            return;
        }
        BeltBuilder.build(world, plan);
        List<String> wrong = new ArrayList<>();
        for (int i = 0; i < path.length(); i++) {
            int bx = path.x() + path.dx() * i;
            int by = path.y() + path.dy() * i;
            int bz = path.z() + path.dz() * i;
            Belt block = Belts.at(world, bx, by, bz);
            if (block == null || block.index() != i || block.length() != path.length()) {
                wrong.add(i + ": " + (block == null ? "none" : block.index() + "/" + block.length()));
            }
        }
        test.expect(wrong.isEmpty(), "each block of it knows its place on it as soon as it's built " + wrong);
    }

    private void speedUp() {
        KineticSource.set(world, ox + 18, y, zr + 5, 64);
        KineticSource.set(world, ox + 18, y, zr + 7, -128);
        KineticSource.set(world, ox + 20, y, zr + 7, 128);
        KineticSource.set(world, ox + 13, y, zr + 5, 64);
        KineticSource.set(world, ox + 13, y + 1, zr + 6, -128);
        KineticSource.set(world, ox + 15, y + 1, zr + 6, 128);
        KineticSource.set(world, ox + 7, y, zr + 5, 64);
        KineticSource.set(world, ox + 24, y, zr + 5, 64);
        KineticSource.set(world, ox + 25, y + 3, zr + 7, -128);
        KineticSource.set(world, line - 1, y, z0, 64);
        KineticSource.set(world, blocked - 1, y, z0, 256);
        KineticSource.set(world, off - 1, y, z0, 256);
        KineticSource.set(world, back - 1, y, z0, -64);
        KineticSource.set(world, pressed - 1, y, z0, 256);
        KineticSource.set(world, pressed + 1, y + 2, z0 + 2, 256);
        KineticSource.set(world, slope - 1, y, z0, 64);
        KineticSource.set(world, pulley - 1, y, z0, 64);
        KineticSource.set(world, broken - 1, y, z0, 64);
        KineticSource.set(world, ox + 12, y, zr, 64);
        KineticSource.set(world, ox + 12, y, zr + 3, -64);
        KineticSource.set(world, ox + 18, y, zr, 64);
    }

    // --- what doesn't need the belts to go ----------------------------------------------------------

    private void checkData() {
        List<String> missing = new ArrayList<>();
        for (String part : PARTS) {
            if (BlockType.getAssetMap().getAsset("Kinetic_Belt_" + part) == null) {
                missing.add(part);
            }
        }
        test.expect(missing.isEmpty() && Item.getAssetMap().getAsset(BeltBuilder.ITEM) != null, "there's a belt to hold, and the game has all ten parts of one " + missing);

        List<CraftingRecipe> made = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering").stream()
            .filter(r -> r.getPrimaryOutput() != null && BeltBuilder.ITEM.equals(r.getPrimaryOutput().getItemId())).toList();
        List<String> takes = new ArrayList<>();
        for (CraftingRecipe recipe : made) {
            for (MaterialQuantity thing : recipe.getInput()) {
                takes.add(thing.getQuantity() + " " + thing.getItemId());
            }
        }
        test.expect(made.size() == 1 && takes.contains("2 Ingredient_Leather_Light") && takes.contains("1 Ingredient_Bar_Iron"),
            "a belt is made at a workbench, of leather and iron " + takes);
    }

    private void checkBuilt() {
        expectParts(line, y, z0, 0, "Start", "Middle", "Middle", "Middle", "Middle", "End");
        expectParts(pulley, y, z0, 0, "Start", "Middle", "Pulley", "Middle", "End");
        expectParts(slope, y, z0, 1, "Slope_Low", "Slope_Middle", "Slope_Middle", "Slope_High");
        List<String> upright = new ArrayList<>();
        for (int i = 0; i <= 3; i++) {
            upright.add(id(ox + 19, y + i, zr));
        }
        test.expect(upright.equals(List.of("Kinetic_Belt_Start_Bare", "Kinetic_Belt_Middle", "Kinetic_Belt_Middle", "Kinetic_Belt_End_Bare")),
            "one that runs straight up has bare ends " + upright);
        test.expect(Belts.port(world, ox + 19, y + 1, zr, Direction.UP) == null && Belts.port(world, line, y, z0 + 1, Direction.UP) != null,
            "and carries nothing, where one that lies flat does");

        test.expectSpeed(line, y, z0 + 5, 64, "a belt's end turns with its start");
        test.expectSpeed(line + 1, y, z0 + 5, 64, "and turns the shaft past it");
        test.expectSpeed(ox + 19, y + 3, zr, 64, "one that runs straight up turns the shaft at its top");
        test.expectSpeed(slope, y + 3, z0 + 3, 64, "and one up a slope, at its top");
        double rate = test.animationRate(line, y, z0 + 2);
        test.expect(Math.abs(rate - 64 / 60.0) < 1.0e-3, "a belt's blocks go round at speed/60 (" + rate + ")");
        test.expect("Reverse".equals(Blocks.state(world, back, y, z0 + 1)) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, line, y, z0 + 1)),
            "one that goes backward plays its Reverse state, and one that goes forward doesn't (" + Blocks.state(world, back, y, z0 + 1) + ")");
        KineticNetworks.Node node = KineticNetworks.of(world).node(line, y, z0 + 3);
        test.expect(node != null && node.network().size() == 8, "a belt's blocks are in its shafts' network (" + (node == null ? "none" : node.network().size()) + ")");
    }

    private void expectParts(int x, int y1, int z1, int dy, String... parts) {
        List<String> found = new ArrayList<>();
        for (int i = 0; i < parts.length; i++) {
            found.add(id(x, y1 + dy * i, z1 + i).replace("Kinetic_Belt_", ""));
        }
        test.expect(found.equals(List.of(parts)), "a belt from " + x + " " + y1 + " " + z1 + " is made of the right parts " + found);
    }

    private String id(int x, int y, int z) {
        BlockType type = Blocks.withoutState(Blocks.type(world, x, y, z));
        return type == null ? EMPTY : type.getId();
    }

    private void checkRefused() {
        expectRefused(new Vector3i(ox + 1, y, zr), new Vector3i(ox + 1, y, zr + 2), BeltBuilder.NO_SHAFT, "a belt doesn't join a shaft to anything else");
        expectRefused(new Vector3i(ox + 3, y, zr), new Vector3i(ox + 3, y, zr + 2), BeltBuilder.OTHER_WAY, "nor shafts that lie different ways");
        expectRefused(new Vector3i(ox + 5, y, zr), new Vector3i(ox + 6, y, zr + 2), BeltBuilder.NOT_IN_LINE, "nor shafts not in line");
        expectRefused(new Vector3i(ox + 5, y, zr), new Vector3i(ox + 5, y + 1, zr + 3), BeltBuilder.NOT_IN_LINE, "nor any on a slope that isn't 45 degrees");
        expectRefused(new Vector3i(ox + 8, y, zr), new Vector3i(ox + 10, y, zr + 2), BeltBuilder.UPRIGHT, "nor upright shafts at 45 degrees");
        expectRefused(new Vector3i(ox + 13, y, zr), new Vector3i(ox + 13, y, zr + 3), BeltBuilder.OPPOSITE, "nor shafts that turn opposite ways");
        expectRefused(new Vector3i(ox + 16, y, zr), new Vector3i(ox + 16, y, zr + 3), BeltBuilder.IN_THE_WAY, "nor with a block in the way");
        expectRefused(new Vector3i(ox + 22, y, zr), new Vector3i(ox + 22, y, zr + 3), BeltBuilder.IN_THE_WAY, "nor round a shaft between that lies another way");
        expectRefused(new Vector3i(ox + 1, y, oz + 23), new Vector3i(ox + 21, y, oz + 23), BeltBuilder.TOO_FAR, "nor 21 blocks long");
        BeltBuilder.Plan longest = BeltBuilder.plan(world, new Vector3i(ox + 20, y, oz + 25), new Vector3i(ox + 1, y, oz + 25));
        test.expect(longest.refusal() == null && longest.path() != null && longest.path().length() == 20 && longest.path().x() == ox + 20,
            "but 20 blocks is fine, from the first shaft chosen (" + longest.refusal() + ")");
        int x = ox + 28;
        test.place(x, y, z0, SHAFT, Direction.EAST);
        test.place(x, y + 2, z0 + 2, SHAFT, Direction.EAST);
        BeltBuilder.Plan down = BeltBuilder.plan(world, new Vector3i(x, y + 2, z0 + 2), new Vector3i(x, y, z0));
        test.expect(down.refusal() == null && down.path() != null && down.path().y() == y && down.path().dy() == 1,
            "one on a slope starts at its foot, whichever shaft's chosen first (" + down.refusal() + ")");
        test.place(x, y, z0, "air", Direction.UP);
        test.place(x, y + 2, z0 + 2, "air", Direction.UP);
    }

    private void expectRefused(Vector3i first, Vector3i second, String why, String what) {
        BeltBuilder.Plan plan = BeltBuilder.plan(world, first, second);
        test.expect(why.equals(plan.refusal()), what + " (" + plan.refusal() + ")");
    }

    private void checkPulley() {
        int z = z0 + 2;
        boolean out = BeltBuilder.setShaft(world, pulley, y, z, false);
        String without = id(pulley, y, z);
        boolean again = BeltBuilder.setShaft(world, pulley, y, z, false);
        boolean in = BeltBuilder.setShaft(world, pulley, y, z, true);
        Belt block = Belts.at(world, pulley, y, z);
        test.expect(out && !again && in && without.equals("Kinetic_Belt_Middle") && id(pulley, y, z).equals("Kinetic_Belt_Pulley"),
            "a shaft between a belt's ends can be taken out, and put back (" + without + ", " + id(pulley, y, z) + ")");
        test.expect(block != null && block.index() == 2 && block.length() == 5 && Belts.at(world, pulley, y, z0) != null && Belts.at(world, pulley, y, z0 + 4) != null,
            "and the belt stays whole");
        test.expect(!BeltBuilder.setShaft(world, pulley, y, z0, false), "but not at its ends");
    }

    // --- going --------------------------------------------------------------------------------------

    private void fill() {
        ItemPort top = ItemLookup.find(world, line, y, z0, Direction.UP);
        test.expect(top != null && top.insert(new ItemStack(WHEAT, 4), false) == 4, "a belt that's going takes what's put on it from above");
        test.expect(top != null && top.insert(new ItemStack(STICK, 1), true) == 0, "but nothing more there till that's moved on");
        ItemPort side = ItemLookup.find(world, line, y, z0 + 2, Direction.EAST);
        test.expect(side != null && side.insert(new ItemStack(STICK, 1), false) == 1, "it takes things from its side");
        ItemPort front = ItemLookup.find(world, line, y, z0 + 5, Direction.SOUTH);
        ItemPort under = ItemLookup.find(world, line, y, z0 + 3, Direction.DOWN);
        test.expect((front == null || !front.canInsert()) && (under == null || !under.canInsert()), "but not through the end it goes toward, nor from underneath");
        test.expect(Belts.port(world, built, y, z0, Direction.UP) == null, "there's no belt where there's only shafts");
        test.expect(top != null && top.canExtract() && new ItemStack(WHEAT, 2).equals(top.extract(2, s -> true, true))
            && top.extract(64, s -> s.getItemId().equals(STICK), false) == null, "a belt port previews the requested count on its own block");
        var incline = ItemLookup.find(world, ox + 8, y, zr + 5, Direction.UP);
        test.expect(incline != null && incline.insert(new ItemStack(STICK, 4), false) == 4, "load the sloped collection run");
        var input = ItemLookup.find(world, ox + 25, y, zr + 5, Direction.UP);
        var bottom = ItemLookup.find(world, ox + 25, y, zr + 5, Direction.DOWN);
        var next = ItemLookup.find(world, ox + 25, y, zr + 6, Direction.UP);
        var gripper = Belts.grasp(world, ox + 25, y, zr + 5, 9418);
        var wheat = new ItemStack(WHEAT, 8);
        test.expect(input != null && input.insert(wheat, false) == 8 && bottom != null && bottom.canExtract()
            && next != null && next.extract(64, s -> true, false) == null
            && wheat.withQuantity(2).equals(bottom.extract(2, s -> true, false))
            && wheat.withQuantity(6).equals(input.extract(64, s -> true, true)), "a lower port taps only two from this section");
        test.expect(gripper != null && gripper.hold(wheat) && input != null && input.extract(64, s -> true, true) == null
            && bottom != null && bottom.extract(64, s -> true, false) == null && wheat.withQuantity(1).equals(gripper.extract(1, s -> true, false)),
            "a passing load claimed by an arm stays with that arm until it takes its share");

        insert(blocked, STICK, 1);
        insert(off, STICK, 2);
        List<ItemStack> none = new ArrayList<>();
        test.expect(Belts.use(world, back, y, z0 + 2, new ItemStack(WHEAT, 3), none) == 3, "a player can put things on one anywhere along it");
        insert(pressed, IRON, 3);
        insert(slope, STICK, 1);
        insert(broken, STICK, 1);
    }

    private void crush(String item, int count) {
        var top = ItemLookup.find(world, ox + 14, y, zr + 5, Direction.UP);
        test.expect(top != null && top.insert(new ItemStack(item, count), false) == count, "load the through crusher with " + item);
    }

    private void insert(int x, String item, int count) {
        ItemPort port = ItemLookup.find(world, x, y, z0, Direction.UP);
        if (port == null || port.insert(new ItemStack(item, count), false) != count) {
            test.fail("no room on the belt at " + x + " for " + count + " " + item);
        }
    }

    private static double first(List<Double> places) {
        return places.isEmpty() ? Double.NaN : places.getFirst();
    }

    private void checkCarried() {
        List<Double> places = Belts.places(world, line, y, z0);
        double gone = first(places) - lineWas;
        test.expect(Math.abs(gone - 10 * SLOW) < 0.02, "a belt at 64 RPM carries things 2.67 blocks a second (" + gone / 10 * 30 + ")");
        test.expect(places.size() == 2 && places.get(1) - places.getFirst() >= 1, "they stay a block apart, or more " + places);

        List<String> shown = shown(line);
        test.expect(shown.size() == 4, "a player sees what's on it: three of the four wheat, and the stick " + shown);
        int at = places.isEmpty() ? 0 : (int) Math.floor(places.getFirst());
        List<String> lines = Inspector.inspect(world, line, y, z0 + at);
        test.expect(lines.contains("Belt: 6 blocks long") && lines.stream().anyMatch(l -> l.startsWith("Carries:")), "the probe says how long it is, and what's on it " + lines);

        Belt first = Belts.at(world, line, y, z0);
        Belt middle = Belts.at(world, line, y, z0 + 2);
        if (test.expect(first != null && middle != null, "a belt's blocks are there to be saved")) {
            BsonValue saved = Belt.CODEC.encode(first);
            Belt loaded = Belt.CODEC.decode(saved);
            BsonDocument document = saved.asDocument();
            test.expect(document.getString("Kind").getValue().equals("Start") && document.getArray("Things").size() == 2
                    && Belt.CODEC.encode(middle).asDocument().getArray("Things").isEmpty(),
                "its first block keeps what's on it, as it's saved " + document.toJson());
            test.expect(loaded != null && loaded.kind() == Belt.Kind.START && loaded.index() == 0 && loaded.length() == 6
                    && Belt.CODEC.encode(loaded).equals(saved),
                "and is the same loaded again");
        }
    }

    /** What's shown on a belt that starts at x: an item for each place in the piles. */
    private List<String> shown(int x) {
        List<String> found = new ArrayList<>();
        Query<EntityStore> stills = Query.and(ItemComponent.getComponentType(), PreventPickup.getComponentType(), TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(stills, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                Vector3d at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                ItemComponent item = chunk.getComponent(i, ItemComponent.getComponentType());
                if (Math.abs(at.x - x - 0.5) < 0.7 && at.z > z0 && at.z < z0 + 6 && at.y > y + BeltPath.TOP - 0.01 && at.y < y + 1.3) {
                    found.add(item.getItemStack().getItemId() + String.format(" %.2f", at.z - z0));
                }
            }
        });
        return found;
    }

    private void checkCasing(Vector3i at) {
        var plan = BeltChange.decorate(world, at, "CaseSteel");
        test.expect(plan.refusal() == null && plan.decorate(world) && BeltChange.cased(world, at)
                && Blocks.state(world, at.x, at.y, at.z).endsWith("TintCaseSteel"),
            "a steel casing fits the moving belt at " + at + " · " + plan.refusal());
    }

    private void checkSlope() {
        double gone = first(Belts.places(world, slope, y, z0)) - slopeWas;
        test.expect(Math.abs(gone - 10 * SLOW * Math.sqrt(0.5)) < 0.02,
            "on a slope, things go up it as fast as the belt goes, so a little slower over the ground (" + gone + ")");
        test.expect(Belts.worktop(world, slope, y + 1, z0 + 1) == null, "and no machine can work on them there");
        for (int step : new int[]{0, 1, 3}) {
            checkCasing(new Vector3i(ox + 19, y + step, zr));
            checkCasing(new Vector3i(slope, y + step, z0 + step));
        }
        var top = new Vector3i(ox + 19, y + 3, zr);
        var remove = BeltChange.decorate(world, top, "Case");
        test.expect(remove.refusal() == null && remove.decorate(world) && !BeltChange.cased(world, top),
            "the upper end of a vertical drive can be uncased independently");
        test.later(8, () -> {
            test.expectSpeed(ox + 19, y + 3, zr, 64, "cased vertical drive still turns its upper shaft");
            test.expectSpeed(slope, y + 3, z0 + 3, 64, "cased incline retains its shaft speed");
        });
    }

    private void checkLoose() {
        test.expect(EMPTY.equals(id(ox + 25, y, zr)), "a part of a belt on its own goes (" + id(ox + 25, y, zr) + ")");
    }

    private void checkQueued() {
        List<Double> places = Belts.places(world, blocked, y, z0);
        test.expect(places.size() == 3 && near(places.get(2), 3.55) && near(places.get(1), 2.55) && near(places.get(0), 1.55),
            "things wait at the end of a belt that's blocked, a block apart " + places);
        DroppedItems.drop(world, blocked + 0.5, y + 1.1, z0 + 0.5, new ItemStack(WHEAT, 2));
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.01;
    }

    private void breakOne() {
        test.expect(Belts.things(world, broken, y, z0).size() == 2, "a belt carries what's put on it, one after another");
        Blocks.place(world, broken, y, z0 + 2, "air", Direction.UP);
    }

    private void checkBroken() {
        List<String> left = new ArrayList<>();
        for (int i = 0; i <= 4; i++) {
            left.add(id(broken, y, z0 + i));
        }
        test.expect(left.equals(List.of(SHAFT, EMPTY, EMPTY, EMPTY, SHAFT)), "a belt with a block broken comes down, leaving the shafts at its ends " + left);
        test.expect(lying(broken - 1, z0 - 1, broken + 2, z0 + 6, STICK) == 1 && lying(broken - 1, z0 - 1, broken + 2, z0 + 6, WHEAT) == 2,
            "and what was on it is dropped there");
        test.expectSpeed(broken, y, z0, 64, "the shaft at its start turns still");
    }

    private void checkPickedUp() {
        List<ItemStack> things = Belts.things(world, blocked, y, z0);
        List<Double> places = Belts.places(world, blocked, y, z0);
        test.expect(things.size() == 4 && things.getFirst().getItemId().equals(WHEAT) && things.getFirst().getQuantity() == 2 && near(places.getFirst(), 0.55),
            "what's dropped on a belt it takes on, behind the rest " + places);
    }

    private void checkUse() {
        List<ItemStack> taken = new ArrayList<>();
        Belts.use(world, blocked, y, z0 + 3, null, taken);
        test.expect(taken.size() == 1 && taken.getFirst().getItemId().equals(STICK) && Belts.things(world, blocked, y, z0).size() == 3,
            "a player with an empty hand takes what's at the block they use " + taken);
        taken.clear();
        Belts.use(world, blocked, y, z0 + 3, null, taken);
        test.expect(taken.isEmpty(), "and only that");
    }

    private void checkOffTheEnds() {
        test.expect(Belts.things(world, off, y, z0).isEmpty() && lying(off - 2, z0 + 3, off + 3, z0 + 16, STICK) == 2, "what comes to an open end is thrown off it");
        test.expect(Belts.things(world, back, y, z0).isEmpty() && lying(back - 2, z0 - 5, back + 3, z0, WHEAT) == 3, "off its start, if it goes backward");
    }

    private void checkIntoChest() {
        test.expect(inChest(line, y, z0 + 6, WHEAT) == 4 && inChest(line, y, z0 + 6, STICK) == 1 && Belts.things(world, line, y, z0).isEmpty(),
            "a belt puts what it carries into a chest at its end");
    }

    private void checkUpTheSlope() {
        test.expect(inChest(slope, y + 3, z0 + 4, STICK) == 1 && Belts.things(world, slope, y, z0).isEmpty(), "and up a slope, into one at its top");
    }

    private boolean underPress() {
        Worktop worktop = ItemLookup.worktop(world, pressed, y, z0 + 2);
        ItemStack held = worktop == null ? null : worktop.held();
        return held != null && held.getItemId().equals(IRON);
    }

    private void checkUnderPress() {
        var below = ItemLookup.find(world, pressed, y, z0 + 2, Direction.DOWN);
        test.expect(below != null && below.extract(64, s -> true, false) == null, "a chute cannot steal a stack from a working press");
        List<Double> places = Belts.places(world, pressed, y, z0);
        test.expect(underPress() && !places.isEmpty() && near(places.getFirst(), 2.5), "bars stop under a press over a belt, in the middle of its block " + places);
    }

    private void checkPressed() {
        test.expect(inChest(pressed, y, z0 + 5, IRON_PLATE) == 3 && inChest(pressed, y, z0 + 5, IRON) == 0, "it presses them one by one, and the plates go on into a chest");
    }

    // --- by hand ------------------------------------------------------------------------------------

    /** Has a player put up a belt, use a wrench and a shaft on one, and ride one; then goes on. */
    void use(PretendPlayer player, Runnable then) {
        Ref<EntityStore> entity = player.ref().getReference();
        Store<EntityStore> store = entity.getStore();
        InventoryComponent.Hotbar hotbar = store.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        ItemContainer hand = hotbar.getInventory();
        ItemContainer storage = store.getComponent(entity, InventoryComponent.Storage.getComponentType()).getInventory();
        Player body = store.getComponent(entity, Player.getComponentType());
        boolean creative = body != null && body.getGameMode() == GameMode.Creative;
        hotbar.setActiveSlot((byte) 0, entity, store);
        hand.clear();
        storage.clear();
        hand.setItemStackForSlot((short) 0, new ItemStack(BeltBuilder.ITEM, 2));
        player.stand(built + 1.5, y, z0 + 1.5);
        player.forgetParticles();
        List<String> told = new ArrayList<>();
        test.later(3, () -> {
            test.expect(BeltBuilder.click(world, player.ref(), false, new Vector3i(built, y - 1, z0), told::add) == BeltBuilder.Click.REFUSED
                    && told.equals(List.of(BeltBuilder.NO_SHAFT)),
                "a belt used on what isn't a shaft does nothing " + told);
            told.clear();
            test.expect(BeltBuilder.click(world, player.ref(), false, new Vector3i(built, y, z0), told::add) == BeltBuilder.Click.CHOSEN
                    && told.equals(List.of("kinetic.belt.first")),
                "used on a shaft, it starts from there " + told);
        });
        test.later(8, () -> {
            test.expect(player.particlesLeft().stream().anyMatch(p -> p.startsWith(OUTLINE + " ")), "the player sees that shaft outlined " + player.particles());
            told.clear();
            test.expect(BeltBuilder.click(world, player.ref(), false, new Vector3i(built, y, z0 + 3), told::add) == BeltBuilder.Click.BUILT
                    && id(built, y, z0 + 1).equals("Kinetic_Belt_Middle"),
                "and used on another, it's put up between them " + told);
        });
        test.later(12, () -> {
            test.expect(player.particlesLeft().stream().noneMatch(p -> p.startsWith(OUTLINE + " ")), "and the outline goes " + player.particlesLeft());
            hand.clear();
            hand.setItemStackForSlot((short) 0, new ItemStack("Infinite_Wrench"));
            player.stand(pulley + .5, y + 1, z0 + 2.5);
            boolean[] did = new boolean[1];
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    if (chunk.getReferenceTo(i).equals(entity)) {
                        did[0] = BeltBuilder.wrench(world, buffer, entity, new Vector3i(pulley, y, z0 + 2));
                    }
                }
            });
            test.expect(did[0], "a wrench can adjust a fitted belt");
        });
        test.later(15, () -> {
            test.expect(id(pulley, y, z0 + 2).equals("Kinetic_Belt_Middle"), "a wrench takes the shaft out of a belt");
            int shafts = carried(hand, storage, SHAFT);
            test.expect(shafts == (creative ? 0 : 1), "and gives it to the player (" + shafts + (creative ? ", in Creative" : "") + ")");
            hand.clear();
            storage.clear();
            hand.setItemStackForSlot((short) 0, new ItemStack(SHAFT, 2));
            player.stand(pulley + 0.5, y + 1, z0 + 3.5);
        });
        test.later(18, () -> {
            boolean down = look(store, entity);
            PlaceBlockEvent event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(SHAFT, 1), new Vector3i(pulley, y + 1, z0 + 3), RotationTuple.NONE);
            store.invoke(entity, event);
            int left = carried(hand, storage, SHAFT);
            test.expect(down && event.isCancelled() && id(pulley, y, z0 + 3).equals("Kinetic_Belt_Pulley") && id(pulley, y + 1, z0 + 3).equals(EMPTY)
                    && left == (creative ? 2 : 1),
                "a shaft placed on a belt goes into it, in place of going on top (" + down + ", " + id(pulley, y, z0 + 3) + ", " + left + " left)");
            MovementStates states = states(store, entity);
            if (states != null) {
                states.crouching = true;
                PlaceBlockEvent crouched = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(SHAFT, 1), new Vector3i(pulley, y + 1, z0 + 1), RotationTuple.NONE);
                store.invoke(entity, crouched);
                test.expect(!crouched.isCancelled() && id(pulley, y, z0 + 1).equals("Kinetic_Belt_Middle"), "unless the player's crouching");
                states.crouching = false;
            }
            hand.clear();
            player.stand(line + 0.5, y + BeltPath.TOP + 0.02, z0 + 2.5);
            player.forgetPushes();
        });
        test.later(24, () -> {
            List<Vector3d> pushes = player.pushes();
            Vector3d last = pushes.isEmpty() ? null : pushes.getLast();
            test.expect(last != null && last.z > 0.5 && Math.abs(last.x) < 0.05 && Math.abs(last.y) < 0.01,
                "a player standing on a belt is pushed along it " + last);
            MovementStates states = states(store, entity);
            if (states != null) {
                states.crouching = true;
            }
        });
        test.later(25, player::forgetPushes);
        var armor = store.getComponent(entity, InventoryComponent.Armor.getComponentType()).getInventory();
        var oldLegs = armor.getItemStack(DivingSuit.LEGS);
        test.later(29, () -> {
            test.expect(player.pushes().isEmpty(), "but not while they crouch " + player.pushes());
            MovementStates states = states(store, entity);
            if (states != null) {
                states.crouching = false;
            }
            armor.setItemStackForSlot(DivingSuit.LEGS, new ItemStack(DivingSuit.COPPER_BOOTS), false);
        });
        test.later(31, player::forgetPushes);
        test.later(35, () -> {
            test.expect(player.pushes().isEmpty(), "diving boots anchor a standing player on a live belt");
            if (ItemStack.isEmpty(oldLegs)) armor.removeItemStackFromSlot(DivingSuit.LEGS, false);
            else armor.setItemStackForSlot(DivingSuit.LEGS, oldLegs, false);
        });
        test.later(37, player::forgetPushes);
        test.later(41, () -> {
            test.expect(!player.pushes().isEmpty(), "taking the boots off resumes belt travel");
            player.stand(line + 2.5, y, z0 + 2.5);
        });
        test.later(43, player::forgetPushes);
        test.later(47, () -> {
            test.expect(player.pushes().isEmpty(), "nor once they're off it " + player.pushes());
            then.run();
        });
    }

    /** Has a player look straight down. Returns whether they do. */
    private static boolean look(Store<EntityStore> store, Ref<EntityStore> entity) {
        HeadRotation head = store.getComponent(entity, HeadRotation.getComponentType());
        if (head == null) {
            return false;
        }
        for (float pitch : new float[] {(float) (-Math.PI / 2), (float) (Math.PI / 2)}) {
            Rotation3f turned = new Rotation3f();
            turned.setPitch(pitch);
            head.setRotation(turned);
            if (head.getDirection().y < -0.99) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static MovementStates states(Store<EntityStore> store, Ref<EntityStore> entity) {
        MovementStatesComponent movement = store.getComponent(entity, MovementStatesComponent.getComponentType());
        return movement == null ? null : movement.getMovementStates();
    }

    private static int carried(ItemContainer hand, ItemContainer storage, String item) {
        return total(Containers.stacks(hand), item) + total(Containers.stacks(storage), item);
    }

    // --- helpers ------------------------------------------------------------------------------------

    private int inChest(int x, int y, int z, String item) {
        ItemContainerBlock chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
        return chest == null ? -1 : total(Containers.stacks(chest.getItemContainer()), item);
    }

    /** How many of an item lie loose between two corners, along the ground. */
    private int lying(int x1, int z1, int x2, int z2, String item) {
        Count count = new Count(false);
        DroppedItems.collect(world, new Vector3d(x1, y - 2, z1), new Vector3d(x2, y + 4, z2), count);
        return total(count.seen, item);
    }

    private static int total(List<ItemStack> stacks, String item) {
        return stacks.stream().filter(s -> s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }

    /** Sees every stack it's offered; keeps them, or leaves them lying. */
    private static final class Count implements ItemPort {
        private final List<ItemStack> seen = new ArrayList<>();
        private final boolean keep;

        private Count(boolean keep) {
            this.keep = keep;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            seen.add(stack);
            return keep ? stack.getQuantity() : 0;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return null;
        }
    }
}
