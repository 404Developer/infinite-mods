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
            check(net.transfer(bus, water, true, false) == 250, "Only debit accepted water");
        }
        check(net.volume("Water") == 8000, "Filled second reservoir");
        var bottom = node(23, 1);
        var column = bottom.network();
        check(column.volume("Water") == 9000, "Both views count the column once");
        check(column.transfer(bottom, ResourceStack.fluid("Water", 20000), false, true)==9000, "No double extraction");
        check(column.transfer(bottom, ResourceStack.fluid("Water", 20000), true, true)==7000, "No duplicate free space");
    }

    private void run(int step) {
        if (step == 0 && !resume) {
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
            finish(true);
        }
    }
}
