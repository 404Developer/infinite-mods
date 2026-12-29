package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.power.Sequencer;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Upright rotating machines. Each accepted step settles in the world before the next machine reads it. */
public final class Bearings {
    public static final String MECHANICAL = "Kinetic_Mechanical_Bearing";
    public static final String CLOCKWORK = "Kinetic_Clockwork_Bearing";
    public static final String CHASSIS = "Kinetic_Radial_Chassis";
    public static final String TABLE = "Kinetic_Turntable";
    private static final ItemDisplays DISPLAYS = new ItemDisplays();
    private static final BlockMasks MASKS = new BlockMasks();
    private static final double TOP = 28 / 32.0;

    private Bearings() {}

    public static void setup(JavaPlugin plugin) {
        Bearing.type = plugin.getChunkStoreRegistry().registerComponent(Bearing.class, Bearing.ID, Bearing.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(BearingUse.ID, BearingUse.class, BearingUse.CODEC);
        CarriedBearing.setup();
        ItemLookup.registerComponent(Bearing.type);
        WrenchInteraction.register(BearingUse::wrench);
        Inspector.register(Bearings::inspect);
        for (String id : List.of(MECHANICAL, CLOCKWORK, TABLE)) {
            SignalInputs.register(id);
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                Bearing part = Bearing.at(world, x, y, z);
                if (part == null) {
                    return null;
                }
                return switch (kind) {
                    case ACTIVITY -> new SignalReadings.Reading(kind, part.state() == Bearing.State.TURNING ? 1 : 0, 1);
                    case ITEMS -> part.kind() != Bearing.Kind.TABLE ? null
                        : new SignalReadings.Reading(kind, part.sample() == null ? 0 : 1, 1);
                    default -> null;
                };
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker tracker = new BlockTracker(Bearing.type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(Bearing.type, Bearing::contents) {});
        WorldTicks.register(world -> tick(world, tracker.positions(world)));
    }

    private static void tick(World world, long[] positions) {
        LongArrayList swinging = new LongArrayList();
        try {
            drive(world, positions, swinging);
        } finally {
            long[] active = swinging.toLongArray();
            MASKS.keep(world, active);
            DoorDisplays.keep(world, active, positions);
        }
    }

    private static void drive(World world, long[] positions, LongArrayList swinging) {
        if (positions.length == 0) {
            DISPLAYS.keep(world, positions);
            return;
        }
        Arrays.sort(positions);
        LongOpenHashSet touched = new LongOpenHashSet();
        LongArrayList shown = new LongArrayList();
        KineticNetworks drive = KineticNetworks.of(world);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            Bearing part = Bearing.at(world, x, y, z);
            if (part == null) {
                continue;
            }
            boolean signal = SignalInputs.level(world, x, y, z) > 0;
            var before = part.state();
            float rpm = Sequencer.meter(world, pos, drive.speed(x, y, z));
            boolean moved = part.tick(world, pos, rpm, signal, touched);
            if (moved) {
                drive.strike(x, y, z);
                if (world.getTick() >= part.clickAt) {
                    click(world, x, y, z);
                    part.clickAt = world.getTick() + Math.max(1, world.getTps() / 5);
                }
            }
            if (part.kind() == Bearing.Kind.TABLE) {
                if (display(world, pos, part, x, y, z, signal)) shown.add(pos);
                if (part.state() == Bearing.State.TURNING) TurntableRiders.turn(world, x, y + TOP, z, rpm);
            } else {
                part.show(world, pos, MASKS, swinging);
            }
            boolean tracking = part.kind() != Bearing.Kind.TABLE || part.sample() != null;
            if (moved || before != part.state() || tracking && part.state() == Bearing.State.TURNING) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
        DISPLAYS.keep(world, shown.toLongArray());
    }

    private static boolean display(World world, long pos, Bearing part, int x, int y, int z, boolean paused) {
        if (part.sample() == null && !paused && (world.getTick() + pos) % 4 == 0
            && DroppedItems.collect(world, new Vector3d(x + .12, y + TOP - .05, z + .12),
                new Vector3d(x + .88, y + TOP + .28, z + .88), part) > 0) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (part.sample() == null) {
            return false;
        }
        double angle = part.phase() * Math.TAU;
        double r = part.orbit() ? .2 : 0;
        var center = new Vector3d(x + .5 + r * Math.sin(angle), y + TOP, z + .5 + r * Math.cos(angle));
        DISPLAYS.show(world, pos, new ItemDisplays.Shown(part.sample(), center, (float) angle, part.orbit() ? .68f : 1));
        return true;
    }

    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z).stream().filter(Objects::nonNull).toList();
    }

    /** A swinging door still owns its source cells until the atomic turn or release. */
    public static boolean swinging(World world, BlockMotion.LoadArea area) {
        return MASKS.covers(world, area);
    }

    public static boolean swinging(World world, long cell) {
        return MASKS.covers(world, cell);
    }

    public static boolean toggle(World world, int x, int y, int z) {
        var part = Bearing.at(world, x, y, z);
        if (part == null || !part.toggle(world, BlockPos.pack(x, y, z))) {
            return false;
        }
        clearSwing(world, BlockPos.pack(x, y, z));
        BlockEntities.markChanged(world, x, y, z);
        click(world, x, y, z);
        return true;
    }

    @Nullable
    public static String placement(World world, int x, int y, int z) {
        var part = Bearing.at(world, x, y, z);
        if (part == null || !part.continuous()) return null;
        part.stopMode = part.stopMode.next();
        BlockEntities.markChanged(world, x, y, z);
        click(world, x, y, z);
        return part.stopMode.label();
    }

    /** A hand clutch holds an attached build without giving up its index or angle. */
    public static boolean clutch(World world, int x, int y, int z) {
        var part = Bearing.at(world, x, y, z);
        if (part == null || !part.clutch()) return false;
        BlockEntities.markChanged(world, x, y, z);
        click(world, x, y, z);
        return true;
    }

    @Nullable
    public static Boolean clearance(World world, int x, int y, int z) {
        var part = Bearing.at(world, x, y, z);
        if (part == null || part.kind() == Bearing.Kind.TABLE) return null;
        boolean through = part.clearance();
        clearSwing(world, BlockPos.pack(x, y, z));
        BlockEntities.markChanged(world, x, y, z);
        click(world, x, y, z);
        return through;
    }

    @Nullable
    public static String cycle(World world, int x, int y, int z) {
        var part = Bearing.at(world, x, y, z);
        if (part == null) {
            return null;
        }
        String result = part.cycle();
        if (part.kind() == Bearing.Kind.MECHANICAL) clearSwing(world, BlockPos.pack(x, y, z));
        BlockEntities.markChanged(world, x, y, z);
        click(world, x, y, z);
        return result;
    }

    private static void clearSwing(World world, long pivot) {
        DoorDisplays.stop(world, pivot);
        MASKS.clear(world, pivot);
        long upper = BlockPos.offset(pivot, BearingLoad.face(world, pivot));
        if (Bearing.at(world, BlockPos.x(upper), BlockPos.y(upper), BlockPos.z(upper)) == null) {
            DoorDisplays.stop(world, upper);
            MASKS.clear(world, upper);
        }
    }

    private static void click(World world, int x, int y, int z) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Bearing", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .8, z + .5, world.getEntityStore().getStore());
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var part = Bearing.at(world, x, y, z);
        if (part == null) {
            return;
        }
        if (part.issue() != null) {
            lines.add(part.issue().summary());
            lines.add(part.issue().location());
        }
        lines.add(part.mode() + " · wrench to change");
        if (part.kind() != Bearing.Kind.TABLE) lines.add((part.throughTerrain() ? "Through terrain" : "Clear arc")
            + " · crouch + wrench to switch");
        if (part.kind() == Bearing.Kind.TABLE) {
            lines.add(part.sample() == null ? "Press F to display one item" : "On display · " + Format.items(part.sample()));
            lines.add("Stand off center to ride · crouch to stand still");
        } else if (part.attached()) {
            lines.add("Attached · " + part.size() + (part.size() == 1 ? " block" : " blocks") + " · F to release");
            if (part.door()) {
                lines.add("Door · " + Math.round(part.swing() * 100) + "% open");
            } else {
                lines.add("Angle · " + Format.number((float) part.degrees(false)) + "°"
                    + (part.twoHands() ? " · second " + Format.number((float) part.degrees(true)) + "°" : ""));
                lines.add(part.held() ? "Hand clutch held · crouch + F to resume" : "Crouch + F to hold the current angle");
            }
        } else {
            lines.add(part.kind() == Bearing.Kind.MECHANICAL
                ? "Glue a build on the spindle face or use a radial chassis, then press F"
                : "Glue each hand separately in front of the hub or use radial chassis");
            if (part.kind() == Bearing.Kind.CLOCKWORK) {
                lines.add("Hands face up on walls or north on dials · first two hubs within 16 blocks");
            }
        }
        if (part.continuous()) lines.add(part.stopMode().label() + " · F with Paper to change");
        if (part.door()) {
            lines.add("Signal on opens 90° · off returns to the starting position");
        }
        switch (part.state()) {
            case WORKING -> lines.add("Working at a quarter turn · check the tools and their cargo");
            case BLOCKED -> lines.add("Blocked · clear the entire arc and step aside");
            case PAUSED -> {
                if (!part.held()) lines.add("Check the signal or the attached Motion Control");
            }
            case CHANGED -> lines.add("Load changed · attach again with F");
            case STOPPED -> lines.add("Drive the rear shaft or mesh a cog at the side");
            case ALIGNED -> lines.add(part.door() ? (part.open() ? "Open" : "Closed") : "Aligned with world time");
            case TURNING -> lines.add(part.door()
                ? (SignalInputs.level(world, x, y, z) > 0 ? "Opening" : "Closing") : "Turning");
            case RELEASED -> { }
        }
    }
}
