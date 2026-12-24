package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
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
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** Lift discovery, landing devices and operator controls run only on the owning world's thread. */
public final class Elevators {
    public static final String PULLEY = "Kinetic_Elevator_Pulley";
    public static final String CONTROLS = "Kinetic_Elevator_Controls";
    public static final String PLATFORM = "Kinetic_Elevator_Platform";
    public static final String GATE = "Kinetic_Elevator_Gate";
    public static final String CONTACT = "Kinetic_Elevator_Contact";
    public static final String INDICATOR = "Kinetic_Elevator_Indicator";
    private static final String MESSAGES = "kinetic.elevator.";

    private Elevators() {}

    public static void setup(KineticPlugin plugin) {
        var registry = plugin.getChunkStoreRegistry();
        Elevator.type = registry.registerComponent(Elevator.class, Elevator.ID, Elevator.CODEC);
        ElevatorStop.type = registry.registerComponent(ElevatorStop.class, ElevatorStop.ID, ElevatorStop.CODEC);
        LiftSites.setup(plugin);
        Passengers.type = plugin.getEntityStoreRegistry().registerResource(Passengers.class, Passengers::new);
        plugin.getEntityStoreRegistry().registerSystem(new CabinBreakGuard());
        plugin.getCodecRegistry(Interaction.CODEC)
            .register(ElevatorInteraction.ID, ElevatorInteraction.class, ElevatorInteraction.CODEC);
        LandingPage.setup();
        SignalInputs.register(PULLEY);
        SignalInputs.register(CONTACT);
        SignalOutputs.register(INDICATOR, (world, x, y, z) -> {
            Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
            return new SignalOutputs.Output("On".equals(Blocks.state(world, x, y, z)) ? 15 : 0, front);
        });
        SignalReadings.register(PULLEY, (world, x, y, z, kind) -> {
            Elevator lift = serving(world, BlockPos.pack(x, y, z));
            if (kind != SignalReadings.Kind.ACTIVITY || lift == null || !lift.connected || lift.stops() == 0) {
                return null;
            }
            int low = lift.floors[0], high = lift.floors[lift.stops() - 1];
            return new SignalReadings.Reading(kind, Math.clamp(lift.height(), low, high) - low, Math.max(1, high - low));
        });
        Inspector.register(Elevators::inspect);
        WrenchInteraction.register((world, buffer, actor, block) -> {
            var movement = buffer.getComponent(actor, MovementStatesComponent.getComponentType());
            boolean crouch = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
            Message message = adjust(world, block.x, block.y, block.z, crouch);
            if (message == null) {
                return false;
            }
            PlayerRef player = buffer.getComponent(actor, PlayerRef.getComponentType());
            if (player != null) {
                player.sendMessage(message);
            }
            return true;
        });
    }

    public static void start(KineticPlugin plugin) {
        BlockTracker pulleys = new LiftSites.Tracker(true) {};
        BlockTracker devices = new LiftSites.Tracker(false) {};
        CabinGlue.track(devices);
        plugin.getChunkStoreRegistry().registerSystem(pulleys);
        plugin.getChunkStoreRegistry().registerSystem(devices);
        WorldTicks.register(world -> tick(world, pulleys.positions(world), devices.positions(world)));
    }

    /** Attach to the first overhead winding drum. Two equally close shafts cannot share a landing. */
    @Nullable
    private static ElevatorRoute resolve(Map<Long, List<ElevatorRoute>> columns, long pos, String name, int reach) {
        int level = BlockPos.y(pos) + (CONTROLS.equals(name) ? 1 : INDICATOR.equals(name) ? -1 : 0);
        for (int radius = CONTROLS.equals(name) ? 0 : 1; radius <= reach; radius++) {
            ElevatorRoute nearest = null;
            for (Direction d : Direction.ALL) {
                if (d.dy != 0 || radius == 0 && d != Direction.NORTH) {
                    continue;
                }
                long key = BlockPos.pack(BlockPos.x(pos) + radius * d.dx, 0, BlockPos.z(pos) + radius * d.dz);
                var column = columns.get(key);
                if (column == null) {
                    continue;
                }
                for (ElevatorRoute route : column) {
                    int depth = BlockPos.y(route.pulley) - level;
                    if (depth < 0) {
                        continue;
                    }
                    if (route.reaches(d, radius, GATE.equals(name)) && depth >= 3 && depth <= com.hytaleinfinite.kinetic.KineticSettings.current().elevatorRange()) {
                        if (nearest != null) {
                            return null;
                        }
                        nearest = route;
                    }
                    break;
                }
            }
            if (nearest != null) {
                return nearest;
            }
        }
        return null;
    }

    private static void tick(World world, long[] pulleys, long[] parts) {
        Arrays.sort(pulleys);
        Arrays.sort(parts);
        var routes = new ArrayList<ElevatorRoute>();
        Map<Long, List<ElevatorRoute>> columns = new HashMap<>();
        for (long pos : pulleys) {
            Elevator lift = at(world, pos);
            if (lift != null && PULLEY.equals(id(world, pos))) {
                var route = new ElevatorRoute(world, pos, lift);
                routes.add(route);
                long key = BlockPos.pack(BlockPos.x(pos), 0, BlockPos.z(pos));
                columns.computeIfAbsent(key, ignored -> new ArrayList<>()).add(route);
            }
        }
        // Discover the floor from its control before matching distant contacts or doors.
        for (long pos : parts) {
            if (!CONTROLS.equals(id(world, pos))) continue;
            var stop = ElevatorStop.at(world, pos);
            if (stop == null) continue;
            var route = resolve(columns, pos, CONTROLS, 0);
            stop.link = route == null ? ElevatorStop.NONE : route.pulley;
            if (route != null) route.add(pos, CONTROLS);
            else if (!state(world, pos).startsWith("Sliding")) showState(world, pos, Blocks.DEFAULT_STATE);
        }
        int reach = 2;
        Map<Long, ElevatorRoute> shafts = new HashMap<>();
        for (var route : routes) {
            reach = Math.max(reach, route.findCabin());
            shafts.put(route.pulley, route);
        }
        for (var route : routes) route.linkPulleys(shafts);
        for (long pos : parts) {
            ElevatorStop stop = ElevatorStop.at(world, pos);
            if (stop == null) {
                continue;
            }
            String name = id(world, pos);
            if (CONTROLS.equals(name)) continue;
            stop.link = ElevatorStop.NONE;
            if (PLATFORM.equals(name)) {
                continue;
            }
            // Stack a second gate over the sill for a full-height opening, even at the highest stop.
            long below = BlockPos.offset(pos, Direction.DOWN);
            long sill = GATE.equals(name) && GATE.equals(id(world, below)) ? below : pos;
            ElevatorRoute route = INDICATOR.equals(name) && !CONTACT.equals(id(world, below))
                ? null : resolve(columns, sill, name, reach);
            if (route != null) {
                route.add(pos, name);
                stop.link = route.pulley;
            } else if (GATE.equals(name) && "Open".equals(state(world, pos))) {
                if (!BlockMotion.occupied(world, pos)) {
                    showState(world, pos, Blocks.DEFAULT_STATE);
                }
            } else if (!state(world, pos).startsWith("Sliding")) {
                showState(world, pos, Blocks.DEFAULT_STATE);
            }
        }
        var passengers = Passengers.of(world);
        passengers.begin(world);
        try {
            var view = new ElevatorView();
            for (ElevatorRoute route : routes) {
                route.tick(view, passengers);
            }
            view.finish(world, parts);
        } finally {
            passengers.finish(world);
        }
    }

    static void dirty(World world, long pos) {
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static void sound(World world, long pos, String id) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault(id, -1);
        if (index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                BlockPos.z(pos) + .5, world.getEntityStore().getStore());
        }
    }

    @Nullable
    static BlockType type(World world, long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static boolean air(World world, int x, int y, int z) {
        BlockType type = Blocks.type(world, x, y, z);
        return type == BlockType.EMPTY && Fluids.fluid(world, x, y, z) == null;
    }

    static String id(World world, long pos) {
        BlockType type = Blocks.withoutState(type(world, pos));
        return type == null ? "" : type.getId();
    }

    static String state(World world, long pos) {
        return Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static boolean showState(World world, long pos, String state) {
        return Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), state);
    }

    @Nullable
    static Elevator at(World world, long base) {
        return base == ElevatorStop.NONE ? null : Elevator.at(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
    }

    private static long base(World world, long pos) {
        if (PULLEY.equals(id(world, pos))) {
            return pos;
        }
        ElevatorStop stop = ElevatorStop.at(world, pos);
        return stop != null ? stop.link : ElevatorStop.NONE;
    }

    @Nullable
    public static Elevator serving(World world, long pos) {
        var lift = at(world, base(world, pos));
        return lift != null && lift.primary != ElevatorStop.NONE ? at(world, lift.primary) : lift;
    }

    public static boolean freePulley(World world, long pos) {
        return LiftSites.free(world, pos, PULLEY);
    }

    /** The wrench cannot separate a moving deck, an assisting pulley or a reserved cabin panel. */
    public static boolean loose(World world, long pos) {
        if (PULLEY.equals(id(world, pos))) {
            var lift = at(world, pos);
            return lift != null && !lift.connected && lift.primary == ElevatorStop.NONE
                && lift.locked == 0 && lift.velocity == 0 && lift.phase == 0;
        }
        var stop = ElevatorStop.at(world, pos);
        return stop != null && stop.carrier == ElevatorStop.NONE && stop.link == ElevatorStop.NONE
            && stop.original.isEmpty() && stop.glue == 0 && stop.custom.isEmpty();
    }

    public static int displays(World world, int x, int y, int z) {
        return ElevatorView.floors(world, x, y, z).size();
    }

    /** True while a lift is supporting this player. The player retains control of their movement. */
    public static boolean riding(Ref<EntityStore> player) {
        return Passengers.riding(player);
    }

    /** Live walking surfaces in this world, read on its world thread. */
    public static List<Ref<EntityStore>> supports(World world, long pulley) {
        return Passengers.of(world).supports(pulley);
    }

    @Nullable
    public static Message use(World world, int x, int y, int z, boolean crouch) {
        long pos = BlockPos.pack(x, y, z);
        String name = id(world, pos);
        if (!PULLEY.equals(name) && !CONTROLS.equals(name) && !CONTACT.equals(name)) {
            return null;
        }
        long base = base(world, pos);
        Elevator lift = at(world, base);
        if (lift == null) {
            return Message.translation(MESSAGES + "unlinked");
        }
        if (PULLEY.equals(name)) {
            if (lift.detached || !crouch && lift.parked()) {
                lift.detached = !lift.detached;
                lift.connected = false;
                lift.dwell = 0;
                lift.selected = -1;
                lift.floors = new int[0];
                lift.names.clear();
                lift.codes.clear();
                dirty(world, base);
                return Message.translation(MESSAGES + (lift.detached ? "released" : "assemble"));
            }
            lift.brake = !lift.brake;
            dirty(world, base);
            return Message.translation(MESSAGES + (lift.brake ? "brake" : "resume"));
        }
        if (!lift.connected) {
            return Message.translation(MESSAGES + "missing");
        }
        if (CONTROLS.equals(name) && crouch) {
            return select(world, base, lift);
        }
        int wanted = CONTACT.equals(name) ? y : lift.choice();
        if (!lift.call(wanted)) {
            return Message.translation(MESSAGES + "noFloor");
        }
        if (CONTROLS.equals(name)) {
            lift.selected = -1;
        }
        dirty(world, base);
        return Message.translation(MESSAGES + (lift.docked(wanted) ? "here" : "queued")).param("floor", lift.floorLabel(lift.number(wanted)));
    }

    private static Message select(World world, long base, Elevator lift) {
        int floor = lift.cycle();
        dirty(world, base);
        return floor == 0 ? Message.translation(MESSAGES + "noFloor")
            : Message.translation(MESSAGES + "select").param("floor", lift.floorLabel(floor));
    }

    @Nullable
    public static Message adjust(World world, int x, int y, int z, boolean crouch) {
        long pos = BlockPos.pack(x, y, z);
        String name = id(world, pos);
        long base = base(world, pos);
        Elevator lift = at(world, base);
        if (lift == null) {
            return null;
        }
        if (CONTROLS.equals(name)) {
            return select(world, base, lift);
        }
        if (!PULLEY.equals(name)) {
            return null;
        }
        if (crouch) {
            lift.requests.clear();
            lift.selected = -1;
            lift.unlock();
            lift.phase = 0;
            dirty(world, base);
            return Message.translation(MESSAGES + "reset");
        }
        lift.setting = (lift.setting + 1) % Elevator.LIMITS.length;
        dirty(world, base);
        return Message.translation(MESSAGES + "speed").param("speed", Double.toString(lift.speedLimit()));
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = BlockPos.pack(x, y, z);
        String name = id(world, pos);
        if (!PULLEY.equals(name) && !CONTROLS.equals(name) && !PLATFORM.equals(name)
            && !CONTACT.equals(name) && !GATE.equals(name) && !INDICATOR.equals(name)) {
            return;
        }
        Elevator lift = at(world, base(world, pos));
        if (lift == null) {
            lines.add(switch (name) {
                case CONTROLS -> "Fit a pulley directly overhead · leave at least three clear blocks";
                case PLATFORM -> "Join edge to edge · extend up to 15 blocks from the controls on each axis";
                case INDICATOR -> "Place directly above a floor contact";
                default -> "Place at foot height beside a cabin edge, in line with its controls";
            });
            return;
        }
        int level = lift.number(INDICATOR.equals(name) ? y - 1 : y);
        if (CONTACT.equals(name) || INDICATOR.equals(name) || GATE.equals(name)) {
            lines.add(level == 0 ? "Fit a call contact at this landing" : lift.floorLabel(level) + " · Y " + lift.floors[level - 1]);
            if (CONTACT.equals(name)) lines.add("F with a timetable to set the name, code and door sides");
            if (GATE.equals(name)) lines.add("Set one or two gates on an edge panel in line with the controls");
        }
        lines.add(lift.status);
        if (CONTROLS.equals(name)) {
            int joined = Integer.bitCount(CabinGlue.glued(world, pos));
            if (joined != 0) {
                lines.add(joined + " glued parts · crouch and use Assembly Glue at a stop to release");
            } else if (Bonds.group(world, pos).length == 1) {
                lines.add("Use Assembly Glue here for walls and roof, or select opposite corners for a custom floor");
            }
        }
        if (lift.connected) {
            int chosen = lift.number(lift.choice());
            lines.add((lift.floor() > 0 ? "Floor " + lift.floorLabel(lift.floor()) : "Between floors") + " · " + lift.stops() + " stops");
            if (lift.destination() > 0) {
                lines.add("Going to " + lift.destination() + " · " + lift.requests.size() + " calls");
            }
            if (chosen != 0 && CONTROLS.equals(name)) {
                lines.add("F for floor " + lift.floorLabel(chosen) + " · crouch and use the controls to select");
            }
        }
        if (PULLEY.equals(name)) {
            lines.add("Limit " + lift.speedLimit() + " blocks/s · wrench to change");
            if (lift.detached) lines.add("F to reassemble");
            else if (lift.parked()) lines.add("F to release the cabin · crouch + F to brake");
            else lines.add("F toggles brake · crouch and wrench to clear calls");
        }
    }
}
