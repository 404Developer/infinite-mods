package com.hytaleinfinite.lattice;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.lattice.SpatialContents.*;

public final class SpatialTransfer {
    private static final short SLOT=0;
    private static final int FLAGS=SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;
    private SpatialTransfer() {}

    static int edge(ItemStack item) {
        if (ItemStack.isEmpty(item) || item.getQuantity()!=1) return 0;
        return switch (item.getItemId()) {
            case "Lattice_Spatial_Cell_2" -> 2;
            case "Lattice_Spatial_Cell_16" -> 16;
            case "Lattice_Spatial_Cell_128" -> 128;
            default -> 0;
        };
    }

    static void tick(Device d) {
        if (!MachineSignals.sampled(d)) return;
        boolean high=Machines.signal(d.grid.world,d.pos);
        if (d.signalWasHigh==high) return;
        d.signalWasHigh=high;
        d.changed();
        if (high) swap(d,d.builder);
    }

    /** Current, unreserved quote for a valid online field. */
    public static long energyCost(Device port) {
        var region=port!=null && port.spatial() && port.online() ? SpatialField.find(port) : null;
        return region==null || region.edge()>128 ? -1 : region.cost();
    }

    public static String field(Device d) {
        var f=d.online() ? SpatialField.find(d) : null;
        return f==null ? "Check pylon lines and channels" : f.description();
    }

    static boolean supported(BlockType block) {
        if (!storable(block)) return false;
        if (block==BlockType.EMPTY) return true;
        var base=Blocks.withoutState(block);
        String id=base==null ? block.getId() : base.getId();
        if (LatticeSettings.denySpatial(id,block.getId())) return false;
        return block.getFallingBlockSettings()==null
                && (block.getExplosionConfig()==null || id.startsWith("Plant_Crop_Mushroom_"))
            || LatticeSettings.allowSpatial(id,block.getId());
    }

    // A policy change pins previously stored entries instead of invalidating
    // the entire cell. Only supported component types can ever be decoded.
    static boolean storable(BlockType block) {
        if (block==BlockType.EMPTY) return true;
        if (SpatialCargo.supported(block)) {
            var bounds=BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            return bounds!=null && (!bounds.protrudesUnitBox() || BlockMotion.storageTemplate(block)!=null || SpatialCargo.plant(block)
                || SpatialNative.supported(block));
        }
        if (block==null || block.isUnknown()
                || (block.getBlockEntity()!=null || block.getBench()!=null) && !SpatialCargo.bed(block) && !SpatialCargo.simpleBench(block) && !SpatialNative.shell(block)
                || Blocks.reservedPart(block)
                || BlockBreaking.hardness(block)<0) return false;
        var shape=BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return shape!=null;
    }

    private static boolean may(World w,UUID actor,int x,int y,int z,BlockType old,BlockType next) {
        return may(w,actor,x,y,z,old,next,"Lattice_Spatial_IO_Port");
    }

    static boolean may(World w,UUID actor,int x,int y,int z,BlockType old,BlockType next,String source) {
        var rules=w.getGameplayConfig().getWorldConfig();
        if (old!=BlockType.EMPTY && (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(old))
                || next!=BlockType.EMPTY && !rules.isBlockPlacementAllowed()) return false;
        if (!MachinePermissions.registered()) return true;
        for (var kind:new MachinePermissions.Kind[]{MachinePermissions.Kind.BREAK,MachinePermissions.Kind.PLACE}) {
            if (kind==MachinePermissions.Kind.BREAK ? old==BlockType.EMPTY : next==BlockType.EMPTY) continue;
            if (MachinePermissions.check(new MachinePermissions.Contact(w,actor,x,y,z,Direction.UP,kind,
                    source,old,ItemStack.EMPTY,next.getId()))==MachinePermissions.Decision.DENY) return false;
        }
        return true;
    }

    private static boolean allowLiquid(World w,UUID actor,int x,int y,int z,BlockType old,long before,long after) {
        var rules=w.getGameplayConfig().getWorldConfig();
        if (liquid(before)!=0 && !rules.isBlockGatheringAllowed() || liquid(after)!=0 && !rules.isBlockPlacementAllowed())
            return false;
        if (!MachinePermissions.registered()) return true;
        for (var kind:new MachinePermissions.Kind[]{MachinePermissions.Kind.BREAK,MachinePermissions.Kind.PLACE}) {
            long change=kind==MachinePermissions.Kind.BREAK ? before : after;
            if (liquid(change)==0) continue;
            var contact=new MachinePermissions.Contact(w,actor,x,y,z,Direction.UP,kind,
                "Lattice_Spatial_IO_Port",old,ItemStack.EMPTY,fluidName(change));
            if (MachinePermissions.check(contact)==MachinePermissions.Decision.DENY) return false;
        }
        return true;
    }

    private static int fluidAt(World world,int x,int y,int z) {
        var asset=Fluids.fluid(world,x,y,z);
        return asset==null ? 0 : fluidCode(asset,Fluids.level(world,x,y,z));
    }

    public static String swap(Device port,UUID actor) {
        if (port==null || !port.spatial() || !port.online()) return "Port offline";
        String status;
        try { status=exchange(port,actor); }
        catch (IOException ex) { status=ex.getMessage()==null ? "Unreadable spatial cell" : ex.getMessage(); }
        catch (IllegalArgumentException ex) { status="Invalid spatial cell"; }
        return port.status=status;
    }

    private static String exchange(Device port,UUID actor) throws IOException {
        var grid=port.grid;
        var world=grid.world;
        var cell=port.bays().getItemStack(SLOT);
        if (!world.isInThread() || edge(cell)==0) return "Fit a spatial cell";
        if (!ItemStack.isEmpty(port.result().getItemStack(SLOT))) return "Clear output";
        var f=SpatialField.find(port);
        if (f==null) return "Invalid pylon field";
        if (f.edge()>edge(cell)) return "Cell too small";
        if (grid.draw(f.cost(),true,false,null)!=f.cost()) return "Needs "+f.cost()+" E";
        if (port.swapPending) return "Transfer in progress";
        if (SpatialPocket.bound(cell) || port.mode==1 || SpatialPassengers.present(world,f))
            return SpatialPocket.request(port,cell,f,actor);
        var sent=SpatialContents.read(cell,f);
        try (var site=new Site(world,f,port,cell,actor,false)) {
            // A stationary block also pins the corresponding cell position.
            // Preserve its previous block, fluid and any paid inventory.
            site.received.retainPinned(sent);
            var filled=site.received.encode(cell,f);
            var check=SpatialContents.read(filled,f);
            if (!Arrays.equals(check.states,site.received.states) || !check.fillers.equals(site.received.fillers)
                    || !check.drops.equals(site.received.drops))
                return "Cell validation failed";
            site.stage(sent,filled);
            site.commit();
            return "Exchanged "+f.volume()+" blocks";
        } catch (SpatialContents.NeedsRoom capacity) {
            return SpatialPocket.request(port,cell,f,actor);
        }
    }

    @SuppressWarnings("deprecation")
    static boolean filled(ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getMetadata()!=null
            && (item.getMetadata().containsKey("LatticeSpace") || SpatialPocket.bound(item));
    }

    /** The same preflight and reversible writes run for a carried cell or
     * either end of a live exchange. Each site belongs to one world thread. */
    static final class Site implements AutoCloseable {
        final World world;
        final SpatialField f;
        final SpatialContents received;
        final SpatialPassengers passengers;
        private final SpatialDrops drops;
        private final UUID actor;
        private final Device port;
        private record Payer(long pos,Device block,Power source) {}
        private final java.util.ArrayList<Payer> payers=new java.util.ArrayList<>();
        private final ItemStack cell;
        private final Power.Ticket debits=new Power.Ticket();
        private SpatialContents sent;
        private boolean done,taken,output;
        private int cursor;

        Site(World world,SpatialField f,Device port,ItemStack cell,UUID actor,boolean live) throws IOException {
            this.world=world;
            this.f=f;
            this.actor=actor;
            this.port=port;
            this.cell=cell;
            var low=new Vector3d(f.x(),f.y(),f.z());
            var high=new Vector3d(low).add(f.width(),f.height(),f.depth());
            passengers=SpatialPassengers.collect(world,low,high,actor,live);
            received=new SpatialContents(f.volume(),live);
            drops=new SpatialDrops(world,low);
            // Capture the post-payment state of every energy source, including
            // the port's own grid. No credit travels in both the cell and port.
            try {
                if (port!=null && (!port.online() || !port.grid.pay(f.cost(),debits))) throw new IOException("Field changed");
                capture(high);
            } catch (IOException | RuntimeException failure) {
                debits.settle(false);
                throw failure;
            }
        }

        private void capture(Vector3d high) throws IOException {
            var map=BlockType.getAssetMap();
            var carriesCargo=new HashMap<Integer,Boolean>();
            var wide=new java.util.HashSet<Integer>();
            var shapes=new java.util.BitSet();
            var store=world.getChunkStore().getStore();
            // Read a continuous row up to the next section boundary. Keep the
            // cell order, and check even air for moving parts and saved data.
            boolean large=f.volume()>=4096;
            if (large && BlockMotion.intersectsLoad(world,new BlockMotion.LoadArea(
                    f.x(),f.y(),f.z(),f.x()+f.width(),f.y()+f.height(),f.z()+f.depth())))
                throw new IOException("Attached block in field");
            int i=0;
            for (int y=f.y();y<f.y()+f.height();y++) for (int z=f.z();z<f.z()+f.depth();z++) {
                for (int x=f.x();x<f.x()+f.width();) {
                    var ref=Blocks.sectionRef(world,x,y,z);
                    var section=ref==null ? null : store.getComponent(ref,BlockSection.getComponentType());
                    if (section==null) throw new IOException("Field reaches unloaded terrain");
                    var entities=store.getComponent(ref,BlockComponentSection.getComponentType());
                    var fluids=store.getComponent(ref,FluidSection.getComponentType());
                    int stop=Math.min(f.x()+f.width(),(x|31)+1);
                    for (;x<stop;x++,i++) {
                        int index=ChunkUtil.indexBlock(x&31,y&31,z&31);
                        int id=section.get(index);
                        Boolean cargo=id==BlockType.EMPTY_ID ? Boolean.FALSE : carriesCargo.get(id);
                        if (cargo==null) {
                            var block=map.getAsset(id);
                            if (!supported(block)) {
                                received.fixed.set(i);
                                continue;
                            }
                            if (SpatialShapes.wide(block)) wide.add(id);
                            cargo=SpatialCargo.supported(block);
                            carriesCargo.put(id,cargo);
                        }
                        if (!large && BlockMotion.partOfLoad(world,BlockPos.pack(x,y,z))) throw new IOException("Attached block in field");
                        int filler=section.getFiller(index);
                        if ((!cargo || filler!=0) && entities!=null && entities.hasBlockComponents(index)
                                && !(SpatialCargo.bed(map.getAsset(id)) && SpatialCargo.blankBed(world,x,y,z))
                                && !SpatialNative.pristine(world,x,y,z,map.getAsset(id))
                                && !(SpatialCargo.simpleBench(map.getAsset(id)) && SpatialCargo.blankBench(world,x,y,z,map.getAsset(id)))) {
                            received.fixed.set(i);
                            continue;
                        }
                        if (cargo && filler==FillerBlockUtil.NO_FILLER && BlockMotion.storageTemplate(map.getAsset(id))!=null
                                && SpatialCargo.closedChest(world,BlockPos.pack(x,y,z))==null) {
                            var previous=map.getAsset(id);
                            if (!may(world,actor,x,y,z,previous,BlockType.EMPTY)
                                    || MachinePermissions.registered() && MachinePermissions.check(new MachinePermissions.Contact(
                                        world,actor,x,y,z,Direction.UP,MachinePermissions.Kind.USE,"Lattice_Spatial_IO_Port",
                                        previous,ItemStack.EMPTY,""))==MachinePermissions.Decision.DENY) throw new IOException("Access denied");
                            if (!SpatialNative.closeChest(world,x,y,z)) {
                                received.fixed.set(i);
                                continue;
                            }
                            id=section.get(index);
                            if (Blocks.withoutState(previous)!=Blocks.withoutState(map.getAsset(id)) || !supported(map.getAsset(id)))
                                throw new IOException("Chest changed");
                            if (SpatialShapes.wide(map.getAsset(id))) wide.add(id);
                        }
                        if (filler!=FillerBlockUtil.NO_FILLER) received.fillers.put(i,filler);
                        if (id!=BlockType.EMPTY_ID && wide.contains(id)) shapes.set(i);
                        if (cargo && filler==FillerBlockUtil.NO_FILLER) try {
                            long pos=BlockPos.pack(x,y,z);
                            var captured=SpatialCargo.capture(world,pos,map.getAsset(id),port);
                            received.add(i,captured);
                            if (port!=null && captured.machine()!=null) {
                                var block=Device.at(world,x,y,z);
                                var battery=block==null ? null : block.power;
                                if (block!=null && (debits.holds(block.local) || battery!=null && debits.holds(battery.reserve)))
                                    payers.add(new Payer(pos,block,battery));
                            }
                        } catch (SpatialCargo.Pinned active) {
                            received.fixed.set(i);
                            continue;
                        }
                        int fluid=0;
                        int liquid=fluids==null ? Fluid.EMPTY_ID : fluids.getFluidId(index);
                        if (liquid!=Fluid.EMPTY_ID) {
                            fluid=fluidCode(Fluid.getAssetMap().getAsset(liquid),fluids.getFluidLevel(index));
                            if (fluid<=0) throw new IOException("Unsupported fluid");
                        }
                        received.states[i]=state(id,section.getRotationIndex(index),fluid);
                    }
                }
            }
            SpatialShapes.check(received,f,shapes,false);
            drops.prepare(high,f,actor,received);
        }

        void validate(SpatialContents sent) throws IOException {
            var map=BlockType.getAssetMap();
            for (int i=0;i<f.volume();i++) {
                if (received.fixed.get(i) || sent.fixed.get(i)) continue;
                long v=received.states[i],next=sent.states[i];
                int id=type(v),fluid=liquid(v);
                if (v==next && id==BlockType.EMPTY_ID) continue;
                boolean cargo=received.cargo.containsKey(i) || sent.cargo.containsKey(i);
                boolean offset=received.filler(i)!=sent.filler(i);
                if (v==next && !cargo && !offset) continue;
                int x=f.x()+i%f.width(),z=f.z()+i/f.width()%f.depth(),y=f.y()+i/f.width()/f.depth();
                if (cargo && MachinePermissions.registered()
                        && MachinePermissions.check(new MachinePermissions.Contact(world,actor,x,y,z,Direction.UP,
                        MachinePermissions.Kind.USE,"Lattice_Spatial_IO_Port",map.getAsset(id),ItemStack.EMPTY,
                        map.getAsset(type(next)).getId()))==MachinePermissions.Decision.DENY) throw new IOException("Access denied");
                if ((cargo || offset || (int)v!=(int)next) && !may(world,actor,x,y,z,map.getAsset(id),map.getAsset(type(next))))
                    throw new IOException("Access denied");
                if (fluid!=liquid(next)) {
                    if (!allowLiquid(world,actor,x,y,z,map.getAsset(id),v,next)) throw new IOException("Access denied");
                    if (!Fluids.writeReady(world,x,y,z,fluidName(next))) throw new IOException("Fluid section busy");
                }
            }
            for (var drop:sent.drops) drop.check(world,f,actor);
        }

        void stage(SpatialContents sent,ItemStack filled) throws IOException {
            this.sent=sent;
            SpatialShapes.pin(received,sent);
            validate(sent);
            if (port!=null && (!port.online() || cell!=port.bays().getItemStack(SLOT)
                    || !ItemStack.isEmpty(port.result().getItemStack(SLOT))))
                throw new IOException("Field changed");
            if (!drops.lift(received.drops)) throw new IOException("Loose items changed");
            for (;cursor<f.volume();cursor++) {
                if (!write(world,f,cursor,sent,received)) throw new IOException("Transfer interrupted");
            }
            if (!drops.install(sent.drops)) throw new IOException("Could not restore loose items");
            if (port==null) return;
            // Rebuilding machine shells can invalidate the topology pointer.
            if (!port.attached() || cell!=port.bays().getItemStack(SLOT)
                    || !ItemStack.isEmpty(port.result().getItemStack(SLOT))
                    || !port.bays().removeItemStackFromSlot(SLOT).succeeded()) throw new IOException("Port changed");
            taken=true;
            if (!port.result().addItemStackToSlot(SLOT,filled,true,true).succeeded())
                throw new IOException("Output unavailable");
            output=true;
        }

        void commit() {
            debits.settle(true);
            done=true;
            if (port!=null) port.changed();
        }

        @Override public void close() {
            if (done) return;
            if (sent==null) { debits.settle(false); return; }
            if (output) port.result().setItemStackForSlot(SLOT,ItemStack.EMPTY,false);
            if (taken) port.bays().setItemStackForSlot(SLOT,cell,false);
            drops.clearInstalled();
            for (int i=cursor-1;i>=0;i--) write(world,f,i,received,sent);
            drops.restore();
            for (var payer:payers) {
                int x=BlockPos.x(payer.pos),y=BlockPos.y(payer.pos),z=BlockPos.z(payer.pos);
                var restored=Device.at(world,x,y,z);
                if (restored==null || !restored.kind.equals(payer.block.kind)) continue;
                debits.restore(payer.block.local,restored.local);
                if (payer.source!=null) {
                    var source=com.hytaleinfinite.api.world.BlockEntities.get(Power.type,world,x,y,z);
                    if (source!=null) debits.restore(payer.source.reserve,source.reserve);
                }
            }
            debits.settle(false);
        }
    }

    private static boolean write(World world,SpatialField f,int i,SpatialContents after,SpatialContents before) {
        if (before.fixed.get(i) || after.fixed.get(i)) return true;
        long value=after.states[i],expected=before.states[i];
        if (value==expected && type(value)==BlockType.EMPTY_ID) return true;
        int filler=after.filler(i),oldFiller=before.filler(i);
        boolean same=value==expected && filler==oldFiller;
        if (after.cargo.isEmpty() && before.cargo.isEmpty()) return same || terrain(world,f,i,value,expected,filler,oldFiller);
        var incoming=after.cargo.get(i);
        var outgoing=before.cargo.get(i);
        if (incoming==null && outgoing==null) return same || terrain(world,f,i,value,expected,filler,oldFiller);
        long pos=BlockPos.pack(f.x()+i%f.width(),f.y()+i/f.width()/f.depth(),f.z()+i/f.width()%f.depth());
        return StorageTransfer.during(world,p->p==pos,()->{
            if (outgoing!=null && !outgoing.lift(world,pos)) return false;
            boolean changed=false,installed=false;
            try {
                if (!same && !terrain(world,f,i,value,expected,filler,oldFiller)) return false;
                changed=true;
                if (incoming!=null && !incoming.install(world,pos)) return false;
                installed=true;
                return true;
            } finally {
                if (!installed) {
                    if (changed && !same) terrain(world,f,i,expected,value,oldFiller,filler);
                    if (outgoing!=null) outgoing.install(world,pos);
                }
                if (incoming!=null && incoming.machine()!=null) Networks.changed(world,pos);
            }
        });
    }

    private static boolean terrain(World world,SpatialField f,int i,long value,long expected,int filler,int previous) {
        int x=f.x()+i%f.width(),z=f.z()+i/f.width()%f.depth(),y=f.y()+i/f.width()/f.depth();
        var ref=Blocks.sectionRef(world,x,y,z);
        if (ref==null) return false;
        var section=Blocks.section(world,x,y,z);
        int index=ChunkUtil.indexBlock(x&31,y&31,z&31);
        if (section==null || section.getFiller(index)!=previous || state(section.get(index),section.getRotationIndex(index),fluidAt(world,x,y,z))!=expected)
            return false;
        boolean block=(int)value!=(int)expected || filler!=previous;
        if (block && !replace(world,x,y,z,value,expected,filler,previous)) return false;
        // Placing a solid may clear an old fluid. Verify the resulting layer
        // even if the two palette entries originally contained the same fluid.
        if (fluidAt(world,x,y,z)==liquid(value) || Fluids.set(world,x,y,z,fluidName(value),level(value))
                && fluidAt(world,x,y,z)==liquid(value)) return true;
        if (block) replace(world,x,y,z,expected,value,previous,filler);
        Fluids.set(world,x,y,z,fluidName(expected),level(expected));
        return false;
    }

    private static boolean replace(World world,int x,int y,int z,long value,long expected,int filler,int previous) {
        // An equal type and rotation otherwise leave old filler offsets in the chunk.
        boolean clear=(int)value==(int)expected && previous!=filler;
        if (clear && !setBlock(world,x,y,z,0)) return false;
        if (setBlock(world,x,y,z,value,filler)) return true;
        if (clear) {
            setBlock(world,x,y,z,expected,previous);
            Fluids.set(world,x,y,z,fluidName(expected),level(expected));
        }
        return false;
    }

    static boolean setBlock(World world,int x,int y,int z,long value) {
        return setBlock(world,x,y,z,value,FillerBlockUtil.NO_FILLER);
    }

    private static boolean setBlock(World world,int x,int y,int z,long value,int filler) {
        var ref=Blocks.sectionRef(world,x,y,z);
        int next=type(value);
        return ref!=null && BlockOperations.setBlock(world.getChunkStore(),ref,x,y,z,next,BlockType.getAssetMap().getAsset(next),
            rotation(value),filler,FLAGS);
    }
}
