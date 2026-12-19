package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.workshop.CasingWork;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.fluid.SpoutRecipes;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Bind terrain machines to their actual builder after placement, including a confirmed remote print.
 * Terrain changes use that player's ordinary protection events without taking anything from their bag. */
public final class MachineOwners implements Resource<EntityStore> {
    static ResourceType<EntityStore, MachineOwners> type;
    public interface Machine {
        @Nullable UUID owner();
        void bind(UUID builder);
    }

    private record Placement(UUID owner, String block, PlaceBlockEvent event, Vector3i at) {}

    @Nullable
    private static Machine find(World world, String id, Vector3i at) {
        return switch (id) {
            case Deployer.BLOCK -> Deployer.at(world, at.x, at.y, at.z);
            case SpoutRecipes.ID -> Spout.at(world, at.x, at.y, at.z);
            default -> FluidPipe.isPipe(id) ? FluidPipe.at(world, at.x, at.y, at.z) : null;
        };
    }
    private final List<Placement> placed = new ArrayList<>();

    @Override public MachineOwners clone() { return new MachineOwners(); }

    static final class Observe extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Observe() { super(PlaceBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public Set<Dependency<EntityStore>> getDependencies() {
            return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var held = event.getItemInHand();
            var at = event.getTargetBlock();
            if (event.isCancelled() || at == null || !event.getChunkGrid().isMainChunkGrid()
                    || held == null) return;
            var id = held.getBlockKey();
            if (!Deployer.BLOCK.equals(id) && !SpoutRecipes.ID.equals(id) && !FluidPipe.isPipe(id)) return;
            var world = store.getExternalData().getWorld();
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player != null && find(world, id, at) == null) {
                store.getResource(type).placed.add(new Placement(player.getUuid(), id, event, new Vector3i(at)));
            }
        }
    }

    /** A saved order has no live player placement to observe at the time of the write. */
    public static void printed(World world, String id, Vector3i at, UUID operator) {
        var machine = find(world, id, at);
        if (machine != null && machine.owner() == null) {
            machine.bind(operator);
            BlockEntities.markChanged(world, at.x, at.y, at.z);
        }
    }

    void bind(World world) {
        if (placed.isEmpty()) return;
        for (var placement : placed) {
            var at = placement.at;
            if (placement.event.isCancelled() || !at.equals(placement.event.getTargetBlock())) continue;
            printed(world, placement.block, at, placement.owner);
        }
        placed.clear();
    }

    @Nullable
    public static Ref<EntityStore> player(World world, UUID owner) {
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            if (!owner.equals(player.getUuid())) continue;
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store
                    && store.getComponent(ref, PlayerRef.getComponentType()) == player
                    && store.getComponent(ref, Player.getComponentType()) != null
                    && store.getComponent(ref, DeathComponent.getComponentType()) == null) return ref;
        }
        return null;
    }

    static boolean present(World world, Deployer arm) {
        // Older saves and machine-built hands may have no player identity to impersonate.
        return arm.owner == null || player(world, arm.owner) != null;
    }

    static boolean permit(World world, Deployer arm, DeployerStrike strike) {
        if (arm.owner == null) return true;
        if (strike.creature() != null) return present(world, arm);
        var ref = player(world, arm.owner);
        if (ref == null) return false;
        long pos = strike.pos();
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var event = new BreakBlockEvent(world.getChunkStore(), strike.tool(), new Vector3i(at), strike.block());
        ref.getStore().invoke(ref, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && event.getBlockType() == strike.block()
            && strike.tool().equals(event.getItemInHand()) && ref.equals(player(world, arm.owner));
    }

    static boolean terrain(DeployerUse action) {
        return switch (action.action()) {
            case TILL, PATH, STRIP, CASE, FINISH, BUILD, PLANT, SOW, GROW, SCOOP, POUR, PRESS, TEND, SERVE, LIGHT -> true;
            default -> false;
        };
    }

    static boolean permit(World world, Deployer arm, DeployerUse action, int x, int y, int z) {
        if (arm.owner == null || !terrain(action)) return true;
        var ref = player(world, arm.owner);
        if (ref == null) return false;
        var at = new Vector3i(x, y, z);
        var store = ref.getStore();
        if (action.action() == DeployerUse.Action.CASE) {
            var hand = arm.hand();
            return hand != null && CasingWork.permit(world, ref, at, hand, action.target())
                && ref.equals(player(world, arm.owner));
        }
        if (action.action() == DeployerUse.Action.BUILD || action.action() == DeployerUse.Action.PLANT
                || action.action() == DeployerUse.Action.SOW) {
            var rotation = action.rotation();
            var unit = arm.hand().withQuantity(1);
            var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(at), rotation);
            LiveMirror.generated(ref, event);
            return !event.isCancelled() && at.equals(event.getTargetBlock()) && rotation.equals(event.getRotation())
                && unit.equals(event.getItemInHand()) && ref.equals(player(world, arm.owner));
        }
        return permitUse(world, arm.owner, x, y, z, action.target())
            && (action.animal() == null || action.animal().pair() == null || action.animal().pair().permit(world, arm.owner));
    }

    /** Run the same cancellable use hook before altering terrain, without taking anything from the player. */
    public static boolean permitUse(World world, @Nullable UUID owner, int x, int y, int z, BlockType target) {
        if (owner == null) return true;
        var ref = player(world, owner);
        if (ref == null) return false;
        var at = new Vector3i(x, y, z);
        var store = ref.getStore();
        var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
        if (manager == null) return false;
        var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, store);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), target);
        store.invoke(ref, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && event.getBlockType() == target
            && ref.equals(player(world, owner));
    }
}
