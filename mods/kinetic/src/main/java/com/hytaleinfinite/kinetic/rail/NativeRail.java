package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Fit the compact clamp in the place of one straight native rail. Other track geometry is left alone. */
final class NativeRail {
    private static final String RAIL = "Rail";

    private NativeRail() {}

    private static boolean rail(World world, long p) {
        var type = Blocks.withoutState(Blocks.type(world, x(p), y(p), z(p)));
        return type != null && RAIL.equals(type.getId());
    }

    static boolean request(World world, Ref<EntityStore> actor, PlayerRef player, long target, ItemStack item) {
        long p = rail(world, target) ? target : offset(target, Direction.DOWN);
        if (!rail(world, p)) return false;
        var type = Blocks.type(world, x(p), y(p), z(p));
        var rotation = Blocks.rotation(world, x(p), y(p), z(p));
        // Run the two protection events after the caller's command buffer has flushed.
        world.execute(() -> {
            if (!actor.isValid() || !player.isValid() || !actor.equals(player.getReference())
                || actor.getStore() != world.getEntityStore().getStore()) return;
            if (!fit(world, actor, p, item, type, rotation)) {
                player.sendMessage(Message.translation("kinetic.track.nativeBlocked"));
                Blocks.resend(world, x(p), y(p), z(p));
            }
        });
        return true;
    }

    private static List<Ref<EntityStore>> carts(World world, long p) {
        List<Ref<EntityStore>> found = new ArrayList<>();
        world.getEntityStore().getStore().forEachChunk(MinecartComponent.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var pose = buffer.getComponent(chunk.getReferenceTo(i), TransformComponent.getComponentType());
                if (pose != null && pose.getPosition().distanceSquared(x(p) + .5, y(p) + .5, z(p) + .5) < 1.5)
                    found.add(chunk.getReferenceTo(i));
            }
        });
        return found;
    }

    @SuppressWarnings("deprecation")
    static BlockMotion.Settings carry(World world, long p) {
        if (world.getEntityStore().getStore().isProcessing() || !carts(world, p).isEmpty()
            || !RAIL.equals(Blocks.type(world, x(p), y(p), z(p)).getId())) return null;
        return NativeRail::rail;
    }

    private static boolean stopped(Ref<EntityStore> ref, long pos) {
        if (!ref.isValid()) return false;
        var store = ref.getStore();
        var cart = store.getComponent(ref, MinecartComponent.getComponentType());
        var passengers = store.getComponent(ref, MountedByComponent.getComponentType());
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var speed = store.getComponent(ref, Velocity.getComponentType());
        return cart != null && "Rail_Kart".equals(cart.getSourceItem()) && cart.getNumberOfHits() == 0
            && (passengers == null || passengers.getPassengers().isEmpty())
            && store.getComponent(ref, MountedComponent.getComponentType()) == null
            && store.getComponent(ref, Teleport.getComponentType()) == null
            && store.getComponent(ref, PendingTeleport.getComponentType()) == null
            && (speed == null || speed.getSpeed() < .05) && pose != null
            && Math.abs(pose.getPosition().x - x(pos) - .5) <= .4
            && Math.abs(pose.getPosition().z - z(pos) - .5) <= .4
            && Math.abs(pose.getPosition().y - y(pos) - .35) <= .45;
    }

    @SuppressWarnings("deprecation") // Only transfer ownership outside an entity update.
    static boolean receive(World world, long pos, PlayerRef player) {
        if (!world.isInThread() || player == null || !player.isValid()) return false;
        var actor = player.getReference();
        var store = world.getEntityStore().getStore();
        if (actor == null || !actor.isValid() || actor.getStore() != store || store.isProcessing()
            || !ItemStack.isEmpty(InventoryComponent.getItemInHand(store, actor))
            || !WorkshopAim.visible(world, actor, new Vector3i(x(pos), y(pos), z(pos)))
            || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.wreck() || rail.gauge() != Rail.COMPACT || rail.kind() != Rail.ASSEMBLER
            || rail.occupied() || BlockMotion.occupied(world, pos)) return false;
        var candidates = carts(world, pos);
        if (candidates.size() != 1) return false;
        var kart = candidates.getFirst();
        if (!stopped(kart, pos)) return false;
        return RailOrders.place(world, pos, rail, new ItemStack("Rail_Kart"), true, () -> {
            if (rail.occupied() || rail != Railways.at(world, pos) || !stopped(kart, pos)) return false;
            store.removeEntity(kart, RemoveReason.REMOVE);
            return !kart.isValid();
        }) == RailOrders.Result.PARKED;
    }

    private static boolean ready(World world, Ref<EntityStore> actor, long p, Vector3i at, BlockType type, RotationTuple rotation) {
        var cfg = world.getGameplayConfig().getWorldConfig();
        return type != null && RAIL.equals(type.getId()) && rotation != null && cfg.isBlockPlacementAllowed()
            && cfg.isBlockGatheringAllowed() && cfg.isBlockBreakingAllowed(type) && actor.isValid()
            && actor.getStore() == world.getEntityStore().getStore() && WorkshopAim.visible(world, actor, at)
            && Blocks.type(world, at.x, at.y, at.z) == type && rotation.equals(Blocks.rotation(world, at.x, at.y, at.z))
            && Blocks.base(world, at.x, at.y, at.z) == p && Fluids.fluid(world, at.x, at.y, at.z) == null
            && Railways.at(world, p) == null && !KineticNetworks.of(world).isSwept(at.x, at.y, at.z)
            && Bonds.group(world, p).length == 1 && !BlockMotion.occupied(world, p)
            && TrackBeds.canPlace(world, p, CartWorks.ASSEMBLY_TRACK, rotation) && carts(world, p).isEmpty();
    }

    private static boolean fit(World world, Ref<EntityStore> actor, long p, ItemStack item, BlockType type, RotationTuple rotation) {
        var at = new Vector3i(x(p), y(p), z(p));
        if (!ready(world, actor, p, at, type, rotation)) return false;
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0) return false;
        short slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        if (!item.equals(hand.getItemStack(slot))) return false;
        var remove = new BreakBlockEvent(world.getChunkStore(), item, new Vector3i(at), type);
        store.invoke(actor, remove);
        if (remove.isCancelled() || !at.equals(remove.getTargetBlock()) || remove.getBlockType() != type
            || !item.equals(remove.getItemInHand()) || !actor.isValid()) return false;
        var one = item.withQuantity(1);
        var place = new PlaceBlockEvent(world.getChunkStore(), one, new Vector3i(at), rotation);
        LiveMirror.generated(actor, place);
        if (place.isCancelled() || !at.equals(place.getTargetBlock()) || !rotation.equals(place.getRotation())
            || !one.equals(place.getItemInHand()) || !ready(world, actor, p, at, type, rotation)
            || bar != store.getComponent(actor, InventoryComponent.Hotbar.getComponentType())
            || bar.getActiveSlot() != slot || !item.equals(hand.getItemStack(slot))) return false;
        var player = store.getComponent(actor, Player.getComponentType());
        if (player == null) return false;
        boolean creative = player.getGameMode() == GameMode.Creative;
        if (!creative && !hand.removeItemStackFromSlot(slot, item, 1, true, true).succeeded()) return false;
        boolean installed = Blocks.place(world, at.x, at.y, at.z, CartWorks.ASSEMBLY_TRACK, rotation);
        if (!creative) {
            var refund = installed ? new ItemStack(RAIL) : one;
            var rest = hand.addItemStackToSlot(slot, refund).getRemainder();
            if (!ItemStack.isEmpty(rest)) {
                var bag = InventoryComponent.getCombined(store, actor, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
                rest = bag.addItemStack(rest).getRemainder();
                if (!ItemStack.isEmpty(rest)) DroppedItems.drop(world, at.x + .5, at.y + 1, at.z + .5, rest);
            }
        }
        return installed;
    }
}
