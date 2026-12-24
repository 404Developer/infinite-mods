package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.DroneStation.Status;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.transmission.LinkTool.Result;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transmission.TransmissionPole;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two electrically isolated yards and a spare route for flights interrupted at either end. */
final class GridLinkTests {
    private static final String FRAME = "Circuitry_Machine_Frame";
    static final String BATTERY = "Circuitry_Battery";
    static final String IRON = "Ingredient_Bar_Iron";
    static final String STONE = "Rock_Stone";
    static final String DRONE = "Circuitry_Cargo_Drone";
    static final String ROTOR = "Circuitry_Drone_Rotor";
    private static final String WIRE = "Circuitry_Transmission_Span_";
    private static final UUID ALICE = new UUID(16, 1);
    private static final UUID BOB = new UUID(16, 2);
    private static final int LINE = 3;
    private static final int MAIN = 10;
    private static final int SPARE = 17;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final Lane line, route;
    private List<Integer> wireIds;
    private float interrupted;

    GridLinkTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        line = new Lane(world, x, y, z + LINE);
        route = new Lane(world, x, y, z + SPARE);
    }

    int schedule() {
        new UpgradeReserveTests(test, world, x, y + 8, z + 13).schedule();
        new DirectDispatchTests(test, world, x, y + 8, z + 5).schedule();
        int requested = new PowerRequestTests(test, world, x + 2, y + 8, z + 23).schedule();
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(13, this::assemble);
        test.step(24, this::sealed);
        int t = 3 * world.getTps() + 58;
        test.step(t, this::connect);
        int flight = new DroneBayTests(test, world, x, y, z + MAIN).schedule(t);

        test.step(t + 6, this::cold);
        test.step(t + 12, this::charged);
        test.step(t + 22, this::powered);
        test.step(t + 29, this::split);
        test.step(t + 36, this::isolated);
        test.step(t + 44, this::closeLoop);
        test.step(t + 56, this::clearLoop);
        test.step(t + 64, this::lastUnit);
        test.step(t + 72, this::brokenSpan);
        int restored = t + 3 * world.getTps() + 100;
        test.step(restored, this::repairedSpan);
        test.step(restored + 10, this::removeRelay);
        test.step(restored + 17, this::abandoned);

        int spare = t + DroneBayTests.stowTicks(world) + 12;
        test.step(spare, this::interrupt);
        test.step(spare + 7, this::suspended);
        test.step(spare + 14, this::rebuild);
        // Each rebuild waits for actual progress, allowing a complete fit and unfold plus two display ticks.
        int rebound = spare + 14 + rebuildTimeout() + 2;
        int redirected = rebound + 7 + 8 + DroneBayTests.stowTicks(world) + 12;
        int scattered = redirected + 8 + rebuildTimeout() + 2 + 12;
        return Math.max(requested, Math.max(Math.max(restored + 18, flight), scattered + 4));
    }

    private long pos(int dx, int dz) { return BlockPos.pack(x + dx, y, z + dz); }
    private void put(int dx, int dy, int dz, String id) { test.place(x + dx, y + dy, z + dz, id, UP); }
    private DroneStation pad(int dx, int dz) { return Transmission.at(world, x + dx, y, z + dz); }
    private DroneStation a() { return pad(4, MAIN); }
    private DroneStation spare() { return pad(4, SPARE); }
    private TransmissionPole tower(int dx) { return Transmission.poleAt(world, x + dx, y, z + LINE); }

    private void clear() {
        for (int dx = 0; dx <= 27; dx++) {
            for (int dz = 0; dz <= 19; dz++) {
                for (int dy = 2; dy >= -1; dy--) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void display(String id) {
        Item asset = Item.getAssetMap().getAsset(id);
        test.expect(asset != null && id.equals(asset.getId()) && asset.isVariant() && !asset.hasBlockType()
            && asset.getModel() != null && asset.getTexture() != null, "hidden display mesh and material for " + id);
    }

    private void build() {
        display(DRONE);
        display(ROTOR);
        for (int length = 1; length <= 64; length *= 2) {
            display(WIRE + length);
            display(WIRE + length + "_Live");
        }
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 28, y + 6, z + 20),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
        for (int dx : new int[]{3, 13, 19}) {
            put(dx, 0, LINE, Transmission.POLE);
        }
        put(24, 0, LINE, Transmission.TERMINAL);
        put(24, 0, LINE + 1, "Circuitry_Cable");
        put(24, 0, LINE + 2, BATTERY);
        put(13, -1, LINE + 1, STONE);
        put(13, 0, LINE + 1, "Signals_Lever");
        for (int dx : new int[]{4, 22}) {
            put(dx, 0, MAIN, Transmission.STATION);
        }
        put(4, -1, MAIN + 1, STONE);
        put(4, 0, MAIN + 1, "Signals_Lever");
        for (int dx : new int[]{4, 15, 23}) {
            put(dx, 0, SPARE, Transmission.STATION);
        }
        for (int dx = 2; dx <= 6; dx++) {
            for (int dz = 15; dz <= 19; dz++) {
                put(dx, -1, dz, STONE);
            }
        }
    }

    private void fill(int dx, int dz, int count) {
        var sites = Assemblies.of(world).missing(x + dx, y, z + dz);
        test.expect(sites.size() == count && sites.stream().allMatch(s -> s.clear() && FRAME.equals(s.part())),
            "show " + count + " available core positions at " + dx + ", " + dz);
        for (var site : sites) {
            long p = site.pos();
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), FRAME, UP);
        }
    }

    private void assemble() {
        for (int dx : new int[]{3, 13, 19}) {
            fill(dx, LINE, 2);
        }
        for (int dx : new int[]{4, 22}) {
            fill(dx, MAIN, 11);
        }
        for (int dx : new int[]{4, 15, 23}) {
            fill(dx, SPARE, 11);
        }
    }

    private void sealed() {
        test.expect(!Transmission.link(world, pos(4, MAIN), pos(22, MAIN))
            && ItemLookup.find(world, x + 4, y, z + MAIN, UP) == null
            && EnergyLookup.find(world, x + 3, y, z + LINE, DOWN) == null, "closed sockets while fitting");
    }

    private void connect() {
        test.expect(a() == pad(4, MAIN - 1) && tower(3) == tower(2) && tower(24).terminal(),
            "a built frame resolves to the right socket");
        test.expect(LinkTool.use(world, ALICE, pos(2, LINE), false) == Result.SELECTED
            && LinkTool.use(world, BOB, pos(4, MAIN - 1), false) == Result.SELECTED
            && LinkTool.use(world, ALICE, pos(13, LINE), false) == Result.LINKED
            && LinkTool.use(world, BOB, pos(22, MAIN), false) == Result.LINKED,
            "two players can select different networks in interleaved order");
        test.expect(Transmission.link(world, pos(13, LINE), pos(24, LINE))
            && !Transmission.link(world, pos(3, LINE), pos(24, LINE))
            && !Transmission.link(world, pos(3, LINE), pos(22, MAIN))
            && !Transmission.link(world, pos(3, LINE), pos(3, LINE)), "terminals take one line and incompatible sockets reject links");
        test.expect(!Transmission.link(world, pos(3, LINE), pos(100_003, LINE))
            && !Transmission.link(world, pos(4, MAIN), pos(404, MAIN)),
            "a distant or unavailable target cannot open a connection");
        var relay = tower(13);
        var restored = TransmissionPole.CODEC.decode(TransmissionPole.CODEC.encode(relay, new ExtraInfo()), new ExtraInfo());
        test.expect(restored.links() == 2 && relay.clone().links() == 2 && !restored.terminal(), "relay stores both link identities");
        test.expect(Transmission.link(world, pos(4, SPARE), pos(15, SPARE))
            && Transmission.link(world, pos(4, SPARE), pos(23, SPARE)) && spare().routes() == 2
            && Transmission.link(world, pos(4, SPARE), pos(23, SPARE)) && spare().routes() == 1,
            "add and remove one route without disturbing the other");
        test.expect(spare().insert(6_000, false) == 6_000
            && spare().port(UP).insert(new ItemStack(IRON, 7), false) == 7, "load a powered route before the hangars have closed");
    }

    private long charge() {
        return EnergyLookup.find(world, x + 24, y, z + LINE + 2, null).getAmount();
    }

    private boolean state(int dx, String state) {
        return state.equals(Blocks.state(world, x + dx, y, z + LINE));
    }

    private boolean activity(int dx, int level) {
        return SignalReadings.read(world, x + dx, y, z + LINE, SignalReadings.Kind.ACTIVITY).level() == level;
    }

    /** The two paths must actually be drawn, with no stale segments from a prior power state. */
    private void spans(boolean live) {
        var wires = line.parts(WIRE);
        var ids = wires.stream().map(Part::id).sorted().toList();
        if (wireIds == null) {
            wireIds = ids;
        }
        test.expect(ids.equals(wireIds) && wires.stream().anyMatch(w -> w.x() < x + 10)
            && wires.stream().anyMatch(w -> w.x() > x + 19)
            && wires.stream().allMatch(w -> w.item().endsWith("_Live") == live),
            "both spans keep their network IDs and show only " + (live ? "live" : "cold") + " wires");
    }

    private void cold() {
        test.expect(tower(3).networkSize() == 3 && tower(13).connected() == 2 && !tower(19).linked()
            && state(19, "Built") && charge() == 0, "a fresh line leaves the fourth pole disconnected");
        for (int dx : new int[]{3, 13, 24}) {
            var pole = tower(dx);
            test.expect(pole.linked() && !pole.energized() && !pole.working() && activity(dx, 0) && state(dx, "Linked"),
                "cold link light without activity at " + dx);
        }
        spans(false);
        test.expect(BlockSides.setEnergy(world, x + 24, y, z + LINE, SOUTH, SideMode.OFF),
            "block export while testing stored power");
        var source = EnergyLookup.find(world, x + 2, y, z + LINE, DOWN);
        test.expect(source.insert(Long.MAX_VALUE, true) == 5_000_000 && source.getAmount() == 0
            && source.insert(537, false) == 537 && source.extract(1, false) == 0, "the pole imports through its left frame");
        test.expect(spare().getAmount() == 6_000 && !spare().carrying() && spare().contents().size() == 1,
            "an otherwise ready flight waits for both hangars before paying");
    }

    private void charged() {
        for (int dx : new int[]{3, 13, 24}) {
            var pole = tower(dx);
            test.expect(pole.energized() && !pole.working() && pole.delivered() == 0 && pole.getAmount() == 179
                && pole.networkEnergy() == 537 && state(dx, "Charged") && activity(dx, 0),
                "stored power lights the line without claiming delivery at " + dx);
        }
        spans(true);
        var relay = tower(13);
        var restored = TransmissionPole.CODEC.decode(TransmissionPole.CODEC.encode(relay, new ExtraInfo()), new ExtraInfo());
        test.expect(charge() == 0 && restored.getAmount() == 179 && restored.links() == 2 && !restored.working()
            && restored.connected() == 0 && !restored.linked() && relay.clone().getAmount() == 179,
            "reload keeps the saved share and link identities without inventing active peers");
        test.expect(BlockSides.setEnergy(world, x + 24, y, z + LINE, SOUTH, SideMode.EXPORT), "enable the terminal outlet");
        test.when(() -> tower(13).working(), 5, this::transferring);
    }

    private void transferring() {
        for (int dx : new int[]{3, 13, 24}) {
            var pole = tower(dx);
            test.expect(pole.energized() && pole.working() && pole.delivered() > 0 && state(dx, "Working") && activity(dx, 15),
                "power in motion lights the line and the activity reader together at " + dx);
        }
        spans(true);
    }

    private void powered() {
        test.expect(charge() == 537 && tower(3).networkSize() == 3 && tower(13).connected() == 2
            && !tower(13).energized() && !tower(24).working() && state(13, "Linked") && state(24, "Linked"),
            "a rendered two-span line feeds an ordinary cable and battery and goes cold when empty");
        spans(false);
        test.expect(Inspector.inspect(world, x + 13, y, z + LINE).stream().anyMatch(s -> s.contains("3 sites")),
            "the Probe lists the loaded network");
        test.expect(LeverInteraction.use(world, x + 13, y, z + LINE + 1), "open the relay breaker");
    }

    private void split() {
        test.expect(tower(3).networkSize() == 1 && tower(3).connected() == 0 && tower(3).linked()
            && tower(13).linked() && tower(13).paused() && state(13, "Paused") && tower(3).insert(1_001, false) == 1_001,
            "a signalled relay splits its line without losing either physical link");
        test.expect(tower(19).insert(1, false) == 1, "charge the isolated junction");
    }

    private void isolated() {
        test.expect(tower(3).getAmount() == 1_001 && charge() == 537 && tower(3).energized()
            && state(3, "ChargedSolo") && state(24, "Linked") && !tower(13).energized() && !tower(24).energized(),
            "no power slips across a paused relay");
        spans(false);
        test.expect(!tower(19).linked() && state(19, "ChargedSolo") && tower(19).energized()
            && !tower(19).working() && tower(19).extract(1, false) == 1, "an isolated charge has its own lamp");
        test.expect(LeverInteraction.use(world, x + 13, y, z + LINE + 1), "reconnect the relay");
    }

    private void closeLoop() {
        test.expect(charge() == 1_538, "resuming sends even the odd final unit to the battery");
        test.expect(Transmission.link(world, pos(3, LINE), pos(19, LINE))
            && Transmission.link(world, pos(19, LINE), pos(13, LINE))
            && tower(3).insert(197, false) == 197, "close a loop and inject an exact pulse");
    }

    private void clearLoop() {
        test.expect(tower(3).networkSize() == 4 && charge() == 1_735, "a closed loop cannot multiply energy");
        test.expect(LinkTool.use(world, ALICE, pos(19, LINE), true) == Result.CLEARED && tower(19).links() == 0
            && tower(13).links() == 2 && tower(3).links() == 1, "clear only the chosen junction's spans");
        test.expect(BlockSides.setEnergy(world, x + 24, y, z + LINE, SOUTH, SideMode.OFF)
            && tower(3).insert(1, false) == 1, "leave one unit on the whole three-site line");
    }

    /** Use the old membership to catch a single stranded post or deck piece after the owner map is cleared. */
    private static boolean released(World world, long[] frames, long removed) {
        for (long frame : frames) {
            if (frame == removed) {
                continue;
            }
            int x = BlockPos.x(frame), y = BlockPos.y(frame), z = BlockPos.z(frame);
            var type = Blocks.type(world, x, y, z);
            if (type == null || !FRAME.equals(type.getId()) || !Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z))
                || Blocks.base(world, x, y, z) != frame) {
                return false;
            }
        }
        return true;
    }

    static void breakController(SelfTest test, World world, long controller, int count) {
        var frames = Assemblies.parts(world, controller);
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        test.place(x, y, z, "air", UP);
        test.later(1, () -> test.expect(frames.length == count && released(world, frames, controller)
            && Assemblies.parts(world, controller).length == 0 && BlockFrames.of(world).frame(x, y, z) == -1,
            "removing the controller releases every fitted frame on the next tick at " + BlockPos.toString(controller)));
    }

    private void removeLeftFrame(int dx, int dz) {
        long controller = pos(dx, dz);
        var frames = Assemblies.parts(world, controller);
        put(dx - 1, 0, dz, "air");
        test.later(1, () -> {
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + dx, y, z + dz))
                && !Assemblies.isReady(world, x + dx, y, z + dz) && Assemblies.parts(world, controller).length == 0
                && frames.length == (dz == LINE ? 2 : 11) && released(world, frames, pos(dx - 1, dz)),
                "the controller and all remaining frames separate immediately at " + dx + ", " + dz);
            test.expect(BlockFrames.of(world).frame(x + dx, y, z + dz) == -1
                && (dz == LINE ? line.parts(WIRE).isEmpty() : route.clearFlight(IRON)),
                "the first tick clears the animation and network props at " + dx + ", " + dz);
        });
    }

    private void replaceLeftFrame(int dx, int dz) {
        put(dx - 1, 0, dz, FRAME);
        test.later(2, () -> test.expect(Assembly.FIT.equals(Blocks.state(world, x + dx, y, z + dz))
            && !Assemblies.isReady(world, x + dx, y, z + dz)
            && Blocks.base(world, x + dx - 1, y, z + dz) == pos(dx, dz)
            && Blocks.state(world, x + dx - 1, y, z + dz).startsWith(Assembly.BUILT)
            && FRAME.equals(Blocks.withoutState(Blocks.type(world, x + dx - 1, y, z + dz)).getId())
            && (dz == LINE ? line.parts(WIRE).isEmpty() : route.clearFlight(IRON)),
            "the replacement fits before any traffic resumes at " + dx + ", " + dz));
    }

    private void lastUnit() {
        test.expect(tower(3).getAmount() + tower(13).getAmount() + tower(24).getAmount() == 1
            && tower(3).energized() && tower(13).energized() && tower(24).energized()
            && state(3, "Charged") && state(13, "Charged") && state(24, "Charged"),
            "even endpoints with a zero local share show the live network");
        spans(true);
        removeLeftFrame(13, LINE);
    }

    private void brokenSpan() {
        test.expect(tower(3).links() == 1 && tower(24).links() == 1 && !tower(3).linked() && !tower(24).linked()
            && line.parts(WIRE).isEmpty() && charge() == 1_735
            && Inspector.inspect(world, x + 24, y, z + LINE).stream().anyMatch(s -> s.contains("Waiting for peer")),
            "an incomplete relay hides both spans but keeps their endpoints");
        wireIds = null; // Reassembly creates a fresh set of props.
        replaceLeftFrame(13, LINE);
    }

    private void repairedSpan() {
        test.expect(tower(3).networkSize() == 3 && tower(13).connected() == 2 && tower(24).linked()
            && tower(24).networkEnergy() == 1 && charge() == 1_735, "a rebuilt relay resumes with exactly one unit");
        spans(true);
        test.expect(BlockSides.setEnergy(world, x + 24, y, z + LINE, SOUTH, SideMode.EXPORT), "drain the repaired line");
    }

    private void removeRelay() {
        test.expect(charge() == 1_736 && tower(13).networkEnergy() == 0, "that last unit reaches the battery once");
        spans(false);
        breakController(test, world, pos(13, LINE), 2);
    }

    private void abandoned() {
        test.expect(tower(3).links() == 0 && tower(24).links() == 0 && line.parts(WIRE).isEmpty()
            && !tower(3).linked() && !tower(24).linked() && state(3, "Built") && state(24, Blocks.DEFAULT_STATE),
            "breaking a relay removes the abandoned spans at both ends");
    }

    private int rebuildTimeout() { return 4 * world.getTps(); }

    private boolean paidSpare() {
        return spare().linked() && spare().carrying() && spare().cargoCount() == 7
            && spare().contents().size() == 1 && spare().getAmount() == 6_000 - 1_174;
    }

    private void interrupt() {
        test.expect(paidSpare() && spare().status() == Status.FLYING && pad(15, SPARE).contents().isEmpty(),
            "the spare route launches independently");
        removeLeftFrame(15, SPARE);
    }

    private void suspended() {
        interrupted = spare().progress();
        test.expect(interrupted > 0 && interrupted < 1 && paidSpare() && spare().status() == Status.UNLOADED
            && "Working".equals(Blocks.state(world, x + 4, y, z + SPARE))
            && BlockFrames.of(world).frame(x + 15, y, z + SPARE) == -1,
            "losing one frame suspends a paid route and clears the bay animation");
    }

    private void rebuild() {
        test.expect(spare().progress() == interrupted && spare().status() == Status.UNLOADED && paidSpare()
            && route.clearFlight(IRON), "a dismantled receiver suspends the flight at the saved fraction and hides all its props");
        var saved = DroneStation.CODEC.decode(DroneStation.CODEC.encode(spare(), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.linked() && saved.stowed() && saved.progress() == interrupted && saved.getAmount() == 4_826
            && saved.cargoCount() == 7 && saved.contents().size() == 1 && saved.input().isEmpty(),
            "a save while the receiver is unavailable retains all seven paid items");
        replaceLeftFrame(15, SPARE);
        test.when(() -> spare().progress() > interrupted, rebuildTimeout(), () -> test.later(2, this::resumed));
    }

    private void resumed() {
        test.expect(paidSpare() && spare().progress() > interrupted && spare().status() == Status.FLYING
            && pad(15, SPARE).status() == Status.RECEIVING && pad(15, SPARE).contents().isEmpty()
            && route.oneFlight(IRON), "rebuilding the receiver resumes one flight with the original payment");
        removeLeftFrame(15, SPARE);
        test.later(7, this::removeReceiver);
    }

    private void removeReceiver() {
        test.expect(paidSpare() && spare().status() == Status.UNLOADED, "the rebuilt receiver can be dismantled again");
        put(15, 0, SPARE, "air");
        test.later(8, this::redirect);
    }

    private void redirect() {
        test.expect(!spare().linked() && !spare().carrying() && spare().contents().size() == 1
            && new ItemStack(IRON, 7).equals(spare().input().getItemStack((short) 0)) && route.clearFlight(IRON),
            "deleting a receiver returns the whole consignment");
        float returning = spare().stowProgress();
        test.expect(Transmission.link(world, pos(4, SPARE), pos(23, SPARE)) && returning > 0 && returning < 1
            && spare().stowProgress() == returning && pad(23, SPARE).stowProgress() == 0,
            "redirecting the cargo to a fresh station reverses retrieval at the same frame");
        test.later(DroneBayTests.stowTicks(world) + 12, this::dismantleSender);
    }

    private void dismantleSender() {
        test.expect(spare().carrying() && spare().cargoCount() == 7 && spare().getAmount() == 6_000 - 1_174 - 1_224
            && route.oneFlight(IRON), "the redirected flight pays once per departure");
        removeLeftFrame(4, SPARE);
        test.later(8, this::missingSender);
    }

    private void missingSender() {
        var receiver = pad(23, SPARE);
        interrupted = spare().progress();
        test.expect(receiver.linked() && receiver.status() == Status.UNLOADED && receiver.contents().isEmpty()
            && "Paused".equals(Blocks.state(world, x + 23, y, z + SPARE)) && receiver.cargoCount() == 0
            && spare().carrying() && spare().cargoCount() == 7 && interrupted > 0 && route.clearFlight(IRON),
            "the receiver keeps its link light and clears its sample while the sender is incomplete");
        replaceLeftFrame(4, SPARE);
        test.when(() -> spare().progress() > interrupted, rebuildTimeout(), () -> test.later(2, this::breakSender));
    }

    private void breakSender() {
        test.expect(spare().progress() > interrupted && spare().carrying() && spare().cargoCount() == 7
            && spare().getAmount() == 6_000 - 1_174 - 1_224 && pad(23, SPARE).status() == Status.RECEIVING
            && route.oneFlight(IRON), "a rebuilt sender continues the original paid shipment");
        breakController(test, world, pos(4, SPARE), 11);
        test.later(12, this::scattered);
    }

    private void scattered() {
        int scattered = 0;
        var store = world.getEntityStore().getStore();
        for (var ref : DroppedItems.within(world, new Vector3d(x + 1, y - 1, z + 14), new Vector3d(x + 8, y + 6, z + 20))) {
            var stack = store.getComponent(ref, ItemComponent.getComponentType()).getItemStack();
            if (!ItemStack.isEmpty(stack) && IRON.equals(stack.getItemId())) {
                scattered += stack.getQuantity();
            }
        }
        test.expect(scattered == 7 && !pad(23, SPARE).linked() && pad(23, SPARE).contents().isEmpty()
            && route.clearFlight(IRON), "breaking a sender scatters just its real cargo once, found " + scattered);
    }

    record Part(String item, int id, double x) {}

    /** Count actual networked props across the whole lane, including orphaned copies. */
    record Lane(World world, int x, int y, int z) {
        boolean oneFlight(String cargo) {
            var shown = parts("");
            return shown.stream().filter(p -> p.item().equals(DRONE)).count() == 1
                && shown.stream().filter(p -> p.item().equals(ROTOR)).count() == 4
                && shown.stream().filter(p -> p.item().equals(cargo)).count() == 1;
        }

        boolean clearFlight(String cargo) {
            return parts("").stream().noneMatch(p -> p.item().equals(DRONE) || p.item().equals(ROTOR) || p.item().equals(cargo));
        }

        List<Part> parts(String prefix) {
            List<Part> found = new ArrayList<>();
            Query<EntityStore> query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType(),
                PreventPickup.getComponentType(), NetworkId.getComponentType());
            world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                    if (at.x < x || at.x > x + 28 || at.y < y - 1 || at.y > y + 10 || Math.abs(at.z - z) > 3) {
                        continue;
                    }
                    var stack = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                    if (!ItemStack.isEmpty(stack) && stack.getItemId().startsWith(prefix)) {
                        found.add(new Part(stack.getItemId(), chunk.getComponent(i, NetworkId.getComponentType()).getId(), at.x));
                    }
                }
            });
            return found;
        }
    }
}
