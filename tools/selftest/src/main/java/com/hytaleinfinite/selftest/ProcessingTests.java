package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import java.util.concurrent.CompletableFuture;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.event.events.ecs.CraftRecipeEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Processing;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.BlockPos.pack;

/** Native 0.8.3 recipes and fuel through real page events, with a cold restart mid-batch. */
final class ProcessingTests {
    private static final int X = 2054, Y = 244, Z = 2054, CUT = X + 2, SMOKE = X + 4, COLD = X + 6;
    private static final String WOOD = "Wood_Oak_Trunk", STONE = "Rock_Stone", STICK = "Ingredient_Stick",
        COAL = "Ingredient_Charcoal", BUILD = "Bench_Builders", BRICK = "Rock_Stone_Brick",
        STAIR = "Rock_Stone_Brick_Stairs", FISH = "Food_Fish_Raw", MEAL = "Food_Fish_Grilled",
        COPPER = "Ore_Copper", BAR = "Ingredient_Bar_Copper", SILVER = "Ore_Silver", INGOT = "Ingredient_Bar_Silver";
    private static boolean blockCut;
    private static int cuts;

    static final class Veto extends EntityEventSystem<EntityStore, CraftRecipeEvent.Pre> {
        Veto() { super(CraftRecipeEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, CraftRecipeEvent.Pre event) {
            if (blockCut && STAIR.equals(event.getCraftedRecipe().getPrimaryOutput().getItemId())) event.setCancelled(true);
        }
    }

    static final class Rewards extends EntityEventSystem<EntityStore, CraftRecipeEvent.Post> {
        Rewards() { super(CraftRecipeEvent.Post.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, CraftRecipeEvent.Post event) {
            if (STAIR.equals(event.getCraftedRecipe().getPrimaryOutput().getItemId())) cuts += event.getQuantity();
        }
    }

    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer bar, pockets, other;
    private MachinePermissions.Registration veto;
    private static final int FAR = 2190;
    private CompletableFuture<Ref<ChunkStore>> loading;
    private CompletableFuture<Void> saving;
    private WorldChunk column;
    private int asleep;
    private ItemStack paused;
    private int step, held;

    ProcessingTests(World world, PretendPlayer a, PretendPlayer b, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
        PeerWorld.prepare(world, X, Y, Z, () -> true);
    }

    private static String info(PretendPlayer actor) {
        return actor.text("Notice") + " / " + actor.text("WorkRecipe") + " / " + actor.text("WorkStatus");
    }

    private void test(boolean ok, String message) {
        check.accept(ok, "Processing " + step + " / " + message + (ok ? "" : " / " + info(a) + " / " + info(b)));
    }

    private ItemContainer prepare(PretendPlayer user) {
        if (user.hasPage()) user.dismiss();
        user.keepUp(true);
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hot = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte) 0, ref, store);
        hot.getInventory().clear();
        var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        storage.clear();
        if (user == a) pockets = storage;
        store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory().clear();
        return hot.getInventory();
    }

    private void set(ItemContainer to, int i, ItemStack item) {
        if (!to.setItemStackForSlot((short) i, item, false).succeeded()) throw new AssertionError("Prepare slot " + i);
    }

    private ItemStack shell(ItemContainer belt) { return belt.getItemStack((short) 0); }
    private int count(ItemContainer belt, String id) { return (int) Pack.read(shell(belt)).total(new ItemStack(id)); }

    private void bag(PretendPlayer player, String role, ItemStack... items) {
        var shell = new ItemStack(Pack.FIELD);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack("Stowage_" + role)), "Install " + role);
        for (int i = 0; i < items.length; i++) set(bag.items(), i, items[i]);
        set(player == a ? bar : other, 0, bag.write(shell));
    }

    private void open(PretendPlayer player) {
        var page = StorePage.carried(world, player.ref());
        test(page != null, "Open pack");
        player.open(page);
    }

    private void bench(PretendPlayer player, int x, String role) {
        player.stand(x + .5, Y, Z + 2.5);
        if (role != null) set(player == a ? bar : other, 1, new ItemStack("Stowage_" + role));
        var page = StorePage.open(player.ref(), BlockModule.getBlockEntity(world, x, Y, Z));
        test(page != null, "Open barrel " + x);
        player.open(page);
    }

    private void supply(int x, String id, int count) {
        var port = ItemLookup.find(world, x, Y, Z, Direction.SOUTH);
        test(port != null && port.insert(new ItemStack(id, count), false) == count, "Insert " + id);
    }

    private int stock(int x, String item) {
        return Cabinet.at(world,pack(x,Y,Z)).contents().stream().filter(s -> s.getItemId().equals(item))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private int elapsed(int x) { return Processing.elapsed(world, pack(x,Y,Z), (short) 0); }

    private void setup() {
        bar = prepare(a);
        other = prepare(b);
        for (int x = X - 1; x <= COLD + 1; x++) for (int z = Z - 1; z <= Z + 3; z++)
            if (!Blocks.place(world,x,Y-1,z,STONE,Direction.UP)) throw new AssertionError("Processing supports");
        for (int x : new int[]{X,CUT,SMOKE,COLD})
            test(Blocks.place(world,x,Y,Z,"Stowage_Iron_Barrel",Direction.UP), "Processing barrel");
        a.stand(X + .5, Y, Z + 2.5);
        b.stand(X + 1.5, Y, Z + 2.5);
        bag(a, "Crafting_Grid", new ItemStack(WOOD, 2));
        set(pockets, 0, new ItemStack(WOOD, 5));
        set(pockets, 1, new ItemStack(STONE, 4));
        supply(X, SILVER, 2);
        supply(X, STICK, 2);
        supply(CUT, BRICK, 1);
        supply(SMOKE, FISH, 4);
        supply(SMOKE, STICK, 2);
        supply(COLD, COPPER, 1);
        supply(COLD, STICK, 3);
    }

    void play(int step) {
        this.step = step;
        switch (step) {
            case 0 -> setup();
            case 4 -> { open(a); bench(b, X, "Automatic_Blast_Furnace"); }
            case 8 -> { a.click("Rig"); b.click("Rig"); }
            case 12 -> { a.click("WorkOpen"); b.click("Belt",1,false); }
            case 16 -> { a.type("WorkFind", "bench builders"); b.click("WorkOpen"); }
            case 20 -> {
                test(a.text("WorkRecipe").contains("Bench Builders"), "Find Fieldcraft recipe");
                a.click("WorkGrid",0,false);
                b.type("WorkFind","bar silver");
            }
            case 24 -> {
                test(b.text("WorkBench").contains("2.8s"), "Native blast tier");
                b.click("Cargo",1,true);
                a.click("Pockets",0,false);
            }
            case 28 -> {
                test(a.text("WorkRecipe").contains("Saved"), "Grid pin");
                a.click("WorkList");
                b.click("WorkRepeat");
            }
            case 32 -> {
                test(a.text("Notice").contains("targets") && count(bar,WOOD) == 2, "Prepare packing list without taking stock");
                a.click("WorkPack");
                b.click("WorkRepeat");
            }
            case 36 -> {
                test(a.text("Notice").contains("7 missing") && count(bar,WOOD) == 2, "Missing only, preview is free");
                test(b.text("Notice").contains("enabled"), "Arm blast recipe");
                b.dismiss();
                set(pockets,1,new ItemStack(STONE,2));
                a.click("WorkPack");
            }
            case 40 -> {
                test(count(bar,WOOD) == 2 && count(bar,STONE) == 0, "Missing stock after preview cancels packing");
                set(pockets,1,new ItemStack(STONE,4));
                a.click("WorkPack");
            }
            case 44 -> { if (count(bar,WOOD) == 2) a.click("WorkPack"); }
            case 48 -> {
                test(count(bar,WOOD) == 6 && count(bar,STONE) == 3 && pockets.getItemStack((short)0).getQuantity() == 1
                    && pockets.getItemStack((short)1).getQuantity() == 1, "Exact shortfall packed");
                a.dismiss();
            }
            case 52 -> open(a);
            case 56 -> a.click("Rig");
            case 60 -> a.click("WorkOpen");
            case 64 -> {
                test(a.text("WorkRecipe").contains("Saved") && a.slots("WorkGrid").getFirst().contains(WOOD), "Recipe survived reopen");
                a.click("WorkRun");
            }
            case 68 -> a.click("WorkRun");
            case 72 -> {
                test(count(bar,WOOD) == 0 && count(bar,STONE) == 0 && count(bar,BUILD) == 1, "Craft on portable grid");
                test(stock(X,SILVER) == 2 && stock(X,STICK) == 2 && stock(X,INGOT) == 0, "No early debit");
                a.dismiss();
            }
        }
        if (step >= 76 && step < 400) portable(step);
        if (step >= 400) station(step);
        stream(step);
    }

    private void portable(int step) {
        switch (step) {
            case 76 -> {
                bag(a, "Blast_Furnace", new ItemStack(COPPER,2), new ItemStack(STICK,3));
                var bag = Pack.read(shell(bar));
                test(bag.protect(0), "Protect ore");
                set(bar,0,bag.write(shell(bar)));
                open(a);
                bag(b,"Automatic_Smoker",new ItemStack(FISH,2),new ItemStack(STICK));
                open(b);
            }
            case 80 -> { a.click("Rig"); b.click("Rig"); }
            case 84 -> { a.click("WorkOpen"); b.click("WorkOpen"); }
            case 88 -> { a.type("WorkFind","bar copper"); b.type("WorkFind","fish grilled"); }
            case 92 -> { a.click("Cargo",1,true); b.click("Cargo",1,true); }
            case 96 -> { a.click("WorkRun"); b.click("WorkRepeat"); }
            case 100 -> {
                test(a.text("Notice").contains("Need") && count(bar,COPPER) == 2, "Protection excludes automation");
                a.dismiss();
                b.click("WorkRepeat");
            }
            case 104 -> {
                var bag = Pack.read(shell(bar));
                test(!bag.protect(0) && !bag.protectedSlot(0), "Enable ore again");
                set(bar,0,bag.write(shell(bar)));
                open(a);
                test(b.text("Notice").contains("enabled"), "Portable smoker armed");
                b.dismiss();
            }
            case 108 -> a.click("Rig");
            case 112 -> {
                a.click("WorkOpen");
                paused = shell(other);
                bag(b,"Nesting",paused);
                var outer = Pack.read(shell(other));
                test(outer.protect(0), "Protect nested processor");
                set(other,0,outer.write(shell(other)));
            }
            case 116 -> a.type("WorkFind","bar copper");
            case 120,124 -> a.click("WorkRun");
            case 128 -> {
                test(a.text("Notice").contains("started"), "Start one blast");
                test(stock(X,INGOT) == 0 || stock(X,INGOT) == 1, "Blast limited by time");
            }
            case 175 -> {
                test(a.hasPage() && count(bar,COPPER) == 2 && count(bar,STICK) == 3, "Portable time advances with recipe page open");
                a.dismiss();
                var outer = Pack.read(shell(other));
                test(paused.equals(outer.items().getItemStack((short)0)) && !outer.protect(0) && !outer.protectedSlot(0),
                    "Protected child preserves the entire paid order without ticking");
                set(other,0,outer.write(shell(other)));
            }
            case 212 -> {
                var child = Pack.read(shell(other)).items().getItemStack((short) 0);
                var inner = Pack.read(child);
                test(!paused.equals(child) && inner.id().equals(Pack.read(paused).id())
                    && inner.total(new ItemStack(FISH)) + inner.total(new ItemStack(MEAL)) == 2,
                    "Live Nesting advances the same child's work order and conserves both fish");
            }
            case 260 -> test(stock(X,INGOT) == 2 && stock(X,STICK) == 0 && stock(X,COAL) == 1, "Second blast charges and returns charcoal");
            case 308 -> test(count(bar,COPPER) == 2 && count(bar,BAR) == 0 && count(bar,STICK) == 3, "Seven loaded seconds required");
            case 382 -> {
                test(count(bar,COPPER) == 1 && count(bar,BAR) == 1 && count(bar,STICK) == 1 && count(bar,COAL) == 1,
                    "Manual blast spends two sticks and stops with the other ore intact");
                var outer = Pack.read(shell(other));
                var child = outer.items().getItemStack((short)0);
                var grilled = Pack.read(child);
                test(grilled.id().equals(Pack.read(paused).id()) && grilled.total(new ItemStack(FISH)) == 0
                    && grilled.total(new ItemStack(MEAL)) == 2 && grilled.total(new ItemStack(STICK)) == 0
                    && count(other,MEAL)==0 && count(other,STICK)==0,
                    "Both nested batches share four seconds of fuel and credit only their owner");
                set(other,0,child);
            }
        }
    }

    /** Use an unpinned, separate void section. Never unload the shared workshop or touch the live server. */
    private void stream(int step) {
        var chunks = world.getChunkStore();
        switch (step) {
            case 4 -> loading = chunks.getChunkSectionReferenceAtBlockAsync(FAR,Y,Z);
            case 119 -> {
                test(loading.isDone() && loading.join().isValid(), "Far section loaded for the placed pack");
                column = chunks.getChunkComponent(ChunkUtil.indexChunkFromBlock(FAR,Z), WorldChunk.getComponentType());
                column.addKeepLoaded();
                OldTorchTests.near(loading);
                for (int i = 0; i < 4; i++) test(Blocks.place(world,FAR,Y-1,Z+i,STONE,Direction.UP), "Remote support");
                test(Blocks.place(world,FAR,Y,Z,Pack.FIELD,Direction.UP), "Place remote pack");
            }
            case 128 -> {
                supply(FAR,SILVER,1);
                supply(FAR,COAL,1);
                bench(b,FAR,"Automatic_Furnace");
            }
            case 132 -> b.click("Rig");
            case 136 -> b.click("Belt",1,false);
            case 140 -> b.click("WorkOpen");
            case 144 -> b.type("WorkFind","ore silver");
            case 148,152 -> {
                test(b.slots("WorkGrid").getFirst().contains(SILVER), "Select ore instead of another mod's dust or crushed silver");
                b.click("WorkRepeat");
            }
            case 156 -> { test(b.text("Notice").contains("enabled"), "Placed pack armed"); b.dismiss(); }
            case 160 -> b.stand(X + 1.5, Y, Z + 2.5);
            case 200 -> {
                asleep = elapsed(FAR);
                test(asleep > 0 && asleep < 2000, "Placed station began its four-second batch");
                var ref = loading.join();
                saving = OldTorchTests.save(world, ref, FAR,Y,Z);
                chunks.removeSection(ref, RemoveReason.UNLOAD);
            }
            case 285 -> {
                test(saving.isDone() && !saving.isCompletedExceptionally() && Blocks.sectionRef(world,FAR,Y,Z) == null,
                    "Sleeping furnace never requests chunk loading");
                loading = chunks.getChunkSectionReferenceAtBlockAsync(FAR,Y,Z);
            }
            case 300 -> {
                test(loading.isDone() && loading.join().isValid(), "Reload the placed station");
                OldTorchTests.near(loading);
                test(elapsed(FAR) >= asleep && elapsed(FAR) <= asleep + 500, "Only loaded time counts");
            }
            case 430 -> {
                var port = ItemLookup.find(world,FAR,Y,Z,Direction.SOUTH);
                test(port != null && new ItemStack(INGOT).equals(port.extract(1, i -> true, false))
                    && ItemStack.isEmpty(port.extract(1, i -> true, true)), "One placed pack output after a real unload");
                column.removeKeepLoaded();
            }
        }
    }

    private void station(int step) {
        switch (step) {
            case 400 -> bench(a,CUT,"Stonecutter");
            case 404 -> a.click("Rig");
            case 408 -> a.click("Belt",1,false);
            case 412 -> { a.click("WorkOpen"); bench(b,CUT,null); }
            case 416 -> { a.type("WorkFind","rock stone brick stairs"); b.click("Rig"); }
            case 420 -> { test(a.text("WorkRecipe").contains("Brick Stairs"), "Builder's stonecutting"); b.click("WorkOpen"); }
            case 424 -> { b.type("WorkFind","rock stone brick stairs"); a.click("WorkRun"); }
            case 426 -> { blockCut = true; a.click("WorkRun"); }
            case 429 -> {
                blockCut = false;
                test(cuts == 0 && stock(CUT,BRICK) == 1 && stock(CUT,STAIR) == 0, "Cancelled cut has no payment or reward");
                b.click("WorkRun");
            }
            case 431 -> a.click("WorkRun");
            case 434 -> a.click("WorkRun");
            case 437 -> b.click("WorkRun");
            case 440 -> {
                test(cuts == 1 && stock(CUT, BRICK) == 0 && stock(CUT,STAIR) == 1 && !b.text("Notice").contains("Made"),
                    "Two concurrent quotes produce just one cut");
                a.dismiss();
                b.dismiss();
            }
            case 444 -> {
                bench(a,SMOKE,"Smoker");
                bag(b,"Furnace",new ItemStack(SILVER,2),new ItemStack(COAL,3));
                var full = Pack.read(shell(other));
                for (short i = 2; i < full.items().getCapacity(); i++) set(full.items(),i,new ItemStack(STONE));
                set(other,0,full.write(shell(other)));
                open(b);
            }
            case 448 -> { a.click("Rig"); b.click("Rig"); }
            case 452 -> { a.click("Belt",1,false); b.click("WorkOpen"); }
            case 456 -> { a.click("WorkOpen"); b.type("WorkFind","ore silver"); }
            case 460 -> { a.type("WorkFind","fish grilled"); b.click("WorkRun"); }
            case 464 -> {
                a.click("Cargo",1,true);
                test(b.text("Notice").contains("room") && count(other,SILVER) == 2 && count(other,COAL) == 3,
                    "Full output does not consume fuel or input");
                b.dismiss();
            }
            case 468 -> {
                a.click("WorkRun");
                var bag = Pack.read(shell(other));
                set(bag.items(),2,ItemStack.EMPTY);
                set(other,0,bag.write(shell(other)));
                open(b);
            }
            case 472 -> { a.click("WorkRun"); b.click("Rig"); }
            case 476 -> { a.dismiss(); b.click("WorkOpen"); }
            case 480 -> b.type("WorkFind","ore silver");
            case 484,488 -> b.click("WorkRun");
            case 492 -> {
                b.dismiss();
                held = elapsed(SMOKE);
                test(held >= 0 && held < 2000, "Manual smoke started");
                veto = MachinePermissions.register(c -> c.world() == world && c.x() == SMOKE && c.y() == Y
                    && a.ref().getUuid().equals(c.builder()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            }
            case 570 -> {
                test(held == elapsed(SMOKE) && stock(SMOKE,FISH) == 4 && stock(SMOKE,STICK) == 2, "Claim revocation pauses a live job");
                veto.close();
            }
            case 608 -> {
                bag(a,"Smoker",new ItemStack(FISH,2),new ItemStack(COAL,2));
                open(a);
            }
            case 612 -> a.click("Rig");
            case 616 -> a.click("WorkOpen");
            case 620 -> a.type("WorkFind","fish grilled");
            case 624,628 -> a.click("WorkRun");
            case 632 -> {
                test(a.text("Notice").contains("started"), "Delivery space initially available");
                a.dismiss();
            }
            case 636 -> {
                var bag = Pack.read(shell(bar));
                for (short i = 2; i < bag.items().getCapacity(); i++) set(bag.items(),i,new ItemStack(STONE));
                set(bar,0,bag.write(shell(bar)));
            }
            case 650 -> {
                test(stock(SMOKE,FISH) == 3 && stock(SMOKE,MEAL) == 1 && stock(SMOKE,STICK) == 1,
                    "Manual smoking pays once on restored access");
                test(count(other,SILVER) == 1 && count(other,INGOT) == 1 && count(other,COAL) == 2, "Manual furnace, single batch");
                bench(b,X,null);
            }
            case 654 -> b.click("Controls");
            case 658 -> b.click("Flow");
            case 662 -> {
                test(Cabinet.at(world,pack(X,Y,Z)).closed(Direction.NORTH) != 0, "North face closed");
                b.dismiss();
                supply(X,SILVER,1);
                supply(X,STICK,1);
            }
            case 710 -> {
                test(count(bar,FISH) == 2 && count(bar,COAL) == 2 && count(bar,MEAL) == 0, "Blocked after start with no partial debit");
                var bag = Pack.read(shell(bar));
                set(bag.items(),2,ItemStack.EMPTY);
                set(bar,0,bag.write(shell(bar)));
            }
            case 770 -> {
                test(stock(X,INGOT) == 2 && stock(X,SILVER) == 1 && stock(X,STICK) == 1,
                    "Closed side pauses an automatic order even when other sides still allow supply");
                var port = ItemLookup.find(world,X,Y,Z,Direction.SOUTH);
                for (var id : new String[]{SILVER,STICK})
                    test(new ItemStack(id).equals(port.extract(1, i -> i.getItemId().equals(id), false)), "Remove unspent " + id);
            }
            case 798 -> test(count(bar,FISH) == 1 && count(bar,COAL) == 1 && count(bar,MEAL) == 1,
                "Unblocked batch completes once with all other stacks intact");
        }
    }

    // Starts after the service tests, leaving actor 44 and its saved XP inventory untouched.
    void freeze(int tick) {
        step = 800 + tick;
        switch (tick) {
            case 0 -> other = prepare(b);
            case 4 -> bench(b,COLD,"Automatic_Furnace");
            case 8 -> b.click("Rig");
            case 12 -> b.click("Belt",1,false);
            case 16 -> b.click("WorkOpen");
            case 20 -> b.type("WorkFind","ore copper");
            case 24 -> b.click("Cargo",1,true);
            case 28, 32 -> b.click("WorkRepeat");
            case 36 -> { test(b.text("Notice").contains("enabled"), "Queue furnace before shutdown"); b.dismiss(); }
            case 156 -> test(elapsed(COLD) >= 3000 && stock(COLD,COPPER) == 1 && stock(COLD,STICK) == 3
                && stock(COLD,BAR) == 0, "Mid-job with original stock");
        }
    }

    void verify() {
        test(elapsed(COLD) >= 3000 && elapsed(COLD) < 7000 && stock(COLD,COPPER) == 1
            && stock(COLD,STICK) == 3 && stock(COLD,BAR) == 0, "In-flight time and unspent fuel reload");
        test(stock(X,INGOT) == 2 && stock(X,SILVER) == 0 && stock(X,STICK) == 0 && stock(X,COAL) == 1,
            "Blast output and fuel remainder persisted");
    }

    void resumed() {
        test(stock(COLD,BAR) == 1 && stock(COLD,COAL) == 1 && stock(COLD,STICK) == 0 && stock(COLD,COPPER) == 0,
            "Unattended restart finishes exactly one paid batch, including charcoal");
    }
}
