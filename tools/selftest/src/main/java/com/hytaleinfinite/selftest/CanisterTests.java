package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.CanisterUse;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

record CanisterTests(SelfTest test, World world, int x, int y, int z) {
    private static final ThreadLocal<Vector3i> FORBID = new ThreadLocal<>();

    static final class Protection extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        Protection() { super(UseBlockEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var blocked = FORBID.get();
            if (blocked != null && blocked.equals(event.getTargetBlock())) event.setCancelled(true);
        }
    }

    void run(PretendPlayer visitor) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var old = new Rotation3f(head.getRotation());
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var inventory = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var backup = new SimpleItemContainer(inventory.getCapacity());
        Containers.copy(inventory, backup);
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        visitor.stand(x + .5, y, z + .5);
        head.setRotation(Rotation3f.lookAt(1, 0, 0));
        int h = (int) Math.floor(BlockHit.eye(store, actor).y);
        var stone = "Rock_Stone";
        test.place(x + 4, h, z, stone, UP);
        try {
            inventory.clear();
            var empty = new ItemStack(FluidContainers.EMPTY);
            for (String id : List.of("Water", "Lava", "Honey", "Chocolate", "Tar_Void", "Poison", "SelfTest_Sap")) {
                var full = FluidContainers.fill(empty, id);
                items.setItemStackForSlot(slot, full, false);
                test.expect(CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                    && id.equals(WorldLiquids.liquid(Fluids.fluid(world, x + 3, h, z))), "pour " + id + " against a solid face");
                test.expect(CanisterUse.use(world, actor) && full.equals(items.getItemStack(slot))
                    && Fluids.fluid(world, x + 3, h, z) == null, "recover one visible " + id + " source");
                Fluids.set(world, x + 3, h, z, null, 0);
            }
            items.setItemStackForSlot(slot, FluidContainers.fill(empty, "Milk"), false);
            test.expect(!CanisterUse.use(world, actor) && Fluids.fluid(world, x + 3, h, z) == null,
                "a canister without a world source keeps its liquid");
            items.setItemStackForSlot(slot, empty, false);
            Fluids.set(world, x + 3, h, z, "Water", 6);
            test.expect(!CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot)), "flowing water cannot fill a canister");
            Fluids.set(world, x + 3, h, z, "Water_Source", 1);
            test.place(x + 2, h, z, stone, UP);
            test.expect(!CanisterUse.use(world, actor), "a canister cannot reach through a wall");
            Blocks.place(world, x + 2, h, z, "air", UP);
            FORBID.set(new Vector3i(x + 3, h, z));
            test.expect(!CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                && WorldLiquids.source(Fluids.fluid(world, x + 3, h, z)), "a denied scoop changes neither hand nor source");
            FORBID.remove();
            for (short i = 0; i < inventory.getCapacity(); i++) {
                inventory.setItemStackForSlot(i, new ItemStack("Ingredient_Stick", 1), false);
            }
            items.setItemStackForSlot(slot, empty.withQuantity(2), false);
            test.expect(!CanisterUse.use(world, actor) && items.getItemStack(slot).getQuantity() == 2
                && WorldLiquids.source(Fluids.fluid(world, x + 3, h, z)), "a full bag reserves the source for later");
            inventory.clear();
            items.setItemStackForSlot(slot, empty.withQuantity(2), false);
            test.expect(CanisterUse.use(world, actor) && empty.equals(items.getItemStack(slot))
                && Fluids.fluid(world, x + 3, h, z) == null, "split one canister and return its filled form to the pack");
        } finally {
            FORBID.remove();
            inventory.clear();
            Containers.copy(backup, inventory);
            head.setRotation(old);
            Fluids.set(world, x + 3, h, z, null, 0);
            Blocks.place(world, x + 4, h, z, "air", UP);
        }
    }
}
