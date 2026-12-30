package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Compaction;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;

/** Real storage, import and export buses with an independent add-on. No linkage to Trial classes. */
public final class LatticePartnerTests extends JavaPlugin {
    private static final int X = 2053, Y = 198, Z = 2053;
    private static final String PEARL = "Trial_Pearl", BUNDLE = "Trial_Bundle", BRINE = "Trial:Brine";
    private static final Compaction.Recipe RECIPE = new Compaction.Recipe("Trial:Bundle",
        List.of(PEARL,BUNDLE,"Trial_Casket"),List.of(4,3));
    private final boolean resume = System.getProperty("infinite.test","").endsWith("Resume");
    private volatile World world;
    private CompletableFuture<Boolean> warm;
    private Compaction.Registration recipe;
    private PartnerPearls workshop;
    private int ticks, start, checks;
    private boolean done;

    public LatticePartnerTests(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        getEventRegistry().registerGlobal(EventPriority.LAST,StartWorldEvent.class,e -> {
            if ("default".equals(e.getWorld().getName())) world = e.getWorld();
        });
    }

    @Override protected void start() {
        recipe = Compaction.register(RECIPE);
        WorldTicks.register(w -> {
            if (w != world || done || !HytaleServer.get().isBooted()) return;
            try {
                if (++ticks > 3600) throw new AssertionError("Partner grid timed out");
                if (warm == null) warm = PeerWorld.prepare(w,X,Y,Z,() -> true);
                if (!warm.isDone()) return;
                if (start == 0) {
                    check(warm.join(),"Pin the partner workshop");
                    workshop = new PartnerPearls(world,resume,this::check,this::log);
                    start = ticks + 8;
                }
                if (ticks == start+26 && !workshop.ready()) { start++; return; }
                if (ticks >= start) drive(ticks - start);
            } catch (Throwable failure) {
                getLogger().atSevere().withCause(failure).log("[SelfTest] Partner grid failed at %d",ticks-start);
                finish(false);
            }
        });
    }

    @Override protected void shutdown() { if (recipe != null) recipe.close(); }

    private void log(String message) { getLogger().atInfo().log("[SelfTest] %s",message); }
    private void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private void finish(boolean ok) {
        done = true;
        log(ok ? "DONE: all " + checks + " checks passed" : "DONE: checks failed after " + checks);
        HytaleServer.get().shutdownServer();
    }

    private void put(int x,int z,String id) {
        check(Blocks.place(world,X+x,Y,Z+z,id,UP),"Place " + id);
    }

    private void bench(int x,int height,int z) {
        check(Blocks.place(world,X+x,Y+height-1,Z+z,"Rock_Stone",UP),"Bench support");
        check(Blocks.place(world,X+x,Y+height,Z+z,"Trial_Bench",UP),"Install add-on bench");
    }

    private Device node(int x,int z) { return Device.at(world,X+x,Y,Z+z); }
    private ItemPort items(int x,int z) { return ItemLookup.find(world,X+x,Y,Z+z,SOUTH); }
    private ItemPort delivery() { return ItemLookup.find(world,X+2,Y-1,Z+8,UP); }
    private ItemStack pearl(String label) {
        return new ItemStack(PEARL).withMetadata("TrialMaker",Codec.STRING,label).withMetadata("TrialAttachment",Codec.INTEGER,47);
    }

    private void seal(int x,int height,int z,boolean sealed) {
        var control = ItemLookup.find(world,X+x,Y+height,Z+z,DOWN);
        var stopper = new ItemStack("Trial_Stopper");
        if (sealed) check(control.insert(stopper,false)==1,"Seal partner bench");
        else check(stopper.equals(control.extract(1,s->true,false)),"Remove stopper once");
    }

    private void build() {
        put(0,0,"Stowage_Compacting_Drawer_2");
        put(1,0,Cabinet.CONTROLLER);
        put(0,1,"Lattice_Storage_Bus");
        put(1,1,"Lattice_Storage_Bus");
        put(1,2,"Lattice_Creative_Energy_Cell");

        put(9,0,"Stowage_Armoury");
        put(10,0,Cabinet.CONTROLLER);
        for (int x=8;x<=11;x++) put(x,1,"Lattice_Storage_Bus");
        put(8,2,"Lattice_Interface");
        put(9,2,"Lattice_Creative_Energy_Cell");
        put(10,2,"Lattice_Glass_Cable");
        put(11,2,"Lattice_Interface");
        put(8,8,"Stowage_Field_Barrel");
        for (int x=9;x<=10;x++) put(x,8,Cabinet.DRAWER);
        for (int x=8;x<=10;x++) put(x,9,"Lattice_Storage_Bus");
        put(9,10,"Lattice_Creative_Energy_Cell");

        put(0,7,"Stowage_Field_Pack");
        bench(2,-1,8);
        put(0,8,"Lattice_Import_Bus");
        put(1,8,"Lattice_Drive");
        put(2,8,"Lattice_Export_Bus");
        put(1,9,"Lattice_Creative_Energy_Cell");

        put(0,14,"Stowage_Fluid_Drawer_4");
        bench(1,0,14);
        bench(-1,-1,15);
        put(-1,15,"Lattice_Import_Bus");
        put(0,15,"Lattice_Storage_Bus");
        put(0,16,"Lattice_Creative_Energy_Cell");
    }

    private void stock() {
        for (int i=0;i<2;i++) node(i,1).configure(NORTH,null,0,0);
        check(items(0,0).insert(new ItemStack(BUNDLE,16),false)==16
            && items(0,0).insert(new ItemStack(PEARL,3),false)==3,"Pay sixteen bundles and three loose pearls");

        for (int x=8;x<=11;x++) node(x,1).configure(x==8 || x==11 ? SOUTH : NORTH,null,0,0);
        for (int i=0;i<32;i++) check(items(9,0).insert(gear(i),false)==1,"Seed harness " + i);
        for (int x=8;x<=10;x++) node(x,9).configure(NORTH,null,0,0);
        for (int x=9;x<=10;x++) {
            var port = items(x,8);
            for (int i=0;i<31;i++) check(port.insert(pearl("North").withQuantity(17),false)==17,"Seed stack " + i);
            check(Cabinet.toggleLock(world,pack(X+x,Y,Z+8),null,pearl("North")),"Mark 31 stacks of pearls at " + x);
        }

        var rack = node(1,8);
        rack.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        rack.changed();
        seal(2,-1,8,true);
        node(0,8).configure(NORTH,pearl("North"),0,0);
        node(2,8).configure(DOWN,pearl("North"),0,0);
        for (int i : new int[]{0,2}) node(i,8).adaptiveTransfers(false);
        check(pearl("North").getItem().getMaxStack()==17 && items(0,7).insert(pearl("South").withQuantity(13),false)==13
            && items(0,7).insert(pearl("North").withQuantity(17),false)==17,"Load two variants in reverse filter order");

        node(-1,15).configure(DOWN,null,0,0);
        node(-1,15).access(2,false);
        node(-1,15).adaptiveTransfers(false);
        node(0,15).configure(NORTH,null,0,0);
        check(FluidContainers.supported(BRINE) && "Brine".equals(FluidContainers.name(BRINE)),"Registered liquid key");
        var faces = FluidLookup.findAll(world,X,Y,Z+14,SOUTH);
        check(faces.size()==4,"Four independently routed tanks");
        for (int i=0;i<4;i++) {
            int amount = i==1 ? 7650 : 8000;
            String id = i==1 ? BRINE : i==2 ? "Water" : "Lava";
            check(faces.get(i).insert(id,amount,false)==amount,"Fill tank " + i);
        }
        check(FluidLookup.find(world,X-1,Y-1,Z+15,UP).insert(BRINE,1250,false)==1250,"Fill the foreign tank");
    }

    private static ItemStack gear(int serial) {
        return new ItemStack("Trial_Harness").withDurability(63)
            .withMetadata("Maker",Codec.STRING,"Crew")
            .withMetadata("Serial",Codec.INTEGER,serial);
    }

    private void equipment() {
        var direct = node(9,1);
        var remote = node(10,1);
        var grid = direct.network();
        for (int x=8;x<=11;x++) check(node(x,1).online(),"Armoury path " + x);
        var sample = gear(7);
        var request = ResourceStack.item(sample,1);
        var bag = ResourceStack.item(sample.withMetadata("TrialPocket",Codec.INTEGER,1),1);
        check(grid.transfer(remote,bag,true,true)==0 && grid.transfer(direct,bag,true,false)==0,
            "Private equipment storage must not enter an armoury through another bus");
        for (int serial=0;serial<32;serial++) {
            check(grid.stored(gear(serial))==1,"One harness, independent serial " + serial);
        }
        check(grid.stored(sample.withDurability(62))==0 && grid.stored(gear(32))==0,
            "Equal type and total wear do not substitute another serial");
        check(grid.transfer(remote,request,false,true)==1 && grid.transfer(direct,request,false,false)==1
            && grid.transfer(remote,request,false,false)==0,"Settle one serial once");
        try (var bridge = new Registrations()) {
            check(grid.transfer(remote,request,true,true)==1,"Empty armoury slot accepts equipment");
            bridge.record(() -> Containers.registerPortable("Trial_Harness"));
            check(grid.transfer(remote,request,true,false)==0 && grid.stored(sample)==0,
                "Registration changes invalidate a quoted armoury insert");
        }
        check(grid.transfer(remote,request,true,false)==1 && grid.stored(sample)==1
            && sample.equals(items(9,0).extract(1,sample::equals,true)),"Return the same harness after the bridge closes");
        log("A01 add-on: 32 distinct serials over two Interfaces, controller and direct bus");
    }

    private void overflow() {
        var input = node(10,9);
        var grid = input.network();
        var sample = pearl("North");
        int total = resume ? 1088 : 1054;
        var request = ResourceStack.item(sample,45);
        check(grid.stored(sample)==total && grid.stored(pearl("South"))==0,"Count two marked drawers and an empty barrel");
        for (int x=9;x<=10;x++) {
            var drawer = Cabinet.at(world,pack(X+x,Y,Z+8));
            check(drawer.capacity(0)==544 && drawer.count(0)==total/2,"Initial 17-per-stack drawer " + x);
        }
        var south = ResourceStack.item(pearl("South"),11);
        check(grid.transfer(input,south,true,false)==11 && items(8,8).extractStock(pearl("South"),12,true)==11,
            "Keep another maker out of both locked drawers");
        if (!resume) {
            check(grid.transfer(input,request,true,true)==45 && grid.stored(sample)==1054
                && grid.transfer(input,request,true,false)==45,"One quote, two preferred drawers, one overflow");
            for (int x=9;x<=10;x++) check(Cabinet.at(world,pack(X+x,Y,Z+8)).count(0)==544,
                "Both existing matches take priority at equal rank");
            check(grid.stored(sample)==1099 && items(8,8).extractStock(sample,12,true)==11,
                "Only eleven overflow pearls reach the lower coordinate");
            check(sample.withQuantity(11).equals(items(8,8).extract(17,sample::isStackableWith,false)),
                "Recover exact overflow");
        }
        check(grid.transfer(input,south,false,false)==11 && grid.stored(sample)==1088 && grid.stored(pearl("South"))==0,
            "Remove alternate maker, preserve both reserves");
        log("A02 add-on: two equal-rank 544-pearl drawers full, 11 excess recovered");
    }

    @SuppressWarnings("try")
    private void changeRecipe() {
        var bus = node(0,1);
        var grid = bus.network();
        var block = Cabinet.at(world,pack(X,Y,Z));
        var pearl = new ItemStack(PEARL);
        var bundle = new ItemStack(BUNDLE);
        long paid = resume ? 64 : 67;
        check(bus.online() && node(1,1).online() && node(1,1).network().stored(pearl)==paid,"Controller and direct bus online");
        check(grid.stored(pearl)==paid && grid.stored(bundle)==0 && block.count(1)==16,"List canonical units once");
        if (resume) {
            var all = ResourceStack.item(pearl,64);
            check(grid.transfer(bus,all,false,true)==64 && grid.transfer(node(1,1),all,false,true)==64,"Read two live quotes");
            check(grid.transfer(node(1,1),all,false,false)==64 && grid.transfer(bus,all,false,false)==0
                && block.count(0)==0 && block.count(1)==0,"One settlement from two quotes");
            log("A05 add-on: two views, one settlement of 64 base pearls");
            return;
        }
        var expired = recipe;
        expired.close();
        check(block.count(1)==0 && grid.stored(pearl)==67 && grid.stored(bundle)==0,"Provider left, base units remain");
        try (var replacement = Compaction.register(new Compaction.Recipe(RECIPE.id(),RECIPE.items(),List.of(5,3)))) {
            check(block.count(1)==0 && grid.stored(pearl)==67 && grid.stored(bundle)==0
                && grid.transfer(bus,ResourceStack.item(bundle,1),true,false)==0,"Do not reinterpret paid stock under a new ratio");
            var three = ResourceStack.item(pearl,3);
            check(grid.transfer(bus,three,false,true)==3 && grid.stored(pearl)==67
                && grid.transfer(bus,three,false,false)==3 && block.count(0)==64,"Recover three loose units while the ratio differs");
        }
        recipe = Compaction.register(RECIPE);
        expired.close();
        check(block.count(1)==16 && grid.stored(pearl)==64 && grid.stored(bundle)==0,"Restored recipe survives stale close");
        log("A05 add-on: removed and replaced 4:1 recipe with 5:1, 67 paid, 3 recovered, 64 retained");
    }

    private void portableBoundary() {
        var endpoint = node(1,8);
        var cartridge = endpoint.bays().getItemStack((short)0);
        var contents = CellContents.read(cartridge);
        check(contents != null && contents.count(pearl("North")) == 17, "Start with a paid cartridge");
        var shell = new ItemStack(Pack.FIELD);
        var pack = Pack.read(shell);
        pack.items().setItemStackForSlot((short)0, pearl("South").withQuantity(7), false);
        var filled = pack.write(shell);
        check(filled != null && Containers.holdsItems(filled), "Recognise a loaded Field Pack");
        try (var transaction = endpoint.beginCellTransaction()) {
            for (var blocked : List.of(filled, shell, new ItemStack("Stowage_Field_Travel_Trunk"),
                    new ItemStack("Stowage_Column_Case"), new ItemStack("Trial_Satchel"),
                    gear(22).withMetadata("TrialPocket",Codec.INTEGER,1))) {
                check(Containers.holdsItems(blocked) && transaction.insert(blocked,1)==0
                    && transaction.insert(endpoint,0,blocked,1)==0 && transaction.count(blocked)==0,
                    "Refuse opaque storage in a cell: " + blocked.getItemId());
            }
            check(transaction.insert(gear(22),1)==1 && transaction.extract(gear(22),1)==1,
                "Ordinary gear still travels through the same cell");
        }
        check(items(0,7).insert(cartridge,true)==0 && items(0,7).insert(cartridge,false)==0,
            "Do not route a loaded cartridge into a placed pack");
        pack.items().setItemStackForSlot((short)1, cartridge, false);
        check(pack.write(shell)==null, "A carried pack cannot hide the cell");
        check(cartridge.equals(endpoint.bays().getItemStack((short)0)) && Pack.read(filled).total(pearl("South"))==7,
            "Both paid originals are intact");
        log("I09: refused private inventory in either direction, 17 North in cell and 7 South in pack");
    }

    private void emptyCartridge() {
        var empty = node(1,8).bays().getItemStack((short)0);
        var shell = new ItemStack(Pack.FIELD);
        var pack = Pack.read(shell);
        pack.items().setItemStackForSlot((short)0, empty, false);
        var saved = pack.write(shell);
        check(CellContents.read(empty).types()==0 && items(0,7).insert(empty,true)==1 && saved!=null
            && empty.equals(Pack.read(saved).items().getItemStack((short)0)),
            "A discharged item balance keeps its original cartridge and optional settings");
    }

    private void variants(int stored,int delivered,boolean sealed) {
        var north = pearl("North");
        var south = pearl("South");
        var grid = node(1,8).network();
        long count = grid.stored(north);
        check(count==stored && grid.stored(south)==0 && grid.stored(new ItemStack(PEARL))==0,
            "Only the requested variant is in the cell, expected " + stored + ", got " + count);
        check(south.withQuantity(13).equals(items(0,7).extract(17,s->true,true))
            && ItemStack.isEmpty(items(0,7).extract(17,north::isStackableWith,true)),"Unmatched variant stays in pack");
        var port = delivery();
        if (sealed) check(port==null,"The sealed bench offers no input");
        else {
            ItemStack sample = port.extract(17,s->true,true);
            check(delivered==0 ? ItemStack.isEmpty(sample) : north.withQuantity(delivered).equals(sample),
                "Exact cargo at foreign bench");
            check(ItemStack.isEmpty(port.extract(17,s->!north.isStackableWith(s),true)),"No foreign variant leakage");
        }
    }

    private void tank(long stock,int source,boolean claimed) {
        var bus = node(0,15);
        var grid = bus.network();
        int actual = FluidLookup.find(world,X-1,Y-1,Z+15,UP).amount();
        check(actual==source,"Expected " + source + " mB at the source, got " + actual);
        if (claimed) {
            check(grid.volume(BRINE)==0 && grid.transfer(bus,ResourceStack.fluid(BRINE,1),false,false)==0,
                "Claimed drawer hidden and no longer extractable");
            return;
        }
        check(grid.volume(BRINE)==stock && grid.volume("Water")==8000 && grid.volume("Lava")==16000,
            "Brine expected " + stock + " mB, got " + grid.volume(BRINE) + " mB, water and lava isolated");
    }

    @SuppressWarnings("try")
    private void changeLastRatio() {
        recipe.close();
        workshop.reprice(false);
        try (var replacement = Compaction.register(new Compaction.Recipe(RECIPE.id(),RECIPE.items(),List.of(4,4)))) {
            workshop.reprice(false);
        }
        recipe = Compaction.register(RECIPE);
        workshop.reprice(true);
    }

    private void drive(int step) {
        workshop.step(step);
        if (step==141) changeLastRatio();
        if (step==0 && !resume) build();
        if (step==12 && !resume) stock();
        if (step==70) {
            changeRecipe();
            equipment();
            overflow();
            if (resume) {
                tank(8000,175,false);
                variants(17,0,false);
                portableBoundary();
                node(2,8).configure(DOWN,pearl("North"),0,0);
            } else {
                tank(8000,900,false);
                var bus = node(0,15);
                var drain = ResourceStack.fluid(BRINE,725);
                check(bus.network().transfer(bus,drain,false,true)==725 && bus.network().volume(BRINE)==8000
                    && bus.network().transfer(bus,drain,false,false)==725,"Quote and settle a 725 mB withdrawal");
                tank(7275,900,false);
                seal(1,0,14,true);
            }
        }
        if (step==130) {
            if (resume) tank(8000,175,false);
            else {
                tank(7275,900,true);
                seal(1,0,14,false);
                tank(7275,900,false);
            }
        }
        if (step==325) {
            tank(8000,175,false);
            if (resume) {
                variants(0,17,false);
                emptyCartridge();
                check(pearl("North").withQuantity(17).equals(delivery().extract(17,s->true,false))
                    && ItemStack.isEmpty(delivery().extract(17,s->true,false)),"Recover a single full foreign stack");
            } else {
                variants(17,0,true);
                portableBoundary();
                node(2,8).configure(DOWN,pearl("South"),0,0);
                seal(2,-1,8,false);
            }
        }
        if (step==395) {
            variants(resume ? 0 : 17,0,false);
            tank(8000,175,false);
            log("A03 add-on: 13 South in pack, 17 North " + (resume ? "delivered once" : "held in cell"));
            log("A06 add-on: 8,000 mB at drawer, 175 mB at bench, 725 mB recovered");
        }
        if (workshop.complete(step)) finish(true);
    }
}
