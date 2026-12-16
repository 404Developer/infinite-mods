package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interaction.Dismount;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailSeatTargets;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Native Use on a train prop must not need a target block or choose a neighbouring chair. */
final class RailSeatTargetTests {
    private static final String SEAT = "Kinetic_Seat";
    private static final String CAB = "Kinetic_Train_Controls";
    private static final short SLOT = 0;
    private record Stand(int x, int z, Direction facing, String fitting, int gauge) {}
    private static final Stand MIDDLE = new Stand(5, 5, EAST, CAB, Rail.WIDE);
    private static final Stand STANDARD_MIDDLE = new Stand(15, 25, NORTH, CAB, Rail.STANDARD);
    private static final Stand SLOPE = new Stand(24, 5, EAST, SEAT, Rail.WIDE);
    private static final List<Stand> FITTED = List.of(MIDDLE, new Stand(15, 5, WEST, SEAT, Rail.COMPACT),
        new Stand(5, 15, NORTH, SEAT, Rail.WIDE), new Stand(5, 23, SOUTH, CAB, Rail.COMPACT), SLOPE,
        STANDARD_MIDDLE, new Stand(24, 25, WEST, SEAT, Rail.STANDARD));
    private static final Stand GLUED = new Stand(17, 17, EAST, CAB, Rail.COMPACT);
    private static final int FAR_OFFSET = 7;
    private static final Stand FAR_SEAT = new Stand(GLUED.x + FAR_OFFSET, GLUED.z, EAST, SEAT, Rail.COMPACT);

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Ref<EntityStore>> props = new ArrayList<>();
    @Nullable private Ref<EntityStore> driverPivot;

    RailSeatTargetTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 1; // Keep the stone support layer inside the station.
        this.z = z;
    }

    int schedule() {
        test.step(0, () -> {
            for (var bay : FITTED) prepare(bay, true);
            prepare(GLUED, true);
        });
        test.step(4, () -> {
            for (var bay : FITTED) track(bay);
            track(GLUED);
            test.place(x + GLUED.x, y + 1, z + GLUED.z, CAB, UP);
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 1, SEAT, UP);
            for (int i = 1; i <= FAR_OFFSET; i++) {
                test.place(x + GLUED.x + i, y + 1, z + GLUED.z, i == FAR_OFFSET ? SEAT : "Rock_Stone", UP);
            }
        });
        test.step(9, () -> {
            for (var bay : FITTED) {
                park(bay);
                if (bay == MIDDLE || bay == STANDARD_MIDDLE) {
                    for (boolean front : new boolean[]{false, true}) {
                        test.expect(RailOrders.use(world, x + bay.x, y, z + bay.z, hand(CartWorks.BOGIE), SLOT, front)
                            == RailOrders.Result.COUPLED, "add a bogie " + (front ? "ahead of" : "behind") + " the cab");
                    }
                    var rail = Rail.at(world, x + bay.x, y, z + bay.z);
                    test.expect(rail != null && rail.gauge() == bay.gauge && rail.wide() == (bay == MIDDLE)
                        && rail.index() == 1 && rail.length() == 3,
                        "test cab is in the middle of three coupled frames on gauge " + bay.gauge);
                }
                test.expect(RailRiders.fitting(world, x + bay.x, y, z + bay.z, hand(bay.fitting), SLOT),
                    "fit a directly selectable seat facing " + bay.facing);
            }
            park(GLUED);
            long pos = BlockPos.pack(x + GLUED.x, y, z + GLUED.z);
            long cab = BlockPos.offset(pos, UP);
            long next = cab;
            for (int i = 1; i <= FAR_OFFSET; i++) {
                long previous = next;
                next = BlockPos.offset(previous, EAST);
                test.expect(Bonds.join(world, previous, next) == 1, "join long coach segment " + i);
            }
            test.expect(Bonds.join(world, cab, BlockPos.offset(cab, SOUTH)) == 1
                && WagonBody.attach(world, pos, false) == FAR_OFFSET + 2, "carry three independently selectable seats");
        });
        test.step(15, () -> {
            for (var bay : FITTED) {
                props.add(find(bay, false));
                test.expect(RailOrders.wrench(world, x + bay.x, y, z + bay.z, false) == RailOrders.Result.REVERSED,
                    "change ends on parked stand facing " + bay.facing);
            }
            find(GLUED, false);
            find(GLUED, true);
            find(FAR_SEAT, false);
        });
        test.step(22, () -> {
            for (int i = 0; i < FITTED.size(); i++) {
                var bay = FITTED.get(i);
                var visible = find(bay, false);
                test.expect(visible != null && visible.equals(props.get(i)),
                    "reversal preserves the exact Use target facing " + bay.facing);
            }
        });
        return 23;
    }

    private void prepare(Stand bay, boolean build) {
        int last = bay == GLUED ? FAR_SEAT.x : bay.x;
        for (int i = x + bay.x - 2; i <= x + last + 2; i++) {
            for (int j = z + bay.z - 2; j <= z + bay.z + 4; j++) {
                for (int h = y + 4; h >= y - 1; h--) {
                    Blocks.place(world, i, h, j, build && h < y ? "Rock_Stone" : "air", RotationTuple.NONE);
                    if (Fluids.fluid(world, i, h, j) != null) Fluids.set(world, i, h, j, null, 0);
                }
            }
        }
    }

    private void track(Stand bay) {
        var turn = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == bay.facing).findFirst().orElseThrow();
        for (int step = -2; step <= 2; step++) {
            int height = bay == SLOPE && step > 0 ? y + 1 : y;
            String id = Railways.track(bay.gauge).get(bay == SLOPE && step == 0 ? Rail.RAMP : Rail.STRAIGHT);
            test.expect(Blocks.place(world, x + bay.x + step * bay.facing.dx, height, z + bay.z + step * bay.facing.dz,
                id, turn), "lay boarding test track facing " + bay.facing);
        }
    }

    private static SimpleItemContainer hand(String item) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot(SLOT, new ItemStack(item, 1));
        return hand;
    }

    private void park(Stand bay) {
        test.expect(RailOrders.use(world, x + bay.x, y, z + bay.z, hand(CartWorks.BOGIE), SLOT, true)
            == RailOrders.Result.PARKED, "park the boarding test bogie facing " + bay.facing);
    }

    private List<Ref<EntityStore>> contacts(Stand bay) {
        var frame = bay == FAR_SEAT ? GLUED : bay;
        return RailPlatforms.entities(world, x + frame.x, y, z + frame.z);
    }

    @Nullable
    private Ref<EntityStore> find(Stand bay, boolean passenger) {
        int dx = bay.x, dz = bay.z + (passenger ? 1 : 0);
        String id = passenger ? SEAT : bay.fitting;
        var expected = new Vector3d(x + dx + .5, y + 1.5, z + dz + .5);
        if (bay == SLOPE) {
            // The chair sits one local block above a bogie halfway up the 45-degree ramp.
            double lift = (.5 - 4 / 32d) * (Math.sqrt(2) - 1);
            expected.set(x + dx + .5 - Math.sqrt(.5), y + 1 + lift + Math.sqrt(.5), z + dz + .5);
        }
        var matches = new ArrayList<Ref<EntityStore>>();
        var store = world.getEntityStore().getStore();
        store.forEachChunk(Interactable.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var block = entities.getComponent(ref, BlockEntity.getComponentType());
                var pose = entities.getComponent(ref, TransformComponent.getComponentType());
                if (block != null && id.equals(block.getBlockTypeKey()) && pose != null
                    && pose.getPosition().distanceSquared(expected) < .0001) {
                    matches.add(ref);
                }
            }
        });
        if (!test.expect(matches.size() == 1, "one native target on " + id + " at " + dx + ", " + dz
            + " facing " + bay.facing + " found " + matches.size())) return null;
        var ref = matches.getFirst();
        var actions = store.getComponent(ref, Interactions.getComponentType());
        var key = actions == null ? null : actions.getInteractionId(InteractionType.Use);
        var root = key == null ? null : RootInteraction.getAssetMap().getAsset(key);
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var turn = store.getComponent(ref, TransformComponent.getComponentType()).getRotation();
        if (FITTED.contains(bay)) {
            var nose = turn.transform(new Vector3d(0, 0, -1));
            var facing = new Vector3d(bay.facing.dx, bay == SLOPE ? 1 : 0, bay.facing.dz).normalize();
            test.expect(nose.distanceSquared(facing) < .0001,
                "fitted seat faces the physical front on gauge " + bay.gauge + " track "
                    + bay.facing + " · actual nose " + nose);
        }
        var back = turn.transform(new Vector3d(.4, .4, .35));
        var console = turn.transform(new Vector3d(-.35, .2, -.49));
        test.expect(root != null && root.toPacket().requireNewClick && root.getInteractionIds().length == 1
            && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof RailSeatTargets.Board
            && "kinetic.interactionHints.board".equals(actions.getInteractionHint())
            && store.getComponent(ref, Intangible.getComponentType()) == null
            && store.getComponent(ref, NetworkId.getComponentType()) != null && bounds != null
            && bounds.getBoundingBox().containsPosition(0, -.125, 0)
            && bounds.getBoundingBox().containsPosition(0, .4, 0)
            && bounds.getBoundingBox().containsPosition(back.x, back.y, back.z)
            && (!id.equals(CAB) || bounds.getBoundingBox().containsPosition(console.x, console.y, console.z)),
            "native Use covers cushion and backrest on " + id + " facing " + bay.facing);
        var active = contacts(bay);
        if (bay == MIDDLE || bay == STANDARD_MIDDLE) {
            double width = bay == MIDDLE ? 40d / 32 : 30d / 32;
            test.expect(active.size() == 15 && RailPlatformTests.hard(active.getFirst(), width, .625, .5) == null,
                "the coupled middle cab has a short chassis and full control shape on gauge " + bay.gauge);
        }
        SeatCollisionTests.check(test, active, id, ref);
        return ref;
    }

    /** Supply the native entity hit only, deliberately no rail position. */
    private boolean press(Ref<EntityStore> actor, @Nullable Ref<EntityStore> seat) {
        if (seat == null) return false;
        boolean[] used = new boolean[1];
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!actor.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, buffer);
                context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, seat);
                used[0] = RailSeatTargets.use(buffer, context);
            }
        });
        return used[0];
    }

    @Nullable
    private Ref<EntityStore> pivot(Ref<EntityStore> actor) {
        var mounted = actor.getStore().getComponent(actor, MountedComponent.getComponentType());
        return mounted == null || !RailRiders.riding(world, actor) ? null : mounted.getMountedToEntity();
    }

    private void checkPassenger(Ref<EntityStore> actor, List<Ref<EntityStore>> before) {
        var active = contacts(GLUED);
        test.expect(before.size() == active.size() + 9 && active.equals(before.stream().filter(Ref::isValid).toList())
            && SeatCollisionTests.clear(actor, active),
            "boarding clears only the selected passenger's nine pieces, keeping nearby contacts stable");
    }

    void use(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        var bay = MIDDLE;
        var full = contacts(GLUED);
        var contactsBeforeFar = new ArrayList<Ref<EntityStore>>();
        player.keepUp(true);
        player.stand(x + GLUED.x + .5, y, z + GLUED.z + 3.5);
        test.later(3, () -> {
            test.expect(!press(actor, props.getFirst()), "cannot board a remote cab by its entity ID");
            var passenger = find(GLUED, true);
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 2, "Rock_Stone", UP);
            test.expect(!press(actor, passenger), "a platform wall blocks the direct seat hit");
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 2, "air", UP);
            test.expect(press(actor, passenger), "request the glued chair beside the controls");
        });
        test.later(8, () -> {
            var store = actor.getStore();
            var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
            test.expect(RailRiders.riding(world, actor) && store.getComponent(actor, MountedComponent.getComponentType()) != null
                && !player.hasPage() && feet.distanceSquared(x + GLUED.x + .5, y + 1, z + GLUED.z + 1.5) < .01,
                "the hit selects the passenger chair even with a free cab beside it");
            checkPassenger(actor, full);
            find(GLUED, false);
            find(FAR_SEAT, false);
            RailRiders.leave(world, actor);
        });
        test.later(14, () -> player.stand(x + FAR_SEAT.x + .5, y, z + FAR_SEAT.z + 2.5));
        test.later(18, () -> {
            find(GLUED, true);
            contactsBeforeFar.addAll(contacts(GLUED));
            test.expect(contactsBeforeFar.size() == full.size(), "the vacated passenger seat is solid again");
            test.expect(press(actor, find(FAR_SEAT, false)),
                "a seat within reach can be selected more than six blocks from its carriage pivot");
        });
        test.later(23, () -> {
            var feet = actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition();
            test.expect(RailRiders.riding(world, actor) && !player.hasPage()
                && feet.distanceSquared(x + FAR_SEAT.x + .5, y + 1, z + FAR_SEAT.z + .5) < .01,
                "long carriage boarding uses the distant seat's own pose");
            checkPassenger(actor, contactsBeforeFar);
            find(GLUED, true);
            find(GLUED, false);
            RailRiders.leave(world, actor);
        });
        test.later(28, () -> player.stand(x + bay.x + .5, y, z + bay.z + 2.5));
        test.later(32, () -> test.expect(press(actor, find(bay, false)), "use the reversed middle cab directly"));
        test.later(37, () -> {
            driverPivot = pivot(actor);
            test.expect(driverPivot != null && player.hasPage(), "a direct cab hit opens the driver panel");
            test.expect(contacts(bay).size() == 1 && SeatCollisionTests.clear(actor, contacts(bay)),
                "the occupied cab retains only a recessed chassis under the driver");
            if (player.hasPage()) player.dismiss();
        });
        test.later(42, () -> {
            if (!test.expect(!player.hasPage() && driverPivot != null && driverPivot.equals(pivot(actor)),
                "Escape keeps the same middle cab mount")) return;
            var network = actor.getStore().getComponent(driverPivot, NetworkId.getComponentType());
            if (test.expect(network != null, "the active driver's mount has a network ID")) {
                player.ref().getPacketHandler().handle(new Dismount(network.getId()));
            }
        });
        test.later(48, () -> {
            test.expect(driverPivot != null && driverPivot.equals(pivot(actor)) && player.hasPage(),
                "native mounted F restores the controls without releasing or replacing the mount");
            if (player.hasPage()) player.dismiss();
        });
        test.later(53, () -> {
            if (!test.expect(!player.hasPage() && driverPivot != null && driverPivot.equals(pivot(actor)),
                "the recalled panel can be dismissed again")) return;
            player.ref().getPacketHandler().handle(new Dismount());
        });
        test.later(58, () -> {
            test.expect(driverPivot != null && driverPivot.equals(pivot(actor)) && player.hasPage(),
                "mounted Use without an explicit target returns to the same live driver's controls");
            if (player.hasPage()) player.click("Close");
            else RailRiders.leave(world, actor);
        });
        test.later(65, () -> {
            var old = find(bay, false);
            var restored = contacts(bay);
            var hand = new SimpleItemContainer((short) 1);
            test.expect(RailRiders.fitting(world, x + bay.x, y, z + bay.z, hand, SLOT)
                && new ItemStack(CAB, 1).equals(hand.getItemStack(SLOT)) && !press(actor, old),
                "taking back one paid cab invalidates its hit before the next render pass");
            test.later(3, () -> {
                test.expect(old != null && !old.isValid() && !RailRiders.riding(world, actor),
                    "no selectable ghost after removing a cab");
                test.expect(restored.size() == 15 && contacts(bay).equals(List.of(restored.getFirst()))
                    && restored.stream().skip(1).noneMatch(Ref::isValid),
                    "taking back the controls removes each hard detail and leaves the chassis alone");
                driveGlued(player, actor, then);
            });
        });
    }

    private void driveGlued(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        int start = x + GLUED.x, row = z + GLUED.z;
        var full = contacts(GLUED);
        player.stand(start + .5, y, row - 1.5);
        test.later(3, () -> test.expect(press(actor, find(GLUED, false)), "board the glued console by its own target"));
        test.later(8, () -> {
            test.expect(pivot(actor) != null && player.hasPage(), "the glued controls open the driver panel");
            if (player.hasPage()) player.click("Forward");
        });
        for (int tick : new int[]{14, 23, 28}) {
            test.later(tick, () -> {
                var feet = actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition();
                int cell = (int) Math.floor(feet.x);
                var active = RailPlatforms.entities(world, cell, y, row);
                var rail = Rail.at(world, cell, y, row);
                test.expect(rail != null && rail.occupied() && feet.x > start + .5
                    && feet.equals(new Vector3d(cell + .5 + rail.phase() / 12d, y + 1, row + .5), 1e-5)
                    && pivot(actor) != null && active.size() == full.size() - 14
                    && active.equals(full.stream().filter(Ref::isValid).toList()) && SeatCollisionTests.clear(actor, active),
                    "glued controls clear the mounted driver while the coach and both passenger chairs move · " + tick);
                SeatCollisionTests.sideSeat(test, active, new Vector3d(feet).add(0, .5, 1));
            });
        }
        test.later(30, () -> {
            if (player.hasPage()) player.click("Close");
            else RailRiders.leave(world, actor);
        });
        test.later(40, () -> {
            var active = RailPlatforms.entities(world, start + 2, y, row);
            test.expect(!RailRiders.riding(world, actor) && active.size() == full.size(),
                "all contacts return on the glued coach after Exit");
            player.stand(x + 2.5, y + 1, z + 2.5);
            for (var bay : FITTED) prepare(bay, false);
            prepare(GLUED, false);
            test.later(9, () -> {
                test.expect(active.stream().noneMatch(Ref::isValid), "the removed coach leaves no hard surfaces");
                DroppedItems.collect(world, new Vector3d(x + 1, y - 1, z + 1), new Vector3d(x + 29, y + 5, z + 30),
                    ContainerPort.of(new SimpleItemContainer((short) 48)));
                then.run();
            });
        });
    }
}
