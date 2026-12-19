package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import java.util.UUID;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Small pens let real livestock move a little without stepping into adjacent arms. */
record LivestockTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHEARS = "Tool_Shears_Basic";
    private static final String STONE = "Rock_Stone";

    int schedule() {
        pen(0, 0, "Tamed_Cow", LiquidMeasure.BUCKET, LiquidMeasure.MILK);
        pen(6, 0, "Tamed_Mosshorn", LiquidMeasure.WOODEN_BUCKET, "*Deco_Bucket_State_Filled_Mosshorn_Milk");
        pen(12, 0, "Tamed_Mosshorn_Plain", FluidContainers.EMPTY, FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "MosshornMilk").getItemId());
        pen(18, 0, "Cow", LiquidMeasure.BUCKET, null);
        pen(0, 7, "Tamed_Sheep", SHEARS, "Ingredient_Fabric_Scrap_Wool");
        pen(6, 7, "Tamed_Chicken", SHEARS, "Ingredient_Feathers_Light");
        pen(12, 7, "Tamed_Chicken_Desert", SHEARS, "Ingredient_Feathers_Light");
        pen(18, 7, "Tamed_Skrill", SHEARS, "Ingredient_Feathers_Red");
        pen(0, 14, "Sheep", SHEARS, null);
        pen(6, 14, "Tamed_Cow_Calf", LiquidMeasure.BUCKET, null);
        pen(12, 14, "Tamed_Sheep", "Plant_Crop_Lettuce_Item", "meal");
        pen(18, 14, "Tamed_Chicken", "Plant_Crop_Lettuce_Item", null);
        pen(0, 21, "Tamed_Chicken", "Plant_Crop_Corn_Item", "meal");
        pen(6, 21, "Tamed_Cow_Calf", "Plant_Crop_Lettuce_Item", "meal");
        pen(12, 21, "Sheep", "Plant_Crop_Lettuce_Item", "tame");
        pen(18, 21, "Cow", "Plant_Crop_Corn_Item", null);
        if ("grove".equals(System.getProperty("infinite.test"))) {
            test.step(114, () -> pair(true));
            return 193;
        }
        return 112;
    }

    void pair(boolean breed) {
        int px = x + 13, pz = z + 21;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            for (int h = 0; h < 4; h++) {
                boolean wall = h < 3 && (Math.abs(dx) == 2 || Math.abs(dz) == 2);
                Blocks.place(world, px + dx, y + h, pz + dz, wall || h == 0 ? STONE : "air", UP);
            }
        }
        var config = world.getWorldConfig();
        boolean spawning = config.isSpawningNPC();
        test.expect(!spawning, "the farm fixture starts with automatic NPC spawning disabled");
        test.later(67, () -> config.setSpawningNPC(spawning));
        var store = world.getEntityStore().getStore();
        var first = NPCPlugin.get().spawnNPC(store, "Tamed_Chicken", null, new Vector3d(px + .5, y + 1.01, pz + .5), new Rotation3f());
        var second = NPCPlugin.get().spawnNPC(store, "Tamed_Chicken", null, new Vector3d(px + 1.5, y + 1.01, pz + .5), new Rotation3f());
        if (!test.expect(first != null && second != null, "place adjacent adult chickens")) return;
        test.place(px, y + 3, pz, Deployer.BLOCK, UP);
        test.place(px, y + 4, pz, "Kinetic_Creative_Motor", DOWN);
        var builder = UUID.randomUUID();
        int[] nursery = {0};
        var policy = MachinePermissions.register(contact -> {
            if (!builder.equals(contact.builder()) || world != contact.world()) return Decision.PASS;
            if ("Tamed_Chicken_Chick".equals(contact.product()) && ++nursery[0] == 1) return Decision.DENY;
            return Decision.ALLOW;
        });
        test.later(62, policy::close);
        test.later(6, () -> {
            var arm = Deployer.at(world, px, y + 3, pz);
            arm.bind(builder);
            test.expect(arm.insert(new ItemStack("Plant_Crop_Corn_Item", 4), false) == 4, "load two meals per adult");
            config.setSpawningNPC(true);
            KineticSource.set(world, px, y + 4, pz, 256);
        });
        test.later(58, () -> {
            config.setSpawningNPC(spawning);
            KineticSource.set(world, px, y + 4, pz, 0);
            var arm = Deployer.at(world, px, y + 3, pz);
            var flock = Creatures.touching(world, new Vector3d(px - 2, y, pz - 2), new Vector3d(px + 3, y + 4, pz + 3));
            long chicks = flock.stream().map(ref -> store.getComponent(ref, NPCComponent.getComponentType()))
                .filter(npc -> npc != null && "Tamed_Chicken_Chick".equals(npc.getRoleName())).count();
            test.expect(breed ? nursery[0] >= 2 : nursery[0] == 0,
                "the absent builder also needs permission for the young animal's cell · " + nursery[0]);
            test.expect(chicks == (breed ? 1 : 0) && new ItemStack("Plant_Crop_Corn_Item", breed ? 2 : 3).equals(arm.hand()),
                (breed ? "a pair spends two meals and has one chick" : "a zero herd limit feeds one adult without breeding")
                    + " · " + chicks + " · " + arm.hand());
            for (var ref : flock) {
                if (ref.isValid() && store.getComponent(ref, NPCComponent.getComponentType()) != null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                }
            }
        });
    }

    private void pen(int i, int j, String role, String tool, String product) {
        int px = x + i, pz = z + j;
        test.step(1, () -> {
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int h = 0; h <= 5; h++) {
                boolean wall = h <= 2 && (Math.abs(dx) == 2 || Math.abs(dz) == 2);
                Blocks.place(world, px + dx, y + h, pz + dz, wall || h == 0 ? STONE : "air", UP);
            }
            test.place(px, y + 3, pz, Deployer.BLOCK, UP);
            test.place(px, y + 4, pz, "Kinetic_Creative_Motor", DOWN);
        });
        test.step(9, () -> {
            var store = world.getEntityStore().getStore();
            var npc = NPCPlugin.get().spawnNPC(store, role, null, new Vector3d(px + .5, y + 1.01, pz + .5), new Rotation3f());
            if (!test.expect(npc != null && npc.first().isValid(), "native livestock in the pen · " + role)) return;
            var ref = npc.first();
            var id = store.getComponent(ref, UUIDComponent.getComponentType()).getUuid();
            var arm = Deployer.at(world, px, y + 3, pz);
            var stack = new ItemStack(tool, !"tame".equals(product) && (tool.equals(FluidContainers.EMPTY) || tool.startsWith("Plant_")) ? 2 : 1);
            test.expect(arm.insert(stack, false) == stack.getQuantity(), "load the correct tool for " + role);
            KineticSource.set(world, px, y + 4, pz, 256);
            test.later(68, () -> {
                var alarms = ref.isValid() ? store.getComponent(ref, AlarmStore.getComponentType()) : null;
                var timer = alarms == null ? null : alarms.get("Harvest_Ready");
                var items = arm.products();
                if (product == null) {
                    test.expect(items.isEmpty() && stack.equals(arm.hand()), "ignore a wild animal, calf milking or wrong crop · " + role);
                } else if (product.equals("tame")) {
                    // A role change can replace the live reference while retaining the animal's UUID.
                    var changed = world.getEntityStore().getRefFromUUID(id);
                    var after = changed != null && changed.isValid() ? store.getComponent(changed, NPCComponent.getComponentType()) : null;
                    test.expect(after != null && ("Tamed_" + role).equals(after.getRoleName()) && items.isEmpty()
                            && arm.hand() == null, "one preferred crop tames the same animal · "
                                + (after == null ? "missing" : after.getRoleName()) + " · " + arm.hand());
                    if (after != null && changed.isValid()) store.removeEntity(changed, RemoveReason.REMOVE);
                } else if (product.equals("meal")) {
                    var meal = alarms == null ? null : alarms.get("Eat_Ready");
                    test.expect(items.isEmpty() && stack.withQuantity(1).equals(arm.hand()) && meal != null && meal.isSet(),
                        "one meal starts the native hunger cooldown · " + role + " · " + arm.hand());
                } else {
                    test.expect(timer != null && timer.isSet() && items.stream().anyMatch(s -> s.getItemId().equals(product)),
                        "harvest once and set the native cooldown · " + role + " · " + items + " · alarm " + (timer != null && timer.isSet()));
                    test.expect(tool.equals(SHEARS) ? arm.hand() != null && SHEARS.equals(arm.hand().getItemId())
                            : stack.getQuantity() > 1 ? stack.withQuantity(1).equals(arm.hand()) : arm.hand() == null,
                        "retain shears or spend one vessel · " + role);
                    if (role.equals("Tamed_Sheep") && ref.isValid()) {
                        var parts = store.getComponent(ref, ModelComponent.getComponentType()).getModel().getRandomAttachmentIds();
                        test.expect(parts == null || !parts.containsKey("Fleece"), "wool is gone until the native alarm clears");
                        KineticSource.set(world, px, y + 4, pz, 0);
                        if (timer != null) {
                            timer.set(ref, store.getResource(WorldTimeResource.getResourceType()).getGameTime().minusSeconds(1), store);
                            test.later(30, () -> {
                                if (test.expect(ref.isValid(), "the shorn sheep stays in the pen")) {
                                    var fleece = store.getComponent(ref, ModelComponent.getComponentType()).getModel().getRandomAttachmentIds();
                                    test.expect(!timer.isSet() && fleece != null && "Wool".equals(fleece.get("Fleece")),
                                        "the native alarm restores sheep wool after the cooldown");
                                    store.removeEntity(ref, RemoveReason.REMOVE);
                                }
                            });
                            return;
                        }
                    }
                }
                if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
                KineticSource.set(world, px, y + 4, pz, 0);
            });
        });
    }
}
