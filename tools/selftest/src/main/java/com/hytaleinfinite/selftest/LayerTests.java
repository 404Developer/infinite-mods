package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

record LayerTests(SelfTest test, World world, int x, int y, int z) {
    private static final String TANK = "Kinetic_Fluid_Tank";
    private static Vector3i forbidden;
    private static boolean blocked;

    static final class Protection extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Protection() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (forbidden != null && forbidden.equals(event.getTargetBlock()) && KineticPlacement.planned(event)) {
                event.setCancelled(true);
                blocked = true;
            }
        }
    }

    void run(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var old = new Rotation3f(head.getRotation());
        var origin = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var prior = items.getItemStack(slot);
        var fruit = new ItemStack("Plant_Fruit_Spiral");
        var nibs = MachineRecipes.find("Kinetic_Millstone", fruit);
        test.expect(nibs != null && nibs == MachineRecipes.find("Circuitry_Pulverizer", fruit)
            && MachineRecipes.of("Kinetic_Millstone").size() == 103, "both mills share the same spiral nib recipe");
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            if (i < 2 && j < 2) test.place(x + i, y, z + j, TANK, UP);
            test.place(x + i, y + j, z + 7, ItemVault.BLOCK, SOUTH);
        }
        test.later(4, () -> {
            var tank = KineticTank.at(world, x, y, z);
            var vault = ItemVault.at(world, x + 1, y + 1, z + 7);
            test.expect(tank.layer(UP).length == 4 && tank.layer(DOWN).length == 4 && tank.layer(EAST).length == 0
                && vault.layer(NORTH).length == 9 && vault.layer(SOUTH).length == 9 && vault.layer(UP).length == 0,
                "only extensible end caps offer a layer");
            visitor.stand(x + .5, y + 3, z + .5);
            head.setRotation(Rotation3f.lookAt(0, -1, 0));
            place(visitor, TANK, new Vector3i(x, y + 1, z));
            test.later(4, () -> {
                var port = FluidLookup.find(world, x, y, z, UP);
                test.expect(port.capacity() == 64_000 && items.getItemStack(slot).getQuantity() == 6,
                    "one top click completes a paid 2 by 2 tank layer · " + port.capacity() + " / " + items.getItemStack(slot));
                visitor.stand(x + 1.5, y, z + 3.5);
                head.setRotation(Rotation3f.lookAt(0, 0, 1));
                var point = new Vector3i(x + 1, y + 1, z + 6);
                place(visitor, ItemVault.BLOCK, point);
                test.later(4, () -> {
                    test.expect(vault.length() == 2 && items.getItemStack(slot).getQuantity() == 1,
                        "one end click completes a paid 3 by 3 vault layer · " + vault.length() + " / " + items.getItemStack(slot));
                    forbidden = new Vector3i(x + 2, y + 2, z + 5);
                    blocked = false;
                    place(visitor, ItemVault.BLOCK, point.add(0, 0, -1));
                    test.later(4, () -> {
                        test.expect(blocked && vault.length() == 2 && items.getItemStack(slot).getQuantity() == 9
                            && ItemVault.at(world, x, y, z + 5) == null, "one veto prevents all extra placements and charges");
                        forbidden = null;
                        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
                            if (i < 2 && j < 2) for (int k = 0; k < 2; k++) Blocks.place(world, x + i, y + k, z + j, "air", UP);
                            for (int k = 5; k <= 7; k++) Blocks.place(world, x + i, y + j, z + k, "air", UP);
                        }
                        if (ItemStack.isEmpty(prior)) items.removeItemStackFromSlot(slot);
                        else items.setItemStackForSlot(slot, prior, false);
                        if (mode != GameMode.Adventure) Player.setGameMode(actor, mode, store);
                        visitor.stand(origin.x, origin.y, origin.z);
                        head.setRotation(old);
                        then.run();
                    });
                });
            });
        });
    }

    /** Invoke the native placement event and complete the first placement as the game would. */
    private void place(PretendPlayer visitor, String id, Vector3i at) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var stack = new ItemStack(id, 10);
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), stack, false);
        var event = new PlaceBlockEvent(world.getChunkStore(), stack, new Vector3i(at), RotationTuple.NONE);
        var clicked = KineticPlacement.clicked(world, store, ref, at);
        store.invoke(ref, event);
        test.expect(!event.isCancelled() && at.equals(event.getTargetBlock())
            && clicked != null && Blocks.place(world, at.x, at.y, at.z, id, event.getRotation()),
            "lay the first section of " + id + " · ray hit " + clicked);
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), stack.withQuantity(9), false);
    }
}
