package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.StateSupport;
import com.hypixel.hytale.server.npc.systems.RoleChangeSystem;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Foods accepted by the installed livestock roles. Each meal is paid by the machine. */
final class AnimalMeals {
    private static final Map<String, String> YOUNG = new HashMap<>();
    private static final Map<String, String> FOODS = new HashMap<>();

    static {
        food("Bison", "Cauliflower", "Bison_Calf");
        food("Boar", "Pumpkin", "Boar_Piglet");
        food("Camel", "Tomato", "Camel_Calf");
        food("Chicken", "Corn", "Chicken_Chick");
        food("Chicken_Desert", "Cotton", "Chicken_Desert_Chick");
        food("Cow", "Lettuce", "Cow_Calf");
        food("Goat", "Apple", "Goat_Kid");
        food("Horse", "Carrot", "Horse_Foal");
        food("Mosshorn", "Potato");
        food("Mosshorn_Plain", "Potato");
        food("Mouflon", "Apple", "Mouflon_Lamb");
        food("Pig", "Turnip", "Pig_Piglet");
        food("Pig_Wild", "Aubergine", "Pig_Wild_Piglet");
        food("Rabbit", "Carrot", "Bunny");
        food("Ram", "Apple", "Ram_Lamb");
        food("Sheep", "Lettuce", "Sheep_Lamb");
        food("Skrill", "Chilli", "Skrill_Chick");
        food("Turkey", "Corn", "Turkey_Chick");
        food("Warthog", "Onion", "Warthog_Piglet");
    }

    private AnimalMeals() {}

    private static void food(String adult, String crop, String... young) {
        String item = crop.equals("Apple") ? "Plant_Fruit_Apple" : "Plant_Crop_" + crop + "_Item";
        FOODS.put("Tamed_" + adult, item);
        for (String child : young) {
            FOODS.put("Tamed_" + child, item);
            YOUNG.put("Tamed_" + adult, "Tamed_" + child);
        }
    }

    static boolean supply(String id) {
        return (id.startsWith("Plant_Crop_") || id.equals("Plant_Fruit_Apple")) && FOODS.containsValue(id);
    }

    /** The wild and livestock roles use the same preferred crop. Sleeping and already claimed
     * animals stay as they are. Only the role system may change a wild animal into livestock. */
    static boolean tameable(Ref<EntityStore> animal, String role, ItemStack hand) {
        String next = "Tamed_" + role;
        if (!hand.getItemId().equals(FOODS.get(next)) || !hand.isStackableWith(new ItemStack(hand.getItemId()))) return false;
        var store = animal.getStore();
        if (store.getExternalData().getWorld().getWorldConfig().isAllNPCFrozen()) return false;
        var states = store.getComponent(animal, StateSupport.getComponentType());
        String current = states == null ? null : states.getStateName();
        return current != null && !current.startsWith("Sleep") && !current.startsWith("Combat")
            && NPCPlugin.get() != null && NPCPlugin.get().hasRoleName(next);
    }

    static boolean tame(Ref<EntityStore> animal, String role, Deployer arm) {
        if (!role.equals(Livestock.role(animal)) || arm.hand() == null || !tameable(animal, role, arm.hand())) return false;
        var store = animal.getStore();
        var npc = store.getComponent(animal, NPCComponent.getComponentType());
        int next = NPCPlugin.get().getIndex("Tamed_" + role);
        if (npc == null || next < 0) return false;
        var current = npc.getRole();
        RoleChangeSystem.requestRoleChange(animal, current, next, true, "$Tamed", null, true, store);
        if (!current.isRoleChangeRequested()) return false;
        arm.consumeOne();
        return true;
    }

    static boolean ready(Ref<EntityStore> animal, String role, ItemStack hand) {
        if (!hand.getItemId().equals(FOODS.get(role)) || !hand.isStackableWith(new ItemStack(hand.getItemId()))) return false;
        var store = animal.getStore();
        if (store.getExternalData().getWorld().getWorldConfig().isAllNPCFrozen()) return false;
        var states = store.getComponent(animal, StateSupport.getComponentType());
        var alarms = store.getComponent(animal, AlarmStore.getComponentType());
        if (states == null || alarms == null || states.inState("SeekFood", "Ate")) return false;
        var timer = alarms.get("Eat_Ready");
        if (timer == null || timer.isSet()) return false;
        String name = states.getStateName();
        return name != null && (name.startsWith("Idle") || name.startsWith("SeekFood") || name.startsWith("Greet"));
    }

    static boolean standsAt(Ref<EntityStore> animal, int x, int y, int z) {
        var transform = animal.getStore().getComponent(animal, TransformComponent.getComponentType());
        if (transform == null) return false;
        var p = transform.getPosition();
        return Math.floor(p.x) == x && Math.abs(p.y - y) < .35 && Math.floor(p.z) == z;
    }

    @Nullable
    static Pair pair(World world, int x, int y, int z, Ref<EntityStore> animal, String role, ItemStack stack) {
        var young = YOUNG.get(role);
        int max = KineticSettings.current().herdSizeLimit();
        if (young == null || max < 3 || stack.getQuantity() < 2 || !world.getWorldConfig().isSpawningNPC()
                || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || !standsAt(animal, x, y, z)
                || NPCPlugin.get() == null || !NPCPlugin.get().hasRoleName(young)) return null;
        var members = Creatures.touching(world, new Vector3d(x - 8, y - 8, z - 8), new Vector3d(x + 9, y + 9, z + 9));
        int count = 0;
        Ref<EntityStore> mate = null;
        long beside = 0;
        for (var ref : members) {
            var npc = ref.getStore().getComponent(ref, NPCComponent.getComponentType());
            if (npc == null || !FOODS.containsKey(npc.getRoleName())) continue;
            if (++count >= max) return null;
            if (animal.equals(ref) || !role.equals(Livestock.role(ref)) || !ready(ref, role, stack)) continue;
            for (Direction d : Direction.ALL) {
                if (d.dy != 0 || !standsAt(ref, x + d.dx, y, z + d.dz)) continue;
                if (mate != null) return null;
                mate = ref;
                beside = BlockPos.pack(x + d.dx, y, z + d.dz);
            }
        }
        if (mate == null || !Blocks.isClear(Blocks.type(world, BlockPos.x(beside), y, BlockPos.z(beside)))) return null;
        for (Direction d : Direction.ALL) {
            if (d.dy != 0) continue;
            int nx = x + d.dx, nz = z + d.dz;
            var floor = Blocks.type(world, nx, y - 1, nz);
            long spot = BlockPos.pack(nx, y, nz);
            if (spot == beside || floor == null || floor.isUnknown() || !floor.isCubeDrawType()
                    || floor.getMaterial() != BlockMaterial.Solid || floor.getDamageToEntities() > 0
                    || KineticNetworks.of(world).isSwept(nx, y - 1, nz)
                    || !BlockMotion.clear(world, spot) || !BlockMotion.clear(world, BlockPos.offset(spot, Direction.UP))) continue;
            return new Pair(mate, role, beside, young, spot);
        }
        return null;
    }

    /** Both adults and the free cell must still match the planned stroke after the owner's use events. */
    record Pair(Ref<EntityStore> mate, String role, long beside, String young, long spot) {
        boolean permit(World world, @Nullable UUID owner, Direction face, @Nullable ItemStack hand) {
            return MachineOwners.permitAnimal(world, owner, beside, face, hand, role)
                && MachineOwners.permitAnimal(world, owner, spot, face, hand, young);
        }

        boolean breed(World world, Ref<EntityStore> animal, Deployer arm) {
            if (!mate.isValid() || !Livestock.friendly(mate, world, arm.owner)) return false;
            var store = animal.getStore();
            var at = new Vector3d(BlockPos.x(spot) + .5, BlockPos.y(spot) + .01, BlockPos.z(spot) + .5);
            var before = arm.hand();
            var npc = NPCPlugin.get().spawnNPC(store, young, null, at, new Rotation3f());
            if (npc == null || !npc.first().isValid()) return false;
            if (!role.equals(Livestock.role(animal)) || !role.equals(Livestock.role(mate)) || !before.equals(arm.hand())
                    || !ready(animal, role, before) || !ready(mate, role, before)
                    || !feed(animal, arm) || !feed(mate, arm)) {
                if (npc.first().isValid()) store.removeEntity(npc.first(), RemoveReason.REMOVE);
                return false;
            }
            return true;
        }
    }

    /** Enter the role's own meal state so it can restore health and manage its food and greeting alarms. */
    static boolean feed(Ref<EntityStore> animal, Deployer arm) {
        var store = animal.getStore();
        var states = store.getComponent(animal, StateSupport.getComponentType());
        if (states == null) return false;
        states.setState(animal, "SeekFood", "Ate", store);
        if (!states.inState("SeekFood", "Ate")) return false;
        arm.consumeOne();
        return true;
    }
}
