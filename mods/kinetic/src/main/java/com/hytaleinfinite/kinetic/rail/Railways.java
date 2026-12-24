package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.side.WrenchRay;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** World-thread freight service and its public connections to factory controls. */
public final class Railways {
    public static final String WAGON = "Kinetic_Cargo_Wagon";
    public static final List<String> TRACK = List.of("Kinetic_Rail", "Kinetic_Curved_Rail", "Kinetic_Switch_Rail",
        "Kinetic_Powered_Rail", "Kinetic_Detector_Rail", "Kinetic_Rail_Stop", "Kinetic_Rail_Signal",
        "Kinetic_Cart_Assembler", "Kinetic_Ramp_Rail", "Kinetic_Crossing_Rail", "Kinetic_Controller_Rail");
    public static final List<String> STANDARD_TRACK = List.of("Kinetic_Standard_Rail", "Kinetic_Standard_Curved_Rail",
        "Kinetic_Standard_Switch_Rail", "Kinetic_Standard_Powered_Rail", "Kinetic_Standard_Detector_Rail",
        "Kinetic_Standard_Rail_Stop", "Kinetic_Standard_Rail_Signal", "Kinetic_Standard_Cart_Assembler",
        "Kinetic_Standard_Ramp_Rail", "Kinetic_Standard_Crossing_Rail", "Kinetic_Standard_Controller_Rail");
    public static final List<String> WIDE_TRACK = List.of("Kinetic_Wide_Rail", "Kinetic_Wide_Curved_Rail",
        "Kinetic_Wide_Switch_Rail", "Kinetic_Wide_Powered_Rail", "Kinetic_Wide_Detector_Rail",
        "Kinetic_Wide_Rail_Stop", "Kinetic_Wide_Rail_Signal", "Kinetic_Wide_Cart_Assembler", "Kinetic_Wide_Ramp_Rail", "Kinetic_Wide_Crossing_Rail", "Kinetic_Wide_Controller_Rail");
    static final List<List<String>> TRACKS = List.of(TRACK, STANDARD_TRACK, WIDE_TRACK);
    private static RailTraffic traffic;

    private Railways() {}

    public static String fuelLabel(double blocks) {
        var settings = com.hytaleinfinite.kinetic.KineticSettings.current();
        return settings.railTimedFuel() ? Format.number((float) (blocks / settings.boostedRailSpeed())) + " s in motion"
            : Format.number((float) blocks) + " blocks";
    }

    static long[] cars(World world) {
        return traffic == null ? new long[0] : traffic.cars(world);
    }

    /** Nearest service for this Postbox. Returns the box position if none is within reach. */
    public static long mailStop(World world, long box) {
        return traffic == null ? box : traffic.mailStop(world, box);
    }

    static long[] stations(World world) {
        return traffic == null ? new long[0] : traffic.stations(world);
    }

    /** Item ids in Rail kind order, indexed by the gauge of the selected track. */
    public static List<String> track(int gauge) {
        return TRACKS.get(gauge);
    }

    public static void setup(JavaPlugin plugin) {
        Rail.type = plugin.getChunkStoreRegistry().registerComponent(Rail.class, "KineticRail", Rail.CODEC);
        RailStock.setup();
        WagonDisplays.setup(plugin);
        RailPost.setup(plugin);
        RailTickets.setup(plugin);
        GateTransit.setup(plugin);
        RailRiders.setup(plugin);
        FlexRails.setup(plugin);
        RailDispatch.setup(plugin);
        CartWorks.setup(plugin);
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticRailUse", RailUse.class, RailUse.CODEC);
        WrenchRay.register(RailWrench::hit);
        WrenchInteraction.register(RailUse::wrench);
        WrenchInteraction.registerTurn(RailWrench::pickup);
        RailWrench.registerParts();
        Inspector.register(Railways::inspect);
        registerTrackSignals();
    }

    static void registerTrackSignals() {
        for (var track : TRACKS) {
            for (int i = 0; i < track.size(); i++) {
                var preferred = i == STOP || i == SIGNAL || i == CONTROLLER ? SignalReadings.Kind.ACTIVITY : SignalReadings.Kind.AUTO;
                SignalReadings.register(track.get(i), Railways::read, preferred);
            }
            for (int kind : new int[]{SWITCH, POWERED, STOP, CONTROLLER}) SignalInputs.register(track.get(kind), Railways::signal);
            SignalOutputs.register(track.get(SIGNAL), (world, x, y, z) -> {
                Rail post = Rail.at(world, x, y, z);
                var side = TrackPath.at(world, pack(x, y, z)).right();
                boolean red = post != null && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z));
                int level = red && post.reportsRed() ? SignalInputs.MAX : 0;
                return new SignalOutputs.Output(level, side, 0, null, red ? SignalInputs.MAX : 0);
            });
            SignalOutputs.register(track.get(DETECTOR), (world, x, y, z) -> {
                Rail rail = Rail.at(world, x, y, z);
                return new SignalOutputs.Output(rail != null && rail.detects(world, pack(x, y, z)) ? SignalInputs.MAX : 0, null);
            });
        }
    }

    public static void start() {
        WagonFurniture.registerForMovement();
    }

    public static void systems(JavaPlugin plugin) {
        CarriageGrid.start(plugin);
        traffic = new RailTraffic();
        plugin.getChunkStoreRegistry().registerSystem(traffic);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(Rail.type, RailWorkshopCargo::breakDrops) {});
        CartWorks.start(plugin);
        WorldTicks.register(world -> {
            RailRiders.begin(world);
            try {
                RailRiders.of(world).trackside.tick(world);
                traffic.tick(world);
                GateTransit.tick(world);
                FlexRails.tick(world);
            } finally {
                RailRiders.finish(world);
            }
        });
    }

    @Nullable
    static Rail at(World world, long pos) {
        return Rail.at(world, x(pos), y(pos), z(pos));
    }

    static boolean loaded(World world, long pos) {
        return Blocks.sectionRef(world, x(pos), y(pos), z(pos)) != null;
    }

    static boolean intersects(World world, long lead, long mate, LongSet cells) {
        return intersects(world, lead == mate ? LongSet.of(lead) : LongSet.of(lead, mate), cells);
    }

    static boolean intersects(World world, LongSet own, LongSet cells) {
        return CouplerTakeup.intersects(world, own, cells) || traffic.intersects(world, own, cells);
    }

    /** A wall can close a platform just like open air. A missing section is never an end stop. */
    static boolean broken(World world, long pos) { return traffic != null && traffic.broken(world, pos); }

    static boolean endOfLine(World world, long pos) {
        var block = Blocks.type(world, x(pos), y(pos), z(pos));
        // A section can briefly have the saved block before its entity has joined the world.
        return block != null && Blocks.template(block, Rail.type) == null && at(world, pos) == null;
    }

    static void reindex(World world, long pos, Rail rail) {
        traffic.reindex(world, pos, rail);
        changed(world, pos, rail);
    }

    static void changed(World world, long pos, Rail rail) {
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        traffic.changed(world, pos, rail);
    }

    static boolean high(World world, long pos) {
        var post = at(world, pos);
        if (post != null && post.post != 0) return RailPost.powered(world, pos, post);
        if (SignalInputs.level(world, x(pos), y(pos), z(pos)) == 0) return false;
        if (post == null || !post.reportsRed()) return true;
        // Exclude the output face so the first wire cannot latch its own signal red.
        Direction output = TrackPath.at(world, pos).right();
        for (Direction side : Direction.ALL) {
            if (side != output && SignalInputs.level(world, x(pos), y(pos), z(pos), side) > 0) return true;
        }
        return false;
    }

    static boolean on(World world, long pos, Rail rail) {
        return rail.mode || high(world, pos);
    }

    private static void signal(World world, int x, int y, int z, int previous, int level) {
        Rail rail = Rail.at(world, x, y, z);
        if (rail != null && traffic != null) traffic.changed(world, pack(x, y, z), rail);
    }

    /** The right-side wire reports occupancy. A station comparator requires a train at rest. */
    static int stationLevel(World world, long pos, Rail rail) {
        if (!rail.occupied() || rail.phase() != 0) return 0;
        if (rail.parked()) return SignalInputs.MAX;
        if (rail.index() == 0) return rail.speed() == 0 ? SignalInputs.MAX : 0;
        var train = Train.find(world, pos, rail);
        return train != null && train.head().wagon().drive.speed() == 0 ? SignalInputs.MAX : 0;
    }

    @Nullable
    static SignalReadings.Reading read(World world, int x, int y, int z, SignalReadings.Kind kind) {
        Rail rail = Rail.at(world, x, y, z);
        if (rail == null) return null;
        return switch (kind) {
            case ACTIVITY -> {
                if (rail.controller())
                    yield new SignalReadings.Reading(kind, ControllerRail.level(world, pack(x, y, z)), 15);
                if (rail.kind() == STOP)
                    yield new SignalReadings.Reading(kind, stationLevel(world, pack(x, y, z), rail) > 0 ? 1 : 0, 1);
                long face = rail.post == 0 ? pack(x, y, z) : RailPost.post(pack(x, y, z), rail.post);
                boolean active = rail.kind() == SIGNAL ? Blocks.DEFAULT_STATE.equals(Blocks.state(world, x(face), y(face), z(face)))
                    : rail.occupied();
                yield new SignalReadings.Reading(kind, active ? 1 : 0, 1);
            }
            case ITEMS -> {
                var stack = rail.cargo();
                int limit = stack == null || stack.getItem() == null ? Wagon.LIMIT
                    : Math.clamp(stack.getItem().getMaxStack(), 1, Wagon.LIMIT);
                yield new SignalReadings.Reading(kind, stack == null ? 0 : stack.getQuantity(), limit);
            }
            default -> null;
        };
    }

    private static boolean diverted(World world, long pos, Rail rail) {
        return rail.car == null ? on(world, pos, rail) : rail.car.in.axis() != rail.car.out.axis();
    }

    private static String station(World world, long pos, Rail rail) {
        Wagon w = rail.car;
        if (w == null) return high(world, pos) ? "Waiting" : rail.mode ? "Unload" : "Load";
        if (w.parked || high(world, pos) || Train.NO_SUPPLY.equals(w.status)) return "Waiting";
        return w.status.isEmpty() ? "Active" : "Blocked";
    }

    static void refresh(World world, long pos) {
        Rail rail = at(world, pos);
        if (rail == null || rail.wreck()) return;
        String state = switch (rail.kind()) {
            case SWITCH -> rail.left() ? (diverted(world, pos, rail) ? "LeftTurn" : "Left")
                : (diverted(world, pos, rail) ? "Turn" : Blocks.DEFAULT_STATE);
            case CROSSING -> rail.flex() != null ? "Flex" : rail.junction() ? "Junction" : Blocks.DEFAULT_STATE;
            case DETECTOR -> rail.detects(world, pos) ? "Active" : Blocks.DEFAULT_STATE;
            case CONTROLLER -> ControllerRail.state(world, pos, rail);
            case POWERED -> on(world, pos, rail) ? "Active" : Blocks.DEFAULT_STATE;
            case STOP -> station(world, pos, rail);
            case SIGNAL -> RailDispatch.aspect(world, pos, rail);
            case ASSEMBLER -> CartWorks.state(world, pos, rail);
            default -> null;
        };
        if (rail.post != 0) {
            pos = RailPost.post(pos, rail.post);
            if (RailPost.linked(world, pos) != rail) return;
        }
        if (state == null || state.equals(Blocks.state(world, x(pos), y(pos), z(pos)))) return;
        if (Blocks.setState(world, x(pos), y(pos), z(pos), state) && (rail.kind() == SWITCH || rail.kind() == CROSSING)) {
            sound(world, pos, "Switch");
        }
    }

    static void sound(World world, long pos, String event) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_" + event, -1);
        if (index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, x(pos) + .5, y(pos) + .25, z(pos) + .5,
                world.getEntityStore().getStore());
        }
    }

    /** Bound the readout even on a long work train. Only the selected carriage is counted. */
    private static void inspectWorkshop(RailWorkshopCargo workshop, List<String> lines) {
        int slots = 0, used = 0;
        long volume = 0, liquid = 0;
        String sample = null, fluid = null;
        for (var hold : workshop.holds()) {
            if (hold.tank()) {
                volume += hold.capacity();
                if (hold.amount() == 0) continue;
                liquid += hold.amount();
                String name = FluidContainers.name(hold.fluid());
                fluid = fluid == null || fluid.equals(name) ? name : "Fluids";
            } else {
                slots += hold.slots();
                var items = hold.contents();
                used += items.size();
                if (sample == null && !items.isEmpty()) sample = Format.items(items.getFirst());
            }
        }
        if (slots > 0) lines.add("Mobile storage · " + used + " / " + slots + " stacks"
            + (sample == null ? "" : " · " + sample + (used > 1 ? " +" + (used - 1) + " stacks" : "")));
        if (volume > 0) lines.add((fluid == null ? "Mobile tank" : fluid) + " · " + Format.number(liquid)
            + " / " + Format.number(volume) + " mB");
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        Rail rail = Rail.at(world, x, y, z);
        long pos = pack(x, y, z);
        if (rail == null) {
            RailRiders.inspect(world, pos, null, lines);
            return;
        }
        TrackPath path = TrackPath.at(world, pos);
        String gauge = switch (rail.gauge()) {
            case STANDARD -> "Standard";
            case WIDE -> "Wide";
            default -> "Compact";
        };
        lines.add(gauge + (rail.flex() == null ? "" : rail.flex().angled() ? " · Diagonal" : " · Freeform") + " · " + switch (rail.kind()) {
            case STOP -> (rail.mode ? "Unload" : "Load") + " · Line " + rail.line()
                + " · Wait " + Format.number(rail.dwell() / 30f) + " s · Storage on either side or below";
            case SWITCH -> path.front().opposite() + " to " + (diverted(world, pos, rail) ? path.branch(rail) : path.front())
                + (rail.line() == 0 ? " · Manual or signal" : " · Divert line " + rail.line());
            case DETECTOR -> rail.detectorSetting() + " · Output " + (rail.detects(world, pos) ? 15 : 0);
            case CONTROLLER -> "Controller · " + ControllerRail.level(world, pos) + "/15 · "
                + ControllerRail.arrow(world, pos, rail) + " · Wrench to flip";
            case POWERED -> on(world, pos, rail) ? "Boost · up to " + com.hytaleinfinite.kinetic.KineticSettings.current().boostedRailSpeed() + " blocks/s" : "Brake · Apply signal or use F";
            case CROSSING -> rail.junction() ? "Junction · Steer left or right to turn · Schedules choose a route"
                : "Level crossing · trains continue straight · one train at a time";
            case CURVE -> path.front() + " to " + path.right();
            case RAMP -> "Ramp · Uphill " + path.front() + " · Downhill " + path.front().opposite();
            default -> path.front() + " to " + path.front().opposite();
        });
        Wagon w = rail.car;
        if (w == null) {
            if (rail.kind() == DETECTOR) lines.add("F with cargo, a canister or a filter card · Empty hand resets");
            lines.add("F with a wagon to place it · Crouch to park");
            if (rail.kind() == STOP) lines.add("F to swap load and unload · Crouch-F for delay · Wrench for line");
            if (rail.kind() == CROSSING) lines.add("Crouch-F with Paper · Set the angle of free track ends");
            if (rail.kind() == CROSSING) lines.add(rail.junction() ? "Crouch-F to allow straight routes only"
                : "Crouch-F to let trains turn from any approach");
            if (rail.kind() == SWITCH) lines.add("F to throw · Crouch-F for " + (rail.left() ? "right" : "left") + " branch · Wrench for line");
            return;
        }
        if (w.spacer) {
            lines.add("Reserved between wagons · Use the track under a wagon to control the train");
            if (!w.status.isEmpty()) lines.add(w.status);
            return;
        }
        String role = "Wagon";
        if (rail.coupled()) {
            if (w.index == 0) role = "Lead";
            else if (w.index == w.length - 1) role = "Tail";
        }
        String load = w.cargo == null ? w.workshop == null && w.mail.isEmpty() && w.chest == null ? " · Empty" : "" : " · " + Format.items(w.cargo);
        if (!w.mail.isEmpty()) load += " · " + w.mail.size() + " mail · Next "
            + com.hytaleinfinite.kinetic.freight.Parcel.destination(w.mail.getFirst());
        lines.add(role + " · Line " + w.line + " · " + w.out + load);
        if (w.workshop != null) inspectWorkshop(w.workshop, lines);
        if (w.link != 0) lines.add("Train · " + w.length + " track cells"
            + (w.buddy == 0 ? "" : (CartWorks.cart(w) ? " · Paired cart " : " · Paired bogie ") + Math.abs(w.buddy) + (w.buddy > 0 ? " behind" : " ahead")));
        if (w.body != null) {
            lines.add("Wagon body · " + w.body.parts().size()
                + " blocks · Park on straight track, then crouch and use Assembly Glue to restore");
        } else if (w.parked && w.buddy == 0 && w.fitting == null && rail.kind() != ASSEMBLER && rail.shape() != RAMP) {
            lines.add("Glue a build above the wagon, then use Assembly Glue on the rail to carry it");
        }
        boolean works = rail.kind() == ASSEMBLER || CartWorks.rolling(w);
        boolean seated = RailRiders.inspect(world, pos, w, lines);
        if (w.fuel > 0) lines.add("Fuel on this wagon · " + fuelLabel(rail.fuelDistance()));
        if (w.parked) lines.add("Crouch-F with charcoal to fuel · F alone loads it as freight");
        if (w.drive.speed() > 0) lines.add("Speed · " + Format.number((float) w.drive.speed()) + " blocks/s");
        if (w.parked && !w.assembly.isEmpty()) lines.add(w.assembly);
        if (!w.status.isEmpty()) lines.add(w.status);
        else if (w.parked) lines.add(works || seated ? "Parked" : "Parked · F to release");
        else if (w.dwell > 0) lines.add("Departure in " + Format.number(w.dwell / 30f) + " s");
        else if (!w.manual) lines.add(w.boost > 0 ? "Boosted" : "In service");
        if (!seated) {
            if (rail.kind() != ASSEMBLER) lines.add("F for brake · Crouch-F to collect · Wrench to reverse");
            if (!works && w.parked) {
                lines.add(rail.coupled() ? "Crouch-wrench to join at an end or split here"
                    : "Crouch-wrench to join a parked train or change line when alone");
            }
            if (w.parked && w.buddy == 0 && w.body == null) lines.add("Use a Seat or Train Controls here to fit it");
        }
    }
}
