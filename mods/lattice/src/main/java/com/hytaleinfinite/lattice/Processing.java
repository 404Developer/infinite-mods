package com.hytaleinfinite.lattice;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A processing pattern is a physical handoff. Only the selected external machine
 * can produce an output. A pending receipt survives restarts and is never resent. */
final class Processing {
    private static long revision = -1;
    private static Map<String, CraftingRecipe> catalogue = Map.of();

    private Processing() {}

    static synchronized Map<String, CraftingRecipe> recipes() {
        long current = MachineRecipes.revision();
        if (revision != current) {
            var next = new LinkedHashMap<String, CraftingRecipe>();
            for (var r : MachineRecipes.automatic(BenchType.Processing)) {
                if (r.getInput() == null || r.getInput().length == 0 || r.getOutputs() == null
                    || r.getOutputs().length != 1 || MachineRecipes.burnsFuel(r)
                    || Arrays.stream(r.getInput()).anyMatch(q -> q.getQuantity() <= 0)
                    || Arrays.stream(r.getInput()).anyMatch(q -> press(q.getItemId())) && !"Lattice_Inscriber".equals(bench(r))
                    || Arrays.stream(r.getBenchRequirement()).noneMatch(b -> b.type == BenchType.Processing
                        && b.id != null && com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType
                            .getAssetMap().getAsset(station(b.id)) != null)) continue;
                var out = r.getOutputs()[0];
                if (out.getItemId() != null && out.getQuantity() > 0 && MachineRecipes.chance(out) == 1
                    && (out.getMetadata() == null || out.getMetadata().isEmpty())) next.put(r.getId(), r);
            }
            catalogue = Collections.unmodifiableMap(next);
            revision = current;
        }
        return catalogue;
    }

    // Native processing recipes specify a bench family. The block and the
    // powered replacement have distinct ids but both run Furnace recipes.
    static String station(String bench) {
        return "Furnace".equals(bench) ? "Bench_Furnace" : bench;
    }

    private static boolean runs(String block,String bench) {
        return block.equals(station(bench)) || "Furnace".equals(bench) && "Circuitry_Powered_Furnace".equals(block);
    }

    static String bench(CraftingRecipe recipe) {
        return Arrays.stream(recipe.getBenchRequirement()).filter(b -> b.type == BenchType.Processing)
            .map(b -> b.id).findFirst().orElse("");
    }

    static boolean external(CraftingRecipe recipe) {
        return recipe instanceof EmitterPattern || recipe instanceof ProcessSheet || recipes().containsKey(recipe.getId());
    }

    static boolean press(String id) { return id != null && id.endsWith("_Press"); }

    static void work(Device cpu, CraftingRecipe recipe, Crafting.Plan plan) {
        if (recipe instanceof EmitterPattern farm) { farm.start(cpu); return; }
        var grid=cpu.grid;
        if (cpu.progress>0 && !cpu.receiptPort.isEmpty()) {
            cpu.status="Return "+cpu.progress+" to the original provider";
            return;
        }
        if (plan==null && cpu.dispatchTargets!=null) {
            collectParallel(cpu,recipe);
            return;
        }
        var search=new Search();
        var route=search.find(grid,recipe,plan==null ? null : plan.delivery,cpu.destination,"");
        if (plan!=null) {
            // A disabled peer can keep a request until it reopens, but it
            // should not hold the only start ahead of a ready machine.
            if (route==null && (search.preferred==0 || search.deferred)
                    && other(cpu,recipe,plan.patterns,plan)) return;
            if (QuantumProcess.queue(cpu,recipe,plan,search.preferred)) return;
        }
        if (route==null) {
            cpu.status=search.issue;
            return;
        }
        if (plan!=null) {
            var expected=expect(recipe,plan.delivery);
            if (expected==null) { cpu.status="Invalid process outputs"; return; }
            String committed=Crafting.commit(grid,plan);
            if (!committed.isEmpty()) { cpu.status=committed; return; }
            if (dispatch(cpu,recipe,route,expected))
                distribute(cpu,recipe,plan.patterns,cpu.craftingThreads()-1);
            return;
        }
        if (cpu.expected==null) {
            // Old saves stored only the primary product and remaining count.
            cpu.expected=new JobInventory();
            cpu.expected.change(Crafting.output(recipe),cpu.progress,true);
        }
        route.collect(recipe,cpu.expected,cpu.reserved,(output,n)->received(cpu,output,n));
        if (cpu.progress>0) cpu.status="Waiting for "+cpu.progress+" from machine";
    }

    /** The order has already paid for this delivery, including if it was offered over a link. */
    static boolean dispatch(Device cpu,CraftingRecipe recipe,Route route,JobInventory expected) {
        if (!route.send(recipe,cpu.reserved)) {
            Crafting.cancel(cpu);
            cpu.status="Delivery interrupted. Check machine";
            return false;
        }
        cpu.process=recipe.getId();
        cpu.expected=expected;
        cpu.progress=total(expected);
        cpu.destination=route.target;
        cpu.receiptPort=route.provider.setting==4 ? ProviderRules.identity(route.provider) : "";
        cpu.status="Waiting for machine";
        cpu.changed();
        return true;
    }

    // One CPU allowance covers all the recipes in its order. A busy machine
    // need not stall another paid intermediate with its own inputs.
    static void distribute(Device cpu,CraftingRecipe recipe,Map<String,CraftingRecipe> patterns,int starts) {
        if (starts<1 || cpu.progress<=0 || cpu.expected==null || cpu.reserved==null
                || recipe instanceof EmitterPattern) return;
        boolean root=cpu.job.equals(recipe.getId());
        cpu.assemblyStarts=Math.min(starts,cpu.assemblyStarts);
        while (cpu.assemblyStarts>0 && cpu.progress>0 && cpu.grid.live()) {
            int before=cpu.assemblyStarts;
            if (cpu.transit!=null && !cpu.transit.canExpand()) return;
            int sent=cpu.inFlight();
            if (sent>=4096) return;
            if (root) {
                if (sent>=cpu.pending || !cpu.job.equals(cpu.reserved.routes.getOrDefault(
                        CraftingQuote.boundary(cpu.pending-sent),cpu.job))) return;
                if (!sendNext(cpu,recipe,patterns,null)) return;
            } else {
                if (cpu.schedule==null) return;
                boolean sentSame=cpu.schedule.dispatches.getOrDefault(recipe.getId(),0L)>0
                    && sendNext(cpu,recipe,patterns,null);
                if (!sentSame && !other(cpu,recipe,patterns,null)) return;
            }
            // The workshop already counted any heads started. A physical
            // delivery or collection of a ready craft uses one pass.
            if (before==cpu.assemblyStarts) cpu.assemblyStarts--;
        }
    }

    static void whileAssembling(Device cpu,Crafting.Plan plan) {
        var recipe=plan.primary;
        if (cpu.assemblyStarts<=0 || !plan.intermediate || recipe==null || external(recipe)
                || recipe instanceof ToolRepair || cpu.schedule==null) return;
        if (!plan.ready) {
            // A locked provider fails before planning inputs. Check its bill
            // without choosing another provider or starting a recursive craft.
            var inputs=new Crafting.Plan(cpu.grid,plan.patterns,cpu.craftingMemory(),cpu);
            inputs.inputsOnly=inputs.directOnly=true;
            if (!inputs.make(recipe)) return;
            plan=inputs;
        }
        // Several independent heads can start during one CPU step. Once a
        // payment changes the inventory, the blocked bill needs replanning.
        var stock=cpu.reserved;
        while (cpu.assemblyStarts>0 && cpu.reserved==stock && cpu.progress==0) {
            int before=cpu.assemblyStarts;
            if (!other(cpu,recipe,plan.patterns,plan) || before==cpu.assemblyStarts) return;
        }
    }

    private static boolean other(Device cpu,CraftingRecipe primary,Map<String,CraftingRecipe> patterns,
                                 Crafting.Plan blocked) {
        if (cpu.schedule==null || cpu.reserved==null || cpu.suspended || cpu.pending==0 || cpu.job.equals(primary.getId()))
            return false;
        var jobs=cpu.schedule;
        int checks=Math.min(64,jobs.suppliers(cpu.reserved).size());
        for (int i=0;i<checks;i++) {
            var id=jobs.nextSupplier();
            if (id.equals(primary.getId()) || id.equals(cpu.job) || jobs.dispatches.getOrDefault(id,0L)<=0) continue;
            var candidate=patterns.get(id);
            if (candidate!=null && !(candidate instanceof EmitterPattern) && !(candidate instanceof ToolRepair)
                    && sendNext(cpu,candidate,patterns,blocked)) return true;
        }
        return false;
    }

    private static boolean sendNext(Device cpu,CraftingRecipe recipe,Map<String,CraftingRecipe> patterns,Crafting.Plan blocked) {
        var plan=new Crafting.Plan(cpu.grid,patterns,cpu.craftingMemory(),cpu);
        plan.directOnly=true;
        if (!plan.make(recipe) || plan.steps!=1) return false;
        if (blocked!=null && !plan.batch.leavesInputsFor(blocked.batch)) return false;
        if (plan.station!=null) return plan.batch.assembly.send(cpu,plan,recipe);
        if (plan.machine==null) {
            // The shared head earns one intermediate for this CPU. Its
            // ingredients stay reserved until commit succeeds at 100%.
            if (cpu.job.equals(recipe.getId())) return false;
            plan.intermediate=plan.ready=true;
            plan.blocked=blocked;
            int before=cpu.assemblyStarts;
            return Crafting.commit(cpu.grid,plan).isEmpty() || cpu.assemblyStarts<before;
        }
        var due=expect(recipe,plan.delivery);
        if (due==null || cpu.progress>Integer.MAX_VALUE-total(due)) return false;
        boolean first=cpu.progress==0;
        var merged=first ? null : cpu.expected.copy();
        if (!first) for (var e:due.entries) if (merged.change(e.sample(),(int)e.amount(),true)!=e.amount()) return false;
        var search=new Search();
        var next=search.find(cpu.grid,recipe,plan.delivery,0,"",cpu);
        if (next==null && search.preferred==0) return false;
        plan.ready=true;
        if (first && search.preferred!=0) return QuantumProcess.queue(cpu,recipe,plan,search.preferred);
        if (!Crafting.commit(cpu.grid,plan).isEmpty()) return false;
        if (first) return dispatch(cpu,recipe,next,due);
        if (search.preferred!=0 || cpu.transit!=null || !cpu.process.equals(recipe.getId())
                || !cpu.receiptPort.isEmpty() || next.provider.setting==4) {
            // Only identical ordinary local deliveries may share one receipt.
            QuantumProcess.append(cpu,recipe,plan,search.preferred,next,due);
        } else {
            if (!next.send(recipe,cpu.reserved)) {
                Crafting.cancel(cpu);
                cpu.status="Delivery interrupted. Check machine";
                return false;
            }
            int n=cpu.inFlight();
            var targets=cpu.dispatchTargets==null ? new long[2] : Arrays.copyOf(cpu.dispatchTargets,n+1);
            targets[0]=cpu.destination;
            targets[n]=next.target;
            cpu.dispatchTargets=targets;
        }
        cpu.expected=merged;
        cpu.progress+=total(due);
        cpu.status="Waiting for "+cpu.progress+" from machines";
        cpu.changed();
        return true;
    }

    private static void collectParallel(Device cpu,CraftingRecipe recipe) {
        var visited=new java.util.HashSet<Long>();
        for (long target:cpu.dispatchTargets) {
            if (!visited.add(target)) continue;
            var route=new Search().find(cpu.grid,recipe,null,target,"");
            if (route==null) continue;
            route.collect(recipe,cpu.expected,cpu.reserved,(output,n)->received(cpu,output,n));
            if (cpu.progress==0) return;
        }
        cpu.status="Waiting for "+cpu.progress+" from machines";
    }

    static int total(JobInventory expected) {
        return Math.toIntExact(expected.entries.stream().mapToLong(Storage.Entry::amount).sum());
    }

    static JobInventory expect(CraftingRecipe recipe,List<ItemStack> sent) {
        var expected=new JobInventory();
        long count=0;
        var goods=Crafting.products(recipe);
        for (int i=0;i<goods.size();i++) {
            var out=goods.get(i);
            if (recipe instanceof ProcessSheet sheet) for (var tool:sheet.tools)
                if (tool.output()==i) out=tool.receipt(sent);
            if (out==null) return null;
            count+=out.getQuantity();
            if (count>Integer.MAX_VALUE || expected.change(out,out.getQuantity(),true)!=out.getQuantity()) return null;
        }
        return count==0 ? null : expected;
    }

    /** A route and all its physical ports live for a single step on the machine's world thread. */
    record Route(Device provider,Direction face,long target,ItemPort port,List<FluidPort> tanks,
                 List<ItemStack> delivery,ProcessFluids liquids,Runnable advance) {
        boolean send(CraftingRecipe recipe,JobInventory refund) {
            var rest=new ProviderCargo(this);
            for (var ingredient:delivery) {
                if (FluidParcel.fluid(ingredient)!=null) continue;
                int count=ingredient.getQuantity();
                rest.keepItem(ingredient,count-ProviderCargo.insert(port,ingredient,count));
            }
            liquids.send(rest);
            rest.save(provider);
            provider.cursor=(face.ordinal()+1)%6;
            ProviderRules.sent(provider,Crafting.output(recipe));
            if (advance!=null) advance.run();
            return true;
        }

        void collect(CraftingRecipe recipe,JobInventory expected,JobInventory held,
                     java.util.function.ObjIntConsumer<ItemStack> accept) {
            ItemPort receiver=held==null ? provider.grid.storage : held;
            for (var entry:List.copyOf(expected.entries)) {
                var output=entry.sample();
                // Reusable inputs must come back through an explicit return port.
                if (recipe instanceof ProcessSheet sheet && sheet.returned(output)) continue;
                int moved=FluidParcel.fluid(output)!=null ? ProcessFluids.receive(held,tanks,output,(int)entry.amount())
                    : port==null ? 0 : Machines.move(provider.grid.world,provider.pos,port.outputsOnly(),receiver,
                        (int)entry.amount(),output::isStackableWith);
                if (moved>0) {
                    ProviderRules.returned(provider,output,moved);
                    accept.accept(output,moved);
                }
            }
        }
    }

    /** Split large quantities at the machine boundary. Do not combine duplicate
     * ingredients, since consecutive slots can describe different machine ports. */
    private static List<ItemStack> stacks(List<ItemStack> delivery) {
        if (delivery.size()>JobInventory.TYPES) return null;
        var result=new java.util.ArrayList<ItemStack>();
        for (var ingredient:delivery) {
            if (FluidParcel.fluid(ingredient)!=null) continue;
            int max=Math.max(1,ingredient.getItem().getMaxStack());
            int left=ingredient.getQuantity();
            while (left>0) {
                if (result.size()>=JobInventory.TYPES) return null;
                result.add(ingredient.withQuantity(Math.min(max,left)));
                left-=max;
            }
        }
        return result;
    }

    static final class Search {
        boolean installed,deferred;
        long preferred;
        String issue;

        Route find(Grid grid,CraftingRecipe recipe,List<ItemStack> delivery,long destination,String origin) {
            return find(grid,recipe,delivery,destination,origin,null);
        }

        Route find(Grid grid,CraftingRecipe recipe,List<ItemStack> delivery,long destination,String origin,Device sharing) {
            return find(grid,recipe,delivery,destination,origin,sharing,null);
        }

        Route find(Grid grid,CraftingRecipe recipe,List<ItemStack> delivery,long destination,String origin,
                   Device sharing,QuantumProcess replay) {
            var world=grid.world;
            var items=delivery==null ? List.<ItemStack>of() : stacks(delivery);
            if (items==null) { issue="Too many stacks for one shipment"; return null; }
            issue="Point provider at "+bench(recipe);
            Route fallback=null;
            var providers=Crafting.providers(grid);
            var turns=delivery!=null && origin.isEmpty() && replay==null
                ? new ProviderTurns(grid,recipe,providers,QuantumWorkshop.peers(grid)) : null;
            long unavailable=0;
            int size=turns==null ? providers.size() : turns.size();
            for (int index=0;index<size;index++) {
                var source=turns==null ? null : turns.at(index);
                Device provider=source==null ? providers.get(index) : source.provider();
                if (provider==null) {
                    if (preferred==0 && source.peer().offered()) preferred=source.network();
                    if (unavailable==0) unavailable=source.network();
                    continue;
                }
                if (!origin.isEmpty() && !origin.equals(ProviderRules.identity(provider))) continue;
                if (turns==null && !Crafting.offers(provider,recipe)) continue;
                installed=true;
                if (replay!=null) {
                    if (!replay.canRestore(provider)) continue;
                } else if (delivery!=null && !ProviderRules.open(provider)) { issue="Provider locked"; continue; }
                boolean all=ProviderRules.all(provider);
                var inputs=delivery==null ? null : ProviderRules.Inputs.of(provider,delivery);
                for (int i=0;i<(all ? 6 : 1);i++) {
                    var face=all ? Direction.ALL[(provider.cursor+i)%6] : provider.face;
                    long target=BlockPos.offset(provider.pos,face);
                    if ((delivery==null || replay!=null) && target!=destination) continue;
                    int x=BlockPos.x(target),y=BlockPos.y(target),z=BlockPos.z(target);
                    var host=Blocks.withoutState(Blocks.type(world,x,y,z));
                    boolean custom=recipe instanceof ProcessSheet;
                    if (host==null || !custom && Arrays.stream(recipe.getBenchRequirement()).noneMatch(b ->
                            b.type==BenchType.Processing && runs(host.getId(),b.id))) continue;
                    var other=Device.facing(world,x,y,z,face.opposite());
                    if (custom && other!=null && (other.provider() || other.grid==grid && !other.tunnel() && !other.fabricator()
                            && !other.localInterface())) continue;
                    ItemPort port=ItemLookup.find(world,x,y,z,face.opposite());
                    boolean wet=recipe instanceof ProcessSheet contract &&
                        (Arrays.stream(contract.bill.materials).anyMatch(FluidParcel::parcel)
                        || Arrays.stream(contract.bill.products).anyMatch(FluidParcel::parcel));
                    List<FluidPort> tanks=wet ? FluidLookup.findAll(world,x,y,z,face.opposite()) : List.of();
                    // A default Interface fronts an entire fluid network. Preserve
                    // the actual endpoint for multi-key previews and receipts.
                    if (!tanks.isEmpty() && other!=null && other.interfaceUnit() && !other.buffered())
                        tanks=List.of(new Stocking.Tank(other,-1));
                    if (port==null && tanks.isEmpty()) continue;
                    if (delivery==null) return new Route(provider,face,target,port,tanks,List.of(),null,null);
                    var press=custom ? null : Arrays.stream(recipe.getInput()).map(q->q.getItemId())
                        .filter(Processing::press).findFirst().orElse(null);
                    if (press!=null && (other==null || Containers.stacks(other.bays()).stream().noneMatch(s->press.equals(s.getItemId())))) {
                        issue="Fit "+press.replace("Lattice_","").replace('_',' ');
                        continue;
                    }
                    var inlets=wet && other!=null && other.interfaceUnit() && other.buffered()
                        ? new Stocking.Items(other).availableAfter(items,tanks) : tanks;
                    var liquids=ProcessFluids.plan(inlets,delivery);
                    if (!items.isEmpty() && (port==null || !port.canInsertAll(items)
                            && items.stream().anyMatch(stack->port.insert(stack,true)<=0))
                            || port!=null && occupied(provider,port,recipe,other,inputs)
                            || liquids==null || wet && ProcessFluids.occupied(provider,tanks,Crafting.products(recipe),inputs)) {
                        issue="Machine occupied or wrong side";
                        continue;
                    }
                    var match=new Route(provider,face,target,port,tanks,List.copyOf(delivery),liquids,
                        turns==null ? null : turns.after(index));
                    if (replay!=null || grid.processors.stream().noneMatch(d->d.usesMachine(target))
                            && !QuantumProcess.busy(grid,target,null)) return match;
                    if (fallback==null) fallback=match;
                }
            }
            // A linked machine can become available while goods wait in transit.
            if (sharing==null && fallback==null && preferred==0 && unavailable!=0) {
                preferred=unavailable;
                deferred=true;
            }
            return fallback;
        }
    }

    private static boolean occupied(Device provider,ItemPort port,CraftingRecipe recipe,Device other,ProviderRules.Inputs inputs) {
        if (other!=null && other.fabricator() && Containers.stacks(other.bays()).stream()
                .anyMatch(s->!press(s.getItemId()) && (provider.access==0 || inputs.contains(s)))) return true;
        if (provider.access==2 && !ItemStack.isEmpty(port.extract(1,inputs::contains,true))) return true;
        // Never attribute pre-existing products to this order.
        var outputs=Crafting.products(recipe);
        return !ItemStack.isEmpty(port.outputsOnly().extract(1,s->provider.access==0
            || outputs.stream().anyMatch(product->product.isStackableWith(s)),true));
    }

    static void received(Device cpu,ItemStack stack,int n) {
        int paid=cpu.expected.change(stack,n,false);
        if (cpu.schedule!=null) cpu.schedule.received(stack,paid);
        cpu.progress-=paid;
        if (cpu.progress==0) {
            if (cpu.process.equals(cpu.job)) {
                if (EmitterPattern.request(cpu.process)) { cpu.pending=0; cpu.schedule=null; cpu.job=""; JobNotice.completed(cpu); }
                else {
                    int batches=Math.min(cpu.pending,cpu.inFlight());
                    for (int i=0;i<batches;i++) Crafting.finishBatch(cpu);
                }
                if (cpu.pending==0 && cpu.reserved!=null) cpu.reserved.justReceived=true;
            }
            cpu.process="";
            cpu.expected=null;
            cpu.dispatchTargets=null;
            cpu.receiptPort=cpu.assemblyReceipt="";
            cpu.status="";
        } else if (EmitterPattern.request(cpu.process)) EmitterPattern.awaiting(cpu,stack);
        if (paid>0 && (cpu.expected==null || cpu.expected.count(stack)==0)) EmitterPattern.refreshDemand(cpu.grid);
        cpu.changed();
    }

    // Pipes can deliver from a different side, including when the machine's
    // output face is inaccessible to the provider. No recipe bay is exposed.
    static ItemPort inlet(Device provider) {
        return new ItemPort() {
            @Override public boolean canExtract() { return false; }
            @Override public ItemStack extract(int n,java.util.function.Predicate<ItemStack> test,boolean simulate) { return null; }
            @Override public int insert(ItemStack stack,boolean simulate) {
                if (provider.returning || !provider.online() || !provider.attached() || FluidParcel.fluid(stack)!=null || !Cell.routable(stack)) return 0;
                return ProviderReturns.receive(provider,stack,null,stack.getQuantity(),simulate);
            }
        };
    }
}
