package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.*;
import java.util.*;
import org.joml.Vector3i;
import static com.hytaleinfinite.rootstock.Catalog.*;

public final class Workbench extends BlockScreen {
    private final GraftStation station;
    private final List<Slot> slots=new ArrayList<>();
    private List<Bill> visible=List.of();
    private String search="",note="";
    private int tab,tier,index,pages=1;
    private Bill choice;
    private int spellLevel=1;
    private String pageName() { return station.bench()?GraftStation.GRAFTS.get(tab):station.kind; }

    public static Workbench open(PlayerRef player,Ref<ChunkStore> ref) {
        if(ref==null||!ref.isValid()) return null;
        var pos=BlockEntities.position(ref,ref.getStore());
        var world=ref.getStore().getExternalData().getWorld();
        GraftStation s=pos==null?null:GraftStation.at(world,pos.x,pos.y,pos.z);
        return s==null?null:new Workbench(player,world,pos,s);
    }
    private Workbench(PlayerRef player,World world,Vector3i at,GraftStation s) {
        super(player,world,at,"Pages/Infinite/Rootstock.ui");
        station=s;
        if(!s.tinkering()) slots.add(new Slot("Mod",s.mod,(short)0,s::socket));
        for(short i=0;i<s.in.getCapacity();i++){
            short input=i;
            slots.add(new Slot("In"+i,s.in,i,stack->s.acceptsAt(input,stack) && (!s.tinkering() ||
                 (input==0)==!Grafts.equipment(stack).isEmpty())));
        }
        if(s.powered()) slots.add(new Slot("Fuel",s.fuel,(short)0,stack->Machines.fuel(stack)>0));
        for(int i=0;i<s.out.getCapacity();i++) slots.add(Slot.output("Out"+i,s.out,i));
        choice=recipe(s.lock);
        if(choice==null && s.powered()) choice=Machines.match(s);
        spellLevel=s.spellLevel;
        if(choice!=null && s.bench()) tab=Math.max(0,GraftStation.GRAFTS.indexOf(choice.page()));
        if(choice!=null) index=Math.max(0,page(pageName()).indexOf(choice))/36;
    }
    @Override protected boolean isThere() {
        var p=playerRef.getReference();
        if(p==null || !p.isValid() || GraftStation.at(world,x,y,z)!=station) return false;
        var body=p.getStore().getComponent(p,TransformComponent.getComponentType());
        return body!=null && body.getPosition().distanceSquared(x+.5,y+.5,z+.5)<=64;
    }
    @Override protected boolean permitInput() {
        if (!isThere()) return false;
        if (!MachinePermissions.registered()) return true;
        var target=Blocks.type(world,x,y,z);
        return target!=null && MachinePermissions.check(new MachinePermissions.Contact(world,playerRef.getUuid(),
            x,y,z,Direction.DOWN,MachinePermissions.Kind.USE,PREFIX+station.kind,target,ItemStack.EMPTY,""))
            !=MachinePermissions.Decision.DENY;
    }
    @Override protected List<Slot> slots(){ return slots; }
    @Override protected List<String> buttons(){ return List.of("Tab","Tier","Prev","Next","One","Eight","Max","Lock","Signal","Set"); }
    @Override protected List<String> textFields(){ return List.of("Search"); }
    @Override protected List<String> previewGrids(){ return List.of("Index"); }
    @Override protected boolean requiresCurrentView(String b){ return true; }
    @Override protected void input(String field,String value) {
        search=value.substring(0,Math.min(64,value.length())).strip().toLowerCase(Locale.ROOT);
        reset();
    }
    private void reset(){ index=0; choice=null; note=""; spellLevel=1; }
    private ItemContainer carried() {
        var p=playerRef.getReference();
        return InventoryComponent.getCombined(p.getStore(),p,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }
    private ItemContainer suit() {
        var p=playerRef.getReference();
        var armor=p.getStore().getComponent(p,InventoryComponent.Armor.getComponentType());
        return armor==null?null:armor.getInventory();
    }
    @Override protected void previewClick(String id,int n,boolean right) {
        if(n>=0 && n<visible.size()) {
            choice=visible.get(n);
            spellLevel=station.lock.equals(choice.key())?station.spellLevel:1;
            note="";
        }
    }
    @Override protected void click(String key){
        switch(key) {
            case "Tab" -> { if(station.bench()) tab=(tab+1)%GraftStation.GRAFTS.size(); tier=0; reset(); }
            case "Tier" -> {
                if(station.enchanter()) spellLevel=spellLevel%Math.max(1,Grafts.limit(choice))+1;
                else { tier=(tier+1)%7; reset(); }
            }
            case "Prev","Next" -> {
                if(pages>1) {
                    int page=Math.floorMod(index+(key.equals("Next")?1:-1),pages);
                    reset();
                    index=page;
                }
            }
            case "Signal" -> station.control=(station.control+1)%3;
            case "Lock" -> {
                if(choice!=null || !station.lock.isEmpty()) {
                    Bill previous=recipe(station.lock);
                    boolean same=choice!=null && (station.lock.equals(choice.key()) ||
                        choice.emptiesJar() && previous!=null && previous.emptiesJar()) &&
                        (!station.enchanter() || station.spellLevel==spellLevel);
                    station.select(choice==null || same?null:choice);
                    if(station.enchanter() && !station.lock.isEmpty()) station.spellLevel=spellLevel;
                }
                note=station.lock.isEmpty()?"Recipe lock off":"Automatic from tray only";
            }
            case "Set" -> {
                if(choice!=null && choice.page().equals("Gear") && suit()!=null) {
                    int count=Grafts.set(carried(),suit(),choice.tier(),station.awake(),false);
                    note=count==0?"Check worn equipment, materials and tier":"Upgraded "+count+" worn pieces";
                    if(count>0) station.animate(world,x,y,z);
                }
            }
            case "One","Eight","Max" -> {
                if(station.tinkering()) {
                    note=Grafts.tinker(station.in,station.out,key.equals("Eight"));
                } else if(choice!=null && !station.powered() && choice.active()) {
                    if(Grafts.limit(choice)>0) {
                        int start=key.equals("Max")?Grafts.limit(choice):spellLevel;
                        int min=key.equals("Max")?1:spellLevel;
                        note="Check ingredients, gear and output space";
                        var wallet=carried();
                        for(int i=start;i>=min;i--) {
                            if(!Grafts.enchant(station.in,station.out,station.mod,choice,i,false) &&
                               !Grafts.enchant(wallet,station.out,station.mod,choice,i,false)) continue;
                            note=title(Grafts.spell(choice))+"   Level "+i;
                            spellLevel=i;
                            station.animate(world,x,y,z);
                            break;
                        }
                        break;
                    }
                    int n=key.equals("One")?1:key.equals("Eight")?8:512;
                    ItemContainer wallet=carried();
                    int made=choice.emptiesJar()?0:Grafts.craft(wallet,wallet,choice,n,station.awake(),false);
                    if(made==0) made=Grafts.craft(station.in,station.out,choice,n,station.awake(),false);
                    note=made==0?"Check materials, catalyst and space":"Made "+made*choice.count()+"  "+itemName(choice.output());
                    if(made>0) station.animate(world,x,y,z);
                }
            }
            default -> { return; }
        }
        inventoryChanged();
    }

    private final Map<String,String> labels=new HashMap<>();
    private String itemName(String id) {
        return labels.computeIfAbsent(id,key->title(key,playerRef.getLanguage()));
    }
    private boolean matches(String id) {
        return itemName(id).toLowerCase(Locale.ROOT).contains(search) || id.toLowerCase(Locale.ROOT).contains(search);
    }
    private String operation(Bill bill) {
        if(!bill.emptiesJar()) return itemName(bill.output());
        String action=FieldGuide.translated(playerRef,"jar.empty");
        return bill.inputs().containsKey(bill.output())?action:action+"  ("+itemName(bill.inputs().keySet().iterator().next())+")";
    }
    @Override protected void show(View v) {
        var bills=page(pageName()).stream().filter(b->tier==0 || b.tier()==tier)
            .filter(b->search.isEmpty() || matches(b.output()) || b.inputs().keySet().stream().anyMatch(this::matches)
                || b.spawns() && b.spawnName(playerRef.getLanguage()).toLowerCase(Locale.ROOT).contains(search)
                || b.emptiesJar() && operation(b).toLowerCase(Locale.ROOT).contains(search)).toList();
        pages=Math.max(1,(bills.size()+35)/36);
        index=Math.clamp(index,0,pages-1);
        visible=bills.subList(36*index,Math.min(bills.size(),36*index+36));
        if(choice==null || !visible.contains(choice)) {
            choice=visible.isEmpty()?null:visible.getFirst();
            spellLevel=choice!=null && station.lock.equals(choice.key())?station.spellLevel:1;
        }
        var icons=new ArrayList<>(visible.stream().map(Bill::result).toList());
        while(icons.size()<36) icons.add(ItemStack.EMPTY);
        v.slots("#Index",icons);
        v.text("#Title",title(station.kind));
        v.text("#TabText",title(pageName()));
        v.text("#Page",bills.size()+" recipes     /     "+(index+1)+" of "+pages);
        boolean enchanting=Grafts.limit(choice)>0;
        if(enchanting) spellLevel=Math.min(spellLevel,Grafts.limit(choice));
        v.text("#TierText",enchanting?"Level "+spellLevel:tier==0?"Any tier":"Tier "+tier);
        v.text("#Bag","INVENTORY");
        v.text("#Feedback",note);
        boolean products=!station.kind.equals("Soulium_Spawner") || !station.out.isEmpty();
        v.text("#OutputLabel",products?"OUTPUT":"");
        for(int i=0;i<15;i++) v.visible("#Out"+i,products && i<station.out.getCapacity());
        v.text("#InputLabel",station.tinkering()?"GEAR    /    AUGMENT OR SCROLL":enchanting?"CATALYSTS   /   BOOK":
            station.kind.equals("Soul_Extractor")?"DROP   /   JAR":station.kind.equals("Harvester")?"":station.powered()?"INPUT":"AUTOMATION INPUT");
        v.text("#Upgrade",station.bench()?"CORE":enchanting?"GEAR":station.powered()?"UPGRADE":"");
        v.visible("#Mod",!station.tinkering());
        v.text("#SignalText",List.of("Always","High","Low").get(station.control));
        v.visible("#Signal",!station.tinkering());
        v.visible("#Max",!station.tinkering()&&!station.powered());
        v.visible("#Lock",!station.tinkering()&&(choice!=null||!station.lock.isEmpty()));
        v.text("#LockText",station.lock.isEmpty()?"Automate":choice!=null&&choice.key().equals(station.lock)&&(!enchanting||station.spellLevel==spellLevel)?"Unlock":"Change lock");
        v.visible("#One",!station.powered());
        v.visible("#Eight",!station.powered()&&!enchanting);
        v.text("#OneText",station.tinkering()?"Apply":enchanting?"Enchant":"Craft 1");
        v.text("#MaxText",enchanting?"Highest":"Max");
        v.text("#EightText",station.tinkering()?"Remove":"Craft 8");
        int slots=station.inputSlots();
        for(short i=0;i<12;i++) v.visible("#In"+i,i<slots ||
                i<station.in.getCapacity() && !ItemStack.isEmpty(station.in.getItemStack(i)));
        var armor=suit();
        var worn=new ArrayList<ItemStack>();
        if(armor!=null) for(short i=0;i<armor.getCapacity();i++) {
            var slot=armor.getItemStack(i);
            worn.add(ItemStack.isEmpty(slot)?ItemStack.EMPTY:slot);
        }
        v.slots("#Suit",worn);
        v.text("#Worn","EQUIPPED");
        v.visible("#Fuel",station.powered());
        v.visible("#FuelLabel",station.powered());
        boolean upgrading=station.bench() && choice!=null && choice.page().equals("Gear");
        v.visible("#Worn",upgrading);
        v.visible("#Suit",upgrading);
        v.visible("#Set",upgrading);
        Bill locked=recipe(station.lock);
        v.text("#Hint",locked!=null?"Locked to "+operation(locked)+(Grafts.limit(locked)>0?"   L"+station.spellLevel:""):
            enchanting?"Gear replaces the book. Click Level to change the cost.":station.bench()?"Craft from inventory or use the input tray":"");

        String desc=station.kind.equals("Harvester")?"Harvests ripe crops in front":"Select a recipe";
        var lines=new ArrayList<String>();
        if(station.tinkering()){
            ItemStack gear=station.in.getItemStack((short)0);
            desc=Grafts.equipment(gear).isEmpty()?"Add equipment":itemName(gear.getItemId());
            lines.add("Sockets    "+String.join(", ",Grafts.stored(gear,Grafts.SOCKETS)));
            lines.add("Enchantments    "+String.join(", ",Grafts.stored(gear,Grafts.MAGIC)));
            lines.add("Remove returns the most recent augment.");
        } else if(choice!=null) {
            desc=choice.spawns()?"Spawn "+choice.spawnName(playerRef.getLanguage()):
                choice.count()+" × "+itemName(choice.output());
            var wallet=carried();
            Map<String,Integer> cost=choice.inputs();
            if(choice.emptiesJar()) {
                desc=operation(choice);
                lines.add((Souls.singleJar(station.in)>=0?"1":"0")+"/1   "+FieldGuide.translated(playerRef,"jar.input"));
                cost=Map.of();
            }
            if(enchanting) {
                var gear=station.mod.getItemStack((short)0);
                boolean direct=!ItemStack.isEmpty(gear);
                cost=Grafts.spellCost(choice,spellLevel,direct);
                desc=title(Grafts.spell(choice))+"   "+spellLevel+" / "+Grafts.limit(choice);
                lines.add(direct?itemName(gear.getItemId()):"Store on a scroll");
                if(direct) {
                    String problem=Grafts.incompatible(gear,Grafts.spell(choice),spellLevel);
                    if(problem!=null) lines.add(problem);
                }
            }
            if(choice.page().equals("Gear")) {
                short slot=Grafts.find(wallet,choice);
                short tray=Grafts.find(station.in,choice);
                // Show the actual source and its outstanding tiers for automated or tray-only upgrades.
                if(tray>=0 && (slot<0 || choice.key().equals(station.lock) ||
                        Grafts.craft(wallet,wallet,choice,1,station.awake(),true)==0 &&
                         Grafts.craft(station.in,station.out,choice,1,station.awake(),true)>0)) {
                    wallet=station.in;
                    slot=tray;
                }
                if(slot>=0) {
                    var old=wallet.getItemStack(slot);
                    cost=Grafts.cost(choice,Grafts.sourceTier(old,choice.special()));
                    lines.add("Upgrade "+itemName(old.getItemId()));
                }
            }
            if(choice.soulUnits()>0) {
                var species=Souls.byJar(choice.output());
                if(species!=null) {
                    int progress=0;
                    for(short i=0;i<station.in.getCapacity();i++) {
                        var jar=station.in.getItemStack(i);
                        if(!ItemStack.isEmpty(jar) && jar.getItemId().equals("Rootstock_Soul_Jar"))
                            progress=Math.max(progress,Souls.read(jar,species.name()));
                    }
                    lines.add(progress/20.0+" / "+species.souls()+" souls    +"+choice.soulUnits()/20.0+" each");
                }
            }
            var parts=new ArrayList<String>();
            for(var e:cost.entrySet()){
                int n=Grafts.amount(wallet,e.getKey(),choice);
                if(station.powered() || n==0 && !choice.page().equals("Gear")) n=Grafts.amount(station.in,e.getKey(),choice);
                parts.add(n+"/"+e.getValue()+" "+(choice.usesHoe(e.getKey())?"Any hoe (-1 use)":
                    choice.acceptsTrunk(e.getKey())?"Any trunk":itemName(e.getKey())));
            }
            for(int i=0;i<parts.size();i+=2) lines.add(String.join("    ",parts.subList(i,Math.min(i+2,parts.size()))));
            if(choice.masterOnly()) lines.add("Requires a Master Infusion Crystal");
            else if(choice.special().equals("crystal")) lines.add("Also requires an Infusion Crystal");
            if(!Grafts.allowed(choice,station.awake())) lines.add("Install the Awakening Core");
        }
        v.text("#Choice",desc);
        for(int i=0;i<5;i++) v.text("#Cost"+i,i<lines.size()?lines.get(i):"");
        showLive(v);
    }
    @Override protected void showLive(View v) {
        var power=BlockEntities.get(Power.type,world,x,y,z);
        if(station.powered()) v.text("#FuelLabel","FUEL   "+station.fuelLeft+" E");
        v.text("#Status",station.status+(power==null?(station.awake()?"    /    Awakened":""):
            "     "+power.getAmount()+" / "+power.getCapacity()+" E"));
    }
}
