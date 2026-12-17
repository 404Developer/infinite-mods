package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.freight.Parcel;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The real loose item owns the shipment in flight. Catching it or leaving the world ends landing assistance. */
public final class ParcelFlight {
    private final PlayerRef player;
    private final Ref<EntityStore> drop;
    private final ItemStack box;
    private final long until;
    private final Vector3d last;
    private int still;

    private ParcelFlight(PlayerRef player, Ref<EntityStore> drop, ItemStack box, long until, Vector3d from) {
        this.player = player;
        this.drop = drop;
        this.box = box;
        this.until = until;
        this.last = new Vector3d(from);
    }

    @Nullable public static Ref<EntityStore> launch(World world, PlayerRef player, short slot, ItemStack box, int charge) {
        if (!world.isInThread() || charge < 1 || charge > 4 || Parcel.contents(box).isEmpty()) return null;
        var ref = WorkshopKit.live(world, player);
        if (ref == null) return null;
        var store = ref.getStore();
        var session = WorkshopKit.session(store, ref);
        if (session.nextThrow > world.getTick()) return null;
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(store, ref);
        if (head == null || eye == null || !eye.isFinite() || hotbar == null || hotbar.getActiveSlot() != slot
            || slot < 0 || slot >= hotbar.getInventory().getCapacity()) return null;
        var aim = new Vector3d(head.getDirection()).normalize();
        if (!aim.isFinite()) return null;
        var from = new Vector3d(eye).add(0, -.15, 0);
        var speed = aim.mul(1 + charge * 4).add(0, 1.5, 0);
        var bar = hotbar.getInventory();
        if (!box.equals(bar.getItemStack(slot)) || !bar.removeItemStackFromSlot(slot, box, 1, true, true).succeeded()) return null;
        var drop = DroppedItems.spawn(world, from, speed, box);
        if (drop == null) {
            if (!bar.addItemStackToSlot(slot, box, true, true).succeeded()) DroppedItems.drop(world, eye.x, eye.y, eye.z, box);
            return null;
        }
        var item = drop.isValid() ? store.getComponent(drop, ItemComponent.getComponentType()) : null;
        if (item != null) item.setPickupDelay(.45f);
        int rate = Math.max(1, world.getTps());
        session.nextThrow = world.getTick() + Math.max(1, rate / 5);
        session.flights.add(new ParcelFlight(player, drop, box, world.getTick() + rate * 6L, from));
        return drop;
    }

    boolean done(World world) {
        if (!drop.isValid() || world.getTick() >= until || drop.getStore() != world.getEntityStore().getStore()) return true;
        var store = drop.getStore();
        var item = store.getComponent(drop, ItemComponent.getComponentType());
        var pose = store.getComponent(drop, TransformComponent.getComponentType());
        if (pose == null || item == null || !box.equals(item.getItemStack())) return true;
        var point = pose.getPosition();
        if (!point.isFinite()) return true;
        still = point.distanceSquared(last) < 1e-5 ? still + 1 : 0;
        last.set(point);
        if (still < 3) return false;

        var ref = WorkshopKit.live(world, player);
        if (ref == null || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return true;
        var pos = new Vector3i((int) Math.floor(point.x), (int) Math.floor(point.y + .05), (int) Math.floor(point.z));
        var below = Blocks.type(world, pos.x, pos.y - 1, pos.z);
        long key = BlockPos.pack(pos.x, pos.y, pos.z);
        if (below == null || below.getMaterial() != BlockMaterial.Solid || !BlockMotion.clear(world, key)) return true;
        var unit = new ItemStack(PlacedParcel.block(box));
        var event = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(pos), RotationTuple.NONE);
        LiveMirror.generated(ref, event);
        if (event.isCancelled() || !pos.equals(event.getTargetBlock()) || !unit.equals(event.getItemInHand())
            || !RotationTuple.NONE.equals(event.getRotation()) || !BlockMotion.clear(world, key)
            || ref != WorkshopKit.live(world, player) || !drop.isValid()
            || store.getComponent(drop, ItemComponent.getComponentType()) != item || !box.equals(item.getItemStack())
            || point.distanceSquared(last) > .01) return true;
        var slot = new SimpleItemContainer((short) 1);
        if (DroppedItems.collect(world, drop, ContainerPort.of(slot)) == 1 && !PlacedParcel.put(world, pos, box))
            DroppedItems.drop(world, last.x, last.y, last.z, box);
        return true;
    }
}
