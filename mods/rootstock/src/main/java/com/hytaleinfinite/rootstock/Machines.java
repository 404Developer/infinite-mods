package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.spawning.SpawnTestResult;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import org.joml.Vector3d;
import org.joml.Vector3i;
import static com.hytaleinfinite.rootstock.Catalog.*;

final class Machines extends BlockTracker {
    private static final double[] TIME={1,.833,.625,.4,.125,.025,.005};
    private static final int[] COST={1,2,4,6,16,48,96};
    Machines() { super(GraftStation.type); }

    static int fuel(ItemStack stack) {
        if(ItemStack.isEmpty(stack) || com.hytaleinfinite.api.item.Containers.holdsItems(stack)) return 0;
        String id=stack.getItemId();
        if(id.startsWith("Wood_") && id.endsWith("_Trunk")) return 6000;
        if(id.equals("Ingredient_Charcoal") || id.equals("Rootstock_Coal")) return 32000;
        if(id.equals("Ingredient_Stick")) return 2000;
        if(id.equals("Circuitry_Bio_Briquette")) return 48000;
        var item=stack.getItem();
        if(item==null || item.getResourceTypes()==null || !Double.isFinite(item.getFuelQuality()) || item.getFuelQuality()<=0) return 0;
        for(var tag:item.getResourceTypes()) if("Fuel".equals(tag.id))
            return Math.clamp(Math.round(item.getFuelQuality()*400),1,Integer.MAX_VALUE);
        return 0;
    }
    // Older saves mixed both kinds of input. Never burn a stack with a use in this station.
    private static int ignite(GraftStation s) {
        var stack=s.fuel.getItemStack((short)0);
        int value=fuel(stack);
        if(value>0 && s.fuel.removeItemStackFromSlot((short)0,1).succeeded()) return value;
        for(short i=0;i<s.in.getCapacity();i++) {
            var old=s.in.getItemStack(i);
            int n=fuel(old);
            if(n>0 && page(s.kind).stream().noneMatch(b->b.inputs().containsKey(old.getItemId())) &&
                    s.in.removeItemStackFromSlot(i,1).succeeded()) return n;
        }
        return 0;
    }
    private static boolean burn(GraftStation s,Power power,int cost) {
        if(power.getAmount()>=power.getCapacity()) return false;
        if(s.fuelLeft<=0) s.fuelLeft=ignite(s);
        if(s.fuelLeft<=0) return false;
        long gained=power.insert(Math.min(2*cost,s.fuelLeft),false);
        s.fuelLeft-=(int)gained;
        return gained>0;
    }

    void tick(World world) {
        Catalog.reloadIfNeeded();
        long game=world.getTick();
        int tps=Math.max(1,world.getTps());
        // At low server rates run the missed processing steps, also when TPS does not divide 20.
        long end=game*20/tps,begin=(game-1)*20/tps;
        if(end==begin) return;
        for(long pos:positions(world)) {
            int x=BlockPos.x(pos),y=BlockPos.y(pos),z=BlockPos.z(pos);
            var station=GraftStation.at(world,x,y,z);
            if(station==null || station.tinkering()) continue;
            boolean changed=false;
            for(long step=begin+1;step<=end;step++) {
                if(station.progress==0 && station.fuelLeft==0 && station.fuel.isEmpty() && station.in.isEmpty() &&
                        !station.status.equals("Ready") && !station.status.equals("Crafting") &&
                        !station.kind.equals("Harvester") && (step+pos)%5!=0) continue;
                changed|=process(world,x,y,z,station);
            }
            if(changed) {
                if(station.status.startsWith("Working") || station.status.equals("Crafting") || station.status.equals("Ready"))
                    station.animate(world,x,y,z);
                BlockEntities.markChanged(world,x,y,z);
            }
            if(station.litUntil<=game && "Working".equals(Blocks.state(world,x,y,z)))
                Blocks.setState(world,x,y,z,Blocks.DEFAULT_STATE);
        }
    }

    static Bill match(GraftStation s) {
        if(s.in.isEmpty()) return null;
        if(!s.lock.isEmpty()) {
            Bill b=recipe(s.lock);
            return b!=null && (s.bench()?GraftStation.GRAFTS.contains(b.page()):b.page().equals(s.kind)) ? b : null;
        }
        if(s.bench() || s.kind.equals("Enchanter")) return null;
        Bill previous=recipe(s.process);
        if(s.progress>0 && previous!=null && previous.page().equals(s.kind) && supplied(s,previous)) return previous;
        for(var b:page(s.kind)) {
            if(b.inputs().entrySet().stream().allMatch(e->Grafts.amount(s.in,e.getKey())>=e.getValue())
                    && (b.soulUnits()==0 || Souls.extract(s,b,true))) return b;
        }
        return null;
    }

    private static boolean supplied(GraftStation s,Bill bill) {
        return bill.inputs().entrySet().stream().allMatch(e -> Grafts.amount(s.in,e.getKey())>=e.getValue());
    }

    static boolean process(World w,int x,int y,int z,GraftStation s) {
        boolean paused=s.control!=0 && (SignalInputs.level(w,x,y,z)>0)!=(s.control==1);
        if(!s.powered()) {
            if(paused) { s.status="Paused by signal"; return false; }
            var selected=match(s);
            if(selected==null) { s.status="Manual"; return false; }
            boolean ok=Grafts.limit(selected)>0?Grafts.enchant(s.in,s.out,s.mod,selected,s.spellLevel,false):
                Grafts.craft(s.in,s.out,selected,1,s.awake(),false)>0;
            s.status=ok?"Crafting":"Waiting for ingredients or space";
            return ok;
        }
        var power=BlockEntities.get(Power.type,w,x,y,z);
        if(power==null) return false;
        int rank=s.grade();
        boolean changed=power.multiplier!=1+rank;
        power.multiplier=1+rank;
        boolean harvest=s.kind.equals("Harvester");
        boolean extractor=s.kind.equals("Soul_Extractor");
        int base=harvest||extractor?100:200;
        int ticks=(int)(TIME[rank]*base);
        int cost=(base==100?40:20)*COST[rank];
        changed|=burn(s,power,cost);
        if(paused) { s.status="Paused by signal"; return changed; }
        if(harvest) {
            // The scan precedes the next timer increment. Even a zero-duration upgrade scans
            // at most once per 20 Hz work step. A signal pauses a completed scan too.
            if(s.progress>ticks) {
                int spent=scan(w,x,y,z,s,rank+1,cost);
                // An upgrade between the last timer step and the scan can raise the price.
                if(spent>0) power.pay(Math.min(spent,power.getAmount()));
                s.progress=0;
                s.status=spent==cost?"Ready":"Field idle";
            } else if(power.getAmount()<cost) {
                s.status="Supply energy or fuel";
                return changed;
            } else s.status="Working   "+s.progress*100/(ticks+1)+"%";
            if(power.getAmount()>=cost) s.progress++;
            return true;
        }
        // Most machines do not inspect their feed until a work tick can be paid.
        // The extractor validates its jar even when the battery is empty.
        if(!extractor && power.getAmount()<cost) {
            s.status=s.in.isEmpty()?"Waiting for input":"Supply energy or fuel";
            return changed;
        }
        Bill bill=match(s);
        if(bill==null || !supplied(s,bill)) {
            s.status="Waiting for input";
            if(extractor || s.kind.equals("Ore_Infuser") || s.in.isEmpty()) {
                changed|=s.progress!=0;
                s.progress=0;
            }
            return changed;
        }
        if(s.kind.equals("Furnace")) ticks=(int)(TIME[rank]*bill.cookTicks());
        ticks=Math.max(1,ticks);
        // Work belongs to the machine until its feed empties or a player changes
        // the lock. A continuous feed can change recipes without an empty step.
        if(!s.process.equals(bill.key())) {
            s.process=bill.key();
            changed=true;
        }
        // A blocked tray suspends the job without losing its paid ticks.
        if(!bill.spawns() && !(extractor ? Souls.extract(s,bill,true) :
                Grafts.craft(s.in,s.out,bill,1,false,true)>0)) {
            s.status="Check inputs and output space";
            return changed;
        }
        // Installing a faster upgrade still costs the final work step.
        if(!power.pay(cost)) { s.status="Supply energy or fuel"; return changed; }
        s.progress++;
        s.status="Working   "+Math.min(100,s.progress*100L/ticks)+"%";
        if(s.progress<ticks) return true;
        if(bill.spawns()) {
            boolean spawned=spawn(w,x,y,z,s,bill);
            s.progress=0;
            s.status=spawned?"Ready":"Waiting for spawn space";
            return true;
        }
        boolean complete=extractor ? Souls.extract(s,bill,false) : Grafts.craft(s.in,s.out,bill,1,false,false)>0;
        if(complete) { s.progress=0; s.status="Ready"; }
        else s.status="Waiting for space";
        return true;
    }

    private static boolean spawn(World w,int x,int y,int z,GraftStation s,Bill b) {
        var npc=NPCPlugin.get();
        if(npc==null || !w.getWorldConfig().isSpawningNPC() || w.getWorldConfig().isAllNPCFrozen()) return false;
        var crop=Souls.byJar(b.output());
        var rng=java.util.concurrent.ThreadLocalRandom.current();
        String role;
        if(b.special().startsWith("spawn:")) role=b.special().substring(6);
        else if(crop==null) return false;
        else {
            int roll=rng.nextInt(20);
            role=switch(crop.name()) {
                case "Fish" -> roll<8?"Trout_Rainbow":roll<16?"Salmon":roll<19?"Clownfish":"Pufferfish";
                case "Squid" -> roll<18?crop.role():"Jellyfish_Yellow";
                case "Jellyfish" -> roll<18?"Jellyfish_Blue":"Jellyfish_Green";
                case "Skeleton" -> roll<18?crop.role():roll==18?"Skeleton_Archer":"Skeleton_Fighter_Wander";
                case "Zombie" -> roll<18?crop.role():roll==18?"Zombie_Frost":"Zombie_Sand";
                default -> crop.role();
            };
        }
        if(!npc.hasRoleName(role)) return false;
        boolean aquatic=role.equals("Shark_Hammerhead") || crop!=null && Set.of("Fish","Jellyfish","Squid").contains(crop.name());
        var center=new Vector3d(x+.5,y+.5,z+.5);
        int live=0;
        var store=w.getEntityStore().getStore();
        for(var ref:Creatures.touching(w,new Vector3d(center).sub(3,3,3),new Vector3d(center).add(3,3,3))) {
            if(!ref.isValid() || store.getComponent(ref,DeathComponent.getComponentType())!=null) continue;
            var other=store.getComponent(ref,NPCComponent.getComponentType());
            if(other!=null && role.equals(other.getRoleName()) && ++live>=32) return false;
        }
        var next=Grafts.copy(s.in);
        for(var e:b.inputs().entrySet()) if(!Grafts.spend(next,e.getKey(),e.getValue())) return false;
        for(int i=0;i<20;i++) {
            int n=rng.nextInt(49);
            int px=x+n%7-3,pz=z+n/7-3;
            int py=y;
            if(aquatic) {
                while(py>=y-2 && !Fluids.isWater(Fluids.fluid(w,px,py,pz))) py--;
                if(py<y-2) continue;
            } else {
                var floor=Blocks.type(w,px,py-1,pz);
                if(floor==null || Blocks.isClear(floor)) continue;
            }
            var space=Blocks.type(w,px,py,pz);
            if(space==null || !Blocks.isClear(space)) continue;
            var pad=new Vector3d(px+.5,py+.01,pz+.5);
            var facing=new Rotation3f();
            facing.setYaw((float)rng.nextDouble(2*Math.PI));
            if(npc.spawnNPCWithSpaceValidation(store,role,null,pad,facing)!=SpawnTestResult.TEST_OK) continue;
            Grafts.apply(next,s.in);
            return true;
        }
        return false;
    }

    // One cell per operation. Empty cells are free, growing crops cost ten and a harvest costs one full pulse.
    private static int scan(World world,int x,int y,int z,GraftStation station,int range,int cost) {
        if(!world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return 0;
        var front=Direction.SOUTH.toWorld(Blocks.rotation(world,x,y,z));
        int size=2*range+1;
        // Cursor is the next index. Wrap against the CURRENT range, including after a tier change.
        int n=station.cursor<0 || station.cursor>=size*size ? 0 : station.cursor;
        int along=1+n/size,side=range-n%size;
        int a=x+front.dx*along+front.dz*side,b=z+front.dz*along-front.dx*side;
        station.cursor=n+1;
        var type=Blocks.type(world,a,y,b);
        if(type==null || type.getFarming()==null || !Blocks.withoutState(type).getId().startsWith("Plant_Crop_")) return 0;
        if(type.getGathering()==null || !type.getGathering().isHarvestable()) return 10;
        // Harvest.pick merges into compatible stacks and leaves only the excess beside the crop.
        return Harvest.pick(world,new Vector3i(a,y,b),station)?cost:0;
    }
}
