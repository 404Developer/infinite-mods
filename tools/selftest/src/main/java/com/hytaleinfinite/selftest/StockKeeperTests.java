package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.BlockMountAPI;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

record StockKeeperTests(SelfTest test, World world, int x, int y, int z) {
    private static final String LINK = "Kinetic_Stock_Link";

    private void place(int dx, String id) {
        test.expect(Blocks.place(world, x + dx, y, z, id, Direction.UP), "place " + id + " at the keeper counter");
    }

    private InteractionContext context(Ref<EntityStore> actor) {
        var store = actor.getStore();
        var manager = store.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        return InteractionContext.forInteraction(manager, actor, InteractionType.Use, store);
    }

    boolean useBurner(Ref<EntityStore> actor) {
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context(actor),
            new Vector3i(x, y, z), Blocks.type(world, x, y, z));
        actor.getStore().invoke(actor, event);
        return event.isCancelled();
    }

    void use(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var before = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var held = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        visitor.keepUp(true);
        CrewCapTests.wear(test, actor);
        visitor.stand(x + .5, y, z - 2.5);
        for (int i = -1; i <= 2; i++) Blocks.place(world, x + i, y - 1, z, "Rock_Stone", Direction.UP);
        place(0, "Kinetic_Burner");
        place(1, LINK);
        place(2, "Furniture_Village_Chair");
        test.later(5, () -> {
            bar.getInventory().setItemStackForSlot(slot, new ItemStack("Ingredient_Stick"), false);
            test.expect(!useBurner(actor), "holding an item leaves fuel and decoration interactions alone");
            bar.getInventory().removeItemStackFromSlot(slot, false);
            var link = Freight.at(world, x + 1, y, z);
            var other = UUID.randomUUID();
            test.expect(link.togglePrivate(other) && !useBurner(actor) && link.togglePrivate(other),
                "a keeper cannot expose a private stock ledger");
            place(-1, LINK);
            test.expect(!useBurner(actor), "a keeper between two ledgers cannot choose one for the visitor");
            place(-1, "air");
            link.cycleNetwork(5);
            test.expect(useBurner(actor), "empty F at a burner routes to its single adjacent ledger");
        });
        test.later(10, () -> {
            test.expect(visitor.hasPage() && visitor.text("Network").equals("K6"),
                "the burner opens the adjacent stock ledger on its own channel K6");
            if (visitor.hasPage()) visitor.dismiss();
        });
        test.later(15, () -> {
            var result = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + 2.5, y + .2, z + .5), new Rotation3f());
            if (!test.expect(result != null && result.first().isValid(), "spawn a shop attendant")) return;
            var npc = result.first();
            var event = new UseEntityEvent.Pre(InteractionType.Use, context(actor), npc);
            store.invoke(actor, event);
            test.expect(!event.isCancelled(), "a wandering creature keeps its normal interaction");
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                    BlockMountAPI.mountOnBlock(npc, buffer, new Vector3i(x + 2, y, z), new Vector3d(x + 2.5, y + .5, z + .5));
                }
            });
            test.later(3, () -> {
                var seated = new UseEntityEvent.Pre(InteractionType.Use, context(actor), npc);
                store.invoke(actor, seated);
                test.expect(seated.isCancelled(), "a native seat identifies the keeper's ledger");
                test.expect(CrewCapTests.count(world, CrewCapTests.RED, x + 2.5, y + .8, z + .5) == 1,
                    "the seated shopkeeper has a single noncollectible cap");
            });
            test.later(8, () -> {
                test.expect(visitor.hasPage() && visitor.text("Network").equals("K6"), "a seated chicken can serve the same shop");
                if (visitor.hasPage()) visitor.dismiss();
                if (npc.isValid()) store.removeEntity(npc, RemoveReason.REMOVE);
            });
        });
        test.later(30, () -> {
            test.expect(CrewCapTests.count(world, CrewCapTests.RED, x + 2.5, y + .8, z + .5) == 0,
                "closing the staffed seat withdraws the cap");
            if (ItemStack.isEmpty(held)) bar.getInventory().removeItemStackFromSlot(slot, false);
            else bar.getInventory().setItemStackForSlot(slot, held, false);
            if (active < 0) bar.setActiveSlot(active, actor, store);
            visitor.stand(before.x, before.y, before.z);
            for (int i = -1; i <= 2; i++) for (int height = 0; height >= -1; height--)
                Blocks.place(world, x + i, y + height, z, "air", Direction.UP);
            visitor.keepUp(false);
            new MarketClothTests(test, world, x, y, z).schedule(visitor, then);
        });
    }
}
