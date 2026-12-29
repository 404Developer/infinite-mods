package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** Parallel, isolated workshops. Each CPU has exactly its own pattern, power
 * source and chest, and can only complete with receipts from its own machine. */
record LatticeOrderLibraryTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final List<String> LINE=List.of("Pattern_Terminal","Creative_Energy_Cell","Cell_Chest",
        "Crafting_Storage_1K","Assembler","Pattern_Provider");
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice production • "+label); }

    void run(Runnable done) {
        var assembly=CraftingRecipe.getAssetMap().getAssetMap().values().stream()
            .filter(r->r.getId().startsWith("Lattice_") && r.getPrimaryOutput()!=null
                && r.getPrimaryOutput().getItemId()!=null && r.getPrimaryOutput().getItemId().startsWith("Lattice_")
                && r.getBenchRequirement()[0].type!=BenchType.Processing)
            .sorted(Comparator.comparing(CraftingRecipe::getId)).toList();
        var lanes=new ArrayList<Lane>();
        var finishes=Crafting.facadeRecipes();
        var all=new ArrayList<>(assembly);
        all.addAll(finishes);
        group(lanes,all,12,"");
        group(lanes,MachineRecipes.of("Lattice_Inscriber"),5,"Inscriber");
        group(lanes,MachineRecipes.of("Lattice_Charger"),1,"Charger");
        for (var line:lanes) line.build();
        test.when(()->lanes.stream().allMatch(l->l.finished),150*world.getTps(),()->{
            int count=lanes.stream().mapToInt(l->l.completed).sum();
            check(count==783+finishes.size(),"completed 783 production orders and "+finishes.size()+" wall batches, received "+count);
            done.run();
        });
    }

    private void group(List<Lane> lanes,List<CraftingRecipe> list,int size,String station) {
        for (int i=0;i<size;i++) {
            var recipes=new ArrayList<CraftingRecipe>();
            for (int j=i;j<list.size();j+=size) recipes.add(list.get(j));
            lanes.add(new Lane(lanes.size(),recipes,station));
        }
    }

    private final class Lane {
        final int a,b;
        final List<CraftingRecipe> recipes;
        final String station;
        int completed;
        boolean finished;

        Lane(int number,List<CraftingRecipe> recipes,String station) {
            a=x+10*(number%3);
            b=z+3*(number/3);
            this.recipes=recipes;
            this.station=station;
        }

        private Device at(int i) { return Device.at(world,a+i,y,b); }
        private ItemPort stock() { return at(2).port(UP); }

        private void build() {
            for (int i=0;i<LINE.size();i++) test.place(a+i,y,b,"Lattice_"+LINE.get(i),UP);
            if (!station.isEmpty()) {
                test.place(a+6,y,b,"Lattice_"+station,UP);
                // A directional provider hands off items but isolates power.
                test.place(a+7,y,b,"Lattice_Creative_Energy_Cell",UP);
            }
            test.later(24,()->{
                for (int i=0;i<LINE.size()+(station.isEmpty() ? 0 : 1);i++) {
                    if (at(i)==null || !at(i).online()) { fail("offline at "+i); return; }
                }
                at(2).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
                at(2).changed();
                at(2).configure(EAST,null,0,0);
                at(5).configure(EAST,null,6,0);
                test.later(10,()->{
                    if (!station.isEmpty() && (!at(6).online() || at(6).network()==at(5).network())) {
                        fail("the machine needs its own powered grid");
                        return;
                    }
                    queue();
                });
            });
        }

        private void fail(String reason) {
            check(false,recipes.get(completed).getId()+" "+reason);
            finished=true;
        }

        private void queue() {
            var r=recipes.get(completed);
            var writer=at(0);
            var provider=at(5);
            writer.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
            if (!Crafting.encode(writer,r.getId())
                    || Containers.move(writer.result(),SLOT,provider.bays(),SLOT,1)!=1) { fail("encoding"); return; }
            writer.changed();
            provider.changed();
            var tooling=new ArrayList<ItemStack>();
            for (var q:MachineRecipes.ingredients(r)) {
                var item=new ItemStack(q.getItemId(),q.getQuantity());
                boolean die=station.equals("Inscriber") && q.getItemId().endsWith("_Press");
                if (die) tooling.add(item);
                var target=die ? at(6).port(UP) : stock();
                if (target.insert(item,false)!=item.getQuantity()) { fail("load "+q.getItemId()); return; }
            }
            String result=Crafting.request(writer,r.getId(),1);
            if (!result.startsWith("Queued")) { fail("request "+result); return; }
            var expected=MachineRecipes.possible(r).getFirst();
            test.when(()->at(3).pending()==0 && expected.equals(stock().extract(1000,expected::isStackableWith,true))
                    && (station.isEmpty() || at(6).pressStroke()==0),(station.equals("Charger") ? 70 : 12)*world.getTps(),()->{
                var output=stock().extract(1000,expected::isStackableWith,false);
                if (at(3).pending()!=0 || !expected.equals(output) || !ItemStack.isEmpty(stock().extract(1,s->true,true))) {
                    fail("wrong result, "+at(3).status()+" received "+output+
                        (station.isEmpty() ? "" : " at "+at(6).processingSteps()+" "+at(6).networkStatus()));
                    return;
                }
                if (!station.isEmpty()) {
                    if (!Containers.stacks(at(6).bays()).equals(tooling) || !at(6).result().isEmpty()
                            || at(6).processingSteps()!=0 || at(6).pressStroke()!=0) { fail("unexpected machine contents"); return; }
                    at(6).bays().clear();
                    at(6).changed();
                }
                provider.bays().clear();
                provider.changed();
                check(true,"fulfilled "+r.getId()+" -> "+expected.getItemId()+" x"+expected.getQuantity());
                if (++completed==recipes.size()) finished=true;
                else test.later(1,this::queue);
            });
        }
    }
}
