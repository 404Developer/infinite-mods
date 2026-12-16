package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.rail.RailOrders.Result;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.ASSEMBLER;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** A straight track clamp transfers a paid, glued build between the world and one rolling frame. */
public final class CartWorks {
    public static final String BOGIE = "Kinetic_Train_Bogie";
    public static final String CART = "Kinetic_Workshop_Cart";
    public static final String ASSEMBLY_TRACK = "Kinetic_Cart_Assembler";

    private CartWorks() {}

    public static void setup(JavaPlugin plugin) {
        SignalInputs.register(ASSEMBLY_TRACK, CartWorks::signal);
        // These two interactive blocks have no persisted contents. A rider must leave before lifting.
        BlockMotion.registerRebuildable(RailSeat.SEAT);
        BlockMotion.registerRebuildable(RailSeat.CAB);
    }

    public static void start(JavaPlugin plugin) {
        Inspector.register(CartWorks::inspect);
    }

    static boolean frame(String id) {
        return WAGON.equals(id) || BOGIE.equals(id) || CART.equals(id);
    }

    static boolean rolling(Wagon wagon) {
        String id = wagon.frame.getItemId();
        return BOGIE.equals(id) || CART.equals(id);
    }

    static boolean occupied(Train train) {
        return RailRiders.occupied(train.world(), train.head().wagon())
            || train.tail() != null && RailRiders.occupied(train.world(), train.tail().wagon());
    }

    static String state(World world, long pos, Rail rail) {
        boolean clamped = rail.occupied() ? rail.parked() : !on(world, pos, rail);
        return clamped ? "On" : Blocks.DEFAULT_STATE;
    }

    /** Only a rising edge dispatches a parked cart. A sustained signal lets arriving trains pass. */
    private static void signal(World world, int x, int y, int z, int previous, int level) {
        long pos = pack(x, y, z);
        Rail rail = at(world, pos);
        if (rail == null || rail.kind() != ASSEMBLER) return;
        if (previous == 0 && level > 0 && !rail.mode && rail.parked()) {
            Train train = Train.find(world, pos, rail);
            if (train != null && stopped(train) && !occupied(train)) send(train, pos, rail);
        }
        changed(world, pos, rail);
    }

    private static boolean stopped(Train train) {
        return stopped(train.head().wagon()) && (train.tail() == null || stopped(train.tail().wagon()));
    }

    private static boolean stopped(Wagon car) {
        return car.parked && car.phase == 0 && !car.manual;
    }

    /** Keep a load on its original wagon if restoring the blocks cannot complete. */
    static boolean arrive(Train train) {
        var lead = train.head();
        var car = lead.wagon();
        if (car.dwell != Wagon.ARRIVING || on(train.world(), lead.pos(), lead.rail()) || RailRiders.driven(train)) {
            return false;
        }
        car.dwell = Wagon.SERVED;
        car.boost = 0;
        if (train.tail() != null) train.tail().wagon().boost = 0;
        train.brake(true);
        if (car.body != null && !occupied(train)) WagonBody.attach(train.world(), lead.pos(), true);
        sound(train.world(), lead.pos(), "Couple");
        return true;
    }

    /** F toggles a vacant clamp, unloads an assembled body for editing, or launches a finished build. */
    static Result operate(World world, long pos, Rail rail) {
        if (rail.car == null) {
            rail.mode = !rail.mode;
            changed(world, pos, rail);
            sound(world, pos, "Switch");
            return rail.mode ? Result.THROUGH_WORKS : Result.CLAMPED;
        }
        Train train = Train.find(world, pos, rail);
        if (train == null || !stopped(train) || occupied(train)) return Result.BUSY;
        if (rail.body() == null || on(world, pos, rail)) return send(train, pos, rail);
        if (WagonBody.attach(world, pos, true) <= 0) return Result.BLOCKED_WORKS;
        sound(world, pos, "Couple");
        return Result.UNFITTED;
    }

    private static Result send(Train train, long pos, Rail rail) {
        var world = train.world();
        var car = rail.car;
        if (incomplete(train.head()) || train.tail() != null && incomplete(train.tail())) {
            return Result.BLOCKED_WORKS;
        }
        boolean built = false;
        // Inspect just the selected rail. The other half always keeps its own independent manifest.
        if (!rail.mode && car.body == null && car.fitting == null) {
            var block = Blocks.type(world, x(pos), y(pos) + 1, z(pos));
            if (block != BlockType.EMPTY) {
                if (WagonBody.attach(world, pos, false) <= 0) return Result.BLOCKED_WORKS;
                built = true;
            }
        }
        if (train.head().rail().kind() == ASSEMBLER) train.head().wagon().dwell = Wagon.SERVED;
        train.brake(false);
        sound(world, pos, built ? "Couple" : "Depart");
        return built ? Result.FITTED : Result.RELEASED;
    }

    private static boolean incomplete(Train.Car car) {
        var body = car.wagon().body;
        return body != null && body.standing != 0;
    }

    static boolean canCouple(Train train, long behind) {
        if (train.tail() != null || !stopped(train) || occupied(train)) return false;
        var lead = train.head();
        var wagon = lead.wagon();
        if (wagon.body == null) return true;
        if (wagon.body.standing != 0 || wagon.in != wagon.out.opposite()) return false;
        int turn = wagon.body.turns(wagon.out);
        for (var part : wagon.body.parts()) {
            long p = part.at(lead.pos(), turn);
            if (part.dy() == 1 && x(p) == x(behind) && z(p) == z(behind)) return false;
        }
        return true;
    }

    /** Join two paid frames already standing on the line, without moving either through an inventory. */
    static boolean join(Train train) {
        var front = train.head();
        var lead = front.wagon();
        if (train.tail() != null || !rolling(lead) || lead.in != lead.out.opposite()) return false;
        long behind = offset(front.pos(), lead.in);
        var world = train.world();
        var other = at(world, behind);
        if (other == null || other.car == null || !canCouple(train, behind)) return false;
        var rear = other.car;
        if (rear.link != 0 || !stopped(rear) || rear.in != rear.out.opposite() || rear.out.axis() != lead.out.axis()
            || lead.schedule != null && rear.schedule != null || RailRiders.occupied(world, rear)
            || TrackPath.reserved(world, behind, front.pos()) || TrackPath.reserved(world, front.pos(), behind)) return false;
        var back = Train.find(world, behind, other);
        if (back == null || !canCouple(back, front.pos())) return false;
        if (rear.out != lead.out) rear.reverse();
        if (rear.schedule != null) {
            lead.schedule = rear.schedule;
            rear.schedule = null;
        }
        rear.line = lead.line;
        lead.link = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        rear.link = -lead.link;
        lead.retry = 0;
        lead.dwell = Wagon.ARRIVING;
        lead.status = rear.status = "";
        front.save(world);
        back.head().save(world);
        sound(world, front.pos(), "Couple");
        return true;
    }

    /** Keep each chassis, body, fitting and cargo in place. The active timetable stays on the lead. */
    static boolean separate(Train train) {
        if (train.tail() == null || !stopped(train) || occupied(train)) return false;
        var lead = train.head().wagon();
        var rear = train.tail().wagon();
        if (!rolling(lead) && !rolling(rear)) return false;
        lead.link = rear.link = 0;
        lead.dwell = rear.dwell = Wagon.ARRIVING;
        lead.retry = rear.retry = lead.boost = rear.boost = 0;
        train.brake(true);
        sound(train.world(), train.head().pos(), "Couple");
        return true;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var rail = Rail.at(world, x, y, z);
        if (rail == null) return;
        if (rail.kind() == ASSEMBLER) {
            long pos = pack(x, y, z);
            if (!rail.occupied()) {
                lines.add(rail.mode ? "Through track · F to enable assembly"
                    : high(world, pos) ? "Powered · Trains pass through" : "Ready to receive · F to bypass");
                lines.add("Use a workshop cart or bogie here, then glue a build above it");
            } else if (rail.parked()) {
                lines.add(rail.body() != null && !on(world, pos, rail) ? "F to set down the build for editing"
                    : rail.mode || rail.fitting() != null ? "F to dispatch" : "F or a signal pulse to assemble and dispatch");
            }
        }
        if (rail.car == null || !rolling(rail.car)) return;
        lines.add((BOGIE.equals(rail.car.frame.getItemId()) ? "Train bogie" : "Workshop cart")
            + " · " + (rail.body() == null ? "Build up to 5 × 5 × 4 above" : rail.body().parts().size() + " of 32 blocks"));
        if (rail.parked()) lines.add(rail.coupled() ? "Crouch with wrench to uncouple both frames"
            : "Crouch with wrench to link the parked frame behind");
    }
}
