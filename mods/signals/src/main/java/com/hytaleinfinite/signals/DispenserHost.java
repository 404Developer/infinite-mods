package com.hytaleinfinite.signals;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.mounts.interactions.SpawnBoatInteraction;
import com.hypixel.hytale.builtin.mounts.interactions.SpawnMinecartInteraction;
import com.hypixel.hytale.builtin.mounts.vehicle.BoatComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.InteractionSimulationHandler;
import com.hypixel.hytale.server.core.modules.interaction.host.InteractionHost;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.data.SingleCollector;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.LaunchProjectileInteraction;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.modules.projectile.interaction.ProjectileInteraction;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * The game needs somebody to shoot, throw or launch a boat. Its own stand-in for a block does that
 * here, so a dispenser works with nobody online and never borrows a player's name or inventory.
 */
final class DispenserHost {
    private static final String ARROW = "Signals_Dispensed_Arrow";
    /** An arrow in flight needs its shooter until it lands. */
    private static final float SECONDS = 30;
    private static final double MUZZLE = .7;
    /** A boat needs open water around its hull, so it goes in as near as it fits. */
    private static final int LAUNCH = 3;

    private DispenserHost() {}

    // --- Shots ----------------------------------------------------------------------------------

    /** The game's arrows and thrown bombs, by their tags. Null for any other item. */
    @Nullable
    static Object shot(ItemStack stack) {
        if (tagged(stack, "Family=Arrow")) return ProjectileConfig.getAssetMap().getAsset(ARROW);
        if (!tagged(stack, "Family=Bomb")) return null;
        var item = stack.getItem();
        for (var use : new InteractionType[]{InteractionType.Primary, InteractionType.Secondary}) {
            var id = item.getInteractions().get(use);
            var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
            if (root == null) continue;
            var context = InteractionContext.withoutEntity();
            context.setInteractionVarsGetter(c -> item.getInteractionVars());
            var found = new SingleCollector<Object>((tag, c, step) -> step instanceof ProjectileInteraction thrown ? thrown.getConfig()
                : step instanceof LaunchProjectileInteraction thrown ? thrown.getProjectileId() : null);
            InteractionManager.walkChain(found, use, context, root);
            if (found.getResult() != null) return found.getResult();
        }
        return null;
    }

    private static boolean tagged(ItemStack stack, String tag) {
        int index = AssetRegistry.getTagIndex(tag);
        var data = stack.getItem().getData();
        return index != AssetRegistry.TAG_NOT_FOUND && data != null && data.getExpandedTagIndexes() != null
            && data.getExpandedTagIndexes().contains(index);
    }

    static boolean shoot(World world, long pos, Direction front, ControlDevice device, Object shot) {
        var store = world.getEntityStore().getStore();
        var aim = new Vector3d(front.dx, front.dy, front.dz);
        var mouth = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5).fma(MUZZLE, aim);
        var look = look(front);
        var host = device.shooter;
        if (host == null || !host.isValid() || device.aimed != front) {
            host = stand(world, mouth, look, SECONDS);
            device.shooter = host;
            device.aimed = front;
        } else {
            store.putComponent(host, DespawnComponent.getComponentType(),
                DespawnComponent.despawnInSeconds(store.getResource(TimeResource.getResourceType()), SECONDS));
        }
        if (host == null) return false;
        if (shot instanceof ProjectileConfig config) {
            // A hand holds its weapon to one side. A dispenser throws from its middle.
            var from = new Vector3d(mouth).sub(config.getCalculatedOffset(look.pitch(), look.yaw()));
            boolean[] flying = {false};
            var shooter = host;
            with(world, host, (manager, buffer) ->
                flying[0] = ProjectileModule.get().spawnProjectile(shooter, buffer, config, from, aim) != null);
            return flying[0];
        }
        var holder = ProjectileComponent.assembleDefaultProjectile(store.getResource(TimeResource.getResourceType()),
            (String) shot, mouth, look);
        var flask = holder.getComponent(ProjectileComponent.getComponentType());
        if (flask == null || flask.getProjectile() == null && !flask.initialize() || flask.getProjectile() == null) return false;
        holder.ensureComponent(Intangible.getComponentType());
        flask.shoot(holder, store.getComponent(host, UUIDComponent.getComponentType()).getUuid(), mouth.x, mouth.y, mouth.z,
            look.yaw(), look.pitch());
        return store.addEntity(holder, AddReason.SPAWN) != null;
    }

    @Nullable
    private static Ref<EntityStore> stand(World world, Vector3d at, Rotation3f look, float seconds) {
        var store = world.getEntityStore().getStore();
        var host = InteractionHost.spawnHost(store, at, look, seconds, new InteractionSimulationHandler());
        // The game clears away a host with no action running, and the arrow would land without its shooter.
        if (host != null) store.tryRemoveComponent(host, InteractionHost.getComponentType());
        return host;
    }

    private static Rotation3f look(Direction front) {
        var look = new Rotation3f();
        look.setYaw(front.dy == 0 ? PhysicsMath.headingFromDirection(front.dx, front.dz) : 0);
        look.setPitch(PhysicsMath.pitchFromDirection(front.dx, front.dy, front.dz));
        return look;
    }

    private static void with(World world, Ref<EntityStore> host, BiConsumer<InteractionManager, CommandBuffer<EntityStore>> work) {
        var kind = InteractionModule.get().getInteractionManagerComponent();
        world.getEntityStore().getStore().forEachChunk(kind, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (host.equals(chunk.getReferenceTo(i))) work.accept(chunk.getComponent(i, kind), buffer);
            }
        });
    }

    // --- Boats and karts ------------------------------------------------------------------------

    static boolean vehicle(ItemStack stack) {
        var use = MachineUse.operation(stack);
        return use instanceof SpawnBoatInteraction || use instanceof SpawnMinecartInteraction;
    }

    /** On the water or the rail in front, or one block lower across an open outlet. */
    static boolean launch(World world, long dest, Direction front, ItemStack stack) {
        if (MachineUse.operation(stack) instanceof SpawnMinecartInteraction) {
            long rail = rail(world, dest) ? dest : clear(world, dest) ? offset(dest, Direction.DOWN) : dest;
            return rail(world, rail) && ride(world, rail, look(front), stack, true);
        }
        for (int i = 0; i < (front.dy == 0 ? LAUNCH : 1); i++) {
            if (!clear(world, dest)) return false;
            if (Controls.awake(world, dest) && (wet(world, dest) || wet(world, offset(dest, Direction.DOWN)))) {
                var look = look(front);
                look.setPitch((float) -Math.PI / 2);
                if (ride(world, dest, look, stack, false)) return true;
            }
            dest = offset(dest, front);
        }
        return false;
    }

    private static boolean clear(World world, long pos) {
        return Blocks.isClear(Blocks.type(world, x(pos), y(pos), z(pos)));
    }

    private static boolean wet(World world, long pos) {
        return Fluids.isWater(Fluids.fluid(world, x(pos), y(pos), z(pos)));
    }

    private static boolean rail(World world, long pos) {
        var section = Blocks.section(world, x(pos), y(pos), z(pos));
        var type = Blocks.type(world, x(pos), y(pos), z(pos));
        return section != null && type != null && type.getRailConfig(section.getRotationIndex(x(pos), y(pos), z(pos))) != null;
    }

    /** Run the item's own action once. Its last step would pay from a player's hand, and there is none. */
    private static boolean ride(World world, long pos, Rotation3f look, ItemStack stack, boolean kart) {
        var store = world.getEntityStore().getStore();
        var root = RootInteraction.getAssetMap().getAsset(stack.getItem().getInteractions().get(InteractionType.Secondary));
        ComponentType<EntityStore, ?> kind = kart ? MinecartComponent.getComponentType() : BoatComponent.getComponentType();
        int before = store.getEntityCountFor(kind);
        var host = stand(world, new Vector3d(x(pos) + .5, y(pos) + (kart ? .5 : .9), z(pos) + .5), look, 1);
        if (host == null) return false;
        try {
            with(world, host, (manager, buffer) -> {
                // Without a client the game first plays the action through, and that would launch a second boat.
                if (!kart) manager.setHasRemoteClient(true);
                var context = InteractionContext.forInteraction(manager, host, InteractionType.Secondary, buffer);
                context.setHeldItem(stack.withQuantity(1));
                if (kart) {
                    var target = new BlockPosition(x(pos), y(pos), z(pos));
                    var meta = context.getMetaStore();
                    meta.putMetaObject(Interaction.TARGET_CHUNK_GRID, world.getChunkStore());
                    meta.putMetaObject(Interaction.TARGET_BLOCK, target);
                    meta.putMetaObject(Interaction.TARGET_BLOCK_RAW, target);
                }
                manager.executeChain(host, buffer, manager.initChain(InteractionType.Secondary, context, root, false));
            });
        } finally {
            if (host.isValid()) store.removeEntity(host, RemoveReason.REMOVE);
        }
        return store.getEntityCountFor(kind) > before;
    }
}
