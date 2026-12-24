package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.rail.RailOrders.Result;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.ASSEMBLER;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** A straight track clamp transfers a paid, glued build between the world and one or two bogies. */
public final class CartWorks {
    public static final String CASING = "Kinetic_Train_Casing";
    public static final String BOGIE = "Kinetic_Train_Bogie";
    private static final String STANDARD = "Kinetic_Standard_Train_Bogie";
    private static final String WIDE = "Kinetic_Wide_Train_Bogie";
    private static final String LONG_STANDARD = "Kinetic_Standard_Long_Bogie";
    private static final String LONG_WIDE = "Kinetic_Wide_Long_Bogie";
    public static final String CART = "Kinetic_Workshop_Cart";
    public static final String CHEST = "Kinetic_Chest_Cart";
    public static final String FURNACE = "Kinetic_Furnace_Cart";
    public static final String ASSEMBLY_TRACK = "Kinetic_Cart_Assembler";

    public enum Program {
        CLAMP("Receive and launch", Result.CLAMPED),
        BOOST("Powered launch", Result.WORKS_BOOST),
        EXCHANGE("Detector exchange", Result.WORKS_EXCHANGE),
        RELEASE("Powered unloading", Result.WORKS_RELEASE),
        SPEED("Speed controller", Result.WORKS_SPEED);

        final String label;
        final Result message;
        Program(String label, Result message) {
            this.label = label;
            this.message = message;
        }

        public String label() { return label; }

        static Program read(int index) {
            return index >= 0 && index < values().length ? values()[index] : CLAMP;
        }
    }

    private CartWorks() {}

    private static Runnable unregisterOutlet;
    private static Runnable unregisterHand;

    private static final class LoadFrame implements MachineUse.Handler {
        @Override public MachineUse.Offer preview(MachineUse.Site site) {
            var world = site.world();
            var rail = at(world, site.position());
            if (rail == null || rail.occupied() || rail.wreck() || rail.derailed()
                    || !matches(site.supply().getItemId(), rail.gauge())
                    || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                    || !RollingCouplers.level(world, site.position(), rail)) return null;
            return new MachineUse.Offer("park", "Park one frame on the track", MachineUse.Cost.CONSUME, null);
        }

        @Override public boolean use(MachineUse.Site site, MachineUse.Offer offer, UUID builder) {
            var unit = new SimpleItemContainer((short) 1);
            unit.setItemStackForSlot((short) 0, site.supply());
            return RailOrders.use(site.world(), site.x(), site.y(), site.z(), unit, (short) 0, true) == Result.PARKED;
        }
    }

    public static void shutdown() {
        if (unregisterOutlet != null) unregisterOutlet.run();
        unregisterOutlet = null;
        if (unregisterHand != null) unregisterHand.run();
        unregisterHand = null;
    }

    public static void setup(JavaPlugin plugin) {
        shutdown();
        unregisterHand = MachineUse.register("kinetic:cart", MachineUse.Trigger.ITEM,
            Set.of(CART, FURNACE, CHEST, "Rail_Kart", PackedCart.ID, WAGON, BOGIE, STANDARD, WIDE, LONG_STANDARD, LONG_WIDE),
            new LoadFrame());
        unregisterOutlet = DispensedItems.register((world, dest, front, inventory, slot, stack) -> {
            if (!PackedCart.ID.equals(stack.getItemId()) && !frame(stack.getItemId())) return DispensedItems.Result.PASS;
            var rail = at(world, dest);
            if (rail == null) return DispensedItems.Result.PASS;
            if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || rail.occupied()
                || !RollingCouplers.level(world, dest, rail)) return DispensedItems.Result.BLOCKED;
            return RailOrders.use(world, x(dest), y(dest), z(dest), inventory, slot, true) == Result.PARKED
                ? DispensedItems.Result.USED : DispensedItems.Result.BLOCKED;
        });
        for (var track : TRACKS) {
            SignalInputs.register(track.get(ASSEMBLER), CartWorks::signal);
            SignalOutputs.register(track.get(ASSEMBLER), (world, x, y, z) -> {
                var rail = Rail.at(world, x, y, z);
                if (rail != null && rail.controller()) {
                    return new SignalOutputs.Output(0, null, 0, null, ControllerRail.level(world, pack(x, y, z)));
                }
                return new SignalOutputs.Output(rail != null && rail.works == Program.EXCHANGE
                    && !rail.mode && rail.occupied() ? SignalInputs.MAX : 0, null);
            });
        }
        // These two interactive blocks have no persisted contents. A rider must leave before lifting.
        RailSeat.CHAIRS.forEach(BlockMotion::registerRebuildable);
        BlockMotion.registerRebuildable(RailSeat.CAB);
        BlockMotion.registerFloorFitting("Rail", NativeRail::carry);
    }

    public static void start(JavaPlugin plugin) {
        Inspector.register(CartWorks::inspect);
    }

    /** Maximum distance between the nearest rail cells occupied by two parked frames before the hook pulls the far car alongside. */
    public static int couplingRange(int gauge) {
        return switch (gauge) {
            case Rail.COMPACT, Rail.STANDARD, Rail.WIDE -> 5;
            default -> throw new IllegalArgumentException("Unknown track gauge");
        };
    }

    /** A local empty-hand interaction can transfer a stopped native cart into a compact assembly clamp. */
    public static boolean receive(World world, long pos, PlayerRef player) {
        return NativeRail.receive(world, pos, player);
    }

    public static int cartCouplingRange() {
        return KineticSettings.current().cartCouplingRange();
    }

    static boolean cart(Wagon wagon) {
        return !wagon.spacer && cart(wagon.frame.getItemId());
    }

    static boolean cart(String id) {
        return CART.equals(id) || CHEST.equals(id) || FURNACE.equals(id) || "Rail_Kart".equals(id);
    }

    public static String bogie(int gauge) {
        return bogie(gauge, false);
    }

    public static String bogie(int gauge, boolean large) {
        return switch (gauge) {
            case Rail.COMPACT -> BOGIE;
            case Rail.STANDARD -> large ? LONG_STANDARD : STANDARD;
            case Rail.WIDE -> large ? LONG_WIDE : WIDE;
            default -> throw new IllegalArgumentException("Unknown track gauge");
        };
    }

    static boolean isBogie(String id) {
        return BOGIE.equals(id) || STANDARD.equals(id) || WIDE.equals(id) || longBogie(id);
    }

    static boolean longBogie(String id) {
        return LONG_STANDARD.equals(id) || LONG_WIDE.equals(id);
    }

    static boolean matches(String id, int gauge) {
        return !isBogie(id) || bogie(gauge, longBogie(id)).equals(id);
    }

    /** A long frame occupies one additional rail on each side of its pivot. */
    static int pitch(Wagon first, Wagon second) {
        return 1 + (first.extended ? 1 : 0) + (second.extended ? 1 : 0);
    }

    static boolean frame(String id) {
        return WAGON.equals(id) || isBogie(id) || cart(id);
    }

    static boolean rolling(Wagon wagon) {
        if (wagon.spacer) return false;
        String id = wagon.frame.getItemId();
        return isBogie(id) || cart(id);
    }

    static boolean occupied(Train train) {
        for (var car : train.cars()) {
            if (!car.wagon().spacer && RailRiders.occupied(train.world(), car.wagon())) return true;
        }
        return false;
    }

    static String state(World world, long pos, Rail rail) {
        boolean clamped = rail.occupied() ? rail.parked() : !on(world, pos, rail);
        return clamped ? "On" : Blocks.DEFAULT_STATE;
    }

    static Result program(World world, long pos, Rail rail) {
        if (!configure(world, pos, Program.read(rail.works.ordinal() + 1), false)) return Result.BUSY;
        sound(world, pos, "Switch");
        return rail.works.message;
    }

    /** Never retune an occupied or reserved section from a saved preset. */
    public static boolean configure(World world, long pos, Program program, boolean through) {
        if (!world.isInThread() || program == null) return false;
        var rail = at(world, pos);
        if (rail == null || rail.kind() != ASSEMBLER || rail.occupied()
            || TrackPath.reserved(world, pos, pos) || RailSections.claimed(world, pos, null)) return false;
        rail.works = program;
        rail.mode = through;
        changed(world, pos, rail);
        return true;
    }

    /** A detector's own occupancy signal must never relaunch a parked train. */
    private static void signal(World world, int x, int y, int z, int previous, int level) {
        long pos = pack(x, y, z);
        Rail rail = at(world, pos);
        if (rail == null || rail.kind() != ASSEMBLER) return;
        if (previous == 0 && level > 0 && !rail.mode && rail.parked() && !rail.spacer()) {
            Train train = Train.find(world, pos, rail);
            if (train != null && stopped(train) && !occupied(train)) {
                if (rail.works == Program.RELEASE) {
                    if (fitted(rail.car)) unload(train, pos, rail);
                } else if (rail.works != Program.EXCHANGE) send(train, pos, rail);
            }
        }
        changed(world, pos, rail);
    }

    static boolean stopped(Train train) {
        if (CouplerTakeup.active(train)) return false;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (!wagon.parked || wagon.phase != 0 || wagon.manual) return false;
        }
        return true;
    }

    static boolean complete(Train train) {
        for (var car : train.cars()) {
            var body = car.wagon().body;
            if (body != null && body.standing != 0) return false;
        }
        return true;
    }

    private static boolean fitted(Wagon car) {
        return car.body != null || car.buddy != 0;
    }

    /** Keep a load on its original wagon if restoring the blocks cannot complete. */
    static boolean arrive(Train train) {
        var lead = train.head();
        var car = lead.wagon();
        var rail = lead.rail();
        if (car.dwell != Wagon.ARRIVING || rail.mode || RailRiders.driven(train)) return false;
        boolean powered = rail.controller() ? ControllerRail.level(train.world(), lead.pos()) > 0
            : high(train.world(), lead.pos());
        boolean exchange = rail.works == Program.EXCHANGE;
        if (rail.works == Program.CLAMP && powered || rail.works == Program.RELEASE && !powered) return false;
        boolean launch = powered && (rail.works == Program.BOOST || rail.works == Program.SPEED);
        car.dwell = Wagon.SERVED;
        if ((launch || exchange && !fitted(car)) && !occupied(train)) {
            train.brake(true);
            send(train, lead.pos(), rail);
            return true;
        }
        for (var member : train.cars()) member.wagon().boost = 0;
        train.brake(true);
        if (fitted(car) && !occupied(train)) unload(train, lead.pos(), rail);
        sound(train.world(), lead.pos(), "Couple");
        return true;
    }

    /** A successful delivery must not go through send(), which would pick up the same load again. */
    private static void unload(Train train, long pos, Rail rail) {
        var world = train.world();
        if (WagonBody.attach(world, pos, true) <= 0) return;
        if (rail.works != Program.EXCHANGE && (!cart(rail.car)
                || rail.works != Program.CLAMP && rail.works != Program.RELEASE
                || !TrackPath.connects(world, pos, rail.car.out))) return;
        // Setting down a paired deck may split the formation. Only the remaining lead continues.
        var onward = Train.find(world, pos, rail);
        if (onward == null || onward.head().pos() != pos) return;
        onward.head().wagon().dwell = Wagon.SERVED;
        onward.brake(false);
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
        if (rail.spacer() || train == null || !stopped(train) || occupied(train)) return Result.BUSY;
        if (!fitted(rail.car) || on(world, pos, rail)) return send(train, pos, rail);
        if (WagonBody.attach(world, pos, true) <= 0) return Result.BLOCKED_WORKS;
        sound(world, pos, "Couple");
        return Result.UNFITTED;
    }

    private static Result send(Train train, long pos, Rail rail) {
        var world = train.world();
        var car = rail.car;
        if (!complete(train)) return Result.BLOCKED_WORKS;
        boolean built = false;
        if (!rail.mode && !fitted(car) && car.fitting == null) {
            var block = Blocks.type(world, x(pos), y(pos) + 1, z(pos));
            if (block != BlockType.EMPTY) {
                if (WagonBody.attach(world, pos, false) <= 0) return Result.BLOCKED_WORKS;
                // The lift may have joined another train at either end. Dispatch the new formation.
                train = Train.find(world, pos, rail);
                if (train == null) return Result.BLOCKED_WORKS;
                built = true;
            }
        }
        if (train.head().rail().kind() == ASSEMBLER) train.head().wagon().dwell = Wagon.SERVED;
        if (!rail.mode && rail.works == Program.BOOST) {
            for (var member : train.cars()) member.wagon().boost = Wagon.BOOST;
        }
        train.brake(false);
        sound(world, pos, built ? "Couple" : "Depart");
        return built ? Result.FITTED : Result.RELEASED;
    }

    static int attach(World world, long pos, boolean release) {
        return CarriageAssembly.attach(world, pos, release);
    }

    static boolean canCouple(Train train, long target) {
        return RollingCouplers.canExtend(train, target);
    }

    /** Try a nearby parked car without applying the wrench's separate line-selection action. */
    public static Result couple(World world, long pos) {
        if (!world.isInThread()) return Result.BUSY;
        Rail rail = at(world, pos);
        if (rail == null || rail.car == null || rail.spacer()) return Result.NO_ROOM;
        Train train = Train.find(world, pos, rail);
        if (train == null || !stopped(train) || occupied(train)) return Result.BUSY;
        if (!complete(train)) {
            rail.car.assembly = "Finish setting down the interrupted build first";
            return Result.BLOCKED_WORKS;
        }
        Result result = RollingCouplers.couple(train, pos);
        if (result == Result.COUPLED) {
            rail.car.assembly = "";
            sound(world, pos, "Couple");
        } else if (result == Result.BLOCKED_WORKS) {
            rail.car.assembly = "Clear the track and decks for the hook · Align free ends · One timetable per train";
        }
        return result;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var rail = Rail.at(world, x, y, z);
        if (rail == null) return;
        if (rail.spacer()) {
            if (rail.parked()) lines.add("Reserved by the train · Aim at a bogie or the drawbar");
            return;
        }
        if (rail.kind() == ASSEMBLER) {
            long pos = pack(x, y, z);
            lines.add(rail.works.label + (rail.occupied() ? "" : " · Crouch-F with Paper to change"));
            if (!rail.occupied()) {
                lines.add(rail.mode ? "Through track · F to enable assembly" : switch (rail.works) {
                    case EXCHANGE -> "Swap a glued build on arrival · Output while occupied";
                    case BOOST -> "Power to assemble and boost · Off to receive";
                    case RELEASE -> "Power to unload · Empty carts continue · Off to pass";
                    case SPEED -> "Signal sets speed · " + ControllerRail.level(world, pos) + "/15 · Off to receive";
                    case CLAMP -> high(world, pos) ? "Powered · Trains pass through" : "Unload and roll on · F to bypass";
                });
                lines.add("Build on one frame or span two bogies or two coupled carts");
                lines.add("Up to " + Train.frameLimit() + " frames across " + Train.lengthLimit() + " rails");
            } else if (rail.parked()) {
                if (!RailSeat.in(rail.car).isEmpty()) {
                    // F belongs to the seat here, even while the clamp is closed.
                    if (rail.body() != null) lines.add("Crouch and use Assembly Glue here to set down the build");
                    if (!rail.mode && rail.works != Program.EXCHANGE && rail.works != Program.RELEASE) lines.add("Pulse to dispatch with the seats empty");
                } else {
                    lines.add(fitted(rail.car) && !on(world, pos, rail) ? "F to set down the build for editing"
                        : rail.mode || fitted(rail.car) ? "F to dispatch"
                        : rail.works == Program.EXCHANGE || rail.works == Program.RELEASE ? "F to assemble and dispatch"
                        : "F or a signal pulse to assemble and dispatch");
                }
            }
        }
        var car = rail.car;
        if (car == null) return;
        boolean end = car.index == 0 || car.index == car.length - 1;
        if (car.parked && end) {
            lines.add(cart(car) ? "Join Workshop Carts up to " + cartCouplingRange() + " blocks apart · crouch-wrench"
                : "Up to 4 empty rails between frames · Use a glued deck to keep a gap");
        }
        if (!rolling(car)) return;
        boolean bogie = isBogie(car.frame.getItemId());
        String size = rail.wide() ? "Wide" : rail.broad() ? "Standard" : "Compact";
        if (rail.broad()) size = (car.extended ? "Long " : "Short ") + size;
        String kind = CHEST.equals(car.frame.getItemId()) ? "Chest Cart"
            : FURNACE.equals(car.frame.getItemId()) ? "Furnace Cart" : "Workshop Cart";
        lines.add((bogie ? size + " Bogie" : kind)
            + (fitted(car) || car.fitting != null ? "" : " · Up to " + WagonBody.LIMIT + " glued blocks"));
        if (car.chest != null) {
            lines.add("Supply chest · " + car.chest.contents().size() + " / 27 stacks · F to fill");
            if (car.parked) lines.add("Crouch-F with freight for the station slot");
        }
        if (FURNACE.equals(car.frame.getItemId())) {
            lines.add((KineticSettings.current().furnaceCartOtherFuels() ? "Fuel" : "Plain Charcoal")
                + " · Own freight first, then onboard storage");
        }
        if (cart(car)) {
            String turning = switch (car.turnMode) {
                case Wagon.PAUSE -> "Pause tools on turns";
                case Wagon.LOCK -> "Lock build direction";
                default -> "Rotate with track";
            };
            lines.add(turning + (car.parked && car.body == null ? " · Crouch-use Paper to change" : ""));
        }
        if (!car.parked) return;
        if (car.length == 1) lines.add("Crouch and left-click the rail with a wrench to pack the cart");
        if (bogie && !fitted(car) && car.fitting == null) {
            lines.add("Span two bogies with one glued deck on level straight track to pair them");
        }
        Train.Car mate = car.buddy == 0 ? null : Train.buddy(world, pack(x, y, z), car);
        if (cart(car) && mate != null) {
            lines.add("Shared deck · Set it down with Assembly Glue before separating the carts");
        } else if (mate != null && Math.abs(car.buddy) > pitch(car, mate.wagon())) {
            lines.add("Shared deck · Set the deck down with Assembly Glue to separate the bogies");
        } else if (car.buddy != 0) {
            lines.add(car.bodyCoupled ? "Drawbar fitted · Crouch-wrench to remove it before setting down the deck"
                : "Shared deck · Crouch-wrench to keep the bogies coupled after set-down");
        } else if (end) {
            lines.add("Crouch-wrench to pull in the nearest car" + (car.link == 0 ? "" : " or split at this end"));
        } else {
            lines.add("Crouch-wrench to split behind this wagon");
        }
    }
}
