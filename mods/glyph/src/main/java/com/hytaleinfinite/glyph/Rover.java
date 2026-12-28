package com.hytaleinfinite.glyph;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.*;
import org.joml.Vector3d;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.glyph.Machine.*;

final class Rover {
    private Rover() {}
    static boolean needsFuel() { return !"false".equalsIgnoreCase(System.getProperty("infinite.glyph.roverFuel")); }
    static String fuelDisplay(GlyphNode node) { return needsFuel()?Integer.toString(node.fuel()):"unlimited"; }
    static int fuelLimit(GlyphNode node) {
        int limit=node.gilded()?Integer.getInteger("infinite.glyph.gildedFuelLimit",100000)
            :Integer.getInteger("infinite.glyph.roverFuelLimit",20000);
        return Math.clamp(limit,1,100000);
    }
    static int actionTicks(World world) { return Math.max(1,Math.round(world.getTps()*.4f)); }

    static boolean queued(String[] request) {
        return timed(request) || switch (request[1]) {
            case "select","detect","detectUp","detectDown","compare","compareUp","compareDown",
                 "compareTo","inspect","inspectUp","inspectDown","craft","refuel" -> true;
            default -> false;
        };
    }

    static boolean timed(String[] q) {
        return switch (q[1]) {
            case "craft","refuel" -> !"0".equals(arg(q,2));
            case "dye","forward","back","up","down","turnLeft","turnRight","dig","digUp","digDown",
                 "attack","attackUp","attackDown","place","placeUp","placeDown","suck","suckUp","suckDown",
                 "drop","dropUp","dropDown","transferTo","equipLeft","equipRight","unequipLeft","unequipRight" -> true;
            default -> false;
        };
    }

    static String[] act(World w,Machine m,String[] q) {
        GlyphNode d=m.node;
        if (!d.rover()) throw new IllegalArgumentException("Rover required");
        String action=q[1];
        var bag=d.inventory();
        int capacity=fuelLimit(d);
        short slot=(short)d.selected;
        var held=bag.getItemStack(slot);
        boolean empty=ItemStack.isEmpty(held);
        switch (action) {
            case "dye" -> { return RoverCoat.apply(w,m,d,Direction.DOWN,held); }
            case "getColour" -> { return result(d.drive.coat==0?"":String.valueOf(1<<(d.drive.coat-1))); }
            case "equipLeft","equipRight","unequipLeft","unequipRight","getEquippedLeft","getEquippedRight" -> {
                return Equipment.rover(w,m,action);
            }
            case "craft" -> { return Workbench.craft(w,d,q); }
            case "getFuelLevel" -> { return result(fuelDisplay(d)); }
            case "finishDance" -> {
                m.finishDance(Integer.parseInt(q[2]));
                return result();
            }
            case "survey" -> {
                int free=0;
                long cargo=0;
                for (short index=0;index<16;index++) {
                    ItemStack item=bag.getItemStack(index);
                    if (ItemStack.isEmpty(item)) free++;
                    else cargo+=item.getQuantity();
                }
                return result(needsFuel()?d.fuel():Integer.MAX_VALUE,free,cargo);
            }
            case "getFuelValue" -> {
                short index=(short)(integer(q,2,slot+1,1,16)-1);
                return result(Inventory.fuel(bag.getItemStack(index)));
            }
            case "getFuelLimit" -> { return result(needsFuel()?Integer.toString(capacity):"unlimited"); }
            case "getSelectedSlot" -> { return result(slot+1); }
            case "select","getItemCount","getItemSpace","getItemDetail","compareTo","transferTo" -> {
                short index=(short)(integer(q,2,slot+1,1,16)-1);
                var stack=bag.getItemStack(index);
                boolean blank=ItemStack.isEmpty(stack);
                return switch (action) {
                    case "select" -> { d.selected=index; d.changed(w); yield result(true); }
                    case "compareTo" -> result(empty?blank:!blank && stack.isStackableWith(held));
                    case "transferTo" -> {
                        int amount=integer(q,3,empty?0:held.getQuantity(),0,Integer.MAX_VALUE);
                        if (empty || amount==0 || index==slot) yield result(true);
                        int moved=Containers.move(bag,slot,bag,index,amount);
                        if (moved>0) d.changed(w);
                        yield moved>0?result(true):result(false,"No space for items");
                    }
                    case "getItemCount" -> result(blank?0:stack.getQuantity());
                    case "getItemSpace" -> result(blank?100:stack.getItem().getMaxStack()-stack.getQuantity());
                    default -> Boolean.parseBoolean(arg(q,3))?Inventory.detail(stack):Inventory.summary(stack);
                };
            }
            case "refuel" -> {
                int value=Inventory.fuel(held);
                if (value==0) return result(false,empty?"No items to combust":"Items not combustible");
                int n=Math.min(integer(q,2,held.getQuantity(),0,Integer.MAX_VALUE),held.getQuantity());
                if (n==0 || !needsFuel() || d.fuel()>=capacity) return result(true);
                n=Math.min(n,(capacity-d.fuel()+value-1)/value);
                if (held.getItemId().equals(FluidContainers.LAVA)) {
                    if (!RoverUse.burn(w,d,n)) return result(false,"No space for empty canister");
                } else if (!bag.removeItemStackFromSlot(slot,n).succeeded()) return result(false,"Item moved");
                d.drive.fuel=Math.min(capacity,d.fuel()+value*n);
                d.changed(w);
                return result(true);
            }
        }
        long p=d.pos;
        var rot=Blocks.rotation(w,x(p),y(p),z(p));
        if (action.equals("turnLeft") || action.equals("turnRight")) {
            Direction next=Devices.face(w,d,action.equals("turnLeft")?"left":"right");
            for (var candidate:RotationTuple.VALUES) {
                if (Direction.SOUTH.toWorld(candidate)==next && Direction.UP.toWorld(candidate)==Direction.UP) {
                    boolean turned=Blocks.reorient(w,x(p),y(p),z(p),candidate);
                    if (turned) {
                        // Signals reads world faces. Keep each output on the same side of the chassis.
                        int levels=0;
                        int[] bundles=d.bundled.clone();
                        for (Direction local:Direction.ALL) {
                            Direction before=local.toWorld(rot), after=local.toWorld(candidate);
                            levels|=d.output(before)<<(4*after.ordinal());
                            d.bundled[after.ordinal()]=bundles[before.ordinal()];
                        }
                        d.outputs=levels;
                        d.animate(w,action.equals("turnLeft")?6:7);
                    }
                    return result(turned);
                }
            }
            return result(false,"Cannot turn");
        }
        String verb=action.replaceFirst("(Up|Down)$","");
        // A zero-count drop or pickup waits its turn without inspecting a neighbor.
        int amount=verb.equals("drop") || verb.equals("suck")?integer(q,2,Integer.MAX_VALUE,0,Integer.MAX_VALUE):-1;
        if (amount==0) return result(true);
        Direction dir=action.endsWith("Up") || action.equals("up")?Direction.UP:
            action.endsWith("Down") || action.equals("down")?Direction.DOWN:
            Devices.face(w,d,action.equals("back")?"back":"front");
        long target=offset(p,dir);
        int x=x(target),y=y(target),z=z(target);
        boolean travel=action.equals("forward") || action.equals("back") || action.equals("up") || action.equals("down");
        if (travel) {
            if (y<=0) return result(false,"Too low to move");
            if (y>=ChunkUtil.HEIGHT) return result(false,"Too high to move");
            if (x!=x(p)+dir.dx || z!=z(p)+dir.dz) return result(false,"Cannot leave the world");
        }
        var block=Blocks.type(w,x,y,z);
        if (travel && block==null) return result(false,"Cannot leave loaded world");
        if (block==null || y<=0 || BlockMotion.partOfLoad(w,target))
            return result(false,"Target unavailable");
        if (!m.accessible(w,target,dir)) return result(false,travel?"Cannot enter protected area":"Target unavailable");
        var base=Blocks.withoutState(block);
        // Empty material can still be a real plant. Only air (including a pure liquid cell) has no block.
        boolean air=block==BlockType.EMPTY;
        boolean clear=Blocks.isClear(block) && base.getFarming()==null;
        var rules=w.getGameplayConfig().getWorldConfig();
        switch (verb) {
            case "forward","back","up","down" -> {
                if (!rules.isBlockPlacementAllowed() || !rules.isBlockGatheringAllowed()
                    || !m.allows(w,p,dir,Kind.BREAK,null,"") || !m.allows(w,target,dir,Kind.PLACE,null,"Glyph_"+d.kind))
                    return result(false,"Cannot enter protected area");
                var step=RoverStep.plan(w,m,target,dir);
                if (step==null) return result(false,"Movement obstructed");
                if (needsFuel() && d.fuel()==0) return result(false,"Out of fuel");
                int motion=switch (action) { case "back" -> 3; case "up" -> 4; case "down" -> 5; default -> 0; };
                return move(w,m,target,rot,step,motion);
            }
            case "detect" -> { return result(!air); }
            case "attack" -> {
                if (!Equipment.canAttack(d,arg(q,2))) return result(false,"No tool to attack with");
                boolean left=Equipment.canAttack(d,"left") && !arg(q,2).equals("right");
                var weapon=Equipment.fitted(d,left?"left":"right");
                float damage=RoverTools.attackDamage(weapon);
                if (damage<=0) return result(false,"No tool to attack with");
                if (!m.allows(w,target,dir,Kind.ATTACK,weapon,"")) return result(false,"Protected");
                var store=w.getEntityStore().getStore();
                var low=new Vector3d(x+.02,y+.02,z+.02);
                var high=new Vector3d(x+.98,y+.98,z+.98);
                for (var ref:RoverStep.inside(w,low,high)) {
                    var npc=store.getComponent(ref,NPCComponent.getComponentType());
                    var player=store.getComponent(ref,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
                    if (player!=null) {
                        if (!w.getWorldConfig().isPvpEnabled() || player.hasSpawnProtection()
                                || player.getGameMode()!=com.hypixel.hytale.protocol.GameMode.Adventure) continue;
                    } else if (npc==null || npc.isReserved() || npc.isDespawning()) continue;
                    if (RoverDrops.gather(w,d,()->Creatures.hurt(w,ref,"Physical",damage))) {
                        Equipment.stroke(w,m,left);
                        return result(true);
                    }
                }
                return result(false,"Nothing to attack here");
            }
            case "inspect" -> {
                if (air && Fluids.fluid(w,x,y,z)==null) return result(false,"No block to inspect");
                var fields=new java.util.ArrayList<String>();
                fields.add("true");
                Inspection.block(w,x,y,z,block,fields);
                return strings(fields);
            }
            case "compare" -> {
                if (air || empty) return result(air && empty);
                return result(Blocks.buildingBase(block).getId().equals(held.getBlockKey()) || base.getId().equals(held.getBlockKey()));
            }
            case "suck","drop" -> {
                var port=ItemLookup.find(w,x,y,z,dir.opposite());
                if (port==null) port=VehicleCargo.at(w,target);
                int moved=0;
                if (verb.equals("drop")) {
                    if (empty) return result(false,"No items to drop");
                    if (port!=null) moved=Containers.move(bag,slot,port,amount);
                    else {
                        int qty=Math.min(amount,held.getQuantity());
                        if (bag.removeItemStackFromSlot(slot,qty).succeeded()) {
                            double back=clear?0:.68;
                            DroppedItems.drop(w,x+.5-dir.dx*back,y+.5-dir.dy*back,z+.5-dir.dz*back,held.withQuantity(qty));
                            moved=qty;
                        }
                    }
                } else if (port==null) moved=collect(w,d,x,y,z,amount,"sweep".equals(arg(q,3)));
                else {
                    var tray=GlyphNode.at(w,target);
                    var out=tray!=null && tray.press()?port:port.outputsOnly();
                    // Try the first stack that fits, even with no empty cargo slots.
                    var sample=out.extract(amount,s->RoverDrops.insert(d,s.withQuantity(1),true)>0,true);
                    if (ItemStack.isEmpty(sample)) {
                        if (!ItemStack.isEmpty(out.extract(amount,s->true,true))) return result(false,"No space for items");
                    } else {
                        int room=RoverDrops.insert(d,sample,true);
                        if (room==0) return result(false,"No space for items");
                        var stack=out.extract(room,sample::isStackableWith,false);
                        if (!ItemStack.isEmpty(stack)) {
                            moved=RoverDrops.insert(d,stack,false);
                            if (moved<stack.getQuantity()) DroppedItems.drop(w,x+.5,y+1,z+.5,stack.withQuantity(stack.getQuantity()-moved));
                        }
                    }
                }
                if (moved<=0) return result(false,moved<0 || verb.equals("drop")?"No space for items":"No items to take");
                d.changed(w);
                return result(true);
            }
            case "dig" -> {
                String side=arg(q,2);
                if (dir!=Direction.UP && Equipment.canHarvest(d,side) && (air && dir==Direction.DOWN ||
                        block.getId().equals("Soil_Dirt") || block.getId().equals("Soil_Grass")))
                {
                    var tilled=Planting.till(w,m,target,dir,side);
                    if (!side.isEmpty() || "true".equals(arg(tilled,1)) || air ||
                            !Equipment.canMine(d,side,base.getId(),block)) return tilled;
                }
                if (air) return result(false,"Nothing to dig here");
                String id=base.getId();
                boolean harvesting=base.getFarming()!=null && !Equipment.stem(id) && Equipment.canHarvest(d,side,id);
                if (!harvesting && !Equipment.canMine(d,side,id,block))
                    return result(false,Equipment.canAttack(d,side)?"Cannot break block with this tool":"No tool to dig with");
                boolean left=!side.equals("right") && (harvesting?Equipment.canHarvest(d,"left",id):
                    Equipment.canMine(d,"left",id,block));
                var tool=Equipment.fitted(d,left?"left":"right");
                if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(block)
                        || !m.allows(w,target,dir,Kind.BREAK,tool,"") || BlockMotion.occupied(w,target))
                    return result(false,"Cannot break protected block");
                boolean picked;
                var device=GlyphNode.at(w,target);
                if (device!=null) {
                    picked=RoverHardware.pickup(w,d,device);
                    if (!picked) return result(false,"Cannot collect this device");
                } else if (harvesting) {
                    if (block.getGathering()==null || !block.getGathering().isHarvestable()) return result(false,"No ripe crop");
                    picked=RoverDrops.gather(w,d,()->FarmingUtil.harvest(w.getChunkStore().getStore(),
                        w.getEntityStore().getStore(),null,new Vector3i(x,y,z)));
                } else {
                    long root=Blocks.origin(w,x,y,z);
                    int bx=x(root),by=y(root),bz=z(root);
                    if (BlockBreaking.hardness(w,bx,by,bz)<0) return result(false,"Cannot break unbreakable block");
                    for (long space:Blocks.spaces(w,bx,by,bz)) {
                        if (space==target) continue;
                        if (space==d.pos || BlockMotion.partOfLoad(w,space) || BlockMotion.occupied(w,space)
                                || !m.accessible(w,space,dir) || !m.allows(w,space,dir,Kind.BREAK,tool,""))
                            return result(false,"Cannot break protected block");
                    }
                    picked=RoverDrops.shatter(w,m,bx,by,bz);
                }
                if (picked) Equipment.stroke(w,m,left);
                return result(picked);
            }
            case "place" -> {
                var vehicle=VehicleCargo.use(w,d,target,held);
                if (vehicle!=null) return vehicle;
                var mount=LinkPlate.place(w,m,target,dir,held);
                if (mount!=null) return mount;
                var interaction=RoverUse.place(w,m,target,dir,block,held);
                if (interaction!=null) return interaction;
                if (empty && Equipment.canHarvest(d,"")) return Planting.till(w,m,target,dir,"");
                if (empty) return result(false,"No items to place");
                if (!empty && (held.getItemId().startsWith("Plant_Seeds_") || held.getItemId().startsWith("Plant_Sapling_")))
                    return Planting.sow(w,m,target,dir,held,slot);
                if (!held.getItem().hasBlockType()) return result(false,"Cannot place item here");
                if (!rules.isBlockPlacementAllowed() || !m.allows(w,target,dir,Kind.PLACE,held,held.getItemId()))
                    return result(false,"Cannot place in protected area");
                boolean ok=place(w,m,target,dir,held,slot,rot,arg(q,2));
                d.changed(w);
                return ok?result(true):result(false,"Cannot place block here");
            }
            default -> throw new IllegalArgumentException("Unknown rover command");
        }
    }

    private static boolean place(World w,Machine m,long target,Direction dir,ItemStack held,short slot,
                                 RotationTuple rotation,String text) {
        String id=held.getItem().getBlockId();
        var type=BlockType.getAssetMap().getAsset(id);
        boolean hardware=RoverHardware.known(id);
        if (type==null || type.isUnknown() || type.isState() || Blocks.reservedPart(type)
                || !hardware && !held.isStackableWith(new ItemStack(held.getItemId()))) return false;
        // Check all rotated filler cells, including other claims, before charging
        // for the item. Roll back displaced cover if native placement fails.
        int x=x(target),y=y(target),z=z(target);
        var bounds=BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        var spaces=new java.util.LinkedHashSet<Long>();
        spaces.add(target);
        if (bounds!=null && bounds.protrudesUnitBox())
            FillerBlockUtil.forEachFillerBlock(bounds.get(rotation.index()),
                (dx,dy,dz)->spaces.add(pack(x+dx,y+dy,z+dz)));
        var covers=new java.util.ArrayList<BlockMotion.Surface>();
        var rules=w.getGameplayConfig().getWorldConfig();
        for (long space:spaces) {
            int sx=x(space),sy=y(space),sz=z(space);
            if (space==m.node.pos || sy<=0 || sy>=ChunkUtil.HEIGHT || BlockMotion.partOfLoad(w,space)
                    || KineticPlacement.isInWheel(w,new Vector3i(sx,sy,sz))
                    || space!=target && (!m.accessible(w,space,dir) ||
                        !m.allows(w,space,dir,Kind.PLACE,held,id))) return false;
            if (BlockMotion.clear(w,space) || hardware && BlockMotion.openWater(w,space)) continue;
            var cover=BlockMotion.printSurface(w,space);
            if (cover==null || cover.covered() && (!rules.isBlockGatheringAllowed() ||
                    !rules.isBlockBreakingAllowed(Blocks.type(w,sx,sy,sz)) ||
                    !m.allows(w,space,dir,Kind.BREAK,held,""))) return false;
            covers.add(cover);
        }
        var bag=m.node.inventory();
        if (!java.util.Objects.equals(held,bag.getItemStack(slot)) ||
                !bag.removeItemStackFromSlot(slot,1).succeeded()) return false;
        int cleared=0;
        boolean ok=false;
        try {
            for (var surface:covers) {
                if (!surface.clearForPrint(w)) return false;
                cleared++;
            }
            ok=hardware?RoverHardware.place(w,target,held,rotation,text):Blocks.place(w,x,y,z,id,rotation);
            return ok;
        } finally {
            if (ok) covers.forEach(surface->surface.complete(w));
            else {
                while (cleared>0) covers.get(--cleared).restore(w);
                bag.setItemStackForSlot(slot,held,false);
            }
        }
    }

    private static int collect(World w,GlyphNode d,int x,int y,int z,int limit,boolean sweep) {
        var target=RoverDrops.receiver(d);
        var limited=new ItemPort() {
            int remaining=limit;
            boolean found;
            @Override public int insert(ItemStack stack,boolean simulate) {
                if (remaining==0) return 0;
                found=true;
                int n=target.insert(stack.withQuantity(Math.min(remaining,stack.getQuantity())),simulate);
                // Skip stacks which do not fit. A normal pickup ends on the first successful stack.
                if (!simulate && n>0) remaining=sweep?remaining-n:0;
                return n;
            }
            @Override public ItemStack extract(int n,java.util.function.Predicate<ItemStack> filter,boolean simulate) { return null; }
        };
        int n=DroppedItems.collect(w,new Vector3d(x-.05,y-.1,z-.05),new Vector3d(x+1.05,y+1.1,z+1.05),limited);
        return n==0 && limited.found?-1:n;
    }

    private static String[] move(World w,Machine m,long dest,RotationTuple rot,RoverStep step,int motion) {
        var source=m.node;
        long p=source.pos;
        if (!step.prepare(w)) return result(false,"Movement obstructed");
        if (!Blocks.place(w,x(dest),y(dest),z(dest),"Glyph_"+source.kind,rot)) {
            step.restore(w);
            return result(false,"Movement failed");
        }
        GlyphNode next=GlyphNode.at(w,dest);
        source.moving=true;
        try {
            if (next==null || step.surface()!=null && !step.surface().preserveWater(w)
                    || !Blocks.place(w,x(p),y(p),z(p),"air",RotationTuple.NONE)) {
                Blocks.place(w,x(dest),y(dest),z(dest),"air",RotationTuple.NONE);
                step.restore(w);
                return result(false,"Movement failed");
            }
            source.copyTo(next);
            next.identity=source.identity;
            next.pos=dest;
            if (needsFuel()) next.drive.fuel--;
            next.machine=m;
            next.chimes.putAll(source.chimes);
            source.chimes.clear();
            next.outputs=source.outputs;
            System.arraycopy(source.bundled,0,next.bundled,0,6);
            next.lastTick=w.getTick();
            source.machine=null;
            m.node=next;
            next.animate(w,motion);
            next.changed(w);
            step.finish(w);
            return result(true);
        } finally { source.moving=false; }
    }
}
