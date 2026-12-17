package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.modules.projectile.config.StandardPhysicsProvider;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.fan.Airing;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Wet or burning cardboard and direct impacts tear the shell. The removal listener is the sole source of cargo. */
final class ParcelDamage extends RefSystem<EntityStore> {
    @Override public Query<EntityStore> getQuery() {
        return Query.and(Projectile.getComponentType(), StandardPhysicsProvider.getComponentType());
    }

    @Override public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                                       @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
        var physics = buffer.getComponent(ref, StandardPhysicsProvider.getComponentType());
        var next = physics.getImpactConsumer();
        if (next == null || physics.getCreatorUuid() == null) return;
        physics.setImpactConsumer((shot, point, block, hit, name, commands) -> {
            if (block != null) {
                var world = commands.getExternalData().getWorld();
                var target = PlacedParcel.at(world, block.x, block.y, block.z);
                if (target != null) {
                    var at = new Vector3i(block);
                    var owner = physics.getCreatorUuid();
                    world.execute(() -> burst(world, owner, at, target));
                }
            }
            next.onImpact(shot, point, block, hit, name, commands);
        });
    }

    @Override public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                                        @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {}

    private static void burst(World world, UUID owner, Vector3i at, PlacedParcel target) {
        var ref = world.getEntityStore().getRefFromUUID(owner);
        if (ref == null || !ref.isValid() || target != PlacedParcel.at(world, at.x, at.y, at.z)) return;
        var type = Blocks.type(world, at.x, at.y, at.z);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (type == null || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type)) return;
        var event = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(at), type);
        ref.getStore().invoke(ref, event);
        if (!event.isCancelled() && at.equals(event.getTargetBlock()) && type == event.getBlockType()
            && target == PlacedParcel.at(world, at.x, at.y, at.z)) {
            Blocks.place(world, at.x, at.y, at.z, "air", Direction.UP);
        }
    }

    static final class Strike extends EntityEventSystem<EntityStore, DamageBlockEvent> {
        Strike() { super(DamageBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return Query.any(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull DamageBlockEvent event) {
            if (event.isCancelled() || event.getBlockType() == null || !Float.isFinite(event.getDamage())
                || event.getDamage() <= 0 || !event.getBlockType().getId().startsWith(PlacedParcel.PREFIX)) return;
            // A direct damaging strike tears all five points of paper. Normal break rules still decide the result.
            event.setDamage(1f);
        }
    }

    static void check(World world, long[] positions) {
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var parcel = PlacedParcel.at(world, x, y, z);
            if (parcel == null || parcel.item() == null) continue;
            // Blasts can dent the native health section directly, bypassing a tool strike event.
            if (PlacedParcel.health(world, x, y, z) < PlacedParcel.HEALTH
                || hazard(world, x, y, z) || hazard(world, x, y - 1, z) || hazard(world, x, y + 1, z)
                || hazard(world, x - 1, y, z) || hazard(world, x + 1, y, z)
                || hazard(world, x, y, z - 1) || hazard(world, x, y, z + 1)) {
                Blocks.place(world, x, y, z, "air", Direction.UP);
            }
        }
    }

    static boolean hazard(World world, int x, int y, int z) {
        var liquid = Fluids.fluid(world, x, y, z);
        if (liquid != null && (Fluids.isWater(liquid) || liquid.getId().startsWith("Lava") || liquid.getId().contains("Fire")))
            return true;
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null) return false;
        String id = block.getId();
        return "Deco_Fire".equals(id) || (id.equals("Bench_Campfire") || id.contains("Brazier"))
            && Airing.at(world, x, y, z) == Airing.SMOKING;
    }
}
