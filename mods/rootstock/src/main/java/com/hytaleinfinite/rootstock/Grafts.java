package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import java.util.*;
import static com.hytaleinfinite.rootstock.Catalog.*;

/** All changes run on the owning world thread. Only a complete, fitted bill is committed. */
public final class Grafts {
    private Grafts() {}
    static final KeyedCodec<Integer> SPELL_LEVEL=new KeyedCodec<>("RootstockSpellLevel",Codec.INTEGER);
    static final KeyedCodec<String> SOCKETS=new KeyedCodec<>("RootstockSockets",Codec.STRING);
    static final KeyedCodec<String> MAGIC=new KeyedCodec<>("RootstockEnchantments",Codec.STRING);
    static final KeyedCodec<String> CHARGE=new KeyedCodec<>("RootstockCharge",Codec.STRING);

    public static String kind(ItemStack item) {
        if(ItemStack.isEmpty(item) || !item.getItemId().startsWith(PREFIX)) return "";
        String id=item.getItemId();
        if(id.endsWith("_Soulium_Dagger")) return "Dagger";
        for(String t:TIERS) {
            String prefix=PREFIX+t+"_";
            if(id.startsWith(prefix)) {
                String tool=id.substring(prefix.length());
                if(BASE.containsKey(tool)) return tool;
            }
        }
        return "";
    }
    static List<String> stored(ItemStack item, KeyedCodec<String> tag) {
        String raw=ItemStack.isEmpty(item)?null:item.getFromMetadataOrNull(tag);
        return raw==null || raw.isBlank()?List.of():List.of(raw.split(","));
    }
    public static boolean awakened(ItemContainer armor) {
        if(armor==null) return false;
        for(var part:ARMOR)
            if(amount(armor,"Rootstock_Awakened_Supremium_"+part)!=1) return false;
        return true;
    }

    /** Worn potion effects and named health modifiers replace lower ranks. Enchantments can add. */
    public static int worn(ItemContainer items,String family) {
        if(items==null) return 0;
        boolean strongest=switch(family) {
            case "Health_Boost","Absorption","Luck","Haste","Strength","Jump_Boost" -> true;
            default -> false;
        };
        int amount=0;
        for(short slot=0;slot<items.getCapacity();slot++) {
            int value=rank(items.getItemStack(slot),family);
            amount=strongest?Math.max(value,amount):amount+value;
        }
        return amount;
    }

    // ToolMaterial.attackDamageBonus and each class's attack attribute, plus player base damage.
    // The Hytale parent contributes its own combo and critical damage before this ratio.
    private static final int[] MATERIAL={3,4,6,9,13,20,25};
    public static float meleeMultiplier(ItemStack held) {
        if(ItemStack.isEmpty(held) || !held.getItemId().startsWith(PREFIX)) return 1;
        String id=held.getItemId();
        String kind=kind(held);
        if(kind.isEmpty() && (id.endsWith("_Scythe") || id.endsWith("_Sickle"))) {
            int bonus=switch(id.substring(PREFIX.length(),id.lastIndexOf('_'))) {
                case "Wood","Gold" -> 0;
                case "Stone","Copper" -> 1;
                case "Iron" -> 2;
                case "Adamantite" -> 4;
                default -> 3;
            };
            return (5+bonus)/8f;
        }
        float base=switch(kind) {
            case "Sword" -> 4;
            case "Scythe","Sickle" -> 5;
            case "Axe" -> 7;
            case "Spear" -> 1;
            case "Pickaxe" -> 2;
            case "Shovel" -> 2.5f;
            case "Hoe" -> 0;
            default -> -1;
        };
        return base<0?1:(base+MATERIAL[level(id,kind)])/(base+MATERIAL[0]);
    }

    public static int strengthDamage(int rank) {
        return switch(rank) { case 1 -> 5; case 2 -> 10; case 3 -> 20; default -> 0; };
    }

    public static int rank(ItemStack item,String family) {
        if(ItemStack.isEmpty(item)) return 0;
        for (var key:stored(item,SOCKETS)) {
            if (key.equals(family)) return 1;
            if (key.startsWith(family+"_")) return switch (key.substring(family.length()+1)) {
                case "V" -> 5; case "IV" -> 4; case "III" -> 3; case "II" -> 2; default -> 1;
            };
        }
        for(var code:stored(item,MAGIC)) {
            if(code.equals(family)) return 1; // Existing single-level saves
            if(code.startsWith(family+"=")) {
                var entry=SCROLLS.get(family);
                if(entry==null) return 0;
                try { return Math.clamp(Integer.parseInt(code.substring(family.length()+1)),0,entry.tier()); }
                catch(NumberFormatException invalid) { return 0; }
            }
        }
        return 0;
    }

    static SimpleItemContainer copy(ItemContainer original) {
        var result=new SimpleItemContainer(original.getCapacity());
        Containers.copy(original,result);
        return result;
    }
    static void apply(ItemContainer from,ItemContainer to) {
        for (short i=0;i<from.getCapacity();i++) {
            var item=from.getItemStack(i);
            if (!Objects.equals(item,to.getItemStack(i))) {
                if (ItemStack.isEmpty(item)) to.removeItemStackFromSlot(i);
                else to.setItemStackForSlot(i,item,false);
            }
        }
    }
    static int amount(ItemContainer source,String id) { return amount(source,id,null); }
    static int amount(ItemContainer source,String id,Bill bill) {
        boolean logs=bill!=null && bill.anyTrunk() && id.equals("Wood_Oak_Trunk");
        int n=0;
        for (short i=0;i<source.getCapacity();i++) {
            var stack=source.getItemStack(i);
            if(bill!=null && bill.usesHoe(id)) {
                if(bill.acceptsHoe(stack)) n++;
            } else if (!ItemStack.isEmpty(stack) && (logs?bill.acceptsTrunk(stack.getItemId()):id.equals(stack.getItemId()))) n+=stack.getQuantity();
        }
        return n;
    }
    static boolean spend(ItemContainer items,String id,int n) { return spend(items,id,n,null); }
    private static boolean spend(ItemContainer items,String id,int n,Bill bill) {
        boolean logs=bill!=null && bill.anyTrunk() && id.equals("Wood_Oak_Trunk");
        if(bill!=null && bill.usesHoe(id)) {
            if(n!=1) return false;
            for(short i=0;i<items.getCapacity();i++) {
                var tool=items.getItemStack(i);
                if(!bill.acceptsHoe(tool)) continue;
                if(tool.isUnbreakable() || tool.getMaxDurability()<=0) return true;
                if(tool.getDurability()<=1) return items.removeItemStackFromSlot(i,1).succeeded();
                return items.setItemStackForSlot(i,tool.withDurability(tool.getDurability()-1),false).succeeded();
            }
            return false;
        }
        for(short i=0;n>0 && i<items.getCapacity();i++){
            var s=items.getItemStack(i);
            if (ItemStack.isEmpty(s) || Containers.holdsItems(s) || !(logs?bill.acceptsTrunk(s.getItemId()):id.equals(s.getItemId()))) continue;
            if (s.getFromMetadataOrNull(CHARGE)!=null) continue;
            int q=Math.min(n,s.getQuantity());
            if (!items.removeItemStackFromSlot(i,q).succeeded()) return false;
            n-=q;
        }
        return n==0;
    }
    static boolean catalyst(ItemContainer source) {
        if (amount(source,"Rootstock_Master_Infusion_Crystal")>0) return true;
        for(short i=0;i<source.getCapacity();i++) {
            var crystal=source.getItemStack(i);
            if (!ItemStack.isEmpty(crystal) && crystal.getItemId().equals("Rootstock_Infusion_Crystal") && crystal.getDurability()>0) {
                if (crystal.getDurability()<=1) source.removeItemStackFromSlot(i);
                else source.setItemStackForSlot(i,crystal.withDurability(crystal.getDurability()-1));
                return true;
            }
        }
        return false;
    }
    static boolean insert(ItemContainer to,ItemStack item) {
        return ContainerPort.of(to).insert(item,false)==item.getQuantity();
    }
    static boolean allowed(Bill bill,boolean awake) {
        return bill!=null && bill.tier()<= (awake?6:5);
    }
    // The engine exposes arbitrary third-party metadata only through the BSON accessor.
    @SuppressWarnings("deprecation")
    static ItemStack grow(ItemStack base,String id) {
        ItemStack result=new ItemStack(id);
        if (base.getMetadata()!=null) result=result.withMetadata(base.getMetadata().clone());
        if (base.getMaxDurability()>0 && result.getMaxDurability()>0) {
            int rank=rank(base,"Unbreaking");
            if(rank>0) result=result.withMaxDurability(result.getMaxDurability()*(rank+1));
            result=result.withDurability(result.getMaxDurability()*Math.clamp(base.getDurability()/base.getMaxDurability(),0,1));
        }
        return result;
    }
    static Map<String,Integer> cost(Bill bill,int paid) {
        var cost=new LinkedHashMap<>(bill.inputs());
        if (!bill.page().equals("Gear")) return cost;
        String name=bill.special();
        cost.remove(bill.tier()==6?PREFIX+"Supremium_"+name:BASE.get(name));
        if (paid>0 && bill.tier()<6) {
            // The bill is cumulative from the base item. Credit only completed steps.
            for(String part:List.of("Rootstock_Prosperity_Ingot","Rootstock_Prosperity_Gemstone","Rootstock_Mystical_Fertilizer"))
                cost.computeIfPresent(part,(id,total)->total/bill.tier()*(bill.tier()-paid));
            for(int i=0;i<paid;i++) cost.remove(PREFIX+TIERS.get(i)+"_Essence");
        }
        return cost;
    }
    static int sourceTier(ItemStack item,String name) {
        if (ItemStack.isEmpty(item) || Containers.holdsItems(item)) return -1;
        String id=item.getItemId();
        if (id.equals(BASE.get(name))) return 0;
        int paid=level(id,name);
        return paid==0 ? -1 : paid;
    }
    static boolean upgradeable(int paid,int target) {
        return paid>=0 && paid<target && (target!=6 || paid==5);
    }
    static short find(ItemContainer from,Bill bill) {
        short chosen=-1;
        int best=-1;
        for(short i=0;i<from.getCapacity();i++) {
            var item=from.getItemStack(i);
            int paid=sourceTier(item,bill.special());
            if (upgradeable(paid,bill.tier()) && paid>best) { best=paid; chosen=i; }
        }
        return chosen;
    }
    private static boolean pay(ItemContainer trial,Map<String,Integer> costs) {
        for (var e:costs.entrySet()) if (!spend(trial,e.getKey(),e.getValue())) return false;
        return true;
    }
    private static boolean once(ItemContainer in,ItemContainer out,Bill bill) {
        if (bill.spawns()||bill.soulUnits()>0) return false;
        ItemStack product=bill.result();
        if(bill.emptiesJar()) {
            if(in==out) return false;
            short slot=Souls.singleJar(in);
            return slot>=0 && bill.acceptsJar(in.getItemStack(slot)) &&
                in.removeItemStackFromSlot(slot,1).succeeded() && insert(out,product);
        }
        if (bill.page().equals("Gear")) {
            short slot=find(in,bill);
            if(slot<0) return false;
            var old=in.getItemStack(slot);
            int paid=sourceTier(old,bill.special());
            product=grow(old,bill.output());
            in.removeItemStackFromSlot(slot,1);
            if(!pay(in,cost(bill,paid))) return false;
        } else if (bill.special().equals("dagger") || bill.special().equals("smith")) {
            String base=bill.special().equals("smith")?bill.output().replace("_Adamantite_","_Diamond_"):
                bill.output().equals("Rootstock_Soulium_Dagger")?"Weapon_Sword_Iron":"Rootstock_Soulium_Dagger";
            var costs=new LinkedHashMap<>(bill.inputs());
            if(!Integer.valueOf(1).equals(costs.remove(base))) return false;
            short slot=0;
            for(;slot<in.getCapacity();slot++) {
                var old=in.getItemStack(slot);
                if(ItemStack.isEmpty(old) || !base.equals(old.getItemId()) || old.getQuantity()!=1 ||
                    Containers.holdsItems(old) || old.getFromMetadataOrNull(CHARGE)!=null) continue;
                product=grow(old,bill.output());
                if(!in.removeItemStackFromSlot(slot,1).succeeded()) return false;
                break;
            }
            if(slot==in.getCapacity() || !pay(in,costs)) return false;
        } else {
            if (bill.masterOnly()) {
                if(amount(in,"Rootstock_Master_Infusion_Crystal")==0) return false;
            } else if (bill.special().equals("crystal") && !catalyst(in)) return false;
            for(var cost:bill.inputs().entrySet()) if(!spend(in,cost.getKey(),cost.getValue(),bill)) return false;
        }
        if (!insert(out,product)) return false;
        if(bill.special().equals("empty_canister")) {
            for(var entry:bill.inputs().entrySet()) if(entry.getKey().startsWith("Infinite_Canister_"))
                for(int i=0;i<entry.getValue();i++) if(!insert(out,new ItemStack("Infinite_Canister"))) return false;
        }
        return true;
    }

    /** Crafts up to the requested count. The first failed operation leaves the preceding batch intact. */
    public static int craft(ItemContainer input,ItemContainer output,Bill bill,int limit,boolean awake,boolean simulate) {
        if (!allowed(bill,awake) || limit<=0) return 0;
        int done=0;
        for(;done<Math.min(512,limit);done++) {
            var trial=copy(input);
            var result=input==output ? trial : copy(output);
            if (!once(trial,result,bill)) break;
            if(simulate) return 1;
            apply(trial,input);
            if(input!=output) apply(result,output);
        }
        return done;
    }

    /** Pay all four bills before changing a worn slot. Unrelated armor is never replaced. */
    public static int set(ItemContainer wallet,ItemContainer equipped,int tier,boolean awake,boolean simulate) {
        if (tier<1 || tier>6 || tier==6 && !awake) return 0;
        var paid=copy(wallet);
        var next=copy(equipped);
        int changes=0;
        for (short i=0;i<next.getCapacity();i++) {
            ItemStack old=next.getItemStack(i);
            for(String name:ARMOR) {
                int previous=sourceTier(old,name);
                if (previous<0 || previous>=tier) continue;
                if(!upgradeable(previous,tier)) return 0;
                Bill bill=page("Gear").stream().filter(v->v.special().equals(name)&&v.tier()==tier).findFirst().orElse(null);
                if (bill==null || !pay(paid,cost(bill,previous))) return 0;
                next.setItemStackForSlot(i,grow(old,bill.output()),false);
                changes++;
                break;
            }
        }
        if (changes>0 && !simulate) { apply(paid,wallet); apply(next,equipped); }
        return changes;
    }

    private static final List<Set<String>> EXCLUSIVE=List.of(
        Set.of("Protection","Blast_Protection","Projectile_Protection","Fire_Protection"),
        Set.of("Sharpness","Bane_Of_Arthropods","Smite","Breach","Density"),
        Set.of("Silk_Touch","Fortune"),Set.of("Frost_Walker","Depth_Strider"),
        Set.of("Riptide","Loyalty"),Set.of("Riptide","Channeling"),
        Set.of("Infinity","Mending"),Set.of("Piercing","Multishot"));
    static String equipment(ItemStack stack) {
        String type=kind(stack);
        if(!type.isEmpty() || ItemStack.isEmpty(stack)) return type;
        String id=stack.getItemId();
        if(id.startsWith("Armor_")) {
            for(var slot:Map.of("_Head","Helm","_Chest","Cuirass","_Hands","Gauntlets","_Legs","Greaves").entrySet())
                if(id.endsWith(slot.getKey())) return slot.getValue();
        }
        for(var entry:BASE.entrySet()) {
            String base=entry.getValue();
            if(!base.startsWith(PREFIX) && !base.startsWith("Armor_") &&
                    id.startsWith(base.substring(0,base.lastIndexOf('_')+1))) return entry.getKey();
        }
        if(id.startsWith("Weapon_Axe_")) return "Axe";
        if(id.startsWith("Weapon_Daggers_")) return "Dagger";
        if(id.startsWith("Weapon_Shortbow_") || id.startsWith("Weapon_Longbow_")) return "Bow";
        return "";
    }
    static String spell(Bill bill) {
        if(bill==null || !bill.page().equals("Enchanter") || !bill.special().equals("spell")) return "";
        return bill.output().substring(PREFIX.length(),bill.output().length()-"_Scroll".length());
    }
    public static int limit(Bill bill) {
        var definition=SCROLLS.get(spell(bill));
        return definition==null?0:definition.tier();
    }
    // These use RootstockRank or RootstockVolley in the weapon's own attack sequence.
    private static final Set<String> WEAPON_ACTIONS=Set.of("Infinity","Multishot","Quick_Charge","Loyalty","Riptide","Lunge");
    // Check the actual held item as well as its equipment slot. An old save may still have
    // a spell on an unsupported weapon, so the drop handlers use this rule too.
    static boolean supportsSoulSpell(ItemStack gear,String key) {
        var spec=SCROLLS.get(key);
        String type=kind(gear);
        return !type.isEmpty() && spec!=null && spec.fits(type);
    }
    static String incompatible(ItemStack gear,String key,int level) {
        var scroll=SCROLLS.get(key);
        String type=equipment(gear);
        if(scroll==null || type.isEmpty() || !scroll.fits(type) || gear.getQuantity()!=1 || Containers.holdsItems(gear))
            return "Incompatible equipment";
        if(key.equals("Soul_Siphoning") && !supportsSoulSpell(gear,key)) return "Requires a Soulium Dagger";
        if(key.equals("Mystical_Enlightenment") && !supportsSoulSpell(gear,key)) return "Requires a tiered Rootstock weapon";
        if(WEAPON_ACTIONS.contains(key) && kind(gear).isEmpty()) return "Requires a Rootstock "+title(type);
        if((key.equals("Unbreaking") || key.equals("Mending")) && gear.getMaxDurability()<=0) return "Already unbreakable";
        for(var group:EXCLUSIVE) if(group.contains(key))
            for(String other:group) if(!key.equals(other) && rank(gear,other)>0) return "Conflicts with "+title(other);
        if(level<=rank(gear,key) || level>scroll.tier()) return "Check enchantment level";
        return null;
    }
    private static ItemStack writeSpell(ItemStack gear,String key,int level) {
        if(key.equals("Unbreaking")) {
            double factor=(level+1.0)/(rank(gear,key)+1);
            gear=gear.withMaxDurability(gear.getMaxDurability()*factor).withDurability(gear.getDurability()*factor);
        }
        var list=new ArrayList<>(stored(gear,MAGIC));
        list.removeIf(code->code.equals(key) || code.startsWith(key+"="));
        list.add(key+"="+level);
        return gear.withMetadata(MAGIC,String.join(",",list));
    }
    static Map<String,Integer> spellCost(Bill bill,int level,boolean direct) {
        var cost=new LinkedHashMap<String,Integer>();
        bill.inputs().forEach((item,q)->{
            if(!item.equals("Rootstock_Blank_Book")) cost.put(item,Math.multiplyExact(level,q));
            else if(!direct) cost.put(item,1);
        });
        return cost;
    }
    /** The target must have been placed explicitly. A book is charged once, catalysts per level. */
    public static boolean enchant(ItemContainer in,ItemContainer out,ItemContainer target,Bill bill,int level,boolean simulate) {
        if(level<1 || level>limit(bill) || target==in || target==out || target.getCapacity()!=1) return false;
        var gear=target.getItemStack((short)0);
        boolean direct=!ItemStack.isEmpty(gear);
        String key=spell(bill);
        if(direct && incompatible(gear,key,level)!=null) return false;
        var paid=copy(in);
        var result=in==out?paid:copy(out);
        if(!pay(paid,spellCost(bill,level,direct))) return false;
        ItemStack product=direct?writeSpell(gear,key,level):bill.result(level);
        if(!insert(result,product)) return false;
        if(!simulate) {
            if(direct && !target.removeItemStackFromSlot((short)0,1).succeeded()) return false;
            apply(paid,in);
            if(in!=out) apply(result,out);
        }
        return true;
    }
    public static String tinker(ItemContainer in,ItemContainer out,boolean remove) {
        var trial=copy(in);
        var result=copy(out);
        ItemStack gear=trial.getItemStack((short)0);
        String kind=equipment(gear);
        if (kind.isEmpty()) return "Put equipment in the first slot";
        int grade=level(gear.getItemId(),kind);
        var tag=SOCKETS;
        var list=new ArrayList<>(stored(gear,tag));
        if(remove) {
            if(list.isEmpty()) return "No augment to remove";
            String key=list.removeLast();
            if(!insert(result,new ItemStack(PREFIX+key+"_Augment"))) return "Empty the output first";
            gear=ToolAim.reset(gear);
        } else {
            ItemStack stone=trial.getItemStack((short)1);
            if (ItemStack.isEmpty(stone)) return "Put an augment or scroll in the second slot";
            String id=stone.getItemId();
            String key=id.replaceFirst("^Rootstock_","").replaceFirst("_(Augment|Scroll)$","");
            if(id.endsWith("_Scroll") && page("Enchanter").stream().anyMatch(b->b.output().equals(id))) {
                if(!id.equals(PREFIX+key+"_Scroll")) return "Incompatible scroll";
                Integer storedLevel=stone.getFromMetadataOrNull(SPELL_LEVEL);
                int level=storedLevel==null?rank(gear,key)+1:storedLevel;
                var error=incompatible(gear,key,level);
                if(error!=null) return error;
                gear=writeSpell(gear,key,level);
                trial.removeItemStackFromSlot((short)1,1);
                trial.setItemStackForSlot((short)0,gear,false);
                apply(trial,in);
                return "Installed";
            } else {
                Augment spec=AUGMENTS.get(key);
                if(spec==null || !id.equals(PREFIX+key+"_Augment") || !spec.fits(kind)) return "Incompatible augment";
                if(spec.tier()>grade) return "Requires "+TIERS.get(spec.tier()-1);
                if(list.size()>=(grade==6?2:1)) return "No open socket";
                if(rank(gear,key.replaceFirst("_(I|II|III|IV|V)$",""))>0) return "Already installed";
            }
            list.add(key);
            trial.removeItemStackFromSlot((short)1,1);
        }
        trial.setItemStackForSlot((short)0,gear.withMetadata(tag,String.join(",",list)),false);
        apply(trial,in); apply(result,out);
        return remove?"Augment recovered":"Installed";
    }
}
