package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.OpenItems;
import com.hytaleinfinite.api.item.Treated;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.machine.Crushers;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Belts, each tick: carry along what's on them. What's dropped on a belt rides it, and what a chute
 * or another belt hands it; at its end it's handed to the block there, a chest, a machine, or
 * another belt, or falls off if there's none. On the way it stops under a machine that works from
 * above, as a press does, while that has something to do with it.
 *
 * <p>The things on a belt keep a block apart, and wait for those ahead of them. Where a belt runs
 * is worked out from its blocks, which know their place in it ({@link Belt}); if one goes, so do
 * the rest.
 */
public final class Belts {
    /** How far a belt goes for each turn of its shafts, in blocks. */
    public static final double BLOCKS_PER_TURN = 2.5;
    /** How far apart the things on it keep, in blocks. */
    static final double APART = 1;
    /** The block a belt leaves where it ran round a shaft. */
    static final String SHAFT = "Kinetic_Shaft";

    private static final int TICKS_PER_SECOND = 30;
    /** How often each belt looks for items dropped on it, in ticks. They take turns. */
    private static final int LOOK_EVERY = 5;
    /** How often each block of a belt looks whether those beside it are still there, in ticks. */
    private static final int CHECK_EVERY = 20;
    /** How long something waits under a machine for that to say it has something to do with it, in ticks. */
    private static final int WAIT = 3;
    /** How near the middle of a block of a belt something has to be for a player to take it from there. */
    private static final double REACH = 0.55;
    /** How far to one side of the middle something is that's been put on from that side, in blocks. */
    private static final double SIDE = 0.675;
    /** How fast something flies off the end at the least, in blocks a second: along, and up. */
    private static final double FLING = 2.5;

    /** What's at the end of a belt, for what comes to it. */
    private enum Ending {
        /** Something that takes it. */
        INTO(0.25),
        /** Something in its way. */
        BLOCKED(0.45),
        /** Nothing: off it goes. */
        OFF(0);

        /** How far from the end it stops, in blocks. */
        final double margin;

        Ending(double margin) {
            this.margin = margin;
        }
    }

    private static final ItemDisplays DISPLAYS = new ItemDisplays();
    /** The worlds where a belt was going, the last tick. */
    private static final Set<ChunkStore> RUNNING = ConcurrentHashMap.newKeySet();
    private static ComponentType<ChunkStore, Belt> type;

    private final BlockTracker belts;

    public Belts(@Nonnull ComponentType<ChunkStore, Belt> componentType, @Nonnull BlockTracker belts) {
        type = componentType;
        this.belts = belts;
    }

    /** The block of a belt that's here, or null if there's none. */
    @Nullable
    public static Belt at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** A block of a belt has changed, and has to be saved. */
    static void changed(World world, Vector3i at) {
        BlockEntities.markChanged(world, at.x, at.y, at.z);
    }

    @Nullable
    private static Belt at(World world, long pos) {
        return at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    // --- each tick ----------------------------------------------------------------------------

    public void tick(@Nonnull World world) {
        long[] positions = belts.positions(world);
        var starts = new LongArrayList();
        KineticNetworks networks = KineticNetworks.of(world);
        long tick = world.getTick();
        boolean any = false;
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Belt block = at(world, x, y, z);
            if (block == null || block.gone) {
                continue;
            }
            long turn = tick + (pos ^ (pos >>> 32));
            if (Math.floorMod(turn, CHECK_EVERY) == 0 && !belongs(world, x, y, z, block)) {
                takeApart(world, x, y, z, block);
                continue;
            }
            BeltPath path = block.path(world, x, y, z);
            if (path != null && path.carries() && !path.slopes() && Math.floorMod(turn, CHECK_EVERY) == 0) {
                BeltFinish.tunnel(world, x, y, z);
            }
            if (path == null || block.index() != 0 || !path.carries()) {
                continue;
            }
            if (at(world, path.block(path.length() - 1)) != null) { // Else its far end isn't loaded: it waits.
                double speed = speed(networks, path);
                any |= speed != 0;
                boolean changed = speed != 0 && run(world, path, block, speed);
                changed |= Math.floorMod(turn, LOOK_EVERY) == 0 && pickUp(world, path, block);
                // What's only moved on needn't be saved at once.
                if (changed || speed != 0 && !block.things.isEmpty() && Math.floorMod(turn, CHECK_EVERY) == 0) {
                    BlockEntities.markChanged(world, x, y, z);
                }
            }
            starts.add(pos);
            DISPLAYS.show(world, pos, look(path, block));
        }
        DISPLAYS.keep(world, starts.toLongArray());
        if (any) {
            RUNNING.add(world.getChunkStore());
        } else {
            RUNNING.remove(world.getChunkStore());
        }
    }

    /** Whether a belt was going in the world, the last tick. */
    static boolean running(@Nonnull World world) {
        return RUNNING.contains(world.getChunkStore());
    }

    /** How fast a belt goes toward its end, in blocks a tick: less than 0, toward its start. */
    private static double speed(KineticNetworks networks, BeltPath path) {
        return networks.speed(path.x(), path.y(), path.z()) * BLOCKS_PER_TURN / 60 / TICKS_PER_SECOND;
    }

    /** Moves what's on a belt along. Returns whether anything came of it that has to be saved. */
    private static boolean run(World world, BeltPath path, Belt belt, double speed) {
        belt.way = speed < 0 ? -1 : 1;
        List<BeltThing> order = new ArrayList<>(belt.things);
        if (belt.way > 0) {
            Collections.reverse(order); // The one that's furthest on goes first.
        }
        boolean changed = false;
        Ending ending = null;
        BeltThing ahead = null;
        for (BeltThing thing : order) {
            if (world.getTick() < thing.grippedUntil) {
                ahead = thing;
                continue;
            }
            if (thing.waits > 0) {
                wait(thing);
                ahead = thing;
                continue;
            }
            double most = Math.abs(speed) * path.pace(thing.at);
            if (ahead != null) {
                most = Math.min(most, (ahead.at - thing.at) * belt.way - APART);
            }
            double left = belt.way > 0 ? path.length() - thing.at : thing.at;
            boolean there = false;
            if (left < most + 1) {
                ending = ending != null ? ending : ending(world, path, belt.way);
                left = Math.max(0, left - ending.margin);
                there = left <= most;
                most = Math.min(most, left);
            }
            if (most > 0) {
                changed |= move(world, path, belt.way, thing, most);
            }
            if (ItemStack.isEmpty(thing.items)) {
                belt.things.remove(thing);
                continue;
            }
            // A gate on the last block may have stopped this load short of the transfer point.
            double remaining = belt.way > 0 ? path.length() - thing.at : thing.at;
            if (there && remaining <= ending.margin + 1e-8 && thing.waits == 0
                && leave(world, path, belt.way, speed, ending, thing)) {
                changed = true;
                if (ItemStack.isEmpty(thing.items)) {
                    belt.things.remove(thing);
                    continue;
                }
            }
            ahead = thing;
        }
        return changed;
    }

    /** A tick goes by for something that waits under a machine. */
    private static void wait(BeltThing thing) {
        thing.aside *= 0.75;
        if (--thing.waits == 0) {
            thing.done = thing.block(); // The machine has nothing to do with it: on it goes.
        }
    }

    /** Moves something on, but not past a machine that works on it. Returns whether it's come to one. */
    private static boolean move(World world, BeltPath path, int way, BeltThing thing, double far) {
        double to = thing.at + far * way;
        // The block whose middle it comes to next.
        int block = (int) (way > 0 ? Math.ceil(thing.at - 0.5) : Math.floor(thing.at - 0.5));
        double middle = block + 0.5;
        thing.aside -= thing.aside * Math.min(1, far * 2);
        if ((to - middle) * way >= 0 && block >= 0 && block < path.length() && block != thing.done) {
            long pos = path.block(block);
            BeltGate gate = BeltGate.at(world, BlockPos.x(pos), BlockPos.y(pos) + 1, BlockPos.z(pos));
            if (gate != null && (!path.slopes() || gate.funnel())) {
                boolean arrived = thing.at != middle;
                ItemStack before = thing.items;
                thing.at = middle;
                if (!BeltRouting.stop(world, pos, path, way, gate, thing)) {
                    thing.done = block;
                    thing.at = to;
                    return true;
                }
                return arrived || before != thing.items;
            }
            if (!path.slopes()) {
                int taken = Crushers.fromBelt(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), out(path, way), thing.items);
                if (taken >= 0) {
                    boolean arrived = thing.at != middle;
                    thing.at = middle;
                    int rest = thing.items.getQuantity() - taken;
                    if (taken > 0) thing.items = rest > 0 ? thing.items.withQuantity(rest) : ItemStack.EMPTY;
                    return arrived || taken > 0;
                }
            }
            if (!path.slopes() && isUnderMachine(world, pos, thing.items)) {
                thing.at = middle;
                thing.waits = WAIT;
                return true;
            }
        }
        thing.at = to;
        if (thing.block() != thing.done) {
            thing.done = -1;
        }
        return false;
    }

    /** A spout can work directly above the line or across one clear block. */
    private static boolean isUnderMachine(World world, long pos, @Nullable ItemStack passing) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        var spout = Spout.at(world, x, y + 1, z);
        if (spout == null && Blocks.isClear(Blocks.type(world, x, y + 1, z))) spout = Spout.at(world, x, y + 2, z);
        if (spout != null) return passing == null || spout.accepts(passing);
        for (Direction d : Direction.ALL) {
            int mx = x + 2 * d.dx, my = y + 2 * d.dy, mz = z + 2 * d.dz;
            KineticBlock machine = KineticBlock.of(Blocks.type(world, mx, my, mz));
            if (machine == null || !machine.overhead()) continue;
            if (machine.directionalWork() ? machine.front(Blocks.rotation(world, mx, my, mz)) != d : d != Direction.UP) continue;
            if (Blocks.isClear(Blocks.type(world, x + d.dx, y + d.dy, z + d.dz))
                    && KineticNetworks.of(world).speed(mx, my, mz) != 0) return true;
        }
        return false;
    }

    /** What's at the end of a belt that it goes toward. */
    private static Ending ending(World world, BeltPath path, int way) {
        Vector3i next = beyond(path, way);
        ItemPort port = ItemLookup.find(world, next.x, next.y, next.z, out(path, way).opposite());
        if (port != null && port.canInsert()) {
            return Ending.INTO;
        }
        return Blocks.isClear(Blocks.type(world, next.x, next.y, next.z)) ? Ending.OFF : Ending.BLOCKED;
    }

    /** Which way something leaves a belt. */
    private static Direction out(BeltPath path, int way) {
        return way > 0 ? path.ahead() : path.ahead().opposite();
    }

    /** The block beyond the end of a belt. */
    private static Vector3i beyond(BeltPath path, int way) {
        long last = path.block(way > 0 ? path.length() - 1 : 0);
        Direction out = out(path, way);
        return new Vector3i(BlockPos.x(last) + out.dx, BlockPos.y(last), BlockPos.z(last) + out.dz);
    }

    /** Something's come to the end of a belt. Returns whether any of it goes off; what stays is left in it. */
    private static boolean leave(World world, BeltPath path, int way, double speed, Ending ending, BeltThing thing) {
        Direction out = out(path, way);
        switch (ending) {
            case INTO -> {
                Vector3i next = beyond(path, way);
                ItemPort port = ItemLookup.find(world, next.x, next.y, next.z, out.opposite());
                int taken = port == null ? 0 : port.insert(thing.items, false);
                int rest = thing.items.getQuantity() - taken;
                if (taken > 0) {
                    thing.items = rest > 0 ? thing.items.withQuantity(rest) : ItemStack.EMPTY;
                }
                return taken > 0;
            }
            case OFF -> {
                double fast = Math.max(FLING, Math.abs(speed) * TICKS_PER_SECOND);
                Vector3d from = path.place(way > 0 ? path.length() + 0.2 : -0.2, thing.aside);
                DroppedItems.fling(world, from, new Vector3d(out.dx * fast, FLING, out.dz * fast), thing.items);
                thing.items = ItemStack.EMPTY;
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /** Takes on what's been dropped on a belt. Returns whether there was any. */
    private static boolean pickUp(World world, BeltPath path, Belt belt) {
        boolean any = false;
        for (int i = 0; i < path.length(); i++) {
            Ride ride = new Ride(world, path, belt, i);
            if (!ride.hasRoom(Direction.UP)) {
                continue;
            }
            long pos = path.block(i);
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            double top = path.slopes() ? 1.7 : 1.2;
            any |= DroppedItems.collect(world, new Vector3d(x, y + 0.5, z), new Vector3d(x + 1, y + top, z + 1), new Top(ride)) > 0;
        }
        return any;
    }

    /** What's seen on a belt: each thing in places of its own, so that it's the same one as it moves. */
    private static ItemDisplays.Shown[] look(BeltPath path, Belt belt) {
        BitSet taken = new BitSet();
        for (BeltThing thing : belt.things) {
            if (thing.slot >= 0) {
                taken.set(thing.slot);
            }
        }
        for (BeltThing thing : belt.things) {
            if (thing.slot < 0) {
                thing.slot = taken.nextClearBit(0);
                taken.set(thing.slot);
            }
        }
        ItemDisplays.Shown[] look = new ItemDisplays.Shown[taken.length() * ItemDisplays.PILE];
        for (BeltThing thing : belt.things) {
            Vector3d at = path.place(thing.at, thing.aside);
            List<ItemDisplays.Shown> pile = ItemDisplays.pile(thing.items, thing.waits > 0 ? 1 : thing.items.getQuantity(), at, path.yaw(), 1);
            float pitch = path.pitch(thing.at);
            for (int i = 0; i < pile.size(); i++) {
                ItemDisplays.Shown shown = pile.get(i);
                look[thing.slot * ItemDisplays.PILE + i] = new ItemDisplays.Shown(shown.item(), shown.at(), shown.yaw(), pitch, shown.scale());
            }
        }
        return look;
    }

    // --- a place on a belt ----------------------------------------------------------------------

    /**
     * A block of a belt that's loaded, and carries things.
     *
     * @param belt the belt's first block, which holds what's on it
     * @param index which of its blocks this is
     */
    record Ride(World world, BeltPath path, Belt belt, int index) {
        /** Which way the belt goes, as it's turning now; 0 if it's still. */
        int way() {
            return (int) Math.signum(speed(KineticNetworks.of(world), path));
        }

        /** Whether something could be put on here through a side of the block, for all that's there already. */
        boolean hasRoom(Direction side) {
            for (BeltThing thing : belt.things) {
                // Only what came the same way counts, until it's on its way. The rest make room for it.
                if (thing.cameAt == index && thing.cameThrough == side && Math.abs(thing.at - start(side)) < APART) {
                    return false;
                }
            }
            return true;
        }

        /** Whether what's put on through a side of the block comes from behind. */
        private boolean fromBehind(Direction side) {
            return side == out(path, belt.way).opposite();
        }

        /** Where on the belt something starts that's put on here through a side of the block. */
        private double start(Direction side) {
            if (fromBehind(side)) {
                // Where it was, as it left the belt behind this one.
                return belt.way > 0 ? index - Ending.INTO.margin : index + 1 + Ending.INTO.margin;
            }
            // Just short of the middle, for a machine over that to find it.
            return index + 0.5 - belt.way / 64.0;
        }

        /** Puts something on through a side of the block: there has to be room. */
        void put(ItemStack items, Direction side) {
            BeltThing thing = new BeltThing(items, start(side));
            Direction right = path.right();
            if (side.axis() == right.axis()) {
                thing.aside = side == right ? SIDE : -SIDE;
            }
            thing.cameAt = index;
            thing.cameThrough = side;
            belt.add(thing);
            changed();
        }

        /** What lies on its block, out in the open where air blown over it reaches it. */
        List<OpenItems.Lying> lying() {
            List<OpenItems.Lying> lying = new ArrayList<>();
            for (BeltThing thing : belt.things) {
                if (thing.block() == index) {
                    lying.add(new Out(this, thing));
                }
            }
            return lying;
        }

        boolean current() {
            long pos = path.block(index);
            return world.isInThread() && equals(Belts.ride(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        }

        /** Only the cargo over this block is available. Processing tools and arm reservations take precedence. */
        @Nullable
        ItemStack take(int max, Predicate<ItemStack> filter, boolean simulate, @Nullable Grasp grip) {
            if (max <= 0 || !current()) return null;
            long now = world.getTick();
            for (var it = belt.things.iterator(); it.hasNext();) {
                var thing = it.next();
                if (thing.waits > 0 || thing.block() != index || ItemStack.isEmpty(thing.items)) continue;
                boolean claimed = thing.grippedUntil > now;
                if (claimed && (grip == null || thing.gripper != grip.arm)) continue;
                if (!simulate && grip != null && !claimed || !filter.test(thing.items)) continue;
                int n = Math.min(max, thing.items.getQuantity());
                var taken = thing.items.withQuantity(n);
                if (!simulate) {
                    thing.grippedUntil = 0;
                    if (n == thing.items.getQuantity()) it.remove();
                    else thing.items = thing.items.withQuantity(thing.items.getQuantity() - n);
                    changed();
                }
                return taken;
            }
            return null;
        }

        /** Takes off all that's in reach here. */
        List<ItemStack> take() {
            List<ItemStack> taken = new ArrayList<>();
            belt.things.removeIf(thing -> Math.abs(thing.at - index - 0.5) < REACH && taken.add(thing.items));
            if (!taken.isEmpty()) {
                changed();
            }
            return taken;
        }

        void changed() {
            BlockEntities.markChanged(world, path.x(), path.y(), path.z());
        }
    }

    /** The block of a belt that's here, if it carries things; else null. */
    @Nullable
    static Ride ride(@Nonnull World world, int x, int y, int z) {
        Belt block = at(world, x, y, z);
        BeltPath path = block == null || block.gone ? null : block.path(world, x, y, z);
        if (path == null || !path.carries()) {
            return null;
        }
        Belt first = at(world, path.x(), path.y(), path.z());
        return first == null || first.gone || first.length() != path.length() || first.index() != 0 ? null : new Ride(world, path, first, block.index());
    }

    /** Puts things on a belt from above, whether it's going or not. */
    private record Top(Ride ride, boolean finished) implements ItemPort {
        Top(Ride ride) { this(ride, false); }

        /** A queue at the gap cannot block its products from leaving on the forward side. */
        private boolean room() {
            if (!finished) return ride.hasRoom(Direction.UP);
            for (var t : ride.belt.things) {
                double distance = (t.at - ride.index - .5) * ride.belt.way;
                if (distance > 0 && distance < APART) return false;
            }
            return true;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (ItemStack.isEmpty(stack) || !room()) {
                return 0;
            }
            if (!simulate) {
                if (finished) {
                    var t = new BeltThing(stack, ride.index + .5 + ride.belt.way / 64.0);
                    t.done = ride.index;
                    t.cameAt = ride.index;
                    t.cameThrough = Direction.UP;
                    ride.belt.add(t);
                    ride.changed();
                } else ride.put(stack, Direction.UP);
            }
            return stack.getQuantity();
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return null;
        }

        @Override
        public boolean canExtract() {
            return false;
        }
    }

    /** A crusher returns products past the centre line, including unprocessed recipe remainders. */
    @Nullable
    public static ItemPort processed(World world, int x, int y, int z) {
        var ride = ride(world, x, y, z);
        return ride == null || ride.path().slopes() ? null : new Top(ride, true);
    }

    /** Arms can reserve a passing stack while the gripper travels to it. */
    @Nullable
    public static Grasp grasp(World world, int x, int y, int z, long arm) {
        var ride = ride(world, x, y, z);
        return ride == null ? null : new Grasp(ride, arm);
    }

    public static final class Grasp implements ItemPort {
        private final Ride ride;
        private final long arm;

        private Grasp(Ride ride, long arm) {
            this.ride = ride;
            this.arm = arm;
        }

        @Override public long storageBase(long adjacentBase) {
            return BlockPos.pack(ride.path.x(), ride.path.y(), ride.path.z());
        }

        @Override public int insert(@Nonnull ItemStack items, boolean simulate) {
            if (ItemStack.isEmpty(items) || !canInsert()) return 0;
            if (!simulate) ride.put(items, Direction.UP);
            return items.getQuantity();
        }

        /** A gripper lowers its load in place. Check all nearby stacks, including side feeds. */
        @Override public boolean canInsert() {
            if (!ride.current() || ride.path.slopes() && ride.way() == 0) return false;
            double landing = ride.start(Direction.UP);
            for (var thing : ride.belt.things) if (Math.abs(thing.at - landing) < APART) return false;
            return true;
        }
        @Override public boolean canExtract() { return true; }

        private boolean here(BeltThing thing) {
            return thing.waits == 0 && thing.block() == ride.index && !ItemStack.isEmpty(thing.items)
                && (thing.grippedUntil <= ride.world.getTick() || thing.gripper == arm);
        }

        /** A claim lasts through the next belt step. Broken, unloaded and unpowered arms release automatically. */
        public boolean hold(ItemStack sample) {
            if (!ride.current()) return false;
            long now = ride.world.getTick();
            for (var thing : ride.belt.things) {
                if (!here(thing) || !thing.items.isStackableWith(sample)) continue;
                thing.gripper = arm;
                thing.grippedUntil = now + 2;
                return true;
            }
            return false;
        }

        public void renew() {
            if (!ride.current()) return;
            long now = ride.world.getTick();
            for (var thing : ride.belt.things) {
                if (thing.gripper == arm && now < thing.grippedUntil && here(thing)) {
                    thing.grippedUntil = now + 2;
                    break;
                }
            }
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return ride.take(max, filter, simulate, this);
        }
    }

    /** A falling load can settle on a stopped belt without driving a side feed. */
    @Nullable
    public static ItemPort landing(World world, int x, int y, int z) {
        Ride ride = ride(world, x, y, z);
        return ride == null ? null : new Port(ride, Direction.UP, true);
    }

    private record Port(Ride ride, Direction side, boolean falling) implements ItemPort {
        Port(Ride ride, Direction side) { this(ride, side, false); }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (ItemStack.isEmpty(stack) || !canInsert() || !ride.hasRoom(side)) {
                return 0;
            }
            if (!simulate) {
                ride.put(stack, side);
            }
            return stack.getQuantity();
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return ride.take(max, filter, simulate, null);
        }

        @Override public long storageBase(long adjacentBase) {
            return ride.path.block(0);
        }

        @Override
        public boolean canInsert() {
            if (!ride.current()) return false;
            int way = ride.way();
            return falling || way != 0 && side != Direction.DOWN && side != out(ride.path, way);
        }

        @Override
        public boolean canExtract() {
            return ride.current();
        }
    }

    /** The port of a belt's block, for {@link ItemLookup}. */
    @Nullable
    public static ItemPort port(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        Ride ride = ride(world, x, y, z);
        return ride == null ? null : new Port(ride, side == null ? Direction.UP : side);
    }

    /**
     * A thing lying out on a belt. What it becomes takes its place, and any more of that goes just
     * ahead of it, as what a machine over it makes does.
     */
    private record Out(Ride ride, BeltThing thing) implements OpenItems.Lying {
        @Override
        @Nonnull
        public ItemStack stack() {
            return thing.items;
        }

        @Override
        @Nonnull
        public Treated treated() {
            return thing.treated;
        }

        @Override
        @Nonnull
        public Vector3d where() {
            return ride.path.place(thing.at, thing.aside);
        }

        @Override
        public void become(@Nonnull List<ItemStack> things) {
            Belt belt = ride.belt;
            if (things.isEmpty()) {
                belt.things.remove(thing);
            } else {
                thing.items = things.getFirst();
                for (int i = things.size() - 1; i >= 1; i--) {
                    BeltThing more = new BeltThing(things.get(i), thing.at);
                    more.aside = thing.aside;
                    more.treated = new Treated(thing.treated);
                    belt.addAhead(thing, more);
                }
            }
            ride.changed();
        }
    }

    /** The things lying out on a belt's block, for what blows over it; null if it's not a belt that carries things. */
    @Nullable
    public static OpenItems open(@Nonnull World world, int x, int y, int z) {
        Ride ride = ride(world, x, y, z);
        return ride == null ? null : ride::lying;
    }

    /** A belt's block, for a machine over it to work on what's stopped there. */
    private record Bench(Ride ride) implements Worktop {
        @Nullable
        private BeltThing thing() {
            for (BeltThing thing : ride.belt.things) {
                if (thing.waits > 0 && thing.block() == ride.index) {
                    return thing;
                }
            }
            return null;
        }

        @Override
        @Nullable
        public ItemStack held() {
            BeltThing thing = thing();
            return thing == null ? null : thing.items;
        }

        @Override
        public boolean make(int count, @Nonnull List<ItemStack> made, boolean simulate) {
            Belt belt = ride.belt;
            BeltThing thing = thing();
            if (thing == null || thing.items.getQuantity() < count) {
                return false;
            }
            for (BeltThing other : belt.things) {
                double ahead = (other.at - thing.at) * belt.way;
                if (other != thing && ahead >= 0 && ahead < APART) {
                    return false; // What's just ahead has to move on first.
                }
            }
            if (!simulate) {
                for (ItemStack stack : made) {
                    BeltThing done = new BeltThing(stack, thing.at);
                    done.done = ride.index;
                    belt.addAhead(thing, done);
                }
                int rest = thing.items.getQuantity() - count;
                if (rest > 0) {
                    thing.items = thing.items.withQuantity(rest);
                } else {
                    belt.things.remove(thing);
                }
                ride.changed();
            }
            return true;
        }

        @Override
        public void claim(boolean starting) {
            BeltThing thing = thing();
            if (thing != null) {
                thing.waits = WAIT;
            }
        }
    }

    /** A belt's block as a worktop, for {@link ItemLookup}. */
    @Nullable
    public static Worktop worktop(@Nonnull World world, int x, int y, int z) {
        Ride ride = ride(world, x, y, z);
        return ride == null || ride.path.slopes() || !isUnderMachine(world, BlockPos.pack(x, y, z), null) ? null : new Bench(ride);
    }

    /**
     * Uses a belt at a block, holding {@code held}: puts that on it, or with nothing in hand takes
     * what's there, adding it to {@code taken}. Returns how many it put on.
     */
    public static int use(@Nonnull World world, int x, int y, int z, @Nullable ItemStack held, @Nonnull List<ItemStack> taken) {
        Ride ride = ride(world, x, y, z);
        if (ride == null) {
            return 0;
        }
        if (ItemStack.isEmpty(held)) {
            taken.addAll(ride.take());
            return 0;
        }
        return new Top(ride).insert(held, false);
    }

    // --- taking it apart ------------------------------------------------------------------------

    /** Whether the blocks beside one, of the belt it's part of, are there; as far as they're loaded. */
    static boolean belongs(World world, int x, int y, int z, Belt block) {
        int i = block.index();
        int length = block.length();
        BeltPath path = block.path(world, x, y, z);
        if (path == null || i < 0 || i >= length || (block.kind() == Belt.Kind.START) != (i == 0) || (block.kind() == Belt.Kind.END) != (i == length - 1)) {
            return false;
        }
        for (int j = i - 1; j <= i + 1; j += 2) {
            long pos = path.block(j);
            BlockType there = j < 0 || j >= length ? null : Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (there == null) {
                continue;
            }
            Belt other = at(world, pos);
            if (other == null ? Blocks.template(there, type) == null
                : other.gone || other.index() != j || !path.equals(other.path(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)))) {
                return false;
            }
        }
        return true;
    }

    /** Takes away one block of a belt, leaving the shaft that it ran round there, if it did. */
    private static void takeApart(World world, int x, int y, int z, Belt block) {
        BeltPath path = block.path();
        block.gone = true;
        scatter(world, path, block);
        if (block.kind().hasShaft()) {
            Blocks.place(world, x, y, z, SHAFT, path == null ? Direction.UP : path.shaft());
        } else {
            Blocks.place(world, x, y, z, "air", Direction.UP);
        }
    }

    /** Drops what's on a belt where it lies. */
    private static void scatter(World world, @Nullable BeltPath path, Belt first) {
        List<BeltThing> things = List.copyOf(first.things);
        first.things.clear();
        if (path == null) {
            return;
        }
        for (BeltThing thing : things) {
            Vector3d at = path.place(thing.at, thing.aside);
            DroppedItems.drop(world, at.x, at.y + 0.1, at.z, thing.items);
        }
    }

    /** A block of a belt has been broken, or built over: takes the rest of it apart. */
    private static void broken(World world, Belt block, BeltPath path) {
        block.gone = true;
        scatter(world, path, block);
        for (int i = 0; i < path.length(); i++) {
            long pos = path.block(i);
            Belt other = at(world, pos);
            if (other == null || other.gone || other.index() != i) {
                continue;
            }
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            if (path.equals(other.path(world, x, y, z))) {
                takeApart(world, x, y, z, other);
            }
        }
    }

    /** Takes a belt apart when a block of it goes. */
    public static final class Breaking extends RefSystem<ChunkStore> {
        private final ComponentType<ChunkStore, Belt> type;
        private final Query<ChunkStore> query;

        public Breaking(@Nonnull ComponentType<ChunkStore, Belt> type) {
            this.type = type;
            this.query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
        }

        @Override
        public Query<ChunkStore> getQuery() {
            return query;
        }

        @Override
        public void onEntityAdded(
            @Nonnull Ref<ChunkStore> ref,
            @Nonnull AddReason reason,
            @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {}

        @Override
        public void onEntityRemove(
            @Nonnull Ref<ChunkStore> ref,
            @Nonnull RemoveReason reason,
            @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {
            Belt block = reason == RemoveReason.REMOVE ? commandBuffer.getComponent(ref, type) : null;
            BeltPath path = block == null || block.gone ? null : block.path();
            if (path != null) {
                // Blocks go while the world's entities are being worked through: the rest waits until after.
                World world = commandBuffer.getExternalData().getWorld();
                if (StorageTransfer.moving(world, path.block(block.index()))) return;
                world.execute(() -> {
                    if (!block.gone) {
                        broken(world, block, path);
                    }
                });
            }
        }
    }

    // --- for the probe, and tests -----------------------------------------------------------------

    /** What rides a belt, of which this is a block, from its start to its end. */
    @Nonnull
    public static List<ItemStack> things(@Nonnull World world, int x, int y, int z) {
        Ride ride = ride(world, x, y, z);
        return ride == null ? List.of() : ride.belt.things.stream().map(thing -> thing.items).toList();
    }

    /** How far along it each of those is, in blocks from its start. */
    @Nonnull
    public static List<Double> places(@Nonnull World world, int x, int y, int z) {
        Ride ride = ride(world, x, y, z);
        return ride == null ? List.of() : ride.belt.things.stream().map(thing -> thing.at).toList();
    }

    /** What the probe says of a belt. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Belt block = at(world, x, y, z);
        BeltPath path = block == null ? null : block.path(world, x, y, z);
        if (path == null) {
            return;
        }
        lines.add("Belt: " + path.length() + " blocks long" + (path.carries() ? "" : ", only turns shafts"));
        Ride ride = ride(world, x, y, z);
        if (ride != null) {
            for (BeltThing thing : ride.belt.things) {
                if (thing.block() == ride.index) {
                    lines.add("Carries: " + Format.items(thing.items));
                }
            }
        }
    }
}
