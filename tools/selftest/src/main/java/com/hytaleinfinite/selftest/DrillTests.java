package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthSection;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.machine.Drill;
import com.hytaleinfinite.kinetic.machine.Drills;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Drills: how long each takes to break what's in front of it, at what speed; the cracks it leaves
 * as it goes, and what's dropped; that it breaks what's put in front of it next; what it doesn't
 * break; and that it hurts a player who stands on its bit. A row of rigs, each a motor driving a
 * drill that faces south at a block of its own, in a section of the world of their own.
 */
final class DrillTests {
    private static final String DRILL = "Kinetic_Drill";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String STONE = "Rock_Stone";
    private static final String COBBLE = "Rock_Stone_Cobble";
    private static final String ORE = "Ore_Iron_Slate";
    private static final String GRASS = "Plant_Grass_Jungle";
    private static final String SOIL = "Soil_Grass";
    private static final String CHEST = "Furniture_Ancient_Chest_Small";
    private static final String BAR = "Ingredient_Bar_Iron";
    private static final String TRAP = "Hunt_Trap";
    /** How many ticks either side of the expected one a break may come, for the steps' rounding. */
    private static final int SLACK = 3;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int y;
    private final int z0;
    // The rigs' lanes, two blocks apart: in each, a motor at z0, a drill at z0 + 1 and its block at z0 + 2.
    private final int stone;
    private final int fast;
    private final int backwards;
    private final int ore;
    private final int grass;
    private final int still;
    private final int trap;
    private final int chest;
    /** A drill facing up, for a player to stand on. */
    private final int up;
    /** What's put in front of each rig's drill; when the drill first turned, and when that broke, in the world's ticks. */
    private final Map<Integer, String> placed = new TreeMap<>();
    private final Map<Integer, Long> turned = new TreeMap<>();
    private final Map<Integer, Long> broke = new TreeMap<>();

    DrillTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.ox = x;
        this.y = y;
        this.z0 = z;
        stone = x + 1;
        fast = x + 3;
        backwards = x + 5;
        ore = x + 7;
        grass = x + 9;
        still = x + 11;
        trap = x + 13;
        chest = x + 15;
        up = x + 17;
    }

    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 2, this::load);
        test.step(from + 4, this::start);
        test.step(from + 5, this::watch);
        test.step(from + 25, this::checkCracked);
        // Keep both motor changes out of the shared world's idle-network check at ticks 75–110.
        generator(Math.max(from, 110));
        test.step(from + 100, this::checkBroken);
        test.step(from + 101, this::placeAgain);
        test.step(from + 160, this::checkBrokenAgain);
        return Math.max(from, 110) + 162;
    }

    private void generator(int from) {
        int gx = ox + 19, gz = z0 + 2;
        test.step(from + 3, () -> {
            test.place(gx, y, z0, MOTOR, Direction.SOUTH);
            test.place(gx, y, z0 + 1, DRILL, Direction.SOUTH);
            test.place(gx, y, gz, STONE, Direction.UP);
            test.place(gx, y - 1, gz, "Kinetic_Depot", Direction.UP);
            for (int side : new int[]{-1, 1}) {
                test.place(gx + 2 * side, y, gz, STONE, Direction.UP);
                test.place(gx + side, y, gz - 1, STONE, Direction.UP);
                test.place(gx + side, y, gz + 1, STONE, Direction.UP);
            }
            Fluids.set(world, gx - 1, y, gz, "Water_Source", 8);
            Fluids.set(world, gx + 1, y, gz, "Lava_Source", 9);
        });
        test.step(from + 8, () -> KineticSource.set(world, gx, y, z0, 256));
        test.step(from + 64, () -> {
            var down = ItemLookup.find(world, gx, y - 1, gz, Direction.UP).extract(64, s -> COBBLE.equals(s.getItemId()), true);
            test.expect(!ItemStack.isEmpty(down) && down.getQuantity() > 1 && STONE.equals(Blocks.type(world, gx, y, gz).getId()),
                "water and lava sustain the same drilled stone across multiple strokes · " + down);
            test.place(gx, y + 1, gz, "Kinetic_Chute", Direction.UP);
            test.place(gx, y + 2, gz, "Kinetic_Fan", Direction.DOWN);
            test.place(gx, y + 3, gz, MOTOR, Direction.DOWN);
            test.place(gx + 1, y + 1, gz, "Kinetic_Depot", Direction.UP);
        });
        test.step(from + 69, () -> KineticSource.set(world, gx, y + 3, gz, -128));
        test.step(from + 122, () -> {
            var up = ItemLookup.find(world, gx + 1, y + 1, gz, Direction.UP).extract(64, s -> COBBLE.equals(s.getItemId()), true);
            test.expect(!ItemStack.isEmpty(up) && STONE.equals(Blocks.type(world, gx, y, gz).getId()),
                "an upward chute above the bit can take the generated cobble · " + up);
            Fluids.set(world, gx - 1, y, gz, null, 0);
            Fluids.set(world, gx + 1, y, gz, null, 0);
        });
        test.step(from + 158, () -> {
            test.expect(Blocks.type(world, gx, y, gz) == BlockType.EMPTY,
                "draining the generator lets the next stroke break its last stone");
            for (int i = -2; i <= 2; i++) for (int j = -2; j <= 1; j++)
                for (int k = -1; k <= 3; k++) if (i != -2 || j == 0)
                    Blocks.place(world, gx + i, y + k, gz + j, k < 0 ? STONE : "air", Direction.UP);
        });
    }

    private void clear() {
        for (int x = ox; x <= ox + 20; x++) {
            for (int z = z0 - 1; z <= z0 + 4; z++) {
                for (int dy = 0; dy <= 4; dy++) {
                    Blocks.place(world, x, y + dy, z, "air", Direction.UP);
                    Fluids.set(world, x, y + dy, z, null, 0);
                }
                Blocks.place(world, x, y - 1, z, STONE, Direction.UP);
            }
        }
    }

    /** The motors and drills, each motor stopped as soon as it's placed: they start together later. */
    private void build() {
        // The world is kept between runs: take away what the last one dropped.
        DroppedItems.collect(world, new Vector3d(ox - 2, y - 2, z0 - 3), new Vector3d(ox + 23, y + 8, z0 + 7), new Bin());
        checkHardness();
        checkSaved();
        for (int lane : new int[] {stone, fast, backwards, ore, grass, still, trap, chest}) {
            test.place(lane, y, z0, MOTOR, Direction.SOUTH);
            test.place(lane, y, z0 + 1, DRILL, Direction.SOUTH);
            KineticSource.set(world, lane, y, z0, 0);
        }
        test.place(up, y, z0 + 1, MOTOR, Direction.UP);
        test.place(up, y + 1, z0 + 1, DRILL, Direction.UP);
        KineticSource.set(world, up, y, z0 + 1, 0);
        test.place(grass, y - 1, z0 + 2, SOIL, Direction.UP);
    }

    /** What's in front of each drill. */
    private void load() {
        for (int lane : new int[] {stone, fast, backwards, still}) {
            put(lane, STONE);
        }
        test.place(fast, y - 1, z0 + 2, "Kinetic_Depot", Direction.UP);
        test.place(backwards, y - 1, z0 + 2, "Kinetic_Depot", Direction.UP);
        var full = ItemLookup.find(world, backwards, y - 1, z0 + 2, Direction.UP);
        test.expect(full != null && full.insert(new ItemStack(BAR, 1), false) == 1, "occupy a drill outlet");
        put(ore, ORE);
        put(grass, GRASS);
        put(trap, TRAP);
        put(chest, CHEST);
        ItemPort port = ItemLookup.find(world, chest, y, z0 + 2, null);
        test.expect(port != null && port.insert(new ItemStack(BAR, 7), false) == 7, "iron bars go in the chest in front of a drill");
        Direction facing = front(stone, y, z0 + 1);
        test.expect(facing == Direction.SOUTH, "a drill placed facing south has its bit to the south (" + facing + ")");
        facing = front(up, y + 1, z0 + 1);
        test.expect(facing == Direction.UP, "and one placed facing up, its bit up (" + facing + ")");
    }

    private void start() {
        KineticSource.set(world, stone, y, z0, 64);
        KineticSource.set(world, fast, y, z0, 256);
        KineticSource.set(world, backwards, y, z0, -64);
        KineticSource.set(world, ore, y, z0, 64);
        KineticSource.set(world, grass, y, z0, 16);
        KineticSource.set(world, trap, y, z0, 64);
        KineticSource.set(world, chest, y, z0, 256);
    }

    /** Notes, each tick, when each drill first turns and when its block breaks. */
    private void watch() {
        KineticNetworks networks = KineticNetworks.of(world);
        long now = world.getTick();
        boolean watching = false;
        for (int lane : new int[] {stone, fast, backwards, ore, grass, chest}) {
            if (!turned.containsKey(lane) && networks.speed(lane, y, z0 + 1) != 0) {
                turned.put(lane, now);
            }
            BlockType there = Blocks.type(world, lane, y, z0 + 2);
            if (!broke.containsKey(lane) && (there == null || !there.getId().equals(placed.get(lane)))) {
                broke.put(lane, now);
            }
            watching |= !broke.containsKey(lane);
        }
        if (watching) {
            test.later(1, this::watch);
        }
    }

    /** Partway through, the stone it's drilling is cracked: shown to players as the game shows a pickaxe's. */
    private void checkCracked() {
        float health = health(stone, y, z0 + 2);
        test.expect(health > 0.05f && health < 0.95f, "stone partway through being drilled is cracked (" + health + " of its health left)");
        test.expect(health(still, y, z0 + 2) == 1f, "stone in front of a still drill isn't");
        List<String> lines = new ArrayList<>();
        Drills.inspect(world, stone, y, z0 + 1, lines);
        test.expect(lines.size() == 1 && lines.getFirst().contains("% through, 1.5 s a block"),
            "the probe says how far a drill at 64 RPM is through stone, and that stone takes it 1.5 seconds " + lines);
    }

    private void checkBroken() {
        // In steps of a twentieth of a second: stone at 64 RPM gives way a tenth every third step
        // (1.5 s); at 256 every step; iron ore at 64 every fifth; a plant at once.
        expectBroke(stone, 42, "a drill turning at 64 RPM breaks stone in a second and a half");
        expectBroke(fast, 15, "one at 256 RPM, in half a second");
        expectBroke(backwards, 42, "one turning backwards breaks it as soon as one turning forwards");
        expectBroke(ore, 69, "iron ore, twice as hard, takes one at 64 RPM over two seconds");
        expectBroke(grass, 1, "and a plant gives way at once, even at 16 RPM");
        test.expect(Blocks.type(world, still, y, z0 + 2) != null && STONE.equals(Blocks.type(world, still, y, z0 + 2).getId()),
            "a drill that isn't turning breaks nothing");
        BlockType trapped = Blocks.type(world, trap, y, z0 + 2);
        test.expect(trapped != null && TRAP.equals(trapped.getId()), "nor does one facing a block nothing can break");
        List<String> lines = new ArrayList<>();
        Drills.inspect(world, trap, y, z0 + 1, lines);
        test.expect(lines.equals(List.of("Drill: nothing in front of it to break")), "the probe says so " + lines);
        test.expect(count(stone, COBBLE) == 1, "stone drilled drops cobble, as for a pickaxe " + dropped(stone));
        test.expect(stored(fast, 1, COBBLE) && count(fast, COBBLE) == 0,
            "the generator sends one cobble to the depot directly underneath");
        test.expect(stored(backwards, 1, BAR) && count(backwards, COBBLE) == 1,
            "a blocked outlet leaves the drop loose and keeps its first stack " + dropped(backwards));
        test.expect(count(ore, "Ore_Iron") == 1 && count(ore, "Rock_Slate_Cobble") == 1, "iron ore, its ore and cobble " + dropped(ore));
        test.expect(count(chest, CHEST) == 1 && count(chest, BAR) == 7, "a chest, itself and what was in it " + dropped(chest));
        test.expect(count(grass, GRASS) == 0, "and a plant, what it drops for a player: nothing " + dropped(grass));
    }

    /** Stone put in front of a drill that's broken its last: it breaks that too, as it would a cobblestone generator's. */
    private void placeAgain() {
        DroppedItems.collect(world, new Vector3d(stone, y - 1, z0 + 1), new Vector3d(stone + 1, y + 2, z0 + 4), new Bin());
        test.place(stone, y - 2, z0 + 2, "Kinetic_Depot", Direction.UP);
        test.place(stone, y - 1, z0 + 2, "Kinetic_Chute", Direction.UP);
        broke.remove(stone);
        turned.put(stone, world.getTick());
        put(stone, STONE);
        watch();
    }

    private void checkBrokenAgain() {
        // Idle, it looks once a step; the first blow comes the step after it sees the stone.
        expectBroke(stone, 45, "a drill breaks stone put in front of it after its last");
        test.expect(stored(stone, 2, COBBLE) && count(stone, COBBLE) == 0,
            "the replacement stone sends exactly one cobble through the chute " + dropped(stone));
    }

    private boolean stored(int lane, int below, String id) {
        var port = ItemLookup.find(world, lane, y - below, z0 + 2, null);
        var found = port == null ? null : port.extract(99, s -> id.equals(s.getItemId()), true);
        return !ItemStack.isEmpty(found) && found.getQuantity() == 1;
    }

    private void put(int lane, String id) {
        test.place(lane, y, z0 + 2, id, Direction.UP);
        placed.put(lane, id);
    }

    private void expectBroke(int lane, int ticks, String what) {
        Long from = turned.get(lane);
        Long at = broke.get(lane);
        long took = from == null || at == null ? -1 : at - from;
        test.expect(took >= 0 && took >= ticks - SLACK && took <= ticks + SLACK, what + " (" + took + " ticks; " + ticks + " expected)");
    }

    // --- data -----------------------------------------------------------------------------------

    /** How hard machines find blocks: as many times stone's hardness as an iron tool takes blows to each. */
    private void checkHardness() {
        Map<String, Float> expected = new TreeMap<>(Map.of(
            STONE, 1.5f, "Soil_Dirt", 1.5f, ORE, 3f, "Wood_Oak_Trunk", 2.5f, GRASS, 0f, TRAP, -1f, "Empty", -1f));
        expected.forEach((id, hardness) -> {
            BlockType type = BlockType.getAssetMap().getAsset(id);
            float found = BlockBreaking.hardness(type);
            test.expect(Math.abs(found - hardness) < 1.0e-3f, id + " is " + hardness + " hard to a machine (" + found + ")");
        });
        test.expect(Math.abs(Drills.harm(16) - 8.75f) < 1.0e-3f && Math.abs(Drills.harm(64) - 25f) < 1.0e-3f && Math.abs(Drills.harm(256) - 50f) < 1.0e-3f,
            "a drill hurts harder the faster it turns: 8.75 at 16 RPM, 25 at 64, 50 at 256 (" + Drills.harm(16) + ", " + Drills.harm(64) + ", " + Drills.harm(256) + ")");
        DamageCause cause = DamageCause.getAssetMap().getAsset(Drills.CAUSE);
        test.expect(cause != null && "kinetic.deathCause.drill".equals(cause.getDeathMessageKey()), "a drill kills with a death message of its own");
        KineticBlock block = KineticBlock.of(BlockType.getAssetMap().getAsset(DRILL));
        test.expect(block != null && block.impact() == 4, "a drill takes 4 stress a RPM");
    }

    @SuppressWarnings("deprecation")
    private void checkSaved() {
        Drill drill = new Drill();
        Drill loaded = Drill.CODEC.decode(Drill.CODEC.encode(drill));
        test.expect(loaded != null, "a drill is saved and loaded");
    }

    // --- in use ---------------------------------------------------------------------------------

    /** Has a player stand on a drill's bit as it turns: they're hurt, unless they're in creative mode. */
    void use(PretendPlayer player, Runnable then) {
        Ref<EntityStore> entity = player.ref().getReference();
        Store<EntityStore> store = entity.getStore();
        boolean creative = Creatures.isCreative(store, entity);
        EntityStatMap stats = store.getComponent(entity, EntityStatMap.getComponentType());
        int healthStat = DefaultEntityStatTypes.getHealth();
        if (stats != null) {
            stats.maximizeStatValue(healthStat);
        }
        player.stand(up + 0.5, y + 1 + 19 / 32.0 + 0.01, z0 + 1.5);
        float before = health(stats, healthStat);
        KineticSource.set(world, up, y, z0 + 1, 64);
        test.later(30, () -> {
            float after = health(stats, healthStat);
            if (creative) {
                test.expect(after == before, "a player in creative mode standing on a drill's bit isn't hurt (" + before + " to " + after + ")");
            } else {
                test.expect(after < before && after > 0, "a player standing on a drill's bit is hurt (" + before + " to " + after + ")");
            }
            KineticSource.set(world, up, y, z0 + 1, 0);
            player.stand(up + 0.5, y + 4, z0 + 4.5);
            if (stats != null) {
                stats.maximizeStatValue(healthStat);
            }
            then.run();
        });
    }

    private static float health(EntityStatMap stats, int stat) {
        EntityStatValue value = stats == null ? null : stats.get(stat);
        return value == null ? -1 : value.get();
    }

    // --- helpers --------------------------------------------------------------------------------

    private Direction front(int x, int fy, int z) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, fy, z));
        return block == null ? null : block.front(Blocks.rotation(world, x, fy, z));
    }

    private float health(int x, int hy, int z) {
        var section = Blocks.sectionRef(world, x, hy, z);
        BlockHealthSection health = section == null ? null
            : world.getChunkStore().getStore().getComponent(section, BlockHealthModule.get().getBlockHealthSectionComponentType());
        return health == null ? -1 : health.getHealth(x & 31, hy & 31, z & 31);
    }

    /** What's been dropped round a lane's block, by item and how many. */
    private Map<String, Integer> dropped(int lane) {
        Map<String, Integer> found = new TreeMap<>();
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (Ref<EntityStore> ref : DroppedItems.within(world, new Vector3d(lane - 0.5, y - 1, z0 + 1), new Vector3d(lane + 1.5, y + 2, z0 + 4))) {
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            ItemStack stack = item == null ? null : item.getItemStack();
            if (stack != null) {
                found.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
            }
        }
        return found;
    }

    private int count(int lane, String id) {
        return dropped(lane).getOrDefault(id, 0);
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
