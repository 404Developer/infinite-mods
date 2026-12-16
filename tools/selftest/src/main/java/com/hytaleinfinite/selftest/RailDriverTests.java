package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ClientCameraView;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A fitted shuttle, a two-car driving lesson, and a waiting room. */
final class RailDriverTests {
    private static final String SEAT = "Kinetic_Seat";
    private static final String CAB = "Kinetic_Train_Controls";
    private static final int LINE = 14;
    private static final int SHUTTLE = 23;
    private static final short SLOT = 0;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Ref<EntityStore> pivot;
    private int stopped;

    RailDriverTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::prepare);
        test.step(4, this::build);
        test.step(9, this::dispatch);
        test.step(18, this::assemble);
        test.step(22, () -> {
            var car = at(6, 4);
            test.expect(car.occupied() && car.phase() == 0, "the fitted chair will not pass through a lintel");
            put(7, 1, 4, "air");
        });
        test.step(121, () -> {
            var car = at(10, 7);
            test.expect(car.occupied() && car.phase() == 0 && car.heading() == SOUTH
                && new ItemStack(SEAT, 1).equals(car.fitting()), "seat travels round a bend and obeys a brake rail");
            if (car.occupied()) saved(car, false);
        });
        return 122;
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private void prepare() {
        // This yard may be underground. Leave room above the highest passenger and beside the bends.
        clear(3, 3, 11, 10);
        clear(1, LINE - 2, 22, LINE + 2);
        clear(1, 17, 6, 22);
        clear(11, SHUTTLE - 2, 21, SHUTTLE + 2);
    }

    private void clear(int west, int north, int east, int south) {
        for (int i = x + west; i <= x + east; i++) for (int j = z + north; j <= z + south; j++) {
            for (int h = y - 1; h <= y + 4; h++) {
                Blocks.place(world, i, h, j, "air", RotationTuple.NONE);
                if (Fluids.fluid(world, i, h, j) != null) Fluids.set(world, i, h, j, null, 0);
            }
        }
    }

    private void rail(int dx, int dz, int kind, Direction front) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == front).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x + dx, y, z + dz, Railways.TRACK.get(kind), turn),
            "driver track at " + dx + ", " + dz);
    }

    private Rail at(int dx, int dz) { return Rail.at(world, x + dx, y, z + dz); }

    private static SimpleItemContainer hand(String id, int count) {
        var hand = new SimpleItemContainer((short) 1);
        if (count > 0) hand.setItemStackForSlot(SLOT, new ItemStack(id, count));
        return hand;
    }

    private RailOrders.Result use(int dx, int dz, String item, boolean crouch) {
        var hand = hand(item, item.isEmpty() ? 0 : 1);
        return RailOrders.use(world, x + dx, y, z + dz, hand, SLOT, crouch);
    }

    private boolean fit(int dx, int dz, SimpleItemContainer hand) {
        return RailRiders.fitting(world, x + dx, y, z + dz, hand, SLOT);
    }

    private String space(int dx, int dz) {
        var text = new StringBuilder();
        for (int h = y + 1; h <= y + 2; h++) {
            int i = x + dx, j = z + dz;
            var type = Blocks.type(world, i, h, j);
            text.append(" · ").append(type == null ? "unloaded" : type.getId())
                .append(" fluid ").append(Fluids.level(world, i, h, j))
                .append(" clear ").append(BlockMotion.clear(world, BlockPos.pack(i, h, j)));
        }
        return text.toString();
    }

    private void build() {
        for (int i = 2; i <= 21; i++) {
            for (int j = LINE - 1; j <= LINE + 1; j++) put(i, -1, j, "Rock_Stone");
            rail(i, LINE, i == 5 ? Rail.POWERED : i == 14 ? Rail.SIGNAL : Rail.STRAIGHT, EAST);
        }
        for (int i = 4; i < 10; i++) rail(i, 4, Rail.STRAIGHT, EAST);
        rail(10, 4, Rail.CURVE, SOUTH);
        for (int j = 5; j < 10; j++) rail(10, j, j == 7 ? Rail.POWERED : Rail.STRAIGHT, SOUTH);
        for (int i = 2; i <= 5; i++) for (int j = 18; j <= 21; j++) put(i, -1, j, "Rock_Stone");
        put(3, 0, 19, SEAT);
        put(7, 1, 4, "Rock_Stone");
        put(11, 2, LINE, "Rock_Stone");
        for (int i = 12; i <= 20; i++) {
            for (int j = SHUTTLE - 1; j <= SHUTTLE + 1; j++) put(i, -1, j, "Rock_Stone");
            rail(i, SHUTTLE, i == 14 || i == 18 ? Rail.STOP : Rail.STRAIGHT, EAST);
        }
        put(14, 1, SHUTTLE, CAB);
        put(14, 1, SHUTTLE + 1, SEAT);
    }

    private long stop(int i) { return BlockPos.pack(x + i, y, z + SHUTTLE); }

    private void assemble() {
        var first = stop(14);
        var top = BlockPos.offset(first, UP);
        test.expect(RailDispatch.name(world, first, "Orchard") && RailDispatch.name(world, stop(18), "Harbour"),
            "name the passenger platforms");
        test.expect(use(14, SHUTTLE, CartWorks.BOGIE, true) == PARKED
            && Bonds.join(world, top, BlockPos.offset(top, SOUTH)) == 1
            && WagonBody.attach(world, first, false) == 2, "lift a glued cab and passenger bench onto the bogie");
        var route = new RailSchedule(List.of(new RailSchedule.Visit("Orchard", RailSchedule.Action.VISIT, 1),
            new RailSchedule.Visit("Harbour", RailSchedule.Action.VISIT, 0)), false);
        test.expect(RailDispatch.program(world, first, route), "scheduled passenger journey ready");
    }

    private void dispatch() {
        for (String cue : List.of("Brake", "Whistle")) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Rail_" + cue, -1) >= 0,
                "cab sound " + cue);
        }
        test.expect(use(6, 4, Railways.WAGON, true) == PARKED, "park the seat shuttle");
        var seats = hand(SEAT, 2);
        var empty = hand("", 0);
        test.expect(fit(6, 4, seats) && new ItemStack(SEAT, 1).equals(seats.getItemStack(SLOT))
            && !fit(6, 4, seats) && new ItemStack(SEAT, 1).equals(seats.getItemStack(SLOT)),
            "one fitted seat debited and a second refused");
        test.expect(use(6, 4, "", true) == BODY && fit(6, 4, empty)
            && new ItemStack(SEAT, 1).equals(empty.getItemStack(SLOT)), "return the seat before collecting its car");
        test.expect(fit(6, 4, empty) && ItemStack.isEmpty(empty.getItemStack(SLOT))
            && use(6, 4, "", false) == RELEASED && !fit(6, 4, empty),
            "a released shuttle cannot be stripped");
        test.expect(use(14, LINE, "", false) == HOLD, "close the signal on the driving line");
        test.expect(use(10, LINE, CartWorks.BOGIE, true) == PARKED
            && use(10, LINE, Railways.WAGON, false) == COUPLED, "couple a passenger coach to a parked bogie");
        boolean front = fit(10, LINE, hand(CAB, 1)), rear = fit(9, LINE, hand(SEAT, 1));
        test.expect(front && rear, "independent driving stand and rear passenger seat"
            + (front ? "" : " · front" + space(10, LINE)) + (rear ? "" : " · rear" + space(9, LINE)));
        var lead = at(10, LINE);
        test.expect(lead.contents().equals(List.of(new ItemStack(CartWorks.BOGIE, 1), new ItemStack(CAB, 1))),
            "breaking a fitted car accounts for its exact two paid items");
        saved(lead, true);
    }

    private void saved(Rail car, boolean parked) {
        var data = Rail.CODEC.encode(car, new ExtraInfo());
        var restored = Rail.CODEC.decode(data, new ExtraInfo());
        test.expect(data.equals(Rail.CODEC.encode(car.clone(), new ExtraInfo())) && restored.parked() == parked
            && restored.phase() == car.phase() && restored.contents().equals(car.contents())
            && restored.coupled() == car.coupled(), "save restores a paid seat and safe brake state");
    }

    private int cab() {
        for (int i = 2; i <= 21; i++) {
            var rail = at(i, LINE);
            if (rail != null && rail.fitting() != null && CAB.equals(rail.fitting().getItemId())) return i;
        }
        return -1;
    }

    private boolean mounted(Ref<EntityStore> actor) {
        var store = actor.getStore();
        var mount = store.getComponent(actor, MountedComponent.getComponentType());
        if (mount == null || !RailRiders.riding(world, actor)) return false;
        var current = mount.getMountedToEntity();
        if (pivot == null) pivot = current;
        if (pivot == null || !pivot.equals(current) || !pivot.isValid()) return false;
        var seated = store.getComponent(pivot, MountedByComponent.getComponentType());
        return seated != null && seated.getPassengers().contains(actor);
    }

    private double position(Ref<EntityStore> actor) {
        return actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition().x - x;
    }

    private static void look(Ref<EntityStore> actor, Direction toward) {
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        head.setRotation(new Rotation3f(.1f, (float) Math.atan2(-toward.dx, -toward.dz), 0));
    }

    private static boolean facing(Ref<EntityStore> actor, Direction toward) {
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        var v = head.getDirection();
        return v.x * toward.dx + v.z * toward.dz > .99;
    }

    private boolean aligned(Ref<EntityStore> actor, Direction toward) {
        if (!mounted(actor) || !facing(actor, toward)) return false;
        for (var ref : List.of(actor, pivot)) {
            var rotation = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getRotation();
            if (-Math.sin(rotation.yaw()) * toward.dx - Math.cos(rotation.yaw()) * toward.dz < .999) return false;
        }
        return true;
    }

    private boolean clear(Ref<EntityStore> actor) {
        boolean released = !RailRiders.riding(world, actor) && pivot != null && !pivot.isValid()
            && actor.getStore().getComponent(actor, MountedComponent.getComponentType()) == null;
        pivot = null;
        return released;
    }

    void use(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        player.keepUp(true);
        player.stand(x + 10.5, y, z + LINE + 1.5);
        test.later(3, () -> {
            look(actor, WEST);
            actor.getStore().getComponent(actor, TransformComponent.getComponentType())
                .setRotation(new Rotation3f(0, (float) (Math.PI / 2), 0));
            boolean aboard = RailRiders.board(world, actor, x + 10, y, z + LINE);
            var store = actor.getStore();
            String details = aboard ? "" : " · cab " + cab() + space(10, LINE)
                + " · mount support " + (MountPlugin.getInstance() != null)
                + " · prior mount " + store.getComponent(actor, Player.getComponentType()).getMountEntityId()
                + " · travelling " + (store.getComponent(actor, Teleport.getComponentType()) != null
                    || store.getComponent(actor, PendingTeleport.getComponentType()) != null);
            if (test.expect(aboard, "driver boards a parked bogie" + details)) {
                drive(player, actor, then);
            } else then.run();
        });
    }

    private void drive(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        var teleports = new AtomicInteger();
        var cameras = new AtomicInteger();
        var released = new AtomicInteger();
        var uuid = player.ref().getUuid();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (!uuid.equals(who.getUuid())) return;
            if (packet instanceof ClientTeleport) teleports.incrementAndGet();
            if (packet instanceof SetServerCamera view) {
                if (view.clientCameraView == ClientCameraView.FirstPerson && !view.isLocked) released.incrementAndGet();
                if (view.clientCameraView == ClientCameraView.Custom && view.cameraSettings != null
                    && view.cameraSettings.rotation != null && -Math.sin(view.cameraSettings.rotation.yaw) > .999) {
                    cameras.incrementAndGet();
                }
            }
        });
        test.later(4, () -> {
            test.expect(mounted(actor) && player.hasPage() && "EAST".equals(player.text("Direction")),
                "driver gets a passenger mount and a live eastbound panel");
            test.expect(aligned(actor, EAST), "boarding from the opposite angle aligns body, head and cab");
            test.expect(!RailRiders.board(world, actor, x + 9, y, z + LINE)
                && use(9, LINE, "", false) == BUSY && !fit(9, LINE, hand("", 0))
                && RailOrders.wrench(world, x + 9, y, z + LINE, true) == BUSY
                && !RailDispatch.program(world, BlockPos.pack(x + 9, y, z + LINE), null),
                "neither end accepts a second mount, external brake, removal, uncoupling or reprogramming");
            player.click("ForwardFast");
        });
        test.later(11, () -> {
            test.expect(cab() == 10 && at(10, LINE).phase() == 0 && !at(10, LINE).parked(),
                "the occupied chair checks headroom above the next track");
            put(11, 2, LINE, "air");
        });
        test.later(21, () -> {
            double progress = position(actor) - 10.5;
            test.expect(mounted(actor) && progress > 1.2 && progress < 2.1 && cab() > 10,
                "full ahead rolls the same mount by two twelfths per tick · " + progress);
            if (cab() > 10) saved(at(cab(), LINE), true);
            player.click("Whistle");
        });
        test.later(24, player::dismiss);
        test.later(28, () -> {
            int position = cab();
            test.expect(!player.hasPage() && mounted(actor) && position >= 0 && !at(position, LINE).parked(),
                "Escape hides only the driving panel during travel");
            look(actor, SOUTH);
        });
        test.later(33, () -> {
            test.expect(mounted(actor) && facing(actor, SOUTH) && position(actor) > 13,
                "free look preserves a sideways view while the driver continues moving");
            test.expect(RailRiders.reopen(world, actor), "the mounted driver can recall their controls");
        });
        test.later(40, () -> {
            test.expect(player.hasPage() && aligned(actor, EAST), "reopening the cab restores the physical view");
            test.expect(released.get() > 0 && cameras.get() > 0,
                "free look releases the client camera and the reopened view points east · "
                    + released.get() + " releases and " + cameras.get() + " eastbound views");
        });
        test.later(43, () -> {
            test.expect(mounted(actor) && cab() == 14 && at(14, LINE).phase() == 0
                && player.text("Status").startsWith("Red"), "a driver cannot pass a held section signal");
            player.click("ReverseFast");
        });
        test.later(54, () -> {
            test.expect(cab() < 14 && "WEST".equals(player.text("Direction")), "full back changes the leading car");
            test.expect(aligned(actor, EAST), "the seated driver stays facing east while travelling west");
            player.click("Brake");
        });
        test.later(69, () -> {
            stopped = cab();
            test.expect(stopped > 8 && stopped < 14 && at(stopped, LINE).parked()
                && at(stopped, LINE).phase() == 0 && at(stopped - 1, LINE).parked(),
                "brake brings both cars to track centres");
            player.click("Reverse");
        });
        test.later(80, () -> {
            double progress = stopped + .5 - position(actor);
            test.expect(mounted(actor) && progress > .5 && progress < 1.2,
                "reverse cruise moves one twelfth per tick · " + progress);
            player.click("ReverseFast");
        });
        test.later(141, () -> {
            PacketAdapters.deregisterOutbound(watcher);
            test.expect(mounted(actor) && cab() == 6 && at(5, LINE).occupied() && at(5, LINE).phase() == 0
                && teleports.get() == 0, "the leading coach respects a brake rail without teleporting the driver");
            player.click("Close");
        });
        test.later(150, () -> {
            test.expect(clear(actor) && !player.hasPage() && at(6, LINE).parked() && at(5, LINE).parked(),
                "exit releases the network pivot and sets both parking brakes");
            player.stand(x + 5.5, y, z + LINE + 1.5);
        });
        test.later(155, () -> {
            look(actor, WEST);
            test.expect(RailRiders.board(world, actor, x + 5, y, z + LINE)
                && mounted(actor) && !player.hasPage() && at(5, LINE).parked(),
                "a passenger can wait for a driver without gaining controls");
            test.expect(aligned(actor, EAST), "the reversed passenger coach retains its physical nose");
            RailRiders.leave(world, actor);
        });
        test.later(162, () -> {
            test.expect(clear(actor), "passenger exits independently");
            player.stand(x + 6.5, y, z + LINE + 1.5);
        });
        test.later(166, () -> {
            look(actor, NORTH);
            test.expect(RailRiders.board(world, actor, x + 6, y, z + LINE) && aligned(actor, EAST),
                "a fresh driver sits facing the same way after the train exchanged ends");
        });
        test.later(170, () -> {
            test.expect("EAST".equals(player.text("Direction")), "parked controls show the cab's forward heading");
            player.click("Forward");
        });
        test.later(188, () -> {
            test.expect(aligned(actor, EAST) && position(actor) > 7.3 && "EAST".equals(player.text("Direction")),
                "Ahead follows the cab after reboarding a reversed train");
            player.click("Close");
        });
        test.later(197, () -> {
            test.expect(clear(actor), "a second driver's exit clears the session");
            player.stand(x + 3.5, y, z + 20.5);
        });
        test.later(201, () -> {
            look(actor, NORTH);
            test.expect(RailRiders.board(world, actor, x + 3, y, z + 19)
                && mounted(actor) && "Occupied".equals(Blocks.state(world, x + 3, y, z + 19)),
                "ordinary chair registers its own occupant");
            test.expect(aligned(actor, SOUTH) && !player.hasPage(), "placed chair faces its front without a dashboard");
            look(actor, WEST);
        });
        test.later(206, () -> {
            test.expect(facing(actor, WEST) && mounted(actor), "an ordinary seated player can turn their head");
            put(3, 0, 19, "air");
        });
        test.later(212, () -> {
            test.expect(clear(actor), "removing a chair releases its rider and deletes the pivot");
            player.stand(x + 14.5, y, z + SHUTTLE - .5);
            passenger(player, actor, then);
        });
    }

    private void passenger(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        test.expect(use(14, SHUTTLE, "", false) == RELEASED, "start the passenger clock");
        test.later(5, () -> {
            look(actor, NORTH);
            test.expect(RailRiders.board(world, actor, x + 14, y, z + SHUTTLE)
                && mounted(actor) && !player.hasPage(), "a passenger boards a scheduled cab during its station wait");
            test.expect(aligned(actor, SOUTH), "a side-facing glued cab points along its own console");
        });
        test.later(world.getTps() + 25, () -> {
            double progress = position(actor) - 14.5;
            test.expect(progress > 1.4 && progress < 2.6 && mounted(actor),
                "a rider follows a glued seat on the route without taking control · " + progress);
        });
        test.later(world.getTps() + 60, () -> {
            var destination = at(18, SHUTTLE);
            test.expect(destination.parked() && destination.body() != null && mounted(actor)
                && WagonBody.attach(world, stop(18), true) < 0, "a passenger prevents dismantling the parked body");
            RailRiders.leave(world, actor);
        });
        test.later(world.getTps() + 68, () -> {
            test.expect(clear(actor) && WagonBody.attach(world, stop(18), true) == 2,
                "the empty passenger bench and controls can be set down again");
            then.run();
        });
    }
}
