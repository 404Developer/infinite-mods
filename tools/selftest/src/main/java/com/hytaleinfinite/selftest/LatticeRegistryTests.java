package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.UP;

/** After the Adventure starter and Workbench trials, check native registrations
 * and run the remaining machine bills on a separate raised test platform. */
record LatticeRegistryTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String detail) { return test.expect(ok,"Lattice registry • "+detail); }

    void run(Runnable done) {
        var ids=Item.getAssetMap().getAssetMap().entrySet().stream()
            .filter(e->e.getKey().startsWith("Lattice_") && !e.getValue().isState() && !e.getValue().isVariant())
            .map(java.util.Map.Entry::getKey).sorted().toList();
        var blocks=new ArrayList<String>();
        for (var id:ids) {
            var stack=new ItemStack(id);
            var asset=stack.getItem();
            var copy=ItemStack.CODEC.decode(ItemStack.CODEC.encode(stack,new ExtraInfo()),new ExtraInfo());
            check(asset!=Item.UNKNOWN && asset.getMaxStack()>0 && stack.isValid() && stack.equals(copy)
                && ("lattice.items."+id+".name").equals(asset.getTranslationKey())
                && ("lattice.items."+id+".description").equals(asset.getDescriptionTranslationKey())
                && asset.getIcon()!=null && asset.getIcon().endsWith("/"+id+".png"),"item "+id);
            if (asset.hasBlockType()) blocks.add(id);
        }
        check(blocks.stream().allMatch(id->new ItemStack(id).getItem().getMaxStack()>=64),
            "a full stack of every network block fits in a slot");
        var bank=com.hytaleinfinite.api.energy.ItemEnergy.with(new ItemStack("Lattice_Energy_Cell"),700,200000);
        var packed=bank.withQuantity(64);
        var restored=ItemStack.CODEC.decode(ItemStack.CODEC.encode(packed,new ExtraInfo()),new ExtraInfo());
        check(packed.equals(restored) && bank.isStackableWith(restored)
            && !restored.isStackableWith(com.hytaleinfinite.api.energy.ItemEnergy.with(bank,800,200000))
            && !restored.isStackableWith(new ItemStack("Lattice_Energy_Cell"))
            && com.hytaleinfinite.api.energy.Rechargeable.find(restored)==null
            && com.hytaleinfinite.api.energy.Rechargeable.find(restored.withQuantity(1)).stored()==700,
            "stored charge stacks only by equal value and a Charger accepts one unit at a time");
        var dyes=ids.stream().filter(id->id.startsWith("Lattice_Paintball_")).toList();
        check(dyes.size()==16 && dyes.stream().allMatch(id->ids.contains(id.replace("Lattice_Paintball_","Lattice_Memory_Card_"))),
            "every palette colour has its own Memory Card");
        if (!check(ids.size()==391 && blocks.size()==214,ids.size()+" items and "+blocks.size()+" placeable blocks")) {
            done.run();
            return;
        }
        // The 80 tinted placements use shared cable states and get a
        // dedicated join, colour change and harvest test below.
        blocks.removeIf(LatticeCableDyeTests::dyed);
        if (!check(blocks.size()==134,blocks.size()+" base blocks and 80 tinted variants")) {
            done.run();
            return;
        }
        for (int i=0;i<blocks.size();i++) {
            int a=x+2*(i%15),b=z+2*(i/15);
            test.place(a,y-1,b,"Rock_Stone",UP);
            // Exposed paint washes away in rain. Keep this placement dry
            // so the support check is independent of world weather.
            if (blocks.get(i).equals("Lattice_Paint")) test.place(a,y+2,b,"Rock_Stone",UP);
            test.place(a,y,b,blocks.get(i),UP);
        }
        var stations=List.of("Lattice_Charger","Lattice_Inscriber");
        var recipes=stations.stream().flatMap(s->MachineRecipes.of(s).stream())
            .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
        for (int i=0;i<recipes.size();i++) {
            var station=recipes.get(i).getBenchRequirement()[0].id;
            test.place(stationX(i),y,stationZ(i),station,UP);
            test.place(stationX(i),y,stationZ(i)-1,"Lattice_Creative_Energy_Cell",UP);
        }
        test.later(25,()->{
            int devices=0;
            for (int i=0;i<blocks.size();i++) {
                int a=x+2*(i%15),b=z+2*(i/15);
                var block=Blocks.withoutState(Blocks.type(world,a,y,b));
                var d=Device.at(world,a,y,b);
                if (d!=null) devices++;
                var id=blocks.get(i);
                check(block!=null && id.equals(block.getId()) && (d==null || id.equals("Lattice_"+d.kind())),
                    "block "+id+(d==null ? "" : " device"));
            }
            check(devices==71,"live device count "+devices);
            int paint=blocks.indexOf("Lattice_Paint");
            int px=x+2*(paint%15),pz=z+2*(paint/15);
            test.place(px,y-1,pz,"Empty",UP);
            for (int i=0;i<recipes.size();i++) feed(i,recipes.get(i));
            test.later(7*world.getTps(),()->{
                check(Blocks.type(world,px,y,pz)==com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.EMPTY,
                    "a sheltered mark disappears when its backing is removed");
                // Press cycles have a fixed duration. A charged recipe instead
                // rolls once every ten ticks and can still be waiting at seven seconds.
                var chargers=new ArrayList<Integer>();
                for (int i=0;i<recipes.size();i++) {
                    if ("Lattice_Charger".equals(recipes.get(i).getBenchRequirement()[0].id)) chargers.add(i);
                    else verify(i,recipes.get(i));
                }
                test.when(()->chargers.stream().allMatch(i->{
                    var charger=station(i);
                    return charger!=null && !charger.result().isEmpty();
                }),70*world.getTps(),()->{
                    for (int i:chargers) verify(i,recipes.get(i));
                    new LatticeCableDyeTests(test,world,x,y-20,z).run(done);
                });
            });
        });
    }

    private int stationX(int i) { return x+2*(i%15); }
    private int stationZ(int i) { return z+20+3*(i/15); }
    private Device station(int index) { return Device.at(world,stationX(index),y,stationZ(index)); }

    private void feed(int index,CraftingRecipe r) {
        var d=station(index);
        boolean accepted=d!=null && d.online();
        if (accepted) for (var q:MachineRecipes.ingredients(r)) {
            var input="Metal_Iron".equals(q.getItemId()) ? compactIron(r.getId()) : new ItemStack(q.getItemId(),q.getQuantity());
            accepted &= !ItemStack.isEmpty(input) && d.port(UP).insert(input,false)==input.getQuantity();
        }
        check(accepted,"machine inputs "+r.getId());
    }

    private ItemStack compactIron(String destination) {
        var basin=new Basin();
        var mix=Mixes.compacting().stream()
            .filter(m->"Kinetic_Compacting_Metal_Iron".equals(m.recipe().getId())).findFirst().orElseThrow();
        var bars=new ItemStack("Ingredient_Bar_Iron",3);
        boolean ready=basin.insert(bars,false)==3 && !Mixes.make(mix,basin,mix.heat())
            && basin.insert(bars.withQuantity(1),false)==1 && Mixes.make(mix,basin,mix.heat());
        var block=basin.port(UP.opposite()).outputsOnly().extract(10,s->true,false);
        check(ready && new ItemStack("Metal_Iron").equals(block) && basin.contents().isEmpty(),
            "four bars through the Kinetic basin for "+destination);
        return block;
    }

    private void verify(int index,CraftingRecipe r) {
        var expected=MachineRecipes.ingredients(r).stream().filter(q->q.getItemId().endsWith("_Press"))
            .map(q->new ItemStack(q.getItemId(),q.getQuantity())).toList();
        var d=station(index);
        boolean correct=d!=null && d.processingSteps()==0 && d.pressStroke()==0
            && Containers.stacks(d.bays()).equals(expected)
            && Containers.stacks(d.result()).equals(MachineRecipes.possible(r));
        String label="machine output "+r.getId()+" -> "+r.getPrimaryOutput().getItemId();
        check(correct,correct ? label : label+(d==null ? " (missing station)"
            : " ("+d.status()+", inputs "+Containers.stacks(d.bays())+", outputs "+Containers.stacks(d.result())+")"));
    }
}
