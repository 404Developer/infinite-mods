package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.builtin.mounts.BlockMountComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mixing.BurnerInteraction;
import com.hytaleinfinite.kinetic.ui.FreightScreen;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Open the adjacent ledger empty-handed, or pay a list without exposing its private stock. */
public final class StockKeeper {
    private StockKeeper() {}

    static void start(JavaPlugin plugin) {
        var registry = plugin.getEntityStoreRegistry();
        registry.registerSystem(new Burner());
        registry.registerSystem(new Seated());
    }

    @Nullable
    private static Vector3i counter(World world, Vector3i keeper) {
        Vector3i found = null;
        for (var side : Direction.ALL) {
            var at = new Vector3i(keeper).add(side.dx, side.dy, side.dz);
            var link = Freight.at(world, at.x, at.y, at.z);
            if (link == null || link.kind() != Freight.LINK) continue;
            if (found != null) return null;
            found = at;
        }
        return found;
    }

    @Nullable
    private static Vector3i seat(Store<EntityStore> store, Ref<EntityStore> target) {
        if (target == null || !target.isValid() || target.getStore() != store
                || store.getComponent(target, NPCComponent.getComponentType()) == null) return null;
        var mount = store.getComponent(target, MountedComponent.getComponentType());
        if (mount == null || mount.getMovementControllerType() != MovementControllerType.Seat) return null;
        var ref = mount.getMountedToBlock();
        if (ref == null || !ref.isValid()) return null;
        var chair = ref.getStore().getComponent(ref, BlockMountComponent.getComponentType());
        return chair == null || chair.isDead() || !chair.getSeatedEntities().contains(target) ? null : chair.getBlockPos();
    }

    public static boolean serving(World world, Ref<EntityStore> actor) {
        var at = seat(world.getEntityStore().getStore(), actor);
        return at != null && counter(world, at) != null;
    }

    private static boolean burner(World world, Vector3i at) {
        var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        return block != null && BurnerInteraction.ID.equals(block.getId());
    }

    private static boolean available(Store<EntityStore> store, Ref<EntityStore> actor, Vector3i at) {
        if (!actor.isValid() || actor.getStore() != store) return false;
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var body = store.getComponent(actor, TransformComponent.getComponentType());
        var held = held(bar);
        return body != null && body.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 36
            && bar != null && (ItemStack.isEmpty(held) || MarketBasket.present(held));
    }

    @Nullable
    private static ItemStack held(@Nullable InventoryComponent.Hotbar bar) {
        return bar == null || bar.getActiveSlot() < 0 ? null : bar.getInventory().getItemStack(bar.getActiveSlot());
    }

    private static boolean visit(Store<EntityStore> store, Ref<EntityStore> actor, Vector3i at,
                                 @Nullable Ref<EntityStore> target) {
        var world = store.getExternalData().getWorld();
        if (at == null || !available(store, actor, at)) return false;
        var desk = counter(world, at);
        if (desk == null) return false;
        var link = Freight.at(world, desk.x, desk.y, desk.z);
        var viewer = store.getComponent(actor, PlayerRef.getComponentType());
        var sheet = held(store.getComponent(actor, InventoryComponent.Hotbar.getComponentType()));
        boolean shopping = MarketBasket.present(sheet);
        if (viewer == null || link == null || !(shopping ? link.locked() : link.accessible(viewer.getUuid()))) return false;
        var states = store.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean pay = states != null && states.getMovementStates() != null && states.getMovementStates().crouching;
        var keeper = new Vector3i(at);
        world.execute(() -> {
            if (!available(store, actor, keeper) || !actor.equals(viewer.getReference()) || !desk.equals(counter(world, keeper))
                    || Freight.at(world, desk.x, desk.y, desk.z) != link
                    || (target == null ? !burner(world, keeper) : !keeper.equals(seat(store, target)))) return;
            var player = store.getComponent(actor, Player.getComponentType());
            if (player == null || player.getPageManager().getCustomPage() != null) return;
            var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
            if (!java.util.Objects.equals(sheet, held(bar))) return;
            if (shopping) {
                if (!pay) {
                    viewer.sendMessage(Message.raw("Crouch + F to pay this shopping list"));
                    return;
                }
                var items = InventoryComponent.getCombined(store, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
                var pos = BlockPos.pack(desk.x, desk.y, desk.z);
                if (sheet.equals(items.getItemStack(bar.getActiveSlot()))) {
                    viewer.sendMessage(Message.raw(MarketBasket.checkout(world, pos, link, items, bar.getActiveSlot())));
                }
                return;
            }
            var page = FreightScreen.open(viewer, BlockModule.getBlockEntity(world, desk.x, desk.y, desk.z));
            if (page != null) player.getPageManager().openCustomPage(actor, store, page);
        });
        return true;
    }

    private static final class Burner extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        Burner() { super(UseBlockEvent.Pre.class); }
        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            if (event.isCancelled() || event.getInteractionType() != InteractionType.Use || event.getTargetBlock() == null
                    || !event.getChunkGrid().isMainChunkGrid()) return;
            var at = event.getTargetBlock();
            var actor = chunk.getReferenceTo(i);
            if (actor.equals(event.getContext().getEntity()) && burner(store.getExternalData().getWorld(), at)
                    && visit(store, actor, at, null)) event.setCancelled(true);
        }
    }

    private static final class Seated extends EntityEventSystem<EntityStore, UseEntityEvent.Pre> {
        Seated() { super(UseEntityEvent.Pre.class); }
        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseEntityEvent.Pre event) {
            if (event.isCancelled() || event.getInteractionType() != InteractionType.Use) return;
            var actor = chunk.getReferenceTo(i);
            var npc = event.getTargetEntity();
            if (actor.equals(event.getContext().getEntity()) && visit(store, actor, seat(store, npc), npc))
                event.setCancelled(true);
        }
    }
}
