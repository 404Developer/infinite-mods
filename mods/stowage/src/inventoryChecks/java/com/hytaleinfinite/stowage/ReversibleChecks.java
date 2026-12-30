package com.hytaleinfinite.stowage;

import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class ReversibleChecks {
    private ReversibleChecks() {}
    private static final String A = "Fixture_Rod", B = "Fixture_Shaft", C = "Fixture_Frame";

    private static void pair(List<ReversibleRecipes.Row> rows, String lo, String hi, int price) {
        rows.add(new ReversibleRecipes.Row(lo,price,hi,1,"Bench"));
        rows.add(new ReversibleRecipes.Row(hi,1,lo,price,"Bench"));
    }

    private static void costFilters() {
        var costs = new MaterialQuantity[]{new MaterialQuantity(A,null,null,100,null)};
        var out = new MaterialQuantity(B,null,null,1,null);
        var outputs = new MaterialQuantity[]{out};
        var benches = new BenchRequirement[]{new BenchRequirement(BenchType.Crafting,"Bench",null,1,null)};
        var rows = new ArrayList<ReversibleRecipes.Row>();
        ReversibleRecipes.collect(new CraftingRecipe(costs,out,outputs,1,benches,0,false,0),rows);
        check(rows.size()==1 && rows.getFirst().cost()==100, "Exact crafting material qualifies");
        ReversibleRecipes.collect(new CraftingRecipe(costs,out,outputs,1,benches,1f,false,0),rows);
        ReversibleRecipes.collect(new CraftingRecipe(costs,out,outputs,1,benches,0,true,0),rows);
        ReversibleRecipes.collect(new CraftingRecipe(costs,out,outputs,1,benches,0,false,2),rows);
        ReversibleRecipes.collect(new CraftingRecipe(costs,out,new MaterialQuantity[]{out,out},1,benches,0,false,0),rows);
        var weighted = new MaterialQuantity(B,null,null,1,new BsonDocument("Chance",new BsonDouble(.9)));
        ReversibleRecipes.collect(new CraftingRecipe(costs,weighted,new MaterialQuantity[]{weighted},1,benches,0,false,0),rows);
        benches[0].requiredTierLevel = 2;
        ReversibleRecipes.collect(new CraftingRecipe(costs,out,outputs,1,benches,0,false,0),rows);
        benches[0].requiredTierLevel = 1;
        benches[0].requiredAugmentTags = new String[]{"Hammer"};
        ReversibleRecipes.collect(new CraftingRecipe(costs,out,outputs,1,benches,0,false,0),rows);
        check(rows.size()==1, "Timing, knowledge, memories, by-products, chance, tiers and augments are not free");
    }

    static void run() {
        costFilters();
        var rows = new ArrayList<ReversibleRecipes.Row>();
        pair(rows,A,B,100);
        var discovered = ReversibleRecipes.resolve(rows, Map.of());
        var first = discovered.get(A);
        check(discovered.size()==2 && first==discovered.get(B) && first.weight(1)==100,
            "Exactly one chain owns both forms");
        check(ReversibleRecipes.resolve(rows.subList(0,1), Map.of()).isEmpty(), "One-way recipe is not a price");
        check(ReversibleRecipes.resolve(List.of(rows.get(0),new ReversibleRecipes.Row(B,1,A,100,"Other")),Map.of()).isEmpty(),
            "No reverse crafting at a different station");
        check(ReversibleRecipes.resolve(rows,Map.of(A,first)).isEmpty(), "Provider has precedence");
        var two = new ArrayList<>(rows);
        pair(rows,B,C,7);
        var triple = ReversibleRecipes.resolve(rows, Map.of());
        check(triple.size()==3 && triple.get(C).weight(2)==700, "Three-form chain prices multiply");
        Collections.reverse(rows);
        rows.add(rows.getFirst());
        check(triple.equals(ReversibleRecipes.resolve(rows,Map.of())), "Duplicate recipes and load order do not change identity");
        for (var invalid : List.of(new String[]{A,B},new String[]{A,C},new String[]{C,A},new String[]{C,"Fourth"},
                new String[]{"Other",B},new String[]{C,B})) {
            var copy = new ArrayList<>(rows);
            pair(copy,invalid[0],invalid[1],5);
            check(ReversibleRecipes.resolve(copy,Map.of()).isEmpty(), "No ambiguous, cyclic or oversized chain " + List.of(invalid));
        }
        two.add(new ReversibleRecipes.Row(B,1,A,99,"Bench"));
        check(ReversibleRecipes.resolve(two,Map.of()).isEmpty(),"Reject competing or inconsistent reverse prices");

        try (var registration = Compaction.register(first)) {
            var basic = new ItemStack(Fitting.COMPACTOR.id);
            var advanced = new ItemStack(Fitting.COMPACTOR.upgrade);
            var stock = new SimpleItemContainer((short)3);
            stock.setItemStackForSlot((short)0,new ItemStack(A,64),false);
            stock.setItemStackForSlot((short)1,new ItemStack(A,37),false);
            check(Compactor.operate(basic,stock,i->false,false)==0, "Basic compactor only runs four-piece conversions");
            check(Compactor.operate(advanced,stock,i->false,false)==1 && Cargo.count(stock,new ItemStack(B))==1
                && Cargo.count(stock,new ItemStack(A))==1, "Advanced compactor spends 100 across real slots");
            check(Compactor.operate(advanced,stock,i->false,true)==1 && Cargo.count(stock,new ItemStack(A))==101
                && Cargo.count(stock,new ItemStack(B))==0, "Native output can exceed a single inventory stack");
        }
    }
}
