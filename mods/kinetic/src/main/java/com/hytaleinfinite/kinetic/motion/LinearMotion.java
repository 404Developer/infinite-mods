package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.power.Sequencer;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

/** World-thread control of sliding, lifting and rail-mounted builds. */
public final class LinearMotion {
    public static final String PISTON = "Kinetic_Mechanical_Piston";
    public static final String STICKY = "Kinetic_Sticky_Mechanical_Piston";
    public static final String PULLEY = "Kinetic_Rope_Pulley";
    public static final String POLE = "Kinetic_Extension_Pole";
    public static final String GANTRY = "Kinetic_Gantry_Shaft";
    public static final String CARRIAGE = "Kinetic_Gantry_Carriage";
    public static final String CHASSIS = "Kinetic_Linear_Chassis";
    public static final String ADHESIVE = "Kinetic_Adhesive_Block";
    public static final String STICKER = "Kinetic_Sticker";
    public static final String CONTACT = "Kinetic_Contact";
    public static final String CONTROL = "Kinetic_Motion_Control";
    public static final String HEAD = "Kinetic_Piston_Head";
    public static final String STICKY_HEAD = "Kinetic_Sticky_Piston_Head";
    public static final String ROD = "Kinetic_Piston_Rod";
    public static final String ROPE = "Kinetic_Pulley_Rope";
    public static final String HOOK = "Kinetic_Pulley_Hook";
    static final String RADIAL = "Kinetic_Radial_Chassis";
    private static final String MESSAGES = "kinetic.motion.";

    private LinearMotion() {}

    public static void setup(KineticPlugin plugin) {
        GantryDisplays.setup();
        Gantry.setup();
        MotionControl.setup(plugin);
        MotionSettings.setup(plugin);
        Chassis.setup(plugin);
        Blocks.onReplaced(Stroke::detached);
        var registry = plugin.getChunkStoreRegistry();
        LinearDrive.type = registry.registerComponent(LinearDrive.class, LinearDrive.ID, LinearDrive.CODEC);
        LinearPart.type = registry.registerComponent(LinearPart.class, LinearPart.ID, LinearPart.CODEC);
        IdleStock.register(LinearDrive.type, false, drive -> !drive.placed() && !drive.loaded && !drive.held
            && !drive.powered && !drive.caught && !drive.tripped && !drive.release && drive.issue == null
            && drive.passage == null && drive.cargo == null && drive.servicing == 0 && !drive.waitingForMasks,
            CONTACT, STICKER);
        new IdleStock<>(LinearPart.type) {
            @Override protected boolean idle(World world, long pos, LinearPart part) { return loosePole(world, pos); }
        }.register(POLE);
        NestedDrive.setup();
        for (String name : List.of(PISTON, STICKY, PULLEY)) {
            SignalInputs.register(name);
            SignalReadings.register(name, LinearMotion::read);
        }
        SignalInputs.register(GANTRY);
        BlockMotion.registerFitting(GANTRY, (world, from) -> {
            LinearDrive drive = LinearDrive.at(world, from);
            if (drive == null || drive.passage != null || drive.servicing != 0) return null;
            boolean reverse = drive.reverse;
            StopMode mode = drive.stopMode;
            int[] offsets = drive.carriageTravel.clone();
            double travel = drive.travel;
            return (where, pos) -> {
                LinearDrive next = LinearDrive.at(where, pos);
                if (next == null || !GANTRY.equals(id(where, pos))) return false;
                next.reverse = reverse;
                next.stopMode = mode;
                next.carriageTravel = offsets.clone();
                next.travel = travel;
                changed(where, pos);
                return true;
            };
        });
        SignalInputs.register(STICKER, LinearMotion::pulse);
        SignalOutputs.register(CONTACT, LinearMotion::contact);
        BlockMotion.registerFitting(STICKER, (world, from) -> {
            LinearDrive pad = LinearDrive.at(world, from);
            if (pad == null) return null;
            boolean held = pad.held, powered = pad.powered;
            return (where, pos) -> {
                LinearDrive next = LinearDrive.at(where, pos);
                if (next == null || !STICKER.equals(id(where, pos))) return false;
                next.held = held;
                next.powered = powered;
                show(where, pos, held);
                changed(where, pos);
                return true;
            };
        });
        MountedControl.register(CONTACT, MountedControl.Kind.CONTACT);
        Inspector.register(LinearMotion::inspect);
        WrenchInteraction.register((world, buffer, player, block) -> {
            var movement = buffer.getComponent(player, MovementStatesComponent.getComponentType());
            var states = movement == null ? null : movement.getMovementStates();
            Message message = adjust(world, block.x, block.y, block.z, states != null && states.crouching);
            if (message == null) {
                return false;
            }
            var ref = buffer.getComponent(player, PlayerRef.getComponentType());
            if (ref != null) {
                ref.sendMessage(message);
            }
            return true;
        });
    }

    public static void start(KineticPlugin plugin) {
        GantryDisplays.start(plugin);
        BlockTracker drives = new PistonRack();
        BlockTracker parts = new BlockTracker(LinearPart.type) {};
        plugin.getChunkStoreRegistry().registerSystem(drives);
        plugin.getChunkStoreRegistry().registerSystem(parts);
        plugin.getEntityStoreRegistry().registerSystem(new MotionPlacement());
        WorldTicks.register(MovingContacts::prune);
        WorldTicks.register(world -> tick(world, drives.positions(world), parts));
    }

    private static void tick(World world, long[] drives, BlockTracker parts) {
        Arrays.sort(drives);
        PistonDisplays displays = PistonDisplays.of(world);
        displays.begin();
        GantryDisplays carriages = GantryDisplays.of(world);
        carriages.begin();
        LongOpenHashSet claimed = new LongOpenHashSet();
        LongOpenHashSet drums = new LongOpenHashSet();
        try {
            for (long pos : drives) {
                // A nested drive must not spend a second step at a freshly occupied position.
                if (claimed.contains(pos)) continue;
                LinearDrive drive = LinearDrive.at(world, pos);
                if (drive == null) {
                    continue;
                }
                String name = id(world, pos);
                if (isActuator(name)) {
                    if (PULLEY.equals(name) && !drums.add(pos)) continue;
                    Stroke.tick(world, pos, name, drive, claimed, drums);
                } else if (GANTRY.equals(name)) {
                    Gantry.tick(world, pos, drive, claimed);
                } else if (STICKER.equals(name)) {
                    show(world, pos, drive.held);
                } else if (CONTACT.equals(name) && !SignalInputs.hasDriver()) {
                    contact(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                }
            }
        } finally {
            try {
                carriages.finish(world);
            } finally {
                // A dormant drive might have been removed outright while its far end was unloaded.
                long[] sections = parts.positions(world);
                displays.finish(world, sections);
                for (long pos : sections) {
                    LinearPart.removeOrphan(world, pos);
                }
            }
        }
    }

    /** A paused panel travels with its own assembly and never brakes an unrelated carriage. */
    public static boolean paused(World world, long[] load) {
        for (long pos : load) {
            if (MotionControl.stopsLoad(world, pos)) return true;
        }
        return false;
    }

    /** Real poles still behind a piston, including the temporarily masked sections. */
    public static int poles(World world, int x, int y, int z) {
        long base = BlockPos.pack(x, y, z);
        String name = id(world, base);
        return PISTON.equals(name) || STICKY.equals(name) ? PistonRack.count(world, base, facing(world, base).opposite()) : 0;
    }

    /** Moving cap or hook first, then its rack or cable. Empty at rest. */
    public static List<Ref<EntityStore>> displays(World world, int x, int y, int z) {
        return PistonDisplays.of(world).entities(world, BlockPos.pack(x, y, z), false);
    }

    /** The same cap and rack or hook and cable retained on a stopped assembly. */
    public static List<Ref<EntityStore>> parkedDisplays(World world, int x, int y, int z) {
        return PistonDisplays.of(world).entities(world, BlockPos.pack(x, y, z), true);
    }

    /** Signed distance from the placed carriage along positive X, Y or Z. Zero at rest. */
    public static double gantryOffset(World world, long car) {
        return Gantry.displacement(world, car);
    }

    static boolean isActuator(String name) {
        return PISTON.equals(name) || STICKY.equals(name) || PULLEY.equals(name);
    }

    /** A spare extension pole may be handled individually. Never dismantle a deployed piston arm. */
    public static boolean loosePole(World world, long pos) {
        var part = LinearPart.at(world, pos);
        return part != null && part.owner() == 0 && part.index() == 0 && POLE.equals(id(world, pos))
            && PistonRack.loose(world, pos);
    }

    static boolean isPart(String name) {
        return switch (name) {
            case HEAD, STICKY_HEAD, ROD, ROPE, HOOK -> true;
            default -> false;
        };
    }

    static String section(String name, boolean tip) {
        if (PULLEY.equals(name)) {
            return tip ? HOOK : ROPE;
        }
        return tip ? STICKY.equals(name) ? STICKY_HEAD : HEAD : ROD;
    }

    static long offset(long pos, Direction way, int length) {
        return BlockPos.offset(pos, way.dx * length, way.dy * length, way.dz * length);
    }

    static boolean inBounds(World world, long pos) {
        return BlockPos.y(pos) >= 0 && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(BlockPos.x(pos)),
            ChunkUtil.chunkCoordinate(BlockPos.y(pos)), ChunkUtil.chunkCoordinate(BlockPos.z(pos)));
    }

    static boolean loaded(World world, long pos) {
        return inBounds(world, pos) && Blocks.section(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null;
    }

    static String id(World world, long pos) {
        BlockType type = !inBounds(world, pos) ? null
            : Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        return type == null ? "" : type.getId();
    }

    static boolean empty(World world, long pos) {
        return BlockType.EMPTY_KEY.equals(id(world, pos));
    }

    static Direction facing(World world, long pos) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)), 0, 1, 0));
    }

    static Direction travel(World world, long pos, String name) {
        return PULLEY.equals(name) ? Direction.DOWN : facing(world, pos);
    }

    static float rpm(World world, long pos) {
        float speed = KineticNetworks.of(world).speed(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Sequencer.meter(world, pos, speed);
    }

    static boolean signal(World world, long pos) {
        return SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) > 0;
    }

    static void changed(World world, long pos) {
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static void sound(World world, long pos) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Linear", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                BlockPos.z(pos) + .5, world.getEntityStore().getStore());
        }
    }

    private static void show(World world, long pos, boolean on) {
        Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), on ? "On" : Blocks.DEFAULT_STATE);
    }

    private static void pulse(World world, int x, int y, int z, int before, int level) {
        LinearDrive drive = LinearDrive.at(world, x, y, z);
        long pos = BlockPos.pack(x, y, z);
        if (drive != null && STICKER.equals(id(world, pos)) && drive.powered != (level > 0)) {
            drive.powered = level > 0;
            if (drive.powered) {
                drive.held = !drive.held;
                show(world, pos, drive.held);
                sound(world, pos);
            }
            changed(world, pos);
        }
    }

    private static SignalOutputs.Output contact(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        Direction face = facing(world, pos);
        long ahead = BlockPos.offset(pos, face);
        LinearDrive drive = LinearDrive.at(world, pos);
        BlockType target = inBounds(world, ahead)
            ? Blocks.type(world, BlockPos.x(ahead), BlockPos.y(ahead), BlockPos.z(ahead)) : null;
        boolean active = drive != null && target != null && !target.isUnknown()
            && MovingContacts.touches(world, ahead, face.opposite(), drive.solidContact,
                drive.solidContact ? target.getMaterial() == BlockMaterial.Solid
                    : CONTACT.equals(Blocks.withoutState(target).getId()) && facing(world, ahead) == face.opposite()) != drive.reverse;
        show(world, pos, active);
        return SignalOutputs.Output.except(active ? 15 : 0, face);
    }

    @Nullable
    private static SignalReadings.Reading read(World world, int x, int y, int z, SignalReadings.Kind kind) {
        LinearDrive drive = LinearDrive.at(world, x, y, z);
        if (kind != SignalReadings.Kind.ACTIVITY || drive == null) {
            return null;
        }
        long pos = BlockPos.pack(x, y, z);
        int range = Stroke.range(world, pos, id(world, pos), drive);
        return new SignalReadings.Reading(kind, drive.length, Math.max(1, Math.max(range, drive.length)));
    }

    /** A wrench reverses a drive. Crouching selects a stop, or touch an extended section for an exact stop. */
    @Nullable
    public static Message adjust(World world, int x, int y, int z, boolean crouching) {
        long pos = BlockPos.pack(x, y, z);
        String name = id(world, pos);
        if (CHASSIS.equals(name) || RADIAL.equals(name)) {
            return Chassis.adjust(world, pos, RADIAL.equals(name), crouching);
        }
        if (CONTROL.equals(name)) {
            return MotionControl.adjust(world, pos, crouching);
        }
        LinearPart part = isPart(name) ? LinearPart.at(world, pos) : null;
        if (part != null) {
            pos = part.owner;
            name = id(world, pos);
        }
        LinearDrive drive = LinearDrive.at(world, pos);
        if (drive == null) {
            return null;
        }
        String key;
        if (STICKER.equals(name)) {
            drive.held = !drive.held;
            show(world, pos, drive.held);
            key = drive.held ? "gripping" : "released";
        } else if (CONTACT.equals(name)) {
            if (crouching) {
                drive.solidContact = !drive.solidContact;
                key = drive.solidContact ? "solidContact" : "pairContact";
            } else {
                drive.reverse = !drive.reverse;
                key = drive.reverse ? "inverted" : "sensing";
            }
        } else if (GANTRY.equals(name)) {
            key = Gantry.reverse(world, pos);
        } else if (drive.tripped) {
            drive.issue = null;
            drive.tripped = false;
            drive.travel = 0;
            key = "reset";
        } else if (part != null && crouching && !PISTON.equals(name)) {
            drive.release = !drive.release;
            key = drive.release ? "leave" : "carry";
        } else if (part != null || crouching) {
            int max = LinearDrive.maximum(name);
            drive.limit = part != null ? Math.clamp(part.index, 1, max)
                : drive.limit >= max ? 1 : Math.min(max, drive.limit * 2);
            key = "limit";
        } else {
            drive.reverse = !drive.reverse;
            key = drive.reverse ? "reversed" : "normal";
        }
        changed(world, pos);
        sound(world, pos);
        Message message = Message.translation(MESSAGES + key);
        return key.equals("limit") ? message.param("cells", drive.stop(name)) : message;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = BlockPos.pack(x, y, z);
        String name = id(world, pos);
        if (isPart(name)) {
            LinearPart part = LinearPart.at(world, pos);
            if (part != null) {
                lines.add("Section " + part.index + " · wrench here to set travel stop");
                pos = part.owner;
                name = id(world, pos);
            }
        }
        switch (name) {
            case CONTROL -> {
                MotionControl.inspect(world, pos, lines);
                return;
            }
            case POLE -> lines.add("Extends piston travel by one · align behind the drive");
            case CHASSIS, RADIAL -> {
                var setting = Chassis.get(world, pos, RADIAL.equals(name));
                lines.add(setting.radial() ? "Pickup radius · " + setting.limit()
                    : "Reach · " + setting.limit() + " · " + setting.faces().label() + " · front " + facing(world, pos));
                lines.add("Wrench to extend · crouch and wrench to shorten");
                lines.add(setting.radial() ? "F to restore full radius · crouch + F to copy settings"
                    : "F for front, both or back · crouch + F to copy settings");
                return;
            }
            case ADHESIVE -> lines.add("Bonds the load on all six sides");
            case CARRIAGE, MobileWorkshop.CAR -> {
                if (MobileWorkshop.CAR.equals(name)) {
                    lines.add("Mount a Mobile Chest and tools on the load face · signal the screw to brake");
                }
                Direction face = facing(world, pos);
                long shaft = BlockPos.offset(pos, face.opposite());
                lines.add("Load " + face + " · shaft " + face.opposite());
                if (!GANTRY.equals(id(world, shaft)) || facing(world, shaft).axis() == face.axis()) {
                    lines.add("Fit across a gantry shaft");
                    return;
                }
                pos = shaft;
                name = GANTRY;
            }
            default -> {}
        }
        LinearDrive drive = LinearDrive.at(world, pos);
        if (drive == null) {
            return;
        }
        if (drive.issue != null) {
            lines.add(drive.issue.summary());
            lines.add(drive.issue.location());
        }
        if (GANTRY.equals(name)) {
            lines.add(drive.gantryOutput ? "Signal brake · carriage output engaged" : "Signal the screw to drive carriage tools");
            lines.add(drive.stopMode.label() + " · F with Paper on a fitted Motion Control");
        }
        if (isActuator(name)) {
            lines.add("Travel " + drive.length + " / " + Stroke.range(world, pos, name, drive) + " · " + travel(world, pos, name));
            if (PULLEY.equals(name)) {
                if (drive.drums > 1) lines.add("Shared load · " + drive.drums + " pulleys");
                lines.add(drive.loaded ? "Hook carrying load" : drive.caught ? "Landed · reverse to lift"
                    : KineticSettings.current().pulleyPickup()
                        ? "Free hook · lands on movable blocks" : "Free hook · catches marked loads");
            } else {
                int rear = poles(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                lines.add("Rack · " + rear + " behind · " + drive.stock() + " in the arm");
                if ("Home".equals(drive.status)) {
                    lines.add(rear == 0 ? "Fit poles behind the piston" : "Wrench the body or reverse RPM to extend");
                } else if ("Travel limit".equals(drive.status)) {
                    lines.add("Wrench the body or reverse RPM to retract");
                } else if (drive.status.startsWith("Load") || drive.status.startsWith("Path") || drive.status.startsWith("Head")) {
                    lines.add("Clear the path and check the load for anchors");
                }
                if (drive.reverse) {
                    lines.add("Wrench the body to follow shaft rotation again");
                }
            }
            if (drive.length > 0 && !PISTON.equals(name)) {
                lines.add(drive.release ? "Returning empty" : "Crouch and wrench a section to leave the load");
            }
            lines.add("Crouch with wrench to set stop · " + drive.stop(name));
            lines.add(drive.stopMode.label() + " · F with Paper on a fitted Motion Control");
        } else if (STICKER.equals(name)) {
            lines.add((drive.held ? "Gripping " : "Released ") + facing(world, pos) + " · pulse or wrench to toggle");
            return;
        } else if (CONTACT.equals(name)) {
            int level = "On".equals(Blocks.state(world, x, y, z)) ? 15 : 0;
            lines.add((drive.solidContact ? "Solid block " : "Facing contact ") + facing(world, pos)
                + (drive.reverse ? " · inverted" : "") + " · other sides " + level);
            lines.add("Wrench inverts · Crouch + wrench changes target");
            return;
        }
        lines.add(drive.status + " · " + (drive.reverse ? "reversed" : "normal") + " · wrench reverses");
    }
}
