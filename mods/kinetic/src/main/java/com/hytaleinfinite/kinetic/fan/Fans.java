package com.hytaleinfinite.kinetic.fan;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.OpenItems;
import com.hytaleinfinite.api.item.Treated;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Fans, each tick: blow along, or draw in, players, creatures and dropped items in their streams of
 * air; and treat what's in them, by what the air has been blown through ({@link Airing}): dropped
 * items, and things lying out on belts and depots in the stream, or under it where it blows level.
 *
 * <p>Air pushes harder the faster a fan turns, and the nearer the fan: at the far end of its stream
 * it pushes things toward {@link #PUSH} blocks a second for each RPM, twice that halfway there, and
 * so on. A player who crouches is pushed an eighth as hard, and one flying isn't. A dropped item
 * lying in a level stream slides along the ground, rubbing on it, a sixth as fast. A thing is
 * treated for {@link Airing#TICKS} ticks for each {@link Airing#PER} of it, and then becomes what
 * that makes of it.
 */
public final class Fans {
    /** Ticks between workings-out of each fan's stream: a second and a half. */
    static final int REBUILD_TICKS = 45;
    /** Ticks between looks for who and what is in each stream. */
    static final int SEARCH_TICKS = 7;
    /** Ticks between the doings of fire and water on those who stand in a stream. */
    static final int AFFECT_TICKS = 10;
    /** Ticks between puffs from each thing being treated. */
    static final int PUFF_TICKS = 12;
    /** Ticks between forgettings of the dropped items gone. */
    static final int FORGET_TICKS = 600;
    /** How fast air pushes what's at the far end of a stream, in blocks a second for each RPM. */
    static final double PUSH = 20.0 / 512;
    /** The same, for a player who crouches. */
    static final double CROUCHED_PUSH = 20.0 / 4096;
    /** The fastest air pushes players and creatures, in blocks a second... */
    static final double MOST_PUSH = 15;
    /** ...and dropped items. */
    static final double MOST_ITEM_PUSH = 30;
    /** How much of the way to the speed air pushes it at a dropped item's speed goes each tick. */
    static final double TOWARD = 1 - Math.pow(7 / 8.0, 20 / 30.0);
    /** The most of the way to that speed that counts, in blocks a second. */
    static final double MOST_SHORT = 100;
    /** How much of a dropped item's speed is kept each tick as it slides along the ground, rubbing on it. */
    static final double GROUND_KEEPS = Math.pow(0.6 * 0.98, 20 / 30.0);
    /** How high a bump a dropped item sliding along the ground goes over, in blocks. */
    private static final double BUMP = 0.05;
    private static final int TICKS_PER_SECOND = 30;
    /** The nearest the middle of a fan that what's pushed counts as being, in blocks. */
    static final double NEAREST = 0.5;
    /** How far round a stream players and creatures are looked for, as they're tall and wide. */
    private static final double TALL = 2;
    private static final double WIDE = 0.75;
    /** How far round a stream dropped items are looked for. */
    private static final double SMALL = 0.25;
    /** The particles of air in a stream, as {@code Kinetic_Fan_Air_East_Fast}: one for each way it can go, at each pace. */
    static final String WISP = "Kinetic_Fan_Air_";
    /** Average wisps per tick for each block a stream reaches. */
    static final double WISPS_PER_BLOCK = 0.07;
    /**
     * How fast air carries a wisp, in blocks a second, for each block of the stream left past it and
     * one more: fast out of the fan, slowing to a crawl where it gives out.
     */
    static final double WISP_SPEED = 1.25;
    /** How far past where its air ends or changes a wisp may go, in blocks. */
    static final double WISP_OVER = 0.5;
    /** How far from the middle of a stream wisps are shown, across it. */
    private static final double WISP_SPREAD = 0.4;
    /** How far apart the places are that are looked at to see how far a wisp can go. */
    private static final double ROOM_STEP = 0.25;

    /** The paces wisps go at, as their particles have them: how fast, and how far at most. */
    enum Pace {
        FAST("_Fast", 6.0, 3.0),
        MID("_Mid", 3.5, 1.95),
        SLOW("_Slow", 1.5, 0.9);

        final String suffix;
        final double speed;
        final double travel;

        Pace(String suffix, double speed, double travel) {
            this.suffix = suffix;
            this.speed = speed;
            this.travel = travel;
        }

        /** The fastest pace about as fast as the air, that doesn't take a wisp past where its air ends or changes. */
        static Pace of(double air, double room) {
            for (Pace pace : values()) {
                if (air >= pace.speed * 0.8 && pace.travel <= room + WISP_OVER) {
                    return pace;
                }
            }
            return SLOW;
        }
    }

    /** How far each dropped item in a stream has got with being treated. */
    private static final Map<Ref<EntityStore>, Treated> TREATED = new ConcurrentHashMap<>();
    /** How fast each dropped item in a stream was blown along, the last time. */
    private static final Map<Ref<EntityStore>, Drift> DRIFTING = new ConcurrentHashMap<>();
    private static final Map<Ref<EntityStore>, Long> LIFTED = new ConcurrentHashMap<>();
    private static ComponentType<ChunkStore, Fan> type;

    /** The landing event can precede the world's fan pass by one server tick. */
    public static boolean caught(World world, Ref<EntityStore> ref) {
        Long tick = LIFTED.get(ref);
        return tick != null && world.getTick() - tick <= 1;
    }

    private final BlockTracker fans;

    public Fans(@Nonnull ComponentType<ChunkStore, Fan> componentType, @Nonnull BlockTracker fans) {
        type = componentType;
        this.fans = fans;
    }

    /** The fan at a block, or null if there's none. */
    @Nullable
    public static Fan at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** Which way the fan at a block faces, or null if it isn't a kinetic block. */
    @Nullable
    static Direction front(@Nonnull World world, int x, int y, int z) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        return block == null ? null : block.front(Blocks.rotation(world, x, y, z));
    }

    /** The stream of the fan at a block, as it was last worked out; null if it's still or there's no fan. */
    @Nullable
    static AirStream stream(@Nonnull World world, int x, int y, int z) {
        Fan fan = at(world, x, y, z);
        return fan == null ? null : fan.stream;
    }

    public void tick(@Nonnull World world) {
        long[] positions = fans.positions(world);
        long tick = world.getTick();
        if (tick % FORGET_TICKS == 0) {
            TREATED.keySet().removeIf(ref -> !ref.isValid());
            DRIFTING.keySet().removeIf(ref -> !ref.isValid());
            LIFTED.entrySet().removeIf(e -> !e.getKey().isValid()
                || e.getKey().getStore() == world.getEntityStore().getStore() && tick - e.getValue() > 1);
        }
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        Store<EntityStore> store = world.getEntityStore().getStore();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Fan fan = at(world, x, y, z);
            if (fan == null) {
                continue;
            }
            float speed = networks.speed(x, y, z);
            Direction front = front(world, x, y, z);
            if (speed == 0 || front == null || FanNozzles.inFront(world, x, y, z, front)) {
                fan.still();
                continue;
            }
            AirStream stream = fan.stream;
            if (stream == null || stream.speed != speed || stream.front != front || --fan.rebuild <= 0) {
                stream = AirStream.of(world, x, y, z, front, speed);
                fan.stream = stream;
                fan.rebuild = REBUILD_TICKS;
                fan.open = open(world, stream);
                fan.search = 0;
            }
            if (--fan.search <= 0) {
                fan.forget(tick);
                fan.caught = search(world, store, stream.min(), stream.max());
                fan.search = SEARCH_TICKS;
            }
            // Each fan in its own turn, so that they don't all puff at once.
            long turn = tick + (pos ^ (pos >>> 32));
            blow(world, store, stream, fan, turn);
            treat(world, store, fan.open, Math.floorMod(turn, PUFF_TICKS) == 0);
            wisps(store, stream, fan);
        }
    }

    /** The blocks in a stream with things lying out on them, and under it where it blows level. */
    private static List<Fan.Open> open(World world, AirStream stream) {
        List<Fan.Open> open = new ArrayList<>();
        Direction front = stream.front;
        for (int i = 0; i < stream.blocks(); i++) {
            int bx = stream.x + front.dx * (i + 1);
            int by = stream.y + front.dy * (i + 1);
            int bz = stream.z + front.dz * (i + 1);
            for (int below = 0; below <= (front.dy == 0 ? 1 : 0); below++) {
                if (ItemLookup.open(world, bx, by - below, bz) != null) {
                    // What's there does what it does, before what the air brings.
                    Airing own = Airing.at(world, bx, by - below, bz);
                    open.add(new Fan.Open(bx, by - below, bz, own != null ? own : stream.block(i)));
                }
            }
        }
        return open;
    }

    /** Who and what is in a stream, or near it: players, creatures and dropped items. */
    static List<Ref<EntityStore>> search(World world, Store<EntityStore> store, Vector3d min, Vector3d max) {
        Set<Ref<EntityStore>> found = new LinkedHashSet<>(
            DroppedItems.within(world, new Vector3d(min).sub(SMALL, SMALL, SMALL), new Vector3d(max).add(SMALL, SMALL, SMALL)));
        EntityModule entities = EntityModule.get();
        if (entities != null) {
            Vector3d low = new Vector3d(min).sub(WIDE, TALL, WIDE);
            Vector3d high = new Vector3d(max).add(WIDE, 0, WIDE);
            List<Ref<EntityStore>> near = new ArrayList<>();
            store.getResource(entities.getPlayerSpatialResourceType()).getSpatialStructure().collectBox(low, high, near);
            store.getResource(entities.getEntitySpatialResourceType()).getSpatialStructure().collectBox(low, high, near);
            for (Ref<EntityStore> ref : near) {
                if (ref.isValid() && (store.getComponent(ref, Player.getComponentType()) != null
                    || store.getComponent(ref, NPCComponent.getComponentType()) != null)) {
                    found.add(ref);
                }
            }
        }
        return List.copyOf(found);
    }

    /** Pushes along, or draws in, who and what is in a stream, and treats them as the air there does. */
    private static void blow(World world, Store<EntityStore> store, AirStream stream, Fan fan, long turn) {
        Vector3d min = stream.min();
        Vector3d max = stream.max();
        Vector3d middle = stream.middle();
        Direction flow = stream.flow();
        float rpm = Math.abs(stream.speed);
        for (Ref<EntityStore> ref : fan.caught) {
            TransformComponent transform = ref.isValid() ? store.getComponent(ref, TransformComponent.getComponentType()) : null;
            if (transform == null) {
                continue;
            }
            Vector3d at = new Vector3d(transform.getPosition());
            if (!isIn(store, ref, at, min, max)) {
                continue;
            }
            // Further out, the air is spread wider, and pushes less hard.
            double out = Math.max(NEAREST, at.distance(middle)) / stream.reach;
            // What the air does where they are along it: only that counts, so feet below a level stream count too.
            Airing airing = stream.at(at);
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            if (item != null) {
                double fast = Math.min(MOST_ITEM_PUSH, rpm * PUSH / out);
                drift(world, store, ref, transform, flow.dx * fast, flow.dy * fast, flow.dz * fast, turn);
                treat(world, store, ref, item, at, airing, Math.floorMod(turn, PUFF_TICKS) == 0);
                continue;
            }
            MovementStates states = Pushing.states(store, ref);
            if (states != null && (states.flying || states.passenger || states.mounting)) {
                continue;
            }
            // Only travel after leaving the stream counts towards a damaging landing.
            LIFTED.put(ref, world.getTick());
            var body = store.getComponent(ref, Player.getComponentType());
            if (body != null) body.setCurrentFallDistance(0);
            boolean crouching = states != null && states.crouching;
            double fast = Math.min(MOST_PUSH, rpm * (crouching ? CROUCHED_PUSH : PUSH) / out);
            Pushing.push(world, ref, new Vector3d(flow.dx * fast, flow.dy * fast, flow.dz * fast), !Pushing.isMoving(store, ref));
            if (airing != null && !isCreative(store, ref) && fan.due(ref, airing, world.getTick())) {
                airing.affect(store, ref);
            }
        }
    }

    /** Whether any of a player, creature or dropped item is in a box. */
    private static boolean isIn(Store<EntityStore> store, Ref<EntityStore> ref, Vector3d at, Vector3d min, Vector3d max) {
        BoundingBox bounds = store.getComponent(ref, BoundingBox.getComponentType());
        Box box = bounds == null ? null : bounds.getBoundingBox();
        double x0 = at.x + (box == null ? 0 : box.min.x);
        double y0 = at.y + (box == null ? 0 : box.min.y);
        double z0 = at.z + (box == null ? 0 : box.min.z);
        double x1 = at.x + (box == null ? 0 : box.max.x);
        double y1 = at.y + (box == null ? 0 : box.max.y);
        double z1 = at.z + (box == null ? 0 : box.max.z);
        return x1 >= min.x && x0 <= max.x && y1 >= min.y && y0 <= max.y && z1 >= min.z && z0 <= max.z;
    }

    private static boolean isCreative(Store<EntityStore> store, Ref<EntityStore> ref) {
        Player player = store.getComponent(ref, Player.getComponentType());
        return player != null && player.getGameMode() == GameMode.Creative;
    }

    /** How fast a dropped item was blown along, the last time, and whether it was lying on the ground. */
    private static final class Drift {
        final Vector3d speed = new Vector3d();
        long turn = Long.MIN_VALUE;
        boolean slid;
    }

    /**
     * Speeds a dropped item toward going {@code fast} the way the air flows, and toward still across
     * it. The game stops a dropped item dead while it lies on the ground, whatever its speed, so one
     * lying in a level stream is slid along the ground here instead, slowed as it rubs on it.
     */
    static void drift(World world, Store<EntityStore> store, Ref<EntityStore> ref, TransformComponent transform,
                      double targetX, double targetY, double targetZ, long turn) {
        Velocity velocity = store.getComponent(ref, Velocity.getComponentType());
        if (velocity == null) {
            return;
        }
        Drift drift = DRIFTING.computeIfAbsent(ref, r -> new Drift());
        boolean lastTick = drift.turn == turn - 1;
        drift.turn = turn;
        Vector3d now = velocity.getVelocity();
        boolean lying = targetY == 0 && now.x == 0 && now.y == 0 && now.z == 0;
        if (!lying) {
            // Off the ground: it keeps the speed it slid at, if it's just slid off an edge.
            double x = lastTick && drift.slid ? drift.speed.x : now.x;
            double z = lastTick && drift.slid ? drift.speed.z : now.z;
            drift.speed.set(x + toward(targetX - x), now.y + toward(targetY - now.y), z + toward(targetZ - z));
            drift.slid = false;
            velocity.set(drift.speed);
            return;
        }
        Vector3d was = lastTick ? drift.speed : new Vector3d();
        drift.speed.set(
            (was.x + toward(targetX - was.x)) * GROUND_KEEPS, 0, (was.z + toward(targetZ - was.z)) * GROUND_KEEPS);
        drift.slid = true;
        BoundingBox bounds = store.getComponent(ref, BoundingBox.getComponentType());
        Box box = bounds == null ? new Box(-0.125, 0, -0.125, 0.125, 0.25, 0.125) : bounds.getBoundingBox();
        Vector3d at = new Vector3d(transform.getPosition());
        if (drift.speed.x != 0) {
            at.x += drift.speed.x / TICKS_PER_SECOND;
            if (isBlocked(world, box, at)) {
                at.x = transform.getPosition().x;
                drift.speed.x = 0;
            }
        }
        if (drift.speed.z != 0) {
            at.z += drift.speed.z / TICKS_PER_SECOND;
            if (isBlocked(world, box, at)) {
                at.z = transform.getPosition().z;
                drift.speed.z = 0;
            }
        }
        if (!at.equals(transform.getPosition())) {
            transform.setPosition(at);
        }
    }

    /** Whether a dropped item, of this size, would be in a block here: over a low bump, it isn't. */
    private static boolean isBlocked(World world, Box size, Vector3d at) {
        double x0 = at.x + size.min.x;
        double y0 = at.y + size.min.y + BUMP;
        double z0 = at.z + size.min.z;
        double x1 = at.x + size.max.x;
        double y1 = Math.max(y0, at.y + size.max.y);
        double z1 = at.z + size.max.z;
        for (int bx = (int) Math.floor(x0); bx <= (int) Math.floor(x1); bx++) {
            for (int by = (int) Math.floor(y0); by <= (int) Math.floor(y1); by++) {
                for (int bz = (int) Math.floor(z0); bz <= (int) Math.floor(z1); bz++) {
                    for (Box block : Blocks.boxes(world, bx, by, bz)) {
                        if (x1 > bx + block.min.x && x0 < bx + block.max.x && y1 > by + block.min.y && y0 < by + block.max.y
                            && z1 > bz + block.min.z && z0 < bz + block.max.z) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private static double toward(double shortOf) {
        return Math.clamp(shortOf, -MOST_SHORT, MOST_SHORT) * TOWARD;
    }

    /** A tick of what the air does to a dropped item. */
    private static void treat(World world, Store<EntityStore> store, Ref<EntityStore> ref, ItemComponent item, Vector3d at,
                              @Nullable Airing airing, boolean puff) {
        ItemStack stack = item.getItemStack();
        if (ItemStack.isEmpty(stack)) {
            return;
        }
        Treated treated = TREATED.computeIfAbsent(ref, r -> new Treated());
        List<ItemStack> made = treated.tick(stack, Airing.ready(airing, stack));
        if (made == null) {
            if (puff && airing != null && treated.isUnderway()) {
                puff(store, airing, at);
            }
            return;
        }
        if (made.isEmpty()) {
            TREATED.remove(ref);
            store.removeEntity(ref, RemoveReason.REMOVE);
            return;
        }
        item.setItemStack(made.getFirst());
        Velocity velocity = store.getComponent(ref, Velocity.getComponentType());
        Vector3d moving = velocity == null ? new Vector3d() : new Vector3d(velocity.getVelocity());
        for (ItemStack more : made.subList(1, made.size())) {
            DroppedItems.fling(world, at, moving, more);
        }
    }

    /** A tick of what the air does to things lying out in a stream. */
    private static void treat(World world, Store<EntityStore> store, List<Fan.Open> open, boolean puff) {
        for (Fan.Open block : open) {
            OpenItems items = ItemLookup.open(world, block.x(), block.y(), block.z());
            if (items == null) {
                continue;
            }
            for (OpenItems.Lying lying : items.lying()) {
                ItemStack stack = lying.stack();
                Airing airing = Airing.ready(block.airing(), stack);
                List<ItemStack> made = lying.treated().tick(stack, airing);
                if (made != null) {
                    lying.become(made);
                } else if (puff && airing != null && lying.treated().isUnderway()) {
                    puff(store, airing, lying.where());
                }
            }
        }
    }

    /** A puff over something being treated: a little way over it, and perhaps to one side. */
    private static void puff(Store<EntityStore> store, Airing airing, Vector3d at) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double side = airing.puffSpread;
        Vector3d over = new Vector3d(at.x + (random.nextDouble() - 0.5) * side, at.y + airing.puffHeight,
            at.z + (random.nextDouble() - 0.5) * side);
        ParticleUtil.spawnParticleEffect(airing.puff, over, store);
    }

    /**
     * Shows a stream's air, a wisp here and there along it, going the way it goes: past water, fire
     * or lava, looking like what it's taken up there. Air is fast out of a fan and slows to a crawl
     * where it gives out, so each wisp goes at the pace of the air where it is, and wisps are as
     * thick at each place as the air is slow there.
     */
    private static void wisps(Store<EntityStore> store, AirStream stream, Fan fan) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        fan.wispBudget += stream.reach * WISPS_PER_BLOCK;
        int count = (int) fan.wispBudget;
        fan.wispBudget -= count;
        Direction flow = stream.flow();
        String way = flow.name().charAt(0) + flow.name().substring(1).toLowerCase(Locale.ROOT);
        Direction front = stream.front;
        double ends = stream.reach + 1;
        for (int i = 0; i < count; i++) {
            // A golden-ratio sequence keeps short stretches before a change in
            // treatment visible. The slower downstream air still gets more wisps.
            fan.wispPhase = (fan.wispPhase + 0.6180339887498949) % 1;
            double out = Math.max(0.05, ends - Math.pow(ends, 1 - fan.wispPhase));
            double a = (random.nextDouble() * 2 - 1) * WISP_SPREAD;
            double b = (random.nextDouble() * 2 - 1) * WISP_SPREAD;
            Vector3d at = stream.middle().add(front.dx * (0.5 + out), front.dy * (0.5 + out), front.dz * (0.5 + out));
            at.add(front.dx == 0 ? a : 0, front.dy == 0 ? (front.dx == 0 ? b : a) : 0, front.dz == 0 ? b : 0);
            Airing airing = stream.at(at);
            Pace pace = Pace.of(WISP_SPEED * (ends - out), room(stream, at, flow, airing));
            ParticleUtil.spawnParticleEffect((airing == null ? WISP : airing.wisp) + way + pace.suffix, at, store);
        }
    }

    /** How far a wisp can go the way the air does, before it's out of the stream or the air there changes. */
    static double room(AirStream stream, Vector3d at, Direction flow, @Nullable Airing airing) {
        Vector3d ahead = new Vector3d(at);
        double gone = 0;
        while (gone < Pace.FAST.travel) {
            ahead.add(flow.dx * ROOM_STEP, flow.dy * ROOM_STEP, flow.dz * ROOM_STEP);
            double out = stream.out(ahead);
            if (out < 0 || out > stream.reach || stream.at(ahead) != airing) {
                break;
            }
            gone += ROOM_STEP;
        }
        return gone;
    }

    /** What the probe says of a fan. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Fan fan = at(world, x, y, z);
        if (fan == null) {
            return;
        }
        AirStream stream = fan.stream;
        if (stream == null) {
            Direction front = front(world, x, y, z);
            if (front != null && FanNozzles.inFront(world, x, y, z, front)) {
                FanNozzles.inspect(world, x + front.dx, y + front.dy, z + front.dz, lines);
                return;
            }
            lines.add("Fan: still");
            return;
        }
        String reach = Format.number((float) stream.reach);
        lines.add(stream.pushing ? "Fan: blows air " + reach + " blocks out" : "Fan: draws air in from " + reach + " blocks out");
        int from = 0;
        for (int i = 1; i <= stream.blocks(); i++) {
            Airing airing = stream.block(from);
            if (i < stream.blocks() && stream.block(i) == airing) {
                continue;
            }
            if (airing != null) {
                lines.add(name(airing) + ": blocks " + (from + 1) + (i - 1 > from ? " to " + i : "") + " out");
            }
            from = i;
        }
    }

    private static String name(Airing airing) {
        return switch (airing) {
            case WASHING -> "Washing";
            case SMOKING -> "Cooking";
            case BLASTING -> "Smelting";
            case HAUNTING -> "Haunting";
        };
    }
}
