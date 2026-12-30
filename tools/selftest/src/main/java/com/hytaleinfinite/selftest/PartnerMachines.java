package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.duct.IndustrialDucts;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.PartnerTests.*;

/** Three working ducts. A separate press pair and a comparator line share no stock with older tests. */
final class PartnerMachines {
    private static final int Y = 166;
    private static final long VAULT = site(1,Y,2), EXTRA = offset(VAULT,NORTH), CHUTE = site(7,Y+1,2),
        FUNNEL = site(6,Y,2), FILTER = site(5,Y,2), DRAWER = offset(CHUTE,DOWN),
        TANK = site(1,Y,7), CELLS = site(5,Y,7), READER = offset(CELLS,NORTH),
        BATTERY = site(1,Y,17), BAG = site(5,Y,17),
        LEDGER = site(17,Y,4), LINKED = offset(LEDGER,WEST),
        GAUGE = site(15,Y,14), HOPPER = offset(GAUGE,UP), DIAL = offset(GAUGE,WEST),
        COMPARE = offset(GAUGE,SOUTH), NODE = offset(GAUGE,NORTH), WIRE = site(17,Y,13);
    private static final String WATER = "Water", LAVA = "Lava", UTILITY = "Circuitry_Utility_Pack";
    private final PartnerTests t;
    private final World world;
    private final PretendPlayer user;

    PartnerMachines(PartnerTests t) { this.t = t; world = t.world; user = t.user; }
    private void test(boolean ok, String msg) { t.test(ok, msg); }
    private static ItemStack lot(int n, String mark) {
        return new ItemStack(COPPER,n).withMetadata("Batch", Codec.STRING, mark);
    }
    private EnergyStorage power(long p, Direction d) { return EnergyLookup.find(world,x(p),y(p),z(p),d); }
    private Freight press(long p) { return Freight.at(world,x(p),y(p),z(p)); }
    private void adjust(long p, String expected) {
        var mode = IndustrialDucts.adjust(world,offset(p,EAST),UP,!"ALWAYS".equals(expected),false);
        test(expected.equals(mode), "Fan selects " + expected + " / " + mode);
    }

    private void build() {
        t.put(VAULT, ItemVault.BLOCK);
        t.put(EXTRA, ItemVault.BLOCK);
        t.put(DRAWER, Cabinet.DRAWER);
        t.put(FILTER, "Circuitry_Item_Filter", EAST);
        t.support(FUNNEL);
        test(Blocks.place(world,x(FUNNEL),Y,z(FUNNEL),"Kinetic_Filtered_Funnel",GatePlacement.towards(EAST)),
            "Attach collecting funnel to drawer");
        t.place(CHUTE, "Kinetic_Chute", UP);
        t.put(TANK, "Circuitry_Fluid_Tank");
        t.put(CELLS, "Stowage_Fluid_Drawer_2");
        t.put(READER, "Circuitry_Machine_Reader", SOUTH);
        t.put(BATTERY, "Circuitry_Battery");
        t.support(BAG);
        for (long source : List.of(VAULT,TANK,BATTERY)) {
            t.put(offset(source,EAST),IndustrialDucts.FAN,EAST);
            t.put(offset(offset(source,EAST),EAST),IndustrialDucts.SECTION,EAST);
            t.put(site(4,Y,z(source)-2051),IndustrialDucts.COVER,WEST);
        }
        t.put(LEDGER, Cabinet.CONTROLLER);
        t.put(LINKED, Cabinet.DRAWER);
        for (long store : List.of(LEDGER,LINKED)) {
            t.put(offset(store,NORTH),"Kinetic_Packager");
            t.place(offset(offset(store,NORTH),UP),"Kinetic_Stock_Link",UP);
        }
        t.put(GAUGE, Cabinet.DRAWER);
        t.place(HOPPER, "Signals_Hopper", UP);
        t.put(DIAL, "Circuitry_Machine_Reader", EAST);
        t.support(COMPARE);
        test(Blocks.place(world,x(COMPARE),Y,z(COMPARE),"Signals_Comparator",SignalPlacement.along(0,1)),
            "Orient comparator away from stock");
        t.put(offset(COMPARE,SOUTH),"Signals_Wire");
        t.put(NODE, "Glyph_Terminal");
        for (int i=16;i<=18;i++) t.put(site(i,Y,13),"Signals_Bundled_Wire");
    }

    private void start() {
        var v = ItemVault.at(world,x(VAULT),Y,z(VAULT));
        test(v.capacity()==40 && t.port(EXTRA).insert(lot(5,"B"),false)==5 && t.port(VAULT).insert(lot(4,"A"),false)==4,
            "Load two-section Vault through both ends / " + v.capacity());
        var filter = ItemFilter.at(world,x(FILTER),Y,z(FILTER));
        filter.configure(false,true,false);
        test(filter.remember(lot(1,"A")) && !filter.accepts(lot(1,"B")), "Match exact metadata");
        var gate = BeltGate.at(world,x(FUNNEL),Y,z(FUNNEL));
        gate.flow(BeltGate.Flow.COLLECT);
        gate.amount(4);
        if (!gate.exact()) gate.toggleExact();
        test(Cabinet.toggleLock(world,DRAWER,t.actor,lot(1,"A")), "Reserve the receiving drawer");
        test(t.port(CHUTE).insert(lot(3,"A"),false)==3, "Supply three by chute");
        adjust(VAULT,"ALWAYS");
        test(t.tank(CELLS,UP).insert(WATER,1,false)==1 && t.tank(CELLS,EAST).insert(LAVA,1,false)==1,
            "Prime a different sample in each cell");
        t.stand(CELLS);
        openTank();
        test(Cabinet.toggleLock(world,GAUGE,t.actor,new ItemStack(IRON)), "Lock gauge sample");
        var computer = t.node(NODE);
        computer.save(world, "startup.lua", """
            local drawer=assert(peripheral.wrap("front"))
            local last=-1
            while true do
                local set=drawer.getItemDetail(1) and 32769 or 32768
                if set~=last then
                    rs.setBundledOutput("right",set)
                    print("mask "..set)
                    last=set
                end
                sleep(0.1)
            end
            """);
        computer.boot(world,t.actor);
    }

    private void openTank() {
        user.open(CisternPage.open(user.ref(), BlockModule.getBlockEntity(world,x(CELLS),Y,z(CELLS))));
    }
    private void strain() {
        user.dismiss();
        var water=t.tank(CELLS,UP);
        var lava=t.tank(CELLS,EAST);
        test(water.extract(WATER,1,false)==1 && lava.extract(LAVA,1,false)==1
            && water.insert(LAVA,1,false)==0 && lava.insert(WATER,1,false)==0,
            "The two empty locks still filter both liquids");
        test(t.tank(TANK,UP).insert(WATER,825,false)==825, "Load first measure");
        adjust(TANK,"FLUID");
        adjust(TANK,"ALWAYS");
    }
    private void checkTank(boolean page) {
        var water=t.tank(CELLS,UP);
        var lava=t.tank(CELLS,EAST);
        var value=SignalReadings.read(world,x(CELLS),Y,z(CELLS),SignalReadings.Kind.AUTO);
        test(water.amount()==825 && WATER.equals(water.fluid()) && lava.amount()==775 && LAVA.equals(lava.fluid())
            && t.tank(TANK,UP).amount()==0 && value.amount()==1600 && value.capacity()==32000 && value.percent()==5,
            "Two measured liquids in their own cells / " + water.amount() + ", " + lava.amount() + " / " + value);
        if (!page) return;
        var probe = Inspector.inspect(world,x(CELLS),Y,z(CELLS));
        var reader = Inspector.inspect(world,x(READER),Y,z(READER));
        for (int cell=1;cell<=2;cell++) {
            var label = user.text("Cell"+cell+"Text");
            String expected=Format.number(cell==1 ? 825 : 775)+" / "+Format.number(16000)+" mB";
            test(label.contains(expected) && probe.stream().anyMatch(line -> line.contains(expected)),
                "Probe agrees with Cell "+cell+" / "+label+" / "+probe);
        }
        test(reader.stream().anyMatch(line -> line.contains("Fluid 5%"))
            && reader.contains("Output "+value.level()+" / 15"), "Reader and Probe total both cells / "+reader);
        user.dismiss();
    }

    private void freight() {
        var sample=lot(1,"ledger");
        test(t.port(LINKED).insert(sample.withQuantity(11),false)==11, "Stock an overlapping pair of views");
        long a=offset(offset(LEDGER,NORTH),UP), b=offset(offset(LINKED,NORTH),UP);
        var actor = t.actor;
        var link = press(a);
        test(link.pair(actor) && press(b).pair(actor), "Connect both Stock Links");
        int count=link.offers(world,x(a),y(a),z(a),actor).stream().filter(o -> sample.equals(o.sample().withQuantity(1)))
            .mapToInt(Freight.Offer::count).sum();
        test(count==11, "Distinct lot appears exactly once / "+count);
        test(link.dispatch(world,x(a),y(a),z(a),actor,"Harbour",List.of(sample.withQuantity(12)),false).count()==0
            && t.store(LINKED).count(0)==11, "Refuse an overdraw before making any parcel");
        test(link.dispatch(world,x(a),y(a),z(a),actor,"Harbour",List.of(sample.withQuantity(7)),false).count()==7,
            "Dispatch seven once");
        manifest();
    }

    private void manifest() {
        var boxes = List.of(LEDGER,LINKED).stream().flatMap(pos -> press(offset(pos,NORTH)).contents().stream()).toList();
        test(t.store(LINKED).count(0)==4 && boxes.size()==1 && Parcel.contents(boxes.getFirst()).equals(List.of(lot(7,"ledger"))),
            "One sealed shipment, four left / "+boxes);
    }

    private void cargo() {
        var vault=ItemVault.at(world,x(EXTRA),Y,z(EXTRA));
        test(t.store(DRAWER).count(0)==7 && lot(1,"A").equals(t.store(DRAWER).sample())
            && Chutes.at(world,x(CHUTE),y(CHUTE),z(CHUTE)).isEmpty()
            && vault.contents().equals(List.of(lot(5,"B"))), "Chute and exact duct through funnel / drawer "
            +t.store(DRAWER).count(0)+" vault "+vault.contents());
    }
    private void refuse() {
        var before=t.store(DRAWER);
        var input=t.port(DRAWER);
        var result=WorkshopStep.run(world,new long[]{DRAWER},EAST,new LongOpenHashSet(),false,true);
        test(!result.moved() && t.store(DRAWER)==before && input.canExtract() && before.count(0)==7 && before.locked(),
            "Unregistered mobile payload remains intact / "+result);
        test(Inspector.inspect(world,x(DRAWER),Y,z(DRAWER)).stream().anyMatch(s -> s.contains("Packing Tape")),
            "Probe explains the safe alternative to a forced move");
    }

    private void level(int percent, int level, boolean cable) {
        var network = SignalNetwork.of(world);
        var measure=SignalReadings.read(world,x(GAUGE),Y,z(GAUGE),SignalReadings.Kind.ITEMS);
        int compare=network.strength(x(COMPARE),Y,z(COMPARE));
        var reader=SignalOutputs.source(Blocks.type(world,x(DIAL),Y,z(DIAL))).sample(world,x(DIAL),Y,z(DIAL));
        test(measure.percent()==percent && measure.level()==level && compare==level && reader.level()==level,
            "Load "+percent+"% / "+measure+" comparator "+compare+" reader "+reader);
        for (var face : Direction.ALL)
            test(reader.emits(face)==(face==WEST) && reader.toward(face)==(face==WEST ? level : 0),
                "Reader publishes outwards only / "+face+" at "+percent+"%");
        if (!cable) return;
        int networkMask=0;
        for (int n=1;n<=16;n++)
            if (network.channelLevel(x(WIRE),Y,z(WIRE),n)>0) networkMask |= 1 << (n-1);
        test(networkMask==(percent==0 ? 32768 : 32769), "Only white follows stock, black stays on / "
            +networkMask+" / "+t.node(NODE).screen());
    }

    private void fill(int target) {
        var tray=t.store(GAUGE);
        int needed=target-tray.count(0);
        var item=new ItemStack(IRON);
        while (needed>0) {
            int n=Math.min(item.getItem().getMaxStack(),needed);
            test(t.port(GAUGE).insert(item.withQuantity(n),false)==n, "Load "+n+" towards "+target);
            needed-=n;
        }
    }

    private void prepareCell() {
        var shell=new ItemStack(Pack.IRON);
        var pack=Pack.read(shell);
        test(pack.fit(new ItemStack("Stowage_Energy_Cell")), "Pay for a fitted cell");
        var utility=new ItemStack(UTILITY);
        test(Rechargeable.find(utility)!=null, "Utility Pack registered");
        pack.items().setItemStackForSlot((short)0,utility,false);
        t.hand(pack.write(shell));
        t.stand(BAG);
        test(power(BAG,null)==null && t.port(BAG)==null, "Carried equipment has no passive world port");
        user.open(StorePage.carried(world,user.ref()));
    }
    private void openCell() {
        user.open(StorePage.open(user.ref(),BlockModule.getBlockEntity(world,x(BAG),Y,z(BAG))));
    }
    private void balance() {
        var cell=power(BAG,WEST);
        test(power(BATTERY,UP).getAmount()==0 && power(BAG,EAST)==null && cell!=null && cell.getAmount()==930,
            "Only west receives 930 E / "+(cell==null ? -1 : cell.getAmount())+" source "+power(BATTERY,UP).getAmount()
            +" fan "+IndustrialDucts.at(world,offset(BATTERY,EAST)).status());
    }
    private void utility() {
        test(user.text("RigGauge").startsWith("930 / "), "Gauge reads paid power / "+user.text("RigGauge"));
        user.click("Cargo",0,false);
    }
    private void service() {
        var cell=power(BAG,WEST);
        test(cell!=null && cell.getAmount()==0, "Fitted cell charged the Utility Pack / "+user.text("Notice"));
        user.click("RigExit");
    }
    private void lift() {
        var shell=t.pockets.getItemStack((short)0);
        var pack=Pack.read(shell);
        test(pack!=null && Rechargeable.find(pack.items().getItemStack((short)0)).stored()==930
            && power(BAG,null)==null && t.port(BAG)==null, "Lift keeps paid charge in the Utility Pack");
        t.pockets.clear();
        t.hand(shell);
        t.placeHeld(BAG);
        test(power(BATTERY,UP).insert(930,false)==930, "Replenish the cell for restart");
    }

    void play(int step) {
        switch (step) {
            case 0 -> build();
            case 10 -> start();
            case 15,25 -> user.click("Lock");
            case 20 -> user.click("Cell2");
            case 30 -> strain();
            case 39 -> freight();
            case 90 -> {
                test(t.tank(TANK,UP).amount()==0 && t.tank(TANK,UP).insert(LAVA,775,false)==775, "Switch the supply to lava");
                cargo();
                refuse();
            }
            case 135 -> {
                level(0,0,true);
                test(t.port(HOPPER).insert(new ItemStack(IRON),false)==1, "Hopper receives one");
            }
            case 160 -> {
                test(t.store(GAUGE).count(0)==1 && ItemStack.isEmpty(t.port(HOPPER).extract(1,i->true,true)), "Hopper pays once");
                fill(t.store(GAUGE).capacity(0)/2);
                openTank();
            }
            case 165 -> checkTank(true);
            case 170 -> prepareCell();
            case 175,240,320 -> user.click("Rig");
            case 180,245,250,255,260 -> user.click("RigUnitSide");
            case 185,265 -> user.dismiss();
            case 190 -> t.placeHeld(BAG);
            case 198 -> {
                test(power(BAG,WEST)==null && power(BAG,DOWN)!=null && power(BATTERY,UP).insert(930,false)==930,
                    "Block west while the cell is on the underside");
                test(BlockSides.setEnergy(world,x(BATTERY),Y,z(BATTERY),EAST,SideMode.EXPORT)
                    && power(BATTERY,EAST).canExtract(),"Set the battery outlet to export");
                adjust(BATTERY,"FLUID");
                adjust(BATTERY,"POWER");
                adjust(BATTERY,"ALWAYS");
            }
            case 225 -> {
                level(50,8,true);
                fill(t.store(GAUGE).capacity(0));
                test(t.port(HOPPER).insert(new ItemStack(IRON),false)==1, "Queue one above a full drawer");
            }
            case 235 -> {
                test(power(BATTERY,UP).getAmount()==930 && power(BAG,DOWN).getAmount()==0, "Denied side consumes no power");
                openCell();
            }
            case 295 -> {
                level(100,15,true);
                test(new ItemStack(IRON).equals(t.port(HOPPER).extract(1,i->true,false)), "Full drawer leaves the queued item in the hopper");
                int n=t.store(GAUGE).count(0);
                while(n>0) {
                    var batch=t.port(GAUGE).extract(n,i->true,false);
                    test(!ItemStack.isEmpty(batch) && batch.getQuantity()>0, "Drain the gauge");
                    n-=batch.getQuantity();
                }
            }
            case 315 -> { balance(); openCell(); }
            case 325 -> utility();
            case 330 -> service();
            case 335 -> user.click("Lift");
            case 342 -> lift();
            case 390 -> {
                level(0,0,true);
                t.node(NODE).powerOff(world);
                fill(t.store(GAUGE).capacity(0)/2);
            }
            case 430 -> {
                level(50,8,false);
                balance();
                manifest();
                t.clear();
            }
        }
    }
    void verify() {
        cargo();
        manifest();
        checkTank(false);
        balance();
        var reading=SignalReadings.read(world,x(GAUGE),Y,z(GAUGE),SignalReadings.Kind.ITEMS);
        test(reading.percent()==50 && reading.level()==8,"Recover the half-full gauge");
    }
}
