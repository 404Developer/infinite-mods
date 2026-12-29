package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Native patterns store a server recipe ID and optional material choices. Reloading a pack cannot keep an obsolete
 * recipe alive, and the terminal never accepts an output or a cost from the client. */
public final class Crafting {
    static final KeyedCodec<String> RECIPE = new KeyedCodec<>("LatticeRecipe", Codec.STRING);
    private static long revision = -1;
    private static Map<String, CraftingRecipe> catalogue = Map.of();

    private Crafting() {}

    static synchronized Map<String, CraftingRecipe> recipes() {
        long current = MachineRecipes.revision();
        if (revision != current) {
            var next = new LinkedHashMap<String, CraftingRecipe>();
            for (var type : List.of(BenchType.Crafting, BenchType.StructuralCrafting)) {
                for (var r : MachineRecipes.automatic(type)) {
                    if (r.getInput() == null || r.getInput().length == 0 || r.getOutputs() == null
                            || r.getOutputs().length == 0 || MachineRecipes.burnsFuel(r)
                            || MachineRecipes.heat(r) != MachineRecipes.Heat.NONE
                            || Arrays.stream(r.getInput()).anyMatch(q -> q.getQuantity() <= 0)
                            || Arrays.stream(r.getOutputs()).anyMatch(q -> q.getQuantity() <= 0
                                || q.getItemId() == null || MachineRecipes.chance(q) < 1)) continue;
                    next.put(r.getId(), r);
                }
            }
            FacadeFinishes.addTo(next);
            catalogue = Collections.unmodifiableMap(next);
            revision = current;
        }
        return catalogue;
    }

    /** Server-specific cable finishes for recipe viewers and pattern integrations.
     * These cross-shaped batches are available on the Lattice grid. */
    public static List<CraftingRecipe> facadeRecipes() {
        return recipes().values().stream().filter(FacadeFinishes.class::isInstance).toList();
    }

    static CraftingRecipe find(String id) {
        if (ToolRepair.repair(id)) return ToolRepair.read(id);
        CraftingRecipe r = recipes().get(id);
        return r == null ? Processing.recipes().get(id) : r;
    }

    static CraftingRecipe resolve(Grid grid,String id) {
        return (ProcessSheet.custom(id) || EmitterPattern.request(id) || RecipePattern.variant(id)) && grid!=null ? catalog(grid).get(id) : find(id);
    }

    enum Family {
        Crafting("Encoded"), Processing("Processing"), Smithing("Smithing"), Stonecutting("Stonecutting");
        final String item;
        Family(String kind) { item="Lattice_"+kind+"_Pattern"; }
    }

    static Family family(CraftingRecipe recipe) {
        if (recipe instanceof ToolRepair) return Family.Crafting;
        for (var bench:recipe.getBenchRequirement()) {
            if (bench.type==BenchType.Processing) return Family.Processing;
            if (bench.type==BenchType.StructuralCrafting || "Builders".equals(bench.id)) return Family.Stonecutting;
            if ("Armor_Bench".equals(bench.id) || "Weapon_Bench".equals(bench.id)) return Family.Smithing;
        }
        for (var part:recipe.getInput())
            if ("Lattice_Phase_Template".equals(part.getItemId())) return Family.Smithing;
        var product=recipe.getOutputs()[0].getItemId();
        if (product.startsWith("Lattice_") && (product.endsWith("_Slab") || product.endsWith("_Stairs")
                || product.endsWith("_Wall"))) return Family.Stonecutting;
        return Family.Crafting;
    }

    static boolean encoded(ItemStack stack) {
        return patternItem(stack) && stack.getQuantity()==1;
    }

    static boolean patternItem(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return false;
        if (LatticeAddons.pattern(stack.getItemId())) return true;
        for (Family f:Family.values()) if (f.item.equals(stack.getItemId())) return true;
        return false;
    }

    // Planning and dispatch must accept the same physical patterns as the terminal.
    static boolean offers(Device provider,CraftingRecipe recipe) {
        for (var stack:Containers.stacks(provider.bays())) {
            var candidate=pattern(stack);
            if (candidate!=null && candidate.getId().equals(recipe.getId())) return true;
        }
        return false;
    }

    static CraftingRecipe pattern(ItemStack stack) {
        if (!encoded(stack)) return null;
        if (LatticeAddons.pattern(stack.getItemId())) return LatticeAddons.decode(stack);
        String id;
        try { id=stack.getFromMetadataOrNull(RECIPE); }
        catch (RuntimeException malformed) { return null; }
        if (id==null) return null;
        if (RecipePattern.variant(id)) return RecipeNotes.check(stack,RecipePattern.read(stack,id));
        if (ProcessSheet.custom(id)) {
            var sheet=ProcessSheet.read(stack);
            return sheet!=null && id.equals(sheet.getId()) ? sheet : null;
        }
        var recipe=RecipeNotes.check(stack,find(id));
        // The original, unspecialised pattern is readable on old drives and providers.
        if (recipe==null || stack.getItemId().equals(Family.Crafting.item)) return recipe;
        return family(recipe).item.equals(stack.getItemId()) ? recipe : null;
    }

    /** Display-only preview for provider panels, including removed content.
     * The backing pattern remains in its actual slot until a transfer succeeds. */
    public static ItemStack patternIcon(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return ItemStack.EMPTY;
        var recipe=pattern(stack);
        return recipe==null ? new PatternIssue(stack).icon() : output(recipe);
    }

    public static boolean erase(Device terminal) {
        if (!terminal.kind.equals("Pattern_Terminal") || !terminal.online()
                || !ItemStack.isEmpty(terminal.result().getItemStack((short)0))) return false;
        var input=terminal.bays().getItemStack((short)0);
        if (!encoded(input) || !terminal.bays().removeItemStackFromSlot((short)0,1).succeeded()) return false;
        terminal.result().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
        terminal.changed();
        return true;
    }

    static ItemStack output(CraftingRecipe recipe) {
        if (recipe instanceof EmitterPattern farm) return farm.product;
        return recipe instanceof ProcessSheet sheet ? sheet.bill.products[0] : MachineRecipes.product(recipe.getOutputs()[0]);
    }

    static List<ItemStack> products(CraftingRecipe recipe) {
        if (recipe instanceof EmitterPattern farm) return List.of(farm.product);
        return recipe instanceof ProcessSheet sheet ? List.of(sheet.bill.products) : MachineRecipes.possible(recipe);
    }

    static boolean matches(CraftingRecipe recipe,int index,com.hypixel.hytale.server.core.inventory.MaterialQuantity q,ItemStack stack) {
        if (recipe instanceof ProcessSheet sheet) return sheet.matches(index-1,stack);
        if (recipe instanceof RecipePattern p && p.measure(q)!=null) return p.measure(q).isStackableWith(stack);
        return FluidParcel.fluid(stack)==null && CraftingManager.matches(q.clone(1),stack);
    }

    /** An instruction for a custom process, never a physical canister. */
    public static ItemStack fluidSample(String id,int millibuckets) {
        return FluidParcel.measure(id,millibuckets);
    }

    public static boolean encodeProcess(Device terminal,List<ItemStack> inputs,List<ItemStack> outputs) {
        if (!terminal.kind.equals("Pattern_Terminal") || !terminal.online()) return false;
        var encoded=ProcessSheet.encode(inputs,outputs);
        return encoded!=null && install(terminal,encoded);
    }

    /** Encode alternate item choices at zero-based ingredient positions.
     * Sample quantities have no effect. Each slot consumes its original total. */
    public static boolean encodeProcess(Device terminal,List<ItemStack> inputs,List<ItemStack> outputs,
                                        Map<Integer,List<ItemStack>> alternatives) {
        if (inputs.isEmpty() || inputs.size()>ProcessSheet.INPUTS || outputs.isEmpty()
                || outputs.size()>ProcessSheet.OUTPUTS || !terminal.kind.equals("Pattern_Terminal") || !terminal.online())
            return false;
        var samples=new ItemStack[inputs.size()][0];
        for (var row:alternatives.entrySet()) {
            if (row.getKey()==null || row.getKey()<0 || row.getKey()>=samples.length || row.getValue()==null
                    || row.getValue().size()>InputOptions.LIMIT || row.getValue().stream().anyMatch(s->ItemStack.isEmpty(s))) return false;
            samples[row.getKey()]=row.getValue().toArray(ItemStack[]::new);
        }
        if (inputs.stream().anyMatch(s->ItemStack.isEmpty(s)) || outputs.stream().anyMatch(s->ItemStack.isEmpty(s))) return false;
        var encoded=ProcessSheet.encode(inputs.toArray(ItemStack[]::new),outputs.toArray(ItemStack[]::new),samples);
        return encoded!=null && install(terminal,encoded);
    }

    public static boolean encode(Device terminal, String recipe) {
        if (!terminal.kind.equals("Pattern_Terminal") || !terminal.online()) return false;
        var encoded=encode(recipe);
        return encoded!=null && install(terminal,encoded);
    }

    static ItemStack encode(String recipe) {
        CraftingRecipe r=find(recipe);
        if (r==null) return null;
        var base=new ItemStack(family(r).item).withMetadata(RECIPE, recipe)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(
                output(r).getItem().getTranslationMessage(), Message.raw(r instanceof ToolRepair ? "Repair two matching tools" : family(r)+" pattern   /   " + recipe)));
        return RecipeNotes.attach(base,r);
    }

    /** Stage one ordinary blank. Use the same transfer and return path as
     * the buses so an external inventory changing mid-pull loses no cards. */
    private static void refillBlank(Device terminal) {
        if (!terminal.online() || !terminal.bays().isEmpty()) return;
        var blank=new ItemStack("Lattice_Blank_Pattern");
        if (Machines.move(terminal.grid.world,terminal.pos,terminal.storage(),
                ContainerPort.of(terminal.bays()),1,blank::isStackableWith)>0) terminal.changed();
    }

    static boolean install(Device terminal,ItemStack encoded) {
        short slot=0;
        var output=terminal.result();
        var present=output.getItemStack(slot);
        if (!ItemStack.isEmpty(present)) {
            // A cleared pattern in the output tray can be encoded again.
            if (!present.equals(new ItemStack("Lattice_Blank_Pattern"))
                    || !output.replaceItemStackInSlot(slot,present,encoded).succeeded()) return false;
        } else {
            refillBlank(terminal);
            var current=terminal.bays().getItemStack(slot);
            if (!terminal.online() || !terminal.accepts(current) || !ItemStack.isEmpty(output.getItemStack(slot))
                    || !terminal.bays().removeItemStackFromSlot(slot,1).succeeded()) return false;
            output.setItemStackForSlot(slot,encoded,false);
            if (!encoded(current)) refillBlank(terminal);
        }
        terminal.changed();
        return true;
    }

    static List<Device> providers(Grid grid) {
        return grid.providers.stream().filter(Device::online)
            .sorted(Comparator.comparingInt((Device d)->d.priority).reversed()).toList();
    }

    // Priorities rank alternate recipes. ProviderTurns handles copies of one recipe.
    static Map<String,CraftingRecipe> catalog(Grid grid) {
        if (grid.links.isEmpty()) return installed(grid);
        var peers=Interworld.boards(grid);
        if (peers.stream().allMatch(b->b.patterns().isEmpty())) return installed(grid);

        // Rank each recipe once by its strongest supplier on the entire network.
        // Stable sorting preserves local and slot order on ties. Signal farms
        // have no provider priority and follow even the lowest ranked pattern.
        var suppliers=new java.util.HashMap<String,Integer>();
        var recipes=installed(grid,suppliers);
        for (var board:peers) {
            board.patterns().forEach(recipes::putIfAbsent);
            board.suppliers().forEach((id,info)->suppliers.merge(id,info,Math::max));
        }
        var ordered=new ArrayList<>(recipes.keySet());
        var order=Comparator.<Integer>reverseOrder();
        ordered.sort(Comparator.comparing(suppliers::get,Comparator.nullsLast(order)));
        var sorted=new LinkedHashMap<String,CraftingRecipe>();
        for (var id:ordered) sorted.put(id,recipes.get(id));
        return sorted;
    }

    static Map<String,CraftingRecipe> available(Grid grid) {
        return catalog(grid);
    }

    static Map<String,CraftingRecipe> installed(Grid grid) {
        return installed(grid,null);
    }

    static Map<String,CraftingRecipe> installed(Grid grid,Map<String,Integer> suppliers) {
        var patterns = new LinkedHashMap<String, CraftingRecipe>();
        for (Device d:providers(grid)) {
            for (ItemStack stack : Containers.stacks(d.bays())) {
                CraftingRecipe r = pattern(stack);
                if (r==null) continue;
                patterns.putIfAbsent(r.getId(),r);
                if (suppliers!=null) suppliers.merge(r.getId(),d.priority,Math::max);
            }
        }
        for (var source:grid.emitters) {
            var farm=EmitterPattern.of(source);
            if (farm!=null) patterns.put(farm.getId(),farm);
        }
        return patterns;
    }

    /** Query installed patterns without exposing mutable provider containers. */
    public static Map<String,ItemStack> craftable(Device member) {
        if (member==null || !member.online() || !member.grid.world.isInThread()) return Map.of();
        var result=new LinkedHashMap<String,ItemStack>();
        catalog(member.grid).forEach((id,r)->result.put(id,output(r)));
        return Collections.unmodifiableMap(result);
    }

    /** Match a primary item (with metadata) or measured fluid independently
     * of batch size. Stable ids distinguish recipes with the same product. */
    public static List<String> ordersFor(Device member,ItemStack product) {
        if (ItemStack.isEmpty(product)) return List.of();
        var ids=new ArrayList<String>();
        craftable(member).forEach((key,out)->{
            if (product.isStackableWith(out)) ids.add(key);
        });
        return List.copyOf(ids);
    }

    /** A signal farm can emit this key on demand without crafting inputs. */
    public static boolean canEmit(Device member,ItemStack product) {
        return ordersFor(member,product).stream().anyMatch(EmitterPattern::request);
    }

    /** Immutable local routes for integrations. Mounted providers sharing a
     * cable remain distinct. A full-block provider has no mounting face. */
    public record Source(int x,int y,int z,Direction mount,int priority) {
        private Source(Device d) {
            this(BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),d.host==null ? null : d.face,d.priority);
        }
    }

    /** Take a snapshot on the member's world thread. Routes are ordered by
     * priority. A later job request will resolve the current network again. */
    public static List<Source> localSources(Device member,String order) {
        if (member==null || !member.online() || !member.grid.world.isInThread() || order==null || order.isEmpty())
            return List.of();
        var grid=member.grid;
        if (EmitterPattern.request(order)) {
            var emitter=EmitterPattern.supplier(grid,order);
            return emitter==null ? List.of() : List.of(new Source(emitter));
        }
        var result=new ArrayList<Source>();
        for (var d:providers(grid)) {
            for (var stack:Containers.stacks(d.bays())) {
                var r=pattern(stack);
                if (r==null || !r.getId().equals(order)) continue;
                result.add(new Source(d));
                break;
            }
        }
        return List.copyOf(result);
    }

    public static String emitterOrder(Device source) {
        var farm=EmitterPattern.of(source);
        return farm==null ? "" : farm.getId();
    }

    static Device processor(Grid grid) {
        return grid.nodes.stream().filter(d -> d.cpu() && d.online() && d.pending > 0).findFirst().orElse(null);
    }

    static void cancel(Device cpu) {
        if (cpu.pending>0) LatticeTrace.order(cpu.grid,"cancel requested",cpu.pending);
        cpu.notice=null;
        cpu.schedule=null;
        if (cpu.reserved!=null) cpu.reserved.shipment=null;
        cpu.suspended=false;
        if (cpu.transit!=null) cpu.transit.recall(cpu);
        // The machine already owns its inputs. Late output is a normal
        // deposit. Only goods still held by the CPU can be refunded here.
        var source=EmitterPattern.supplier(cpu.grid,cpu.process);
        cpu.progress = 0;
        cpu.process = "";
        cpu.expected=null;
        cpu.dispatchTargets=null;
        cpu.receiptPort=cpu.assemblyReceipt="";
        cpu.pending = 0;
        if (source!=null && !source.watchIncoming) EmitterPattern.measure(source);
        EmitterPattern.refreshDemand(cpu.grid);
        cpu.job = "";
        cpu.status = "";
        JobInventory.release(cpu);
        cpu.changed();
    }

    /** Stop starting new work. Paid machine batches can still finish and return. */
    public static boolean suspendJob(Device member,boolean suspend) {
        if (!member.online() || member.processor==null || !member.processor.formed()) return false;
        Device owner=member.processor.owner();
        if (owner.pending<=0 || owner.suspended==suspend) return false;
        owner.suspended=suspend;
        if (owner.transit!=null) owner.transit.suspend(suspend);
        owner.changed();
        return true;
    }

    public static boolean cancelJob(Device member) {
        if (!member.online() || member.processor==null || !member.processor.formed()) return false;
        Device owner=member.processor.owner();
        if (owner.pending<=0 && (owner.reserved==null || owner.reserved.shipment==null)) return false;
        cancel(owner);
        return true;
    }

    public static String request(Device terminal, String recipe, int batches) {
        return request(terminal,recipe,batches,null,null,new QuantumJobs.Receipt());
    }

    static String request(Device terminal,String id,int batches,Device processor,QuantumJobs.Cpu remote,QuantumJobs.Receipt receipt) {
        if (!terminal.online() || !(terminal.views() || terminal.conversion() || terminal.kind.equals("Wireless_Access_Point") || terminal.kind.equals("Pattern_Terminal")) || batches<1) return "Offline";
        if (terminal.conversion() && !Monitor.offers(terminal,id)) return "Choose the displayed product";
        return ProcessorSelection.request(terminal.grid,id,batches,processor,remote,receipt);
    }

    static boolean restock(Device bus,java.util.function.Predicate<ItemStack> matches) {
        return restock(bus,matches,0,-1);
    }

    /** A positive amount is a direct outlet request in items or mB. Rapid
     * outlets without a demand request a single full batch. */
    static boolean restock(Device bus,java.util.function.Predicate<ItemStack> matches,int demand,int slot) {
        var grid = bus.grid;
        var choices=available(grid);
        String reason="Install a matching pattern";
        for (var e : choices.entrySet()) {
            if (e.getValue() instanceof ToolRepair || !matches.test(output(e.getValue()))) continue;
            // The requesting stock or export slot already checks its own
            // outstanding order. Other outlets can use another idle CPU.
            // Estimate against the largest idle automation CPU. The final
            // reservation still uses the smallest processor that fits.
            int capacity=0;
            for (var cpu:grid.processors)
                if (cpu.online() && !cpu.occupied() && cpu.processor.accepts(true))
                    capacity=Math.max(capacity,cpu.craftingMemory());
            if (capacity==0) {
                bus.status="No free crafting storage with room";
                return false;
            }
            int perBatch=output(e.getValue()).getQuantity();
            if (perBatch<=0) continue;
            int limit=demand>0 ? Math.ceilDiv(demand,perBatch) : 1;
            var fit=CraftingQuote.fit(grid,choices,e.getKey(),limit,capacity);
            if (fit.batches()==0) {
                reason=fit.quote().reason;
                continue;
            }
            int shipment=demand==0 ? perBatch : Math.min(demand,Math.multiplyExact(fit.batches(),perBatch));
            bus.status = enqueue(grid,e.getKey(),fit.batches(),bus,null,null,fit.quote(),shipment,slot);
            return bus.status.startsWith("Queued");
        }
        bus.status = reason;
        return false;
    }

    static String enqueue(Grid grid,String recipe,int batches,Device requester,Device selected) {
        return enqueue(grid,recipe,batches,requester,selected,null);
    }

    static String enqueue(Grid grid,String recipe,int batches,Device requester,Device selected,java.util.UUID player) {
        return enqueue(grid,recipe,batches,requester,selected,player,null,0,-1);
    }

    static String enqueue(Grid grid,String recipe,int batches,Device requester,Device selected,
                                  java.util.UUID player,CraftingQuote quote,int shipment,int slot) {
        LatticeTrace.order(grid,requester==null ? "requested" : "restock",batches);
        var installed=available(grid);
        if (!installed.containsKey(recipe)) return "Install the encoded pattern in a provider";
        var instruction=installed.get(recipe);
        if (batches<=0 || (long)batches*output(instruction).getQuantity()>Integer.MAX_VALUE) return "Order exceeds item limit";
        if (!Processing.external(instruction) && QuantumWorkshop.capacity(grid)==0
                && !AssemblyDelivery.reachable(grid,instruction)) return "Add an assembler";
        var processors=grid.nodes.stream().filter(d->d.cpu() && d.online() && (selected==null || d==selected))
            .sorted(Comparator.<Device>comparingInt(d->d.mode==(requester==null ? 1 : 2) ? 0 : 1)
                .thenComparingInt(d->requester==null ? -d.craftingThreads() : d.craftingThreads())
                .thenComparingInt(Device::craftingMemory).thenComparingLong(d->d.pos)).toList();
        for (Device d:processors) {
            if (d.occupied() || (selected==null || requester!=null) && !d.processor.accepts(requester!=null)) continue;
            if (quote==null) quote=CraftingQuote.calculate(grid,installed,recipe,batches);
            if (quote.cost.bytes()>memory(d)) continue;
            d.notice=null;
            d.suspended=false;
            d.runId=new Object();
            d.schedule=null;
            d.job = recipe;
            d.pending = batches;
            boolean paid=quote.reserve(d);
            LatticeTrace.estimate(grid,quote,paid);
            LatticeTrace.order(grid,paid ? "reserved" : d.pending>0 ? "waiting for ingredients" : "unable to reserve",batches);
            if (paid && requester!=null && requester.interfaceUnit())
                InterfaceOrders.commission(d,requester,output(instruction).withQuantity(shipment),slot);
            else if (paid && requester!=null && TransferBus.exporter(requester)) {
                var product=output(installed.get(recipe));
                TransferBus.commission(d,requester,shipment>0 ? product.withQuantity(shipment) : product,slot);
            }
            d.status = paid ? "Reserved" : quote.reason;
            // A port may have changed during the simulated withdrawal. A
            // failed automatic request must not later run as a player order.
            if (!paid && requester!=null && d.pending>0) {
                d.pending=0;
                d.job="";
                d.changed();
            }
            if (d.pending==0) return d.status;
            if (player!=null) d.notice=JobNotice.create(player,output(installed.get(recipe)),batches);
            d.changed();
            return "Queued " + batches + " batches";
        }
        if (quote!=null) return "Needs "+quote.cost.bytes()+" B of crafting storage";
        return selected!=null ? "Selected CPU is busy, too small or restricted" : "No free crafting storage with room";
    }

    private static int memory(Device cpu) {
        return cpu.craftingMemory();
    }

    static void finishBatch(Device cpu) {
        if (--cpu.pending==0) {
            cpu.suspended=false;
            cpu.schedule=null;
            LatticeTrace.order(cpu.grid,"finished",0);
            cpu.job="";
            JobNotice.completed(cpu);
        }
        else if (cpu.reserved!=null)
            cpu.job=cpu.reserved.routes.getOrDefault(CraftingQuote.boundary(cpu.pending),cpu.job);
    }

    static void work(Device cpu) {
        if (cpu.pending>0 && !JobInventory.current(cpu)) { cancel(cpu); return; }
        cpu.assemblyStarts=cpu.craftingThreads();
        if (cpu.transit!=null) {
            cpu.transit.receive(cpu);
            if (cpu.transit!=null && !cpu.suspended && cpu.transit.canExpand()
                    && (!cpu.job.equals(cpu.process) || cpu.pending>cpu.inFlight())
                    && !EmitterPattern.request(cpu.process)) {
                var choices=available(cpu.grid);
                var active=choices.get(cpu.process);
                if (active!=null) Processing.distribute(cpu,active,choices,cpu.assemblyStarts);
            }
            return;
        }
        if (cpu.pending>0 && cpu.suspended && cpu.progress==0) return;
        if (cpu.pending==0) {
            JobInventory.release(cpu);
            return;
        }
        var grid = cpu.grid;
        var patterns = available(grid);
        var job=EmitterPattern.restore(cpu.job,patterns);
        var process=EmitterPattern.restore(cpu.process,patterns);
        if (!job.equals(cpu.job) || !process.equals(cpu.process)) {
            cpu.job=job;
            cpu.process=process;
            cpu.changed();
        }
        var recipe = patterns.get(cpu.job);
        if (cpu.progress > 0) {
            var active = patterns.get(cpu.process.isEmpty() ? cpu.job : cpu.process);
            if (!cpu.assemblyReceipt.isEmpty()) AssemblyDelivery.follow(cpu,cpu.destination,cpu.assemblyReceipt);
            else if (active == null || !Processing.external(active)) { cpu.status="Missing process pattern"; return; }
            else Processing.work(cpu,active,null);
            if (cpu.progress>0 && !cpu.suspended && active!=null)
                Processing.distribute(cpu,active,patterns,cpu.assemblyStarts);
            return;
        }
        int assemblers=QuantumWorkshop.capacity(grid), parallel=cpu.assemblyStarts;
        if (recipe == null || assemblers == 0 && !Processing.external(recipe) && !AssemblyDelivery.reachable(grid,recipe)) {
            cpu.status = recipe == null ? "Missing pattern" : "Missing assembler";
            return;
        }
        if (cpu.reserved==null) {
            var quote=CraftingQuote.calculate(grid,patterns,cpu.job,cpu.pending);
            if (!quote.reserve(cpu)) {
                cpu.status=quote.reason;
                return;
            }
        }
        for (int i = 0; i < Math.max(1,Math.min(assemblers, parallel)) && cpu.pending > 0; i++) {
            recipe=patterns.get(cpu.job);
            if (recipe==null) { cpu.status="Missing pattern"; return; }
            Plan plan = next(grid,recipe,patterns,memory(cpu),cpu,List.of());
            if (!plan.ready) {
                cpu.status=plan.reason;
                Processing.whileAssembling(cpu,plan);
                return;
            }
            if (plan.station!=null) {
                if (plan.batch.assembly.send(cpu,plan,plan.instruction))
                    Processing.distribute(cpu,plan.instruction,patterns,parallel-1);
                return;
            }
            if (plan.machine != null) {
                if (plan.steps > 1 && assemblers == 0) { cpu.status = "Missing assembler"; return; }
                Processing.work(cpu,plan.machine,plan);
                return;
            }
            cpu.status = commit(grid,plan);
            if (!cpu.status.isEmpty()) {
                Processing.whileAssembling(cpu,plan);
                return;
            }
            if (plan.intermediate) { cpu.changed(); return; }
            finishBatch(cpu);
            if (cpu.pending==0) JobInventory.release(cpu);
            cpu.changed();
        }
    }

    public static String craft(Device terminal, String recipe) {
        return craft(terminal,recipe,null);
    }

    static String craft(Device terminal,String recipe,TerminalRecipient recipient) {
        return craft(terminal,recipe,recipient,CraftTarget.SYSTEM);
    }

    static String craft(Device terminal,String recipe,TerminalRecipient recipient,CraftTarget target) {
        if (!terminal.online() || !(terminal.kind.equals("Crafting_Terminal") || terminal.kind.equals("Wireless_Access_Point"))) return "Offline";
        CraftingRecipe r = recipes().get(recipe);
        if (r==null) return "Recipe unavailable";
        if (terminal.grid.storage.itemBuses()) return BusRecipe.craft(terminal,r,recipient,target);
        if (!target.system()) {
            // Inventory output needs no free cell space. Stage the entire bill
            // against one snapshot and roll the bag back if the cells change.
            var bag=target.stage(products(r));
            if (bag==null) return target.full();
            var inputs=RecipeStock.payment(terminal,r);
            if (inputs==null) return "Check ingredients and filters";
            var grid=terminal.grid;
            var cells=grid.storage.new Batch(false);
            for (var stack:inputs)
                if (cells.change(stack,null,stack.getQuantity(),false)!=stack.getQuantity()) return "Stock changed";
            var debit=new Power.Ticket();
            boolean made=false;
            try {
                if (!grid.pay(Power.craftingCost(1),debit)) return "Waiting for power";
                made=SlotEdit.commitWith(cells::commit,bag);
                return made ? "" : "Stock or inventory changed";
            } finally { debit.settle(made); }
        }
        return commit(terminal.grid,next(terminal.grid,r,Map.of(),1024,null,CellWorkbench.filters(terminal,null)));
    }

    // On reaching a physical machine, discard the parent simulation. Replan only
    // the inputs for that delivery, then reconsider the parent after collection.
    // This never bills items staged for the parent while its child is in flight.
    private static Plan next(Grid grid,CraftingRecipe recipe,Map<String,CraftingRecipe> patterns,
                             int memory,Device cpu,List<CellRules> views) {
        Set<String> path = new HashSet<>();
        for (;;) {
            var plan = new Plan(grid,patterns,memory,cpu);
            plan.views=views;
            if (!path.add(recipe.getId())) {
                plan.reason = "Circular process pattern";
                return plan;
            }
            plan.ready = plan.make(recipe);
            if (plan.waiting == null) {
                plan.intermediate=path.size()>1;
                return plan;
            }
            recipe = plan.waiting;
        }
    }

    static String commit(Grid grid, Plan plan) {
        if (!plan.ready) return plan.reason;
        return QuantumWorkshop.commit(grid,plan);
    }

    static String pay(Grid grid,Plan plan) {
        var debit=new Power.Ticket();
        var bill=plan.owner==null ? null : TransferPower.pattern(plan.owner,plan.batch.inputVolume);
        long due=bill==null ? Power.craftingCost(plan.steps) : bill.amount();
        if (!grid.pay(due,debit)) return "Waiting for power";
        boolean committed=false;
        try { committed=plan.batch.commit(); }
        finally { debit.settle(committed); }
        if (!committed) return "Storage changed";
        if (bill!=null) TransferPower.settle(plan.owner,bill);
        plan.dispatched();
        return "";
    }

    /** Make at most one top-level batch in a transaction, recursively satisfying
     * missing inputs. CPU transactions stage only their private inventory. */
    static final class Plan {
        CraftingRecipe waiting, machine, instruction, primary;
        // While another ingredient is blocked, it has first call on its inputs.
        Plan blocked;
        Device sender,station;
        final Device owner;
        final boolean shared,localHeads;
        boolean ready,intermediate,directOnly,inputsOnly;
        final List<ItemStack> delivery = new ArrayList<>();
        final Storage.Batch batch;
        final Map<String, CraftingRecipe> patterns;
        final Set<String> active = new HashSet<>();
        final List<String> starts=new ArrayList<>();
        final Map<String,String> routes;
        final List<Device> providers;
        private List<CellRules> views=List.of();
        Device used;
        Runnable advance;
        final Set<QuantumWorkshop.Offer> permissions=new HashSet<>();
        final List<QuantumWorkshop.Offer> remote;
        final int pending;
        final String order;
        int remaining, steps;
        String reason = "Missing ingredients";

        Plan(Grid grid, Map<String, CraftingRecipe> patterns, int memory,Device cpu) {
            this.patterns = patterns;
            providers=cpu==null ? null : Crafting.providers(grid);
            remote=cpu==null ? List.of() : QuantumWorkshop.peers(grid);
            owner=cpu;
            localHeads=cpu!=null && QuantumWorkshop.local(grid)>0;
            shared=cpu==null || localHeads || remote.stream().anyMatch(o->o.throughput>0 && o.live());
            batch = grid.storage.new Batch(false,cpu);
            routes=cpu==null || cpu.reserved==null ? Map.of() : cpu.reserved.routes;
            // The CPU decrements pending only after all receipts in a group
            // settle. A new start needs the next unassigned pair or option.
            int running=cpu!=null && cpu.progress>0 && cpu.job.equals(cpu.process) ? cpu.inFlight() : 0;
            pending=cpu==null ? 0 : Math.max(0,cpu.pending-running);
            order=cpu==null ? "" : cpu.job;
            remaining = memory;
        }

        private String supplier(String key) {
            String chosen=routes.get(key);
            if (chosen==null || owner==null || owner.schedule==null) return chosen;
            for (int i=1;owner.schedule.dispatches.getOrDefault(chosen,Long.MAX_VALUE)
                    <=java.util.Collections.frequency(starts,chosen);i++) {
                String next=routes.get(CraftingQuote.alternate(key,i));
                if (next==null) break;
                chosen=next;
            }
            return chosen;
        }

        void dispatched() {
            if (owner!=null && owner.schedule!=null) starts.forEach(owner.schedule::dispatched);
            if (advance!=null) advance.run();
            if (used!=null) ProviderRules.sent(used,null);
        }

        private boolean permitted(CraftingRecipe r) {
            if (providers==null) return true;
            // Plan a child independently even if every isolated provider is
            // currently locked. Another quoted branch may still be ready.
            if (station!=null || !active.isEmpty()) { waiting=r; return false; }
            var turns=new ProviderTurns(owner.grid,r,providers,shared ? remote : List.of());
            for (int i=0;i<turns.size();i++) {
                var source=turns.at(i);
                var d=source.provider();
                if (d==null) {
                    var peer=source.peer();
                    if (!peer.offered()) continue;
                    permissions.add(peer);
                } else {
                    if (!ProviderRules.open(d)) continue;
                    if (!shared) {
                        // A directional provider can drive its own isolated neighbour.
                        var other=AssemblyDelivery.target(d);
                        if (other==null) continue;
                        sender=d;
                        station=other;
                        instruction=r;
                        batch.assembly=new AssemblyDelivery(d);
                    } else {
                        used=d;
                    }
                }
                advance=turns.after(i);
                return true;
            }
            return false;
        }

        boolean make(CraftingRecipe recipe) {
            primary=recipe;
            var work=new ArrayDeque<BooleanSupplier>();
            work.push(()->visit(recipe,work));
            while (!work.isEmpty()) if (!work.pop().getAsBoolean()) return false;
            return true;
        }

        private boolean visit(CraftingRecipe recipe,ArrayDeque<BooleanSupplier> work) {
            boolean external = Processing.external(recipe);
            if (!external && !inputsOnly && !permitted(recipe)) {
                reason=shared ? "Provider locked" : "Check provider and assembler";
                return false;
            }
            if (external && !active.isEmpty()) {
                waiting = recipe;
                return false;
            }
            if (!active.add(recipe.getId())) {
                reason = "Circular pattern";
                return false;
            }
            steps++;
            if ((remaining -= 8 + recipe.getInput().length) < 0) {
                reason = "Pattern exceeds processor budget";
                return false;
            }
            starts.add(recipe.getId());
            if (recipe instanceof ToolRepair repair) {
                if (!repair.execute(batch,routes,pending)) { reason="Check reserved tool pair"; return false; }
                active.remove(recipe.getId());
                return true;
            }
            var inputs = new ArrayList<>(MachineRecipes.ingredients(recipe));
            inputs.sort(Comparator.comparing(q -> q.getItemId() == null));
            var allocation=recipe instanceof ProcessSheet sheet && sheet.bill.options!=null
                ? new InputAllocation(sheet,recipe.getId().equals(order) ? pending : 1,batch.entries(),null,null) : null;
            var containers=new ArrayList<ItemStack>();
            work.push(()->finish(recipe,containers,external));
            for (int i=inputs.size()-1;i>=0;i--) {
                int index=i+1;
                var q=inputs.get(i);
                work.push(()->take(recipe,external,q,index,allocation,containers,work));
            }
            return true;
        }

        private boolean take(CraftingRecipe recipe,boolean external,MaterialQuantity q,int index,InputAllocation allocation,
                             List<ItemStack> containers,ArrayDeque<BooleanSupplier> work) {
            if (external && !(recipe instanceof ProcessSheet) && Processing.press(q.getItemId())) return true;
            int need = q.getQuantity();
            if (allocation!=null && allocation.assigned(index-1)) {
                for (var lot:allocation.take(index-1,need)) {
                    if (batch.change(lot,null,lot.getQuantity(),false)!=lot.getQuantity()) {
                        reason="Recheck reserved alternatives";
                        return false;
                    }
                    delivery.add(lot);
                    need-=lot.getQuantity();
                }
            }
            if (recipe instanceof ProcessSheet sheet && FluidParcel.parcel(sheet.bill.materials[index-1])) {
                for (var full:sheet.options(index-1)) {
                    int volume=InputOptions.volume(sheet.bill.materials[index-1],full);
                    int count=need/volume;
                    if (count==0) continue;
                    if (allocation!=null && allocation.reserved(full)>0) {
                        long held=batch.entries().stream().filter(e->full.isStackableWith(e.sample()))
                            .mapToLong(Storage.Entry::amount).sum();
                        count=Math.clamp(held-allocation.reserved(full),0,count);
                    }
                    int used=count==0 ? 0 : batch.change(full,null,count,false);
                    if (used>0) delivery.add(full.withQuantity(used));
                    need-=used*volume;
                }
            }
            if (recipe instanceof RecipePattern p && p.mixture(q)!=null) {
                var exchange=p.mixture(q);
                int full=batch.change(exchange.full(),null,need/exchange.unit(),false);
                if (full>0) containers.add(exchange.empty().withQuantity(full));
                need-=full*exchange.unit();
            }
            return supply(recipe,external,q,index,allocation,need,work);
        }

        // Retrying an input after an intermediate completes must not charge
        // an alternative stack, drain a bucket or return a container twice.
        private boolean supply(CraftingRecipe recipe,boolean external,MaterialQuantity q,int index,InputAllocation allocation,
                               int need,ArrayDeque<BooleanSupplier> work) {
            if (need==0) return true;
            var candidates=batch.entries();
            if (recipe instanceof ProcessSheet sheet && sheet.tool(index-1)!=null)
                candidates=candidates.stream().filter(e->sheet.tool(index-1).accepts(e.sample()))
                    .sorted(java.util.Comparator.comparingDouble(e->e.sample().getDurability())).toList();
            for (var e : candidates) {
                if (matches(recipe,index,q,e.sample()) && CellWorkbench.visible(views,e.sample(),null)) {
                    int limit=allocation==null ? need : Math.clamp(e.amount()-allocation.reserved(e.sample()),0,need);
                    if (limit==0) continue;
                    int used = batch.change(e.sample(), null, limit, false);
                    if (external && used > 0) delivery.add(e.sample().withQuantity(used));
                    need -= used;
                    if (need == 0) break;
                }
            }
            if (need == 0) return true;
            if (directOnly) return false;
            String route=supplier(recipe.getId()+"/"+index);
            CraftingRecipe sub=route==null ? patterns.values().stream()
                .filter(r->!(r instanceof ToolRepair) && !active.contains(r.getId()) && matches(recipe,index,q,output(r)))
                .findFirst().orElse(null) : patterns.get(route);
            if (route!=null && (sub==null || !matches(recipe,index,q,output(sub)))) {
                reason="Missing selected pattern";
                return false;
            }
            if (sub == null) {
                reason = views.isEmpty() ? "Need " + need + " × " + (q.getItemId() == null ? "matching resource" : q.getItemId())
                    : "Check stock and View Cells";
                return false;
            }
            int left=need;
            work.push(()->supply(recipe,external,q,index,allocation,left,work));
            work.push(()->visit(sub,work));
            return true;
        }

        private boolean finish(CraftingRecipe recipe,List<ItemStack> containers,boolean external) {
            if (inputsOnly) return true;
            if (external) {
                machine = recipe;
                if (delivery.isEmpty() && !(recipe instanceof EmitterPattern)) { reason = "Unsupported process"; return false; }
                return true;
            }
            containers.addAll(MachineRecipes.possible(recipe));
            for (ItemStack out : containers) {
                if (batch.change(out, null, out.getQuantity(), true) != out.getQuantity()) {
                    reason = "No room for " + out.getItemId();
                    return false;
                }
            }
            active.remove(recipe.getId());
            return true;
        }
    }
}
