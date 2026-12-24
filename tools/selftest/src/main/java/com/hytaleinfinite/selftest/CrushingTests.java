package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.OpenItems;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.CrushingWheel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.joml.Vector3d;

/**
 * Crushing wheels: two that turn toward each other crush what falls between them; how long that
 * takes for one thing, and for a stack. Ore makes crushed ore, and more of it at a chance, and so
 * does every ore block, with a bit of its rock now and then; what only a millstone has a recipe for
 * comes out as a millstone makes it; what has neither is crushed to nothing. What's crushed comes out underneath, or onto a depot there; or out of the side of a
 * gap that goes across. Wheels that turn the same way, or not at all, crush nothing, and what falls
 * between them rests there; what falls on a pair that turns up rests on top. A chute hands things
 * in, and the probe says what's going on; a player who falls in is drawn down, and hurt.
 *
 * <p>Two rows of pairs, each driven by motors of its own, beside the drills in their section of the
 * world: in each pair, a wheel on the west, the gap and a wheel on the east, their axles north to
 * south. One pair of the second row is stacked, a wheel over the gap over a wheel, so that its gap
 * goes across.
 */
final class CrushingTests {
    private static final String WHEEL = "Kinetic_Crushing_Wheel";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String CHUTE = "Kinetic_Chute";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STONE = "Rock_Stone";
    private static final String ORE = "Ore_Iron";
    private static final String ORE_BLOCK = "Ore_Iron_Stone";
    private static final String CRUSHED = "Kinetic_Crushed_Iron";
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String GRAVEL = "Soil_Gravel";
    private static final String WHEAT = "Plant_Crop_Wheat_Item";
    private static final String FLOUR = "Ingredient_Flour";
    private static final String BAR = "Ingredient_Bar_Iron";
    private static final String[] METALS = {"Adamantite", "Cobalt", "Copper", "Gold", "Iron", "Mithril", "Onyxium", "Prisma", "Silver", "Thorium"};
    private static final float RPM = 64;
    /** How many ticks either side of the expected one a thing may happen, for the steps' rounding. */
    private static final int SLACK = 3;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int y;
    private final int z;
    private final int z2;
    // The first row's pairs, by their west wheel's x: the gap is a block east of it.
    private final int ore;
    private final int stack;
    private final int depot;
    private final int mill;
    private final int nothing;
    private final int same;
    private final int still;
    private final int up;
    // And the second row's: across is stacked, its gap over its lower wheel.
    private final int across;
    private final int chute;
    private final int hurt;
    /** The items dropped into gaps, by pair; when each was dropped, taken in, and when what's crushed came out, in the world's ticks. */
    private final Map<Integer, Ref<EntityStore>> dropped = new TreeMap<>();
    private final Map<Integer, Long> from = new TreeMap<>();
    private final Map<Integer, Long> taken = new TreeMap<>();
    private final Map<Integer, Long> out = new TreeMap<>();
    private long watchedUntil;
    private int crushingKills;

    CrushingTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.ox = x;
        this.y = y;
        this.z = z;
        this.z2 = z + 8;
        ore = x;
        stack = x + 4;
        depot = x + 8;
        mill = x + 12;
        nothing = x + 16;
        same = x + 20;
        still = x + 24;
        up = x + 28;
        // Each a block along from the first row's, so that no two pairs anywhere share an x, which
        // the notes below are kept by.
        across = x + 5;
        chute = x + 13;
        hurt = x + 21;
    }

    int schedule(int at) {
        test.step(0, this::clear);
        test.step(at, this::build);
        test.step(at + 2, this::start);
        test.step(at + 6, this::load);
        test.step(at + 50, this::crossRim);
        test.step(at + 72, this::checkResting);
        test.step(at + 73, () -> turn(still, -RPM, RPM));
        test.step(at + 77, this::checkStarted);
        test.step(at + 86, () -> {
            turn2(hurt, -RPM, RPM);
            animal(1);
        });
        test.step(at + 275, this::drops);
        test.step(at + 210, this::checkCrushed);
        test.step(at + 211, this::loadWheat);
        test.step(at + 211, this::loadOreBlock);
        test.step(at + 310, this::checkWheat);
        test.step(at + 310, this::checkOreBlock);
        return at + 312;
    }

    private void clear() {
        for (int x = ox; x <= ox + 31; x++) {
            for (int cz = z - 2; cz <= z2 + 2; cz++) {
                for (int dy = -2; dy <= 4; dy++) {
                    Blocks.place(world, x, y + dy, cz, "air", Direction.UP);
                    Fluids.set(world, x, y + dy, cz, null, 0);
                }
                Blocks.place(world, x, y - 3, cz, STONE, Direction.UP);
            }
        }
    }

    /** The pairs and their motors, each motor stopped as soon as it's placed: they start together later. */
    private void build() {
        // The world is kept between runs: take away what the last one dropped.
        DroppedItems.collect(world, new Vector3d(ox - 2, y - 4, z - 4), new Vector3d(ox + 34, y + 6, z2 + 4), new Bin());
        checkData();
        for (int pair : new int[] {ore, stack, depot, mill, nothing, same, still, up}) {
            pair(pair, y, z);
            // Between it and the next pair, so that their wheels don't make a gap of their own.
            test.place(pair + 3, y, z, STONE, Direction.UP);
        }
        pair(chute, y, z2);
        pair(hurt, y, z2);
        // Keep the randomly scattered normal and bonus drops on the test floor. A drop
        // can otherwise roll off the end of the platform before the inventory check.
        for (int dx = -3; dx <= 3; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) < 3 && Math.abs(dz) < 2) continue;
            for (int dy = -2; dy < 0; dy++) test.place(hurt + 1 + dx, y + dy, z2 + dz, STONE, Direction.UP);
        }
        wheel(across, y, z2);
        wheel(across, y + 2, z2);
        test.place(depot + 1, y - 1, z, DEPOT, Direction.UP);
        test.place(chute + 1, y + 1, z2, CHUTE, Direction.UP);
        test.place(chute + 1, y + 2, z2, CHEST, Direction.UP);
        checkSaved();
    }

    private void pair(int x, int py, int pz) {
        wheel(x, py, pz);
        wheel(x + 2, py, pz);
    }

    private void wheel(int x, int wy, int wz) {
        test.place(x, wy, wz - 1, MOTOR, Direction.SOUTH);
        test.place(x, wy, wz, WHEEL, Direction.SOUTH);
        KineticSource.set(world, x, wy, wz - 1, 0);
    }

    /**
     * Sets a pair turning: its west wheel at one speed, its east at another. Turning counterclockwise
     * seen from the south, a positive speed, a wheel's east side goes up and its west side down.
     */
    private void turn(int x, float west, float east) {
        KineticSource.set(world, x, y, z - 1, west);
        KineticSource.set(world, x + 2, y, z - 1, east);
    }

    private void start() {
        List<String> lines = probe(still, z);
        test.expect(lines.equals(List.of("Crushing: the wheels have to turn")), "the probe says wheels that stand still have to turn " + lines);
        for (int pair : new int[] {ore, stack, depot, mill, nothing}) {
            turn(pair, -RPM, RPM);
        }
        turn(same, RPM, RPM);
        turn(up, RPM, -RPM);
        KineticSource.set(world, chute, y, z2 - 1, -RPM);
        KineticSource.set(world, chute + 2, y, z2 - 1, RPM);
        // The lower wheel's top goes west, and the upper wheel's bottom.
        KineticSource.set(world, across, y, z2 - 1, RPM);
        KineticSource.set(world, across, y + 2, z2 - 1, -RPM);
    }

    /** Into each gap, what it's to crush: dropped in, handed in, and left in a chest over a chute. */
    private void load() {
        List<String> lines = probe(ore, z);
        test.expect(lines.equals(List.of("Crushing: nothing; it draws things down between the wheels")),
            "the probe says a pair that turns toward each other draws things down between them " + lines);
        lines = probe(ore + 2, z);
        test.expect(lines.equals(List.of("Crushing: nothing; it draws things down between the wheels")), "so does the probe on the other wheel " + lines);
        lines = probe(same, z);
        test.expect(lines.equals(List.of("Crushing: the wheels turn the same way; they have to turn toward each other")),
            "and of a pair turning the same way, that they have to turn toward each other " + lines);
        lines = probe(up, z);
        test.expect(lines.equals(List.of("Crushing: nothing; it draws things up between the wheels")), "and of one turning outward, that it draws things up " + lines);
        lines = new ArrayList<>();
        Crushers.inspect(world, across, y + 2, z2, lines);
        test.expect(lines.equals(List.of("Crushing: nothing; it draws things west between the wheels")), "and of a stacked pair, which way it draws things across " + lines);

        drop(ore, new ItemStack(ORE, 1));
        drop(stack, new ItemStack(ORE, 4));
        drop(mill, new ItemStack(COBBLE, 1));
        drop(nothing, new ItemStack(BAR, 1));
        drop(same, new ItemStack(ORE, 1));
        drop(still, new ItemStack(ORE, 1));
        Ref<EntityStore> onTop = DroppedItems.spawn(world, new Vector3d(up + 1.5, y + 1.3, z + 0.5), new Vector3d(), new ItemStack(ORE, 1));
        dropped.put(up, onTop);

        ItemPort fromBelow = ItemLookup.find(world, depot + 1, y, z, Direction.DOWN);
        ItemPort fromAbove = ItemLookup.find(world, depot + 1, y, z, Direction.UP);
        test.expect(fromBelow != null && fromBelow.insert(new ItemStack(ORE, 1), true) == 0,
            "a gap takes nothing in through the side what's crushed comes out of");
        test.expect(fromAbove != null && fromAbove.insert(new ItemStack(ORE, 3), true) == 3 && !fromAbove.canExtract()
                && fromAbove.extract(64, s -> true, true) == null,
            "it takes a whole stack from above, and nothing can be taken out of it");
        test.expect(fromAbove != null && fromAbove.insert(new ItemStack(ORE, 1), false) == 1, "iron ore is handed into a gap over a depot");
        test.expect(fromAbove != null && fromAbove.insert(new ItemStack(ORE, 1), false) == 0, "and then nothing more, while it's busy");
        from.put(depot, world.getTick());
        lines = probe(depot, z);
        test.expect(lines.size() == 1 && lines.getFirst().startsWith("Crushing: 1 "), "the probe says what a gap is crushing " + lines);
        checkSavedFull();

        ItemPort acrossPort = ItemLookup.find(world, across, y + 1, z2, Direction.EAST);
        test.expect(ItemLookup.find(world, across, y + 1, z2, Direction.WEST) != null
                && ItemLookup.find(world, across, y + 1, z2, Direction.WEST).insert(new ItemStack(ORE, 1), true) == 0,
            "a gap that goes west takes nothing in from the west");
        test.expect(acrossPort != null && acrossPort.insert(new ItemStack(ORE, 1), false) == 1, "but iron ore from the east, as a belt hands it in");
        from.put(across, world.getTick());

        ItemPort chest = ItemLookup.find(world, chute + 1, y + 2, z2, null);
        test.expect(chest != null && chest.insert(new ItemStack(ORE, 1), false) == 1, "iron ore goes in a chest over a chute over a gap");
        from.put(chute, world.getTick());
        watchedUntil = world.getTick() + 200;
        watch();
    }

    private void drop(int pair, ItemStack items) {
        // Spawned near the top of the gap, still: it's drawn in at once.
        Ref<EntityStore> item = DroppedItems.spawn(world, new Vector3d(pair + 1.5, y + 0.9, z + 0.5), new Vector3d(), items);
        test.expect(item != null, items.getItemId() + " is dropped into a gap");
        dropped.put(pair, item);
        from.put(pair, world.getTick());
    }

    /** Notes, each tick, when each gap takes in what was dropped into it, and when what it crushed comes out. */
    private void watch() {
        long now = world.getTick();
        for (Map.Entry<Integer, Ref<EntityStore>> drop : dropped.entrySet()) {
            if (!taken.containsKey(drop.getKey()) && (drop.getValue() == null || !drop.getValue().isValid())) {
                taken.put(drop.getKey(), now);
            }
        }
        expectOut(ore, z, CRUSHED, now);
        expectOut(stack, z, CRUSHED, now);
        expectOut(mill, z, GRAVEL, now);
        expectOut(chute, z2, CRUSHED, now);
        if (!out.containsKey(depot) && onDepot(CRUSHED) > 0) {
            out.put(depot, now);
        }
        if (!out.containsKey(across) && westOf(CRUSHED) > 0) {
            out.put(across, now);
        }
        if (now < watchedUntil) {
            test.later(1, this::watch);
        }
    }

    /** A single long physics tick may cross the entire output rim before the next machine step. */
    private void crossRim() {
        var item = dropped.get(up);
        if (item == null || !item.isValid()) return;
        var transform = item.getStore().getComponent(item, TransformComponent.getComponentType());
        if (transform == null) return;
        transform.setPosition(new Vector3d(up + 1.5, y + .10, z + .5));
        test.later(4, () -> expectAt(up, y + 1, "a long fall across the output rim never counts as a feed from below"));
    }

    private void expectOut(int pair, int pz, String id, long now) {
        if (!out.containsKey(pair) && under(pair, pz).getOrDefault(id, 0) > 0) {
            out.put(pair, now);
        }
    }

    /** What falls on a pair that stands still, or turns the same way, rests between them; on one that turns up, on top. */
    private void checkResting() {
        double floor = y + 13 / 16.0;
        expectAt(same, floor, "iron ore dropped between wheels turning the same way rests between them, not crushed");
        expectAt(still, floor, "so does iron ore between wheels standing still");
        expectAt(up, y + 1, "and iron ore dropped on a pair turning up rests on top of it");
        test.expect(probe(up, z).equals(List.of("Crushing: nothing; it draws things up between the wheels")), "which takes nothing in from above " + probe(up, z));
    }

    private void expectAt(int pair, double height, String what) {
        Ref<EntityStore> item = dropped.get(pair);
        Store<EntityStore> store = world.getEntityStore().getStore();
        TransformComponent transform = item != null && item.isValid() ? store.getComponent(item, TransformComponent.getComponentType()) : null;
        ItemComponent component = transform == null ? null : store.getComponent(item, ItemComponent.getComponentType());
        Vector3d at = transform == null ? null : transform.getPosition();
        test.expect(at != null && component != null && ORE.equals(component.getItemStack().getItemId()) && Math.abs(at.y - height) < 0.06
                && Math.abs(at.x - (pair + 1.5)) < 0.3,
            what + " (" + (at == null ? "gone" : at.x + " " + at.y) + "; " + height + " expected)");
    }

    /** The pair that stood still, once it turns, draws in what rests between its wheels. */
    private void checkStarted() {
        List<String> lines = probe(still, z);
        test.expect(lines.equals(List.of("Crushing: nothing; it draws things down between the wheels")), "the pair that stood still turns toward each other now " + lines);
    }

    private void checkCrushed() {
        // Drawn down at half a block a second, from near the top of the gap to a quarter of a block
        // under its middle: a second and a third.
        expectTook(ore, from, taken, 39, 6, "a gap at 64 RPM draws in a dropped item in about a second and a third");
        // Then a lone iron ore, 12.5 seconds' work, is done twenty times as fast: in 14 steps of a
        // twentieth of a second, crushed at the 12th. A stack of four, at a speed of 5.12 over two,
        // is crushed in 90 steps, and comes out 4 after.
        expectTook(ore, taken, out, 21, SLACK, "and crushes a lone iron ore in 14 steps");
        expectTook(stack, taken, out, 141, SLACK, "and a stack of four, in 94 steps");
        expectTook(mill, taken, out, 8, SLACK, "and cobblestone, a millstone's 4 seconds' work, in 5");
        expectTook(depot, from, out, 21, SLACK, "and iron ore handed in, as soon");
        test.expect(taken.containsKey(nothing), "an iron bar is drawn in too");
        test.expect(taken.containsKey(still), "and what was resting in a gap, once its wheels turn");

        Map<String, Integer> found = under(ore, z);
        int crushed = found.getOrDefault(CRUSHED, 0);
        test.expect(found.size() == 1 && crushed >= 1 && crushed <= 2, "iron ore crushed makes one or two crushed iron ore " + found);
        found = under(stack, z);
        crushed = found.getOrDefault(CRUSHED, 0);
        test.expect(found.size() == 1 && crushed >= 4 && crushed <= 8, "four iron ore, from four to eight " + found);
        found = under(mill, z);
        test.expect(found.equals(Map.of(GRAVEL, 1)), "cobblestone, which only a millstone has a recipe for, comes out as gravel " + found);
        found = under(nothing, z);
        test.expect(found.isEmpty(), "an iron bar, with no recipe, is crushed to nothing " + found);
        test.expect(probe(nothing, z).equals(List.of("Crushing: nothing; it draws things down between the wheels")), "and the gap is empty again " + probe(nothing, z));
        found = under(depot, z);
        int onDepot = onDepot(CRUSHED);
        test.expect(found.isEmpty() && onDepot >= 1 && onDepot <= 2, "what's crushed over a depot goes onto it (" + onDepot + " on it, " + found + " dropped)");
        found = under(chute, z2);
        crushed = found.getOrDefault(CRUSHED, 0);
        test.expect(found.size() == 1 && crushed >= 1 && crushed <= 2, "iron ore handed down a chute into a gap is crushed " + found);
        found = under(still, z);
        crushed = found.getOrDefault(CRUSHED, 0);
        test.expect(found.size() == 1 && crushed >= 1 && crushed <= 2, "and that which rested between wheels standing still, once they turn " + found);
        int west = westOf(CRUSHED);
        test.expect(out.containsKey(across) && west >= 1 && west <= 2 && under(across - 1, z2).isEmpty(),
            "a stacked pair flings out what it's crushed, the way its gap goes (" + west + " west of it)");
        test.expect(probe(same, z).size() == 1 && dropped.get(same).isValid(), "and wheels turning the same way still haven't crushed what rests between them");
    }

    /** Seven wheat, of which a millstone makes a flour from five: one flour comes out, and the two left over. */
    private void loadWheat() {
        ItemPort port = ItemLookup.find(world, mill + 1, y, z, Direction.UP);
        DroppedItems.collect(world, new Vector3d(mill, y - 3, z - 1), new Vector3d(mill + 3, y, z + 2), new Bin());
        test.expect(port != null && port.insert(new ItemStack(WHEAT, 7), false) == 7, "seven wheat are handed into a gap");
    }

    private void checkWheat() {
        Map<String, Integer> found = under(mill, z);
        test.expect(found.equals(Map.of(FLOUR, 1, WHEAT, 2)), "one flour comes out of seven wheat, and the two left over " + found);
    }

    /** A block of iron ore, as the creative menu has, dropped where the iron ore was. */
    private void loadOreBlock() {
        DroppedItems.collect(world, new Vector3d(ore, y - 3, z - 1), new Vector3d(ore + 3, y, z + 2), new Bin());
        drop(ore, new ItemStack(ORE_BLOCK, 1));
    }

    private void checkOreBlock() {
        Map<String, Integer> found = under(ore, z);
        int crushed = found.getOrDefault(CRUSHED, 0);
        int cobble = found.getOrDefault(COBBLE, 0);
        test.expect(crushed >= 1 && crushed <= 2 && cobble <= 1 && found.size() == (cobble > 0 ? 2 : 1),
            "a block of iron ore crushes to one or two crushed iron ore, and now and then a cobblestone " + found);
    }

    // --- data -----------------------------------------------------------------------------------

    private void checkData() {
        DamageCause cause = DamageCause.getAssetMap().getAsset(Crushers.CAUSE);
        test.expect(cause != null && "kinetic.deathCause.crushing".equals(cause.getDeathMessageKey()), "crushing wheels kill with a death message of their own");
        KineticBlock block = KineticBlock.of(BlockType.getAssetMap().getAsset(WHEEL));
        test.expect(block != null && block.impact() == 8, "a crushing wheel takes 8 stress a RPM");
        for (String metal : METALS) {
            CraftingRecipe recipe = MachineRecipes.find(Crushers.CRUSHING, new ItemStack("Ore_" + metal, 1));
            MaterialQuantity[] made = recipe == null ? null : recipe.getOutputs();
            String crushed = "Kinetic_Crushed_" + metal;
            test.expect(made != null && made.length == 2 && crushed.equals(made[0].getItemId()) && crushed.equals(made[1].getItemId())
                    && MachineRecipes.chance(made[0]) == 1f && Math.abs(MachineRecipes.chance(made[1]) - 0.75f) < 1.0e-6f,
                metal + " ore crushes to a crushed ore, and another three times in four");
        }
        CraftingRecipe iron = MachineRecipes.find(Crushers.CRUSHING, new ItemStack(ORE, 1));
        if (iron != null) {
            test.expect(MachineRecipes.made(iron, fixed(0.74f)).stream().mapToInt(ItemStack::getQuantity).sum() == 2
                    && MachineRecipes.made(iron, fixed(0.75f)).stream().mapToInt(ItemStack::getQuantity).sum() == 1,
                "the second comes when a roll is under three in four, and not otherwise");
            List<ItemStack> one = MachineRecipes.made(iron, fixed(0.1f));
            test.expect(one.stream().allMatch(s -> s.getMetadata() == null || !s.getMetadata().containsKey(MachineRecipes.CHANCE)),
                "and the crushed ore made carries no chance of its own");
            RandomGenerator random = new java.util.SplittableRandom(5);
            int total = 0;
            for (int i = 0; i < 4000; i++) {
                total += MachineRecipes.made(iron, random).stream().mapToInt(ItemStack::getQuantity).sum();
            }
            test.expect(total > 6800 && total < 7200, "four thousand iron ore crush to about seven thousand crushed (" + total + ")");
        } else {
            test.fail("there's a crushing recipe for iron ore");
        }
        test.expect(MachineRecipes.find(Crushers.CRUSHING, new ItemStack(COBBLE, 1)) == null && MachineRecipes.find("Kinetic_Millstone", new ItemStack(COBBLE, 1)) != null,
            "cobblestone has no crushing recipe of its own, only a millstone's");

        CraftingRecipe oreBlock = MachineRecipes.find(Crushers.CRUSHING, new ItemStack(ORE_BLOCK, 1));
        MaterialQuantity[] made = oreBlock == null ? null : oreBlock.getOutputs();
        test.expect(made != null && made.length == 3 && CRUSHED.equals(made[0].getItemId()) && CRUSHED.equals(made[1].getItemId()) && COBBLE.equals(made[2].getItemId())
                && MachineRecipes.chance(made[0]) == 1f && Math.abs(MachineRecipes.chance(made[1]) - 0.75f) < 1.0e-6f
                && Math.abs(MachineRecipes.chance(made[2]) - 0.125f) < 1.0e-6f,
            "a block of iron ore crushes as iron ore does, and gives up a cobblestone one time in eight");
        // Every ore the game has, and every block of it in whatever rock: a new one in an update of
        // the game's would be crushed to nothing without a recipe of its own.
        int ores = 0;
        List<String> without = new ArrayList<>();
        for (Map.Entry<String, Item> entry : Item.getAssetMap().getAssetMap().entrySet()) {
            String id = entry.getKey();
            String[] categories = entry.getValue().getCategories();
            if (!id.startsWith("Ore_") || categories == null || !List.of(categories).contains("Blocks.Ores")) {
                continue;
            }
            ores++;
            CraftingRecipe recipe = MachineRecipes.find(Crushers.CRUSHING, new ItemStack(id, 1));
            MaterialQuantity[] outputs = recipe == null ? null : recipe.getOutputs();
            if (outputs == null || outputs.length == 0 || !("Kinetic_Crushed_" + id.split("_")[1]).equals(outputs[0].getItemId())) {
                without.add(id);
            }
        }
        test.expect(ores >= 37 && without.isEmpty(), "every ore of the game's, and every block of it, crushes to crushed ore (" + ores + ") " + without);
    }

    /** A random roll that always comes up the same. */
    private static RandomGenerator fixed(float roll) {
        return new RandomGenerator() {
            @Override
            public long nextLong() {
                return 0;
            }

            @Override
            public float nextFloat() {
                return roll;
            }
        };
    }

    @SuppressWarnings("deprecation")
    private void checkSaved() {
        CrushingWheel wheel = new CrushingWheel();
        BsonDocument saved = (BsonDocument) CrushingWheel.CODEC.encode(wheel);
        CrushingWheel loaded = CrushingWheel.CODEC.decode(saved);
        test.expect(loaded != null && loaded.contents().isEmpty() && saved.isEmpty(), "a crushing wheel with nothing in its gaps is saved as nothing " + saved);
    }

    /** A wheel whose gap is crushing something is saved with it. */
    @SuppressWarnings("deprecation")
    private void checkSavedFull() {
        CrushingWheel wheel = Crushers.at(world, depot, y, z);
        if (wheel == null) {
            test.fail("there's a crushing wheel at the depot's pair");
            return;
        }
        BsonDocument saved = (BsonDocument) CrushingWheel.CODEC.encode(wheel);
        CrushingWheel loaded = CrushingWheel.CODEC.decode(saved);
        List<String> before = names(wheel.contents());
        List<String> after = loaded == null ? List.of() : names(loaded.contents());
        test.expect(before.equals(List.of("1 " + ORE)) && after.equals(before) && saved.containsKey("East"),
            "a crushing wheel is saved and loaded with what's in its gap (" + before + " to " + after + ")");
    }

    private static List<String> names(List<ItemStack> stacks) {
        return stacks.stream().map(s -> s.getQuantity() + " " + s.getItemId()).toList();
    }

    // --- in use ---------------------------------------------------------------------------------

    /**
     * Has a player watch gaps crushing, and then stand in one: they see bits thrown up, lively for a
     * block and hardly moving for anything else; standing in a gap, they're drawn down it and hurt,
     * unless they're in creative mode.
     */
    void use(PretendPlayer player, Runnable then) {
        Ref<EntityStore> entity = player.ref().getReference();
        Store<EntityStore> store = entity.getStore();
        boolean creative = Creatures.isCreative(store, entity);
        EntityStatMap stats = store.getComponent(entity, EntityStatMap.getComponentType());
        int healthStat = DefaultEntityStatTypes.getHealth();
        if (stats != null) {
            stats.maximizeStatValue(healthStat);
        }
        player.stand(ore + 3.5, y + 2, z - 3.5);
        player.forgetParticles();
        ItemPort ores = ItemLookup.find(world, ore + 1, y, z, Direction.UP);
        ItemPort cobble = ItemLookup.find(world, mill + 1, y, z, Direction.UP);
        test.expect(ores != null && ores.insert(new ItemStack(ORE, 20), false) == 20 && cobble != null && cobble.insert(new ItemStack(COBBLE, 20), false) == 20,
            "twenty iron ore and twenty cobblestone are handed into gaps");
        test.later(12, () -> {
            List<String> seen = player.particles().stream().filter(p -> p.startsWith("Kinetic_Crushing")).toList();
            test.expect(seen.stream().anyMatch(p -> p.startsWith("Kinetic_Crushing_Item ")), "a player sees bits of iron ore, an item, as it's crushed " + seen);
            test.expect(seen.stream().anyMatch(p -> p.startsWith("Kinetic_Crushing ")), "and lively bits of cobblestone, a block " + seen);
            turn2(hurt, -RPM, RPM);
            player.stand(hurt + 1.5, y + 0.2, z2 + 0.6);
            player.forgetMoves();
        });
        test.later(14, () -> player.forgetMoves());
        test.later(44, () -> {
            float after = health(stats, healthStat);
            List<Vector3d> moves = player.moves();
            Vector3d last = moves.isEmpty() ? null : moves.getLast();
            if (creative) {
                test.expect(after == 100 && moves.isEmpty(), "a player in creative mode between crushing wheels isn't drawn in, or hurt (" + after + ", " + moves.size() + " moves)");
            } else {
                test.expect(after < 100 && after > 0, "a player between crushing wheels is hurt (" + after + " health left)");
                test.expect(last != null && Math.abs(last.y + 0.5) < 0.01 && Math.abs(last.x) < 0.01 && last.z < 0 && last.z > -0.3,
                    "and drawn down between them at half a block a second, and toward the middle " + last);
            }
            turn2(hurt, 0, 0);
            player.stand(hurt + 1.5, y + 3, z2 - 3.5);
            if (stats != null) {
                stats.maximizeStatValue(healthStat);
            }
            then.run();
        });
    }

    private void animal(int number) {
        var store = world.getEntityStore().getStore();
        var point = new Vector3d(hurt + 1.5, y + .65, z2 + .5);
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(point), new Rotation3f());
        if (!test.expect(bird != null && bird.first().isValid(), "a creature enters the live crushing gap · " + number)) return;
        var ref = bird.first();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int healthStat = DefaultEntityStatTypes.getHealth();
        stats.setStatValue(healthStat, 1);
        // Spawn can precede spatial registration. Hold just this live subject in the open gap
        // through the wheel's next simulation step. Never move a corpse or supply a hit here.
        test.when(() -> {
            if (!ref.isValid() || store.getComponent(ref, DeathComponent.getComponentType()) != null) return true;
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            var motion = store.getComponent(ref, Velocity.getComponentType());
            if (body != null && motion != null && health(stats, healthStat) > 0) {
                body.setPosition(new Vector3d(point));
                motion.setZero();
            }
            return false;
        }, Math.max(40, world.getTps()), () -> {
            var death = ref.isValid() ? store.getComponent(ref, DeathComponent.getComponentType()) : null;
            var cause = death == null || death.getDeathCause() == null ? null : death.getDeathCause().getId();
            if (!test.expect(death != null && death.getDeathInfo() != null && Crushers.CAUSE.equals(cause),
                    "the live crushing gap delivers the killing hit before counting its drops · bird " + number
                        + " · valid " + ref.isValid() + " · cause " + cause + " · " + probe(hurt, z2))) return;
            crushingKills++;
            // A pending subject must never be pushed clear by the next one.
            if (number < 6) test.later(Math.max(1, world.getTps() / 5), () -> animal(number + 1));
        });
    }

    private void drops() {
        turn2(hurt, 0, 0);
        var materials = lying(new Vector3d(hurt - 2, y - 3, z2 - 3), new Vector3d(hurt + 5, y + 2, z2 + 3));
        int meat = materials.getOrDefault("Food_Chicken_Raw", 0);
        int hide = materials.getOrDefault("Ingredient_Hide_Light", 0);
        test.expect(crushingKills == 6 && meat >= 12 && meat <= 24 && hide >= 12 && hide <= 24,
            "six verified crushing kills each add one bounded roll to normal drops · " + crushingKills + " kills · " + materials);
    }

    private void turn2(int x, float west, float east) {
        KineticSource.set(world, x, y, z2 - 1, west);
        KineticSource.set(world, x + 2, y, z2 - 1, east);
    }

    private static float health(EntityStatMap stats, int stat) {
        EntityStatValue value = stats == null ? null : stats.get(stat);
        return value == null ? -1 : value.get();
    }

    // --- helpers --------------------------------------------------------------------------------

    private List<String> probe(int x, int pz) {
        List<String> lines = new ArrayList<>();
        Crushers.inspect(world, x, y, pz, lines);
        return lines;
    }

    private void expectTook(int pair, Map<Integer, Long> start, Map<Integer, Long> end, int ticks, int slack, String what) {
        Long a = start.get(pair);
        Long b = end.get(pair);
        long took = a == null || b == null ? -1 : b - a;
        test.expect(took >= 0 && took >= ticks - slack && took <= ticks + slack, what + " (" + took + " ticks; " + ticks + " expected)");
    }

    /** What's lying under a pair's gap, by item and how many. */
    private Map<String, Integer> under(int pair, int pz) {
        return lying(new Vector3d(pair + 0.5, y - 3, pz - 0.5), new Vector3d(pair + 2.5, y, pz + 1.5));
    }

    /** How many of an item have been flung west out of the stacked pair's gap. */
    private int westOf(String id) {
        return lying(new Vector3d(across - 4, y - 3, z2 - 1), new Vector3d(across + 0.45, y + 2, z2 + 2)).getOrDefault(id, 0);
    }

    private int onDepot(String id) {
        OpenItems open = ItemLookup.open(world, depot + 1, y - 1, z);
        return open == null ? 0 : open.lying().stream().filter(l -> l.stack().getItemId().equals(id)).mapToInt(l -> l.stack().getQuantity()).sum();
    }

    private Map<String, Integer> lying(Vector3d min, Vector3d max) {
        Map<String, Integer> found = new TreeMap<>();
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (Ref<EntityStore> ref : DroppedItems.within(world, min, max)) {
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            ItemStack stack = item == null ? null : item.getItemStack();
            if (stack != null) {
                found.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
            }
        }
        return found;
    }

    /** Takes in whatever it's given. */
    private static final class Bin implements ItemPort {
        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            return stack.getQuantity();
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return null;
        }
    }
}
