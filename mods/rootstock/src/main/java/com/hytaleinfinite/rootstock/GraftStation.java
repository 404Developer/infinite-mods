package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.*;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.*;
import java.util.function.Predicate;
import static com.hytaleinfinite.rootstock.Catalog.*;

/** Persistent trays, control and work. No links to another chunk or player are serialized. */
public final class GraftStation implements Component<ChunkStore>,ItemPorts {
    static ComponentType<ChunkStore,GraftStation> type;
    static final BuilderCodec<GraftStation> CODEC=BuilderCodec.builder(GraftStation.class,GraftStation::new)
        .append(new KeyedCodec<>("Kind",Codec.STRING),GraftStation::configure,s->s.kind).add()
        .append(new KeyedCodec<>("In",SimpleItemContainer.CODEC),(s,v)->s.in=v,s->s.in).add()
        .append(new KeyedCodec<>("Fuel",SimpleItemContainer.CODEC),(s,v)->s.fuel=v,s->s.fuel).add()
        .append(new KeyedCodec<>("FuelRemaining",Codec.INTEGER),(s,v)->s.fuelLeft=Math.max(0,v),s->s.fuelLeft).add()
        .append(new KeyedCodec<>("Out",SimpleItemContainer.CODEC),(s,v)->s.out=v,s->s.out).add()
        .append(new KeyedCodec<>("Socket",SimpleItemContainer.CODEC),(s,v)->s.mod=v,s->s.mod).add()
        .append(new KeyedCodec<>("SpellLevel",Codec.INTEGER),(s,v)->s.spellLevel=Math.clamp(v,1,5),s->s.spellLevel).add()
        .append(new KeyedCodec<>("Recipe",Codec.STRING),(s,v)->s.lock=
            v.startsWith("Gear|") && v.contains("_Watering_Can|") ?
                v.replace("+Rootstock_Prosperity_Gemstone+","+Rootstock_Mystical_Fertilizer+"):v,s->s.lock).add()
        .append(new KeyedCodec<>("Process",Codec.STRING),(s,v)->s.process=v,s->s.process).add()
        .append(new KeyedCodec<>("Ticks",Codec.INTEGER),(s,v)->s.progress=v,s->s.progress).add()
        .append(new KeyedCodec<>("Control",Codec.INTEGER),(s,v)->s.control=v,s->s.control).add()
        .append(new KeyedCodec<>("Cursor",Codec.INTEGER),(s,v)->s.cursor=v,s->s.cursor).add()
        .build();
    String kind="",lock="",process="",status="Ready";
    int progress,control,cursor,fuelLeft,spellLevel=1;
    long litUntil;
    void animate(World w,int x,int y,int z) {
        if(tinkering()) return;
        litUntil=w.getTick()+Math.max(1,2*w.getTps());
        if(!"Working".equals(com.hytaleinfinite.api.world.Blocks.state(w,x,y,z)))
            com.hytaleinfinite.api.world.Blocks.setState(w,x,y,z,"Working");
    }
    SimpleItemContainer in=new SimpleItemContainer((short)12);
    SimpleItemContainer fuel=new SimpleItemContainer((short)1);
    SimpleItemContainer out=new SimpleItemContainer((short)15);
    SimpleItemContainer mod=new SimpleItemContainer((short)1);
    static final List<String> GRAFTS=List.of("Seeds","Produce","Craft","Refine","Pack","Gear","Augments","Awaken");

    // A fresh station has one product stack unless it collects a whole field. Existing
    // serialized trays take precedence so an upgrade never strands items from an older save.
    private void configure(String name) {
        kind=name;
        if(powered() && !kind.equals("Harvester") && out.isEmpty()) out=new SimpleItemContainer((short)1);
    }
    public String kind() { return kind; }
    public static GraftStation at(World w,int x,int y,int z) { return BlockEntities.get(type,w,x,y,z); }
    public SimpleItemContainer inputs() { return in; }
    public SimpleItemContainer fuelSlot() { return fuel; }
    public int remainingFuel() { return fuelLeft; }
    public int workTicks() { return progress; }
    public int signalMode() { return control; }
    public void setSignalMode(int mode) {
        if(mode<0 || mode>2) throw new IllegalArgumentException("Signal mode");
        control=mode;
    }
    public SimpleItemContainer outputs() { return out; }
    public SimpleItemContainer module() { return mod; }
    public String status() { return status; }
    public boolean bench() { return kind.equals("Grafting_Bench"); }
    boolean enchanter() { return kind.equals("Enchanter"); }
    boolean tinkering() { return kind.equals("Tinkering_Table"); }
    boolean powered() { return !bench() && !tinkering() && !kind.equals("Enchanter"); }
    boolean awake() { return bench() && Grafts.amount(mod,"Rootstock_Awakening_Core")==1; }
    int grade() {
        var stack=mod.getItemStack((short)0);
        return ItemStack.isEmpty(stack)?0:level(stack.getItemId(),"Upgrade");
    }
    boolean socket(ItemStack s) {
        if(enchanter()) return !Grafts.equipment(s).isEmpty() && !Containers.holdsItems(s) && s.getQuantity()==1;
        return bench()?s.getItemId().equals("Rootstock_Awakening_Core"):powered()&&level(s.getItemId(),"Upgrade")>0;
    }
    public boolean select(Bill job) {
        if(job!=null && !(bench()?GRAFTS.contains(job.page()):job.page().equals(kind))) return false;
        lock=job==null?"":job.key();
        progress=0; process="";
        return true;
    }
    boolean accepts(ItemStack s) {
        if (ItemStack.isEmpty(s) || Containers.holdsItems(s)) return false;
        if(kind.equals("Soul_Extractor") && s.getItemId().equals("Rootstock_Soul_Jar") && !out.isEmpty()) return false;
        if (tinkering()) return !Grafts.equipment(s).isEmpty()||s.getItemId().endsWith("_Augment")||s.getItemId().endsWith("_Scroll");
        Bill bill=recipe(lock);
        if (bill==null) return lock.isEmpty() && (bench() || page(kind).stream().anyMatch(b->b.inputs().containsKey(s.getItemId())));
        if(bill.emptiesJar()) return in.isEmpty() && bill.acceptsJar(s);
        if(bill.till() && Grafts.equipment(s).equals("Hoe")) return bill.acceptsHoe(s);
        if(bill.acceptsTrunk(s.getItemId())) return true;
        if(bill.special().equals("crystal") && s.getItemId().endsWith("_Infusion_Crystal"))
            return s.getItemId().equals("Rootstock_Master_Infusion_Crystal") ||
                !bill.masterOnly() && s.getItemId().equals("Rootstock_Infusion_Crystal");
        return bill.inputs().containsKey(s.getItemId()) || bill.page().equals("Gear") &&
            Grafts.upgradeable(Grafts.sourceTier(s,bill.special()),bill.tier());
    }
    // Keep the serialized backing tray so saves made before slots were restricted
    // can be emptied. New inputs use only the machine's real feed slots.
    public int inputSlots() {
        if(tinkering()) return 2;
        if(!powered()) return in.getCapacity();
        if(kind.equals("Harvester")) return 0;
        if(kind.equals("Soul_Extractor")) return 2;
        int slots=kind.equals("Ore_Infuser")?2:1;
        // An explicitly selected add-on recipe may need a second material or
        // more than a stack. It must still be possible to supply the complete bill.
        var job=recipe(lock);
        if(job!=null && job.page().equals(kind)) {
            int needed=0;
            for(var entry:job.inputs().entrySet()) {
                int size=Math.max(1,new ItemStack(entry.getKey()).getItem().getMaxStack());
                needed+=1+(entry.getValue()-1)/size;
            }
            slots=Math.max(slots,needed);
        }
        return Math.min(slots,in.getCapacity());
    }
    boolean acceptsAt(int index,ItemStack stack) {
        if(index<0 || index>=inputSlots() || !accepts(stack)) return false;
        return !kind.equals("Soul_Extractor") || (index==1)==stack.getItemId().equals("Rootstock_Soul_Jar");
    }
    private int feed(SimpleItemContainer target,ItemStack stack,Direction side,boolean simulate) {
        if(!powered()) {
            var job=recipe(lock);
            if(job!=null && job.emptiesJar() && !target.isEmpty()) return 0;
            return ContainerPort.of(target).insert(stack,simulate);
        }
        if(simulate) target=Grafts.copy(target);
        int slots=inputSlots(),left=stack.getQuantity();
        for(short i=0;i<slots && left>0;i++) {
            if(kind.equals("Soul_Extractor") && (i==1)!=stack.getItemId().equals("Rootstock_Soul_Jar")) continue;
            if(kind.equals("Ore_Infuser") && side!=null && i<2 && (i==1)!=(side==Direction.UP)) continue;
            var tx=target.addItemStackToSlot(i,stack.withQuantity(left),false,true);
            if(tx.succeeded()) left=ItemStack.isEmpty(tx.getRemainder())?0:tx.getRemainder().getQuantity();
        }
        return stack.getQuantity()-left;
    }
    private SimpleItemContainer route(Direction side,ItemStack stack) {
        if(ItemStack.isEmpty(stack) || Containers.holdsItems(stack)) return null;
        if(kind.equals("Harvester")) return Machines.fuel(stack)>0?fuel:null;
        if(side==Direction.DOWN) return null;
        boolean ingredient=accepts(stack);
        if(!powered() || side==null) {
            if(ingredient) return in;
            return powered() && Machines.fuel(stack)>0 ? fuel:null;
        }
        boolean jar=kind.equals("Soul_Extractor") && stack.getItemId().equals("Rootstock_Soul_Jar");
        if(side==Direction.UP) return ingredient && !jar ? in:null;
        if(ingredient && (jar || kind.equals("Ore_Infuser"))) return in;
        return Machines.fuel(stack)>0?fuel:null;
    }
    @Override public ItemPort port(Direction side) {
        if(tinkering()) return null;
        return new ItemPort() {
            public int insert(ItemStack s,boolean simulate) {
                var target=route(side,s);
                if(target==in) return feed(in,s,side,simulate);
                return target==null?0:ContainerPort.of(target).insert(s,simulate);
            }
            public boolean canInsertAll(List<ItemStack> batch) {
                if(!canInsert()) return false;
                var ingredients=Grafts.copy(in);
                var fuels=new ArrayList<ItemStack>();
                for(var stack:batch) {
                    var target=route(side,stack);
                    if(target==fuel) fuels.add(stack);
                    else if(target!=in || feed(ingredients,stack,side,false)!=stack.getQuantity()) return false;
                }
                return Containers.fits(fuel,fuels);
            }
            public ItemStack extract(int limit,Predicate<ItemStack> filter,boolean simulate) {
                return ContainerPort.of(out).extract(limit,filter,simulate);
            }
            public boolean canInsert() { return side!=Direction.DOWN || kind.equals("Harvester"); }
        };
    }
    public List<ItemStack> drops() {
        var drops=new ArrayList<>(Containers.stacks(in));
        drops.addAll(Containers.stacks(fuel));
        drops.addAll(Containers.stacks(out)); drops.addAll(Containers.stacks(mod));
        return drops;
    }
    @Override public GraftStation clone() {
        var d=new GraftStation();
        d.fuel=Grafts.copy(fuel); d.fuelLeft=fuelLeft;
        d.in=Grafts.copy(in); d.out=Grafts.copy(out); d.mod=Grafts.copy(mod);
        d.spellLevel=spellLevel;
        d.kind=kind; d.lock=lock; d.process=process; d.cursor=cursor; d.control=control; d.progress=progress;
        return d;
    }
}
