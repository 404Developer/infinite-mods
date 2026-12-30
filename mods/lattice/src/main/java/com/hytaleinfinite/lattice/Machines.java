package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;

final class Machines {
    private static final int TURN=160, RECIPE=1600, THRESHOLD=RECIPE-1;
    private Machines() {}

    static long turnCrank(Device d) {
        if (d==null || d.power==null || !d.kind.equals("Crank")) return 0;
        boolean linked=d.grid!=null && d.grid.current() && d.grid.supplies(d);
        long n=(linked ? d.networkEnergy() : d.power).insert(TURN,false);
        if (n>0) {
            if (!linked) d.changed();
            // A mechanical hand can press repeatedly within one revolution.
            // Keep the handle turning without a long backlog of visual turns.
            d.nextTurn=true;
            if (d.grid!=null && d.grid.world.isInThread() && d.attached()) crankDisplay(d);
        }
        return n;
    }

    static void crankDisplay(Device d) {
        if (d.crankMotion!=null && !d.crankMotion.status().closed()) return;
        var world=d.grid.world;
        if (!d.nextTurn) {
            // A save can contain the active model but no running task.
            Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),Blocks.DEFAULT_STATE);
            return;
        }
        d.nextTurn=false;
        int duration=Math.max(1,Math.round(world.getTps()*.5f));
        d.crankMotion=d.schedule(duration,duration,false,(device,elapsed)->{
            if (device.nextTurn) {
                device.nextTurn=false;
                return GridTask.Rate.SAME;
            }
            device.crankMotion.close();
            device.crankMotion=null;
            Blocks.setState(world,BlockPos.x(device.pos),BlockPos.y(device.pos),BlockPos.z(device.pos),Blocks.DEFAULT_STATE);
            return GridTask.Rate.SLEEP;
        });
        Blocks.setState(world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),"Turning");
    }

    static boolean signal(World world, long p) {
        return SignalInputs.level(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) > 0;
    }

    static boolean enabled(Device d) {
        if (d.mode==3) return d.has("Signal") && d.pulse;
        return d.mode == 0 || MachineSignals.sampled(d) && signal(d.grid.world, d.pos) == (d.mode == 1);
    }

    static boolean chargeable(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && Rechargeable.find(stack.withQuantity(1))!=null;
    }

    static boolean accepts(Device d, ItemStack stack) {
        if (d.kind.equals("Charger") && chargeable(stack)) return true;
        if (d.kind.equals("Vibration_Chamber")) return fuelSteps(stack)>0;
        if (d.inscriber()) {
            for (short i=0;i<3;i++) {
                var old=d.bays().getItemStack(i);
                if ((ItemStack.isEmpty(old) || old.isStackableWith(stack)) && PressPort.fits(d.bays(),i,stack)) return true;
            }
            return false;
        }
        return MachineRecipes.of("Lattice_" + d.kind).stream()
            .anyMatch(r -> MachineRecipes.ingredients(r).stream().anyMatch(q -> stack.getItemId().equals(q.getItemId())));
    }

    // Use the same Fuel resource as Hytale furnaces, Kinetic burners and
    // Circuitry generators. Preserve the existing 80 steps per charcoal.
    static int fuelSteps(ItemStack stack) {
        if (!Cell.storable(stack)) return 0;
        if (FluidContainers.LAVA.equals(stack.getItemId())) return 1000; // 20,000 fuel ticks per full measure.
        var item=stack.getItem();
        if (item==null || item.getResourceTypes()==null) return 0;
        for (var type:item.getResourceTypes()) if (MachineRecipes.FUEL.equals(type.id)) {
            double quality=item.getFuelQuality();
            if (!Double.isFinite(quality) || quality<=0) return 0;
            return Math.clamp(Math.round(quality*(80.0/6.0)),1,Integer.MAX_VALUE/2);
        }
        return 0;
    }

    static void generate(Device d) {
        if (d.kind.equals("Creative_Energy_Cell")) d.power.insertInternal(d.power.getCapacity(),false);
        else if (d.kind.equals("Vibration_Chamber")) ChamberBurn.generate(d);
        else if (d.kind.equals("Energy_Cell") || d.kind.equals("Dense_Energy_Cell")) {
            // Remote draws and external power ports can change a cell even
            // while its local data network has no channels or has shut down.
            long energy=d.power.getAmount(), capacity=d.power.getCapacity();
            int banks=(int)(4*Math.min(1,energy/(double)capacity+.01));
            Blocks.setState(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),
                banks==0 ? Blocks.DEFAULT_STATE : "Charge"+banks);
            d.status=energy+" / "+capacity+" E";
        }
    }

    static void run(Device d) {
        if (d.lab()) Laboratory.step(d);
        else if (d.chest()) RackPort.retry(d);
        else if (d.charge()) PulseCharge.tick(d);
        else if (d.condenser()) Condenser.work(d);
        else if (d.spatial()) SpatialTransfer.tick(d);
        else if (d.cpu()) Crafting.work(d);
        else if (d.provider()) ProviderReturns.flush(d);
        else if (d.emitter() || d.kind.equals("Storage_Monitor") || d.conversion()) measure(d);
        else if (d.io() && MachineSignals.armed(d)) CellIO.pulse(d);
        else if (d.kind.equals("Light_Detector")) {
            var sample=LightReading.at(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos)+1,BlockPos.z(d.pos));
            d.emission=sample.level();
            d.status="Light   /   "+d.emission+"   Block "+Math.max(sample.source(),sample.spread())+"   Sky "+sample.sky();
        }
        else if (d.kind.equals("Growth_Accelerator")) PrismGrowth.pulse(d);
        else if (d.bus() && enabled(d)) {
            switch (d.kind) {
                case "Import_Bus", "Export_Bus", "Fluid_Import_Bus", "Fluid_Export_Bus" -> {
                    if (!d.adaptiveTransfers() || d.mode==3) TransferBus.run(d);
                }
                case "Formation_Plane" -> Planes.run(d);
                case "Annihilation_Plane" -> {
                    if (d.mode==3) Planes.run(d);
                    else if (d.obstruction!=null && d.obstruction.cleared(d)) d.transferDelay=1;
                }
            }
        }
    }

    // Previewing an input must leave paid progress alone. On a real change
    // the old operation can continue only while its recipe still matches.
    static void validateOperation(Device d) {
        if (!d.fabricator() || d.progress<=0) return;
        if (d.inscriber()) { InscriberCycle.validate(d); return; }
        var contents=Containers.stacks(d.bays());
        for (var recipe:MachineRecipes.of("Lattice_"+d.kind)) {
            if (recipe.getId().equals(d.job) && inputs(recipe,contents)!=null) return;
        }
        d.progress=0;
        d.job="";
    }

    static int[] inputs(com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe recipe,
                                List<ItemStack> contents) {
        var used=MachineRecipes.take(MachineRecipes.ingredients(recipe),contents);
        if (used==null) return null;
        // Grinding recipes must not steal the middle ingredient of a press
        // assembly. Also reject incompatible tooling on either side of a print.
        for (int i=0;i<used.length;i++) if (used[i]==0) {
            boolean duplicate=false;
            for (int j=0;j<used.length;j++) if (used[j]>0 && contents.get(i).isStackableWith(contents.get(j))) {
                duplicate=true;
                break;
            }
            if (!duplicate) return null;
        }
        return used;
    }

    static void chargerDisplay(Device d) {
        // A transfer can consume the last available energy. The tick that
        // performed it still counts, and the next idle tick clears the loop.
        String state=d.charging ? "Charging" : !d.result().isEmpty() ? "Ready" : Blocks.DEFAULT_STATE;
        Blocks.setState(d.grid.world,BlockPos.x(d.pos),BlockPos.y(d.pos),BlockPos.z(d.pos),state);
    }

    // Saves made before the reservoir used five prepaid steps of 20 E.
    // Only the matching recipe may redeem that work.
    static long chargeCost(Device d) {
        if (d.bays().isEmpty()) return RECIPE;
        long cost=Power.operatingCost(RECIPE-20L*Math.clamp(d.progress,0,4));
        // The refill cutoff is one unit below the nominal recipe price.
        // Only that exact balance is debited. A full socket still pays 1,600.
        return cost==RECIPE && d.power!=null && d.power.getAmount()==THRESHOLD ? THRESHOLD : cost;
    }

    /** The single Charger tray accepts one tool or a stack of recipe inputs.
     * Keep the animation, panel and paid operation on the same output preview.
     * Both stacks are immutable. A changed recipe or either slot invalidates it. */
    record ChargeSelection(long revision,ItemStack input,ItemStack output,String key,int count,
                           ItemStack product,boolean blocked) {}

    static ChargeSelection selection(Device d) {
        var input=d.bays().getItemStack((short)0);
        var output=d.result().getItemStack((short)0);
        long revision=MachineRecipes.revision();
        var cached=d.chargeSelection;
        if (cached!=null && cached.input==input && cached.output==output && cached.revision==revision) return cached;
        if (!ItemStack.isEmpty(input)) {
            for (var recipe:MachineRecipes.of("Lattice_Charger")) {
                var amounts=inputs(recipe,List.of(input));
                if (amounts==null) continue;
                var products=MachineRecipes.possible(recipe);
                if (products.size()!=1) break;
                return d.chargeSelection=new ChargeSelection(revision,input,output,recipe.getId(),amounts[0],
                    products.getFirst(),!Containers.fits(d.result(),products));
            }
        }
        return d.chargeSelection=new ChargeSelection(revision,input,output,"",0,null,false);
    }

    // At 1,599 E the socket stops refilling. A higher configured price
    // must be able to draw the remainder from the network at that point.
    static long chargeAvailable(Device d,long cost) {
        if (d.power==null) return 0;
        long stored=d.power.getAmount();
        if (stored>=THRESHOLD && cost>RECIPE && d.online()) stored=d.operatingEnergy();
        return Math.min(stored,cost);
    }

    static String chargerSummary(Device d) {
        var input=d.bays().getItemStack((short)0);
        if (!ItemStack.isEmpty(input)) {
            var tool=Rechargeable.find(input);
            if (tool!=null) return tool.stored()+" / "+tool.capacity()+" E";
        } else if (!d.result().isEmpty()) return "Ready";
        long cost=chargeCost(d);
        return chargeAvailable(d,cost)+" / "+cost+" E";
    }

    /** Charge from a 20 Hz clock. The shared Rechargeable contract specifies
     * an intake limit per service step, so foreign gear keeps the pack's
     * four-tick interval. Lattice batteries accrue their per-tick allowance. */
    static void chargerTick(Device d,int ticks) {
        var input=d.bays().getItemStack((short)0);
        boolean empty=ItemStack.isEmpty(input);
        if (!d.online() || d.power==null) {
            if (empty || d.chargerInput!=input) d.chargeCycle=null;
            d.chargeSelection=null;
            d.charging=false;
            if (d.chargeCycle==null) {
                d.chargerInput=null;
                d.transferPeriod=d.transferDelay=0;
            }
            return;
        }
        var polling=LatticeSettings.chargerPolling();
        if (d.chargerInput!=input || d.transferPeriod<=0) {
            d.chargeCycle=null;
            d.chargerInput=input;
            d.chargerGear=!empty && Rechargeable.find(input)!=null;
            d.chargerExternal=d.chargerGear && PoweredTools.rechargeable(input)==null;
            d.transferPeriod=d.transferDelay=d.chargerExternal ? 4 : polling.initial();
            d.charging=false;
        }
        boolean work=!empty;
        if (empty) {
            d.chargeSelection=null;
            d.charging=false;
            validateOperation(d);
            d.status=d.result().isEmpty() ? "" : "Ready";
        } else if (!d.chargerGear) {
            long cost=chargeCost(d);
            var batch=selection(d);
            work=batch.product!=null && !batch.blocked
                && (d.power.getAmount()>=Math.min(cost,THRESHOLD) ? chargeAvailable(d,cost)>=cost : d.grid.energy()>0);
            d.charging=work;
        }
        // An idle or output-blocked Charger can still prepare its private
        // reserve. Never roll a recipe, animate or play the hum for that.
        if (!work && (d.power.getAmount()>=THRESHOLD || !d.grid.supplied())) return;
        int speed=!work || d.chargerGear ? 1 : switch(d.upgrades("Speed")) { case 0 -> 1; case 1 -> 2; case 2 -> 3; default -> 5; };
        if (work && !d.chargerGear) ChargerCycle.run(d,selection(d).key,ticks*speed);
        d.transferDelay-=ticks*speed;
        while (d.transferDelay<=0 && d.online()) {
            int elapsed=d.transferPeriod;
            if (!d.chargerExternal) d.transferPeriod=polling.adjust(elapsed,true);
            d.transferDelay+=d.transferPeriod;
            if (work) {
                if (d.chargerGear) {
                    d.charging=false;
                    PoweredTools.charge(d,input,elapsed);
                } else process(d);
            }
            refillCharger(d);
            if (!work) continue;
            var next=d.bays().getItemStack((short)0);
            if (ItemStack.isEmpty(next)) {
                d.chargerInput=null;
                d.transferPeriod=d.transferDelay=0;
                d.charging=false;
                return;
            }
            if (!input.getItemId().equals(next.getItemId())) return;
            input=d.chargerInput=next;
            // A stack has another, independently timed, operation waiting.
            if (!d.chargerGear && d.chargeCycle==null) return;
        }
        if (work && d.chargeCycle!=null) d.chargeCycle.update(d,Math.min(chargeCost(d),THRESHOLD)-d.power.getAmount());
    }

    /** One intake after each poll, including the one that completes an item.
     * Leave extra room in the shared pack's socket for direct external power. */
    private static void refillCharger(Device d) {
        long current=d.power.getAmount();
        if (current>=THRESHOLD || !d.grid.supplied()) return;
        var ticket=new Power.Ticket();
        long drawn=d.grid.draw(Math.min(800,RECIPE-current),false,true,ticket);
        if (drawn==0) return;
        long stored;
        synchronized (Interworld.class) {
            // Recheck the limit after the grid debit. A direct feed can
            // have filled this socket while its network was paying.
            var reserve=d.power.reserve;
            stored=reserve.deposit(Math.min(drawn,Math.max(0,RECIPE-reserve.available())),false,true);
        }
        ticket.spend(stored);
        if (stored>0) d.powerChanged();
    }

    private static boolean finishCharge(Device d,String recipe) {
        if (!recipe.equals(d.job)) {
            d.job=recipe;
            d.progress=0;
        }
        long cost=chargeCost(d);
        if (chargeAvailable(d,cost)>=cost && d.chargeCycle.ready() && d.operate(cost)) {
            d.charging=false;
            d.job="";
            d.status="Ready";
            return true;
        }
        d.status=chargerSummary(d);
        return false;
    }

    private static void process(Device d) {
        var batch=selection(d);
        if (batch.product==null) {
            if (d.progress>0) {
                d.progress=0;
                d.changed();
            }
            return;
        }
        if (batch.blocked || !finishCharge(d,batch.key)) return;
        if (batch.count>0 && !batch.input.getItemId().endsWith("_Press"))
            d.bays().removeItemStackFromSlot((short)0,batch.count);
        ContainerPort.of(d.result()).insert(batch.product,false);
        d.chargeCycle=null;
        ChargerCycle.release(d);
        d.progress=0;
    }

    static int move(World world, long pos, ItemPort source, ItemPort destination, int limit, Predicate<ItemStack> test) {
        return move(world,pos,source,destination,limit,test,null);
    }

    static int move(World world,long pos,ItemPort source,ItemPort destination,int limit,Predicate<ItemStack> test,TransferPower power) {
        var offer = source.extract(limit, s -> test.test(s) && destination.previewInsertFrom(source,s.withQuantity(Math.min(s.getQuantity(), limit))) > 0, true);
        if (ItemStack.isEmpty(offer)) return 0;
        int room = Math.min(offer.getQuantity(),destination.previewInsertFrom(source,offer));
        if (room<=0) return 0;
        if (power!=null) return power.move(room,false,n->deliver(world,pos,source,destination,offer,n));
        return deliver(world,pos,source,destination,offer,room);
    }

    private static int deliver(World world,long pos,ItemPort source,ItemPort destination,ItemStack offer,int room) {
        var taken = source.extract(room, offer::isStackableWith, false);
        if (ItemStack.isEmpty(taken)) return 0;
        int count = destination.insert(taken, false);
        // An external inventory listener can invalidate a planned delivery mid-transfer.
        int left = taken.getQuantity() - count;
        if (left > 0) {
            left -= StockTransfer.insert(source,taken.withQuantity(left),false);
            if (left > 0) DroppedItems.scatter(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
                List.of(taken.withQuantity(left)));
        }
        return count;
    }

    private static int thresholdOutput(Device d,long value) {
        return (value>=d.threshold())!=(d.mode==1) ? SignalInputs.MAX : 0;
    }

    static void measure(Device d) {
        if (EmitterPattern.enabled(d)) { EmitterPattern.measure(d); return; }
        long revision=d.grid.stockRevision;
        String id = d.display() ? Monitor.fluid(d) : EmitterPattern.fluid(d);
        long value;
        if (d.kind.equals("Energy_Emitter")) {
            value=d.grid.energy();
            // Signal cables can sample the same endpoint once per neighbour.
            // Reuse the text only if configuration, value and output still agree.
            if (d.measuredRevision>=0 && d.measured==value && d.emission==thresholdOutput(d,value)) return;
        } else if (!id.isEmpty()) value = d.grid.storage.listedFluids().getOrDefault(id,0L);
        else {
            value=0;
            for (var e:d.grid.storage.listedItems()) if (d.matches(e.sample()))
                value+=Math.min(Long.MAX_VALUE-value,e.amount());
            // A blank Level Emitter watches every key on the network. Each
            // item and each mB contributes one unit. A sample selects one kind.
            if (d.emitter() && ItemStack.isEmpty(d.filter))
                for (long amount:d.grid.storage.listedFluids().values())
                    value+=Math.min(Long.MAX_VALUE-value,amount);
        }
        d.measuredRevision=revision;
        d.measured=value;
        d.measuredFluid=!id.isEmpty();
        if (d.display()) {
            d.status=ItemStack.isEmpty(d.filter) ? "Choose a sample" : value+(id.isEmpty() ? " items" : " mB")+(d.eject ? "   /   Locked" : "");
            return;
        }
        d.emission = thresholdOutput(d,value);
        d.status = value + " measured   /   " + (d.mode == 1 ? "below " : "at least ") + d.threshold();
    }

}
