package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.modules.projectile.config.StandardPhysicsProvider;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Both ignition methods enter the ordinary five-second countdown, including the saved range and warning. */
public final class ChargeIgnition extends BlockInteraction {
    static final String ID = "CircuitryIgnite";
    public static final BuilderCodec<ChargeIgnition> CODEC = BuilderCodec
        .builder(ChargeIgnition.class, ChargeIgnition::new, SimpleBlockInteraction.CODEC)
        .documentation("Ignite an inert Fission or Nova Charge with a striker or ember.").build();

    private static final String STRIKER = "Circuitry_Igniter", EMBER = "Circuitry_Ember_Charge";

    @Override
    public boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var actor = context.getEntity();
        if (actor == null || ItemStack.isEmpty(held) || !held.isValid() || !(EMBER.equals(held.getItemId())
                || STRIKER.equals(held.getItemId()) && held.getQuantity() == 1 && held.getDurability() >= 1)) return false;
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var player = entities.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || bar == null || bar.getActiveSlot() < 0 || context.getHeldItemSlot() != bar.getActiveSlot()
                || context.getHeldItemContainer() != bar.getInventory()) return false;
        var target = Target.at(world, block);
        if (target == null) return false;
        short slot = bar.getActiveSlot();
        // Native Use events must be invoked outside the interaction command buffer.
        world.execute(() -> target.ignite(player, actor, slot, held));
        return true;
    }

    private record Target(World world, int x, int y, int z, FissionCharge device, boolean extended) {
        @Nullable static Target at(World world, Vector3i at) {
            var device = FissionPlants.charge(world, at.x, at.y, at.z);
            return device == null || device.fuse() != 0 ? null : new Target(world, at.x, at.y, at.z, device, device.extended());
        }

        boolean ready() {
            return device.fuse() == 0 && device.extended() == extended && FissionPlants.charge(world, x, y, z) == device;
        }

        boolean aimed(PlayerRef player, Ref<EntityStore> actor, short slot, ItemStack held) {
            var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
            if (bar == null || slot != bar.getActiveSlot() || !held.equals(bar.getInventory().getItemStack(slot))) return false;
            var look = TargetUtil.getLook(actor, actor.getStore());
            var eye = look.getPosition();
            var aim = look.getDirection();
            if (!EquipmentWork.validRay(eye, aim)) return false;
            var hit = FieldRay.aim(world, actor, eye, aim, EquipmentWork.reach(Augmentations.profile(player)));
            return hit.target() == null && hit.block() != null && hit.block().equals(x, y, z);
        }

        void ignite(PlayerRef player, Ref<EntityStore> actor, short slot, ItemStack held) {
            boolean hand = slot >= 0;
            if (!world.isInThread() || !ready() || !actor.equals(ChargeStations.live(world, player))
                    || hand && !aimed(player, actor, slot, held)
                    || !BlastWave.mayOperate(world, x, y, z, player.getUuid(), true) || !ready()
                    || !MachineActor.use(world, actor, BlockPos.pack(x, y, z), InteractionType.Secondary, held)
                    || !BlastWave.mayOperate(world, x, y, z, player.getUuid(), true) || !ready()
                    || !actor.equals(ChargeStations.live(world, player))) return;
            if (hand) {
                if (!aimed(player, actor, slot, held)) return;
                if (!Creatures.isCreative(actor.getStore(), actor)) {
                    var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
                    var paid = STRIKER.equals(held.getItemId()) ? held.withDurability(held.getDurability() - 1)
                        : held.getQuantity() == 1 ? ItemStack.EMPTY : held.withQuantity(held.getQuantity() - 1);
                    if (!bar.getInventory().replaceItemStackInSlot(slot, held, paid).succeeded() || !ready()) return;
                }
            }
            device.arm(player.getUuid());
            BlockEntities.markChanged(world, x, y, z);
        }
    }

    /** Observe the game's actual first fireball impact. Ignore entity hits, old shots and non-player fire. */
    static final class Fireballs extends RefSystem<EntityStore> {
        private final Query<EntityStore> query = Query.and(Projectile.getComponentType(), ModelComponent.getComponentType(),
            StandardPhysicsProvider.getComponentType());

        @Override public Query<EntityStore> getQuery() { return query; }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                                  @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {
            if (reason != AddReason.SPAWN) return;
            var model = buffer.getComponent(ref, ModelComponent.getComponentType()).getModel().getModelAssetId();
            if (!"Fireball".equals(model) && !"Ability_Fireball".equals(model)) return;
            var physics = buffer.getComponent(ref, StandardPhysicsProvider.getComponentType());
            var nativeImpact = physics.getImpactConsumer();
            var owner = physics.getCreatorUuid();
            if (nativeImpact == null || owner == null) return;
            var shooter = store.getExternalData().getRefFromUUID(owner);
            if (shooter == null || !shooter.isValid()) return;
            var player = buffer.getComponent(shooter, PlayerRef.getComponentType());
            if (player == null) return;
            physics.setImpactConsumer((shot, point, block, hit, detail, commands) -> {
                physics.setImpactConsumer(nativeImpact);
                var world = commands.getExternalData().getWorld();
                var target = hit == null && block != null && point != null && point.isFinite()
                    && point.distanceSquared(block.x + .5, block.y + .5, block.z + .5) <= 2.25
                    ? Target.at(world, block) : null;
                nativeImpact.onImpact(shot, point, block, hit, detail, commands);
                if (target != null) world.execute(() -> target.ignite(player, shooter, (short) -1, ItemStack.EMPTY));
            });
        }

        @Override public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer) {}
    }
}
