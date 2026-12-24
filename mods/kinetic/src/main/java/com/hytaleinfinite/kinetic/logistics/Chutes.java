package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * A chute hands one real load to the next. Powered fans can run a column or its selected
 * bends in reverse. Each tick derives routes and pressure from this world's loaded blocks.
 */
public final class Chutes {
    /** Travel time per level of drop in ticks. */
    public static final int FALL_TICKS = 8;
    /** How long a chute with nothing to take, or nowhere to put it, waits before it looks again, in ticks. */
    static final int RETRY_TICKS = 8;

    private static final ItemDisplays WINDOWS = new ItemDisplays();
    private static ComponentType<ChunkStore, Chute> type;

    private final BlockTracker chutes;

    public Chutes(@Nonnull ComponentType<ChunkStore, Chute> componentType, @Nonnull BlockTracker chutes) {
        type = componentType;
        this.chutes = chutes;
    }

    /** The chute at a block, or null if there's none. */
    @Nullable
    public static Chute at(@Nonnull World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null
            ? null : BlockEntities.get(type, world, x, y, z);
    }

    public static void registerStock(ComponentType<ChunkStore, Chute> component) {
        var stock = new IdleStock<>(component) {
            @Override public boolean collectsDrops() { return true; }

            @Override public boolean clear(World world, long pos) {
                // A sloping chute can feed this position across a gap from either of two heights.
                for (var side : Direction.ALL) {
                    if (side.dy != 0) continue;
                    int x = BlockPos.x(pos) + side.dx, z = BlockPos.z(pos) + side.dz;
                    for (int h = 1; h <= 2; h++) {
                        int y = BlockPos.y(pos) + h;
                        if (Blocks.sectionRef(world, x, y, z) == null || at(world, x, y, z) != null) return false;
                    }
                }
                return true;
            }

            @Override protected boolean idle(World world, long pos, Chute chute) {
                return chute.isEmpty() && chute.air == 0 && !chute.sideOutput && !chute.blocked
                    && !chute.powered && chute.settle == 0 && !chute.falling && chute.outlet() == Direction.DOWN;
            }
        };
        stock.register("Kinetic_Chute");
        stock.register("Kinetic_Smart_Chute");
    }

    public static void setup() {
        SignalReadings.register("Kinetic_Chute", Chutes::reading);
        SignalReadings.register("Kinetic_Smart_Chute", Chutes::reading);
        WrenchInteraction.register((world, buffer, player, pos) -> {
            Chute here = at(world, pos.x, pos.y, pos.z);
            if (here == null) {
                return false;
            }
            var hit = BlockHit.of(world, buffer, player, pos);
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (hit == null || ref == null) {
                return false;
            }
            var movement = buffer.getComponent(player, MovementStatesComponent.getComponentType());
            if (here.outlet() == Direction.DOWN && movement != null && movement.getMovementStates() != null
                    && movement.getMovementStates().crouching) {
                var next = here.cover() == Chute.Cover.OPEN ? Chute.Cover.WINDOW : Chute.Cover.OPEN;
                return cover(world, pos.x, pos.y, pos.z, next);
            }
            Adjustment result = wrench(world, pos.x, pos.y, pos.z, hit.face());
            ref.sendMessage(Message.translation("kinetic.chute." + result.name().toLowerCase(Locale.ROOT)));
            return true;
        });
    }

    /** A bend keeps the stored cover for when it straightens again. */
    public static boolean cover(World world, int x, int y, int z, Chute.Cover next) {
        Chute here = at(world, x, y, z);
        if (here == null || here.outlet() != Direction.DOWN) return false;
        Chute.Cover old = here.cover;
        here.cover = next;
        if (!ChuteSlope.show(world, x, y, z, Direction.DOWN, 1, here.powered(), false)) {
            here.cover = old;
            return false;
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return WINDOWS.shown(world, x, y, z);
    }

    public enum Adjustment { SLOPE, STEEP, STRAIGHT, MISSING, BLOCKED, AMBIGUOUS, UNAVAILABLE }

    /** A wrench can reach either end of a bend. The upper chute alone owns the setting and load. */
    public static Adjustment wrench(World world, int x, int y, int z, Direction side) {
        Chute chute = at(world, x, y, z);
        return chute == null ? Adjustment.UNAVAILABLE : ChuteSlope.wrench(world, x, y, z, chute, side);
    }

    /** Aim an upper chute in exactly this direction. The same side or the rim restores a straight run. */
    public static boolean aim(World world, int x, int y, int z, Direction side) {
        Chute chute = at(world, x, y, z);
        if (chute == null) {
            return false;
        }
        if (side.dy != 0 || chute.outlet() == side) {
            return ChuteSlope.set(world, x, y, z, chute, Direction.DOWN, 1) == Adjustment.STRAIGHT;
        }
        for (int drop = 1; drop <= 2; drop++) {
            if (ChuteSlope.connected(world, x, y, z, side, drop)) {
                return ChuteSlope.set(world, x, y, z, chute, side, drop) != Adjustment.UNAVAILABLE;
            }
        }
        return false;
    }

    /** Shut the ports before belts or pipes can use them on the same tick. */
    public static void signal(World world, int x, int y, int z, int previous, int level) {
        Chute chute = at(world, x, y, z);
        if (chute != null && chute.smart()) {
            if (previous > 0) chute.settle = 0;
            power(world, x, y, z, chute, level);
        }
    }

    private static void power(World world, int x, int y, int z, Chute chute, int level) {
        // After reload the signal graph can briefly report zero before its neighbouring
        // levers join. Keep a saved lock for one intake interval, or until a real edge arrives.
        if (level > 0 || !SignalInputs.hasDriver()) chute.settle = 0;
        if (chute.settle > 0) return;
        if (chute.powered() != (level > 0)) {
            chute.powered = level > 0;
            BlockEntities.markChanged(world, x, y, z);
        }
    }

    public void tick(@Nonnull World world) {
        long[] positions = chutes.positions(world);
        if (positions.length == 0) {
            WINDOWS.keep(world, positions);
            return;
        }
        // Collect lower connections first, including outlets one or two levels below a bend.
        LongArrays.quickSort(positions, (a, b) -> {
            int height = Integer.compare(BlockPos.y(a), BlockPos.y(b));
            return height == 0 ? Long.compare(a, b) : height;
        });
        var below = new Long2ObjectOpenHashMap<ChuteRun>(positions.length);
        var runs = new ArrayList<ChuteRun>(positions.length);
        var windows = new LongArrayList();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Chute chute = at(world, x, y, z);
            if (chute == null) {
                continue;
            }
            if (chute.smart()) {
                if (chute.settle > 0) chute.settle--;
                power(world, x, y, z, chute, SignalInputs.level(world, x, y, z));
            }
            chute.blocked = chute.outlet() != Direction.DOWN
                && !ChuteSlope.connected(world, x, y, z, chute.outlet(), chute.drop());
            if (chute.smart() || chute.outlet() != Direction.DOWN) {
                ChuteSlope.show(world, x, y, z, chute.outlet(), chute.drop(), chute.smart() && chute.powered(), chute.blocked);
            }
            if (chute.cover() == Chute.Cover.WINDOW) windows.add(pos);
            var run = new ChuteRun(world, pos, chute, below);
            below.put(pos, run);
            runs.add(run);
        }
        for (var run : runs.reversed()) run.pull();
        for (var run : runs) run.push();
        // Move receivers before feeders. A transfer always spends its full travel time in the next chute.
        for (var run : runs) run.tick(false);
        for (var run : runs.reversed()) run.tick(true);
        display(world, windows.toLongArray());
    }

    /** A short trace down an exposed side. Faster fans send more frequent puffs. */
    static void trace(World world, Chute chute, int x, int y, int z) {
        if (chute.airflow() == 0 || chute.powered() || chute.blocked() || chute.sealed()
                || world.getPlayerCount() == 0) return;
        int period = 4 + 2 * chute.travelTicks();
        long tick = world.getTick() + 7L * x + 11L * y + 13L * z;
        if (Math.floorMod(tick, period) != 0) return;
        double side = (Math.floorDiv(tick, period) & 1) == 0 ? .91 : .09;
        var at = new Vector3d(x + side, y + (chute.rising() ? .05 : .95), z + .5);
        ParticleUtil.spawnParticleEffect(chute.rising() ? "Kinetic_Fan_Air_Up_Slow" : "Kinetic_Fan_Air_Down_Slow",
            at, world.getEntityStore().getStore());
    }

    private static void display(World world, long[] windows) {
        WINDOWS.keep(world, windows);
        for (long pos : windows) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var chute = at(world, x, y, z);
            if (chute == null || chute.isEmpty()) {
                WINDOWS.show(world, pos);
                continue;
            }
            double height = chute.windowHeight();
            var center = new Vector3d(x + .5, y + height, z + .5);
            WINDOWS.show(world, pos, new ItemDisplays.Shown(chute.items(), center, .6f, .48f));
        }
    }

    @Nullable
    private static SignalReadings.Reading reading(World world, int x, int y, int z, SignalReadings.Kind kind) {
        Chute chute = at(world, x, y, z);
        if (chute == null) return null;
        if (kind == SignalReadings.Kind.ACTIVITY) return new SignalReadings.Reading(kind, chute.falling() ? 1 : 0, 1);
        if (kind != SignalReadings.Kind.ITEMS) return null;
        int capacity = chute.smart() || chute.isEmpty() ? chute.amount() : chute.items().getItem().getMaxStack();
        return new SignalReadings.Reading(kind, chute.isEmpty() ? 0 : chute.items().getQuantity(), capacity);
    }

    /** What the probe says of a chute. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Chute chute = at(world, x, y, z);
        if (chute != null) {
            if (chute.smart()) {
                lines.add((chute.exact() ? "Exactly " : "Up to ") + chute.amount()
                    + (chute.powered() ? " · Paused by signal" : ""));
                lines.add(chute.filter() != null ? chute.filter().describe()
                    : chute.sample() == null ? "Any item" : "Matches: " + Format.items(chute.sample()));
            }
            if (chute.cover() == Chute.Cover.WINDOW) lines.add("Inspection window");
            if (chute.sealed()) lines.add("Steel casing · Side ports closed");
            if (chute.airflow() != 0) {
                lines.add((chute.rising() ? "Lifting ↑" : "Drawing down ↓") + " · "
                    + Format.number(Math.abs(chute.airflow())) + " RPM");
                if (chute.sideOutput) lines.add(chute.sealed() ? "Remove the casing to reach side storage" : "Fan covers the outlet · Use side storage");
            } else {
                lines.add("Gravity · A fan below can lift, a fan above can draw up");
            }
            if (chute.gathering()) lines.add("Combining an exact batch");
            String inlets = ChuteSlope.inlets(world, x, y, z, chute);
            if (!inlets.isEmpty()) {
                lines.add("Feeds from " + inlets);
            }
            if (chute.outlet() != Direction.DOWN) {
                lines.add("Outlet " + chute.outlet() + " · " + chute.drop() + " down");
                if (!ChuteSlope.connected(world, x, y, z, chute.outlet(), chute.drop())) {
                    lines.add("Blocked · Replace the lower chute and clear the space above it.");
                } else {
                    lines.add("Wrench the outlet side or the rim to drop straight down.");
                }
            } else if (inlets.isEmpty()) {
                lines.add("Wrench either chute to connect one over and one or two down.");
            } else {
                lines.add("Wrench the side facing an upper chute to disconnect it.");
            }
            lines.add(chute.isEmpty() ? "Empty" : "Carries: " + Format.items(chute.items()));
        }
    }

}
