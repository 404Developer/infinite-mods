package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.companionblockspawner.CompanionBlockSpawnerBlock;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.meta.state.RespawnBlock;
import com.hytaleinfinite.api.world.TreePlants;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.MovementRules;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.io.IOException;
import java.util.Objects;
import org.bson.BsonDocument;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

/** A detached copy of the components explicitly supported by the spatial port.
 * No live references or session state travel with the cell. */
record SpatialCargo(SimpleItemContainer chest,Device machine,Power power,SkyTank tank,BlockSides sides,Integer program,SpatialFitting fitting,FarmingBlock crop,Long origin) {
    // Occupied beds, assigned respawn points and companion markers are
    // world references. Only a pristine bed may be recreated from its type.
    static boolean bed(BlockType block) {
        return block.getBeds()!=null && Blocks.template(block,RespawnBlock.getComponentType())!=null;
    }
    static boolean blankBed(World world,int x,int y,int z) {
        var ref=BlockModule.getBlockEntity(world,x,y,z);
        if (ref==null || !ref.isValid()) return false;
        var respawn=BlockEntities.get(RespawnBlock.getComponentType(),world,x,y,z);
        var partner=BlockEntities.get(CompanionBlockSpawnerBlock.getComponentType(),world,x,y,z);
        return respawn!=null && respawn.getOwnerUUID()==null && (partner==null
            || !partner.hasMarker() && partner.getClaimedByBlock()==null)
            && ref.getStore().getArchetype(ref).count()==(partner==null ? 2 : 3);
    }
    static boolean simpleBench(BlockType block) {
        return block.getBench()!=null && block.getBlockEntity()!=null
            && block.getBlockEntity().getArchetype().count()==1
            && Blocks.template(block,BenchBlock.getComponentType())!=null;
    }

    static boolean blankBench(World world,int x,int y,int z,BlockType block) {
        var ref=BlockModule.getBlockEntity(world,x,y,z);
        var bench=BlockEntities.get(BenchBlock.getComponentType(),world,x,y,z);
        if (ref==null || !ref.isValid() || bench==null || !bench.getWindows().isEmpty()
                || ref.getStore().getArchetype(ref).count()!=2) return false;
        var template=Blocks.template(block,BenchBlock.getComponentType());
        return BenchBlock.CODEC.encode(bench,new ExtraInfo()).equals(BenchBlock.CODEC.encode(template,new ExtraInfo()));
    }

    static boolean plant(BlockType block) {
        return block.getFarming()!=null && Blocks.template(block,FarmingBlock.getComponentType())!=null;
    }

    private static BlockMotion.ActiveStorage active(BlockType block) {
        var base=Blocks.withoutState(block);
        return base==null ? null : BlockMotion.activeStorage(base.getId());
    }

    static boolean supported(BlockType block) {
        if (block==null || block==BlockType.EMPTY || block.isUnknown()) return false;
        if (plant(block)) return true;
        if (BlockMotion.storageTemplate(block)!=null || active(block)!=null || SpatialFitting.supported(block)) return true;
        if (Blocks.template(block,SkyTank.type)!=null) return true;
        var d=Blocks.template(block,Device.type);
        return d!=null && !d.charge();
    }

    private boolean matches(BlockType block) {
        // Older rooms did not persist an origin for shared work or receipts.
        if (origin!=null ? !routed(machine) : hasLocalRoute(machine)) return false;
        if (plant(block)!=(crop!=null)) return false;
        if (crop!=null) return chest==null && machine==null && power==null && tank==null && sides==null
            && program==null && fitting==null && Float.isFinite(crop.getGrowthProgress()) && Float.isFinite(crop.getSpreadRate());
        if (SpatialFitting.supported(block)!=(fitting!=null) || fitting!=null && !fitting.matches(block)) return false;
        var device=Blocks.template(block,Device.type);
        var battery=Blocks.template(block,Power.type);
        var controller=active(block);
        var storage=controller!=null || BlockMotion.storageTemplate(block)!=null;
        if ((controller==null)!=(program==null) || controller!=null && !controller.validSetting(program)) return false;
        if ((device!=null)!=(machine!=null) || (battery!=null)!=(power!=null)
                || storage!=(chest!=null) || (Blocks.template(block,SkyTank.type)!=null)!=(tank!=null)
                || (fitting==null && Blocks.template(block,BlockSides.getComponentType())!=null)!=(sides!=null)) return false;
        // A room key or carried cell in inventory is opaque item metadata.
        // It is never opened by the outer exchange. The normal payload and
        // byte-for-byte round-trip checks still cover the entire stack.
        if (chest!=null && BlockMotion.storageCapacity(block)!=chest.getCapacity()) return false;
        if (machine!=null && !device.kind.equals(machine.kind)) return false;
        return power==null || power.getCapacity()==battery.getCapacity();
    }

    // Ordinary storage uses the shared transfer checks. A large native
    // chest has one inventory at its origin and is validated as a group.
    static ItemContainer closedChest(World world,long pos) {
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var type=Blocks.type(world,x,y,z);
        var template=BlockMotion.storageTemplate(type);
        if (template!=null && SpatialShapes.wide(type)) {
            if (Blocks.origin(world,x,y,z)!=pos || type.isState() && !"CloseWindow".equals(type.getCurrentInteractionState())) return null;
            var chest=BlockEntities.get(ItemContainerBlock.getComponentType(),world,x,y,z);
            if (chest==null || !chest.getWindows().isEmpty() || chest.getDroplist()!=null && !chest.getDroplist().isBlank()
                    || chest.getCapacity()!=template.getCapacity() || chest.isStayOpenWhenEmpty()!=template.isStayOpenWhenEmpty())
                return null;
            return chest.getItemContainer();
        }
        var watch=StorageTransfer.watch(world,pos);
        return watch==null ? null : watch.live();
    }

    // An active external handle makes only this block immobile.
    static final class Pinned extends IOException {
        private static final long serialVersionUID=1L;
    }

    static SpatialCargo capture(World world,long pos,BlockType block,Device port) throws IOException {
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        if (plant(block)) {
            if (!TreePlants.farmOnly(world,pos)) throw new Pinned();
            var plant=BlockEntities.get(FarmingBlock.getComponentType(),world,x,y,z);
            return new SpatialCargo(null,null,null,null,null,null,null,(FarmingBlock)plant.clone(),null);
        }
        if (SpatialNative.supported(block)) {
            var fitting=SpatialFitting.capture(world,pos,block);
            if (!fitting.matches(block)) throw new Pinned();
            return new SpatialCargo(null,null,null,null,null,null,fitting,null,null);
        }
        if (MovementRules.current().fixed(block) || !BlockMotion.intact(world,pos)) throw new IOException("Damaged or attached device");
        SimpleItemContainer chest=null;
        var controller=active(block);
        Integer program=null;
        if (controller!=null) {
            if (controller.details(world,pos)!=null) throw new IOException("Unsupported storage settings");
            program=BlockMotion.storageSetting(world,pos);
        }
        if (controller!=null || BlockMotion.storageTemplate(block)!=null) {
            var slots=closedChest(world,pos);
            if (slots==null) throw new Pinned();
            chest=new SimpleItemContainer(slots.getCapacity());
            Containers.copy(slots,chest);
        }
        var d=Device.at(world,x,y,z);
        if (d!=null && (d==port || d.swapPending)) throw new Pinned();
        var p=BlockEntities.get(Power.type,world,x,y,z);
        var tank=BlockEntities.get(SkyTank.type,world,x,y,z);
        var ports=SpatialFitting.supported(block) ? null : BlockEntities.get(BlockSides.getComponentType(),world,x,y,z);
        var device=d==null ? null : d.clone();
        if (device!=null && device.schedule!=null) device.schedule.freezeForTransfer();
        var cargo=new SpatialCargo(chest,device,p==null ? null : p.clone(),
            tank==null ? null : tank.clone(),ports==null ? null : (BlockSides)ports.clone(),program,SpatialFitting.capture(world,pos,block),null,routed(d) ? pos : null);
        if (!cargo.matches(block)) throw new IOException("Busy or unsupported machine data");
        return cargo;
    }

    private BsonDocument document() {
        var doc=new BsonDocument();
        var info=new ExtraInfo();
        if (crop!=null) doc.put("Crop",FarmingBlock.CODEC.encode(crop,info));
        if (chest!=null) doc.put("Storage",SimpleItemContainer.CODEC.encode(chest,info));
        if (fitting!=null) doc.put("Fitting",fitting.state());
        if (program!=null) doc.put("Program",new org.bson.BsonInt32(program));
        if (origin!=null) doc.put("Origin",new org.bson.BsonInt64(origin));
        if (machine!=null) doc.put("Device",Device.CODEC.encode(machine,info));
        if (power!=null) doc.put("Power",Power.CODEC.encode(power,info));
        if (tank!=null) doc.put("Tank",SkyTank.CODEC.encode(tank,info));
        if (sides!=null) doc.put("Sides",BlockSides.CODEC.encode(sides,info));
        return doc;
    }

    byte[] pack() {
        var buffer=new RawBsonDocument(document(),new BsonDocumentCodec()).getByteBuffer();
        var bytes=new byte[buffer.remaining()];
        buffer.get(bytes);
        return bytes;
    }

    static SpatialCargo unpack(byte[] data,BlockType block) throws IOException {
        try {
            var doc=new RawBsonDocument(data).decode(new BsonDocumentCodec());
            var info=new ExtraInfo();
            var cargo=new SpatialCargo(
                doc.containsKey("Storage") ? SimpleItemContainer.CODEC.decode(doc.get("Storage"),info) : null,
                doc.containsKey("Device") ? Device.CODEC.decode(doc.get("Device"),info) : null,
                doc.containsKey("Power") ? Power.CODEC.decode(doc.get("Power"),info) : null,
                doc.containsKey("Tank") ? SkyTank.CODEC.decode(doc.get("Tank"),info) : null,
                doc.containsKey("Sides") ? BlockSides.CODEC.decode(doc.get("Sides"),info) : null,
                doc.containsKey("Program") ? doc.getInt32("Program").getValue() : null,
                doc.containsKey("Fitting") ? new SpatialFitting(doc.get("Fitting")) : null,
                doc.containsKey("Crop") ? FarmingBlock.CODEC.decode(doc.get("Crop"),info) : null,
                doc.containsKey("Origin") ? doc.getInt64("Origin").getValue() : null);
            if (cargo.machine!=null && cargo.machine.schedule!=null) cargo.machine.schedule.freezeAtSavedTime();
            if (cargo.matches(block) && cargo.document().equals(doc)) return cargo;
        } catch (RuntimeException invalid) {
            throw new IOException("Unreadable cargo",invalid);
        }
        throw new IOException("Machine data does not match block");
    }

    boolean lift(World w,long pos) {
        if (fitting!=null) return fitting.lift(w,pos);
        if (chest==null) {
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var device=Device.at(w,x,y,z);
            var reservoir=BlockEntities.get(SkyTank.type,w,x,y,z);
            var battery=BlockEntities.get(Power.type,w,x,y,z);
            var ports=BlockEntities.get(BlockSides.getComponentType(),w,x,y,z);
            var plant=BlockEntities.get(FarmingBlock.getComponentType(),w,x,y,z);
            // Withdraw the published bank before the final comparison. A
            // peer which won the race changes the snapshot, and a later
            // transaction cannot commit against the old mount.
            if (device!=null && device.grid!=null && !device.grid.links.isEmpty()) Interworld.close(device.grid);
            java.util.function.BooleanSupplier unchanged=()->{
                var sample=device;
                if (machine!=null && machine.schedule!=null && device!=null && device.schedule!=null) {
                    // Compare the same instant. Timing can advance during preflight,
                    // while the order ID, reservations and dispatches must not change.
                    sample=device.clone();
                    if (sample.schedule==null) return false;
                    sample.schedule.matchTransferTime(machine.schedule);
                }
                var current=new SpatialCargo(null,sample,battery,reservoir,ports,null,null,plant,origin);
                return current.document().equals(document());
            };
            if (device!=null && device.transit!=null) {
                if (!device.transit.transfer(unchanged)) return false;
                device.transit=null;
            } else if (!unchanged.getAsBoolean()) return false;
            if (device!=null) {
                // Retire its supply while the old grid is still attached to the indexed device.
                Networks.changed(w,pos);
                device.detachCargo();
            }
            if (battery!=null) battery.set(0);
            if (reservoir!=null) reservoir.detachCargo();
            return true;
        }
        var live=closedChest(w,pos);
        if (live==null || live.getCapacity()!=chest.getCapacity()
                || program!=null && BlockMotion.storageSetting(w,pos)!=program) return false;
        for (short i=0;i<chest.getCapacity();i++) if (!Objects.equals(live.getItemStack(i),chest.getItemStack(i))) return false;
        live.clear();
        return live.isEmpty();
    }

    private static boolean hasLocalRoute(Device d) {
        return d!=null && (d.assembly!=null || !d.process.isEmpty() || !d.receiptPort.isEmpty());
    }

    private static boolean routed(Device d) {
        if (d==null) return false;
        if (hasLocalRoute(d) || d.sharedWork!=null && !d.sharedWork.remote
                || d.linkedClaim!=null || !d.dispatched.isEmpty()) return true;
        if (d.parts!=null) for (var part:d.parts) if (routed(part)) return true;
        return false;
    }

    static String movePort(String address,int dx,int dy,int dz) {
        int slash=address.indexOf('/');
        if (slash<1) return address;
        try { return BlockPos.offset(Long.parseLong(address.substring(0,slash)),dx,dy,dz)+address.substring(slash); }
        catch (NumberFormatException invalid) { return address; }
    }

    /** Processing destinations use absolute positions, unlike cable faces.
     * Rebase only the placed copy. Rollback still needs the old coordinates. */
    private void relocate(Device placed,long pos) {
        if (origin==null || origin==pos) return;
        int dx=BlockPos.x(pos)-BlockPos.x(origin),dy=BlockPos.y(pos)-BlockPos.y(origin),dz=BlockPos.z(pos)-BlockPos.z(origin);
        relocate(placed,dx,dy,dz);
    }

    private static void relocate(Device placed,int dx,int dy,int dz) {
        if (placed.parts!=null) for (var part:placed.parts) if (part!=null) relocate(part,dx,dy,dz);
        if (placed.sharedWork!=null && !placed.sharedWork.remote)
            placed.sharedWork.processor=BlockPos.offset(placed.sharedWork.processor,dx,dy,dz);
        if (placed.linkedClaim!=null) placed.linkedTarget=BlockPos.offset(placed.linkedTarget,dx,dy,dz);
        if (!placed.dispatched.isEmpty())
            placed.dispatched=placed.dispatched.stream().map(record->record.shifted(dx,dy,dz)).toList();
        if (!placed.process.isEmpty()) {
            placed.destination=BlockPos.offset(placed.destination,dx,dy,dz);
            if (placed.dispatchTargets!=null) for (int i=0;i<placed.dispatchTargets.length;i++)
                placed.dispatchTargets[i]=BlockPos.offset(placed.dispatchTargets[i],dx,dy,dz);
        }
        placed.receiptPort=movePort(placed.receiptPort,dx,dy,dz);
        if (placed.transit!=null) placed.transit.shiftLocal(dx,dy,dz);
        if (placed.assembly!=null) placed.assembly.relocate(attachment->movePort(attachment,dx,dy,dz));
    }

    boolean install(World w,long pos) {
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        if (fitting!=null) return fitting.install(w,pos);
        var rot=Blocks.rotation(w,x,y,z);
        if (chest!=null) {
            var live=closedChest(w,pos);
            if (live==null || !live.isEmpty() || live.getCapacity()!=chest.getCapacity()) return false;
            // Exchanging a cell restores the program as saved. A platform's
            // arrival callback would discharge a second, unsolicited pulse.
            if (program!=null && (!BlockMotion.restoreStorageSetting(w,pos,program)
                    || BlockMotion.storageSetting(w,pos)!=program)) return false;
            Containers.copy(chest,live);
            BlockEntities.markChanged(w,x,y,z);
            for (short i=0;i<chest.getCapacity();i++) if (!Objects.equals(live.getItemStack(i),chest.getItemStack(i))) {
                live.clear();
                return false;
            }
        }
        return (crop==null || CarriedComponent.restore(w,pos,FarmingBlock.getComponentType(),crop,rot,null))
            && (machine==null || CarriedComponent.restore(w,pos,Device.type,machine,rot,(placed,turn)->relocate(placed,pos)))
            && (power==null || CarriedComponent.restore(w,pos,Power.type,power,rot,null))
            && (tank==null || CarriedComponent.restore(w,pos,SkyTank.type,tank,rot,null))
            && (sides==null || CarriedComponent.restore(w,pos,BlockSides.getComponentType(),sides,rot,null));
    }
}
