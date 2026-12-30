package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidPipeInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.ColumnCase;
import com.hytaleinfinite.stowage.ColumnPage;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Family only. The pipe is left pulling two liquids until after the second boot. */
final class FlowTrials {
    static long site(int x, int z) { return pack(2051+x,132,2051+z); }
    private static final long FEED=site(1,1), RECEIVER=site(3,1), COLUMN=site(10,1), HIGH=offset(COLUMN,UP),
        SUPPLY=offset(site(8,1),UP), MOVED=site(14,1), JUG=site(19,1), BUFFER=site(22,1),
        GRAVITY=site(14,7), GAUGE=site(10,9), METER=offset(GAUGE,NORTH),
        DISPLAY=site(2,9), CONTROL=offset(DISPLAY,EAST), DIAL=offset(DISPLAY,SOUTH), LAMP=offset(DIAL,SOUTH);
    private static final String WATER="Water", LAVA="Lava", MAX="Stowage_Capacity_Max", BOOST="Stowage_Capacity_8",
        FIELD="Stowage_Field_Cistern", PAIR="Stowage_Fluid_Drawer_2", PIPE="Circuitry_Fluid_Pipe", IRON="Ingredient_Bar_Iron";
    private static final int W=1_500_037, L=1_500_123, PRIME=2_057;
    final World world;
    final PretendPlayer a,b;
    private final BiConsumer<Boolean,String> check;
    private final SharedHarvest crops;
    private final PumpCycle pump;
    private final FlowBoundary boundary;
    private int step, water, lava, packed;
    private FluidPort stale;
    private MachinePermissions.Registration claim;
    private ItemContainer bar,pockets;
    private ItemStack marked;

    FlowTrials(World world, PretendPlayer a, PretendPlayer b, BiConsumer<Boolean,String> check) {
        this.world=world;
        this.a=a;
        this.b=b;
        this.check=check;
        crops=new SharedHarvest(this);
        pump=new PumpCycle(this);
        boundary=new FlowBoundary(this);
        PeerWorld.prepare(world,x(FEED),y(FEED),z(FEED),()->true);
    }

    void test(boolean ok,String message) {
        check.accept(ok,"Flow " + step + " / " + message + (ok ? "" : " / " + a.text("Notice")));
    }
    void place(long p,String id) { test(Blocks.place(world,x(p),y(p),z(p),id,UP),"Place " + id + " at " + p); }
    void put(long p,String id) { place(offset(p,DOWN),"Rock_Stone"); place(p,id); }
    ItemPort items(long p) { return ItemLookup.find(world,x(p),y(p),z(p),null); }
    Cabinet store(long p) { return Cabinet.at(world,p); }
    FluidPort tank(long p) { return tank(p,UP); }
    private FluidPort tank(long p, Direction face) { return FluidLookup.find(world,x(p),y(p),z(p),face); }
    private List<FluidPort> all(long p,Direction face) { return FluidLookup.findAll(world,x(p),y(p),z(p),face); }
    private ItemStack hand() { return bar.getItemStack((short)0); }
    private void hold(ItemStack item) {
        if (!bar.setItemStackForSlot((short)0,item,false).succeeded()) throw new AssertionError("Cannot set held fixture");
    }
    private int units(String id) {
        return List.of(bar,pockets).stream().flatMap(inv -> Containers.stacks(inv).stream())
            .filter(i->i.getItemId().equals(id)).mapToInt(ItemStack::getQuantity).sum();
    }
    private void stand(long p) {
        a.stand(x(p)+.5,132,z(p)+2.5);
    }
    private void open(long p) {
        stand(p);
        var page=CisternPage.open(a.ref(),BlockModule.getBlockEntity(world,x(p),y(p),z(p)));
        test(page!=null,"Open tank at "+p);
        a.open(page);
    }
    void pull(long p, boolean on) {
        var q=offset(p,EAST);
        var pipe=FluidPipe.at(world,x(q),y(q),z(q));
        var reply=FluidPipeInteraction.toggleExtraction(world,x(q),y(q),z(q),pipe,WEST);
        test(reply!=null && pipe.pulls(WEST)==on, "Native pull switch " + on + " / " + reply);
    }
    private void wrench(boolean open) {
        var q=offset(FEED,EAST);
        var pipe=FluidPipe.at(world,x(q),y(q),z(q));
        var result=FluidPipeInteraction.adjustHost(world,x(FEED),y(FEED),z(FEED),EAST,pipe,p->p==q);
        test(result!=null && pipe.open(WEST)==open && !pipe.pulls(WEST),"Wrench connection / "+result);
    }
    private void deny(long p, boolean player) {
        claim=MachinePermissions.register(c->c.world()==world && c.x()==x(p) && c.y()==y(p) && c.z()==z(p)
            && (player ? a.ref().getUuid().equals(c.builder()) : c.builder()==null)
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }
    private void start() {
        if (a.hasPage()) a.dismiss();
        if (b.hasPage()) b.dismiss();
        a.keepUp(true);
        b.keepUp(true);
        var ref=a.ref().getReference();
        var db=ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,db);
        var hot=db.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,db);
        bar=hot.getInventory();
        pockets=db.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        for (var p : List.of(FEED,RECEIVER,COLUMN,MOVED,JUG,BUFFER,GAUGE)) {
            for (int z=1;z<=3;z++) place(offset(p,0,-1,z),"Rock_Stone");
        }
        put(FEED,PAIR);
        put(RECEIVER,PAIR);
        put(offset(FEED,EAST),PIPE);
        put(SUPPLY,"Stowage_Cobalt_Cistern");
        put(offset(SUPPLY,EAST),PIPE);
        put(COLUMN,FIELD);
        place(HIGH,FIELD);
        place(offset(HIGH,UP),FIELD);
        place(offset(MOVED,DOWN),"Rock_Stone");
        put(JUG,FIELD);
        put(BUFFER,"Stowage_Fluid_Drawer_4");
        put(GAUGE,PAIR);
        put(METER,Cabinet.CONTROLLER);
        put(GRAVITY,FIELD);
        place(offset(GRAVITY,UP),"Circuitry_Fluid_Tank");
    }

    private void measure() {
        water=tank(FEED).amount();
        lava=tank(FEED,EAST).amount();
        test(water>0 && lava>0 && water+tank(RECEIVER).amount()==W+PRIME && lava+tank(RECEIVER,EAST).amount()==L+PRIME
            && WATER.equals(tank(RECEIVER).fluid()) && LAVA.equals(tank(RECEIVER,EAST).fluid()),
            "Separate balances in flight " + water + " / " + lava);
    }
    private void dual(int t) {
        switch(t) {
            case 0 -> start();
            case 6 -> { hold(new ItemStack(MAX)); open(FEED); }
            case 10,18 -> a.click("FitCapacity");
            case 14 -> { test(ItemStack.isEmpty(hand()),"Source capacity paid"); hold(new ItemStack(MAX)); open(RECEIVER); }
            case 22 -> {
                test(ItemStack.isEmpty(hand()), "Receiver capacity paid");
                for (long p : List.of(FEED,RECEIVER)) {
                    int w=tank(p).insert(WATER,p==FEED ? W : PRIME,false);
                    int l=tank(p,EAST).insert(LAVA,p==FEED ? L : PRIME,false);
                    test(w==(p==FEED ? W : PRIME) && l==(p==FEED ? L : PRIME),
                        "Fill bank "+p+" / "+tank(p).capacity()+" / "+w+" water / "+l+" lava");
                }
                open(RECEIVER);
            }
            case 26 -> a.click("Lock");
            case 30 -> a.click("Cell2");
            case 34 -> a.click("Lock");
            case 38 -> {
                stale=tank(RECEIVER,WEST);
                test(all(RECEIVER,WEST).size()==2 && a.text("LockText").contains("Unlock"),"Lock two samples");
                a.click("PortCell");
            }
            case 42 -> {
                test(stale.capacity()==0 && all(RECEIVER,WEST).size()==1 && WATER.equals(tank(RECEIVER,WEST).fluid())
                    && tank(RECEIVER,WEST).insert(LAVA,17,false)==0,"Cell 1 only, old handle expires");
                a.dismiss();
                pull(FEED,true);
            }
            case 81 -> {
                measure();
                test(water<W && lava==L,"Pipe honours a single admitted cell");
                stale=tank(RECEIVER,WEST);
                deny(RECEIVER,false);
                test(stale.insert(WATER,1,false)==0 && stale.capacity()==0,"Existing and fresh handles respect revocation");
            }
            case 116 -> {
                claim.close();
                test(tank(FEED).amount()==water && tank(FEED,EAST).amount()==lava,"Denied pipe did not debit either source");
                wrench(false);
                open(RECEIVER);
            }
            case 120 -> a.click("PortCell");
            case 124 -> {
                test(all(RECEIVER,WEST).size()==1 && LAVA.equals(tank(RECEIVER,WEST).fluid())
                    && stale.capacity()==0,"Reverse to cell 2 while connected");
                a.dismiss();
            }
            case 138 -> {
                test(tank(FEED).amount()==water && tank(FEED,EAST).amount()==lava,"Disconnected face never debits");
                wrench(true);
            }
            case 150 -> {
                test(tank(FEED).amount()==water && tank(FEED,EAST).amount()==lava,"Deliver mode never pulls");
                pull(FEED,true);
            }
            case 179 -> {
                test(tank(FEED).amount()==water && tank(FEED,EAST).amount()<lava,"Only lava now flows");
                open(RECEIVER);
            }
            case 183 -> a.click("PausePorts");
            case 187 -> {
                test(tank(RECEIVER)==null && tank(RECEIVER,WEST)==null,"Pause all physical ports");
                a.click("PortCell");
            }
            case 191 -> a.click("ResumePorts");
            case 195 -> {
                test(all(RECEIVER,WEST).size()==2,"Restore shared intake");
                a.dismiss();
                measure();
            }
            case 252 -> {
                int dw=water-tank(FEED).amount(),dl=lava-tank(FEED,EAST).amount();
                test(dw>0 && dl>0 && Math.abs(dw-dl)<=500 && dw+dl<=7500,"Fair shares under one 500 mB pull budget / "+dw+" + "+dl);
                measure();
                open(FEED);
            }
            case 256 -> a.click("PausePorts");
            case 260 -> a.click("Rack0");
            case 264 -> {
                test(a.text("Notice").contains("excess stock") && units(MAX)==0, "Refuse oversized occupied capacity removal");
                a.click("ResumePorts");
            }
            case 268 -> { a.dismiss(); measure(); }
        }
    }

    private void caseInHand() {
        int count=0;
        ItemStack result=null;
        for (var bag:List.of(bar,pockets)) for(short i=0;i<bag.getCapacity();i++) {
            var item=bag.getItemStack(i);
            if (!ItemStack.isEmpty(item) && ColumnCase.ID.equals(item.getItemId())) {
                result=item;
                count+=item.getQuantity();
                bag.removeItemStackFromSlot(i);
            }
        }
        test(count==1 && ItemStack.isEmpty(hand()),"Exactly one case and no leftover tape");
        hold(result);
    }
    private void column(int t) {
        switch(t) {
            case 0 -> {
                test(tank(SUPPLY).insert(WATER,40_031,false)==40_031 && tank(HIGH).capacity()==24_000
                    && tank(COLUMN).insert(WATER,8401,false)==8401, "Column set up for side intake");
                hold(new ItemStack("Stowage_Packing_Tape",3));
                open(HIGH);
            }
            case 4 -> a.click("PackColumn");
            case 8 -> {
                test(a.text("PackColumnText").contains("Confirm"),"Three-section offer");
                stale=tank(HIGH,WEST);
                pull(SUPPLY,true);
            }
            case 33 -> a.click("PackColumn");
            case 37 -> {
                test(hand().getQuantity()==3 && tank(COLUMN).amount()>8401 && units(ColumnCase.ID)==0,
                    "Changed balance invalidated the quote before payment");
                deny(offset(HIGH,UP),false);
                packed=48_432-tank(SUPPLY).amount();
                test(!stale.canInsert(),"Claim on the top cuts the middle port");
            }
            case 64 -> {
                claim.close();
                test(tank(COLUMN).amount()==packed && tank(SUPPLY).amount()+packed==48_432,"Denied middle transfer leaves both totals");
                a.click("PausePorts");
            }
            case 68 -> {
                test(tank(HIGH)==null && tank(COLUMN)==null && !stale.canInsert(),"Pause all sections via the middle");
                packed=48_432-tank(SUPPLY).amount();
                a.click("PackColumn");
            }
            case 82 -> a.click("PackColumn");
            case 88 -> {
                caseInHand();
                var load=ColumnCase.read(hand());
                test(load!=null && load.size()==3 && load.volume(0)==8000 && load.volume(0)+load.volume(1)+load.volume(2)==packed
                    && !stale.canExtract() && tank(SUPPLY).amount()+packed==48_432,"Case contains the paid amount, no orphan pipe debit");
                stand(MOVED);
                a.open(ColumnPage.open(world,a.ref(),new Vector3i(x(MOVED),y(MOVED)-1,z(MOVED))));
            }
            case 92 -> a.click("Deploy");
            case 98 -> {
                test(units(ColumnCase.ID)==0 && tank(MOVED)==null && tank(HIGH)==null,"Paused bank still paused after deployment");
                open(MOVED);
            }
            case 103 -> a.click("ResumePorts");
            case 108 -> {
                test(tank(MOVED).amount()==packed && !stale.canInsert(),"Old handle cannot follow the new bank");
                a.dismiss();
            }
        }
    }

    private void measures(int t) {
        switch(t) {
            case 0 -> {
                test(tank(JUG).insert(WATER,1547,false)==1547,"Prime spare section");
                marked=new ItemStack(LiquidMeasure.TANKARD).withMetadata("WorkshopOwner",Codec.STRING,"Ari");
                hold(marked);
                open(JUG);
            }
            case 4,12,24,36,48,60 -> a.click("Fill");
            case 8 -> {
                test(hand().equals(marked) && tank(JUG).amount()==1547,"A marked tankard must never be rewritten");
                hold(new ItemStack(LiquidMeasure.TANKARD));
                open(JUG);
            }
            case 16 -> {
                test(hand().getItemId().equals(LiquidMeasure.MUG) && tank(JUG).amount()==1297,"Quarter-bucket tankard");
                a.click("Pour");
            }
            case 20 -> {
                test(hand().getItemId().equals(LiquidMeasure.TANKARD) && tank(JUG).amount()==1547,"Tankard returned");
                hold(new ItemStack(LiquidMeasure.WOODEN_BUCKET));
                open(JUG);
            }
            case 28 -> {
                test(LiquidMeasure.drain(hand())!=null && tank(JUG).amount()==547,"Wooden bucket pays exactly one litre");
                a.click("Pour");
            }
            case 32 -> {
                test(hand().getItemId().equals(LiquidMeasure.WOODEN_BUCKET) && tank(JUG).amount()==1547,"Wooden bucket round trip");
                hold(new ItemStack(FluidContainers.EMPTY));
                open(JUG);
            }
            case 40 -> {
                test(FluidContainers.WATER.equals(hand().getItemId()) && tank(JUG).amount()==547,"Infinite canister fill");
                a.click("Pour");
            }
            case 44 -> {
                test(FluidContainers.EMPTY.equals(hand().getItemId()) && tank(JUG).amount()==1547,"Infinite canister return");
                hold(new ItemStack("Circuitry_Fluid_Tank"));
                open(JUG);
            }
            case 52 -> {
                test(TankExchange.unpack(hand()).contents().amount()==1547 && tank(JUG).amount()==0,"Circuitry reservoir takes odd volume");
                test(tank(JUG).insert(WATER,7731,false)==7731,"Leave room for 269 mB");
                open(JUG);
            }
            case 54 -> a.click("Pour");
            case 58 -> test(tank(JUG).amount()==8000 && TankExchange.unpack(hand()).contents().amount()==1278,
                "Receiver limits the debit to the free 269 mB");
            case 64 -> {
                test(tank(JUG).amount()==0 && TankExchange.unpack(hand()).contents().amount()==9278,"A partial carried reservoir tops up");
                a.click("Pour");
            }
            case 68 -> {
                test(tank(JUG).amount()==8000 && TankExchange.unpack(hand()).contents().amount()==1278,
                    "Only actual paid volume transferred");
                a.dismiss();
                put(site(20,6),"Furniture_Crude_Chest_Small");
                test(items(site(20,6)).insert(hand(),false)==1,"Keep paid excess in a real chest");
                bar.removeItemStackFromSlot((short)0);
            }
        }
    }

    private void gravity(int t) {
        long above=offset(GRAVITY,UP);
        switch(t) {
            case 0 -> {
                test(tank(above).insert(WATER,9213,false)==9213,"Pay gravity source");
                deny(above,false);
            }
            case 25 -> {
                claim.close();
                test(tank(above).amount()==9213 && tank(GRAVITY).amount()==0,"Deny gravity source");
                deny(GRAVITY,false);
            }
            case 51 -> {
                claim.close();
                test(tank(above).amount()==9213 && tank(GRAVITY).amount()==0,"Deny gravity sink");
            }
            case 72 -> falling();
        }
    }

    private void falling() {
        test(tank(offset(GRAVITY,UP)).amount()==1213 && tank(GRAVITY).amount()==8000,"Gravity accepts only free space");
    }

    private void capacity(int t) {
        switch(t) {
            case 0 -> {
                place(offset(BUFFER,UP),FIELD);
                test(tank(offset(BUFFER,UP)).insert(LAVA,4301,false)==4301 && tank(BUFFER).insert(LAVA,5899,false)==5899,"Fixed utility supply");
                hold(new ItemStack(BOOST));
                open(BUFFER);
            }
            case 4 -> a.click("FitCapacity");
            case 8 -> {
                test(ItemStack.isEmpty(hand()) && tank(BUFFER).capacity()==32_000,"Paid expanded rack");
                hold(new ItemStack("Stowage_Drawer_Puller"));
                open(BUFFER);
            }
            case 12 -> a.click("UtilityFit");
            case 16 -> {
                test(ItemStack.isEmpty(hand()),"Puller paid");
                deny(offset(BUFFER,UP),false);
                a.click("UtilityRate");
            }
            // 500 mB at 30 ticks gives one or two pulses before the live reduction.
            case 20 -> a.click("UtilityRate");
            case 24 -> a.click("UtilityRun");
            case 55 -> {
                claim.close();
                test(tank(BUFFER).amount()==5899 && tank(offset(BUFFER,UP)).amount()==4301,"Claim denies scheduled inlet");
            }
            case 93 -> {
                stale=tank(BUFFER);
                test(stale.amount()>5899 && stale.amount()<8000,"Live inlet before returning the capacity fitting");
                open(BUFFER);
            }
            case 96 -> a.click("Rack0");
            case 101 -> {
                if (units(BOOST)==0) a.click("Rack0");
            }
            case 106 -> {
                test(units(BOOST)==1 && stale.capacity()==0 && tank(BUFFER).capacity()==8000,"Occupied rack reduction releases one fitting");
                a.dismiss();
            }
            case 239 -> full();
        }
    }
    private void full() {
        test(tank(BUFFER).amount()==8000 && tank(offset(BUFFER,UP)).amount()==2200 && LAVA.equals(tank(BUFFER).fluid()),
            "Puller accepts only 2101 mB of 4301, leaving the exact excess");
    }

    private void liquidSignal(int step) {
        switch(step) {
            case 198 -> {
                test(tank(GAUGE).insert(WATER,16_000,false)==16_000,"Full first liquid front");
                hold(new ItemStack("Stowage_Drawer_Signal"));
                open(GAUGE);
            }
            case 202 -> a.click("UtilityFit");
            case 206 -> a.click("UtilityRun");
            case 210 -> gauge(15);
            case 214 -> a.click("UtilityCell");
            case 218 -> gauge(0);
            case 222 -> a.click("PortCell");
            case 226 -> {
                var read=SignalReadings.read(world,x(GAUGE),y(GAUGE),z(GAUGE),SignalReadings.Kind.FLUID);
                test(read!=null && read.level()==15 && read.capacity()==16_000,
                    "An inaccessible second cell cannot set the unsided signal");
            }
            case 230 -> a.click("PortFace");
            case 234,238 -> a.click("PortCell");
            case 243 -> { gauge(-1); a.dismiss(); }
        }
    }
    private void gauge(int expected) {
        var read=SignalReadings.read(world,x(GAUGE),y(GAUGE),z(GAUGE),SignalReadings.Kind.FLUID);
        var route=SignalReadings.read(world,x(METER),y(METER),z(METER),SignalReadings.Kind.FLUID);
        test(expected<0 ? read==null && all(GAUGE,null).isEmpty() && tank(GAUGE,WEST).amount()==16_000 && tank(GAUGE,EAST).amount()==0
            : read!=null && read.level()==expected && read.percent()==50, "Selected liquid front "+expected+" / "+read);
        test(route!=null && route.level()==8 && route.amount()==16_000 && route.capacity()==32_000,
            "North controller reads both liquid cells / "+route);
    }

    private void display(int t) {
        switch(t) {
            case 0 -> {
                place(offset(DISPLAY,-2,-1,0),"Rock_Stone");
                put(DISPLAY,Cabinet.DRAWER+"_2");
                put(CONTROL,Cabinet.CONTROLLER);
                place(offset(DIAL,DOWN),"Rock_Stone");
                test(Blocks.place(world,x(DIAL),y(DIAL),z(DIAL),"Signals_Comparator",SignalPlacement.along(0,1)),
                    "Orient Comparator on drawer");
                put(LAMP,"Signals_Lamp");
                var metal=new ItemStack(IRON);
                test(Cabinet.toggleLock(world,DISPLAY,a.ref().getUuid(),metal),"Reserve first front");
                int n=store(DISPLAY).capacity(0);
                while(n>0) {
                    int put=Math.min(n,metal.getItem().getMaxStack());
                    test(items(DISPLAY).insert(metal.withQuantity(put),false)==put,"Fill front 1");
                    n-=put;
                }
                hold(new ItemStack("Stowage_Drawer_Signal"));
                a.stand(x(DISPLAY)-1.5,132,z(DISPLAY)+.5);
                a.open(StorePage.open(a.ref(),BlockModule.getBlockEntity(world,x(DISPLAY),y(DISPLAY),z(DISPLAY))));
            }
            case 3 -> a.click("Controls");
            case 7 -> a.click("Arrange");
            case 11 -> a.click("UtilityFit");
            case 15 -> {
                test(ItemStack.isEmpty(hand()),"Signal fitting paid");
                a.click("UtilityRun");
            }
            case 40 -> { signal(15); a.click("UtilityCell"); }
            case 71 -> { signal(0); a.click("UtilityRun"); }
            case 102 -> { signal(8); a.click("UtilityRun"); }
            case 134 -> { signal(0); a.dismiss(); }
        }
    }
    private void signal(int expected) {
        var drawer=SignalReadings.read(world,x(DISPLAY),y(DISPLAY),z(DISPLAY),SignalReadings.Kind.ITEMS);
        var route=SignalReadings.read(world,x(CONTROL),y(CONTROL),z(CONTROL),SignalReadings.Kind.ITEMS);
        int dial=SignalNetwork.of(world).strength(x(DIAL),y(DIAL),z(DIAL));
        var lamp=Blocks.state(world,x(LAMP),y(LAMP),z(LAMP));
        test(drawer!=null && drawer.level()==expected && drawer.percent()==50 && route!=null && route.level()==8
            && route.percent()==50 && dial==expected && "On".equals(lamp)==(expected>0),
            "Direct "+expected+" versus route 8 / "+drawer+" / "+route+" / "+dial+" / lamp "+lamp);
    }

    void play(int tick) {
        step=tick;
        if (tick<=268) dual(tick);
        liquidSignal(tick);
        if (tick>=275 && tick<=385) column(tick-275);
        if (tick>=390 && tick<=458) measures(tick-390);
        if (tick>=466 && tick<=705) capacity(tick-466);
        if (tick>=580 && tick<=652) gravity(tick-580);
        if (tick>=580 && tick<=715) display(tick-580);
        crops.play(tick);
        pump.play(tick);
        boundary.play(tick);
        if (tick==794) measure();
    }
    void beforeShutdown() {
        pump.stopped();
        measure();
    }
    void verify() {
        step=800;
        falling();
        gauge(-1);
        measure();
        full();
        signal(0);
        test(tank(HIGH)==null && tank(MOVED).amount()+tank(SUPPLY).amount()==48_432
            && tank(MOVED).capacity()==24_000,"Paid column transfer survives restart");
        var item=items(site(20,6)).extract(1,i->true,true);
        test(TankExchange.unpack(item).contents().amount()==1278 && tank(JUG).amount()==8000, "Partial canister and full tank survive restart");
        crops.verify();
        pump.verify();
    }
    void resumed() {
        step=1100;
        pump.resumed();
        int dw=water-tank(FEED).amount(), dl=lava-tank(FEED,EAST).amount();
        test(dw>0 && dl>0 && Math.abs(dw-dl)<=500,"Two liquids keep moving after reboot / "+dw+" / "+dl);
        measure();
        full();
        signal(0);
    }
}
