package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/** Count all batches and intermediates, including real machine receipts. Products
 * of this simulation never leave the quote. Only physical ingredients can enter
 * a CPU, and a preview cannot authorize a subsequent request. */
final class CraftingQuote {
    final JobInventory ingredients=new JobInventory(),products=new JobInventory(),missing=new JobInventory();
    private final JobInventory surplus=new JobInventory();
    private final List<Storage.Entry> stock;
    private final Map<String,CraftingRecipe> patterns;
    private final Set<String> path=new HashSet<>();
    private final Set<ItemStack> making=new HashSet<>();
    String reason="";
    long operations;
    final PlanCost cost=new PlanCost();
    private final Map<String,String> routes=new java.util.HashMap<>();
    private final Choices choices;
    private long shortage;
    private ItemStack firstMissingItem;
    private String firstMissingMaterial;
    // Material groups have no exact stock key. Keep each group separate
    // from physical items, even when two groups share a valid ingredient.
    final Map<String,Long> missingMaterials=new java.util.LinkedHashMap<>();

    // Recipe depth no longer uses the Java call stack. Limit speculative
    // supplier searches separately, since they fork entire stock snapshots.
    private static final int CALLS=16384, EDGES=4_194_304;
    private static final class Budget {
        int calls,examined,forks,groupEdges;
        Map<ItemStack,List<CraftingRecipe>> outputs;
    }

    /** Try the next alternative at the last fork first. Restart each simulation
     * from the same immutable stock snapshot so failed branches reserve nothing.
     * The complexity budget covers the entire search, including all retries. */
    private static final class Choices {
        // Nested supplier trials share their parent's budget.
        private final Budget work;
        private int[] selected=new int[16],counts=new int[16];
        private int depth;
        Choices() { work=new Budget(); }
        Choices(Choices parent) { work=parent.work; }
        int pick(int count) {
            if (depth==counts.length) {
                selected=java.util.Arrays.copyOf(selected,depth*2);
                counts=java.util.Arrays.copyOf(counts,depth*2);
            }
            counts[depth]=count;
            return selected[depth++];
        }
        boolean advance() {
            while (depth>0) {
                int i=--depth;
                if (++selected[i]<counts[i]) { depth=0; return true; }
                selected[i]=0;
            }
            return false;
        }
    }

    private CraftingQuote(List<Storage.Entry> stock,Map<String,CraftingRecipe> patterns,Choices choices) {
        this.patterns=patterns;
        this.stock=stock;
        this.choices=choices;
    }

    private static List<Storage.Entry> snapshot(Grid grid,Map<String,CraftingRecipe> patterns) {
        var stock=new ArrayList<>(grid.storage.contents());
        if (patterns.values().stream().anyMatch(r->r instanceof RecipePattern pattern && pattern.stored() || r instanceof ProcessSheet sheet
                && java.util.Arrays.stream(sheet.bill.materials).anyMatch(FluidParcel::parcel))) {
            grid.storage.fluids().forEach((key,n)->{
                if (n>0) stock.add(new Storage.Entry(FluidParcel.measure(key,1),n));
            });
        }
        return stock;
    }

    static CraftingQuote calculate(Grid grid,Map<String,CraftingRecipe> patterns,String id,int batches) {
        return simulate(snapshot(grid,patterns),patterns,id,batches,new Choices());
    }

    record Fit(int batches,CraftingQuote quote) {}

    /** Capture provider order, variants and external storage on the world
     * thread. The worker never holds a world, storage port, player or CPU. */
    static CraftingPreviews.Task preview(Grid grid,String id,int batches,long capacity,boolean reduce) {
        var patterns=Crafting.catalog(grid);
        var stock=snapshot(grid,patterns);
        return Networks.local(grid.world).previews.submit(()->reduce
            ? fit(stock,patterns,id,batches,capacity)
            : new Fit(batches,simulate(stock,patterns,id,batches,new Choices()).within(capacity)));
    }

    /** Find a smaller whole order without withdrawing anything. All trials
     * see the same stock. A fully missing order keeps its original shortage. */
    CraftingQuote within(long capacity) {
        if (capacity>0 && cost.bytes()>capacity) reason="Needs "+cost.bytes()+" B of crafting storage";
        return this;
    }

    static Fit fit(Grid grid,Map<String,CraftingRecipe> patterns,String id,int limit,long capacity) {
        return fit(snapshot(grid,patterns),patterns,id,limit,capacity);
    }

    private static Fit fit(List<Storage.Entry> available,Map<String,CraftingRecipe> patterns,String id,int limit,long capacity) {
        var choices=new Choices();
        var full=simulate(available,patterns,id,limit,choices).within(capacity);
        if (full.reason.isEmpty()) return new Fit(limit,full);
        var result=new Fit(0,full);
        int lo=1,hi=limit-1;
        int calls=choices.work.calls,examined=choices.work.examined;
        while (lo<=hi && calls<CALLS*2 && examined<EDGES*2) {
            // For large bounds, establish a payable fallback before spending the
            // search budget. Small requests can start at the midpoint directly.
            int n=lo==1 && hi>512 ? 1 : (lo+hi)>>>1;
            choices=new Choices();
            var attempt=simulate(available,patterns,id,n,choices).within(capacity);
            calls+=choices.work.calls;
            examined+=choices.work.examined;
            if (attempt.reason.isEmpty()) {
                result=new Fit(n,attempt);
                lo=n+1;
            } else hi=n-1;
        }
        return result;
    }

    private static CraftingQuote simulate(List<Storage.Entry> stock,Map<String,CraftingRecipe> patterns,String id,int batches,Choices choices) {
        var recipe=patterns.get(id);
        if (recipe!=null && batches>1 && (long)batches*Crafting.output(recipe).getQuantity()<=Integer.MAX_VALUE && !(recipe instanceof ToolRepair)
                && Crafting.products(recipe).size()>1) {
            var repeated=repeat(stock,patterns,recipe,batches,choices);
            if (repeated!=null) return repeated;
        }
        if (recipe instanceof ProcessSheet sheet && batches>0) {
            var compact=new CraftingQuote(stock,patterns,choices);
            if (compact.grouped(sheet,batches,null)) {
                if (compact.reason.isEmpty()) return compact;
                // A single supplier per dependency says nothing about
                // alternate recipes for the final product itself.
                var paid=split(stock,patterns,recipe,batches,choices);
                return paid==null ? compact : paid;
            }
        }
        CraftingQuote best=null;
        do {
            var quote=new CraftingQuote(stock,patterns,choices);
            if (recipe==null || batches<1) {
                quote.reason="Select an installed pattern";
                return quote;
            }
            boolean finished=quote.plan(recipe,batches);
            if (finished && quote.reason.isEmpty()) return quote;
            if (!finished) {
                quote.shortage=Long.MAX_VALUE;
                if (quote.reason.isEmpty()) quote.reason="Job too large";
            }
            if (best==null || best.shortage>quote.shortage) best=quote;
        } while (choices.work.calls<CALLS && choices.work.examined<EDGES && choices.advance());
        var combined=split(stock,patterns,recipe,batches,choices);
        if (combined!=null) return combined;
        // Splitting a local order can exhaust an ingredient needed further
        // down the tree. Retry exact processes with one consistent supplier
        // per product. Bound the whole retry by graph edges, not batch size.
        if (recipe instanceof ProcessSheet sheet) {
            var branch=new Choices(choices);
            do {
                var compact=new CraftingQuote(stock,patterns,branch);
                if (compact.grouped(sheet,batches,branch) && compact.reason.isEmpty()) return compact;
            } while (branch.work.groupEdges<CALLS && branch.advance());
        }
        return best;
    }

    /** A secondary output (often an empty vessel) can pay for an input
     * on the next pass. Claim each primary result and simulate a second pass
     * from the first pass's real leftovers. Scale only a stable inventory cycle. */
    private static CraftingQuote repeat(List<Storage.Entry> stock,Map<String,CraftingRecipe> patterns,
                                        CraftingRecipe recipe,int batches,Choices budget) {
        var begin=new CraftingQuote(stock,patterns,budget);
        var first=begin.prefix(recipe,1,budget,true);
        if (first==null || first.surplus.entries.isEmpty()) return null;
        var second=first.prefix(recipe,1,budget,true);
        if (second==null || !second.surplus.entries.equals(first.surplus.entries)) return null;
        if (batches==2) return second;
        if (!scale(first.ingredients,second.ingredients,batches-2)
                || !scale(first.products,second.products,batches-2)) return null;
        for (var input:second.ingredients.entries) {
            long due=input.amount();
            for (var e:stock) if (e.sample().isStackableWith(input.sample())) {
                due-=e.amount();
                if (due<=0) break;
            }
            if (due>0) return null;
        }
        second.operations+=(second.operations-first.operations)*(batches-2);
        second.cost.repeat(first.cost,batches-2);
        return second;
    }

    private static boolean scale(JobInventory first,JobInventory second,int copies) {
        for (var e:List.copyOf(second.entries)) {
            long extra=(e.amount()-first.count(e.sample()))*copies;
            if (extra<0 || extra>Integer.MAX_VALUE || second.change(e.sample(),(int)extra,true)!=extra) return false;
        }
        return true;
    }

    private CraftingQuote prefix(CraftingRecipe r,int quantity,Choices budget,boolean reusable) {
        var branch=new Choices(budget);
        CraftingQuote trial;
        do {
            trial=new CraftingQuote(stock,patterns,branch);
            trial.path.addAll(path);
            trial.making.addAll(making);
            trial.operations=operations;
            trial.cost.copy(cost);
            trial.ingredients.entries.addAll(ingredients.entries);
            trial.products.entries.addAll(products.entries);
            trial.surplus.entries.addAll(surplus.entries);
            trial.routes.putAll(routes);
            if (trial.plan(r,quantity) && trial.reason.isEmpty()) break;
            trial=null;
        } while (budget.work.calls<CALLS && budget.work.examined<EDGES && branch.advance());
        if (trial==null || !path.isEmpty()) return trial;
        var promised=reusable ? List.of(Crafting.output(r)) : Crafting.products(r);
        for (var item:promised) trial.surplus.change(item,item.getQuantity()*quantity,false);
        return trial;
    }

    /** The requested pattern has first refusal. If its inputs run out, use
     * another installed route only for an identical complete set of products.
     * The saved batch boundaries are also used after a server restart. */
    private static CraftingQuote split(List<Storage.Entry> stock,Map<String,CraftingRecipe> patterns,
                                       CraftingRecipe first,int batches,Choices budget) {
        if (first instanceof RecipePattern || first instanceof ToolRepair || first instanceof EmitterPattern || budget.work.calls>=CALLS) return null;
        var product=Crafting.products(first);
        var main=Crafting.output(first);
        boolean external=Processing.external(first);
        var options=new ArrayList<CraftingRecipe>();
        options.add(first);
        for (var other:patterns.values()) {
            if ((budget.work.examined&63)==0) CraftingPreviews.checkpoint();
            if (++budget.work.examined>EDGES) return null;
            if (other==first || other instanceof RecipePattern || other instanceof ToolRepair || other instanceof EmitterPattern
                    || Processing.external(other)!=external) continue;
            if (main.equals(Crafting.output(other)) && product.equals(Crafting.products(other)))
                options.add(other);
        }
        if (options.size()<2) return null;
        var selected=new CraftingQuote(stock,patterns,budget);
        int left=batches;
        for (var option:options) {
            int low=0,high=option==first ? left-1 : left;
            CraftingQuote paid=null;
            while (low<high && budget.work.calls<CALLS && budget.work.examined<EDGES) {
                int guess=option!=first && high==left && low==0 ? high : low+Math.ceilDiv(high-low,2);
                var trial=selected.prefix(option,guess,budget,false);
                if (trial!=null) {
                    paid=trial;
                    low=guess;
                } else high=guess-1;
            }
            if (paid==null) continue;
            selected=paid;
            selected.routes.put(boundary(left),option.getId());
            left-=low;
            if (left==0) return selected;
        }
        return null;
    }

    static String boundary(int pending) { return "@batch/"+pending; }

    static String alternate(String key,int index) { return "@supply/"+index+"/"+key; }

    // Isolate each partial supplier trial from the parent payment. The
    // successful branch retains all output and change, including byproducts.
    private boolean combine(String key,List<CraftingRecipe> options,int start,int need) {
        CraftingQuote selected=this;
        var paid=new ArrayList<String>();
        int left=need;
        for (int i=0;i<options.size() && left>0;i++) {
            var option=options.get((start+i)%options.size());
            int yield=Crafting.output(option).getQuantity();
            if (yield<1 || making.contains(productKey(option)) || option instanceof EmitterPattern) continue;
            int lo=0,hi=Math.ceilDiv(left,yield);
            // A partial last supplier cannot finish the branch. If none of the earlier
            // suppliers paid anything, let the ordinary single-route search try this one.
            boolean last=i+1==options.size();
            if (last && paid.isEmpty()) return false;
            CraftingQuote best=null;
            boolean full=true;
            while (lo<hi && choices.work.calls<CALLS && choices.work.examined<EDGES) {
                int runs=full ? hi : lo==0 ? 1 : lo+Math.ceilDiv(hi-lo,2);
                full=false;
                var trial=selected.prefix(option,runs,choices,true);
                if (trial==null && last) return false;
                if (trial==null) hi=runs-1;
                else { lo=runs; best=trial; }
            }
            if (best==null) continue;
            selected=best;
            paid.add(option.getId());
            left-=lo*yield;
        }
        if (left>0) return false;
        for (int i=0;i<paid.size();i++)
            selected.routes.put(i==0 ? key : alternate(key,i),paid.get(i));
        routes.putAll(selected.routes);
        operations=selected.operations;
        cost.copy(selected.cost);
        ingredients.entries.clear();
        ingredients.entries.addAll(selected.ingredients.entries);
        products.entries.clear();
        products.entries.addAll(selected.products.entries);
        surplus.entries.clear();
        surplus.entries.addAll(selected.surplus.entries);
        return true;
    }

    // A plain process input requires an exact stack, including metadata.
    // Preserve provider priority within each group. Resource matches and
    // alternative rows still inspect the entire ordered catalogue.
    private List<CraftingRecipe> producing(ItemStack sample) {
        var budget=choices.work;
        if (budget.outputs==null) {
            budget.outputs=new java.util.HashMap<>();
            int count=0;
            for (var recipe:patterns.values()) {
                if ((count++&63)==0) CraftingPreviews.checkpoint();
                if (!(recipe instanceof ToolRepair))
                    budget.outputs.computeIfAbsent(productKey(recipe),k->new ArrayList<>()).add(recipe);
            }
        }
        return budget.outputs.getOrDefault(sample.withQuantity(1),List.of());
    }

    private CraftingRecipe dependency(String key,Predicate<ItemStack> match,int need,ItemStack exact) {
        if (routes.containsKey(key)) return patterns.get(routes.get(key));
        var candidates=new ArrayList<CraftingRecipe>();
        var sources=exact!=null && patterns.size()>32 ? producing(exact) : patterns.values();
        for (var r:sources) {
            if ((choices.work.examined&63)==0) CraftingPreviews.checkpoint();
            if (++choices.work.examined>EDGES) {
                reason="Too many candidate patterns";
                return null;
            }
            if (!(r instanceof ToolRepair) && match.test(Crafting.output(r))) candidates.add(r);
        }
        if (candidates.isEmpty()) return null;
        cost.fork(key,candidates);
        // Every route for an ingredient already on the active path would recurse
        // into that same product. Fail once instead of retrying every permutation.
        if (candidates.size()>1) {
            var first=candidates.getFirst();
            candidates.removeIf(r->making.contains(productKey(r)));
            if (candidates.isEmpty()) return first;
        }
        int i=candidates.size()==1 ? 0 : choices.pick(candidates.size());
        if (need>1 && candidates.size()>1 && choices.work.forks<32) {
            choices.work.forks++;
            try { if (combine(key,candidates,i,need)) return null; }
            finally { choices.work.forks--; }
        }
        var child=candidates.get(i);
        routes.put(key,child.getId());
        return child;
    }

    // Two physical variants of one item can be successive processing
    // stages. A cycle must revisit the same key, including its metadata.
    private static ItemStack productKey(CraftingRecipe r) {
        return Crafting.output(r).withQuantity(1);
    }

    private boolean plan(CraftingRecipe r,int batches) {
        // A dependency can be as deep as the installed catalogue. Revisit
        // the parent only after the child has credited its surplus.
        var work=new ArrayDeque<BooleanSupplier>();
        work.push(()->visit(r,batches,work));
        while (!work.isEmpty()) if (!work.pop().getAsBoolean()) return false;
        return true;
    }

    // Exact processing stages with a single supplier form a dependency graph.
    // Wait for every parent before rounding the requested quantity to batches.
    // This keeps shared subtrees linear in the number of patterns, even when
    // their expanded order would visit the same ingredient millions of times.
    private static final class Demand {
        final ProcessSheet pattern;
        final ArrayList<Demand> suppliers=new ArrayList<>();
        long need;
        int parents;
        Demand(ProcessSheet pattern) { this.pattern=pattern; }
    }

    private boolean grouped(ProcessSheet top,int batches,Choices alternatives) {
        var selected=new java.util.HashMap<ItemStack,CraftingRecipe>();
        var inputs=new HashSet<ItemStack>();
        var extras=new HashSet<ItemStack>();
        var root=new Demand(top);
        root.need=(long)batches*Crafting.output(top).getQuantity();
        var graph=new java.util.LinkedHashMap<String,Demand>();
        graph.put(top.getId(),root);
        var queue=new ArrayDeque<Demand>();
        queue.add(root);
        while (!queue.isEmpty()) {
            CraftingPreviews.checkpoint();
            var node=queue.remove();
            var sheet=node.pattern;
            if (!sheet.tools.isEmpty()) return false;
            for (int k=1;k<sheet.bill.products.length;k++)
                extras.add(sheet.bill.products[k].withQuantity(1));
            for (int i=0;i<sheet.bill.materials.length;i++) {
                if (alternatives!=null && ++alternatives.work.groupEdges>CALLS) return false;
                if (sheet.options(i).length!=0) return false;
                inputs.add(sheet.bill.materials[i].withQuantity(1));
                var suppliers=producing(sheet.bill.materials[i]);
                if (suppliers.isEmpty()) {
                    node.suppliers.add(null);
                    continue;
                }
                CraftingRecipe choice=suppliers.getFirst();
                if (suppliers.size()>1) {
                    if (alternatives==null) return false;
                    choice=selected.computeIfAbsent(sheet.bill.materials[i].withQuantity(1),
                        key->suppliers.get(alternatives.pick(suppliers.size())));
                }
                if (!(choice instanceof ProcessSheet child)) return false;
                var next=graph.get(child.getId());
                if (next==null) {
                    next=new Demand(child);
                    graph.put(child.getId(),next);
                    queue.add(next);
                }
                next.parents++;
                node.suppliers.add(next);
            }
        }
        // Reusable outputs must be credited in execution order. A true
        // by-product can simply be tallied with the rest of its batch.
        if (root.parents!=0 || !java.util.Collections.disjoint(inputs,extras)) return false;
        queue.add(root);
        int visited=0;
        while (!queue.isEmpty()) {
            CraftingPreviews.checkpoint();
            var node=queue.remove();
            visited++;
            var sheet=node.pattern;
            var output=Crafting.output(sheet);
            long count=Math.ceilDiv(node.need,output.getQuantity());
            long made=count*output.getQuantity();
            if (made>Integer.MAX_VALUE) return false;
            if (count>0) {
                operations+=count;
                cost.run(sheet,(int)count,node==root);
                for (var item:Crafting.products(sheet)) {
                    long total=count*item.getQuantity();
                    if (total>Integer.MAX_VALUE || products.change(item,(int)total,true)!=total) return false;
                }
            }
            var input=MachineRecipes.ingredients(sheet);
            for (int i=0;i<input.size();i++) {
                var next=node.suppliers.get(i);
                if (next!=null && --next.parents==0) queue.add(next);
                if (count==0) continue;
                var key=sheet.bill.materials[i];
                var line=input.get(i);
                cost.input(sheet,i,line,(int)count);
                long total=count*key.getQuantity();
                if (total>Integer.MAX_VALUE) return false;
                int left=consume(key::isStackableWith,(int)total);
                if (left<0) return false;
                if (left==0) continue;
                if (next==null) {
                    if (!balance(sheet,line,i+1,key::isStackableWith,left)) return false;
                } else {
                    String route=sheet.getId()+"/"+(i+1);
                    cost.fork(route,producing(key));
                    routes.put(route,next.pattern.getId());
                    next.need+=left;
                    if (next.need>Integer.MAX_VALUE) return false;
                }
            }
        }
        return visited==graph.size();
    }

    // Only a returned secondary output can cover part of the next run.
    // Reserve the full seed for run one and count each returned unit once,
    // even when several inputs can take it. Tools have their own wear ledger.
    private record Reuse(int[] input,int[] output) {
        static Reuse of(CraftingRecipe recipe,int batches) {
            if (batches<2 || !(recipe instanceof ProcessSheet sheet) || sheet.bill.products.length<2) return null;
            var materials=sheet.bill.materials;
            var products=sheet.bill.products;
            int[] in=new int[materials.length],out=new int[products.length];
            boolean found=false;
            for (int j=1;j<products.length;j++) {
                int slot=j;
                if (sheet.tools.stream().anyMatch(t->t.output()==slot)) continue;
                // Prefer exact samples over alternatives with a shared key.
                for (int pass=0;pass<2;pass++) for (int i=0;i<materials.length;i++) {
                    if (sheet.tool(i)!=null || (pass==0)!=materials[i].isStackableWith(products[j])
                            || !sheet.matches(i,products[j])) continue;
                    int covered=Math.min(materials[i].getQuantity()-in[i],products[j].getQuantity()-out[j]);
                    if (covered<=0) continue;
                    in[i]+=covered;
                    out[j]+=covered;
                    found=true;
                }
            }
            return found ? new Reuse(in,out) : null;
        }
    }

    private boolean visit(CraftingRecipe r,int batches,ArrayDeque<BooleanSupplier> work) {
        CraftingPreviews.checkpoint();
        if (++choices.work.calls>CALLS || !path.add(r.getId()) || !making.add(productKey(r))) {
            reason="Circular or too complex";
            return false;
        }
        if ((long)batches*Crafting.output(r).getQuantity()>Integer.MAX_VALUE) { reason="Order exceeds item limit"; return false; }
        operations+=batches;
        cost.run(r,batches,path.size()==1);
        if (r instanceof ToolRepair repair) {
            for (var q:repair.getInput()) cost.input(r,0,q,batches);
            reason=repair.plan(stock,batches,ingredients,products,missing,routes);
            return true;
        }
        var input=new ArrayList<>(MachineRecipes.ingredients(r));
        input.sort(Comparator.comparing(q->q.getItemId()==null));
        var reuse=Reuse.of(r,batches);
        int[] covered=null;
        if (r instanceof ProcessSheet sheet && sheet.bill.options!=null) {
            var allocation=new InputAllocation(sheet,batches,stock,ingredients,surplus,reuse==null ? null : reuse.input);
            covered=new int[input.size()];
            for (int i=0;i<input.size();i++) if (allocation.assigned(i)) {
                for (var lot:allocation.take(i,Integer.MAX_VALUE)) {
                    if (consume(lot::isStackableWith,lot.getQuantity())!=0) return false;
                    covered[i]+=lot.getQuantity();
                }
            }
        }
        var containers=new ArrayList<ItemStack>();
        work.push(()->finish(r,batches,containers,reuse));
        // Push in reverse order so specific ingredients are still paid first.
        for (int i=input.size()-1;i>=0;i--) {
            int index=i+1;
            long allocated=(covered==null ? 0 : covered[i])+(reuse==null ? 0L : (long)reuse.input[i]*(batches-1));
            var q=input.get(i);
            work.push(()->ingredient(r,batches,q,index,allocated,containers,work));
        }
        return true;
    }

    private boolean ingredient(CraftingRecipe r,int batches,MaterialQuantity q,int index,long allocated,
                               List<ItemStack> containers,ArrayDeque<BooleanSupplier> work) {
        if (Processing.external(r) && !(r instanceof ProcessSheet) && Processing.press(q.getItemId())) return true;
        cost.input(r,index-1,q,batches);
        if (r instanceof ProcessSheet sheet && sheet.tool(index-1)!=null) {
            return equipment(sheet.tool(index-1),r.getId()+"/"+index,batches,containers,work);
        }
        long total=(long)q.getQuantity()*batches-allocated;
        if (total<0 || total>Integer.MAX_VALUE) return false;
        if (total==0) return true;
        if (r instanceof ProcessSheet sheet && FluidParcel.parcel(sheet.bill.materials[index-1])) {
            for (var full:sheet.options(index-1)) {
                int volume=InputOptions.volume(sheet.bill.materials[index-1],full);
                int due=(int)(total/volume);
                int left=consume(full::isStackableWith,due);
                if (left<0) return false;
                cost.filled(due-left,volume);
                total-=(long)(due-left)*volume;
                if (total==0) break;
            }
            if (total==0) return true;
        }
        if (r instanceof RecipePattern p && p.mixture(q)!=null) {
            var exchange=p.mixture(q);
            int units=(int)total/exchange.unit();
            int unfilled=consume(exchange.full()::isStackableWith,units);
            if (unfilled<0) return false;
            if (units>unfilled) {
                cost.filled(units-unfilled,exchange.unit());
                cost.containers(units-unfilled);
                containers.add(exchange.empty().withQuantity(units-unfilled));
            }
            total=(long)unfilled*exchange.unit();
            if (total==0) return true;
        }
        Predicate<ItemStack> match=s->Crafting.matches(r,index,q,s);
        int need=consume(match,(int)total);
        if (need<0) return false;
        if (need==0) return true;
        var exact=r instanceof ProcessSheet sheet && sheet.options(index-1).length==0 ? sheet.bill.materials[index-1] : null;
        CraftingRecipe child=dependency(r.getId()+"/"+index,match,need,exact);
        if (child!=null) {
            int yield=Crafting.output(child).getQuantity();
            if (yield<1) return false;
            int runs=1+(need-1)/yield;
            work.push(()->balance(r,q,index,match,need));
            work.push(()->visit(child,runs,work));
            return true;
        }
        return balance(r,q,index,match,need);
    }

    private boolean balance(CraftingRecipe r,MaterialQuantity q,int index,Predicate<ItemStack> match,int need) {
        need=consume(match,need);
        if (need<0) return false;
        if (need==0) return true;
        shortage+=need;
        String key=q.getItemId()==null ? q.getResourceTypeId() : q.getItemId();
        var sample=r instanceof ProcessSheet sheet ? sheet.bill.materials[index-1]
            : r instanceof RecipePattern p && p.measure(q)!=null ? p.measure(q)
            : q.getItemId()==null ? null : new ItemStack(q.getItemId());
        String id=FluidParcel.fluid(sample);
        // Several branches can owe the same input. Keep the first entry in
        // the headline, with the same combined quantity as the Missing tab.
        if (sample!=null) {
            if (reason.isEmpty()) firstMissingItem=sample;
            if (missing.change(sample,need,true)!=need) { reason="Order exceeds item limit"; return false; }
            if (firstMissingItem!=null && sample.isStackableWith(firstMissingItem))
                reason="Need "+missing.count(sample)+(id==null ? " × "+sample.getItemId() : " mB of "+id);
        } else {
            String group=key==null ? "Matching material" : key;
            if (reason.isEmpty()) firstMissingMaterial=group;
            long total=missingMaterials.merge(group,(long)need,Long::sum);
            if (group.equals(firstMissingMaterial)) reason="Need "+total+" × "+group;
        }
        return true;
    }

    private boolean finish(CraftingRecipe r,int batches,List<ItemStack> containers,Reuse reuse) {
        int slot=0;
        for (var out:Crafting.products(r)) {
            int n=slot++;
            if (r instanceof ProcessSheet sheet && sheet.tools.stream().anyMatch(t->t.output()==n)) continue;
            long made=(long)out.getQuantity()*batches;
            long left=made-(reuse==null ? 0L : (long)reuse.output[n]*(batches-1));
            if (made>Integer.MAX_VALUE || products.change(out,(int)made,true)!=made
                    || surplus.change(out,(int)left,true)!=left) return false;
        }
        for (var out:containers) {
            int n=out.getQuantity();
            if (products.change(out,n,true)!=n || surplus.change(out,n,true)!=n) return false;
        }
        path.remove(r.getId());
        making.remove(productKey(r));
        return true;
    }

    /** Budget the actual remaining life of each implement. Drain the most
     * worn usable one first, in the same order as the executing transaction. */
    private boolean equipment(ToolReturn tool,String route,int left,List<ItemStack> returns,ArrayDeque<BooleanSupplier> work) {
        while (left>0) {
            ItemStack best=null;
            for (var e:surplus.entries) if (tool.accepts(e.sample())
                    && (best==null || e.sample().getDurability()<best.getDurability())) best=e.sample();
            for (var e:stock) {
                if ((choices.work.examined&63)==0) CraftingPreviews.checkpoint();
                if (++choices.work.examined>EDGES) return false;
                if (tool.accepts(e.sample()) && (best==null || e.sample().getDurability()<best.getDurability())
                        && e.amount()>ingredients.count(e.sample())) best=e.sample();
            }
            if (best==null) {
                var child=dependency(route,tool::accepts,1,null);
                if (child==null) {
                    if (reason.isEmpty()) reason="Need usable "+tool.sample().getItemId();
                    shortage++;
                    missing.change(tool.sample(),1,true);
                    return true;
                }
                int due=left;
                work.push(()->reason.isEmpty() && equipment(tool,route,due,returns,work));
                work.push(()->visit(child,1,work));
                return true;
            }
            if (consume(best::isStackableWith,1)!=0) return false;
            if (returns.size()>=JobInventory.TYPES) return false;
            double hp=best.getDurability();
            int uses=Math.clamp((long)Math.floor(hp/tool.wear()),1,left);
            hp-=uses*tool.wear();
            left-=uses;
            returns.add(best.withDurability(hp));
        }
        return true;
    }

    private int consume(Predicate<ItemStack> match,int left) {
        for (var e:List.copyOf(surplus.entries)) if (match.test(e.sample())) {
            left-=surplus.change(e.sample(),left,false);
            if (left==0) return 0;
        }
        int scanned=0;
        for (var e:stock) {
            if ((++scanned&63)==0) CraftingPreviews.checkpoint();
            if (!match.test(e.sample())) continue;
            long available=e.amount()-ingredients.count(e.sample());
            int take=Math.clamp(available,0,left);
            if (take==0) continue;
            if (ingredients.change(e.sample(),take,true)!=take) return -1;
            left-=take;
            if (left==0) return 0;
        }
        return left;
    }

    boolean reserve(Device cpu) {
        if (cpu.reserved!=null || !within(cpu.craftingMemory()).reason.isEmpty() || !cpu.online()) return false;
        var storage=cpu.grid.storage;
        var batch=storage.new Batch(false);
        Storage.Batch tanks=null;
        var gathered=new JobInventory();
        gathered.routes=Map.copyOf(routes);
        var remaining=new JobInventory();
        for (var e:ingredients.entries) {
            int count=(int)e.amount();
            String fluid=FluidParcel.fluid(e.sample());
            if (fluid!=null && tanks==null) tanks=storage.new Batch(true);
            int local=fluid==null ? batch.reserve(e.sample(),null,count) : tanks.reserve(null,fluid,count);
            gathered.change(e.sample(),local,true);
            remaining.change(e.sample(),count-local,true);
        }
        if (!batch.commitWith(tanks)) { reason="Stock changed"; return false; }
        cpu.reserved=gathered;
        cpu.changed();
        for (var e:remaining.entries) {
            int left=(int)e.amount();
            while (left>0) {
                var id=FluidParcel.fluid(e.sample());
                int n=id!=null ? storage.transfer(id,left,false,false) : storage.reserve(e.sample(),left);
                if (n<=0) {
                    // An external machine may have stopped between the quote and the withdrawal.
                    // Keep any unreturned balance in escrow, never start a partial order.
                    cpu.pending=0;
                    cpu.notice=null;
                    cpu.job="";
                    JobInventory.release(cpu);
                    cpu.changed();
                    reason="Stock changed during reservation";
                    return false;
                }
                gathered.change(e.sample(),n,true);
                left-=n;
            }
        }
        cpu.schedule=new JobProgress(products);
        cpu.schedule.dispatches.putAll(cost.times);
        cpu.job=routes.getOrDefault(boundary(cpu.pending),cpu.job);
        cpu.changed();
        return true;
    }
}
