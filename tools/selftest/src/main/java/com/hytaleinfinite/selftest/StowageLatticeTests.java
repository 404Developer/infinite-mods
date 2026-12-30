package com.hytaleinfinite.selftest;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.SharedPage;
import com.hytaleinfinite.stowage.StorePage;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import org.joml.Vector3i;
import java.util.concurrent.atomic.AtomicReference;
import static com.hytaleinfinite.api.world.BlockPos.pack;

/** Separate two-boot fixture with the real Lattice runtime, physical storage buses and Stowage. */
public final class StowageLatticeTests extends JavaPlugin {
    private static final int X = 2053, Y = 204, Z = 2053;
    private final AtomicReference<World> first = new AtomicReference<>();
    private final boolean resume = System.getProperty("infinite.test", "").endsWith("Resume");
    private World world;
    private int tick, start, checks;
    private boolean done;
    private ItemStack copper;
    private final StowageControlClock clock = new StowageControlClock();
    private StowageContentionTests contention;
    private StowageBoundaryTests boundary;
    private StowageLatticeFarm farm;
    private StowageLatticeRoutes routes;

    public StowageLatticeTests(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        getEventRegistry().registerGlobal(EventPriority.LAST, StartWorldEvent.class, e -> {
            if (e.getWorld().getName().equals("default")) first.compareAndSet(null, e.getWorld());
        });
    }

    @Override protected void start() {
        WorldTicks.register(w -> {
            if (first.get() != w || done) return;
            world = w;
            try {
                if (!HytaleServer.get().isBooted()) return;
                if (++tick == 1) {
                    log(resume ? "Reopening Stowage and Lattice" : "Mounting Stowage on Lattice");
                    if (!resume) BlockCatalogue.verify(true, this::check, this::log);
                    w.getChunkStore().getChunkSectionReferenceAtBlockAsync(X, Y, Z);
                    clock.start(X, Y, Z);
                    copper = new ItemStack("Ore_Copper");
                    boundary = new StowageBoundaryTests(world,resume,this::check);
                    iron = new ItemStack("Ingredient_Bar_Iron");
                    pick = new ItemStack("Tool_Pickaxe_Iron").withDurability(23);
                }
                boundary.tick();
                if (tick > 1600 + 3*StowageContentionTests.PERIOD) throw new AssertionError("Network fixture timed out");
                var ref = Blocks.sectionRef(w, X, Y, Z);
                if (ref == null) return;
                var section = ref.getStore().getComponent(ref, ChunkSection.getComponentType());
                section.resetActiveTimer();
                var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
                if (ref.getStore().getComponent(ref, sleeping) != null) ref.getStore().tryRemoveComponent(ref, sleeping);
                if (start == 0) {
                    start = tick + 5;
                    w.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(X, Z),
                        WorldChunk.getComponentType()).addKeepLoaded();
                    section.addKeepLoaded();
                }
                // The fake client still performs an asynchronous Hytale login and chunk handshake.
                if (!resume && tick == start+16 && !visitor.hasJoined()) { start++; return; }
                if (tick >= start) run(tick - start);
            } catch (Throwable failure) {
                getLogger().atSevere().withCause(failure).log("[SelfTest] Stowage and Lattice failed");
                finish(false);
            }
        });
    }

    private void log(String message) { getLogger().atInfo().log("[SelfTest] %s", message); }

    private void finish(boolean success) {
        done = true;
        log(success ? "DONE: all " + checks + " checks passed" : "DONE: checks failed after " + checks);
        HytaleServer.get().shutdownServer();
    }

    private void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private void put(int x, int z, String id) {
        check(Blocks.place(world, X + x, Y, Z + z, id, Direction.UP), "Place " + id);
    }

    private Device node(int x, int z) { return Device.at(world, X + x, Y, Z + z); }
    private ItemPort port(int x, int z) { return ItemLookup.find(world, X + x, Y, Z + z, Direction.SOUTH); }

    private long cell(Device device) {
        try (var t = device.beginCellTransaction()) { return t.count(copper); }
    }

    private void priority() {
        var device = node(6, 3);
        var net = device.network();
        check(device.online() && node(6, 1).online(), "Priority bus powered");
        log("A02: visible " + net.stored(copper) + ", on cell " + cell(device));
        if (!resume) {
            check(net.stored(copper) == 760 && cell(device) == 0, "Priority drawer exposed in full");
            var offer = ResourceStack.item(copper, 48);
            int preview = net.transfer(device, offer, true, true);
            log("A02: insertion preview " + preview + " of 48");
            check(preview == 48 && net.stored(copper) == 760, "No debit on preview");
            check(net.transfer(device, offer, true, false) == 48, "Store 48 copper");
            log("A02: cell after insertion " + cell(device));
            check(net.stored(copper) == 808 && cell(device) == 8, "40 to drawer, eight to cell");
            var request = ResourceStack.item(copper, 10);
            check(net.transfer(device, request, false, true) == 10 && cell(device) == 8, "Preview combines both sources");
            check(net.transfer(device, request, false, false) == 10, "Withdraw ten once");
            var bus = node(6,1);
            bus.priority(0);
            var current = ResourceStack.item(copper,798);
            check(net.transfer(device,current,false,false)==798 && net.stored(copper)==0, "Empty the locked drawer");
            check(port(6,0).insert(iron,true)==0 && net.transfer(device,ResourceStack.item(copper,1),true,true)==1
                && cell(device)==0, "Incompatible ore refused on a locked empty front");
            check(net.transfer(device,ResourceStack.item(copper,1),true,false)==1 && cell(device)==0
                && count(6,0,copper)==1, "Equal priority first fills a designated empty drawer");
            check(net.transfer(device,ResourceStack.item(copper,797),true,false)==797 && cell(device)==0,
                "An existing match also wins over an empty cell at equal priority");
            bus.priority(40);
        }
        check(net.stored(copper) == 798 && cell(device) == 0, "Withdraw first from cell");
    }

    private void compact() {
        var bus = node(12, 1);
        var net = bus.network();
        var bars = new ItemStack("Ingredient_Bar_Copper");
        log("A05: canonical units " + net.stored(bars));
        check(net.stored(new ItemStack("Stowage_Copper_Bundle")) == 0
            && net.stored(new ItemStack("Stowage_Copper_Crate")) == 0, "Do not list the same units in three forms");
        if (!resume) {
            check(net.stored(bars) == 82, "Offer 82 bars");
            var want = ResourceStack.item(bars, 81);
            check(net.transfer(bus, want, false, true) == 81 && net.stored(bars) == 82, "Preview 81 canonical units");
            check(net.transfer(bus, want, false, false) == 81, "Withdraw 81 canonical units");
        }
        check(net.stored(bars) == 1, "One base unit left");
    }

    private void fluids() {
        var bus = node(18, 1);
        var net = bus.network();
        log("A06: reservoir " + net.volume("Water") + " mB, column " + node(23,1).network().volume("Water") + " mB");
        check(net.volume("Lava") == 24000, "Lava remains isolated");
        if (!resume) {
            var water = ResourceStack.fluid("Water", 1000);
            check(net.transfer(bus, water, true, true) == 250 && net.volume("Water") == 7750, "Preview 250 of 1000 mB");
            check(FluidLookup.find(world, X+20, Y, Z, Direction.SOUTH).insert("Water", 1000, false) == 1000, "Pay importer with 1,000 mB");
        }
        if (resume) check(net.volume("Water") == 8000, "Filled second reservoir");
        var bottom = node(23, 1);
        var column = bottom.network();
        check(column.volume("Water") == 9000, "Both views count the column once");
        check(column.transfer(bottom, ResourceStack.fluid("Water", 20000), false, true)==9000, "No double extraction");
        check(column.transfer(bottom, ResourceStack.fluid("Water", 20000), true, true)==7000, "No duplicate free space");
    }

    private static final String LIGHT = "Furniture_Crude_Torch";
    private Device disconnected;
    private com.hytaleinfinite.lattice.NetworkView oldNetwork;
    private ItemStack iron, pick;

    private void buildBuses() {
        put(-2,1,"Lattice_Interface");
        // The storage bus has no cable connection through its working face.
        put(-2,2,"Lattice_Glass_Cable");
        put(-1,2,"Lattice_Glass_Cable");
        put(-1,1,"Lattice_Storage_Bus");
        put(20, 0, "Stowage_Field_Cistern");
        put(20, 1, "Lattice_Import_Bus");
        put(19, 1, "Lattice_Creative_Energy_Cell");
        put(0,7,"Stowage_Field_Pack");
        put(2,7,"Stowage_Field_Barrel");
        put(0,8,"Lattice_Import_Bus");
        put(1,8,"Lattice_Drive");
        put(2,8,"Lattice_Export_Bus");
        put(1,9,"Lattice_Creative_Energy_Cell");
        for (int i : new int[]{6,12,18,23}) {
            put(i, 7, switch (i) {
                case 6 -> "Stowage_Drawer";
                case 12 -> "Stowage_Field_Barrel";
                case 18 -> "Stowage_Armoury";
                default -> "Stowage_Iron_Pack";
            });
            put(i,8,"Lattice_Storage_Bus");
            put(i,9,"Lattice_Creative_Energy_Cell");
        }
    }

    private void primeBuses() {
        node(-1,1).configure(Direction.WEST,null,0,0);
        var importer = node(20,1);
        importer.configure(Direction.NORTH, null, 0, 0);
        importer.access(2,false);
        importer.adaptiveTransfers(false);
        var rack = node(1,8);
        rack.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        rack.changed();
        for (int i : new int[]{0,2}) {
            node(i,8).configure(Direction.NORTH, copper, 0, 0);
            node(i,8).adaptiveTransfers(false);
        }
        check(port(0,7).insert(iron.withQuantity(3),false) == 3 && port(0,7).insert(copper.withQuantity(5),false) == 5,
            "Seed placed pack with two materials");
        for (int i : new int[]{6,12,18,23}) {
            node(i,8).configure(Direction.NORTH,null,0,0);
            var offer = i==18 ? pick : new ItemStack(LIGHT,64);
            check(port(i,7).insert(offer,false) == offer.getQuantity(), "Seed physical store " + i);
        }
    }

    private int count(int x, int z, ItemStack key) {
        var item = port(x,z).extract(key.getItem().getMaxStack(), s -> s.isStackableWith(key), true);
        return ItemStack.isEmpty(item) ? 0 : item.getQuantity();
    }

    private void mounted() {
        var torch = new ItemStack(LIGHT);
        for (int i : new int[]{6,12,18,23}) {
            var device = node(i,8);
            var net = device.network();
            var item = i == 18 ? pick : torch;
            int n = i == 18 ? 1 : 64;
            check(net != null && device.online() && net.stored(item)==n && count(i,7,item)==n,
                "Bus and unmodified underlying stock agree at " + i + " / " + (net == null ? -1 : net.stored(item)) + " vs " + count(i,7,item));
            check(net.transfer(device,ResourceStack.item(item,n),false,true)==n, "Available once at " + i);
        }
        var loop = node(-1,1);
        log("A03: same-grid Interface online=" + node(-2,1).online() + ", bus online=" + loop.online()
            + ", visible=" + (loop.network()==null ? -1 : loop.network().stored(copper)));
        check(loop.online() && node(-2,1).online() && loop.network().stored(copper)==11
            && loop.network().transfer(loop,ResourceStack.item(copper,12),false,true)==11,
            "A03 an Interface facing a bus on its own grid adds no second supply");
        var bus = node(6,8);
        var net = bus.network();
        var one = ResourceStack.item(torch,1);
        bus.access(1,false);
        check(net.stored(torch)==0 && net.transfer(bus,one,false,false)==0
            && net.transfer(bus,one,true,true)==1, "Insertion-only bus excludes outbound stock");
        bus.access(2,false);
        check(net.stored(torch)==64 && net.transfer(bus,one,true,false)==0
            && net.transfer(bus,one,false,true)==1, "Extraction-only bus refuses writes");
        bus.access(0,false);
        try (var deny = com.hytaleinfinite.api.interaction.MachinePermissions.register(contact ->
                com.hytaleinfinite.api.interaction.MachinePermissions.Decision.DENY)) {
            check(net.stored(torch)==0 && net.transfer(bus,one,false,false)==0 && net.transfer(bus,one,true,false)==0,
                "Revoked permissions close a live bus");
        }
        check(net.stored(torch)==64 && count(6,7,torch)==64, "Restore permissions with no movement");
    }

    private void delivery() {
        var water = FluidLookup.find(world,X+20,Y,Z,Direction.SOUTH);
        long filled = node(18,1).network().volume("Water");
        log("A06: after real Import Bus " + filled + " mB and " + water.amount() + " mB at source");
        check(filled==8000 && water.amount()==750, "A real bus moved just 250 mB");
        check(node(18,1).network().volume("Lava")==24000, "Water import left lava alone");
        log("A03: pack retained " + count(0,7,iron) + " iron, barrel received " + count(2,7,copper) + " copper");
        check(count(0,7,iron)==3 && count(0,7,copper)==0 && count(2,7,copper)==5 && count(2,7,iron)==0
            && cell(node(1,8))==0, "Filtered import from pack and export to barrel, exactly once");
    }

    private long localCopper(int dx) {
        long[] result = {0};
        for (var source : port(dx,7).stockSources())
            source.visitStock((s,n) -> { if (s.isStackableWith(copper)) result[0] += n; });
        return result[0];
    }

    /** The export must leave the payment on the drive until the actual receiver accepts it. */
    private void saturation(int step) {
        if (step==250) {
            var rack = node(1,8);
            var target = port(2,7).stockInputs(copper).getFirst();
            check(target.insertStock(copper,1000,false)==670 && localCopper(2)==675, "A03 fill the entire export barrel");
            check(rack.network().transfer(rack,ResourceStack.item(copper,3),true,false)==3 && cell(rack)==3,
                "A03 queue three before a blocked export");
        }
        if (step==288) {
            check(cell(node(1,8))==3 && localCopper(2)==675 && count(0,7,iron)==3, "Full receiver preserves the entire payment");
            check(port(2,7).stockSources().getFirst().extractStock(copper,673,false)==673 && localCopper(2)==2,
                "Open space at the destination");
        }
        if (step==365) {
            check(cell(node(1,8))==0 && localCopper(2)==5, "A03 pending three exported once on reopening the barrel");
            log("A03: full receiver held 675 and three waited, then two plus three after the drain");
        }
    }

    private void interruptedExport(int step) {
        if (!resume && step==440) {
            var drive = node(1,8);
            var barrel = port(2,7).stockInputs(copper).getFirst();
            check(barrel.insertStock(copper,670,false)==670 && localCopper(2)==675,"Fill receiver again before restart");
            check(drive.network().transfer(drive,ResourceStack.item(copper,3),true,false)==3,
                "Queue three paid copper for a blocked export across a real shutdown");
        }
        if (!resume && step==600 || resume && step==85) {
            var drive = node(1,8);
            check(node(2,8).online() && cell(drive)==3 && localCopper(2)==675 && count(0,7,iron)==3,
                "A03 pending export on " + (resume ? "restored" : "original") + " drive");
            if (resume) check(port(2,7).stockSources().getFirst().extractStock(copper,673,false)==673,
                "Open space only after reload");
        }
        if (resume && step==200) {
            delivery();
            check(localCopper(2)==5 && cell(node(1,8))==0, "A03 one payment across a blocked restart");
            log("A03: three paid copper waited on the drive across restart and exported once");
        }
    }

    private void counted(boolean afterRestart) {
        var device = node(23,8);
        var net = device.network();
        var amount = ResourceStack.item(copper,9001);
        if (!afterRestart) {
            check(net.transfer(device,amount,true,true)==9001 && localCopper(23)==0, "Preview 9001 into one fitted pack");
            check(net.transfer(device,amount,true,false)==9001 && localCopper(23)==9001, "A01 one paid insertion into a scaled pack");
        }
        check(net.stored(copper)==9001 && localCopper(23)==9001 && count(23,7,copper)==25,
            "A01 visible 9001 with native maximum 25");
        check(net.transfer(device,amount,false,true)==9001 && localCopper(23)==9001, "Capped native view does not cap a catalogue");
        if (afterRestart) check(net.transfer(device,amount,false,false)==9001 && localCopper(23)==0
            && net.transfer(device,amount,false,false)==0, "A01 settlement after restart cannot repeat");
    }

    private void outages(int step) {
        var torch = new ItemStack(LIGHT);
        if (step==100) {
            disconnected = node(12,8);
            oldNetwork = disconnected.network();
            put(12,8,"air");
            put(23,9,"air");
        }
        if (step==164) {
            check(count(12,7,torch)==64 && count(23,7,torch)==64, "Disconnect preserves local physical stock");
            check(oldNetwork.transfer(disconnected,ResourceStack.item(torch,1),false,false)==0, "Removed bus cannot spend");
            var dark = node(23,8);
            check(!dark.online() && dark.network().stored(torch)==0
                && dark.network().transfer(dark,ResourceStack.item(torch,1),false,false)==0, "Unpowered bus cannot spend");
            put(12,8,"Lattice_Storage_Bus");
            put(23,9,"Lattice_Creative_Energy_Cell");
        }
        if (step==179) node(12,8).configure(Direction.NORTH,null,0,0);
        if (step==245) {
            check(node(12,8)!=disconnected && oldNetwork.transfer(disconnected,ResourceStack.item(torch,1),false,false)==0,
                "Replacement never reopens the old handle");
            mounted();
            delivery();
            log("A07: reconnection, replacement and power loss preserved stock");
        }
    }

    private final PretendPlayer visitor = new PretendPlayer(67);
    private ItemContainer bar;
    private static final int[] SPANS = {0,1,2,3,7,8,12,13,17,20,23};

    private void buildAliases() {
        for (int i : SPANS) {
            String id = switch (i) {
                case 0 -> "Stowage_Drawer";
                case 1 -> Cabinet.CONTROLLER;
                case 2, 3 -> "Stowage_Store_Access";
                case 7, 8 -> Cabinet.CHEST;
                case 12, 13 -> "Stowage_Echo_Drawer";
                case 17 -> "Stowage_Compacting_Drawer_3";
                case 20 -> "Stowage_Iron_Barrel";
                default -> Pack.IRON;
            };
            put(i,19,id);
            put(i,20,"Lattice_Storage_Bus");
        }
        for (int i : new int[]{0,7,12,17,20,23}) put(i,21,"Lattice_Creative_Energy_Cell");
        for (int i : new int[]{1,8,13}) put(i,21,"Lattice_Terminal");
        for (int i : new int[]{1,2,3,7,12,13,20}) {
            check(Blocks.place(world,X+i,Y-1,Z+21,"Rock_Stone",Direction.UP),"A01 platform");
        }
        check(Blocks.place(world,X+8,Y-1,Z+15,"Rock_Stone",Direction.UP),"A04 platform");
    }

    private void primeAliases() {
        for (int i : SPANS) node(i,20).configure(Direction.NORTH,null,0,0);
        var torches = new ItemStack(LIGHT,64);
        for (int i : new int[]{0,20,23}) check(port(i,19).insert(torches,false)==64, "64 torches at " + i);
        for (int i : new int[]{7,8}) check(port(i,19).insert(torches.withQuantity(32),false)==32, "Chest prefill " + i);
        check(port(17,19).insert(new ItemStack("Stowage_Copper_Crate"),false)==1 &&
            port(17,19).insert(new ItemStack("Ingredient_Bar_Copper"),false)==1, "Second 82-bar balance");
        visitor.join();
    }

    private void openStore(int x, int z) {
        visitor.stand(X+x+.5,Y,Z+z+2.5);
        var page = StorePage.open(visitor.ref(),BlockModule.getBlockEntity(world,X+x,Y,Z+z));
        check(page!=null, "Open physical store "+x+" / "+z);
        visitor.open(page);
    }

    private void openLink(int x, boolean echo) {
        visitor.stand(X+x+.5,Y,Z+21.5);
        var p = new Vector3i(X+x,Y,Z+19);
        if (echo) visitor.open(SharedPage.open(world,visitor.ref(),p));
        else visitor.open(NetworkPage.open(world,visitor.ref(),p));
    }

    private void configureAliases(int step) {
        switch (step) {
            case 37 -> {
                check(visitor.hasJoined(), "Return Tag user joined");
                visitor.keepUp(true);
                var ref = visitor.ref().getReference();
                var hot = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
                hot.setActiveSlot((byte)0,ref,ref.getStore());
                bar = hot.getInventory();
                bar.clear();
                ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory().clear();
                var shell = new ItemStack(Pack.IRON);
                var bag = Pack.read(shell);
                check(bag.fit(new ItemStack(Pack.RESTOCK)) && bag.target(new ItemStack("Ingredient_Bar_Copper"),1),
                    "Restock the same copper bar the assembler wants");
                bar.setItemStackForSlot((short)0,new ItemStack(Pack.TAG),false);
                bar.setItemStackForSlot((short)1,bag.write(shell),false);
                openStore(8,13);
            }
            case 43 -> visitor.click("Bind");
            case 49 -> visitor.click("Restock");
            case 55 -> check(visitor.text("Preview").contains("1 out"), "A04 preview saw the last bar " + visitor.text("Notice"));
            case 67, 74 -> visitor.click("Confirm");
            case 71 -> check(visitor.text("Preview").contains("0 out") && visitor.text("Notice").contains("Things changed"),
                "A04 redraws stale preview after actual CPU reservation " + visitor.text("Notice"));
            case 79 -> {
                check(Pack.read(bar.getItemStack((short)1)).items().isEmpty() &&
                    node(6,14).reserved(new ItemStack("Ingredient_Bar_Copper"))==1, "Exactly one consumer paid after repeated confirmation");
                visitor.dismiss();
                log("A04: a real CPU reservation invalidated an open Return Tag preview. The pack received zero.");
            }
            case 86 -> {
                bar.setItemStackForSlot((short)0,new ItemStack(NetworkTool.LINK),false);
                openLink(1,false);
            }
            case 91 -> visitor.click("Select");
            case 96,111,126,152,179 -> visitor.dismiss();
            case 101 -> openLink(2,false);
            case 116 -> openLink(3,false);
            case 106,121 -> visitor.click("Add");
            case 132 -> {
                check(count(2,19,new ItemStack(LIGHT))==64 && count(3,19,new ItemStack(LIGHT))==64,
                    "Both access points share the same drawer");
                bar.setItemStackForSlot((short)0,ItemStack.EMPTY,false);
                openStore(7,19);
            }
            case 137 -> visitor.click("Controls");
            case 142 -> visitor.click("Pair");
            case 147 -> check(port(7,19).stockSources().size()==2, "Join the pair from the actual store menu " + visitor.text("Notice"));
            case 159 -> {
                bar.setItemStackForSlot((short)0,new ItemStack(NetworkTool.LINK),false);
                openLink(12,true);
            }
            case 165 -> visitor.click("Create");
            case 171 -> visitor.click("Copy");
            case 185 -> openLink(13,true);
            case 191 -> visitor.click("Join");
            case 198 -> {
                check(visitor.text("Notice").contains("Joined") && port(13,19).insert(new ItemStack(LIGHT,64),false)==64
                    && count(12,19,new ItemStack(LIGHT))==64, "Echo stock via peer " + visitor.text("Notice"));
                visitor.dismiss();
            }
            case 211 -> {
                bar.clear();
                bar.setItemStackForSlot((short)1,new ItemStack("Stowage_Stack_Extreme"),false);
                openStore(23,7);
            }
            case 223 -> visitor.click("Belt",1,false);
            case 229 -> {
                check(ItemStack.isEmpty(bar.getItemStack((short)1)), "Activate a real pack fitting " + visitor.text("Notice"));
                visitor.dismiss();
            }
            case 253 -> {
                counted(false);
                verifyAliases(true);
                for (int i : SPANS) put(i,20,"air");
            }
            case 297 -> {
                for (int i : new int[]{0,12,20,23}) check(count(i,19,new ItemStack(LIGHT))==64, "Local stock after unmount " + i);
                var left = Cabinet.at(world,pack(X+7,Y,Z+19));
                var right = Cabinet.at(world,pack(X+8,Y,Z+19));
                check(left.contents().getFirst().getQuantity()==32
                    && right.contents().getFirst().getQuantity()==32, "Physical halves retain 32 each");
                for (int i : new int[]{1,8,13}) check(node(i,21).network().stored(new ItemStack(LIGHT))==0, "No stock on detached grid");
                for (int i : SPANS) put(i,20,"Lattice_Storage_Bus");
            }
            case 311 -> { for (int i : SPANS) node(i,20).configure(Direction.NORTH,null,0,0); }
            case 317 -> {
                bar.clear();
                bar.setItemStackForSlot((short)1,new ItemStack("Stowage_Compression"),false);
                check(port(20,19).insert(new ItemStack("Ingredient_Bar_Copper"),false)==1
                    && port(20,19).insert(new ItemStack("Stowage_Copper_Crate"),false)==1, "Pay for two forms in consecutive slots");
                openStore(20,19);
            }
            case 323 -> visitor.click("Rig");
            case 329 -> visitor.click("Belt",1,false);
            case 335 -> visitor.click("Cargo",1,false);
            case 341 -> {
                check(ItemStack.isEmpty(bar.getItemStack((short)1)), "Mount Compression in the online barrel " + visitor.text("Notice"));
                visitor.dismiss();
            }
            case 376 -> { verifyAliases(false); consecutive(false); }
        }
    }

    private void verifyAliases(boolean firstVisit) {
        for (int i : new int[]{1,8,13,20,23}) {
            var bus = node(i,20);
            var terminal = i<20 ? node(i,21) : bus;
            var net = terminal.network();
            var sample = new ItemStack(LIGHT);
            long shown = net.stored(sample);
            var request = ResourceStack.item(sample,96);
            int offered = net.transfer(terminal,request,false,true);
            log("A01: row "+i+" displayed "+shown+", preview "+offered);
            check(bus.online() && terminal.online() && shown==64 && offered==64 && net.stored(sample)==64,
                "Source once at "+i+" / "+shown+" / "+offered);
        }
        var bus = node(17,20);
        var net = bus.network();
        var bar = new ItemStack("Ingredient_Bar_Copper");
        if (firstVisit) {
            for (int left=82; left>1; left-=9) {
                check(net.stored(bar)==left && net.transfer(bus,ResourceStack.item(bar,9),false,false)==9,
                    "Nine canonical bars from "+left);
            }
        }
        check(net.stored(bar)==1 && net.stored(new ItemStack("Stowage_Copper_Bundle"))==0, "Nine orders leave one unit");
    }

    private void consecutive(boolean reload) {
        var bus = node(20,20);
        var net = bus.network();
        var bar = new ItemStack("Ingredient_Bar_Copper");
        check(net.stored(new ItemStack("Stowage_Copper_Bundle"))==0
            && net.stored(new ItemStack("Stowage_Copper_Crate"))==0, "A05 no virtual forms at the Storage Bus");
        if (!reload) {
            var request = ResourceStack.item(bar,81);
            check(net.stored(bar)==82 && net.transfer(bus,request,false,true)==81 && net.stored(bar)==82,
                "A05 preview one crate against a single 82-unit balance " + net.stored(bar));
            check(net.transfer(bus,request,false,false)==81, "Pay once for a crate's worth of bars");
        }
        check(net.stored(bar)==1 && net.stored(new ItemStack(LIGHT))==64,"A05 one paid bar and the independent torches remain");
    }

    private void buildCraft() {
        String[] line = {"Creative_Energy_Cell", "Drive", "Interface", "Pattern_Terminal", "Pattern_Provider", "Assembler",
            "Crafting_Storage_1K", "Crafting_Terminal", "Storage_Bus"};
        for (int i = 0; i < line.length; i++) put(i,14,"Lattice_" + line[i]);
        put(8,13,Cabinet.CONTROLLER);
        put(9,13,"Stowage_Drawer");
        check(Blocks.place(world,X+4,Y+1,Z+14,"Lattice_Controller",Direction.UP), "Power the pattern network");
    }

    private void prepareCraft() {
        var drive = node(1,14);
        drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        drive.changed();
        node(8,14).configure(Direction.NORTH,null,0,0);
        node(8,14).priority(60);
        var bar = new ItemStack("Ingredient_Bar_Copper");
        check(port(8,13).insert(bar,false)==1 && Cabinet.toggleLock(world,pack(X+9,Y,Z+13),null,bar),
            "Set dedicated copper drawer for crafting");
    }

    private void reserveCraft() {
        var cpu = node(6,14);
        var pattern = node(3,14);
        var terminal = node(7,14);
        var bus = node(8,14);
        var provider = node(4,14);
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var fibre = new ItemStack("Ingredient_Fibre");
        var net = terminal.network();
        var recipe = MachineRecipes.automatic(BenchType.Crafting).stream()
            .filter(r -> r.getPrimaryOutput()!=null && "Stowage_Blank_Fitting".equals(r.getPrimaryOutput().getItemId()))
            .findFirst().orElseThrow().getId();
        check(cpu.online() && terminal.online() && node(5,14).online() && bus.online(), "Crafting line online");
        pattern.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
        check(Crafting.encode(pattern,recipe)
            && Containers.move(pattern.result(),(short)0,provider.bays(),(short)0,1)==1, "Encode a real Stowage recipe");
        provider.changed();
        try (var tx = node(1,14).beginCellTransaction()) {
            check(tx.insert(fibre,2)==2 && tx.count(fibre)==2 && tx.count(bar)==0, "The drawer and cell own different ingredients");
            tx.commit();
        }
        check(net.stored(fibre)==2 && net.stored(bar)==1 && count(8,13,bar)==1, "Fibre in cell, copper in drawer");
        bus.access(1,false);
        // A missing ingredient leaves a waiting order. The CPU must not debit the available fibre either.
        var waiting = Crafting.request(terminal,recipe,1);
        check(waiting.startsWith("Queued") && cpu.pending()==1 && cpu.reserved(bar)==0 && cpu.reserved(fibre)==0
            && net.stored(fibre)==2 && count(8,13,bar)==1, "An insertion-only ingredient cannot be reserved " + waiting
            + " / " + cpu.pending() + " / " + cpu.reserved(bar) + " / " + cpu.reserved(fibre));
        check(Crafting.cancelJob(cpu) && cpu.pending()==0 && count(8,13,bar)==1 && net.stored(fibre)==2,
            "Cancelling an unpaid order does not invent a refund");
        bus.access(0,false);
        var reply = Crafting.request(terminal,recipe,1);
        check(reply.startsWith("Queued") && cpu.reserved(bar)==1 && cpu.reserved(fibre)==2 && count(8,13,bar)==0,
            "Reserve one bar and two fibre " + reply + " / " + cpu.reserved(bar) + " / " + cpu.reserved(fibre));
        check(!Crafting.request(terminal,recipe,1).startsWith("Queued") && cpu.reserved(bar)==1 && net.stored(fibre)==0,
            "Competing job cannot spend reserved materials");
        check(Crafting.cancelJob(cpu) && !Crafting.cancelJob(cpu) && net.stored(fibre)==2
            && net.stored(bar)==1 && count(8,13,bar)==1, "Cancellation refunds once to eligible destinations");
        check(Crafting.request(terminal,recipe,1).startsWith("Queued") && Crafting.suspendJob(cpu,true)
            && cpu.jobSuspended() && cpu.reserved(bar)==1 && cpu.reserved(fibre)==2, "Persist a suspended physical stock order");
        log("A04: one bar from the drawer and two fibre from the cell reserved, cancelled, then suspended");
    }

    private void resumeCraft() {
        var cpu = node(6,14);
        var net = cpu.network();
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var fibre = new ItemStack("Ingredient_Fibre");
        check(cpu.jobSuspended() && cpu.reserved(bar)==1 && cpu.reserved(fibre)==2 && net.stored(bar)==0
            && net.stored(fibre)==0 && count(8,13,bar)==0, "Restart retains only the CPU's paid ingredients");
        check(Crafting.suspendJob(cpu,false), "Resume one interrupted order");
    }

    private void verifyCraft() {
        var cpu = node(6,14);
        var net = cpu.network();
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var fibre = new ItemStack("Ingredient_Fibre");
        var product = new ItemStack("Stowage_Blank_Fitting");
        log("A04: " + net.stored(product) + " finished fitting, " + cpu.pending() + " pending");
        check(cpu.pending()==0 && net.stored(product)==1 && net.stored(bar)==0 && net.stored(fibre)==0
            && cpu.reserved(bar)==0 && cpu.reserved(fibre)==0, "One actual output and no duplicate payment");
    }

    /** The native Cookingbench recipe has one primary result and a returned container. */
    private void knead(int step) {
        if (!resume) return;
        if (step == 235) put(8,12,"Stowage_Drawer");
        if (step != 250 && step != 460) return;
        var cpu = node(6,14);
        var net = cpu.network();
        var water = new ItemStack("*Deco_Tankard_State_Filled_Water");
        var flour = new ItemStack("Ingredient_Flour");
        var egg = new ItemStack("Food_Egg");
        var dough = new ItemStack("Ingredient_Dough");
        var vessel = new ItemStack("Deco_Tankard");
        if (step==250) {
            var pattern = node(3,14);
            var provider = node(4,14);
            var recipe = MachineRecipes.automatic(BenchType.Crafting).stream()
                .filter(r -> r.getPrimaryOutput()!=null && dough.getItemId().equals(r.getPrimaryOutput().getItemId()))
                .filter(r -> r.getOutputs().length==2).findFirst().orElseThrow();
            check(port(8,12).insert(flour,false)==1 && Cabinet.toggleLock(world,pack(X+8,Y,Z+12),null,flour),
                "A04 reserve a flour drawer for the second recipe");
            try (var tx = node(1,14).beginCellTransaction()) {
                check(tx.insert(egg,2)==2 && tx.insert(water,1)==1,"Cell holds a full tankard and two eggs");
                tx.commit();
            }
            pattern.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
            check(Crafting.encode(pattern,recipe.getId())
                && Containers.move(pattern.result(),(short)0,provider.bays(),(short)1,1)==1,"Encode the native dough recipe");
            provider.changed();
            check(net.stored(flour)==1 && net.stored(egg)==2 && net.stored(water)==1,"A04 materials visible once");
            String reply = Crafting.request(node(7,14),recipe.getId(),1);
            check(reply.startsWith("Queued") && cpu.reserved(flour)==1 && cpu.reserved(egg)==2 && cpu.reserved(water)==1,
                "A04 pay for the dough once " + reply);
        } else {
            check(cpu.pending()==0 && net.stored(dough)==1 && net.stored(vessel)==1 && net.stored(flour)==0
                && net.stored(water)==0 && net.stored(egg)==0,"A04 single dough and empty tankard after crafting");
            try (var tx = node(1,14).beginCellTransaction()) {
                check(tx.count(dough)==1 && tx.count(vessel)==1,"Both outputs avoided the locked ingredient drawers");
            }
            log("A04: one dough and one returned tankard reached the drive, one flour, two eggs and one filled tankard paid");
        }
    }

    private static final String GRANT = "stowage.supply.survival";
    private static final int[] PRIVATE = {14,18,22};

    // Physical pipe overflow is armed on a real, locked fluid drawer.
    // The storage bus and its previews may only accept physically stored mB.
    private void paidLiquid(int step) {
        final int x=25;
        if (resume && step!=65) return;
        if (!resume) switch (step) {
            case 0 -> {
                put(x,13,"Stowage_Fluid_Drawer");
                put(x,14,"Lattice_Storage_Bus");
                put(x,15,"Lattice_Creative_Energy_Cell");
            }
            case 14 -> node(x,14).configure(Direction.NORTH,null,0,0);
            case 780 -> {
                var face=FluidLookup.find(world,X+x,Y,Z+13,Direction.SOUTH);
                check(face!=null && face.capacity()==32000 && face.insert("Water",31998,false)==31998,"A05 leave two mB free");
                bar.clear();
                bar.setItemStackForSlot((short)0,new ItemStack("Stowage_Drawer_Overflow"),false);
                visitor.stand(X+x+.5,Y,Z+15.5);
                var page=com.hytaleinfinite.stowage.CisternPage.open(visitor.ref(),BlockModule.getBlockEntity(world,X+x,Y,Z+13));
                check(page!=null,"A05 reach liquid fitting");
                visitor.open(page);
            }
            case 786 -> visitor.click("UtilityFit");
            case 792 -> visitor.click("Lock");
            case 798 -> visitor.click("UtilityRun");
            case 804 -> {
                check(visitor.text("Notice").contains("PERMANENT LOSS"),"A05 explicit liquid warning " + visitor.text("Notice"));
                visitor.click("UtilityRun");
            }
            case 810 -> {
                check(visitor.text("UtilityRunText").contains("Armed"),"A05 confirm liquid overflow " + visitor.text("Notice"));
                visitor.dismiss();
            }
        }
        if (!resume && step!=820) return;
        var face=FluidLookup.find(world,X+x,Y,Z+13,Direction.SOUTH);
        var bus=node(x,14);
        var net=bus.network();
        var offer=ResourceStack.fluid("Water",7);
        check(bus.online() && face.insert("Water",7,true)==7,"A05 still armed for ordinary fluid pipes");
        if (!resume) {
            check(net.transfer(bus,offer,true,true)==2 && face.amount()==31998,"A05 quote two mB without changing the tank");
            check(net.transfer(bus,offer,true,false)==2,"A05 debit only the two real mB");
        }
        check(net.transfer(bus,offer,true,true)==0 && net.transfer(bus,offer,true,false)==0
            && face.amount()==32000 && net.volume("Water")==32000,"A05 full tank refused a bus delivery");
        log("A05: 32000 mB paid, 7 mB rejected by storage bus with physical overflow still armed");
    }

    private void suppliedLiquid(int step) {
        final int x=25, z=17;
        if (resume && step!=66) return;
        if (!resume) switch (step) {
            case 0 -> {
                put(x,z,"Stowage_Fluid_Drawer");
                put(x,z+1,"Lattice_Storage_Bus");
                put(x,z+2,"Lattice_Creative_Energy_Cell");
            }
            case 14 -> node(x,z+1).configure(Direction.NORTH,null,0,0);
            case 830 -> {
                var ref=visitor.ref().getReference();
                var permissions=PermissionsModule.get();
                check(new java.util.UUID(0,67).equals(visitor.ref().getUuid()) && !visitor.ref().hasPermission(PermissionsModule.ROOT,false),
                    "Only the A05 simulated user may receive the temporary grant");
                Player.setGameMode(ref,GameMode.Creative,ref.getStore());
                permissions.addUserPermission(visitor.ref().getUuid(),java.util.Set.of(PermissionsModule.ROOT));
                var face=FluidLookup.find(world,X+x,Y,Z+z,Direction.SOUTH);
                check(face!=null && face.insert("Water",1234,false)==1234,"A05 water seed");
                bar.clear();
                bar.setItemStackForSlot((short)0,new ItemStack("Stowage_Drawer_Provider"),false);
                visitor.stand(X+x+.5,Y,Z+z+2.5);
                var page=com.hytaleinfinite.stowage.CisternPage.open(visitor.ref(),BlockModule.getBlockEntity(world,X+x,Y,Z+z));
                check(page!=null,"A05 supply drawer");
                visitor.open(page);
            }
            case 836 -> visitor.click("Lock");
            case 842 -> visitor.click("UtilityFit");
            case 848 -> visitor.click("UtilityRun");
            case 854 -> {
                check(visitor.text("UtilityRunText").contains("Allow"),"A05 grant warning");
                visitor.click("UtilityRun");
            }
            case 860 -> {
                check(visitor.text("UtilityRunText").contains("Stop"),"A05 explicit grant " + visitor.text("Notice"));
                visitor.dismiss();
            }
        }
        if (!resume && step!=870 && step!=878) return;
        var face=FluidLookup.find(world,X+x,Y,Z+z,Direction.SOUTH);
        var bus=node(x,z+1);
        var net=bus.network();
        var offer=ResourceStack.fluid("Water",7);
        boolean active=!resume && step==870;
        check(bus.online() && face.extract("Water",7,false)==(active?7:0) && face.amount()==1234,
            "A05 only the live machine grant copies water");
        check(net.volume("Water")==0 && net.transfer(bus,offer,false,true)==0 && net.transfer(bus,offer,false,false)==0
            && net.transfer(bus,offer,true,true)==0 && net.transfer(bus,offer,true,false)==0 && face.amount()==1234,
            "A05 private liquid sample cannot pay or accept a digital order");
        log("A05 vending: 1234 mB left, bus reads zero, machine grant " + active);
        if (active) {
            PermissionsModule.get().removeUserPermission(visitor.ref().getUuid(),java.util.Set.of(PermissionsModule.ROOT));
            var ref=visitor.ref().getReference();
            Player.setGameMode(ref,GameMode.Adventure,ref.getStore());
            check(!visitor.ref().hasPermission(PermissionsModule.ROOT,false),"A05 grant removed before logout");
        }
    }

    private void privateStock(int step) {
        if (step == 63 && resume) {
            for (int i = 0; i < PRIVATE.length; i++) verifyPrivate(i,true);
            return;
        }
        if (resume) return;
        if (step == 0) {
            for (int x : PRIVATE) {
                put(x,13,x==22 ? "Stowage_Field_Barrel" : "Stowage_Iron_Barrel");
                put(x,14,"Lattice_Storage_Bus");
                put(x,15,"Lattice_Creative_Energy_Cell");
            }
        }
        if (step == 14) for (int x : PRIVATE) node(x,14).configure(Direction.NORTH,null,0,0);
        int elapsed = step-390;
        if (elapsed < 0 || elapsed >= PRIVATE.length*85) return;
        int index = elapsed/85, t = elapsed%85, x = PRIVATE[index];
        var player = visitor.ref();
        var ref = player.getReference();
        var permissions = PermissionsModule.get();
        String required = index==0 ? GRANT : PermissionsModule.ROOT;
        switch (t) {
            case 0 -> {
                check(new java.util.UUID(0,67).equals(player.getUuid()) && !player.hasPermission(required,false),
                    "Only the scripted A05 visitor may receive a temporary permission");
                bar.clear();
                Player.setGameMode(ref,index==1 ? GameMode.Creative : GameMode.Adventure,ref.getStore());
                if (index!=2) permissions.addUserPermission(player.getUuid(),java.util.Set.of(required));
            }
            case 7 -> {
                var fitting = new ItemStack(index==0 ? "Stowage_Infinite_Supply"
                    : index==1 ? "Stowage_Creative_Supply" : "Stowage_Advanced_Disposal");
                bar.setItemStackForSlot((short)1,fitting,false);
                if (index!=2) check(port(x,13).insert(copper.withQuantity(2),false)==2,"Seed the ordinary tray");
                else bar.setItemStackForSlot((short)2,copper,false);
                openStore(x,13);
            }
            case 13 -> visitor.click("Rig");
            case 19 -> visitor.click("Belt",1,false);
            case 25 -> {
                check(ItemStack.isEmpty(bar.getItemStack((short)1)), "A05 install fitting " + index + " / " + visitor.text("Notice"));
                if (index==2) visitor.click("Belt",2,false);
                else visitor.click("Cargo",0,false);
            }
            case 31 -> {
                if (index==2) visitor.click("RigConfig");
                else {
                    check(count(x,13,copper)==1,"One seed moved to the private fitting");
                    visitor.dismiss();
                    permissions.removeUserPermission(player.getUuid(),java.util.Set.of(required));
                    Player.setGameMode(ref,GameMode.Adventure,ref.getStore());
                    check(!player.hasPermission(required,false),"Remove the temporary test permission");
                }
            }
            case 37 -> { if (index==2) visitor.click("RigOption0"); }
            case 43 -> { if (index==2) visitor.click("RigOption1"); }
            case 49 -> { if (index==2) visitor.click("RigOption3"); }
            case 55 -> { if (index==2) visitor.click("RigOption5"); }
            case 61 -> {
                if (index==2) {
                    check(visitor.text("Notice").contains("PERMANENT LOSS"),"A05 review pipe overflow before arming it");
                    visitor.click("RigOption4");
                }
            }
            case 67 -> {
                if (index==2) {
                    check(visitor.text("Modules").contains("Armed"),"Confirm manual, collector and port disposal " + visitor.text("Notice"));
                    visitor.dismiss();
                }
            }
            case 76 -> verifyPrivate(index,false);
        }
    }

    private void verifyPrivate(int index, boolean reboot) {
        int x = PRIVATE[index];
        var bus = node(x,14);
        var net = bus.network();
        var one = ResourceStack.item(copper,1);
        check(bus.online(),"A05 private stock bus is online");
        if (index==2) {
            if (!reboot) {
                var full = ResourceStack.item(copper,682);
                check(net.transfer(bus,full,true,true)==675 && net.stored(copper)==0,"Disposal grants no free void space");
                check(net.transfer(bus,full,true,false)==675,"Only physical storage accepts this batch");
            }
            check(port(x,13).insert(copper,true)==1,"A05 the physical overflow fitting really is armed");
            check(net.transfer(bus,one,true,true)==0 && net.transfer(bus,one,true,false)==0 && net.stored(copper)==675
                && Cabinet.at(world,pack(X+x,Y,Z+13)).contents().stream().filter(copper::isStackableWith)
                    .mapToInt(ItemStack::getQuantity).sum()==675,"A05 reject overflow without voiding the stock");
        } else {
            if (!reboot) {
                var both = ResourceStack.item(copper,2);
                check(net.stored(copper)==1 && net.transfer(bus,both,false,true)==1 && net.transfer(bus,both,false,false)==1,
                    "Withdraw only the paid copper, never the sample");
            }
            check(net.stored(copper)==0 && count(x,13,copper)==0 && net.transfer(bus,one,false,false)==0,
                "A05 no supply copies on the network " + index);
        }
        if (index==2) log("A05: private seeds invisible and disposal refused overflow above 675 after " + (reboot ? "restart" : "payment"));
    }

    private StowageExchangeTests exchange;

    private void run(int step) {
        if (step == 0) farm = new StowageLatticeFarm(world,this::check);
        if (step == 0) routes = new StowageLatticeRoutes(world,this::check,this::log);
        routes.play(step,resume,visitor,bar);
        farm.play(step,resume);
        if (step == 82) log("I07: seven live Lattice crops, locked samples and exact three-seed packs");
        if (step == 0 && !resume) {
            buildBuses();
            buildCraft();
            buildAliases();
            put(0, 0, "Stowage_Drawer");
            put(1, 0, "Stowage_Store_Controller");
            put(2, 0, "Stowage_Field_Chest");
            put(0, 1, "Lattice_Storage_Bus");
            put(1, 1, "Lattice_Storage_Bus");
            put(0, 2, "Lattice_Creative_Energy_Cell");
            put(1, 2, "Lattice_Drive");
            for (int i : new int[]{6, 12, 18, 23}) {
                put(i, 0, switch (i) {
                    case 6 -> "Stowage_Drawer";
                    case 12 -> "Stowage_Compacting_Drawer_3";
                    case 18 -> "Stowage_Fluid_Drawer_4";
                    default -> "Stowage_Field_Cistern";
                });
                put(i, 1, "Lattice_Storage_Bus");
                put(i, 2, "Lattice_Creative_Energy_Cell");
            }
            put(6, 3, "Lattice_Drive");
            check(Blocks.place(world, X+23, Y+1, Z, "Stowage_Field_Cistern", Direction.UP), "Upper tank");
            check(Blocks.place(world, X+23, Y+1, Z+1, "Lattice_Storage_Bus", Direction.UP), "Upper tank bus");
        }
        if (step == 14 && !resume) {
            primeBuses();
            prepareCraft();
            primeAliases();
            for (int i = 0; i < 2; i++) node(i, 1).configure(Direction.NORTH, null, 0, 0);
            var rack = node(1, 2);
            rack.bays().setItemStackForSlot((short) 0, new ItemStack("Lattice_Item_Cell_4K"), false);
            rack.changed();
            check(port(0, 0).insert(copper.withQuantity(7), false) == 7, "Seed drawer");
            check(port(2, 0).insert(copper.withQuantity(4), false) == 4, "Seed chest");
            check(Cabinet.toggleLock(world, pack(X, Y, Z), null, copper), "Remember copper");
            for (int i : new int[]{6, 12, 18, 23}) node(i, 1).configure(Direction.NORTH, null, 0, 0);
            Device.at(world, X+23, Y+1, Z+1).configure(Direction.NORTH, null, 0, 0);
            node(6, 1).priority(40);
            var extra = node(6, 3);
            extra.bays().setItemStackForSlot((short) 0, new ItemStack("Lattice_Item_Cell_4K"), false);
            extra.changed();
            for (int left=760; left>0; left-=25) {
                int n = Math.min(left, 25);
                check(port(6, 0).insert(copper.withQuantity(n), false) == n, "Load priority drawer");
            }
            check(Cabinet.toggleLock(world, pack(X+6, Y, Z), null, copper), "Reserve priority drawer");
            var bars = new ItemStack("Ingredient_Bar_Copper");
            check(port(12, 0).insert(new ItemStack("Stowage_Copper_Crate"), false) == 1
                && port(12, 0).insert(bars, false) == 1, "Load 82 canonical units");
            var faces = FluidLookup.findAll(world, X+18, Y, Z, Direction.SOUTH);
            check(faces.size()==4, "Four independent reservoirs");
            for (int i=0; i<4; i++) {
                int amount = i == 1 ? 7750 : 8000;
                check(faces.get(i).insert(i==1 ? "Water" : "Lava", amount, false)==amount, "Fill reservoir " + i);
            }
            var tank = FluidLookup.findAll(world, X+23, Y, Z, Direction.SOUTH).getFirst();
            check(tank.capacity()==16000 && tank.insert("Water", 9000, false)==9000, "Fill both cisterns");
        }
        if (step == 63) {
            var rack = node(1, 2);
            var net = rack.network();
            check(net != null && rack.online() && node(0, 1).online() && node(1, 1).online(), "Powered network and buses");
            long displayed = net.stored(copper);
            int preview = net.transfer(rack, ResourceStack.item(copper, 25), false, true);
            log("A01: 7 in drawer + 4 in chest, displayed " + displayed + ", extract preview " + preview);
            check(displayed == 11 && preview == 11, "Count each physical store once");
            check(net.stored(copper) == 11, "Preview changed physical stock");
            priority();
            compact();
            fluids();
            mounted();
            if (resume) { counted(true); verifyAliases(false); consecutive(true); resumeCraft(); }
            else reserveCraft();
        }
        interruptedExport(step);
        if (!resume) {
            outages(step);
            saturation(step);
            configureAliases(step);
        }
        else if (step == 230) verifyCraft();
        knead(step);
        privateStock(step);
        paidLiquid(step);
        suppliedLiquid(step);
        int trial = step - (resume ? 480 : 900);
        if (trial == 0) contention = new StowageContentionTests(world,visitor,this::check,this::log,clock);
        if (trial < 0) return;
        int bridge = trial - 3*(resume ? StowageContentionTests.RELOAD : StowageContentionTests.PERIOD);
        if (bridge >= 0) {
            if (bridge == 0) exchange = new StowageExchangeTests(world,resume,this::check,this::log);
            if (!exchange.tick(bridge)) return;
            check(boundary.done(),"Boundary trial completed");
            log("A07: " + (resume ? "old handle expired, no forced load, 19 units recovered once" : "19 units saved across a chunk seam"));
            finish(true);
        }
        else contention.run(trial,resume);
    }
}
