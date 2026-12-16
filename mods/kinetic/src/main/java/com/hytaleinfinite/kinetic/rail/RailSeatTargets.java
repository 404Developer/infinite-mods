package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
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
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Give the visible chair itself a native Use action. Nothing else is spawned or saved. */
public final class RailSeatTargets {
    private static final String ROOT = "Kinetic_Rail_Board";
    private static ComponentType<EntityStore, Target> type;

    private RailSeatTargets() {}

    /** Immutable linkage dies with this prop. A copied entity cannot impersonate the original. */
    private record Target(Wagon wagon, RailSeat seat, BlockProp prop) implements Component<EntityStore> {
        @Override public Target clone() { return this; }

        boolean installed() {
            if (seat.part() == null) return wagon.fitting != null && seat.id().equals(wagon.fitting.getItemId());
            if (wagon.body == null) return false;
            for (var current : wagon.body.parts()) if (current == seat.part()) return true;
            return false;
        }
    }

    public static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerComponent(Target.class, () -> new Target(null, null, null));
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticRailBoard", Board.class, Board.CODEC);
    }

    static void attach(World world, Wagon wagon, @Nullable WagonBody.Part part, BlockProp prop) {
        var ref = prop.live(world);
        if (ref == null) return;
        var store = ref.getStore();
        var existing = store.getComponent(ref, type);
        String id = part == null ? wagon.fitting.getItemId() : part.id();
        if (existing != null && existing.wagon == wagon && existing.prop == prop
            && existing.seat.part() == part && existing.seat.id().equals(id)) return;

        // The model origin is the middle of its block, not the feet of a standing character.
        // The native physics provider stays non-colliding. RailPlatforms owns the walking surface.
        var interactions = new Interactions();
        interactions.setInteractionId(InteractionType.Use, ROOT);
        interactions.setInteractionHint("kinetic.interactionHints.board");
        if (store.getComponent(ref, NetworkId.getComponentType()) == null) {
            store.addComponent(ref, NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
        }
        store.tryRemoveComponent(ref, Intangible.getComponentType());
        store.putComponent(ref, BoundingBox.getComponentType(), new BoundingBox(new Box(-.5, -.5, -.5, .5, .5, .5)));
        store.putComponent(ref, Interactions.getComponentType(), interactions);
        store.putComponent(ref, Interactable.getComponentType(), Interactable.INSTANCE);
        store.putComponent(ref, type, new Target(wagon, new RailSeat(id, part), prop));
    }

    /** Validate the live native target before asking the mount system to board after the command buffer flushes. */
    public static boolean use(CommandBuffer<EntityStore> entities, InteractionContext context) {
        var world = entities.getExternalData().getWorld();
        var actor = context.getEntity();
        if (!world.isInThread() || actor == null || !actor.isValid() || actor.getStore() != entities.getStore()) return false;
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !actor.equals(player.getReference())) return false;
        var ref = context.getTargetEntity();
        // Use can be forwarded without the original entity metadata. Only accept a visible seat on the same ray.
        if (ref == null) ref = TargetUtil.getTargetVisibleEntity(actor, 6f, type, entities);
        if (ref == null || !ref.isValid() || ref.getStore() != entities.getStore()) return false;
        var target = entities.getComponent(ref, type);
        if (target == null || target.prop == null || !ref.equals(target.prop.live(world))) return false;

        var car = target.wagon;
        long pos = car.displayPos;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.car != car || !target.installed()) return false;
        var seat = target.seat;
        var pose = seat.at(world, pos, car);
        var prop = entities.getComponent(ref, TransformComponent.getComponentType());
        var feet = entities.getComponent(actor, TransformComponent.getComponentType());
        var eye = BlockHit.eye(entities, actor);
        if (prop == null || feet == null || eye == null || !pose.center().isFinite()
            || !prop.getPosition().equals(pose.center(), .001)
            || feet.getPosition().distanceSquared(pose.center()) > 36
            || !RailSeatSight.clear(eye, pose.center(), (x, y, z) -> Blocks.type(world, x, y, z) == BlockType.EMPTY)) {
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
