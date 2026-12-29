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

    private void run(int step) {
        if (step == 0 && !resume) {
            put(0, 0, "Stowage_Drawer");
            put(1, 0, "Stowage_Store_Controller");
            put(2, 0, "Stowage_Field_Chest");
            put(0, 1, "Lattice_Storage_Bus");
            put(1, 1, "Lattice_Storage_Bus");
            put(0, 2, "Lattice_Creative_Energy_Cell");
            put(1, 2, "Lattice_Drive");
        }
        if (step == 14 && !resume) {
            for (int i = 0; i < 2; i++) node(i, 1).configure(Direction.NORTH, null, 0, 0);
            var rack = node(1, 2);
            rack.bays().setItemStackForSlot((short) 0, new ItemStack("Lattice_Item_Cell_4K"), false);
            rack.changed();
            check(port(0, 0).insert(copper.withQuantity(7), false) == 7, "Seed drawer");
            check(port(2, 0).insert(copper.withQuantity(4), false) == 4, "Seed chest");
            check(Cabinet.toggleLock(world, pack(X, Y, Z), null, copper), "Remember copper");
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
            finish(true);
        }
    }
}
