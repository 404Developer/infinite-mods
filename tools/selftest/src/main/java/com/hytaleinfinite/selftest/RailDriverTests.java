package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.AttachedToType;
import com.hypixel.hytale.protocol.ClientCameraView;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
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
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailSeatTargets;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A fitted shuttle, compact and wide driving lessons, and a waiting room. */
final class RailDriverTests {
    private static final String SEAT = "Kinetic_Seat";
    private static final String CAB = "Kinetic_Train_Controls";
    private static final int WIDE = 6;
    private static final int LINE = 14;
    private static final int SHUTTLE = 23;
    private static final short SLOT = 0;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Ref<EntityStore> pivot;
    private int stopped;
    private int consoleId;
    private double releasedAt;

    RailDriverTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 1;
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
        clear(14, WIDE - 2, 29, WIDE + 2);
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
        rail(dx, dz, Railways.TRACK.get(kind), front);
    }

    private void rail(int dx, int dz, String id, Direction front) {
        var turn = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == front).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x + dx, y, z + dz, id, turn),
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
        for (int i = 15; i <= 28; i++) {
            for (int j = WIDE - 2; j <= WIDE + 2; j++) put(i, -1, j, "Rock_Stone");
            rail(i, WIDE, Railways.WIDE_TRACK.get(Rail.STRAIGHT), WEST);
        }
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
        test.expect(use(21, WIDE, CartWorks.BOGIE, true) == PARKED
            && use(21, WIDE, CartWorks.BOGIE, false) == COUPLED
            && use(22, WIDE, Railways.WAGON, false) == COUPLED,
            "assemble three wide frames facing west");
        var middle = at(22, WIDE);
        test.expect(middle.wide() && middle.index() == 1 && middle.length() == 3
            && fit(22, WIDE, hand(CAB, 1)) && fit(23, WIDE, hand(SEAT, 1))
            && at(21, WIDE).fitting() == null && new ItemStack(CAB, 1).equals(middle.fitting())
            && new ItemStack(SEAT, 1).equals(at(23, WIDE).fitting()),
            "fit the exact middle car without consuming the rear passenger place");
        saved(middle, true);
    }

    private void saved(Rail car, boolean parked) {
        var data = Rail.CODEC.encode(car, new ExtraInfo());
        var restored = Rail.CODEC.decode(data, new ExtraInfo());
        test.expect(data.equals(Rail.CODEC.encode(car.clone(), new ExtraInfo())) && restored.parked() == parked
            && restored.phase() == car.phase() && restored.contents().equals(car.contents())
            && restored.coupled() == car.coupled(), "save restores a paid seat and safe brake state");
    }

    private int cab() { return cab(LINE); }

    private int cab(int row) {
        for (int i = row == LINE ? 2 : 15; i <= (row == LINE ? 21 : 28); i++) {
            var rail = at(i, row);
            if (rail != null && rail.fitting() != null && CAB.equals(rail.fitting().getItemId())) return i;
        }
        return -1;
    }

    private double cabPosition(int row) {
        int column = cab(row);
        if (column < 0) return Double.NaN;
        var rail = at(column, row);
        return column + .5 + rail.heading().dx * rail.phase() / 12.0;
    }

    private static void crouch(Ref<EntityStore> actor, boolean down) {
        var movement = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
        var state = new MovementStates(movement.getMovementStates());
        state.crouching = down;
        movement.setMovementStates(state);
    }

    /** Target the live rolling controls, with no rail coordinates supplied by the player. */
    private boolean pressCab(Ref<EntityStore> actor, int row) {
        double column = cabPosition(row);
        if (!Double.isFinite(column)) return false;
        boolean[] used = {false};
        actor.getStore().forEachChunk(BlockEntity.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var block = entities.getComponent(ref, BlockEntity.getComponentType());
                if (!CAB.equals(block.getBlockTypeKey())) continue;
                var at = entities.getComponent(ref, TransformComponent.getComponentType());
                if (at == null || at.getPosition().distanceSquared(x + column, y + 1.5, z + row + .5) > .0001) continue;
                var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, entities);
                context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, ref);
                used[0] = RailSeatTargets.use(entities, context);
            }
        });
        return used[0];
    }

    private boolean mounted(Ref<EntityStore> actor) {
        var store = actor.getStore();
        var mount = store.getComponent(actor, MountedComponent.getComponentType());
        if (mount == null || !RailRiders.riding(world, actor)) return false;
        var current = mount.getMountedToEntity();
        if (pivot == null) pivot = current;
        if (pivot == null || !pivot.equals(current) || !pivot.isValid()) return false;
        var seated = store.getComponent(pivot, MountedByComponent.getComponentType());
        var offset = mount.getAttachmentOffset();
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        var anchor = store.getComponent(pivot, TransformComponent.getComponentType()).getPosition();
        return seated != null && seated.getPassengers().equals(List.of(actor))
            && mount.isPassenger() && offset != null && offset.lengthSquared() == 0 && feet.equals(anchor, .0001);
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

    /** Check the rendered, occupied chair. A correct head angle alone can still face the backrest. */
    private boolean chair(Ref<EntityStore> actor, String seat, Direction toward) {
        if (!aligned(actor, toward)) return false;
        var store = actor.getStore();
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        if (Math.abs(feet.y - (y + 1)) > .001) return false;
        var chair = BlockType.getAssetMap().getAsset(seat).getBlockForState("Occupied");
        if (chair == null) return false;
        int[] matches = {0};
        store.forEachChunk(BlockEntity.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var model = entities.getComponent(ref, BlockEntity.getComponentType());
                if (!chair.getId().equals(model.getBlockTypeKey())) continue;
                var at = entities.getComponent(ref, TransformComponent.getComponentType());
                if (at == null || at.getPosition().distanceSquared(feet.x, feet.y + .5, feet.z) > .0001) continue;
                double yaw = at.getRotation().yaw();
                if (-Math.sin(yaw) * toward.dx - Math.cos(yaw) * toward.dz > .999) {
                    matches[0]++;
                    var network = entities.getComponent(ref, NetworkId.getComponentType());
                    consoleId = network == null ? -1 : network.getId();
                }
            }
        });
        return matches[0] == 1;
    }

    /** Only the underframe remains solid beneath a directly mounted chair. */
    private boolean clearDeck(Ref<EntityStore> actor, int dx, int dz) {
        var surfaces = RailPlatforms.entities(world, x + dx, y, z + dz);
        if (surfaces.size() != 1) return false;
        var surface = surfaces.getFirst();
        var store = actor.getStore();
        var contact = store.getComponent(surface, BoundingBox.getComponentType());
        var anchor = store.getComponent(surface, TransformComponent.getComponentType());
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        return contact != null && anchor != null && anchor.getPosition().y + contact.getBoundingBox().max.y
            <= feet.y - .125;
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
        var target = new AtomicInteger(-1);
        var released = new AtomicInteger();
        var uuid = player.ref().getUuid();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (!uuid.equals(who.getUuid())) return;
            if (packet instanceof ClientTeleport) teleports.incrementAndGet();
            if (packet instanceof SetServerCamera view) {
                if (view.clientCameraView == ClientCameraView.FirstPerson && !view.isLocked) released.incrementAndGet();
                if (view.clientCameraView == ClientCameraView.Custom && view.isLocked && view.cameraSettings != null
                    && view.cameraSettings.skipCharacterPhysics && view.cameraSettings.isFirstPerson
                    && view.cameraSettings.rotation != null && -Math.sin(view.cameraSettings.rotation.yaw) > .999) {
                    cameras.incrementAndGet();
                    var settings = view.cameraSettings;
                    if (settings.attachedToType == AttachedToType.EntityId && !settings.eyeOffset
                        && settings.positionOffset != null && settings.positionOffset.y > 0) {
                        target.set(settings.attachedToEntityId);
                    }
                }
            }
        });
        test.later(4, () -> {
            test.expect(mounted(actor) && player.hasPage() && "EAST".equals(player.text("Direction")),
                "driver gets a passenger mount and a live eastbound panel");
            test.expect(aligned(actor, EAST), "boarding from the opposite angle aligns body, head and cab");
            test.expect(chair(actor, CAB, EAST) && clearDeck(actor, 10, LINE),
                "the compact cab faces east with a single mount clear of the deck");
            test.expect(consoleId >= 0 && target.get() == consoleId,
                "the camera follows the occupied console's actual network entity");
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
            target.set(-1);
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
            test.expect(chair(actor, CAB, EAST) && target.get() == consoleId,
                "camera and console share the same mount view after Escape and F");
        });
        test.later(43, () -> {
            test.expect(mounted(actor) && cab() == 14 && at(14, LINE).phase() == 0
                && player.text("Status").startsWith("Red"), "a driver cannot pass a held section signal");
            player.click("ReverseFast");
        });
        test.later(54, () -> {
            test.expect(cab() < 14 && "WEST".equals(player.text("Direction")), "full back changes the leading car");
            test.expect(chair(actor, CAB, EAST), "the seated driver and console face east while travelling west");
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
                "exit at a held brake rail releases the network pivot and sets both parking brakes");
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
            test.expect(clear(actor) && !player.hasPage() && !RailRiders.reopen(world, actor),
                "a second driver's exit clears the session and leaves no remote control");
            releasedAt = cabPosition(LINE);
            test.expect(cab() > 6 && !at(cab(), LINE).parked() && at(cab(), LINE).heading() == EAST,
                "an explicit exit while moving keeps Ahead selected");
            if (cab() > 6) saved(at(cab(), LINE), true);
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
        test.later(209, () -> test.expect(Math.abs(cabPosition(LINE) - releasedAt - 1) < .001,
            "the empty controls hold cruise for a full block in twelve steps"));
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
            test.expect(progress > 1.4 && progress < 2.6 && chair(actor, CAB, SOUTH),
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
            test.expect(cab() == 14 && at(14, LINE).phase() == 0 && !at(14, LINE).parked()
                && at(14, LINE).mode() && at(13, LINE).occupied(),
                "after the driver leaves, both cars respect the held section signal");
            test.expect(use(13, LINE, "", false) == PARKED, "the rear rail can brake a driverless cab at a signal");
            player.stand(x + 14.5, y, z + LINE + 1.5);
            recover(player, actor, then);
        });
    }

    private void recover(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        test.later(4, () -> test.expect(at(14, LINE).parked() && at(13, LINE).parked()
            && RailRiders.board(world, actor, x + 14, y, z + LINE) && mounted(actor),
            "recover the driverless train from the platform without toggling its signal"));
        test.later(8, () -> player.click("Reverse"));
        test.later(17, () -> {
            test.expect(mounted(actor) && position(actor) < 14.4 && at(14, LINE).mode(),
                "the next driver can back away from the red signal");
            player.click("Brake");
            player.click("Close");
        });
        test.later(33, () -> {
            int i = cab();
            test.expect(clear(actor) && i > 6 && i < 14 && at(i, LINE).parked()
                && at(i - 1, LINE).parked() && at(i, LINE).phase() == 0 && at(i - 1, LINE).phase() == 0,
                "Brake before Exit parks both cars at centres through a pending stop");
            middle(player, actor, then);
        });
    }

    private void middle(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        player.stand(x + 23.5, y, z + WIDE + 2);
        test.later(4, () -> test.expect(RailRiders.board(world, actor, x + 23, y, z + WIDE)
            && mounted(actor) && !player.hasPage(), "rear passenger boards the wide train"));
        test.later(9, () -> {
            test.expect(at(21, WIDE).parked() && at(22, WIDE).parked() && at(23, WIDE).parked()
                && chair(actor, SEAT, WEST) && clearDeck(actor, 23, WIDE),
                "the middle controls keep an undriven train parked for its passenger");
            RailRiders.leave(world, actor);
        });
        test.later(15, () -> {
            test.expect(clear(actor), "unseat the wide passenger before changing cars");
            player.stand(x + 22.5, y, z + WIDE + 2);
        });
        test.later(19, () -> {
            look(actor, EAST);
            test.expect(RailRiders.board(world, actor, x + 22, y, z + WIDE) && mounted(actor),
                "claim the driving stand in the middle of a three-car train");
        });
        test.later(24, () -> {
            test.expect(player.hasPage() && chair(actor, CAB, WEST) && clearDeck(actor, 22, WIDE)
                && !fit(21, WIDE, hand(SEAT, 1)) && !fit(23, WIDE, hand("", 0)),
                "middle driver faces west and locks both ends against fitting changes");
            player.click("ForwardFast");
        });
        // Watch every step through rail joints. A correct final distance can hide alternating corrections.
        double[] lastX = {Double.NaN};
        for (int tick = 27; tick < 38; tick++) {
            test.later(tick, () -> {
                double now = position(actor);
                if (Double.isFinite(lastX[0])) {
                    double step = lastX[0] - now;
                    test.expect(mounted(actor) && Math.abs(step - 1.0 / 6) < .001,
                        "wide cab and driver share each full-speed step · " + step);
                }
                lastX[0] = now;
            });
        }
        test.later(30, () -> {
            player.dismiss();
            test.expect(RailRiders.reopen(world, actor), "recall accepted during the Escape transition");
        });
        test.later(38, () -> {
            double distance = 22.5 - position(actor);
            test.expect(player.hasPage() && chair(actor, CAB, WEST) && distance > 1.5 && distance < 2.8,
                "the middle mount follows a full-speed wide train · " + distance);
            player.click("ReverseFast");
        });
        test.later(57, () -> {
            test.expect(chair(actor, CAB, WEST) && "EAST".equals(player.text("Direction")),
                "changing ends through the middle cab preserves the chair, direction of view and mount");
            player.dismiss();
            crouch(actor, true);
        });
        test.later(61, () -> {
            crouch(actor, false);
            test.expect(clear(actor) && !player.hasPage(), "crouch in the middle releases the driver and mount");
            releasedAt = cabPosition(WIDE);
        });
        test.later(67, () -> {
            int column = cab(WIDE);
            test.expect(column > 0 && !at(column, WIDE).parked() && at(column, WIDE).heading() == EAST
                && Math.abs(cabPosition(WIDE) - releasedAt - 1) < .001,
                "crouch leaves Reverse Fast selected for a full block in six steps");
            if (column > 0) saved(at(column, WIDE), true);
            test.expect(column > 0 && pressCab(actor, WIDE) && at(column, WIDE).parked()
                && !RailRiders.riding(world, actor),
                "F on moving controls applies the brake without boarding a moving train");
        });
        test.later(81, () -> {
            test.expect(allParked(), "a direct stop on the middle cab parks the whole train at track centres");
            int column = cab(WIDE);
            if (column > 0) player.stand(x + column + .5, y, z + WIDE + 2);
        });
        test.later(85, () -> test.expect(pressCab(actor, WIDE), "F again on the parked controls requests the cab"));
        test.later(90, () -> {
            test.expect(player.hasPage() && chair(actor, CAB, WEST), "reboard from the right physical end");
            releasedAt = position(actor);
            player.click("ForwardFast");
        });
        test.later(100, () -> {
            test.expect(mounted(actor) && position(actor) < releasedAt - .6 && "WEST".equals(player.text("Direction")),
                "the new driver has independent controls");
            // Losing the native mount is not a deliberate Exit, even with the throttle open.
            actor.getStore().tryRemoveComponent(actor, MountedComponent.getComponentType());
        });
        test.later(115, () -> {
            test.expect(clear(actor) && !player.hasPage() && allParked(),
                "a lost mount clears the driver and safely parks all three cars at track centres");
            then.run();
        });
    }

    private boolean allParked() {
        int count = 0;
        for (int i = 15; i <= 28; i++) {
            var rail = at(i, WIDE);
            if (rail.occupied() && rail.parked() && rail.phase() == 0) count++;
        }
        return count == 3;
    }
}
