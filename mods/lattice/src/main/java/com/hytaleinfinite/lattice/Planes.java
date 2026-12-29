package com.hytaleinfinite.lattice;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.fluid.FluidCooling;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Planes preflight the target on its world thread. Live components use native harvest. */
final class Planes {
    private Planes() {}

    static boolean plain(BlockType block) { return ordinary(block,false); }

    // The four budding grades have no inventory, timers or per-block data.
    // Permit just their random growth procedure on a plane, never on tools
    // or a generic machine that promises to move passive surfaces only.
    private static boolean ordinary(BlockType block,boolean budding) {
        if (block == null || block.isUnknown() || block.isState() || block.getMaterial() != BlockMaterial.Solid
                || block.getBlockEntity() != null || block.getBench() != null || block.getFarming() != null
                || block.getSeats() != null || block.getBeds() != null || block.getExplosionConfig() != null
                || block.getFallingBlockSettings() != null || block.isTrigger() || block.getDamageToEntities() > 0
                || block.getTickProcedure() != null || !budding && !BlockMotion.passiveSurface(block)
                || block.getInteractions() != null && !block.getInteractions().isEmpty() || BlockBreaking.hardness(block) < 0)
            return false;
        var box = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return box != null && !box.protrudesUnitBox();
    }

    static String option(Device d) {
        return (d.formation() ? List.of("Place on insert","Drop on insert","Pull from stock")
            : List.of("Gather all","Drops only","Liquids only")).get(d.access);
    }

    static boolean accepts(Device d,ItemStack sample,String liquid) {
        if (ItemStack.isEmpty(d.filter)) return true;
        if (liquid==null) return d.matches(sample);
        boolean hit=liquid.equals(ExternalStorage.fluidKey(d.filter))
            || d.activeExtras().stream().anyMatch(key->liquid.equals(ExternalStorage.fluidKey(key)));
        return hit!=d.has("Inverter");
    }

    private static boolean allowed(Device d,long pos,BlockType block,ItemStack sample,String output,boolean preview) {
        return BlockPos.offset(d.pos,d.face)==pos && permitted(d,pos,block,sample,output,preview);
    }

    private static boolean permitted(Device d,long pos,BlockType block,ItemStack sample,String output,boolean preview) {
        var world=d.grid.world;
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var rules=world.getGameplayConfig().getWorldConfig();
        if (d.formation() ? !rules.isBlockPlacementAllowed() : !rules.isBlockGatheringAllowed()) return false;
        var contact=new MachinePermissions.Contact(world,d.builder,x,y,z,d.face,d.formation() ?
            MachinePermissions.Kind.PLACE : MachinePermissions.Kind.BREAK,"Lattice_"+d.kind,block,
            ItemStack.isEmpty(sample) ? ItemStack.EMPTY : sample,output);
        if (MachinePermissions.check(contact)==MachinePermissions.Decision.DENY) {
            if (!preview) d.status="Access denied";
            return false;
        }
        return d.online() && Blocks.type(world,x,y,z)==block;
    }

    /** Insert-only network destination. Preview never spawns entities or alters the target. */
    static int offer(Device d,ItemStack item,String liquid,int amount,boolean preview) {
        return offer(d,item,liquid,amount,preview,0);
    }

    /** An Interface can push a whole processing bill here in one step. Each
     * drop takes one entity slot in its target. */
    static final class DropBatch {
        private final java.util.Map<Long,Integer> projected=new java.util.HashMap<>();

        int reserve(ExternalStorage view,ItemStack item,int wanted) {
            var plane=view.bus();
            int used=projected.getOrDefault(view.base(),0);
            int accepted=offer(plane,item.withQuantity(wanted),null,wanted,true,used);
            if (accepted>0) projected.put(view.base(),used+1);
            return accepted;
        }
    }

    /** Face the plate like the nearby builder. The placement rule may orient a shaft
     * or appliance, but a redirect to a different target needs a different plane. */
    private static RotationTuple orientation(Device d,ItemStack item,BlockType type,long pos,boolean preview) {
        if (type==null || type.isUnknown() || type.isState() || Blocks.reservedPart(type)
                || type==BlockType.EMPTY || BlockBreaking.hardness(type)<0) return null;
        var face=d.face;
        var front=face.dy==0 ? face.opposite() : Direction.SOUTH;
        var rotation=switch(type.getVariantRotation()) {
            case None -> RotationTuple.NONE;
            case Pipe,DoublePipe -> RotationTuple.get(Blocks.rotationFacing(face));
            default -> {
                var upright=RotationTuple.NONE;
                for (var turn:RotationTuple.VALUES)
                    if (Direction.UP.toWorld(turn)==Direction.UP && Direction.SOUTH.toWorld(turn)==front) {
                        upright=turn; break;
                    }
                yield upright;
            }
        };
        var world=d.grid.world;
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var at=new Vector3i(x,y,z);
        var fit=KineticPlacement.decide(world,type,at,rotation,new Vector3d(x+.5-face.dx,y+.5-face.dy,z+.5-face.dz),
                new Vector3d(face.dx,face.dy,face.dz),false);
        if (fit.refusal()!=null || fit.target()!=null && !fit.target().equals(at)) return null;
        if (fit.rotation()!=null) rotation=fit.rotation();
        if (!PlacementSupport.valid(world,pos,type,rotation)) return null;
        var boxes=BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes==null) return null;
        if (boxes.protrudesUnitBox()) {
            boolean[] valid={true};
            FillerBlockUtil.forEachFillerBlock(boxes.get(rotation.index()),(dx,dy,dz)->{
                if (!valid[0] || dx==0 && dy==0 && dz==0) return;
                long part=BlockPos.pack(x+dx,y+dy,z+dz);
                valid[0]=y+dy>0 && BlockMotion.clear(world,part) && !BlockMotion.partOfLoad(world,part)
                    && !KineticPlacement.isInWheel(world,new Vector3i(x+dx,y+dy,z+dz))
                    && permitted(d,part,BlockType.EMPTY,item,type.getId(),preview);
            });
            if (!valid[0]) return null;
        }
        return rotation;
    }

    private static int offer(Device d,ItemStack item,String liquid,int amount,boolean preview,int queued) {
        var grid=d.grid;
        var world=grid.world;
        long pos=BlockPos.offset(d.pos,d.face);
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        if (amount<=0 || y<=0 || !d.online() || !accepts(d,item,liquid)) return 0;
        var target=Blocks.type(world,x,y,z);
        if (target!=BlockType.EMPTY || BlockMotion.partOfLoad(world,pos)
                || KineticPlacement.isInWheel(world,new Vector3i(x,y,z))) return 0;
        boolean drop=liquid==null && d.access==1;
        boolean crystal=false;
        RotationTuple rotation=RotationTuple.NONE;
        String output;
        int n;
        var current=liquid==null ? null : Fluids.fluid(world,x,y,z);
        if (liquid!=null) {
            if (amount<1000 || !WorldLiquids.hasSource(liquid)) return 0;
            if (current==null) {
                if (!BlockMotion.clear(world,pos)) return 0;
                output=WorldLiquids.sourceId(liquid);
                if (!Fluids.writeReady(world,x,y,z,output)) return 0;
            } else {
                output=FluidCooling.into(world,pos,liquid,current);
                if (output==null || !Fluids.writeReady(world,x,y,z,null)) return 0;
                var remove=new MachinePermissions.Contact(world,d.builder,x,y,z,d.face,MachinePermissions.Kind.BREAK,
                    "Lattice_"+d.kind,target,ItemStack.EMPTY,current.getId());
                if (MachinePermissions.check(remove)==MachinePermissions.Decision.DENY) return 0;
            }
            n=1000;
        } else {
            if (ItemStack.isEmpty(item) || !item.isValid()) return 0;
            output=item.getItemId();
            if (drop) {
                if (DroppedItems.within(world,new Vector3d(x,y,z),new Vector3d(x+1,y+1,z+1)).size()>=LatticeSettings.dropLimit()-queued) return 0;
                n=Math.min(amount,item.getItem().getMaxStack());
            } else {
                if (!item.getItem().hasBlockType() || !item.isStackableWith(new ItemStack(output))) return 0;
                output=item.getItem().getBlockId();
                if (output==null || !BlockMotion.clear(world,pos)) return 0;
                var block=BlockType.getAssetMap().getAsset(output);
                crystal=PrismGrowth.crystal(output);
                if (crystal) {
                    if (!PrismGrowth.backed(world,pos,d.face)) return 0;
                } else {
                    rotation=orientation(d,item,block,pos,preview);
                    if (rotation==null) return 0;
                }
                n=1;
            }
        }
        // The sender pays for insertion. A passive destination does not
        // charge a second fee for placing what the network already supplied.
        if (!allowed(d,pos,target,item,output,preview)
                || liquid!=null && Fluids.fluid(world,x,y,z)!=current) return 0;
        if (preview) return n;
        boolean placed;
        if (current!=null) placed=FluidCooling.place(world,pos,output,current);
        else if (liquid!=null) {
            var source=Fluid.getAssetMap().getAsset(output);
            placed=source!=null && Fluids.fluid(world,x,y,z)==null
                && Fluids.set(world,x,y,z,output,source.getMaxFluidLevel());
            if (placed && source.getTicker()!=null) {
                var section=Blocks.section(world,x,y,z);
                if (section!=null) section.setTicking(x,y,z,true);
            }
        }
        else if (drop) {
            var speed=new Vector3d(d.face.dx,d.face.dy,d.face.dz).mul(.75);
            placed=DroppedItems.spawn(world,new Vector3d(x+.5,y+.4,z+.5),speed,item.withQuantity(n))!=null;
        } else if (crystal) placed=BlockMotion.clear(world,pos) && PrismGrowth.backed(world,pos,d.face)
            && Blocks.place(world,x,y,z,output,d.face.opposite());
        else placed=BlockMotion.clear(world,pos) && rotation.equals(orientation(d,item,
                BlockType.getAssetMap().getAsset(output),pos,false)) && Blocks.place(world,x,y,z,output,rotation);
        if (!placed) return 0;
        d.status=current!=null ? "Formed "+output : liquid!=null ? "Placed 1000 mB "+liquid : drop ? "Dropped "+n : "Placed one block";
        return n;
    }

    private static void pull(Device d) {
        if (d.access!=2 || ItemStack.isEmpty(d.filter)) return;
        var grid=d.grid;
        var sample=d.nextSample();
        long at=BlockPos.offset(d.pos,d.face);
        var target=Blocks.type(grid.world,BlockPos.x(at),BlockPos.y(at),BlockPos.z(at));
        if (target==null || !allowed(d,at,target,sample,sample.getItemId(),false)) return;
        var liquid=ExternalStorage.fluidKey(sample);
        if (liquid!=null && !d.has("Inverter")) {
            if (grid.storage.transfer(liquid,1000,false,true)<1000 || offer(d,null,liquid,1000,true)<1000) return;
            new TransferPower(d).move(1000,true,allowed->{
                if (allowed<1000) return 0;
                int taken=grid.storage.transfer(liquid,1000,false,false);
                int placed=taken>0 ? offer(d,null,liquid,taken,false) : 0;
                refund(d,liquid,taken-placed);
                return placed;
            });
            return;
        }
        new TransferPower(d).move(1,false,n->{
            var paid=grid.storage.matching(d.has("Fuzzy") && !d.has("Inverter")).extract(n,s->(d.has("Inverter") ? d.matches(s) : d.sameKey(sample,s))
                && offer(d,s,null,1,true)==1,false);
            if (ItemStack.isEmpty(paid)) return 0;
            if (offer(d,paid,null,1,false)==1) return 1;
            if (grid.storage.insert(paid,false)!=1)
                DroppedItems.scatter(grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),List.of(paid));
            return 0;
        });
    }

    private static void refund(Device d,String liquid,int amount) {
        if (amount<=0) return;
        int stored=d.grid.storage.transfer(liquid,amount,true,false);
        if (stored<amount) DroppedItems.scatter(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
            List.of(FluidParcel.seal(liquid,amount-stored)));
    }

    /** A native flow can settle beside water after the first block breaks.
     * Resolve the same contact as a water pour only on the plane's working face.
     * The adjacent water and the spring supplying the lava are never drained. */
    private static void coolStream(Device d,int x,int y,int z) {
        var world=d.grid.world;
        var at=BlockPos.pack(x,y,z);
        var lava=Fluids.fluid(world,x,y,z);
        String rock=FluidCooling.into(world,at,"Water",lava);
        if (!"Rock_Stone_Cobble".equals(rock) || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
            || !d.matches(new ItemStack(rock)) || !Fluids.writeReady(world,x,y,z,null)) return;
        for (var face:Direction.ALL) {
            if (face.dy<0) continue;
            int a=x+face.dx,b=y+face.dy,c=z+face.dz;
            var water=Fluids.fluid(world,a,b,c);
            if (water==null || !"Water".equals(WorldLiquids.liquid(water))
                    || Blocks.type(world,a,b,c)!=BlockType.EMPTY) continue;
            var placement=new MachinePermissions.Contact(world,d.builder,x,y,z,d.face,MachinePermissions.Kind.PLACE,
                "Lattice_"+d.kind,BlockType.EMPTY,ItemStack.EMPTY,rock);
            if (MachinePermissions.check(placement)==MachinePermissions.Decision.DENY) {
                d.status="Access denied";
                return;
            }
            if (d.online() && Fluids.fluid(world,a,b,c)==water && Blocks.type(world,a,b,c)==BlockType.EMPTY
                    && FluidCooling.place(world,at,rock,lava)) d.status="Cooling flowing lava";
            return;
        }
    }

    private static Pickup drain(Device d,int x,int y,int z) {
        var grid=d.grid;
        var world=grid.world;
        var source=Fluids.fluid(world,x,y,z);
        if (!Fluids.isSource(source)) {
            if (source!=null && d.access==0 && "Lava".equals(source.getId())) coolStream(d,x,y,z);
            return Pickup.WAITING;
        }
        String id=WorldLiquids.liquid(source);
        if (id.isEmpty() || !accepts(d,null,id) || !Fluids.writeReady(world,x,y,z,null) || !d.online()) return Pickup.WAITING;
        if (grid.storage.transfer(id,1000,true,true)!=1000) {
            if (d.mode!=3) d.obstruction=new Obstruction(BlockType.EMPTY,List.of(),source);
            return Pickup.BLOCKED;
        }
        boolean spring=Fluids.renewableWater(world,x,y,z);
        int moved=new TransferPower(d).move(1000,true,available->{
            if (available<1000) return 0;
            int level=Fluids.level(world,x,y,z);
            if (Fluids.fluid(world,x,y,z)!=source || !spring && !Fluids.set(world,x,y,z,null,0)) return 0;
            int stored=grid.storage.transfer(id,1000,true,false);
            if (stored==0 && (spring || Fluids.fluid(world,x,y,z)==null && Fluids.set(world,x,y,z,source.getId(),level))) return 0;
            if (stored<1000) DroppedItems.scatter(world,x,y,z,List.of(FluidParcel.seal(id,1000-stored)));
            d.status="Collected "+stored+" mB "+id;
            return stored;
        });
        return moved==0 ? Pickup.WAITING : spring ? Pickup.SPRING : Pickup.GATHERED;
    }

    // Gather mode reacts at the plate. The separate drops-only mode takes
    // the whole adjoining cell, including products ejected from above.
    private static Pickup collect(Device d,long pos,BlockType target) {
        var world=d.grid.world;
        var store=world.getEntityStore().getStore();
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var min=new Vector3d(x,y-.05,z);
        var max=new Vector3d(x+1,y+1,z+1);
        boolean contact=d.access==0;
        if (contact) {
            var f=d.face;
            double dx=f.dx*.5,dy=f.dy*.5,dz=f.dz*.5;
            var centre=new Vector3d(x+.5-dx,y+.5-dy,z+.5-dz);
            var r=new Vector3d(.5-Math.abs(dx)*.875,.5-Math.abs(dy)*.875,.5-Math.abs(dz)*.875);
            min.set(centre).sub(r);
            max.set(centre).add(r);
        }
        int total=0;
        var sink=new TerminalTransfer(d,null);
        var lower=contact ? new Vector3d(min).sub(.5,.5,.5) : min;
        var upper=contact ? new Vector3d(max).add(.5,.5,.5) : max;
        for (var ref:DroppedItems.within(world,lower,upper)) {
            if (!ref.isValid() || !d.online()) continue;
            var drop=store.getComponent(ref,ItemComponent.getComponentType());
            if (drop==null || ItemStack.isEmpty(drop.getItemStack()) || !d.matches(drop.getItemStack())) continue;
            if (contact) {
                var pose=store.getComponent(ref,TransformComponent.getComponentType());
                var bounds=store.getComponent(ref,BoundingBox.getComponentType());
                if (pose==null) continue;
                var p=pose.getPosition();
                var lo=bounds==null ? new Vector3d(-.125,0,-.125) : bounds.getBoundingBox().min;
                var hi=bounds==null ? new Vector3d(.125,.25,.125) : bounds.getBoundingBox().max;
                if (p.x+lo.x>max.x || p.y+lo.y>max.y || p.z+lo.z>max.z
                        || p.x+hi.x<min.x || p.y+hi.y<min.y || p.z+hi.z<min.z) continue;
            }
            if (allowed(d,pos,target,drop.getItemStack(),"",false)) {
                total+=DroppedItems.collect(world,ref,sink);
            }
        }
        // Native pickup protection may expire without a storage change.
        if (total==0) return Pickup.WAITING;
        d.status="Collected "+total;
        return Pickup.GATHERED;
    }

    private static boolean fitsOne(Grid grid,List<ItemStack> drops) {
        for (var stack:drops) if (Cell.routable(stack) && stack.isValid()
                && grid.storage.insert(stack,true)==stack.getQuantity()) return true;
        return false;
    }

    private enum Pickup { GATHERED, SPRING, BLOCKED, WAITING }

    // A chest on a Storage Bus, a Growth Accelerator and support for a
    // Formation Plane can change without writing a local drive. Check the
    // blocked output against external ports without re-rolling the ore.
    record Obstruction(BlockType block,List<ItemStack> drops,Fluid fluid) {
        boolean cleared(Device d) {
            long pos=BlockPos.offset(d.pos,d.face);
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var grid=d.grid;
            if (Blocks.type(grid.world,x,y,z)!=block || Fluids.fluid(grid.world,x,y,z)!=fluid) return true;
            for (var bus:grid.buses) if (bus.storageBus() || bus.formation())
                return fluid==null ? fitsOne(grid,drops)
                    : grid.storage.transfer(WorldLiquids.liquid(fluid),1000,true,true)==1000;
            return false;
        }
    }

    private static boolean ceiling(Device d) {
        if (d.access!=0 || d.face!=Direction.UP) return false;
        var bounds=d.grid.world.getChunkStore().getBounds();
        int height=bounds==null ? ChunkUtil.HEIGHT : bounds.getYSize()*ChunkUtil.SIZE;
        return BlockPos.y(d.pos)==height-1;
    }

    private static boolean dust(Device d,int ticks) {
        if (!LatticeSettings.skyDust()) {
            d.status="Sky Dust disabled";
            d.skyTicks=0;
            return false;
        }
        // Only powered time counts. A full drive misses this batch without
        // accumulating a backlog to unload when space becomes available.
        int interval=LatticeSettings.skyTicks();
        long elapsed=(long)d.skyTicks+ticks;
        d.skyTicks=(int)(elapsed%interval);
        if (elapsed<interval) return false;
        var dust=new ItemStack("Lattice_Sky_Dust",(int)(elapsed/interval));
        if (!d.matches(dust) || new TerminalTransfer(d,null).insert(dust,false)==0) return false;
        d.status="Collected sky dust";
        return true;
    }

    // Edge-triggered planes run once in Grid.step. Continuous planes use
    // the twenty Hz work clock, including plates fitted inside cables.
    static void run(Device d) {
        if (d.formation()) pull(d);
        else if (ceiling(d)) dust(d,Math.min(4,LatticeSettings.skyTicks()));
        else gather(d);
    }

    static void tick(Device d,int ticks) {
        if (d.mode==3 || !d.online() || !Machines.enabled(d)) {
            d.transferDelay=d.transferPeriod=0;
            d.planeRevision=-1;
            d.obstruction=null;
            return;
        }
        if (ceiling(d)) {
            d.transferPeriod=0;
            if (dust(d,ticks) && d.grid!=null) d.grid.publishReceipts();
            return;
        }
        var rates=LatticeSettings.planePolling();
        if (d.planeRevision!=-1 && d.planeRevision!=d.grid.stockRevision) d.transferDelay=1;
        if (d.transferPeriod==0) d.transferDelay=d.transferPeriod=rates.period(true);
        d.transferDelay-=ticks;
        while (d.transferDelay<=0) {
            var grid=d.grid;
            d.obstruction=null;
            var result=gather(d);
            if (result==Pickup.GATHERED || result==Pickup.SPRING) grid.publishReceipts();
            if (grid!=d.grid || !d.online() || d.mode==3) break;
            d.planeRevision=result==Pickup.BLOCKED ? grid.stockRevision : -1;
            d.transferPeriod=switch (result) {
                case GATHERED -> rates.period(true);
                // A renewable source never empties. Give the emitter and
                // toggle one network step to switch off a one-bucket order.
                case SPRING -> Math.max(4,rates.period(true));
                case BLOCKED -> rates.period(false);
                // Dropped items and fluid flows can arrive without a block
                // edit. Keep checking for contact at the normal grid rate.
                case WAITING -> Math.clamp(4,rates.period(true),rates.period(false));
            };
            d.transferDelay+=d.transferPeriod;
        }
    }

    // A component, plant or multi-space object must be broken by the native harvest
    // operation. The preflight roll is never added to storage on this path.
    private static Pickup harvest(Device d,long contact,BlockType touched,Pickup prior) {
        var grid=d.grid;
        var world=grid.world;
        long root=Blocks.origin(world,BlockPos.x(contact),BlockPos.y(contact),BlockPos.z(contact));
        int x=BlockPos.x(root),y=BlockPos.y(root),z=BlockPos.z(root);
        var target=Blocks.type(world,x,y,z);
        if (target==null || target==BlockType.EMPTY || BlockBreaking.hardness(world,x,y,z)<0
                || Blocks.reservedPart(target) || target.getExplosionConfig()!=null) return prior;
        // A working device must follow the same native break as a hand tool.
        // Device.breakDrops releases a CPU's reservations exactly once and an
        // Assembler drops either its paid inputs or its finished outputs.
        var rules=world.getGameplayConfig().getWorldConfig();
        for (long part:Blocks.spaces(world,x,y,z)) {
            int a=BlockPos.x(part),b=BlockPos.y(part),c=BlockPos.z(part);
            var type=Blocks.type(world,a,b,c);
            if (part==d.pos || type==null || b<=0 || !rules.isBlockBreakingAllowed(type)
                    || BlockMotion.partOfLoad(world,part) || BlockMotion.occupied(world,part)
                    || KineticPlacement.isInWheel(world,new Vector3i(a,b,c))
                    || part!=contact && !permitted(d,part,type,d.filter,"",false)) return prior;
        }
        var gather=target.getGathering();
        if (gather==null) return prior;
        var drops=PlaneRunes.NONE.mine(target,false,gather.isSoft() && gather.getSoft()!=null);
        var item=Blocks.withoutState(target).getItem();
        var sample=item==null ? null : new ItemStack(item.getId());
        if (!ItemStack.isEmpty(d.filter) && (sample==null || !d.matches(sample)) && drops.stream().noneMatch(d::matches))
            return prior;
        if (!drops.isEmpty() && !fitsOne(grid,drops)) return Pickup.BLOCKED;
        long quantity=drops.stream().mapToLong(ItemStack::getQuantity).sum();
        double cut=PlaneRunes.on(d).draw(target,quantity);
        var bill=LatticeSettings.usage().bill((long)cut,d.transferCredit,cut-(long)cut);
        var payment=new Power.Ticket();
        if (!d.online() || !grid.pay(bill.amount(),payment)) return prior;
        boolean broken=false;
        try {
            if (Blocks.type(world,x,y,z)!=target || Blocks.type(world,BlockPos.x(contact),BlockPos.y(contact),BlockPos.z(contact))!=touched)
                return prior;
            broken=PlaneHarvest.breakBlock(d,x,y,z,bill.credit());
            if (!broken) return prior;
            d.status="Gathering drops";
            return Pickup.GATHERED;
        } finally { payment.settle(broken); }
    }

    private static Pickup gather(Device d) {
        var grid=d.grid;
        var world=grid.world;
        long pos=BlockPos.offset(d.pos,d.face);
        int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
        var result=Pickup.WAITING;
        BlockType target=Blocks.type(world,x,y,z);
        if (target==null || y<=0 || BlockMotion.partOfLoad(world,pos)
                || !allowed(d,pos,target,d.filter,"",false)) return result;
        if (d.access!=2) {
            result=collect(d,pos,target);
            if (d.access==1 || !d.online()) return result;
        }
        if (Fluids.fluid(world,x,y,z)!=null) {
            if (target==BlockType.EMPTY && !BlockMotion.occupied(world,pos)) {
                var liquid=drain(d,x,y,z);
                if (liquid!=Pickup.WAITING) return liquid;
            }
            return result;
        }
        if (d.access==2 || target==BlockType.EMPTY || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(target)) return result;
        boolean prism="Lattice_Prism_Cluster".equals(target.getId());
        boolean soft=PlaneRunes.soft(target) && Blocks.spaces(world,x,y,z).length==1 && BlockMotion.intact(world,pos);
        if (BlockMotion.occupied(world,pos)) return result;
        if (!prism && !soft) {
            boolean budding=PrismGrowth.budding(target);
            if (!ordinary(target,budding)) return harvest(d,pos,target,result);
            if (budding || PrismGrowth.crystal(target.getId())) {
                if (Blocks.spaces(world,x,y,z).length!=1 || !BlockMotion.intact(world,pos)) return result;
            } else if (!BlockMotion.cuttable(world,pos)) return harvest(d,pos,target,result);
            // Some solid blocks (including dead coral) have only a soft drop
            // rule. Use it after the ordinary single-block safety checks.
            var gathering=target.getGathering();
            soft=gathering.isSoft() && gathering.getSoft()!=null && gathering.getBreaking()==null;
        }
        var cutting=PlaneRunes.on(d);
        var drops=cutting.mine(target,prism,soft);
        if (drops.isEmpty() && !soft) return result;
        if (!ItemStack.isEmpty(d.filter) && !d.matches(new ItemStack(target.getId()))
                && drops.stream().noneMatch(d::matches)) return result;
        // One complete stack is sufficient. Spill any remainder at the source.
        for (var item:drops) if (ItemStack.isEmpty(item) || !item.isValid()) return result;
        if (!drops.isEmpty() && !fitsOne(grid,drops)) {
            if (d.mode!=3) d.obstruction=new Obstruction(target,List.copyOf(drops),null);
            return Pickup.BLOCKED;
        }
        long count=drops.stream().mapToLong(ItemStack::getQuantity).sum();
        double cut=cutting.draw(target,count);
        var rate=LatticeSettings.usage();
        int credit=d.transferCredit;
        var total=rate.bill((long)cut+count,credit,cut-(long)cut);
        var payment=new Power.Ticket();
        if (!d.online() || !grid.pay(total.amount(),payment)) return result;
        boolean removed=false;
        long stored=0;
        try {
            if (Blocks.type(world,x,y,z)!=target || !SpatialTransfer.setBlock(world,x,y,z,0)) return result;
            removed=true;
            // This cut suppresses normal block drops. Give the surrounding
            // streams an opportunity to flow into the new space.
            for (var side:Direction.ALL) {
                int a=x+side.dx,b=y+side.dy,c=z+side.dz;
                var fluid=Fluids.fluid(world,a,b,c);
                if (fluid==null || fluid.getTicker()==null) continue;
                var section=Blocks.section(world,a,b,c);
                if (section!=null) section.setTicking(a,b,c,true);
            }
            // Use the exact roll that passed preflight. If a neighbor disappeared
            // during the edit, put any remainder where the player can recover it.
            for (var item:drops) {
                int moved=Cell.routable(item) ? grid.storage.insert(item,false) : 0;
                stored+=moved;
                if (moved<item.getQuantity())
                    DroppedItems.scatter(world,x,y,z,List.of(item.withQuantity(item.getQuantity()-moved)));
            }
            BlockBreaking.hitSound(world,target,x+.5,y+.5,z+.5);
            d.status=prism ? "Harvesting prism cluster" : "Gathering drops";
        } finally {
            // Hold the whole roll before removing the block. A refused write
            // pays nothing, and a dropped remainder pays no storage fee.
            if (!removed) payment.settle(false);
            else {
                var actual=stored==count ? total : rate.bill((long)cut+stored,credit,cut-(long)cut);
                payment.spend(actual.amount());
                if (d.transferCredit!=actual.credit()) {
                    d.transferCredit=actual.credit();
                    d.persist();
                }
            }
        }
        return Pickup.GATHERED;
    }
}
