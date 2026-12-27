package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.*;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.Containers;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import static com.hytaleinfinite.rootstock.Catalog.*;

/** One soul = 20 units, so both specializations and siphoning use exact integer arithmetic. */
public final class Souls extends DeathSystems.OnDeathSystem {
    private static final String JAR="Rootstock_Soul_Jar";
    private static final Set<String> BOSSES=Set.of("Dragon_Fire","Dungeon_Feastmaster_Boss",
        "Goblin_Gobliterator_Phase3","Goblin_Gobliterator_Phase3_HM","Bear_Voidtaken");
    private static final Set<String> PASSIVE=Set.of("Pig","Chicken","Cow","Sheep","Jellyfish","Fish","Frog",
        "Crab","Armadillo","Bat","Rabbit","Turtle","Squid");
    private static final Map<String,Crop> ROLES=new HashMap<>();
    static {
        for(var c:CROPS.values()) if(!c.role().isEmpty() && ROLES.putIfAbsent(c.role(),c)!=null)
            throw new IllegalStateException("Two crops share soul source "+c.role());
    }
    static Crop byJar(String output) {
        String suffix="_Soul_Jar";
        if(output.length()<=PREFIX.length()+suffix.length() || !output.startsWith(PREFIX) || !output.endsWith(suffix)) return null;
        return CROPS.get(PLANT+output.substring(PREFIX.length(),output.length()-suffix.length())+"_Block");
    }
    static boolean filledJar(ItemStack item) {
        if(ItemStack.isEmpty(item) || item.getQuantity()!=1 || Containers.holdsItems(item)) return false;
        var full=byJar(item.getItemId());
        if(full!=null) return full.souls()>0;
        if(!JAR.equals(item.getItemId())) return false;
        var charge=item.getFromMetadataOrNull(Grafts.CHARGE);
        if(charge==null || charge.indexOf('=')<1) return false;
        String kind=charge.substring(0,charge.indexOf('='));
        var crop=CROPS.get(PLANT+kind+"_Block");
        return crop!=null && crop.souls()>0 && read(item,kind)>0;
    }
    // Check the complete tray. Emptying a jar must never search the player's inventory.
    static short singleJar(ItemContainer input) {
        short found=-1;
        for(short i=0;i<input.getCapacity();i++) {
            var stack=input.getItemStack(i);
            if(ItemStack.isEmpty(stack)) continue;
            if(found>=0 || !filledJar(stack)) return -1;
            found=i;
        }
        return found;
    }
    private static Crop crop(String role) {
        Crop exact=ROLES.get(role);
        if(exact!=null) return exact;
        if(role.equals("Jellyfish_Yellow")) return CROPS.get(PLANT+"Squid_Block");
        if(Set.of("Salmon","Pufferfish","Clownfish","Bluegill","Catfish","Frostgill").contains(role))
            return CROPS.get(PLANT+"Fish_Block");
        for(String family:List.of("Spider","Skeleton","Zombie","Jellyfish","Frog","Cow","Sheep","Pig","Chicken"))
            if(role.startsWith(family+"_")) return CROPS.get(PLANT+family+"_Block");
        return null;
    }
    static int read(ItemStack stack,String kind) {
        String charge=stack.getFromMetadataOrNull(Grafts.CHARGE);
        if(charge==null || charge.isEmpty()) return 0;
        if(!charge.startsWith(kind+"=")) return -1;
        try { return Math.max(0,Integer.parseInt(charge.substring(kind.length()+1))); }
        catch(NumberFormatException invalid) { return -1; }
    }
    static int store(ItemContainer bag,String empty,String kind,String filled,int goal,int units,PlayerRef player) {
        int left=units;
        // Work on matching partially filled jars first. Never overwrite a different species.
        for(int pass=0;pass<2 && left>0;pass++) {
            for(short slot=0;slot<bag.getCapacity() && left>0;slot++) {
                var item=bag.getItemStack(slot);
                if(ItemStack.isEmpty(item) || !empty.equals(item.getItemId()) || item.getQuantity()!=1) continue;
                int n=read(item,kind);
                if(n<0 || n>=goal || (pass==0)!=(n>0)) continue;
                int add=Math.min(left,goal-n);
                int next=n+add;
                var updated=next==goal ? new ItemStack(filled) : item.withMetadata(Grafts.CHARGE,kind+"="+next);
                if(!bag.setItemStackForSlot(slot,updated,false).succeeded()) continue;
                left-=add;
                int scale=empty.equals(JAR)?20:1;
                if(player!=null) {
                    var crop=byJar(filled);
                    String label=crop==null?title(kind):crop.displayName(player.getLanguage());
                    player.sendMessage(Message.raw(label+"   "+(next/(double)scale)+" / "+goal/scale));
                }
            }
        }
        return units-left;
    }
    /** A partly charged jar stays in the input tray and can travel to another extractor. */
    public static boolean extract(GraftStation s,Bill b,boolean simulate) {
        if(!s.kind.equals("Soul_Extractor") || b.soulUnits()<=0) return false;
        var type=Souls.byJar(b.output());
        if(type==null) return false;
        var trial=Grafts.copy(s.in);
        short slot=-1;
        int charge=-1;
        for(short i=0;i<trial.getCapacity();i++) {
            var item=trial.getItemStack(i);
            if(ItemStack.isEmpty(item) || !item.getItemId().equals("Rootstock_Soul_Jar") || item.getQuantity()!=1) continue;
            int n=Souls.read(item,type.name());
            if(n>charge && n<type.souls()*20) { charge=n; slot=i; }
        }
        if(slot<0) return false;
        for(var e:b.inputs().entrySet()) if(!e.getKey().equals("Rootstock_Soul_Jar") &&
                !Grafts.spend(trial,e.getKey(),e.getValue())) return false;
        var out=Grafts.copy(s.out);
        int next=charge+b.soulUnits();
        if(next>=type.souls()*20) {
            if(!Grafts.insert(out,b.result())) return false;
            trial.removeItemStackFromSlot(slot);
        } else {
            var jar=trial.getItemStack(slot).withMetadata(Grafts.CHARGE,type.name()+"="+next);
            trial.setItemStackForSlot(slot,jar,false);
        }
        if(!simulate) { Grafts.apply(trial,s.in); Grafts.apply(out,s.out); }
        return true;
    }

    public static int capture(ItemContainer bag,String role,ItemStack weapon,PlayerRef player) {
        var crop=crop(role);
        if(crop==null || !Grafts.supportsSoulSpell(weapon,"Soul_Siphoning") || weapon.isBroken()) return 0;
        String id=weapon.getItemId();
        int siphon=Grafts.rank(weapon,"Soul_Siphoning");
        boolean bonus=id.equals(PASSIVE.contains(crop.name())?"Rootstock_Passive_Soulium_Dagger":"Rootstock_Hostile_Soulium_Dagger");
        int units=id.equals("Rootstock_Creative_Soulium_Dagger")?Integer.MAX_VALUE:(bonus?30:20)*(10+siphon)/10;
        return store(bag,JAR,crop.name(),crop.jar(),crop.souls()*20,units,player);
    }
    /** Roll ordinary materials only. Gear, containers and the independent Inferium roll are excluded. */
    public static List<ItemStack> extraLoot(Iterable<ItemStack> rolls,int rank,java.util.random.RandomGenerator random) {
        var extra=new ArrayList<ItemStack>();
        if(rank<=0) return extra;
        var seen=new HashSet<String>();
        for(var stack:rolls) {
            if(ItemStack.isEmpty(stack) || !stack.isValid() || stack.getItem()==null ||
               stack.getItem().getMaxStack()<=1 || stack.getMaxDurability()>0 || Containers.holdsItems(stack) ||
               stack.getItemId().equals("Rootstock_Inferium_Essence") || !seen.add(stack.getItemId())) continue;
            int n=random.nextInt(Math.min(rank,stack.getItem().getMaxStack())+1);
            if(n>0) extra.add(stack.withQuantity(n));
        }
        return extra;
    }
    @Override public Query<EntityStore> getQuery() {
        return Query.and(TransformComponent.getComponentType(),NPCComponent.getComponentType());
    }
    @Override public void onComponentAdded(Ref<EntityStore> ref,DeathComponent death,Store<EntityStore> store,
                                              CommandBuffer<EntityStore> commands) {
        if(death.getDeathInfo()==null || death.getDeathCause()==null) return;
        var world=store.getExternalData().getWorld();
        var p=commands.getComponent(ref,TransformComponent.getComponentType()).getPosition();
        int x=(int)Math.floor(p.x()),y=(int)Math.floor(p.y()),z=(int)Math.floor(p.z());
        var npc=commands.getComponent(ref,NPCComponent.getComponentType());
        var role=npc.getRoleName();
        if(role==null || role.isBlank() || role.startsWith("Template_")) return;
        var drops=new ArrayList<ItemStack>();
        var rng=ThreadLocalRandom.current();
        var source=death.getDeathInfo().getSource();
        var actor=source instanceof Damage.EntitySource a ? a.getRef() : null;
        var player=actor!=null && actor.isValid() && actor.getStore()==store ? commands.getComponent(actor,PlayerRef.getComponentType()):null;
        var bar=player==null?null:commands.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var weapon=bar==null || bar.getActiveSlot()<0?null:bar.getInventory().getItemStack(bar.getActiveSlot());
        int bonus=Grafts.rank(weapon,"Looting")+Combat.luck(weapon,
                player==null?null:commands.getComponent(actor,InventoryComponent.Armor.getComponentType()));
        var settings=Settings.live;
        if(rng.nextDouble()<settings.inferiumDropChance) drops.add(new ItemStack("Rootstock_Inferium_Essence"));
        if(bonus>0 && npc.getRole()!=null) {
            String table=npc.getRole().getDropListId();
            if(table!=null && !table.isBlank() && ItemDropList.getAssetMap().getAsset(table)!=null)
                drops.addAll(extraLoot(ItemModule.get().getRandomItemDrops(table),bonus,rng));
        }
        if(player!=null && BOSSES.contains(role)) {
            boolean dragon=role.equals("Dragon_Fire");
            int level=ItemStack.isEmpty(weapon)?0:level(weapon.getItemId(),Grafts.kind(weapon));
            if(level>0 && (dragon?settings.dragonDropsEssence:settings.bossDropsEssence)) drops.add(new ItemStack(PREFIX+TIERS.get(Math.min(5,level)-1)+"_Essence",rng.nextInt(1,4)+(dragon?1:0)));
            int light=Grafts.supportsSoulSpell(weapon,"Mystical_Enlightenment") ?
                Grafts.rank(weapon,"Mystical_Enlightenment"):0;
            if(light>0 && (dragon?settings.dragonDropsCognizant:settings.bossDropsCognizant)) drops.add(new ItemStack("Rootstock_Cognizant_Dust",dragon?4+light*2:3+light));
        }
        if(drops.isEmpty() && player==null) return;
        world.execute(()->{
            if(!drops.isEmpty()) DroppedItems.scatter(world,x,y,z,drops);
            if(player==null || !actor.isValid() || actor.getStore()!=store || store.getComponent(actor,PlayerRef.getComponentType())!=player) return;
            var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            capture(bag,role,weapon,player);
            int xp=BOSSES.contains(role)?120:ThreadLocalRandom.current().nextInt(5,11);
            EssenceUse.award(actor,bag,xp,player);
        });
    }
}
