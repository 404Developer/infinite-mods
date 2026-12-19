package com.hytaleinfinite.kinetic.glue;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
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
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.mobile.CargoPage;
import com.hytaleinfinite.kinetic.mobile.MobileAccess;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The visible model selects a block. Only the live block can run the interaction. */
public final class MovingUse implements Resource<EntityStore> {
    private static ComponentType<EntityStore, Link> type;
    private static ResourceType<EntityStore, MovingUse> registry;
    private final Set<MovingHull> frames = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<Ref<EntityStore>, Long> used = new WeakHashMap<>();

    private MovingUse() {}
    @Override public MovingUse clone() { return new MovingUse(); }

    // Keep storage watches on the non-persistent entity. A parked frame cannot retain an unloaded world.
    private record Link(Fitting fitting, @Nullable MobileHold hold, @Nullable StorageTransfer.Watch box)
            implements Component<EntityStore> {
        @Override public Link clone() { return new Link(null, null, null); }
    }

    public static void setup(JavaPlugin plugin) {
        registry = plugin.getEntityStoreRegistry().registerResource(MovingUse.class, MovingUse::new);
        type = plugin.getEntityStoreRegistry().registerComponent(Link.class, () -> new Link(null, null, null));
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticMovingUse", Use.class, Use.CODEC);
    }

    static MovingUse of(World world) { return world.getEntityStore().getStore().getResource(registry); }

    void show(MovingHull hull) { frames.add(hull); }
    void release(MovingHull hull) { frames.remove(hull); }

    @Nullable
    static Fitting fit(int i, long pos, BlockType block, int rotation, boolean level) {
        var base = Blocks.withoutState(block);
        if (base == null) return null;
        String id = base.getId();
        String hint = switch (id) {
            case MobileWorkshop.CHEST -> "mobileChest";
            case MobileWorkshop.TANK -> "mobileTank";
            case LinearMotion.CONTROL -> "motionControl";
            default -> RailRiders.passengerSeat(id) ? "board"
                    : BlockMotion.storageTemplate(base) != null ? "carriedBox"
                    : MachineControls.at(block) != null ? "onboardSwitch" : null;
        };
        if (hint == null) return null;
        var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        var variant = hit == null ? null : hit.get(rotation);
        var bounds = variant == null ? Box.UNIT : variant.getBoundingBox();
        var detailed = variant != null && variant.hasDetailBoxes() ? variant.getDetailBoxes() : null;
        var pieces = detailed == null || detailed.length == 0 ? new Box[]{bounds} : detailed;
        return new Fitting(i, pos, id, hint, rotation, level, bounds, pieces);
    }

    static final class Fitting {
        final int index;
        final long pos;
        final String id, hint;
        final int rotation;
        final boolean level;
        final Box bounds;
        final Box[] pieces;
        final Quaterniond turn = new Quaterniond();
        final Vector3d center = new Vector3d();
        WeakReference<Ref<EntityStore>> model = new WeakReference<>(null);

        Fitting(int index, long pos, String id, String hint, int rotation, boolean level, Box bounds, Box[] pieces) {
            this.index = index;
            this.pos = pos;
            this.id = id;
            this.hint = hint;
            this.rotation = rotation;
            this.level = level;
            this.bounds = bounds;
            this.pieces = pieces;
        }

        private Box rotatedBounds() {
            var middle = new Vector3d(bounds.min).add(bounds.max).mul(.5).sub(.5, .5, .5).rotate(turn);
            var half = new Vector3d(bounds.max).sub(bounds.min).mul(.5);
            var span = new Vector3d(half.x, 0, 0).rotate(turn).absolute();
            span.add(new Vector3d(0, half.y, 0).rotate(turn).absolute());
            span.add(new Vector3d(0, 0, half.z).rotate(turn).absolute());
            return new Box(middle.x - span.x, middle.y - span.y, middle.z - span.z,
                    middle.x + span.x, middle.y + span.y, middle.z + span.z);
        }

        void show(World world, @Nullable Ref<EntityStore> ref, Quaterniond angle) {
            if (model.get() != ref) model = new WeakReference<>(ref);
            boolean changed = !level && !turn.equals(angle);
            if (ref == null || !ref.isValid()) return;
            var store = ref.getStore();
            var pose = store.getComponent(ref, TransformComponent.getComponentType());
            if (pose == null) return;
            center.set(pose.getPosition());
            if (!level) turn.set(angle);
            var link = store.getComponent(ref, type);
            if (link != null && link.fitting == this) {
                if (changed) store.getComponent(ref, BoundingBox.getComponentType()).setBoundingBox(rotatedBounds());
                return;
            }
            MobileHold hold = null;
            StorageTransfer.Watch box = null;
            if (MobileWorkshop.cargo(id)) hold = MobileHold.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (BlockMotion.storageTemplate(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) != null)
                box = StorageTransfer.watch(world, pos);
            var interactions = new Interactions();
            interactions.setInteractionId(InteractionType.Use, "Kinetic_Moving_Use");
            interactions.setInteractionHint("kinetic.interactionHints." + hint);
            if (store.getComponent(ref, NetworkId.getComponentType()) == null)
                store.addComponent(ref, NetworkId.getComponentType(), new NetworkId(world.getEntityStore().takeNextNetworkId()));
            store.tryRemoveComponent(ref, Intangible.getComponentType());
            store.putComponent(ref, BoundingBox.getComponentType(), new BoundingBox(rotatedBounds()));
            store.putComponent(ref, Interactions.getComponentType(), interactions);
            store.putComponent(ref, Interactable.getComponentType(), Interactable.INSTANCE);
            store.putComponent(ref, type, new Link(this, hold, box));
        }

        boolean current(World world) {
            var ref = model.get();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
            var link = ref.getStore().getComponent(ref, type);
            var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (link == null || link.fitting != this || pose == null || !center.equals(pose.getPosition(), .001)) return false;
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var base = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (base == null || !id.equals(base.getId()) || rotation != Blocks.rotation(world, x, y, z).index()) return false;
            var hold = link.hold;
            var box = link.box;
            if (MobileWorkshop.cargo(id)) return hold != null && hold.canPack() && hold == MobileHold.at(world, x, y, z);
            if (LinearMotion.CONTROL.equals(id) || RailRiders.passengerSeat(id)) return true;
            if (box != null) return box.pos() == pos && box.live() != null;
            return MachineControls.at(Blocks.type(world, x, y, z)) != null && Blocks.origin(world, x, y, z) == pos;
        }

        double hit(Vector3d eye, Vector3d look) {
            var inverse = new Quaterniond(turn).conjugate();
            var from = new Vector3d(eye).sub(center).rotate(inverse).add(.5, .5, .5);
            var ray = new Vector3d(look).rotate(inverse);
            double first = Double.POSITIVE_INFINITY;
            for (var box : pieces) first = Math.min(first, MovingSight.entry(from, ray, box));
            return first;
        }
    }

    /** Give direct block use back to a parked or unmounted model. */
    public static void parked(@Nullable Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid()) return;
        var store = ref.getStore();
        if (store.getComponent(ref, type) == null) return;
        store.tryRemoveComponent(ref, type);
        store.tryRemoveComponent(ref, Interactions.getComponentType());
        store.tryRemoveComponent(ref, Interactable.getComponentType());
        store.tryRemoveComponent(ref, BoundingBox.getComponentType());
        store.putComponent(ref, Intangible.getComponentType(), Intangible.INSTANCE);
    }

    private boolean clear(World world, Vector3d eye, Vector3d look, double distance, int x, int y, int z) {
        var block = Blocks.type(world, x, y, z);
        if (block == null || block.isUnknown()) return false;
        if (block == BlockType.EMPTY) return true;
        // These cells are hidden. Their fitted surfaces obstruct the ray at the interpolated pose instead.
        long pos = BlockPos.pack(x, y, z);
        for (var frame : frames) if (frame.carries(pos)) return true;
        var from = new Vector3d(eye).sub(x, y, z);
        for (var piece : Blocks.boxes(world, x, y, z))
            if (MovingSight.entry(from, look, piece) < distance - .0001) return false;
        return true;
    }

    @Nullable
    private Fitting pick(CommandBuffer<EntityStore> entities, InteractionContext context, @Nullable Vector3i block) {
        var world = entities.getExternalData().getWorld();
        var actor = context.getEntity();
        if (actor == null || !actor.isValid() || actor.getStore() != entities.getStore()) return null;
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || !actor.equals(player.getReference())) return null;
        var eye = BlockHit.eye(entities, actor);
        var head = entities.getComponent(actor, HeadRotation.getComponentType());
        if (eye == null || !eye.isFinite() || head == null) return null;
        var model = entities.getComponent(actor, ModelComponent.getComponentType());
        if (model != null && model.getModel() != null)
            eye.y += model.getModel().getEyeHeight(actor, entities) - model.getModel().getEyeHeight();
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite()) return null;
        var target = context.getMetaStore().getIfPresentMetaObject(Interaction.TARGET_ENTITY);
        Fitting first = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (var frame : frames) {
            for (var fitting : frame.fittings) {
                if (target != null && !target.equals(fitting.model.get())) continue;
                if (block != null && fitting.pos != BlockPos.pack(block.x, block.y, block.z)) continue;
                if (eye.distanceSquared(fitting.center) > 64) continue;
                double d = fitting.hit(eye, look);
                if (d > 0 && d < nearest && fitting.current(world)) {
                    nearest = d;
                    first = fitting;
                }
            }
        }
        if (first == null) return null;
        for (var frame : frames) if (frame.obstructs(eye, look, nearest)) return null;
        double distance = nearest;
        return MovingSight.clear(eye, new Vector3d(eye).fma(distance, look),
                (x, y, z) -> clear(world, eye, look, distance, x, y, z)) ? first : null;
    }

    public record Chair(Ref<EntityStore> ref, Vector3d center, double yaw) {}

    /** Read the same turn used by the rider update. Passengers stay upright on a wall wheel. */
    @Nullable public static Chair chair(World world, long pos) {
        for (var frame : of(world).frames) {
            if (!frame.carries(pos)) continue;
            for (var part : frame.fittings) {
                if (part.pos != pos || !RailRiders.passengerSeat(part.id) || !part.current(world)) continue;
                var forward = new Vector3d(0, 0, 1).rotate(part.turn);
                double yaw = Math.abs(part.turn.x) + Math.abs(part.turn.z) < 1e-6 ? Math.atan2(forward.x, forward.z) : 0;
                return new Chair(part.model.get(), new Vector3d(part.center), yaw);
            }
        }
        return null;
    }

    /** A carried inventory can orbit well away from its most recent grid position. */
    public static boolean near(World world, long pos, Vector3d player) {
        for (var frame : of(world).frames) {
            if (!frame.carries(pos)) continue;
            for (var part : frame.fittings)
                if (part.pos == pos) return part.current(world) && player.distanceSquared(part.center) <= 144;
        }
        return player.distanceSquared(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) <= 144;
    }

    /** A single click can reach the native entity and the underlying block on the same tick. */
    public static boolean allowBlock(CommandBuffer<EntityStore> entities, InteractionContext context, Vector3i at) {
        var world = entities.getExternalData().getWorld();
        var state = of(world);
        var actor = context.getEntity();
        if (actor == null || state.used.getOrDefault(actor, Long.MIN_VALUE) == world.getTick()) return false;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        for (var frame : state.frames) {
            if (!frame.carries(pos)) continue;
            if (state.pick(entities, context, at) == null) return false;
            state.used.put(actor, world.getTick());
            break;
        }
        return true;
    }

    public static boolean use(CommandBuffer<EntityStore> entities, InteractionContext context) {
        var world = entities.getExternalData().getWorld();
        if (!world.isInThread()) return false;
        var state = of(world);
        var actor = context.getEntity();
        if (actor == null || state.used.getOrDefault(actor, Long.MIN_VALUE) == world.getTick()) return false;
        var part = state.pick(entities, context, null);
        if (part == null) return false;
        state.used.put(actor, world.getTick());
        long pos = part.pos;
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var block = Blocks.type(world, at.x, at.y, at.z);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), block);
        entities.invoke(actor, event);
        if (event.isCancelled() || !at.equals(event.getTargetBlock()) || !actor.isValid()
                || block != Blocks.type(world, at.x, at.y, at.z) || state.pick(entities, context, null) != part) return false;
        if (RailRiders.passengerSeat(part.id)) return RailRiders.useSeat(world, actor, pos);
        if (LinearMotion.CONTROL.equals(part.id)) return MotionControl.use(world, entities, context, at);
        if (MobileWorkshop.cargo(part.id)) return MobileAccess.use(world, entities, context, at);
        var control = MachineControls.at(block);
        if (control != null) return control.press(world, at.x, at.y, at.z);
        var player = entities.getComponent(actor, Player.getComponentType());
        var ref = entities.getComponent(actor, PlayerRef.getComponentType());
        var model = part.model.get();
        var link = model == null ? null : entities.getComponent(model, type);
        if (player == null || ref == null || link == null || link.box == null) return false;
        var page = CargoPage.storage(ref, world, at, link.box);
        if (page == null) return false;
        player.getPageManager().openCustomPage(actor, entities.getStore(), page);
        return true;
    }

    public static final class Use extends SimpleInstantInteraction {
        private static final BuilderCodec<Use> CODEC = BuilderCodec
            .builder(Use.class, Use::new, SimpleInstantInteraction.CODEC)
            .documentation("Use a fitted block at its visible position.").build();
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
                LOGGER.atSevere().withCause(error).log("Could not use a moving block");
            }
        }
    }
}
