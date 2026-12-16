package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.Packet;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.protocol.packets.interaction.Dismount;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PacketFilter;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketFilter;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.Interactions;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Give the visible chair itself a native Use action. Nothing else is spawned or saved. */
public final class RailSeatTargets {
    private static final String ROOT = "Kinetic_Rail_Board";
    private static final int UNSPECIFIED_MOUNT = new Dismount().mountEntityId;
    private static ComponentType<EntityStore, Target> type;
    private static PacketFilter input;
    private static final Map<Ref<EntityStore>, Cab> DRIVERS = Collections.synchronizedMap(new WeakHashMap<>());

    private RailSeatTargets() {}

    /** The link dies with its prop. A copied entity cannot impersonate the original. */
    private record Target(Wagon wagon, RailSeat seat, BlockProp prop, Rotation3f turn) implements Component<EntityStore> {
        @Override public Target clone() { return new Target(wagon, seat, prop, new Rotation3f(turn)); }

        boolean installed() {
            if (seat.part() == null) return wagon.fitting != null && seat.id().equals(wagon.fitting.getItemId());
            if (wagon.body == null) return false;
            for (var current : wagon.body.parts()) if (current == seat.part()) return true;
            return false;
        }
    }

    public static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerComponent(Target.class,
            () -> new Target(null, null, null, new Rotation3f()));
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticRailBoard", Board.class, Board.CODEC);
        input = PacketAdapters.registerInbound((PlayerPacketFilter) RailSeatTargets::mountedInput);
    }

    public static void shutdown() {
        if (input != null) PacketAdapters.deregisterInbound(input);
        input = null;
        DRIVERS.clear();
    }

    // The packet thread only needs the identity of a confirmed driver and the pivot's network ID.
    // Neither this index nor an abandoned world can keep the other alive.
    private record Cab(WeakReference<World> world, WeakReference<RailRide> ride, int network, AtomicBoolean pending) {}

    static void driving(World world, RailRide ride, int network) {
        if (ride.driver) {
            DRIVERS.put(ride.rider,
                new Cab(new WeakReference<>(world), new WeakReference<>(ride), network, new AtomicBoolean()));
        }
    }

    static void departed(RailRide ride) {
        if (ride.driver) DRIVERS.computeIfPresent(ride.rider, (ref, cab) -> cab.ride.get() == ride ? null : cab);
    }

    /** The mounted Use key can arrive as a native Dismount without a seat or rail interaction. */
    private static boolean mountedInput(PlayerRef player, Packet packet) {
        if (!(packet instanceof Dismount key)) return false;
        var actor = player.getReference();
        var cab = actor == null ? null : DRIVERS.get(actor);
        // An unspecified ID refers only to this player's registered ride. Never consume a foreign mount ID.
        if (cab == null || key.mountEntityId != cab.network && key.mountEntityId != UNSPECIFIED_MOUNT) return false;
        var world = cab.world.get();
        var ride = cab.ride.get();
        if (world == null || ride == null || ride.leaving || !world.isAlive()) return false;
        if (!cab.pending.compareAndSet(false, true)) return true;
        try {
            world.execute(() -> {
                try {
                    if (DRIVERS.get(actor) == cab && player.getReference() == actor && ride.valid()) {
                        RailRiders.reopen(world, actor);
                    }
                } finally {
                    cab.pending.set(false);
                }
            });
            return true;
        } catch (RejectedExecutionException stopped) {
            cab.pending.set(false);
            return false;
        }
    }

    static void attach(World world, Wagon wagon, @Nullable WagonBody.Part part, BlockProp prop) {
        var ref = prop.live(world);
        if (ref == null || wagon.spacer) return;
        var store = ref.getStore();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        var turn = transform.getRotation();
        var existing = store.getComponent(ref, type);
        String id = part == null ? wagon.fitting.getItemId() : part.id();
        if (existing != null && existing.wagon == wagon && existing.prop == prop
            && existing.seat.part() == part && existing.seat.id().equals(id)) {
            // Wait one replication tick before pointing a client's camera at a new entity.
            if (RailSeat.CAB.equals(id)) RailRiders.displayedCab(world, wagon, part, ref);
            if (existing.turn.equals(turn)) return;
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            if (bounds != null) {
                bounds.setBoundingBox(RailSeatSight.bounds(turn));
                existing.turn.set(turn);
                return;
            }
        }

        // The entity origin is the middle of the seat block. RailPlatforms owns the walking surface.
        var interactions = new Interactions();
        interactions.setInteractionId(InteractionType.Use, ROOT);
        interactions.setInteractionHint("kinetic.interactionHints.board");
        if (store.getComponent(ref, NetworkId.getComponentType()) == null) {
            store.addComponent(ref, NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
        }
        store.tryRemoveComponent(ref, Intangible.getComponentType());
        store.putComponent(ref, BoundingBox.getComponentType(), new BoundingBox(RailSeatSight.bounds(turn)));
        store.putComponent(ref, Interactions.getComponentType(), interactions);
        store.putComponent(ref, Interactable.getComponentType(), Interactable.INSTANCE);
        store.putComponent(ref, type, new Target(wagon, new RailSeat(id, part), prop, new Rotation3f(turn)));
    }

    /** Validate the live native target before asking the mount system to board after the command buffer flushes. */
    public static boolean use(CommandBuffer<EntityStore> entities, InteractionContext context) {
        var world = entities.getExternalData().getWorld();
        var actor = context.getEntity();
        if (!world.isInThread() || actor == null || !actor.isValid() || actor.getStore() != entities.getStore()) return false;
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !actor.equals(player.getReference())) return false;
        // A driver's own controls take precedence over the passing carriage under the reticle.
        if (RailRiders.reopen(world, actor)) return true;
        var ref = context.getTargetEntity();
        // Use can be forwarded without the original entity metadata. Only accept a visible seat on the same ray.
        if (ref == null) ref = TargetUtil.getTargetVisibleEntity(actor, 6f, type, entities);
        if (ref == null || !ref.isValid() || ref.getStore() != entities.getStore()) return false;
        var target = entities.getComponent(ref, type);
        if (target == null || target.prop == null || !ref.equals(target.prop.live(world))) return false;

        // Reject remote hits before resolving up to 128 linked cells or the carried parts.
        var prop = entities.getComponent(ref, TransformComponent.getComponentType());
        var feet = entities.getComponent(actor, TransformComponent.getComponentType());
        if (prop == null || feet == null || !prop.getPosition().isFinite() || !feet.getPosition().isFinite()
            || feet.getPosition().distanceSquared(prop.getPosition()) > 36) return false;

        var car = target.wagon;
        long pos = car.displayPos;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.car != car || car.spacer || !target.installed()
            || Train.find(world, pos, rail) == null) return false;
        var seat = target.seat;
        var pose = seat.at(world, pos, car);
        var eye = BlockHit.eye(entities, actor);
        if (eye == null || !pose.center().isFinite() || !prop.getPosition().equals(pose.center(), .001)
            || !RailSeatSight.visible(eye, pose.center(), prop.getRotation(), seat.cab(),
                (x, y, z) -> Blocks.type(world, x, y, z) == BlockType.EMPTY)) {
            return false;
        }
        return RailRiders.requestSeat(world, actor, pos, car, seat);
    }

    public static final class Board extends SimpleInstantInteraction {
        private static final BuilderCodec<Board> CODEC = BuilderCodec
            .builder(Board.class, Board::new, SimpleInstantInteraction.CODEC)
            .documentation("Board the selected passenger seat or cab.").build();
        private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

        @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

        @Override
        protected void firstRun(@Nonnull InteractionType action, @Nonnull InteractionContext context,
                                @Nonnull CooldownHandler cooldown) {
            context.getState().state = InteractionState.Failed;
            var entities = context.getCommandBuffer();
            if (action != InteractionType.Use || entities == null) return;
            try {
                if (use(entities, context)) context.getState().state = InteractionState.Finished;
            } catch (RuntimeException | LinkageError error) {
                LOGGER.atSevere().withCause(error).log("Could not use a train seat");
            }
        }
    }
}
