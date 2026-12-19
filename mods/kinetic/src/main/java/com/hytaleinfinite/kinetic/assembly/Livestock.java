package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A single livestock contact. Animal and player harvests share the NPC's persistent alarm. */
record Livestock(Ref<EntityStore> animal, String role, String drops, @Nullable LiquidMeasure milk,
                 @Nullable AnimalMeals.Pair pair) {
    static final String SHEARS = "Tool_Shears_Basic";
    private static final String READY = "Harvest_Ready";

    static boolean supply(String id) {
        return SHEARS.equals(id) || AnimalMeals.supply(id) || LiquidMeasure.BUCKET.equals(id) || LiquidMeasure.WOODEN_BUCKET.equals(id)
            || FluidContainers.EMPTY.equals(id);
    }

    @Nullable
    static String role(Ref<EntityStore> ref) {
        if (!ref.isValid()) return null;
        var store = ref.getStore();
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (npc == null || npc.isDespawning() || npc.isReserved() || npc.getRoleName() == null
                || npc.getRole() == null || npc.getRole().isRoleChangeRequested()
                || store.getComponent(ref, DeathComponent.getComponentType()) != null
                || store.getComponent(ref, Invulnerable.getComponentType()) != null
                || MountPlugin.getInstance() != null && (store.getComponent(ref, MountedByComponent.getComponentType()) != null
                    || store.getComponent(ref, MountedComponent.getComponentType()) != null)) return null;
        return npc.getRoleName();
    }

    @Nullable
    static Livestock plan(World world, int x, int y, int z, ItemStack hand) {
        var store = world.getEntityStore().getStore();
        var low = new Vector3d(x + .04, y + .04, z + .04);
        var high = new Vector3d(x + .96, y + .96, z + .96);
        Livestock contact = null;
        for (var ref : Creatures.touching(world, low, high)) {
            if (store.getComponent(ref, Player.getComponentType()) != null) return null;
            String role = role(ref);
            if (role == null) continue;
            if (AnimalMeals.supply(hand.getItemId())) {
                if (!AnimalMeals.standsAt(ref, x, y, z)) continue;
                if (AnimalMeals.tameable(ref, role, hand)) {
                    if (contact != null) return null;
                    contact = new Livestock(ref, role, "", null, null);
                } else if (AnimalMeals.ready(ref, role, hand)) {
                    if (contact != null) return null;
                    contact = new Livestock(ref, role, "", null, AnimalMeals.pair(world, x, y, z, ref, role, hand));
                }
                continue;
            }
            String drops = switch (role) {
                case "Tamed_Cow" -> "Drop_Cow_Harvest";
                case "Tamed_Mosshorn", "Tamed_Mosshorn_Plain" -> "Drop_Mosshorn_Poop";
                case "Tamed_Sheep" -> "Drop_Sheep_Harvest";
                case "Tamed_Chicken", "Tamed_Chicken_Desert" -> "Drop_Chicken_Harvest";
                case "Tamed_Skrill" -> "Drop_Skrill_Harvest";
                default -> null;
            };
            if (drops == null) continue;
            String liquid = role.equals("Tamed_Cow") ? "Milk" : role.startsWith("Tamed_Mosshorn") ? "MosshornMilk" : null;
            var milk = liquid == null ? null : LiquidMeasure.fill(hand, liquid);
            if (liquid == null ? !SHEARS.equals(hand.getItemId()) : milk == null) continue;
            var alarms = store.getComponent(ref, AlarmStore.getComponentType());
            if (alarms == null || alarms.get(READY) == null || alarms.get(READY).isSet()) continue;
            if (contact != null) return null;
            contact = new Livestock(ref, role, drops, milk, null);
        }
        return contact;
    }

    static boolean friendly(Ref<EntityStore> animal, World world, @Nullable UUID owner) {
        return friendly(animal, world, owner, false);
    }

    private static boolean friendly(Ref<EntityStore> animal, World world, @Nullable UUID owner, boolean taming) {
        if (owner == null) return true;
        var player = MachineOwners.player(world, owner);
        var store = animal.getStore();
        var group = store.getComponent(animal, WorldSupport.getComponentType());
        if (group == null) return false;
        // MachineOwners already checked the builder at this contact. A role's default applies
        // only to explicitly authorized contacts with no live player to ask about.
        var attitude = player == null ? group.getDefaultPlayerAttitude() : group.getAttitude(animal, player, store);
        if (attitude == null) return false;
        return switch (attitude) {
            case FRIENDLY, REVERED -> true;
            case NEUTRAL -> taming;
            case IGNORE -> !taming;
            default -> false;
        };
    }

    boolean taming() { return !role.startsWith("Tamed_"); }

    boolean feeding() { return drops.isEmpty() && !taming(); }

    boolean use(World world, Deployer arm) {
        if (!animal.isValid() || !friendly(animal, world, arm.owner, taming())) return false;
        if (taming()) return AnimalMeals.tame(animal, role, arm);
        if (feeding()) return pair == null ? AnimalMeals.feed(animal, arm) : pair.breed(world, animal, arm);
        if (ItemDropList.getAssetMap().getAsset(drops) == null) return false;
        var store = animal.getStore();
        var timer = store.getComponent(animal, AlarmStore.getComponentType()).get(READY);
        if (timer == null || timer.isSet()) return false;
        var results = new ArrayList<ItemStack>();
        if (milk != null) results.add(milk.result());
        for (var drop : ItemModule.get().getRandomItemDrops(drops)) if (!ItemStack.isEmpty(drop)) results.add(drop);
        if (results.isEmpty()) return false;
        var preview = arm.clone().output;
        for (var stack : results) if (preview.insert(stack, false) != stack.getQuantity()) return false;
        var now = store.getResource(WorldTimeResource.getResourceType()).getGameTime();
        timer.set(animal, now.plusSeconds(ThreadLocalRandom.current().nextLong(11 * 3600, 14 * 3600 + 1)), store);
        if (milk == null) arm.wear();
        else arm.consumeOne();
        for (var stack : results) arm.output.insert(stack, false);
        if (role.equals("Tamed_Sheep")) shear();
        return true;
    }

    /** The livestock role puts its wool back when Harvest_Ready expires. Preserve other markings. */
    private void shear() {
        var store = animal.getStore();
        var component = store.getComponent(animal, ModelComponent.getComponentType());
        if (component == null) return;
        var model = component.getModel();
        var asset = ModelAsset.getAssetMap().getAsset(model.getModelAssetId());
        if (asset == null || model.getRandomAttachmentIds() == null) return;
        var parts = new HashMap<>(model.getRandomAttachmentIds());
        if (parts.remove("Fleece") == null) return;
        var bare = Model.createScaledModel(asset, model.getScale(), parts);
        store.putComponent(animal, ModelComponent.getComponentType(), new ModelComponent(bare));
        var saved = store.getComponent(animal, PersistentModel.getComponentType());
        if (saved != null) saved.setModelReference(bare.toReference());
    }
}
