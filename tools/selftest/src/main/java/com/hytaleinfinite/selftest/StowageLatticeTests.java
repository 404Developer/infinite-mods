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
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.stowage.Cabinet;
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
                    w.getChunkStore().getChunkSectionReferenceAtBlockAsync(X, Y, Z);
                    copper = new ItemStack("Ore_Copper");
                    iron = new ItemStack("Ingredient_Bar_Iron");
                    pick = new ItemStack("Tool_Pickaxe_Iron").withDurability(23);
                }
                if (tick > 2000) throw new AssertionError("Network fixture timed out");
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
            finish(true);
        }
    }

    private void buildCraft() {
        String[] line = {"Creative_Energy_Cell", "Drive", "Interface", "Pattern_Terminal", "Pattern_Provider", "Assembler",
            "Crafting_Storage_1K", "Crafting_Terminal", "Storage_Bus"};
        for (int i = 0; i < line.length; i++) put(i,14,"Lattice_" + line[i]);
        put(8,13,"Stowage_Drawer");
        check(Blocks.place(world,X+4,Y+1,Z+14,"Lattice_Controller",Direction.UP), "Power the pattern network");
    }

    private void prepareCraft() {
        var drive = node(1,14);
        drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        drive.changed();
        node(8,14).configure(Direction.NORTH,null,0,0);
        node(8,14).priority(60);
        var bar = new ItemStack("Ingredient_Bar_Copper");
        check(port(8,13).insert(bar,false)==1 && Cabinet.toggleLock(world,pack(X+8,Y,Z+13),null,bar),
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

    private void run(int step) {
        if (step == 0 && !resume) {
            buildBuses();
            buildCraft();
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
            if (resume) { delivery(); resumeCraft(); }
            else reserveCraft();
        }
        if (!resume) outages(step);
        else if (step == 230) { verifyCraft(); finish(true); }
    }
}
