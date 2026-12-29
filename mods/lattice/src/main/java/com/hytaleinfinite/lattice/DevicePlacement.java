package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.Direction;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

/** Pair a native placement debit with the actual spawned block. A placement
 * preview, canceled event, world load or moving assembly cannot stamp a device. */
final class DevicePlacement extends EntityEventSystem<EntityStore,PlaceBlockEvent> {
    record Attempt(long tick,UUID player,PlaceBlockEvent event,BooleanSupplier paid,
                   InventoryComponent.Utility offhand,short slot,ItemStack applicator,boolean creative) {}

    DevicePlacement() { super(PlaceBlockEvent.class); }
    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
            CommandBuffer<EntityStore> buffer,PlaceBlockEvent event) {
        var pos=event.getTargetBlock();
        if (pos==null || !event.getChunkGrid().isMainChunkGrid()) return;
        var world=store.getExternalData().getWorld();
        var held=event.getItemInHand();
        String block=ItemStack.isEmpty(held) ? null : held.getBlockKey();
        if (block==null || !block.startsWith("Lattice_")) return;
        var pending=Networks.local(world).placements;
        long key=BlockPos.pack(pos.x,pos.y,pos.z);
        pending.remove(key);
        var player=chunk.getComponent(index,PlayerRef.getComponentType());
        if (player==null || event.isCancelled()) return;
        if (CableBus.accepts(held) && !KineticPlacement.planned(event)) {
            var actor=chunk.getReferenceTo(index);
            var motion=buffer.getComponent(actor,MovementStatesComponent.getComponentType());
            var states=motion==null ? null : motion.getMovementStates();
            // Crouching keeps native placement next to the cable.
            if (states==null || !states.crouching) {
                var from=KineticPlacement.clicked(world,buffer,actor,pos);
                var direct=from==null ? null : Device.at(world,from.x,from.y,from.z);
                var existing=Device.at(world,pos.x,pos.y,pos.z);
                var normal=from==null ? null : Direction.of(new Vector3i(pos).sub(from));
                // A free placement between a machine and a cable fits the
                // cable facing the machine. Sneaking still places a full block.
                var across=normal==null || existing!=null || Blocks.type(world,pos.x,pos.y,pos.z)!=BlockType.EMPTY ? null
                    : Device.at(world,pos.x+normal.dx,pos.y+normal.dy,pos.z+normal.dz);
                boolean behind=existing!=null && existing.cable() || (direct==null || !direct.cable()) && across!=null && across.cable();
                var host=behind ? existing!=null ? existing : across : direct;
                if (normal!=null && host!=null && host.cable()) {
                    var face=behind ? normal.opposite() : normal;
                    if (face!=null) {
                        event.setCancelled(true);
                        event.setConsumeItem(false);
                        Blocks.resend(world,pos.x,pos.y,pos.z);
                        world.execute(()->Monitor.fit(player,world,held,host,face,behind));
                        return;
                    }
                }
            }
        }
        var offhand=chunk.getComponent(index,InventoryComponent.Utility.getComponentType());
        short slot=offhand==null ? -1 : offhand.getActiveSlot();
        var tool=slot<0 || slot>=offhand.getInventory().getCapacity() ? null : offhand.getInventory().getItemStack(slot);
        var user=chunk.getComponent(index,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
        boolean creative=user!=null && user.getGameMode()==com.hypixel.hytale.protocol.GameMode.Creative;
        pending.put(key,new Attempt(world.getTick(),player.getUuid(),event,BlockDrops.payment(world,event,player),offhand,slot,tool,creative));
    }

    static void spawned(World world,Vector3i pos,Device device,AddReason reason) {
        if (pos==null || device==null || reason!=AddReason.SPAWN) return;
        long key=BlockPos.pack(pos.x,pos.y,pos.z);
        var attempt=Networks.local(world).placements.remove(key);
        if (attempt==null || attempt.tick!=world.getTick() || !pos.equals(attempt.event.getTargetBlock())
                || !attempt.paid.getAsBoolean() || StorageTransfer.moving(world,key)) return;
        var type=Blocks.withoutState(Blocks.type(world,pos.x,pos.y,pos.z));
        if (type==null || !type.getId().equals(attempt.event.getItemInHand().getBlockKey())) return;
        device.builder=attempt.player;
        if (device.cable() && attempt.offhand!=null && attempt.offhand.getActiveSlot()==attempt.slot)
            PoweredTools.tintCable(device,attempt.offhand.getInventory(),attempt.slot,attempt.applicator,attempt.creative);
        // New player builds use recoverable rooms. Previously configured ports
        // and portable automation setups retain their selected mode.
        if (device.spatial()) device.mode=1;
        if (device.provider() || device.cpuPart())
            device.address=ProviderName.read(attempt.event.getItemInHand());
        device.dirtyBeforeLoad=true;
    }
}
