package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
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
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Use the visible prop itself, whether the player is walking on the deck or standing beside it. */
public final class RailSeatTargets implements Resource<EntityStore> {
    private static final String ROOT = "Kinetic_Rail_Board";
    private static ComponentType<EntityStore, Target> type;
    private static ResourceType<EntityStore, RailSeatTargets> registry;

    // Only the world thread uses these. Neither index keeps a retired prop or player alive.
    private final Set<BlockProp> props = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<Ref<EntityStore>, Long> used = new WeakHashMap<>();

    private RailSeatTargets() {}

    @Override public RailSeatTargets clone() { return new RailSeatTargets(); }

    private enum Result { MISS, BLOCKED, USED }

    /** The link dies with its prop. A copied entity cannot impersonate the original. */
    private record Target(Wagon wagon, RailSeat seat, BlockProp prop, RailSeatMotion motion, String visual) implements Component<EntityStore> {
        @Override public Target clone() { return new Target(wagon, seat, prop, motion.copy(), visual); }
    }

    public static void setup(JavaPlugin plugin) {
        registry = plugin.getEntityStoreRegistry().registerResource(RailSeatTargets.class, RailSeatTargets::new);
        type = plugin.getEntityStoreRegistry().registerComponent(Target.class,
            () -> new Target(null, null, null, new RailSeatMotion(), ""));
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticRailBoard", Board.class, Board.CODEC);
        RailControlInput.start();
    }

    public static void shutdown() { RailControlInput.stop(); }

    static void attach(World world, Wagon wagon, @Nullable WagonBody.Part part, BlockProp prop) {
        var ref = prop.live(world);
        if (ref == null || wagon.spacer) return;
        var store = ref.getStore();
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) return;
        var turn = transform.getRotation();
        var existing = store.getComponent(ref, type);
        String id = part == null ? wagon.fitting.getItemId() : part.id();
        boolean controls = RailSeat.CAB.equals(id);
        boolean fitting = part != null && CoachFittings.handles(id);
        String visual = fitting ? CoachFittings.model(wagon, part) : id;
        if (existing != null && existing.wagon == wagon && existing.prop == prop
            && existing.seat.part() == part && existing.seat.id().equals(id)) {
            boolean rotated = !existing.motion.current().turn.equals(turn);
            existing.motion.move(world.getTick(), transform.getPosition(), turn);
            if (!rotated && existing.visual.equals(visual)) return;
            if (!existing.visual.equals(visual)) {
                store.putComponent(ref, type, new Target(wagon, existing.seat, prop, existing.motion, visual));
            }
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            if (bounds != null) {
                bounds.setBoundingBox(RailSeatSight.bounds(turn, visual));
                return;
            }
        }

        // The entity origin is the middle of the block. RailPlatforms owns the walking surface.
        var interactions = new Interactions();
        boolean crank = CarriedProduction.CRANK.equals(id);
        interactions.setInteractionId(InteractionType.Use, crank ? "Kinetic_Rail_Crank" : ROOT);
        interactions.setInteractionHint(controls ? "kinetic.interactionHints.controls"
            : fitting ? "kinetic.interactionHints.onboardSwitch"
            : crank ? "kinetic.interactionHints.crank"
            : CarriedProduction.BASIN.equals(id) ? "kinetic.interactionHints.basin"
            : CarriedProduction.CRAFTER.equals(id) ? "kinetic.interactionHints.crafter"
            : CarriedProduction.MILL.equals(id) ? "kinetic.interactionHints.millstone"
            : RailCargo.tank(id) ? "kinetic.interactionHints.tank"
            : RailCargo.accessible(id) ? "kinetic.interactionHints.onboardCargo" : "kinetic.interactionHints.board");
        if (store.getComponent(ref, NetworkId.getComponentType()) == null) {
            store.addComponent(ref, NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
        }
        store.tryRemoveComponent(ref, Intangible.getComponentType());
        store.putComponent(ref, BoundingBox.getComponentType(), new BoundingBox(RailSeatSight.bounds(turn, visual)));
        store.putComponent(ref, Interactions.getComponentType(), interactions);
        store.putComponent(ref, Interactable.getComponentType(), Interactable.INSTANCE);
        var motion = new RailSeatMotion(world.getTick(), transform.getPosition(), turn);
        store.putComponent(ref, type, new Target(wagon, new RailSeat(id, part), prop, motion, visual));
        store.getResource(registry).props.add(prop);
    }

    private record Pick(Ref<EntityStore> ref, Target target, Vector3d center, RailSeatSight sight, RailSeatSight.Hit hit) {}

    /** Forwarded block Use may lack target metadata. Check only live props in this world. */
    @Nullable
    private Pick nearest(World world, CommandBuffer<EntityStore> entities, RailSeatSight sight) {
        Pick first = null;
        for (var prop : props) {
            var ref = prop.live(world);
            if (ref == null) continue;
            var candidate = pick(world, entities, sight, ref);
            if (candidate != null && (first == null || candidate.hit.distance() < first.hit.distance())) {
                first = candidate;
            }
        }
        return first;
    }

    @Nullable
    private static Pick pick(World world, CommandBuffer<EntityStore> entities, RailSeatSight sight,
                             Ref<EntityStore> ref) {
        if (!ref.isValid() || ref.getStore() != entities.getStore()) return null;
        var target = entities.getComponent(ref, type);
        if (target == null || target.prop == null || !ref.equals(target.prop.live(world))) return null;
        var prop = entities.getComponent(ref, TransformComponent.getComponentType());
        var pose = target.motion.current();
        if (prop == null || !prop.getPosition().isFinite() || !pose.turn.equals(prop.getRotation())
            || !pose.center.equals(prop.getPosition(), .001)
            || sight.eye().distanceSquared(prop.getPosition()) > 49) return null;
        var aim = sight.aim(target.motion, world.getTick(), target.visual);
        return aim == null ? null : new Pick(ref, target, prop.getPosition(), aim.sight(), aim.hit());
    }

    /** Native entity Use. A missed switch is not a successful operation. */
    public static boolean use(CommandBuffer<EntityStore> entities, InteractionContext context) {
        return resolve(entities, context, null) == Result.USED;
    }

    /** A block Use forwarded through a visible prop must not also operate the rail beneath it. */
    static boolean intercept(CommandBuffer<EntityStore> entities, InteractionContext context, Vector3i block) {
        return resolve(entities, context, block) != Result.MISS;
    }

    private static Result resolve(CommandBuffer<EntityStore> entities, InteractionContext context,
                                  @Nullable Vector3i block) {
        var world = entities.getExternalData().getWorld();
        var actor = context.getEntity();
        if (!world.isInThread() || actor == null || !actor.isValid() || actor.getStore() != entities.getStore()) {
            return Result.MISS;
        }
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !actor.equals(player.getReference())) return Result.MISS;
        var targets = entities.getStore().getResource(registry);
        if (targets.used.getOrDefault(actor, Long.MIN_VALUE) == world.getTick()) return Result.BLOCKED;
        if (targets.props.isEmpty()) return Result.MISS;

        var input = RailControlInput.read(entities, actor, player, context);
        var head = entities.getComponent(actor, HeadRotation.getComponentType());
        if (input == null || !input.eye().isFinite() || head == null) return Result.MISS;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite()) return Result.MISS;
        var sight = new RailSeatSight(input.eye(), look, input.pressOffset());

        var ref = context.getMetaStore().getIfPresentMetaObject(Interaction.TARGET_ENTITY);
        var pick = ref == null ? targets.nearest(world, entities, sight) : pick(world, entities, sight, ref);
        if (pick == null) return Result.MISS;
        var target = pick.target;
        var seat = target.seat;
        var car = target.wagon;
        long pos = car.displayPos;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.car != car || car.spacer || !seat.installed(car)) return Result.BLOCKED;
        if (Train.find(world, pos, rail) == null || !pick.center.equals(seat.target(world, pos, car), .001)) {
            return Result.BLOCKED;
        }
        if (!pick.sight.visible(world, pick.hit)) return Result.MISS;

        var key = seat.cab() ? RailButtons.at(pick.hit.part()) : null;
        if (seat.cab() && key == null) return Result.BLOCKED;
        // The same physical Use can arrive via both the entity and the underlying track.
        targets.used.put(actor, world.getTick());
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (!at.equals(block)) {
            var track = Blocks.type(world, at.x, at.y, at.z);
            if (track == null) return Result.BLOCKED;
            var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), track);
            entities.invoke(actor, event);
            if (event.isCancelled() || !at.equals(event.getTargetBlock()) || !actor.isValid()
                || !pick.ref.equals(target.prop.live(world)) || car.displayPos != pos || !seat.installed(car)
                || track != Blocks.type(world, at.x, at.y, at.z)
                || Railways.at(world, pos) != rail || rail.car != car) return Result.BLOCKED;
        }

        boolean used;
        if (key != null) {
            used = RailRiders.press(world, actor, pos, car, seat, key.command(input.fast()));
        } else if (CoachFittings.handles(seat.id())) {
            used = seat.part() != null && target.visual.equals(CoachFittings.model(car, seat.part()))
                && CoachFittings.use(world, pos, rail, seat.part());
        } else if (RailCargo.accessible(seat.id())) {
            used = RailCargo.use(world, actor, car, seat, entities, context);
        } else {
            used = RailRiders.isChair(seat.id()) && RailRiders.requestSeat(world, actor, pos, car, seat);
        }
        return used ? Result.USED : Result.BLOCKED;
    }

    public static final class Board extends SimpleInstantInteraction {
        private static final BuilderCodec<Board> CODEC = BuilderCodec
            .builder(Board.class, Board::new, SimpleInstantInteraction.CODEC)
            .documentation("Sit in a passenger seat or press a switch on a train control stand.").build();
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
                LOGGER.atSevere().withCause(error).log("Could not use a train fitting");
            }
        }
    }
}
