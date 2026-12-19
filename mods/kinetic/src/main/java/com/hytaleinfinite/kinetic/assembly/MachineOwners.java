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
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.workshop.CasingWork;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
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
            case MechanicalPump.BLOCK -> MechanicalPump.at(world, at.x, at.y, at.z);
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
            if (!Deployer.BLOCK.equals(id) && !SpoutRecipes.ID.equals(id)
                    && !MechanicalPump.BLOCK.equals(id) && !FluidPipe.isPipe(id)) return;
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

    /**
     * Repeating an approved stroke while the operator is away must not confer permission at a
     * different site or with a different supply. A returning operator always triggers fresh checks.
     */
    private static String key(World world, Deployer arm, long pos, Direction face, String action,
                              String supply, String product, BlockType target) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return String.join("\t", world.getWorldConfig().getUuid().toString(), arm.owner.toString(),
            Long.toString(pos), face.name(), action, supply, product, target.getId(),
            Integer.toString(Blocks.rotation(world, x, y, z).index()));
    }

    private static String key(World world, Deployer arm, DeployerStrike strike) {
        return key(world, arm, strike.pos(), strike.face(), "MINE",
            strike.tool() == null ? "" : strike.tool().getItemId(), "", strike.block());
    }

    private static String key(World world, Deployer arm, DeployerUse action, int x, int y, int z) {
        var type = action.action() == DeployerUse.Action.PRESS ? Blocks.withoutState(action.target()) : action.target();
        return key(world, arm, BlockPos.pack(x, y, z), action.face(), action.action().name(),
            action.supply(), action.product(), type);
    }

    private static boolean record(World world, Deployer arm, String key, long target, Direction face, boolean allowed) {
        if (arm.work().approve(key, allowed)) {
            int x = BlockPos.x(target) - 2 * face.dx, y = BlockPos.y(target) - 2 * face.dy, z = BlockPos.z(target) - 2 * face.dz;
            if (Deployer.at(world, x, y, z) == arm) BlockEntities.markChanged(world, x, y, z);
        }
        return allowed;
    }

    private static Decision policy(World world, Deployer arm, DeployerStrike strike) {
        if (!MachinePermissions.registered()) return Decision.PASS;
        long pos = strike.pos();
        boolean mine = strike.creature() == null;
        return MachinePermissions.check(new MachinePermissions.Contact(world, arm.owner,
            BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), strike.face(), mine ? Kind.BREAK : Kind.ATTACK,
            mine ? "MINE" : "STRIKE", strike.block(), strike.tool() == null ? ItemStack.EMPTY : strike.tool(), ""));
    }

    private static Decision policy(World world, Deployer arm, DeployerUse action, int x, int y, int z, @Nullable ItemStack hand) {
        if (!MachinePermissions.registered()) return Decision.PASS;
        return MachinePermissions.check(new MachinePermissions.Contact(world, arm.owner, x, y, z, action.face(),
            placement(action) ? Kind.PLACE : Kind.USE, action.action().name(), action.target(),
            hand == null ? ItemStack.EMPTY : hand, action.product()));
    }

    private static boolean unattended(Decision vote) {
        return vote == Decision.ALLOW || vote == Decision.PASS && KineticSettings.current().offlineDeployerWork();
    }

    static boolean available(World world, Deployer arm, DeployerStrike strike) {
        var vote = policy(world, arm, strike);
        return vote != Decision.DENY && (arm.owner == null || strike.creature() != null || player(world, arm.owner) != null
            || unattended(vote) || arm.work().approved(key(world, arm, strike)));
    }

    static boolean available(World world, Deployer arm, DeployerUse action, int x, int y, int z) {
        return available(world, arm, action, x, y, z, arm.hand());
    }

    static boolean available(World world, Deployer arm, DeployerUse action, int x, int y, int z, @Nullable ItemStack hand) {
        var vote = policy(world, arm, action, x, y, z, hand);
        return vote != Decision.DENY && (arm.owner == null || !terrain(action) || player(world, arm.owner) != null
            || unattended(action, vote) || repeatable(action) && arm.work().approved(key(world, arm, action, x, y, z)));
    }

    private static boolean unattended(DeployerUse action, Decision vote) {
        return action.action() != DeployerUse.Action.THROW && action.diner() == null && unattended(vote);
    }

    private static boolean repeatable(DeployerUse action) {
        return action.action() != DeployerUse.Action.THROW && action.animal() == null && action.diner() == null;
    }

    /** A loaded hand can be set up while stopped. Ask once for the exact pending block change.
     * A live builder is still checked at contact. Never preview a creature hit or a use interaction. */
    static void review(World world, Deployer arm, @Nullable DeployerStrike strike) {
        if (arm.owner == null || strike == null || strike.creature() != null || policy(world, arm, strike) == Decision.DENY) return;
        String key = key(world, arm, strike);
        if (key.equals(arm.checkedStroke)) return;
        var ref = player(world, arm.owner);
        if (ref == null) return;
        arm.checkedStroke = key;
        record(world, arm, key, strike.pos(), strike.face(), checkBreak(world, ref, arm, strike, true));
    }

    static void review(World world, Deployer arm, @Nullable DeployerUse action, int x, int y, int z) {
        if (arm.owner == null || action == null || !placement(action) || !action.fits(world, arm)
                || policy(world, arm, action, x, y, z, arm.hand()) == Decision.DENY) return;
        String key = key(world, arm, action, x, y, z);
        if (key.equals(arm.checkedStroke)) return;
        var ref = player(world, arm.owner);
        if (ref == null) return;
        arm.checkedStroke = key;
        record(world, arm, key, BlockPos.pack(x, y, z), action.face(),
            check(world, ref, arm, action, x, y, z, arm.hand(), true));
    }

    static boolean permit(World world, Deployer arm, DeployerStrike strike) {
        var vote = policy(world, arm, strike);
        if (vote == Decision.DENY) return false;
        if (arm.owner == null) return true;
        // Creatures still go through the live damage system. The target checks exclude unattended PvP.
        if (strike.creature() != null) return true;
        String key = key(world, arm, strike);
        var ref = player(world, arm.owner);
        if (ref == null) return unattended(vote) || arm.work().approved(key);
        return record(world, arm, key, strike.pos(), strike.face(), checkBreak(world, ref, arm, strike, false));
    }

    private static boolean checkBreak(World world, Ref<EntityStore> ref, Deployer arm, DeployerStrike strike, boolean preview) {
        long pos = strike.pos();
        var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        var held = strike.tool() == null ? ItemStack.EMPTY : strike.tool();
        var event = new BreakBlockEvent(world.getChunkStore(), held, new Vector3i(at), strike.block());
        try {
            ref.getStore().invoke(ref, event);
            return !event.isCancelled() && at.equals(event.getTargetBlock())
                && event.getBlockType() == strike.block() && held.equals(event.getItemInHand())
                && ref.equals(player(world, arm.owner));
        } finally {
            if (preview) event.setCancelled(true);
        }
    }

    static boolean terrain(DeployerUse action) {
        return switch (action.action()) {
            case INTERACT, TILL, PATH, STRIP, CASE, FINISH, BUILD, PLANT, SOW, GROW, SCOOP, POUR, PRESS, THROW, TEND, SERVE, LIGHT, LOAD, COLLECT -> true;
            default -> false;
        };
    }

    static boolean permit(World world, Deployer arm, DeployerUse action, int x, int y, int z) {
        return permit(world, arm, action, x, y, z, arm.hand());
    }

    static boolean permit(World world, Deployer arm, DeployerUse action, int x, int y, int z, @Nullable ItemStack hand) {
        var vote = policy(world, arm, action, x, y, z, hand);
        if (vote == Decision.DENY) return false;
        if (action.animal() != null && action.animal().pair() != null
                && !action.animal().pair().permit(world, arm.owner, action.face(), hand)) return false;
        if (arm.owner == null || !terrain(action)) return true;
        var ref = player(world, arm.owner);
        String key = key(world, arm, action, x, y, z);
        if (ref == null) return unattended(action, vote) || repeatable(action) && arm.work().approved(key);
        boolean allowed = check(world, ref, arm, action, x, y, z, hand, false);
        return repeatable(action) ? record(world, arm, key, BlockPos.pack(x, y, z), action.face(), allowed) : allowed;
    }

    private static boolean placement(DeployerUse action) {
        return action.action() == DeployerUse.Action.BUILD || action.action() == DeployerUse.Action.PLANT
            || action.action() == DeployerUse.Action.SOW;
    }

    private static boolean check(World world, Ref<EntityStore> ref, Deployer arm, DeployerUse action,
                                 int x, int y, int z, @Nullable ItemStack hand, boolean preview) {
        var at = new Vector3i(x, y, z);
        if (action.action() == DeployerUse.Action.CASE) {
            return hand != null && CasingWork.permit(world, ref, at, hand, action.target())
                && ref.equals(player(world, arm.owner));
        }
        if (placement(action)) {
            var rotation = action.rotation();
            if (ItemStack.isEmpty(hand)) return false;
            var unit = hand.withQuantity(1);
            var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(at), rotation);
            try {
                LiveMirror.generated(ref, event);
                return !event.isCancelled() && at.equals(event.getTargetBlock()) && rotation.equals(event.getRotation())
                    && unit.equals(event.getItemInHand()) && ref.equals(player(world, arm.owner));
            } finally {
                if (preview) event.setCancelled(true);
            }
        }
        return permitUse(world, arm.owner, x, y, z, action.target(), hand == null ? ItemStack.EMPTY : hand);
    }

    /** Breeding also touches the other adult and the free cell reserved for the young. */
    static boolean permitAnimal(World world, @Nullable UUID owner, long pos, Direction face,
                                @Nullable ItemStack hand, String role) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var target = Blocks.type(world, x, y, z);
        if (target == null || target.isUnknown() || ItemStack.isEmpty(hand)) return false;
        var vote = MachinePermissions.check(new MachinePermissions.Contact(world, owner, x, y, z,
            face, Kind.USE, "TEND", target, hand, role));
        if (vote == Decision.DENY) return false;
        if (owner == null) return true;
        if (player(world, owner) == null) return unattended(vote);
        return permitUse(world, owner, x, y, z, target, hand);
    }

    /** Run the same cancellable use hook before altering terrain, without taking anything from the player. */
    public static boolean permitUse(World world, @Nullable UUID owner, int x, int y, int z, BlockType target) {
        return permitUse(world, owner, x, y, z, target, null);
    }

    private static boolean permitUse(World world, @Nullable UUID owner, int x, int y, int z, BlockType target,
                                     @Nullable ItemStack hand) {
        if (owner == null) return true;
        var ref = player(world, owner);
        if (ref == null) return false;
        var at = new Vector3i(x, y, z);
        var store = ref.getStore();
        var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
        if (manager == null) return false;
        var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, store);
        if (hand != null) context.setHeldItem(hand);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(at), target);
        store.invoke(ref, event);
        return !event.isCancelled() && at.equals(event.getTargetBlock()) && event.getBlockType() == target
            && (hand == null || hand.equals(context.getHeldItem()))
            && ref.equals(player(world, owner));
    }
}
