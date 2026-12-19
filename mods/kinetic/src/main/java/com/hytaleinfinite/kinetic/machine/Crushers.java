package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSounds;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.Bits;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.machine.CrushingWheel.Gap;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Crushing wheels at work. Two with the same axis, a block apart across it, make a gap between
 * them if it's clear; and while both turn, toward each other where they meet in it, what goes into
 * the gap goes through it the way their rims go, and is crushed on the way.
 *
 * <p>A dropped item that falls in is drawn through, slowly, and taken in a little past the middle;
 * or a chute or belt hands one in. Then the gap works at it, the sooner the faster the wheels turn;
 * a whole stack takes longer than one thing, though not as many times as long. Each thing in it
 * becomes what its crushing recipe makes, or else the millstone's; one with neither is crushed to
 * nothing. That comes out of the far side of the gap, onto a belt or depot there or flung out, and
 * only then does it take in the next. Players and creatures that fall in are held there, drawn
 * through as slowly, and hurt till they die, or till they're through. While the wheels stand
 * still, or turn the same way, dropped items rest in the gap as on a floor.
 */
public final class Crushers {
    /** The sides a wheel keeps its gaps on: those its coordinates grow toward. */
    static final Direction[] SIDES = {Direction.EAST, Direction.UP, Direction.SOUTH};
    /** The bench its recipes name; and the millstone's, for what has none of its own. */
    public static final String CRUSHING = "Kinetic_Crushing";
    static final String MILLING = "Kinetic_Millstone";
    /** Wheels work in steps of a twentieth of a second, whatever the world's tick rate. */
    static final double STEP = 1 / 20.0;
    /** How many steps a second of a recipe's time is. */
    static final float STEPS_PER_SECOND = 20;
    /** A gap's speed is its wheels' RPM over this. */
    static final float RPM_PER_SPEED = 50;
    /** How much work a thing with no recipe is, in steps at the least speed's worth. */
    static final float NO_RECIPE = 100;
    /** When there's less than this left of the work at a thing, it's crushed, and only has to come out. */
    static final float CRUSHED_AT = 20;
    /** The most, and the least, of that work done in a step. */
    static final float MOST = 20;
    static final float LEAST = 0.25f;
    /** How fast what's in a gap is drawn through it, at most, in blocks a second. */
    static final double DRAWN = 0.5;
    /** How fast it's drawn to the middle across the gap: so many times its distance from it, a second. */
    static final double CENTRING = 2.5;
    /** How far past the middle of a gap a dropped item is taken in, the way the gap goes. */
    static final double TAKEN_PAST = 0.25;
    /** How high up a gap dropped items rest, while it isn't drawing them through. */
    static final double FLOOR = 13 / 16.0;
    /** Where what's crushed comes out: this far from the middle of the gap, the way it goes. */
    static final double OUT = 0.55;
    /** How fast what's crushed flies out, in blocks a second: out of the side of a gap; out of its top. */
    static final double OUT_SIDEWAYS = 5;
    static final double OUT_UP = 10;
    /** How far out of a gap those it holds may be, and still be held, in blocks. */
    static final double REACH = 0.5;
    /** How fast those it holds sink, in a gap that goes across, in blocks a second. */
    static final double SINKING = 0.4;
    /** Default harm for integrations that show base damage, before server configuration. */
    public static final float HARM = 20;
    public static int harm() { return KineticSettings.current().crushingDamage(); }
    static final int HURT_EVERY = 10;
    /** The cause it hurts with: its death message says crushing wheels did it. */
    public static final String CAUSE = "Kinetic_Crushing";
    /** For how many steps after it's killed someone it lets through what falls in: what they drop. */
    static final int LET_THROUGH = 40;
    /** How many steps apart it throws up bits of what it's crushing. */
    static final int BITS_EVERY = 5;
    /** The bits it throws up: of a block, lively; of anything else, hardly moving, falling. */
    private static final String BLOCK_BITS = "Kinetic_Crushing";
    private static final String ITEM_BITS = "Kinetic_Crushing_Item";
    /** How those it holds are moved: what's set is all they have. */
    private static final VelocityConfig HELD = held();

    private static ComponentType<ChunkStore, CrushingWheel> type;
    /** What's come out of a gap, and which: that gap lets it be. */
    private static final Map<Ref<EntityStore>, Long> CAME_OUT = new ConcurrentHashMap<>();

    private final BlockTracker wheels;

    public Crushers(@Nonnull ComponentType<ChunkStore, CrushingWheel> componentType, @Nonnull BlockTracker wheels) {
        type = componentType;
        this.wheels = wheels;
    }

    private static VelocityConfig held() {
        VelocityConfig config = new VelocityConfig();
        config.setGroundResistance(0);
        config.setGroundResistanceMax(0);
        config.setAirResistance(0);
        config.setAirResistanceMax(0);
        return config;
    }

    /** The crushing wheel at a block, or null if there's none. */
    @Nullable
    public static CrushingWheel at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** The way a wheel's axle points, one way or the other: its front; null if it isn't a kinetic block. */
    @Nullable
    static Direction axle(@Nonnull World world, int x, int y, int z) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        return block == null ? null : block.front(Blocks.rotation(world, x, y, z));
    }

    /**
     * Two wheels and the gap between them, from the one on the gap's west, lower or north side: the
     * side of it the gap is on ({@link #SIDES}); the way things go through it, or null if they don't;
     * and its first wheel's speed.
     */
    record Pair(int x, int y, int z, int side, @Nullable Direction facing, float rpm) {
        Direction way() {
            return SIDES[side];
        }

        int gx() {
            return x + way().dx;
        }

        int gy() {
            return y + way().dy;
        }

        int gz() {
            return z + way().dz;
        }

        int ox() {
            return x + 2 * way().dx;
        }

        int oy() {
            return y + 2 * way().dy;
        }

        int oz() {
            return z + 2 * way().dz;
        }

        long gap() {
            return BlockPos.pack(gx(), gy(), gz());
        }

        /** How fast it works, and draws things in: its first wheel's speed over {@link #RPM_PER_SPEED}; 0 if it doesn't. */
        float speed() {
            return facing == null ? 0 : Math.abs(rpm) / RPM_PER_SPEED;
        }

        Vector3d middle() {
            return new Vector3d(gx() + 0.5, gy() + 0.5, gz() + 0.5);
        }
    }

    /** What {@link #pair} says when it can't tell: the other wheel's place isn't loaded. */
    private static final Pair UNKNOWN = new Pair(0, 0, 0, 0, null, 0);

    /**
     * The pair whose gap is on a side of the wheel here, if there's another wheel with the same axis
     * there and the gap between them is clear; else null; {@link #UNKNOWN} if it can't tell.
     */
    @Nullable
    static Pair pair(@Nonnull World world, @Nonnull KineticNetworks networks, int x, int y, int z, int side) {
        Direction way = SIDES[side];
        Direction axle = axle(world, x, y, z);
        if (axle == null || axle.axis() == way.axis()) {
            return null;
        }
        int ox = x + 2 * way.dx;
        int oy = y + 2 * way.dy;
        int oz = z + 2 * way.dz;
        if (Blocks.type(world, ox, oy, oz) == null || Blocks.type(world, x + way.dx, y + way.dy, z + way.dz) == null) {
            return UNKNOWN;
        }
        Direction other = at(world, ox, oy, oz) == null ? null : axle(world, ox, oy, oz);
        if (other == null || other.axis() != axle.axis() || !Blocks.isClear(Blocks.type(world, x + way.dx, y + way.dy, z + way.dz))) {
            return null;
        }
        float a = networks.speed(x, y, z);
        float b = networks.speed(ox, oy, oz);
        Direction facing = null;
        if (a != 0 && b != 0) {
            Direction mine = rim(axle, way, a);
            if (mine == rim(other, way.opposite(), b)) {
                facing = mine;
            }
        }
        return new Pair(x, y, z, side, facing, a);
    }

    /**
     * Which way the rim of a wheel goes on one side of it, turning at a speed about its front:
     * counterclockwise looking at its front, if the speed's positive.
     */
    static Direction rim(@Nonnull Direction front, @Nonnull Direction side, float speed) {
        int sign = speed > 0 ? 1 : -1;
        return Direction.of(
            sign * (front.dy * side.dz - front.dz * side.dy),
            sign * (front.dz * side.dx - front.dx * side.dz),
            sign * (front.dx * side.dy - front.dy * side.dx));
    }

    public void tick(@Nonnull World world) {
        long[] positions = wheels.positions(world);
        CAME_OUT.keySet().removeIf(ref -> !ref.isValid());
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        double seconds = 1.0 / Math.max(1, world.getTps());
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            CrushingWheel wheel = at(world, x, y, z);
            if (wheel == null) {
                continue;
            }
            carry(world, x, y, z, networks.speed(x, y, z));
            boolean changed = false;
            for (int side = 0; side < SIDES.length; side++) {
                Pair pair = pair(world, networks, x, y, z, side);
                if (pair == UNKNOWN) {
                    continue;
                }
                Gap gap = wheel.gaps[side];
                if (pair == null) {
                    if (gap != null) {
                        // The gap's gone: what was in it falls out there.
                        Direction way = SIDES[side];
                        DroppedItems.scatter(world, x + way.dx, y + way.dy, z + way.dz, wheel.contents(side));
                        changed |= !gap.isEmpty();
                        wheel.gaps[side] = null;
                    }
                    continue;
                }
                if (gap == null) {
                    gap = wheel.gaps[side] = new Gap();
                }
                changed |= work(world, pair, gap, seconds);
            }
            if (changed) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
    }

    /** Horizontal wheels carry riders along the upper rim, even without a matching wheel. */
    private static void carry(World world, int x, int y, int z, float rpm) {
        if (rpm == 0 || SignalInputs.level(world, x, y, z) > 0) return;
        Direction axis = axle(world, x, y, z);
        if (axis == null || axis.dy != 0) return;
        Direction ahead = rim(axis, Direction.UP, rpm);
        double speed = Math.abs(rpm) / 20.0;
        var store = world.getEntityStore().getStore();
        for (var rider : Creatures.touching(world, new Vector3d(x, y + .9, z), new Vector3d(x + 1, y + 1.1, z + 1))) {
            var transform = store.getComponent(rider, TransformComponent.getComponentType());
            if (transform == null || Creatures.isCreative(store, rider)) continue;
            var feet = transform.getPosition();
            // One supporting block per rider. A neighbouring gap takes over when they step off the rim.
            if (feet.x < x || feet.x >= x + 1 || feet.z < z || feet.z >= z + 1 || Math.abs(feet.y - y - 1) > .1) continue;
            var states = Pushing.states(store, rider);
            if (states != null && (states.crouching || states.flying || states.passenger || states.jumping || states.mounting)) continue;
            Pushing.push(world, rider, new Vector3d(ahead.dx * speed, 0, ahead.dz * speed), !Pushing.isMoving(store, rider));
        }
    }

    /** A tick of a gap: what it holds and draws in, it moves; and its steps that are due. */
    private static boolean work(World world, Pair pair, Gap gap, double seconds) {
        Direction facing = pair.facing() == null ? Direction.DOWN : pair.facing();
        if (paused(world, pair)) {
            gap.drawing = null;
            gap.drawnTo = null;
            move(world, pair, gap, facing, 0, seconds);
            return false;
        }
        float speed = pair.speed();
        move(world, pair, gap, facing, speed, seconds);
        boolean changed = false;
        gap.since += seconds;
        while (gap.since >= STEP) {
            gap.since -= STEP;
            changed |= step(world, pair, gap, facing, speed);
        }
        if (speed > 0 && (gap.drawing != null || !gap.input.isEmpty() || !gap.holding.isEmpty())) {
            KineticSounds sounds = KineticSounds.of(world);
            sounds.working(pair.x(), pair.y(), pair.z());
            sounds.working(pair.ox(), pair.oy(), pair.oz());
        }
        return changed;
    }

    // --- steps ----------------------------------------------------------------------------------

    /** One step of a gap: a twentieth of a second of its work. Returns whether what it keeps changed. */
    static boolean step(World world, Pair pair, Gap gap, Direction facing, float speed) {
        if (gap.letThrough > 0) {
            gap.letThrough--;
        }
        if (speed == 0) {
            return false;
        }
        hurt(world, pair, gap, facing);
        if (!gap.isBusy()) {
            gap.drawing = firstIn(world, pair, gap, facing);
            if (gap.drawing != null) {
                TransformComponent transform = gap.drawing.getStore().getComponent(gap.drawing, TransformComponent.getComponentType());
                gap.drawnTo = transform == null ? null : new Vector3d(transform.getPosition());
            }
        }
        if (gap.drawing != null) {
            return draw(world, pair, gap, facing);
        }
        if (gap.isEmpty()) {
            return false;
        }
        ItemStack input = gap.input.getItemStack((short) 0);
        float times = gap.crushed || ItemStack.isEmpty(input) ? 1 : (float) (Math.log(input.getQuantity()) / Math.log(2));
        gap.left -= Math.clamp(speed * 4 / times, LEAST, MOST);
        if (!ItemStack.isEmpty(input) && --gap.bits <= 0) {
            gap.bits = BITS_EVERY;
            Item item = input.getItem();
            Bits.spawn(world, item != null && item.hasBlockType() ? BLOCK_BITS : ITEM_BITS, pair.middle(), input);
        }
        if (gap.left < CRUSHED_AT && !gap.crushed) {
            crush(gap);
            gap.crushed = true;
            return true;
        }
        if (gap.left > 0) {
            return true;
        }
        gap.left = 0;
        out(world, pair, gap, facing);
        return true;
    }

    /**
     * The first dropped item in a gap that's to be drawn in; null if there's none. A gap that goes up
     * only draws in what comes from below: what falls on it rests on top.
     */
    @Nullable
    private static Ref<EntityStore> firstIn(World world, Pair pair, Gap gap, Direction facing) {
        if (gap.letThrough > 0) {
            return null;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (Ref<EntityStore> item : itemsIn(world, pair)) {
            if (cameOut(item, pair)) {
                continue;
            }
            TransformComponent transform = store.getComponent(item, TransformComponent.getComponentType());
            if (transform == null) continue;
            if (facing == Direction.UP) {
                var velocity = store.getComponent(item, Velocity.getComponentType());
                if (isOnTop(pair, transform.getPosition()) || gap.rim.contains(item)
                        || velocity != null && velocity.getY() < -.01) continue;
            }
            return item;
        }
        return null;
    }

    /** Whether a dropped item came out of a gap: then the gap lets it be. */
    private static boolean cameOut(Ref<EntityStore> item, Pair pair) {
        Long from = CAME_OUT.get(item);
        return from != null && from == pair.gap();
    }

    /** Whether a dropped item is high enough in a gap that goes up to rest on top of it. */
    private static boolean isOnTop(Pair pair, Vector3d at) {
        return at.y >= pair.gy() + TAKEN_PAST;
    }

    /** The dropped items in a gap: any part of them in its block. */
    private static List<Ref<EntityStore>> itemsIn(World world, Pair pair) {
        return itemsIn(world, pair, 0);
    }

    private static List<Ref<EntityStore>> itemsIn(World world, Pair pair, double above) {
        return DroppedItems.within(world, new Vector3d(pair.gx() - 0.125, pair.gy() - 0.25, pair.gz() - 0.125),
            new Vector3d(pair.gx() + 1.125, pair.gy() + 1 + above, pair.gz() + 1.125));
    }

    /** A step of drawing in a dropped item: it's taken in once it's past the middle; let go if it's got away. */
    private static boolean draw(World world, Pair pair, Gap gap, Direction facing) {
        Ref<EntityStore> item = gap.drawing;
        Store<EntityStore> store = world.getEntityStore().getStore();
        TransformComponent transform = item.isValid() ? store.getComponent(item, TransformComponent.getComponentType()) : null;
        ItemComponent dropped = transform == null ? null : store.getComponent(item, ItemComponent.getComponentType());
        ItemStack stack = dropped == null ? null : dropped.getItemStack();
        Vector3d at = transform == null ? null : transform.getPosition();
        if (ItemStack.isEmpty(stack) || !near(pair, at, 0.125, 0.25, REACH)) {
            gap.drawing = null;
            gap.drawnTo = null;
            return false;
        }
        double along = facing.axis() == 0 ? at.x : facing.axis() == 1 ? at.y : at.z;
        double middle = facing.axis() == 0 ? pair.gx() + 0.5 : facing.axis() == 1 ? pair.gy() + 0.5 : pair.gz() + 0.5;
        if (!isPast(facing, along, middle)) {
            return false;
        }
        take(gap, stack);
        store.removeEntity(item, RemoveReason.REMOVE);
        gap.drawing = null;
        gap.drawnTo = null;
        return true;
    }

    /**
     * Whether a thing at this coordinate, along the axis of the way a gap goes, is far enough to be
     * taken in: below a quarter of a block under its middle, in a gap that goes down; above a
     * quarter of a block under it, in one that goes up; and so across.
     */
    static boolean isPast(Direction facing, double along, double middle) {
        int sign = facing.sign();
        return along * -sign < (middle - TAKEN_PAST) * -sign;
    }

    /** Takes a stack into a gap, to crush. */
    static void take(Gap gap, ItemStack stack) {
        gap.input.clear();
        gap.output.clear();
        gap.input.setItemStackForSlot((short) 0, stack);
        CraftingRecipe recipe = recipe(stack);
        gap.left = recipe == null ? NO_RECIPE : recipe.getTimeSeconds() * STEPS_PER_SECOND;
        gap.crushed = false;
        gap.bits = 0;
    }

    /** What a gap makes of a thing: its crushing recipe, or else the millstone's; null if it has neither. */
    @Nullable
    static CraftingRecipe recipe(@Nullable ItemStack stack) {
        CraftingRecipe recipe = MachineRecipes.find(CRUSHING, stack);
        return recipe != null ? recipe : MachineRecipes.find(MILLING, stack);
    }

    /** Crushes what a gap holds: each of it makes what its recipe does, by itself; with no recipe, nothing. */
    static void crush(Gap gap) {
        ItemStack input = gap.input.getItemStack((short) 0);
        gap.input.clear();
        CraftingRecipe recipe = recipe(input);
        if (ItemStack.isEmpty(input) || recipe == null) {
            return;
        }
        int each = Math.max(1, recipe.getInput()[0].getQuantity());
        List<ItemStack> made = new ArrayList<>();
        for (int i = 0; i < input.getQuantity() / each; i++) {
            made.addAll(MachineRecipes.made(recipe, ThreadLocalRandom.current()));
        }
        if (input.getQuantity() % each > 0) {
            made.add(input.withQuantity(input.getQuantity() % each));
        }
        // A pack can supply a recipe whose yield exceeds the entire discharge buffer.
        // Return the original load intact, without awarding a partial set of products.
        if (!Containers.fits(gap.output, made)) {
            gap.output.addItemStack(input);
        } else if (!made.isEmpty()) {
            gap.output.addItemStacks(made);
        }
    }

    /** Discharge directly into an accepting inventory. Keep any remaining products across reloads. */
    private static void out(World world, Pair pair, Gap gap, Direction facing) {
        int nx = pair.gx() + facing.dx, ny = pair.gy() + (facing == Direction.UP ? 1 : -1);
        int nz = pair.gz() + facing.dz;
        if (Blocks.type(world, nx, ny, nz) == null) return;
        ItemPort onto = facing == Direction.DOWN ? Belts.processed(world, nx, ny, nz) : null;
        if (onto == null) onto = ItemLookup.find(world, nx, ny, nz, facing == Direction.UP ? Direction.DOWN : Direction.UP);
        if (onto != null && onto.canInsert()) {
            for (short slot = 0; slot < gap.output.getCapacity(); slot++) {
                ItemStack stack = gap.output.getItemStack(slot);
                if (!ItemStack.isEmpty(stack)) {
                    Containers.move(gap.output, slot, onto, stack.getQuantity());
                }
            }
            return;
        }
        Vector3d from = pair.middle().add(facing.dx * OUT, facing.dy * OUT, facing.dz * OUT);
        double fast = facing == Direction.UP ? OUT_UP : facing.dy == 0 ? OUT_SIDEWAYS : 0;
        Vector3d speed = new Vector3d(facing.dx * fast, facing.dy * fast, facing.dz * fast);
        for (short slot = 0; slot < gap.output.getCapacity(); slot++) {
            ItemStack stack = gap.output.getItemStack(slot);
            if (ItemStack.isEmpty(stack)) continue;
            Ref<EntityStore> thrown = DroppedItems.spawn(world, from, speed, stack);
            if (thrown != null) {
                CAME_OUT.put(thrown, pair.gap());
                gap.output.removeItemStackFromSlot(slot);
            }
        }
    }

    // --- what it holds ----------------------------------------------------------------------------

    /**
     * A tick of moving what's in a gap: the item it's drawing in, through it; dropped items it isn't,
     * resting as on a floor, if it goes down; players and creatures it holds, through it.
     */
    private static void move(World world, Pair pair, Gap gap, Direction facing, float speed, double seconds) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        double drawn = Math.min(speed, DRAWN);
        if (gap.drawing != null && gap.drawing.isValid() && gap.drawnTo != null) {
            Vector3d to = gap.drawnTo;
            TransformComponent transform = store.getComponent(gap.drawing, TransformComponent.getComponentType());
            if (transform != null) {
                Vector3d at = transform.getPosition();
                Vector3d motion = motion(pair, facing, at, drawn, false);
                to.add(motion.x * seconds, motion.y * seconds, motion.z * seconds);
                if (facing.dy == 0) {
                    to.y = at.y; // Across: it rests on whatever's under it.
                }
                transform.setPosition(to);
                Velocity velocity = store.getComponent(gap.drawing, Velocity.getComponentType());
                if (velocity != null) {
                    velocity.setZero();
                }
            }
        }
        if (facing != Direction.UP || gap.letThrough > 0) gap.rim.clear();
        if (facing.dy != 0 && gap.letThrough == 0) {
            // What it isn't drawing in rests low in a gap that goes down, as on a floor; and on top
            // of one that goes up, what's come out of it too.
            boolean down = facing == Direction.DOWN;
            double floor = pair.gy() + (down ? FLOOR : 1);
            // The spatial index and the physics step can disagree for a tick. A fast fall
            // through the output rim must never turn into an input from below.
            var nearby = itemsIn(world, pair, down ? 0 : REACH);
            if (!gap.rim.isEmpty()) {
                for (var item : gap.rim) if (item.isValid() && !nearby.contains(item)) nearby.add(item);
                gap.rim.removeIf(item -> !item.isValid());
            }
            for (Ref<EntityStore> item : nearby) {
                boolean fromAbove = !down && gap.rim.remove(item);
                if (item.equals(gap.drawing) || (down && cameOut(item, pair))) continue;
                TransformComponent transform = store.getComponent(item, TransformComponent.getComponentType());
                if (transform == null) continue;
                Vector3d at = transform.getPosition();
                if (at.x < pair.gx() - .125 || at.x > pair.gx() + 1.125
                        || at.z < pair.gz() - .125 || at.z > pair.gz() + 1.125) continue;
                Velocity velocity = store.getComponent(item, Velocity.getComponentType());
                if (!down) {
                    if (at.y > floor + REACH || at.y < floor - 2 || velocity != null && velocity.getY() > 0) continue;
                    if (!fromAbove && !isOnTop(pair, at)
                            && (at.y < pair.gy() - .25 || velocity == null || velocity.getY() >= -.01)) continue;
                    gap.rim.add(item);
                }
                if (at.y > floor) continue;
                if (at.y < floor) transform.setPosition(new Vector3d(at.x, floor, at.z));
                if (velocity != null) velocity.setZero();
            }
        }
        if (speed == 0) {
            gap.holding.clear();
            return;
        }
        for (Ref<EntityStore> creature : Creatures.touching(world, new Vector3d(pair.gx(), pair.gy(), pair.gz()),
            new Vector3d(pair.gx() + 1, pair.gy() + 1, pair.gz() + 1))) {
            if (!gap.holding.containsKey(creature) && !Creatures.isCreative(store, creature)) {
                gap.holding.put(creature, 0);
            }
        }
        Vector3d min = new Vector3d(pair.gx() - REACH, pair.gy() - REACH, pair.gz() - REACH);
        Vector3d max = new Vector3d(pair.gx() + 1 + REACH, pair.gy() + 1 + REACH, pair.gz() + 1 + REACH);
        for (Iterator<Ref<EntityStore>> it = gap.holding.keySet().iterator(); it.hasNext(); ) {
            Ref<EntityStore> creature = it.next();
            TransformComponent transform = creature.isValid() ? store.getComponent(creature, TransformComponent.getComponentType()) : null;
            Velocity velocity = transform == null ? null : store.getComponent(creature, Velocity.getComponentType());
            if (velocity == null || !Creatures.isIn(store, creature, min, max)) {
                it.remove();
                continue;
            }
            MovementStates states = Pushing.states(store, creature);
            Vector3d motion = motion(pair, facing, transform.getPosition(), drawn, states != null && states.crouching);
            if (facing.dy == 0) {
                motion.y = -SINKING;
            }
            velocity.addInstruction(motion, HELD, ChangeVelocityType.Set);
        }
    }

    /**
     * How fast something at a place in a gap is moved: through it the way it goes, and to its middle
     * across that; not across it, if it's a player crouching.
     */
    private static Vector3d motion(Pair pair, Direction facing, Vector3d at, double drawn, boolean crouching) {
        double toward = crouching ? 0 : CENTRING;
        Vector3d motion = new Vector3d(
            (pair.gx() + 0.5 - at.x) * toward, 0, (pair.gz() + 0.5 - at.z) * toward);
        if (facing.dx != 0) {
            motion.x = facing.dx * drawn;
        } else if (facing.dz != 0) {
            motion.z = facing.dz * drawn;
        } else {
            motion.y = facing.dy * drawn;
        }
        return motion;
    }

    /** Hurts those a gap holds, each in its turn; one it would kill, it first puts out where what's crushed comes out. */
    private static void hurt(World world, Pair pair, Gap gap, Direction facing) {
        int damage = harm();
        if (damage == 0 || gap.holding.isEmpty()) {
            return;
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (Map.Entry<Ref<EntityStore>, Integer> held : gap.holding.entrySet()) {
            Ref<EntityStore> creature = held.getKey();
            if (held.getValue() > 0) {
                held.setValue(held.getValue() - 1);
                continue;
            }
            held.setValue(HURT_EVERY - 1);
            if (!creature.isValid()) {
                continue;
            }
            if (health(store, creature) <= damage) {
                double out = OUT + 0.5;
                Creatures.put(world, creature, pair.middle().add(facing.dx * out, facing.dy * out, facing.dz * out));
                gap.letThrough = LET_THROUGH;
            }
            Creatures.hurt(world, creature, CAUSE, damage);
        }
    }

    private static float health(Store<EntityStore> store, Ref<EntityStore> creature) {
        EntityStatMap stats = store.getComponent(creature, EntityStatMap.getComponentType());
        EntityStatValue health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        return health == null ? Float.MAX_VALUE : health.get();
    }

    /** Whether a place is near enough a gap: the gap's block, grown by {@code across} and {@code down}, and then by {@code more}. */
    private static boolean near(Pair pair, @Nullable Vector3d at, double across, double down, double more) {
        return at != null
            && at.x > pair.gx() - across - more && at.x < pair.gx() + 1 + across + more
            && at.y > pair.gy() - down - more && at.y < pair.gy() + 1 + more
            && at.z > pair.gz() - across - more && at.z < pair.gz() + 1 + across + more;
    }

    // --- chutes and belts -------------------------------------------------------------------------

    /**
     * The port of a gap between crushing wheels, which chutes and belts hand things into: it takes a
     * stack, while it's idle, from any side but the one what's crushed comes out of.
     */
    @Nullable
    public static ItemPort port(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        if (type == null || !Blocks.isClear(Blocks.type(world, x, y, z))) {
            return null;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        for (int s = 0; s < SIDES.length; s++) {
            Direction way = SIDES[s];
            int wx = x - way.dx;
            int wy = y - way.dy;
            int wz = z - way.dz;
            CrushingWheel wheel = at(world, wx, wy, wz);
            Pair pair = wheel == null ? null : pair(world, networks, wx, wy, wz, s);
            if (pair != null && pair != UNKNOWN) {
                return new GapPort(world, wheel, pair, side);
            }
        }
        return null;
    }

    /** Flat wheels must pull along the belt. Upright downward feeds keep their existing return path. */
    public static int fromBelt(World world, int x, int y, int z, Direction travel, ItemStack stack) {
        if (!(port(world, x, y + 1, z, travel.opposite()) instanceof GapPort gap)
                || gap.pair().facing() != Direction.DOWN && gap.pair().facing() != travel || recipe(stack) == null) return -1;
        return gap.insert(stack, false);
    }

    private static boolean paused(World world, Pair pair) {
        return SignalInputs.level(world, pair.x(), pair.y(), pair.z()) > 0
            || SignalInputs.level(world, pair.ox(), pair.oy(), pair.oz()) > 0;
    }

    private record GapPort(World world, CrushingWheel wheel, Pair pair, @Nullable Direction side) implements ItemPort {
        private boolean live() {
            if (!world.isInThread() || at(world, pair.x(), pair.y(), pair.z()) != wheel) return false;
            var current = Crushers.pair(world, KineticNetworks.of(world), pair.x(), pair.y(), pair.z(), pair.side());
            return current != null && current != UNKNOWN && current.facing() == pair.facing();
        }

        @Override
        public boolean canInsert() {
            return side == null || side != pair.facing();
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            // Automation can retain an unknown input. Loose objects in the gap still follow the physical crush path.
            if (ItemStack.isEmpty(stack) || stack.getItem() == null || !canInsert() || !live() || paused(world, pair)
                    || recipe(stack) == null) {
                return 0;
            }
            Gap gap = wheel.gaps[pair.side()];
            if (gap != null && gap.isBusy()) {
                return 0;
            }
            int count = Math.min(stack.getQuantity(), stack.getItem().getMaxStack());
            if (!simulate && count > 0) {
                if (gap == null) {
                    gap = wheel.gaps[pair.side()] = new Gap();
                }
                take(gap, stack.withQuantity(count));
                BlockEntities.markChanged(world, pair.x(), pair.y(), pair.z());
            }
            return count;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (!canExtract() || !live()) return null;
            Gap gap = wheel.gaps[pair.side()];
            if (gap == null || !gap.crushed || gap.left > 0) return null;
            var stock = new ContainerPort(List.of(), List.of(gap.output));
            ItemStack taken = stock.extract(max, filter, simulate);
            if (!simulate && taken != null) BlockEntities.markChanged(world, pair.x(), pair.y(), pair.z());
            return taken;
        }

        @Override
        public boolean canExtract() {
            return side != null && side == pair.facing();
        }
    }

    // --- the probe --------------------------------------------------------------------------------

    /** What the probe says of a crushing wheel: of each gap it's one side of. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        if (at(world, x, y, z) == null) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        for (Direction way : Direction.ALL) {
            int s = side(way);
            int fx = s >= 0 ? x : x + 2 * way.dx;
            int fy = s >= 0 ? y : y + 2 * way.dy;
            int fz = s >= 0 ? z : z + 2 * way.dz;
            CrushingWheel first = at(world, fx, fy, fz);
            Pair pair = first == null ? null : pair(world, networks, fx, fy, fz, side(s >= 0 ? way : way.opposite()));
            if (pair == null || pair == UNKNOWN) {
                continue;
            }
            Gap gap = first.gaps[pair.side()];
            if (paused(world, pair)) {
                lines.add("Crushing paused by signal · stored loads stay in the gap");
            } else if (pair.facing() == null) {
                boolean turning = networks.speed(pair.x(), pair.y(), pair.z()) != 0 && networks.speed(pair.ox(), pair.oy(), pair.oz()) != 0;
                lines.add(turning ? "Crushing: the wheels turn the same way; they have to turn toward each other" : "Crushing: the wheels have to turn");
            } else if (gap != null && !gap.input.isEmpty()) {
                lines.add("Crushing: " + Format.items(gap.input.getItemStack((short) 0)));
            } else if (gap != null && !gap.output.isEmpty()) {
                for (ItemStack made : Containers.stacks(gap.output)) {
                    lines.add("Crushed, to come out: " + Format.items(made));
                }
            } else {
                lines.add("Crushing: nothing; it draws things " + word(pair.facing()) + " between the wheels");
            }
        }
    }

    /** Which of {@link #SIDES} a way is, or -1. */
    private static int side(Direction way) {
        for (int s = 0; s < SIDES.length; s++) {
            if (SIDES[s] == way) {
                return s;
            }
        }
        return -1;
    }

    private static String word(Direction way) {
        return switch (way) {
            case DOWN -> "down";
            case UP -> "up";
            default -> way.name().toLowerCase(java.util.Locale.ROOT);
        };
    }
}
