package com.hytaleinfinite.selftest;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.PortPage;
import com.hytaleinfinite.stowage.ReturnTrip;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.stowage.StorePage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Separate entry point so the same trial can boot without Kinetic, Glyph or Circuitry installed. */
public final class StowageTests extends JavaPlugin {
    private static final long HOME = pack(2058, 202, 2058);
    private static final long DRAWER = offset(HOME, Direction.WEST), CHEST = offset(HOME, Direction.EAST);
    private static final long SAFE = offset(HOME, 0, 0, 3), EMPTY = offset(HOME, -4, 0, 0);
    private static final long FOREIGN = offset(SAFE, Direction.EAST);
    private static final long LEDGER = offset(HOME, 8, 0, 7);
    private static final String ORE = "Ore_Copper", TORCH = "Furniture_Crude_Torch", PICK = "Tool_Pickaxe_Iron";
    private final AtomicReference<World> first = new AtomicReference<>();
    private final UUID actor = new UUID(0, 44);
    private final PretendPlayer a = new PretendPlayer(44), b = new PretendPlayer(45);
    private final SimpleItemContainer foreign = new SimpleItemContainer((short) 1);
    private final Registrations providers = new Registrations();
    private Slot other;
    private ItemContainer player = new SimpleItemContainer((short) 9);
    private Slot tag = new Slot(player, (short) 0), bag = new Slot(player, (short) 1);
    private final boolean family = System.getProperty("infinite.test", "").startsWith("stowageFamily");
    private final boolean resume = System.getProperty("infinite.test", "").endsWith("Resume");
    private World world;
    private int tick, ready, checks, joined;
    private boolean done;
    private StoreTests stores;
    private StowageTravelTests travel;
    private StowageKitTests kits;
    private StowageSettingsTests settings;
    private FinishTests finishes;
    private record Stage(String title, int end, IntConsumer play, Runnable verify) {}
    private final List<Stage> extra = new ArrayList<>();
    private ProcessingTests processing;
    private StowageGlyphTests glyph;
    private TrailTests trail;
    private ServiceTrials trials;
    private FlowTrials flow;
    private StowageInteropTests interop;
    private PearlWorkshop pearls;
    private int roverWait;

    public StowageTests(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        getEntityStoreRegistry().registerSystem(new ColumnTests.Veto());
        getEntityStoreRegistry().registerSystem(new TrailGear.Veto());
        getEntityStoreRegistry().registerSystem(new TrailJourney.Interrupt());
        getEntityStoreRegistry().registerSystem(new ProcessingTests.Veto());
        getEntityStoreRegistry().registerSystem(new ProcessingTests.Rewards());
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
                    log(resume ? "Reopening the workshop" : "Building the Stowage workshop");
                    if (!resume) BlockCatalogue.verify(false, this::check, this::log);
                    w.getChunkStore().getChunkSectionReferenceAtBlockAsync(x(HOME), y(HOME), z(HOME));
                }
                if (tick > 1800 && tick > 1800 + extra.stream().mapToInt(s -> s.end + 12).sum())
                    throw new AssertionError("Workshop timed out, joined at " + joined);
                var ref = Blocks.sectionRef(w, x(HOME), y(HOME), z(HOME));
                if (ref == null) return;
                // There is no player nearby to wake the workshop on this headless server.
                var section = ref.getStore().getComponent(ref, ChunkSection.getComponentType());
                section.resetActiveTimer();
                var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
                if (ref.getStore().getComponent(ref, sleeping) != null) ref.getStore().tryRemoveComponent(ref, sleeping);
                if (ready == 0) {
                    schedule();
                    ready = tick + 6;
                    w.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x(HOME), z(HOME)),
                        WorldChunk.getComponentType()).addKeepLoaded();
                    section.addKeepLoaded();
                }
                if (tick == ready && !resume) build();
                if (tick == ready + 4) {
                    if (resume) reopen();
                    else run();
                }
                if (resume && tick >= ready + 6 && tick < ready + 264) trials.resume(tick - ready - 6);
                if (resume && tick == ready + 264) {
                    trail.verify();
                    if (flow!=null) flow.resumed();
                    processing.resumed();
                    if (glyph!=null) glyph.resumed();
                    if (interop!=null) interop.resumed();
                    if (pearls!=null) pearls.resumed();
                    finish(true);
                }
                if (!resume && tick > ready + 4) {
                    if (joined == 0 && (a.hasJoined() & b.hasJoined())) joined = tick + 16;
                    if (joined != 0 && tick >= joined) play(tick - joined);
                }
            } catch (Throwable failure) {
                getLogger().atSevere().withCause(failure).log("[SelfTest] Stowage trial failed");
                finish(false);
            }
        });
    }

    private void log(String message) { getLogger().atInfo().log("[SelfTest] %s", message); }

    private boolean partner(String name) {
        return family || System.getProperty("infinite.test","").startsWith("stowage" + name);
    }

    private void schedule() {
        // Trials run in registration order with an interval for both clients to dismiss their pages.
        var pumps = new StowagePumpTests(world, a, this::check);
        extra.add(new Stage("Carried buckets and protected source blocks", 219, pumps::play, pumps::verify));
        var potions=new StowagePotionTests(world,this::check);
        extra.add(new Stage("Personal potion conditions",529,potions::play,() -> {}));
        var inventory = new StowageBrowseTests(world, a, this::check);
        extra.add(new Stage("Carried pack inventory and quick stashing", 73, inventory::play, () -> {}));
        var nativePair = new StowageRecipeChainTests(world, a, this::check);
        extra.add(new Stage("Reciprocal Farmingbench prices", 28, nativePair::play, nativePair::verify));
        var tanks = new StowageTankTests(world, a, this::check);
        extra.add(new Stage("Paid tank tiers, shared fittings and overflow", 216, tanks::play, tanks::verify));
        var templates = new StowageSettingsTests(world, a, b, this::check);
        extra.add(new Stage("Store Card slot templates", 109, templates::template, () -> templates.verifyTemplate(10)));
        var range = new NetworkRangeTests(world,a,b,this::check);
        extra.add(new Stage("Maximum drawer radius and link limits", 285, range::play, range::verify));
        var bench = new StowageWorkbenchTests(world,a,this::check);
        extra.add(new Stage(bench.title(),bench.end(),bench::play,() -> {}));
        if (partner("Kinetic")) {
            var recipes = new StowageRecipeTests(world, a, b, this::check, this::log);
            extra.add(new Stage("Kinetic Workbench, guide and competing orders", recipes.end(), recipes::play, recipes::verify));
        }
        if (System.getProperty("infinite.test","").startsWith("stowageInterop")) {
            var media = new ReelPartnerTests(world,a,b,this::check);
            extra.add(new Stage("Add-on reel and provider withdrawal", 125, media::play, media::verify));
            interop = new StowageInteropTests(world,a,this::check);
            extra.add(new Stage("Independent item, fluid and energy provider", 479, interop::play, interop::verify));
            var charging = new PartnerChargeTests(world,a,this::check);
            extra.add(new Stage("Metered partner equipment and competing inputs", 1245, charging::play, charging::verify));
            pearls = new PearlWorkshop(world,a,this::check);
            extra.add(new Stage("Partner press and counted hopper", 615, pearls::play, pearls::verify));
        }
        if (partner("Glyph")) {
            glyph = new StowageGlyphTests(world, this::check);
            extra.add(new Stage("Glyph catalogue and stock alarm", 359, glyph::play, () -> {}));
        }
        var bulk = new BulkTests(world, a, b, family, this::check);
        extra.add(new Stage("Bulk workshop", 488, bulk::play, bulk::verify));
        var gear = new GearTests(world, a, this::check);
        extra.add(new Stage("Portable and store fittings", 253, gear::play, gear::verify));
        var appearance = new AppearanceTests(world, this::check);
        extra.add(new Stage("Pack trim and timber regions", 259, appearance::play, appearance::verify));
        var portable = new PortableStoreTests(world, this::check);
        extra.add(new Stage("Portable kit and Travel Trunk transfers", 419, portable::play, portable::verify));
        trail = new TrailTests(world, a, partner("Circuitry"), this::check);
        extra.add(new Stage("Trail gear and fresh worlds", 1065, trail::play, () -> {}));
        trials = new ServiceTrials(world, partner("Rootstock"), this::check);
        extra.add(new Stage("Service permissions, tanks and third-party recipes", 955, trials::play, trials::verify));
        var fronts = new FrontTests(world, a, b, this::check);
        extra.add(new Stage("Physical drawer faces", 589, fronts::play, fronts::verify));
        if (family) {
            flow = new FlowTrials(world, a, b, this::check);
            extra.add(new Stage("Live liquid banks, signals and shared harvests", 799, flow::play, flow::verify));
        }
        var units = new PackUnitTests(world, a, partner("Circuitry"), this::check);
        extra.add(new Stage("Pack utilities", 78, units::play, units::verify));
        var feed = new MachineFeedTests(world, a, this::check);
        extra.add(new Stage("Gravity feed and pumps", 224, feed::play, feed::verify));
        var intake = new StowageIntakeTests(world, a, this::check);
        extra.add(new Stage("Reviewed intake and compaction", 180, intake::play, intake::verify));
        var refill = new StowageRefillTests(world, a, this::check);
        extra.add(new Stage("Automatic Refill and hotbar destinations", 127, refill::play, () -> {}));
        var layout = new StowageLayoutTests(world, a, this::check);
        extra.add(new Stage("Search, sort and restore a pack", 132, layout::play, layout::verify));
        var network = new NetworkTests(world, a, b, family, this::check);
        extra.add(new Stage("Controller networks", 799, network::play, network::verify));
        var scales = new StowageScaleTests(world, a, this::check);
        extra.add(new Stage("Stack fittings and counted stock", 86, scales::play, scales::verify));
        var linked = new StowageCompressionTests(world, a, this::check);
        extra.add(new Stage("Consecutive compression slots and fronts", 114, linked::play, linked::verify));
        var wilds = new WildsTests(world, a, b, family, this::check);
        extra.add(new Stage("Bedroll and creature carrier", 799, wilds::play, wilds::verify));
        var reels = new StowageReelTests(world, a, b, this::check);
        extra.add(new Stage("Field reel playback", 220, reels::play, reels::verify));
        var supply = new StowageSupplyTests(world, a, b, this::check);
        extra.add(new Stage("Authorised supply", 180, supply::play, supply::verify));
        if (family) {
            var partners = new PartnerTests(world, a, this::check);
            extra.add(new Stage("Partner machines, crops and cases", 799, partners::play, partners::verify));
        }
        var columns = new ColumnTests(world, a, b, family, this::check);
        extra.add(new Stage("Column Cases and surfaces", 699, columns::play, columns::verify));
        processing = new ProcessingTests(world, a, b, this::check);
        extra.add(new Stage("Retained grids and processing", 799, processing::play, processing::verify));
        var services = new ServiceTests(world, a, b, partner("Rootstock"), this::check);
        extra.add(new Stage("Consumables, portable trades and experience", 799, services::play, services::verify));
        extra.add(new Stage("In-flight furnace", 159, processing::freeze, () -> {}));
    }

    private void playExtra(int step) {
        for (var stage : extra) {
            if (step == 0) log(stage.title);
            if (step <= stage.end) { stage.play.accept(step); return; }
            step -= stage.end + 12;
            if (step < 0) return;
        }
        if (glyph!=null) glyph.beforeShutdown();
        if (flow!=null) flow.beforeShutdown();
        finish(true);
    }

    private void finish(boolean success) {
        done = true;
        providers.close();
        log(success ? "DONE: all " + checks + " checks passed" : "DONE: checks failed after " + checks);
        HytaleServer.get().shutdownServer();
    }

    private void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        checks++;
    }

    private void put(long pos, String id) {
        check(Blocks.place(world, x(pos), y(pos), z(pos), id, Direction.UP), "Place " + id);
    }

    private ItemPort port(long pos) {
        var port = ItemLookup.find(world, x(pos), y(pos), z(pos), Direction.SOUTH);
        check(port != null, "Missing port " + pos);
        return port;
    }

    private void build() {
        check(Containers.holdsItems(new ItemStack(Pack.FIELD)) && Containers.holdsItems(new ItemStack(Pack.IRON))
            && !Containers.holdsItems(new ItemStack(ORE)), "Both empty packs advertise portable storage");
        var recipes = MachineRecipes.automatic(BenchType.Crafting).stream().filter(r -> r.getPrimaryOutput() != null)
            .map(r -> r.getPrimaryOutput().getItemId()).filter(id -> id != null && id.startsWith("Stowage_")).collect(Collectors.toSet());
        var expected = new java.util.HashSet<>(StoreKind.blocks());
        for (var tier : StoreKind.TIERS) expected.add(StoreKind.kit(tier));
        expected.addAll(Set.of("Stowage_Finishing_Bench", "Stowage_Finishing_Brush", "Stowage_Store_Card"));
        expected.addAll(Set.of(Pack.FIELD, Pack.TAG, Pack.DEPOSIT, Pack.RESTOCK, Pack.PICKUP, Pack.REFILL, Packed.TAPE, Packed.STRONG));
        for (var tier : StoreKind.TIERS) expected.add("Stowage_" + tier + "_Cistern");
        expected.addAll(List.of("Stowage_Fluid_Drawer", "Stowage_Fluid_Drawer_2", "Stowage_Fluid_Drawer_4"));
        try (var index = StowageTests.class.getResourceAsStream("/stowage-workbench.txt")) {
            if (index == null) throw new AssertionError("Missing recipe index in the self-test jar");
            var entries = new String(index.readAllBytes(), StandardCharsets.UTF_8).lines().collect(Collectors.toSet());
            check(entries.containsAll(expected), "An original Workbench recipe disappeared from the build");
            expected.addAll(entries);
            log("Checking " + entries.size() + " Workbench recipe outputs");
        } catch (IOException e) {
            throw new AssertionError("Cannot read Workbench test index", e);
        }
        expected.removeAll(recipes);
        check(expected.isEmpty(), "Missing workbench recipes " + expected);
        for (long pos : List.of(HOME, DRAWER, CHEST, EMPTY, SAFE)) put(offset(pos, Direction.DOWN), "Rock_Stone");
        put(HOME, Cabinet.CONTROLLER);
        put(DRAWER, Cabinet.DRAWER);
        put(EMPTY, Cabinet.DRAWER);
        put(SAFE, "Furniture_Crude_Chest_Small");
        if (family) {
            put(LEDGER, Cabinet.CONTROLLER);
            put(offset(LEDGER, Direction.WEST), Cabinet.DRAWER);
            put(offset(LEDGER, Direction.EAST), Cabinet.CHEST);
            for (long store : List.of(LEDGER, offset(LEDGER, Direction.WEST))) {
                long press = offset(store, Direction.NORTH);
                put(press, "Kinetic_Packager");
                put(offset(press, Direction.UP), "Kinetic_Stock_Link");
            }
        }
    }

    private static int count(List<ItemStack> items, String id) {
        return items.stream().filter(item -> item.getItemId().equals(id)).mapToInt(ItemStack::getQuantity).sum();
    }

    private static int copperLimit() { return new ItemStack(ORE).getItem().getMaxStack(); }
    private static int suppliesSlot() { return Math.ceilDiv(48, copperLimit()); }

    private void run() {
        var ore = new ItemStack(ORE, 20);
        var torches = new ItemStack(TORCH, 16);
        int max = ore.getItem().getMaxStack();
        log("Copper stack " + max + ", torch stack " + torches.getItem().getMaxStack());
        var drawer = port(DRAWER);
        check(Cabinet.toggleLock(world, DRAWER, actor, ore), "Set copper lock");
        check(Cabinet.toggleLock(world, EMPTY, actor, torches), "Remember torches at zero");
        var direct = port(HOME);
        check(direct.storageKey(HOME).equals(drawer.storageKey(DRAWER))
            && ParcelHandlers.identity(world, HOME) == ParcelHandlers.identity(world, DRAWER), "Two paths, one identity");
        check(direct.insert(torches, true) == 0 && direct.insert(ore, true) == 20, "Type lock and dry run");
        check(Cabinet.at(world, DRAWER).contents().isEmpty(), "Simulation left stock unchanged");
        var hopper = new SimpleItemContainer((short) 2);
        hopper.setItemStackForSlot((short) 0, ore);
        check(Containers.move(hopper, (short) 0, drawer, 20) == 20, "Independent caller deposits 20");
        var sample = direct.outputsOnly().extract(20, s -> true, true);
        check(sample != null && drawer.previewInsertFrom(direct, sample) == 0, "Refuse overlapping transfer");
        var extracted = direct.extract(20, s -> true, false);
        check(ore.equals(extracted) && ContainerPort.of(hopper).insert(extracted, false) == 20, "Independent caller retrieves 20");
        for (int left = 32 * max - 40; left > 0; left -= max) {
            int n = Math.min(max, left);
            check(drawer.insert(ore.withQuantity(n), false) == n, "Seed drawer " + left);
        }
        check(!drawer.canInsertAll(List.of(ore, ore, ore)), "No double quote");
        put(CHEST, Cabinet.CHEST);
        check(port(CHEST).insert(torches, false) == 16, "Seed workshop chest");
        stock(max * 32 - 40);
        a.join();
        b.join();
    }

    private ItemContainer equip(PretendPlayer visitor, int lane) {
        visitor.keepUp(true);
        visitor.stand(x(HOME) + lane + .5, y(HOME), z(HOME) + 2.5);
        var entity = visitor.ref().getReference();
        var bar = entity.getStore().getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        bar.setActiveSlot((byte) 0, entity, entity.getStore());
        var items = bar.getInventory();
        items.setItemStackForSlot((short) 0, new ItemStack(Pack.FIELD), false);
        items.setItemStackForSlot((short) 1, new ItemStack(Pack.TAG), false);
        items.setItemStackForSlot((short) 2, new ItemStack(ORE, Math.min(25, copperLimit())), false);
        items.setItemStackForSlot((short) 3, new ItemStack(Pack.PICKUP), false);
        items.setItemStackForSlot((short) 4, new ItemStack(Pack.KIT), false);
        items.setItemStackForSlot((short) 5, new ItemStack(Pack.DEPOSIT), false);
        items.setItemStackForSlot((short) 6, new ItemStack(Pack.RESTOCK), false);
        items.setItemStackForSlot((short) 7, new ItemStack(TORCH, 3), false);
        items.setItemStackForSlot((short) 8, new ItemStack(PICK), false);
        return items;
    }

    private void controller(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 1, ref, ref.getStore());
        var page = StorePage.open(visitor.ref(), BlockModule.getBlockEntity(world, x(HOME), y(HOME), z(HOME)));
        check(page != null, "Open controller in reach");
        visitor.open(page);
    }

    private void play(int step) {
        if (step >= 1230) { playExtra(step - 1230); return; }
        switch (step) {
            case 0 -> {
                player = equip(a, 0);
                bag = new Slot(player, (short) 0);
                tag = new Slot(player, (short) 1);
                var second = equip(b, 1);
                other = new Slot(second, (short) 0);
                var rival = Pack.read(second.getItemStack((short) 0));
                rival.upgrade();
                rival.fit(new ItemStack(Pack.DEPOSIT));
                rival.items().setItemStackForSlot((short) 0, new ItemStack(ORE, 8), false);
                rival.fit(new ItemStack(Pack.RESTOCK));
                rival.target(new ItemStack(TORCH), 16);
                second.setItemStackForSlot((short) 0, rival.write(second.getItemStack((short) 0)), false);
                a.open(StorePage.carried(world, a.ref()));
                controller(b);
            }
            case 5 -> {
                check(a.hasPage() && b.hasPage(), "Both players have a page");
                a.click("Belt", 2, false);
                b.click("Bind");
            }
            case 10 -> a.click("Belt", 3, false);
            case 15 -> {
                check(Pack.read(bag.get()).fitted(Pack.PICKUP), "Install Pickup / " + a.text("Notice"));
                a.dismiss();
            }
            case 20 -> {
                var entity = a.ref().getReference();
                var pockets = entity.getStore().getComponent(entity, InventoryComponent.Storage.getComponentType()).getInventory();
                check(pockets.addItemStack(new ItemStack(ORE, 48 - Math.min(25, copperLimit()))).succeeded(),
                    "Collect the remaining copper");
            }
            case 27 -> {
                check(count(Containers.stacks(Pack.read(bag.get()).items()), ORE) == 48, "Pickup collects the new matching stack");
                a.open(StorePage.carried(world, a.ref()));
            }
            case 32 -> a.click("Sockets", 0, false);
            case 37 -> a.click("Belt", 4, false);
            case 42 -> a.click("Belt", 5, false);
            case 47 -> a.click("Belt", 6, false);
            case 52 -> a.click("Belt", 7, false);
            case 57 -> a.click("Belt", 8, false);
            case 62 -> a.click("ListMode");
            case 67 -> a.click("Cargo", suppliesSlot(), false);
            case 72 -> a.click("Sixteen");
            case 77 -> a.click("Guard");
            case 82 -> a.click("Cargo", suppliesSlot() + 1, false);
            case 87 -> {
                var loaded = Pack.read(bag.get());
                check(loaded.iron() && loaded.fitted(Pack.DEPOSIT) && loaded.fitted(Pack.RESTOCK)
                    && loaded.protectedSlot(suppliesSlot() + 1), "Loaded upgrade and fitting swap / " + a.text("Notice"));
                a.dismiss();
            }
            case 92 -> controller(a);
            case 97 -> a.click("Bind");
            case 102 -> {
                quotes();
                a.click("Both");
                b.click("Restock");
            }
            case 108 -> {
                check(a.text("Preview").contains("40 in") && a.text("Preview").contains("13 out")
                    && b.text("Preview").contains("16 out"), "Independent previews / " + a.text("Preview") + " / " + b.text("Preview"));
                a.click("Confirm");
                a.click("Confirm");
            }
            case 114 -> {
                balances();
                b.click("Confirm");
            }
            case 120 -> {
                check(b.text("Notice").contains("Things changed"), "Reject a competing confirmation / " + b.text("Notice"));
                a.dismiss();
                b.dismiss();
            }
            case 126 -> {
                balances();
                if (family) startRover();
                external();
            }
            case 132 -> b.click("Cargo", 0, false);
            case 138 -> {
                check(b.text("Offer").contains("Stow 8") && count(Containers.stacks(foreign), ORE) == 1,
                    "Only preview the provider / " + b.text("Offer"));
                b.click("Send");
            }
            case 144 -> {
                check(count(Containers.stacks(foreign), ORE) == 4
                    && count(Containers.stacks(Pack.read(other.get()).items()), ORE) == 5,
                    "Return short insert to exact pack / " + b.text("Notice"));
                b.dismiss();
            }
            case 148 -> {
                if (family) {
                    // Lua runs on its own thread. Wait for the observed pull before connecting the pipe.
                    var rover = GlyphNode.at(world, x(ROVER), y(ROVER), z(ROVER));
                    if (!rover.screen().contains("collected copper") && roverWait++ < 120) {
                        joined++;
                        return;
                    }
                    pullRover();
                }
            }
            case 150 -> {
                check(port(SAFE).insert(new ItemStack(TORCH, 17), false) == 17, "Seed native supply");
                b.open(PortPage.open(world, b.ref(), block(SAFE), Direction.NORTH));
            }
            case 156 -> b.click("List", 0, false);
            case 162 -> b.click("Send");
            case 168 -> {
                check(count(Containers.stacks(Pack.read(other.get()).items()), TORCH) == 16
                    && new ItemStack(TORCH).equals(port(SAFE).extract(20, s -> true, false)),
                    "Restock once from native port / " + b.text("Notice"));
                b.dismiss();
            }
            case 193 -> {
                if (family) {
                    check(port(ROVER).extract(1, s -> true, true) == null, "Pipe emptied Rover");
                    // The reload checks measure saved stock. A second startup.lua pull would race that reading.
                    GlyphNode.at(world, x(ROVER), y(ROVER), z(ROVER)).powerOff(world);
                    freight();
                }
                balances();
                checkFamilyItems();
                check(Containers.move(player, bag.index(), port(SAFE), 1) == 1
                    && Containers.move(player, tag.index(), port(SAFE), 1) == 1, "Save pack and tag in native chest");
                log("First trip complete. Testing the larger stores.");
                stores = new StoreTests(world, a, b, partner("Circuitry"), this::check);
            }
            case 407 -> travel = new StowageTravelTests(world, a, this::check);
            case 561 -> kits = new StowageKitTests(world, a, this::check);
            case 751 -> settings = new StowageSettingsTests(world, a, b, this::check);
            case 980 -> finishes = new FinishTests(world, a, b, family, this::check);
            default -> {
                if (step >= 204 && step <= 399) stores.play(step - 204);
                if (step >= 413 && step <= 557) travel.play(step - 413);
                if (step >= 565 && step <= 744) kits.play(step - 565);
                if (step >= 757 && step <= 967) settings.play(step - 757);
                int finishStep = step - 986;
                if (finishStep >= 0 && finishStep <= 240) finishes.play(finishStep);
            }
        }
    }

    private static final long ROVER = offset(DRAWER, Direction.UP), PIPE = offset(ROVER, Direction.NORTH);

    private static Vector3i block(long pos) { return new Vector3i(x(pos), y(pos), z(pos)); }

    /** An independent provider on a single face. Its real receiver stops earlier than its quote. */
    private void external() {
        put(FOREIGN, "Rock_Stone");
        foreign.setItemStackForSlot((short) 0, new ItemStack(ORE));
        var port = new ItemPort() {
            @Override public Object storageKey(long base) { return foreign; }
            @Override public int insert(ItemStack stack, boolean simulate) {
                return ContainerPort.of(foreign).insert(simulate ? stack : stack.withQuantity(Math.min(3, stack.getQuantity())), simulate);
            }
            @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
                return ContainerPort.of(foreign).extract(max, filter, simulate);
            }
        };
        providers.record(() -> ItemLookup.registerProvider((w, x, y, z, side) ->
            world == w && pack(x, y, z) == FOREIGN && side == Direction.NORTH ? port : null));
        check(PortPage.open(world, b.ref(), block(FOREIGN), Direction.SOUTH) == null, "Respect closed port face");
        var page = PortPage.open(world, b.ref(), block(FOREIGN), Direction.NORTH);
        check(page != null, "Access independent provider");
        b.open(page);
    }

    /** Two stock links can see the same drawer. Only one of them sees the neighbouring chest. */
    private void freight() {
        var ore = new ItemStack(ORE, 7);
        var drawer = port(offset(LEDGER, Direction.WEST));
        var chest = port(offset(LEDGER, Direction.EAST));
        check(drawer.insert(ore, false) == 7 && chest.insert(ore.withQuantity(4), false) == 4, "Seed stock links");
        int x = x(LEDGER), y = y(LEDGER) + 1, z = z(LEDGER) - 1;
        var link = Freight.at(world, x, y, z);
        var direct = Freight.at(world, x - 1, y, z);
        check(link.pair(actor) && direct.pair(actor), "Join both links to the public network");
        int offered = link.offers(world, x, y, z, actor).stream().filter(row -> row.sample().getItemId().equals(ORE))
            .mapToInt(Freight.Offer::count).sum();
        check(offered == 11, "Kinetic ledger expected 7 + 4 copper exactly once, saw " + offered);
        var shortage = link.dispatch(world, x, y, z, actor, "Workshop", List.of(ore.withQuantity(12)), false);
        check(shortage.count() == 0 && drawer.extract(20, s -> true, true).getQuantity() == 7
            && chest.extract(20, s -> true, true).getQuantity() == 4, "Reject oversized order before withdrawal");
        var shipment = link.dispatch(world, x, y, z, actor, "Workshop", List.of(ore.withQuantity(11)), false);
        check(shipment.count() == 11 && drawer.extract(1, s -> true, true) == null
            && chest.extract(1, s -> true, true) == null, "Ship both physical stores once / " + shipment);
    }

    private void startRover() {
        put(ROVER, "Glyph_Rover");
        put(PIPE, "Circuitry_Item_Pipe");
        put(offset(PIPE, Direction.DOWN), "Circuitry_Item_Pipe");
        var rover = GlyphNode.at(world, x(ROVER), y(ROVER), z(ROVER));
        rover.save(world, "startup.lua", "assert(turtle.suckDown(1)) print('collected copper')");
        rover.boot(world, actor);
    }

    private void pullRover() {
        var rover = GlyphNode.at(world, x(ROVER), y(ROVER), z(ROVER));
        check(rover.screen().contains("collected copper") && count(Containers.stacks(rover.inventory()), ORE) == 1,
            "Glyph Rover pulls a copper / " + rover.screen() + " / " + rover.status());
        stock(32 * copperLimit() - 1);
        var result = PipeInteraction.adjust(world, x(PIPE), y(PIPE), z(PIPE), new BlockHit(Direction.SOUTH, 0, 0, .45));
        check("circuitry.routing.pull".equals(result), "Configure pipe to return copper / " + result);
    }

    private void quotes() {
        var drawer = port(DRAWER);
        var byController = port(HOME).stockSources().stream()
            .filter(part -> part.storageBase(HOME) == DRAWER).findFirst().orElseThrow();
        check(!byController.canInsert() && byController.canExtract(), "Stock source is withdrawal only");
        var stale = preview();
        var taken = drawer.extract(1, s -> true, false);
        check(taken != null && !stale.confirm() && drawer.insert(taken, false) == 1, "Intervening pull cancels preview");
        stale = preview();
        var claim = MachinePermissions.register(c -> c.x() == x(DRAWER) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try {
            check(!stale.confirm() && drawer.extract(1, s -> true, false) == null, "Deny old handles on claim change");
            check(!byController.canExtract() && byController.extract(1, s -> true, false) == null,
                "Revoked member cannot be withdrawn through an old stock view");
            check(StockView.read(world, HOME, null, actor).members().size() == 1, "Hide denied contents");
        } finally { claim.close(); }
        var quote = preview();
        check(quote.stowed() == 40 && quote.supplied() == 13 && quote.current(), "Actual preview " + quote.lines() + " / " + quote.problem());
        check(quote.lines().stream().anyMatch(line -> line.sample().getItemId().equals(ORE)
            && line.stowed() == 40 && line.left() == 8 && line.reason().equals("Store full")), "Explain the eight left behind");
        check(!previewForTag(new ItemStack(Pack.TAG)).problem().isEmpty(), "No controller access with an unbound tag");
        var equipment = Pack.read(bag.get()).items().getItemStack((short) (suppliesSlot() + 1));
        check(new ItemStack(PICK).equals(equipment), "Verify the equipped tool before transfer");
        check(count(Cabinet.at(world, CHEST).contents(), TORCH) == 16, "Preview did not consume torches");
    }

    private ReturnTrip previewForTag(ItemStack held) {
        var otherTag = new SimpleItemContainer((short) 1);
        otherTag.setItemStackForSlot((short) 0, held);
        return ReturnTrip.preview(world, HOME, actor, bag, new Slot(otherTag, (short) 0), ReturnTrip.Mode.BOTH);
    }

    private ReturnTrip preview() {
        return ReturnTrip.preview(world, HOME, actor, bag, tag, ReturnTrip.Mode.BOTH);
    }

    /** A simulated storage bus merges overlapping views by member ID, never by item ID. */
    private void stock(int expected) {
        var members = new HashMap<UUID, StockView.Member>();
        for (long pos : List.of(HOME, DRAWER, CHEST)) {
            for (var m : StockView.read(world, pos, Direction.UP, actor).members()) members.putIfAbsent(m.id(), m);
        }
        long copper = members.values().stream().flatMap(m -> m.stock().stream())
            .filter(b -> b.example().getItemId().equals(ORE)).mapToLong(StockView.Balance::quantity).sum();
        check(members.size() == 2 && copper == expected,
            "Expected two stores with " + expected + " copper. Found " + members.size() + " stores with " + copper);
        check(port(HOME).previewInsertFrom(port(DRAWER), new ItemStack(ORE)) == 0, "Reject self-routing through controller");
    }

    private void balances() {
        var loaded = Pack.read(bag.get());
        var stacks = Containers.stacks(loaded.items());
        check(count(stacks, ORE) == 8 && count(stacks, TORCH) == 16 && count(stacks, PICK) == 1
            && loaded.protectedSlot(suppliesSlot() + 1)
            && new ItemStack(PICK).equals(loaded.items().getItemStack((short) (suppliesSlot() + 1))),
            "Pack must hold eight copper, sixteen torches and protected pick");
        check(count(Cabinet.at(world, CHEST).contents(), TORCH) == 3, "Chest must retain three torches");
        stock(32 * copperLimit());
        var empty = Cabinet.at(world, EMPTY);
        check(empty.locked() && empty.contents().isEmpty() && empty.sample().getItemId().equals(TORCH), "Locked empty sample");
        check(SignalReadings.read(world, x(DRAWER), y(DRAWER), z(DRAWER), SignalReadings.Kind.ITEMS).percent() == 100,
            "Full signal");
        check(!Inspector.inspect(world, x(DRAWER), y(DRAWER), z(DRAWER)).isEmpty(), "Probe sees drawer");
        var repeat = preview();
        check(repeat.problem().isEmpty() && repeat.stowed() == 0 && repeat.supplied() == 0 && !repeat.confirm(),
            "Retry after first trip moves nothing");
    }

    /** Exercise actual partner items through public ports without adding plugin dependencies. */
    private void checkFamilyItems() {
        if (partner("Circuitry")) {
            var portable = new CarryCase();
            check(!portable.takes(bag.get()), "Carry Case refuses a loaded pack");
            var shades = List.of("", "Red", "Yellow", "Blue", "Orange", "Green", "Violet");
            for (var metal : List.of("Field","Copper","Iron","Gold","Cobalt","Adamantite")) {
                for (var cloth : shades) for (var trim : shades) {
                    var base = "Stowage_"+metal+(cloth.isEmpty() ? "" : "_"+cloth)+"_Pack";
                    var raw = new ItemStack(trim.isEmpty() ? base : "*"+base+"_State_Trim"+trim);
                    check(raw.isValid() && Containers.holdsItems(raw) && !portable.takes(raw),
                        "Unfilled pack stays outside a Carry Case / "+raw.getItemId());
                }
            }
        }
        var controller = port(HOME);
        var chest = port(CHEST);
        for (var id : List.of("Kinetic_Cogwheel", "Circuitry_Core_Silicon", "Signals_Lever",
                "Rootstock_Imperium_Ingot", "Glyph_Paper")) {
            if (!partner(id.substring(0,id.indexOf('_')))) continue;
            var item = new ItemStack(id);
            check(item.isValid(), "Family item is registered: " + id);
            if (!resume) {
                check(controller.insert(item, true) == 1 && controller.insert(item, false) == 1,
                    "Route through controller: " + id);
            }
            check(count(Cabinet.at(world, CHEST).contents(), id) == 1, "One stored item: " + id);
            check(item.equals(chest.extract(1, item::equals, !resume)), "Read through chest: " + id);
            if (resume) check(controller.extract(1, item::equals, true) == null, "Consumed exactly once: " + id);
        }
        for (var id : List.of("Glyph_Field_Case", "Circuitry_Carry_Case", "Kinetic_Toolbox_Brown")) {
            if (!partner(id.substring(0,id.indexOf('_')))) continue;
            var portable = new ItemStack(id);
            check(portable.isValid() && controller.insert(portable, true) == 0, "Refuse nested storage: " + id);
        }
    }

    private void reopen() {
        new StoreTests(world, a, b, partner("Circuitry"), this::check).verify();
        new StowageTravelTests(world, a, this::check).verify();
        new StowageKitTests(world, a, this::check).verify();
        new StowageSettingsTests(world, a, b, this::check).verify();
        new FinishTests(world, a, b, family, this::check).verify();
        for (var stage : extra) stage.verify.run();
        var safe = port(SAFE);
        player.setItemStackForSlot(tag.index(), safe.extract(1, item -> Pack.TAG.equals(item.getItemId()), false));
        player.setItemStackForSlot(bag.index(), safe.extract(1, item -> Pack.IRON.equals(item.getItemId()), false));
        balances();
        checkFamilyItems();
        var stale = port(CHEST);
        put(CHEST, "air");
        put(CHEST, Cabinet.CHEST);
        check(!stale.canInsert() && stale.extract(1, s -> true, false) == null, "Expired port after replacement");
        var old = port(HOME);
        var source = old.stockSources().stream().filter(part -> part.storageBase(HOME) == DRAWER).findFirst().orElseThrow();
        put(HOME, "air");
        put(HOME, Cabinet.CONTROLLER);
        check(!old.canExtract() && !preview().problem().isEmpty(), "Replacing a controller invalidates its binding");
        check(!source.canExtract() && source.extract(1, s -> true, false) == null,
            "An old stock view expires with the controller even when the drawer remains");
        check(ReturnTrip.bind(world, HOME, actor, tag) && preview().problem().isEmpty(), "Explicit rebind at the new controller");
    }
}
