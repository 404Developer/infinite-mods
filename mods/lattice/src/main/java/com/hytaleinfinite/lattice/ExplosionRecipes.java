package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.item.PickupItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.Config;
import com.hytaleinfinite.api.item.DroppedItems;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3d;

/** One recipe application per blast contact. The first ingredient is the
 * struck item. Repeated IDs consume that many units across nearby stacks. */
final class ExplosionRecipes {
    private static final String PAIR="Lattice_Entangled_Singularity";
    private static final class Entry {
        String[] inputs;
        String output;
        int quantity=1;
        Entry() {}
        Entry(String catalyst) {
            inputs=new String[]{"Lattice_Singularity",catalyst};
            output=PAIR;
            quantity=2;
        }
    }
    private static final BuilderCodec<Entry> ENTRY=BuilderCodec.builder(Entry.class,Entry::new)
        .append(new KeyedCodec<>("Inputs",Codec.STRING_ARRAY),(r,v)->r.inputs=v,r->r.inputs).add()
        .append(new KeyedCodec<>("Output",Codec.STRING),(r,v)->r.output=v,r->r.output).add()
        .append(new KeyedCodec<>("Quantity",Codec.INTEGER),(r,v)->r.quantity=v,r->r.quantity).add().build();
    static final BuilderCodec<ExplosionRecipes> CODEC=BuilderCodec.builder(ExplosionRecipes.class,ExplosionRecipes::new)
        .append(new KeyedCodec<>("Recipes",new ArrayCodec<>(ENTRY,Entry[]::new)),(r,v)->r.rows=v,r->r.rows).add().build();

    record Recipe(String trigger,Map<String,Integer> costs,String output,int quantity) {}
    private Entry[] rows={new Entry("Lattice_Rift_Dust"),new Entry("Lattice_Phase_Pearl")};
    private static volatile List<Recipe> rules=List.of();

    static List<Recipe> recipes() { return rules; }
    static boolean triggers(String id) {
        for (var recipe:rules) if (recipe.trigger.equals(id)) return true;
        return false;
    }

    static void load(Config<ExplosionRecipes> config) {
        var next=new ArrayList<Recipe>();
        for (var row:config.get().rows) {
            if (row==null || row.inputs==null || row.inputs.length<1 || row.inputs.length>64
                    || row.output==null || row.output.isBlank() || row.quantity<1 || row.quantity>100
                    || PAIR.equals(row.output) && row.quantity!=2)
                throw new IllegalArgumentException("Invalid Lattice explosion recipe");
            var costs=new LinkedHashMap<String,Integer>();
            for (String id:row.inputs) {
                if (id==null || id.isBlank()) throw new IllegalArgumentException("Missing explosion ingredient");
                costs.merge(id,1,Integer::sum);
            }
            String trigger=row.inputs[0];
            for (var recipe:next) if (trigger.equals(recipe.trigger) && costs.equals(recipe.costs))
                throw new IllegalArgumentException("Duplicate explosion recipe for "+trigger);
            next.add(new Recipe(trigger,Collections.unmodifiableMap(costs),row.output,row.quantity));
        }
        rules=List.copyOf(next);
        config.save().join();
    }

    static boolean react(World world,Vector3d centre,Ref<EntityStore> hit) {
        if (rules.isEmpty()) return false;
        var store=world.getEntityStore().getStore();
        var drops=new ArrayList<WaterReactions.Drop>();
        var seen=new HashSet<Ref<EntityStore>>();
        var found=new LinkedHashMap<String,Long>();
        for (var ref:DroppedItems.within(world,new Vector3d(centre).sub(2,2,2),new Vector3d(centre).add(2,2,2))) {
            if (!ref.isValid() || !seen.add(ref) || store.getComponent(ref,PreventPickup.getComponentType())!=null
                    || store.getComponent(ref,PickupItemComponent.getComponentType())!=null) continue;
            var drop=WaterReactions.Drop.read(ref);
            if (drop==null) continue;
            if (ref.equals(hit)) drops.addFirst(drop);
            else drops.add(drop);
            found.merge(drop.stack().getItemId(),(long)drop.stack().getQuantity(),Long::sum);
        }
        if (hit!=null && (drops.isEmpty() || !hit.equals(drops.getFirst().ref()))) return false;
        outer: for (var recipe:rules) {
            if (hit!=null && !recipe.trigger.equals(drops.getFirst().stack().getItemId())) continue;
            for (var e:recipe.costs.entrySet()) if (found.getOrDefault(e.getKey(),0L)<e.getValue()) continue outer;
            if (com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAsset(recipe.output)==null) continue;
            // Stage the complete output first. A failed spawn leaves all inputs intact.
            var product=PAIR.equals(recipe.output) ? Quantum.token() : new ItemStack(recipe.output);
            int limit=PAIR.equals(recipe.output) ? 1 : product.getItem().getMaxStack();
            if (!product.isValid() || limit<1) continue;
            var made=new ArrayList<Ref<EntityStore>>();
            for (int n=recipe.quantity;n>0;n-=limit) {
                var speed=new Vector3d(made.size()%2==0 ? -.6 : .6,.5,0);
                var spawned=DroppedItems.spawn(world,new Vector3d(centre),speed,product.withQuantity(Math.min(n,limit)));
                if (spawned==null) {
                    for (var ref:made) if (ref.isValid()) store.removeEntity(ref,RemoveReason.REMOVE);
                    return false;
                }
                made.add(spawned);
            }
            var unpaid=new LinkedHashMap<>(recipe.costs);
            for (var drop:drops) {
                var id=drop.stack().getItemId();
                int remaining=unpaid.getOrDefault(id,0);
                if (remaining<=0) continue;
                int n=Math.min(drop.stack().getQuantity(),remaining);
                drop.spend(n);
                unpaid.put(id,remaining-n);
            }
            return true;
        }
        return false;
    }
}
