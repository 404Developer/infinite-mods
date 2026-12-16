package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.BlockHit;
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
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.SeatCollisionTests.*;

/** Aim at individual switches or chairs using either a native entity target or the view ray alone. */
final class RailSeatTargetTests {
    private static final short SLOT = 0;
    private record Stand(int x, int z, Direction facing, String fitting, int gauge) {
        boolean slope() { return this == SLOPE || this == SLOPE_PANEL; }
    }
    private static final Stand MIDDLE = new Stand(5, 5, EAST, PANEL, Rail.WIDE);
    private static final Stand STANDARD_MIDDLE = new Stand(15, 25, NORTH, PANEL, Rail.STANDARD);
    private static final Stand SLOPE = new Stand(24, 5, EAST, SEAT, Rail.WIDE);
    private static final Stand SLOPE_PANEL = new Stand(24, 11, EAST, PANEL, Rail.STANDARD);
    private static final List<Stand> FITTED = List.of(MIDDLE, new Stand(15, 5, WEST, SEAT, Rail.COMPACT),
        new Stand(5, 15, NORTH, SEAT, Rail.WIDE), new Stand(5, 23, SOUTH, PANEL, Rail.COMPACT), SLOPE, SLOPE_PANEL,
        STANDARD_MIDDLE, new Stand(24, 25, WEST, SEAT, Rail.STANDARD));
    private static final Stand GLUED = new Stand(17, 17, EAST, PANEL, Rail.COMPACT);
    private static final int FAR_OFFSET = 7;
    private static final Stand FAR_SEAT = new Stand(GLUED.x + FAR_OFFSET, GLUED.z, EAST, SEAT, Rail.COMPACT);

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Ref<EntityStore>> props = new ArrayList<>();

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
            test.place(x + MIDDLE.x + 1, y, z + MIDDLE.z + 3, PANEL, UP);
            test.place(x + GLUED.x, y + 1, z + GLUED.z, "Rock_Stone", UP);
            test.place(x + GLUED.x, y + 1, z + GLUED.z - 1, "Rock_Stone", UP);
            test.place(x + GLUED.x, y + 2, z + GLUED.z, PANEL, UP);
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
                        var frame = hand(CartWorks.bogie(bay.gauge));
                        var added = RailOrders.use(world, x + bay.x, y, z + bay.z, frame, SLOT, front);
                        test.expect(added == RailOrders.Result.COUPLED && ItemStack.isEmpty(frame.getItemStack(SLOT)),
                            "add a bogie " + (front ? "ahead of" : "behind") + " the control stand");
                    }
                    var rail = Rail.at(world, x + bay.x, y, z + bay.z);
                    test.expect(rail != null && rail.gauge() == bay.gauge && rail.wide() == (bay == MIDDLE)
                        && rail.index() == 1 && rail.length() == 3,
                        "control stand is in the middle of three coupled frames on gauge " + bay.gauge);
                }
                test.expect(RailRiders.fitting(world, x + bay.x, y, z + bay.z, hand(bay.fitting), SLOT),
                    "fit a directly selectable " + bay.fitting + " facing " + bay.facing);
            }
            park(GLUED);
            long pos = BlockPos.pack(x + GLUED.x, y, z + GLUED.z);
            long deck = BlockPos.offset(pos, UP);
            long next = deck;
            for (int i = 1; i <= FAR_OFFSET; i++) {
                long previous = next;
                next = BlockPos.offset(previous, EAST);
                test.expect(Bonds.join(world, previous, next) == 1, "join long coach segment " + i);
            }
            test.expect(Bonds.join(world, deck, BlockPos.offset(deck, SOUTH)) == 1
                && Bonds.join(world, deck, BlockPos.offset(deck, NORTH)) == 1
                && Bonds.join(world, deck, BlockPos.offset(deck, UP)) == 1
                && WagonBody.attach(world, pos, false) == FAR_OFFSET + 4,
                "carry a standing desk, walkway and two independently selectable seats");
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
            int height = bay.slope() && step > 0 ? y + 1 : y;
            String id = Railways.track(bay.gauge).get(bay.slope() && step == 0 ? Rail.RAMP : Rail.STRAIGHT);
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
        var frame = hand(CartWorks.bogie(bay.gauge));
        test.expect(RailOrders.use(world, x + bay.x, y, z + bay.z, frame, SLOT, true) == RailOrders.Result.PARKED
            && ItemStack.isEmpty(frame.getItemStack(SLOT)), "park one matching bogie facing " + bay.facing);
    }

    private List<Ref<EntityStore>> contacts(Stand bay) {
        var frame = bay == FAR_SEAT ? GLUED : bay;
        return RailPlatforms.entities(world, x + frame.x, y, z + frame.z);
    }

    /** Match the underlying item even when a pressed switch changes the displayed block state. */
    @Nullable
    private static Ref<EntityStore> target(SelfTest test, World world, String id, Vector3d expected) {
        var matches = new ArrayList<Ref<EntityStore>>();
        var store = world.getEntityStore().getStore();
        store.forEachChunk(Interactable.getComponentType(), (chunk, entities) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var pose = entities.getComponent(ref, TransformComponent.getComponentType());
                if (pose == null || pose.getPosition().distanceSquared(expected) >= .0001) continue;
                var block = entities.getComponent(ref, BlockEntity.getComponentType());
                if (block == null) continue;
                var base = Blocks.withoutState(BlockType.getAssetMap().getAsset(block.getBlockTypeKey()));
                if (base != null && id.equals(base.getId())) matches.add(ref);
            }
        });
        if (!test.expect(matches.size() == 1, "one native target on " + id + " at " + expected
            + " found " + matches.size())) return null;
        return matches.getFirst();
    }

    @Nullable
    static Ref<EntityStore> panel(SelfTest test, World world, Vector3d center) {
        return target(test, world, PANEL, center);
    }

    static boolean lit(@Nullable Ref<EntityStore> panel, String state) {
        if (panel == null || !panel.isValid()) return false;
        var block = panel.getStore().getComponent(panel, BlockEntity.getComponentType());
        var active = BlockType.getAssetMap().getAsset(PANEL).getBlockForState(state);
        return active != null && block != null && active.getId().equals(block.getBlockTypeKey());
    }

    private static boolean inside(BoundingBox bounds, Vector3d relative) {
        return bounds.getBoundingBox().containsPosition(relative.x, relative.y, relative.z);
    }

    @Nullable
    private Ref<EntityStore> find(Stand bay, boolean passenger) {
        int dx = bay.x, dz = bay.z + (passenger ? 1 : 0);
        String id = passenger ? SEAT : bay.fitting;
        var expected = new Vector3d(x + dx + .5, y + (bay == GLUED && !passenger ? 2.5 : 1.5), z + dz + .5);
        if (bay.slope()) {
            // The fitting sits one local block above a bogie halfway up the 45-degree ramp.
            double lift = (.5 - 4 / 32d) * (Math.sqrt(2) - 1);
            expected.set(x + dx + .5 - Math.sqrt(.5), y + 1 + lift + Math.sqrt(.5), z + dz + .5);
        }
        var ref = target(test, world, id, expected);
        if (ref == null) return null;
        var store = ref.getStore();
        var actions = store.getComponent(ref, Interactions.getComponentType());
        var key = actions == null ? null : actions.getInteractionId(InteractionType.Use);
        var root = key == null ? null : RootInteraction.getAssetMap().getAsset(key);
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var turn = store.getComponent(ref, TransformComponent.getComponentType()).getRotation();
        if (FITTED.contains(bay)) {
            var nose = turn.transform(new Vector3d(0, 0, -1));
            var facing = new Vector3d(bay.facing.dx, bay.slope() ? 1 : 0, bay.facing.dz).normalize();
            test.expect(nose.distanceSquared(facing) < .0001,
                "fitting faces the physical front on gauge " + bay.gauge + " track " + bay.facing + " · actual nose " + nose);
        }
        boolean console = PANEL.equals(id);
        String hint = console ? "kinetic.interactionHints.controls" : "kinetic.interactionHints.board";
        test.expect(root != null && root.toPacket().requireNewClick && root.getInteractionIds().length == 1
            && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof RailSeatTargets.Board
            && hint.equals(actions.getInteractionHint()) && store.getComponent(ref, Intangible.getComponentType()) == null
            && store.getComponent(ref, NetworkId.getComponentType()) != null && bounds != null,
            "native Use and hint on " + id + " facing " + bay.facing);
        if (bounds != null && console) {
            for (var keycap : Key.values()) {
                test.expect(inside(bounds, turn.transform(keycap.local(1))), "Use covers " + keycap + " facing " + bay.facing);
            }
            test.expect(inside(bounds, turn.transform(new Vector3d(.49, .2, .28)))
                && inside(bounds, turn.transform(new Vector3d(-.49, .2, -.42)))
                && inside(bounds, turn.transform(local(13, 29, 12)))
                && inside(bounds, turn.transform(local(-13, 31, 12))),
                "the target covers the full desk, rear gauge and throttle");
        } else if (bounds != null) {
            test.expect(inside(bounds, turn.transform(new Vector3d(0, -.125, 0)))
                && inside(bounds, turn.transform(new Vector3d(0, .4, 0)))
                && inside(bounds, turn.transform(new Vector3d(.4, .4, .35))),
                "native Use covers the passenger cushion and backrest facing " + bay.facing);
        }
        var active = contacts(bay);
        if (FITTED.contains(bay)) {
            var rail = Rail.at(world, x + bay.x, y, z + bay.z);
            double width = bay.gauge == Rail.COMPACT ? .25 : bay.gauge == Rail.WIDE ? 40d / 32 : 30d / 32;
            double height = bay.gauge != Rail.COMPACT && console ? .75 : .625;
            double depth = bay.gauge == Rail.COMPACT ? 9d / 32 : .5;
            test.expect(rail != null && new ItemStack(CartWorks.bogie(bay.gauge)).equals(rail.frame())
                && active.size() == 1 + (console ? PANEL_PARTS : CHAIR_PARTS)
                && RailPlatformTests.hard(active.getFirst(), width, height, depth) == null,
                "a short frame keeps its original size under " + id + " on gauge " + bay.gauge);
        }
        SeatCollisionTests.check(test, active, id, ref);
        return ref;
    }

    /** The model's operating side is -Z, and the native prop uses the opposite horizontal axes. */
    enum Key {
        REVERSE(10, 29, -3), BRAKE(0, 29, -3), AHEAD(-10, 29, -3), HORN(0, 32, 9);

        final int x, y, z;
        Key(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }

        Vector3d local(int inset) { return RailSeatTargetTests.local(x, y - inset, z); }
    }

    private static Vector3d local(double x, double y, double z) {
        return new Vector3d(-x, y - 16, -z).div(32);
    }

    private static Vector3d worldPoint(Ref<EntityStore> prop, Vector3d local) {
        var pose = prop.getStore().getComponent(prop, TransformComponent.getComponentType());
        return pose.getRotation().transform(local).add(pose.getPosition());
    }

    static boolean press(Ref<EntityStore> actor, @Nullable Ref<EntityStore> prop, Key key) {
        return aim(actor, prop, key.local(0), true);
    }

    private static boolean seat(Ref<EntityStore> actor, @Nullable Ref<EntityStore> prop) {
        return aim(actor, prop, new Vector3d(0, -.125, 0), true);
    }

    @Nullable
    private static Vector3d eye(Ref<EntityStore> actor) {
        var store = actor.getStore();
        var model = store.getComponent(actor, ModelComponent.getComponentType());
        if (model == null || model.getModel() == null) return BlockHit.eye(store, actor);
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        return new Vector3d(feet).add(0, model.getModel().getEyeHeight(actor, store), 0);
    }

    /** Exercise the same native Use with an explicit entity or only the player's view ray. */
    private static boolean aim(Ref<EntityStore> actor, @Nullable Ref<EntityStore> prop, Vector3d local, boolean explicit) {
        if (prop == null || !prop.isValid()) return false;
        var eye = eye(actor);
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        if (eye == null || head == null) return false;
        head.setRotation(Rotation3f.lookAt(eye, worldPoint(prop, local)));
        boolean[] used = new boolean[1];
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!actor.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, buffer);
                if (explicit) context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, prop);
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
        test.expect(before.size() == active.size() + CHAIR_PARTS && active.equals(before.stream().filter(Ref::isValid).toList())
            && SeatCollisionTests.clear(actor, active),
            "boarding clears only the selected passenger's nine pieces, keeping nearby contacts stable");
    }

    /** One empty rail would normally let either end pull the other train alongside. */
    private void occupiedPull(Ref<EntityStore> actor) {
        int coach = x + GLUED.x, other = coach - 2, row = z + GLUED.z;
        var original = pivot(actor);
        var before = contacts(GLUED);
        var frame = hand(CartWorks.bogie(GLUED.gauge));
        if (!test.expect(RailOrders.use(world, other, y, row, frame, SLOT, true) == RailOrders.Result.PARKED
            && ItemStack.isEmpty(frame.getItemStack(SLOT)), "park a separate bogie within reach of the occupied coach")) return;
        test.expect(RailOrders.wrench(world, other, y, row, true) == RailOrders.Result.BUSY
            && RailOrders.wrench(world, coach, y, row, true) == RailOrders.Result.BUSY,
            "a passenger prevents a pull from either end of the gap");
        var parked = Rail.at(world, coach, y, row);
        var neighbour = Rail.at(world, other, y, row);
        var gap = Rail.at(world, coach - 1, y, row);
        test.expect(parked != null && parked.parked() && !parked.coupled() && parked.body() != null
            && neighbour != null && neighbour.parked() && !neighbour.coupled() && gap != null && !gap.occupied()
            && original != null && original.equals(pivot(actor)) && contacts(GLUED).equals(before),
            "the parked floor and occupied seat stay on their original frame after both attempts");
        test.expect(RailOrders.use(world, other, y, row, frame, SLOT, true) == RailOrders.Result.RECOVERED
            && new ItemStack(CartWorks.bogie(GLUED.gauge)).equals(frame.getItemStack(SLOT)),
            "recover the independent bogie once without disturbing the passenger");
    }

    void use(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        var initialLook = new Rotation3f(head.getRotation());
        var locked = new AtomicInteger();
        var uuid = player.ref().getUuid();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (uuid.equals(who.getUuid()) && packet instanceof SetServerCamera camera && camera.isLocked) {
                locked.incrementAndGet();
            }
        });
        var full = contacts(GLUED);
        var contactsBeforeFar = new ArrayList<Ref<EntityStore>>();
        player.keepUp(true);
        player.stand(x + GLUED.x + .5, y, z + GLUED.z + 3.5);
        test.later(3, () -> {
            test.expect(!press(actor, props.getFirst(), Key.AHEAD), "a remote console cannot be operated by its entity ID");
            var passenger = find(GLUED, true);
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 2, "Rock_Stone", UP);
            test.expect(!seat(actor, passenger), "a platform wall blocks the direct seat hit");
            test.place(x + GLUED.x, y + 1, z + GLUED.z + 2, "air", UP);
            test.expect(seat(actor, passenger), "request the glued chair beside the controls");
        });
        test.later(8, () -> {
            var store = actor.getStore();
            var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
            test.expect(RailRiders.riding(world, actor) && store.getComponent(actor, MountedComponent.getComponentType()) != null
                && !player.hasPage() && feet.distanceSquared(x + GLUED.x + .5, y + 1, z + GLUED.z + 1.5) < .01,
                "the hit selects the passenger chair beside an independent console");
            checkPassenger(actor, full);
            occupiedPull(actor);
            find(GLUED, false);
            find(FAR_SEAT, false);
            head.setRotation(new Rotation3f(.21f, -1.13f, 0));
        });
        test.later(12, () -> {
            checkPassenger(actor, full);
            test.expect(pivot(actor) != null && Math.abs(head.getRotation().pitch() - .21) < .001
                && Math.abs(head.getRotation().yaw() + 1.13) < .001 && !player.hasPage(),
                "a mounted passenger can turn and tilt their head without opening train controls");
            RailRiders.leave(world, actor);
        });
        test.later(14, () -> player.stand(x + FAR_SEAT.x + .5, y, z + FAR_SEAT.z + 2.5));
        test.later(18, () -> {
            find(GLUED, true);
            contactsBeforeFar.addAll(contacts(GLUED));
            test.expect(contactsBeforeFar.size() == full.size(), "the vacated passenger seat is solid again");
            test.expect(seat(actor, find(FAR_SEAT, false)),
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
        test.later(28, () -> fittedControls(player, actor, () -> {
            PacketAdapters.deregisterOutbound(watcher);
            test.expect(locked.get() == 0, "passengers and standing operators retain camera control");
            head.setRotation(initialLook);
            then.run();
        }));
    }

    private boolean standing(PretendPlayer player) {
        var actor = player.ref().getReference();
        return !player.hasPage() && !RailRiders.riding(world, actor)
            && actor.getStore().getComponent(actor, MountedComponent.getComponentType()) == null;
    }

    private void fittedControls(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        var bay = MIDDLE;
        int column = x + bay.x, row = z + bay.z;
        var before = contacts(bay);
        var center = new Vector3d(column + .5, y + 1.5, row + .5);
        var original = props.getFirst();
        var desk = original == null || !original.isValid() ? null : new Desk(original, before);
        player.stand(column - 1.5, y + .875, row + .5);
        test.later(3, () -> {
            var panel = find(bay, false);
            var loose = Blocks.type(world, column + 1, y, row + 3);
            test.expect(loose != null && PANEL.equals(loose.getId())
                && !RailRiders.board(world, actor, column + 1, y, row + 3) && standing(player),
                "a freestanding panel is not a mount");
            test.expect(!RailRiders.board(world, actor, column, y, row) && standing(player),
                "a control stand cannot be claimed as a passenger mount");
            test.place(column - 1, y + 1, row, "Rock_Stone", UP);
            test.place(column - 1, y + 2, row, "Rock_Stone", UP);
            test.expect(!press(actor, panel, Key.AHEAD), "an exact switch ray cannot pass through a wall");
            test.place(column - 1, y + 2, row, "air", UP);
            test.place(column - 1, y + 1, row, "air", UP);
            player.stand(column - .5, y + .875, row + .5 - 5d / 32);
            test.expect(!aim(actor, panel, local(5, 25, -3), true),
                "a ray down the seam between Reverse and Brake selects neither switch");
            player.stand(column - .5, y + .875, row + .5);
            test.expect(!aim(actor, panel, local(10.5, 30, 8), true)
                && !aim(actor, panel, local(-10.5, 32, 8), true),
                "the gauge and throttle beside the horn never sound it or select a direction");
            test.expect(!aim(actor, panel, local(0, 21, -10), true)
                && RailRiders.command(world, column, y, row) == 0 && standing(player),
                "the low apron under the switches has no action");
            test.expect(aim(actor, panel, Key.HORN.local(0), false),
                "F finds the horn on a reversed middle car from the reticle alone");
            test.expect(!press(actor, panel, Key.AHEAD), "a second delivery in the same tick cannot change throttle");
        });
        test.later(4, () -> {
            // Approach across the left side of the desk with the cap still depressed.
            player.stand(column + .5, y + .875, row - .45);
            test.expect(aim(actor, original, local(5.5, 31, 9), true),
                "a fresh horn press on the next tick reaches the outer side of the lowered cap");
        });
        test.later(6, () -> {
            test.expect(lit(find(bay, false), "Horn") && standing(player)
                && RailRiders.command(world, column, y, row) == 0 && desk != null && desk.stable(center, contacts(bay)),
                "the horn lights without moving the desk, its targeting bounds or any solid contact");
        });
        test.later(16, () -> {
            var old = find(bay, false);
            test.expect(lit(old, "Brake") && standing(player) && desk != null && desk.stable(center, contacts(bay)),
                "the horn releases to the parked brake with the same idle pose and identities");
            var hand = new SimpleItemContainer((short) 1);
            test.expect(RailRiders.fitting(world, column, y, row, hand, SLOT)
                && new ItemStack(PANEL, 1).equals(hand.getItemStack(SLOT)) && !press(actor, old, Key.AHEAD),
                "taking back one paid console invalidates its hit before the next render pass");
            test.later(3, () -> {
                test.expect(old != null && !old.isValid() && standing(player),
                    "no selectable ghost after removing the controls");
                test.expect(before.size() == 1 + PANEL_PARTS && contacts(bay).equals(List.of(before.getFirst()))
                    && before.stream().skip(1).noneMatch(Ref::isValid),
                    "taking back the controls removes each hard detail and leaves the chassis alone");
            });
        });
        test.later(21, () -> {
            var panel = find(SLOPE_PANEL, false);
            var eye = eye(actor);
            if (panel == null || eye == null) return;
            double height = eye.y - actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition().y;
            var from = worldPoint(panel, new Vector3d(0, 36, 44).div(32));
            player.stand(from.x, from.y - height, from.z);
            test.expect(press(actor, panel, Key.HORN), "the tilted horn accepts its physical ray on a one-in-one climb");
        });
        test.later(24, () -> {
            test.expect(lit(find(SLOPE_PANEL, false), "Horn") && standing(player),
                "the ray on a pitched console reaches the horn without touching the three direction switches");
            driveGlued(player, actor, then);
        });
    }

    private void driveGlued(PretendPlayer player, Ref<EntityStore> actor, Runnable then) {
        int start = x + GLUED.x, row = z + GLUED.z;
        // The stone station can attract natural spawns while other suites run. An NPC
        // on the rails correctly stops the train before the moving-seat test can begin.
        var store = world.getEntityStore().getStore();
        var low = new Vector3d(start - 2, y, row - 2);
        var high = new Vector3d(start + FAR_OFFSET + 3, y + 4, row + 5);
        for (var ref : Creatures.touching(world, low, high)) {
            var npc = store.getComponent(ref, NPCComponent.getComponentType());
            if (npc != null && store.getComponent(ref, PlayerRef.getComponentType()) == null) {
                test.log("Clearing " + npc.getRoleName() + " from the boarding test lane");
                store.removeEntity(ref, RemoveReason.REMOVE);
            }
        }
        var full = contacts(GLUED);
        var original = find(GLUED, false);
        var desk = original == null ? null : new Desk(original, full);
        player.stand(start + .5, y + 2, row - .5);
        test.later(3, () -> {
            var floor = full.stream().filter(ref -> ref.getStore().getComponent(ref, TransformComponent.getComponentType())
                .getPosition().y < y + 2 - 1e-5).toList();
            test.expect(Math.abs(RailPlatformTests.highest(floor, start + .5, row + .5) - y - 2) < 1e-5
                && Math.abs(RailPlatformTests.highest(floor, start + .5, row - .5) - y - 2) < 1e-5
                && SeatCollisionTests.clear(actor, full), "solid floor continues under the console and its operator");
            test.expect(aim(actor, original, local(-12, 27, -8), true),
                "press the front face of the green bevel on a sideways glued console");
        });
        // Feed the same relative footsteps a walking client would send. No passenger pivot is involved.
        for (int tick = 4; tick <= 53; tick++) {
            int sample = tick;
            test.later(tick, () -> {
                if (full.isEmpty() || !full.getFirst().isValid()) return;
                var at = actor.getStore().getComponent(full.getFirst(), TransformComponent.getComponentType()).getPosition();
                int cell = (int) Math.floor(at.x);
                var active = RailPlatforms.entities(world, cell, y, row);
                player.stand(at.x, y + 2, row - .25);
                if (sample == 12 || sample == 23 || sample == 45) {
                    int sign = sample < 35 ? 1 : -1;
                    var panel = panel(test, world, new Vector3d(at.x, y + 2.5, row + .5));
                    test.expect(at.x > start + .5 && at.x < start + 2.5 && standing(player)
                        && desk != null && desk.stable(new Vector3d(at.x, y + 2.5, row + .5), active)
                        && SeatCollisionTests.clear(actor, active) && RailRiders.command(world, cell, y, row) == sign
                        && lit(panel, sign > 0 ? "Ahead" : "Reverse"),
                        "the glued desk and both chairs follow the walking deck in direction " + sign + " tick " + sample
                            + " at offset " + (at.x - start - .5) + " with command " + RailRiders.command(world, cell, y, row));
                    if (panel != null) SeatCollisionTests.check(test, active, PANEL, panel);
                    SeatCollisionTests.sideSeat(test, active, new Vector3d(at.x, y + 1.5, row + 1.5));
                }
                if (sample == 35 || sample == 53) {
                    var key = sample == 35 ? Key.REVERSE : Key.BRAKE;
                    var edge = sample == 35 ? local(13.5, 29, -3) : local(3.5, 29, -7.5);
                    test.expect(aim(actor, original, edge, true), "press the outer lip of the " + key + " switch");
                }
            });
        }
        test.later(69, () -> {
            var active = contacts(GLUED);
            var rail = Rail.at(world, start, y, row);
            test.expect(rail != null && rail.occupied() && rail.parked() && rail.phase() == 0 && active.equals(full)
                && desk != null && desk.stable(new Vector3d(start + .5, y + 2.5, row + .5), active)
                && lit(find(GLUED, false), "Brake") && standing(player),
                "the gold brake centres the returning coach with every contact intact");
            boardAtJoint(player, actor, full, then);
        });
    }

    /** Select the outer chair as the pivot is about to change cells. Its own surface is within
     * reach of the platform, but the controlling bogie is more than seven blocks away. */
    private void boardAtJoint(PretendPlayer player, Ref<EntityStore> actor, List<Ref<EntityStore>> full, Runnable then) {
        int start = x + GLUED.x, row = z + GLUED.z;
        var attempts = new AtomicInteger();
        player.stand(start + .5, y + 2, row - .25);
        test.expect(press(actor, find(GLUED, false), Key.AHEAD), "send the coach past the waiting passenger");
        test.later(1, () -> player.stand(start + FAR_OFFSET + 1, y, row + 2.5));
        for (int tick = 2; tick <= 10; tick++) {
            test.later(tick, () -> {
                var rail = Rail.at(world, start, y, row);
                if (rail == null || rail.phase() != 5 || rail.heading() != EAST || !attempts.compareAndSet(0, 1)) return;
                var center = new Vector3d(start + .5 + 5d / 12 + FAR_OFFSET, y + 1.5, row + .5);
                test.expect(seat(actor, target(test, world, SEAT, center)), "F hits the distant chair one phase before handoff");
            });
        }
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        test.later(12, () -> {
            test.expect(attempts.get() == 1 && pivot(actor) != null, "the original chair is mounted after handoff");
            head.setRotation(new Rotation3f(.15f, 1.4f, 0));
        });
        test.later(18, () -> {
            if (full.isEmpty() || !full.getFirst().isValid()) {
                test.expect(false, "the moving coach retains its original frame");
                return;
            }
            var frame = actor.getStore().getComponent(full.getFirst(), TransformComponent.getComponentType()).getPosition();
            var feet = actor.getStore().getComponent(actor, TransformComponent.getComponentType()).getPosition();
            int cell = (int) Math.floor(frame.x);
            var active = RailPlatforms.entities(world, cell, y, row);
            test.expect(frame.x > start + 1.5 && frame.x < start + 2.5 && pivot(actor) != null && !player.hasPage()
                && feet.distanceSquared(frame.x + FAR_OFFSET, y + 1, row + .5) < 1e-6
                && Math.abs(head.getRotation().yaw() - 1.4) < .001 && Math.abs(head.getRotation().pitch() - .15) < .001
                && RailRiders.command(world, cell, y, row) == 1, "free look and exact chair position survive rolling travel");
            test.expect(active.size() + CHAIR_PARTS == full.size()
                && active.equals(full.stream().filter(Ref::isValid).toList()) && SeatCollisionTests.clear(actor, active),
                "a moving mount releases only its own chair's hard contacts");
            SeatCollisionTests.sideSeat(test, active, new Vector3d(frame.x, y + 1.5, row + 1.5));
            RailRiders.leave(world, actor);
        });
        test.later(31, () -> {
            var restored = RailPlatforms.entities(world, start + 2, y, row);
            test.expect(standing(player) && !restored.isEmpty() && restored.size() == full.size()
                && restored.getFirst().equals(full.getFirst()), "the chair is solid again after the passenger leaves");
            if (!restored.isEmpty()) {
                var frame = actor.getStore().getComponent(restored.getFirst(), TransformComponent.getComponentType());
                SeatCollisionTests.sideSeat(test, restored,
                    new Vector3d(frame.getPosition().x + FAR_OFFSET, y + 1.5, row + .5));
                test.expect(SeatCollisionTests.clear(actor, restored), "the restored chair clears the dismounted passenger");
            }
            player.stand(x + 2.5, y + 1, z + 2.5);
            for (var bay : FITTED) prepare(bay, false);
            prepare(GLUED, false);
            test.later(9, () -> {
                test.expect(full.stream().noneMatch(Ref::isValid) && restored.stream().noneMatch(Ref::isValid),
                    "the removed coach leaves no hard surfaces");
                DroppedItems.collect(world, new Vector3d(x + 1, y - 1, z + 1), new Vector3d(x + 29, y + 5, z + 30),
                    ContainerPort.of(new SimpleItemContainer((short) 48)));
                then.run();
            });
        });
    }
}
