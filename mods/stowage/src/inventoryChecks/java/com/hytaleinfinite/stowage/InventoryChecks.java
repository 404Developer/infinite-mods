package com.hytaleinfinite.stowage;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.server.core.asset.HytaleAssetStore;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

/** Runs in its own JVM. Only the item definitions and event bus are fixtures. */
public final class InventoryChecks {
    private static final String ORE = "Example_Ore", TORCH = "Example_Torch", COPPER = "Example_Copper";
    private static int checks;

    private static final class Sample extends Item {
        Sample(String id, int limit) {
            super(id);
            maxStack = limit;
            if (id.equals("Fixture_Saw")) tool = new com.hypixel.hytale.server.core.asset.type.item.config.ItemTool(null, 1f, null);
        }
    }

    public static void main(String[] args) throws IOException {
        // The server library redirects the normal streams when it initialises its logger.
        var out = System.out;
        Options.parse(new String[]{"--bare", "--disable-sentry"});
        var items = new HashMap<String, Item>();
        for (var id : PackCanvas.SHELLS.keySet()) items.put(id, new Sample(id, 1));
        for (var tier : StoreKind.TIERS) {
            items.put(StoreKind.kit(tier), new Sample(StoreKind.kit(tier), 16));
        }
        for (var id : StoreKind.blocks()) items.put(id, new Sample(id, id.endsWith("_Trunk") ? 1 : 64));
        items.put(ColumnCase.ID, new Sample(ColumnCase.ID, 1));
        for (var id : Cistern.TYPES.keySet()) items.put(id, new Sample(id, 1));
        for (var id : List.of(LiquidMeasure.BUCKET, LiquidMeasure.WATER)) items.put(id, new Sample(id, 1));
        for (var id : List.of(Packed.TAPE, Packed.STRONG)) items.put(id, new Sample(id, 16));
        for (var id : List.of(Pack.TAG, Pack.PICKUP, Pack.DEPOSIT, Pack.RESTOCK, Pack.REFILL)) {
            items.put(id, new Sample(id, 1));
        }
        for (var id : Fitting.ITEMS.keySet()) items.put(id, new Sample(id, 1));
        for (var suffix : List.of("Rain","Hearth","Shore")) {
            var id = "Stowage_Field_Reel_" + suffix;
            items.put(id, new Sample(id, 1));
        }
        items.put(ORE, new Sample(ORE, 64));
        items.put("Fixture_Filter",new Sample("Fixture_Filter",1));
        items.put("Q", new Sample("Q", 1));
        items.put("Fixture_Other",new Sample("Fixture_Other",1));
        for (var key : List.of(Compactor.FIBRE,Compactor.BALE,Compactor.FELT)) items.put(key, new Sample(key,64));
        items.put(Finish.BRUSH, new Sample(Finish.BRUSH, 1));
        items.put("Fixture_Saw", new Sample("Fixture_Saw", 1));
        for (String id : List.of("Ingredient_Bar_Copper", "Stowage_Copper_Bundle", "Stowage_Copper_Crate",
                "Fixture_Rod", "Fixture_Shaft", "Fixture_Frame")) items.put(id, new Sample(id, 64));
        for (var tool : DrawerUtility.Type.values()) items.put(tool.id(), new Sample(tool.id(), 16));
        for (String size : DrawerFittings.SIZES) {
            var key = DrawerFittings.PREFIX + size;
            items.put(key, new Sample(key, 16));
        }
        for (var shade : Finish.Shade.values()) {
            for (var id : shade.materials) items.put(id, new Sample(id, 64));
        }
        items.put(StorePreset.CARD, new Sample(StorePreset.CARD, 1));
        items.put(TORCH, new Sample(TORCH, 20));
        items.put(COPPER, new Sample(COPPER, 25));
        var bus = new EventBus(false);
        var builder = new HytaleAssetStore.Builder<>(String.class, Item.class, new DefaultAssetMap<>(items))
            .setPath("Item/Items").setCodec(Item.CODEC).setKeyFunction(Item::getId);
        AssetRegistry.register(new HytaleAssetStore<>(builder) {
            @Override protected EventBus getEventBus() { return bus; }
        });
        ItemMetadataValidation.registerCodec(Pack.DATA);
        ItemMetadataValidation.registerCodec(Pack.HOME);
        ItemMetadataValidation.registerCodec(WildsMark.DATA);
        ItemMetadataValidation.registerCodec(ServiceState.SERIAL);
        ItemMetadataValidation.registerCodec(FittingRule.DATA);
        ItemMetadataValidation.registerCodec(StorePreset.DATA);
        ItemMetadataValidation.registerCodec(SlotCard.DATA);
        ItemMetadataValidation.registerCodec(Packed.DATA);
        ItemMetadataValidation.registerCodec(Cistern.DATA);
        ItemMetadataValidation.registerCodec(ColumnCase.DATA);
        ItemMetadataValidation.registerCodec(Finish.DATA);
        try {
            checkPacks();
            checkCarriedSlots();
            checkSavedData();
            PackChecks.run(ORE, TORCH);
            GearChecks.run(ORE, TORCH);
            CanvasChecks.run(ORE);
            UnitChecks.run(ORE);
            PipelineChecks.run(ORE, TORCH);
            DisposalChecks.run(ORE, TORCH);
            CompactorChecks.run(ORE);
            StackChecks.run(ORE, COPPER);
            CompressionChecks.run(ORE);
            ReelChecks.run(ORE);
            SupplyChecks.run(ORE);
            PreferenceChecks.run(ORE);
            CisternChecks.run();
            ColumnChecks.run();
            StoreChecks.run(ORE, TORCH);
            PortableStoreChecks.run(ORE);
            BalanceChecks.run(items, Sample::new);
            OverflowChecks.run(ORE, items, Sample::new);
            FluidMoveChecks.run();
            FrontChecks.run(ORE);
            FinishChecks.run(ORE);
            BulkChecks.run(ORE, TORCH);
            NetworkChecks.run(ORE, TORCH);
            ChannelChecks.run(ORE);
            ChannelJournalChecks.run(ORE, TORCH, items);
            WildsChecks.run(ORE);
            ServiceChecks.run(ORE);
            ProcessingChecks.run(ORE);
            ProviderChecks.run(ORE,TORCH);
            PortableChecks.run(ORE, items);
            checkDrawer();
            checkRouting();
            checkCatalogue();
            out.println("Stowage passed " + checks + " inventory checks.");
        } catch (RuntimeException | Error failure) {
            failure.printStackTrace(out);
            throw failure;
        } finally {
            bus.shutdown();
        }
    }

    static void check(boolean passed, String description) {
        if (!passed) throw new AssertionError(description);
        checks++;
    }

    private static ItemStack variant(int count) {
        return new ItemStack(ORE, count, new BsonDocument("Origin", new BsonString("Highlands")));
    }

    private static void checkPacks() {
        var field = new ItemStack(Pack.FIELD);
        var bag = Pack.read(field);
        var ore = new ItemStack(ORE, 48);
        var torches = new ItemStack(TORCH, 3);
        check(bag.items().getCapacity() == 27 && !bag.iron(), "A blank pack should have 27 slots");
        check(bag.fit(new ItemStack(Pack.PICKUP)) && !bag.fit(new ItemStack(Pack.DEPOSIT)), "One Field socket");
        check(bag.pickup(ore) == 0 && bag.target(ore, 2), "Pickup requires a matching sample or target");
        check(bag.pickup(variant(1)) == 0 && bag.pickup(ore) == 48, "Pickup respects foreign metadata");
        check(bag.protect(0) && bag.pickup(ore.withQuantity(1)) == 1, "Skip protected stacks");
        check(bag.items().getItemStack((short) 0).getQuantity() == 48, "Protected stack changed");
        check(bag.target(torches, 16) && !bag.target(torches, 21), "Respect a custom stack limit");
        check(bag.insert(field) == 0 && bag.insert(new ItemStack(Pack.IRON)) == 0, "Reject nesting");
        check(!bag.target(new ItemStack(Pack.KIT), 1) && !bag.target(new ItemStack(Pack.TAG), 1),
            "Upgrades and tags stay out of automatic transfers");
        check(bag.upgrade() && !bag.upgrade() && bag.items().getCapacity() == 54, "Upgrade exactly once");
        check(!bag.fit(new ItemStack(Pack.PICKUP)) && bag.fit(new ItemStack(Pack.DEPOSIT)), "Two distinct sockets");
        check(bag.protect(53), "Protect the last Iron slot");
        var saved = bag.write(field);
        check(saved != null && Pack.IRON.equals(saved.getItemId()), "Switch shell on upgrade");
        var loaded = Pack.read(saved);
        check(bag.id().equals(loaded.id()) && loaded.protectedSlot(0) && loaded.protectedSlot(53), "Keep identity and protection");
        check(loaded.fitted(Pack.PICKUP) && loaded.fitted(Pack.DEPOSIT), "Keep fittings");
        check(Cargo.count(loaded.items(), ore) == 49 && Cargo.count(loaded.targets(), torches) == 16, "Keep cargo and targets");
        check(loaded.pickup(torches) == 3 && Cargo.count(Pack.read(saved).items(), torches) == 0, "Detached pack edit");
    }

    private static void checkCarriedSlots() {
        var bar = new SimpleItemContainer((short) 1);
        var pockets = new SimpleItemContainer((short) 2);
        var carry = new Carry(null, null, bar, pockets, (short) 0, null);
        var first = new ReturnTrip.Slot(pockets, (short) 0);
        var second = new ReturnTrip.Slot(pockets, (short) 1);
        bar.setItemStackForSlot((short) 0, new ItemStack(Pack.FIELD), false);
        var pack = carry.pack();
        check(pack.equals(carry.hand()) && carry.load(pack, pack, 1, false) == 0, "Never pack the active pack");
        var copper = new ItemStack(COPPER, 25);
        pockets.setItemStackForSlot((short) 0, copper, false);
        pockets.setItemStackForSlot((short) 1, copper.withQuantity(23), false);
        check(carry.load(pack, first, 25, false) == 25 && carry.load(pack, second, 25, false) == 23,
            "Load 48 across two stacks");
        check(ItemStack.isEmpty(first.get()) && ItemStack.isEmpty(second.get()), "Pay only from the source slots");
        var id = Pack.read(pack.get()).id();
        pockets.setItemStackForSlot((short) 0, new ItemStack(Pack.KIT), false);
        check(carry.load(pack, first, 1, false) == 1 && ItemStack.isEmpty(first.get()), "Consume one Iron Kit");
        var reinforced = Pack.read(pack.get());
        check(reinforced.iron() && id.equals(reinforced.id()) && Cargo.count(reinforced.items(), copper) == 48,
            "Upgrade a loaded pack in place");
        pockets.setItemStackForSlot((short) 0, new ItemStack(Pack.DEPOSIT), false);
        check(carry.load(pack, first, 1, false) == 1, "Install Deposit");
        pockets.setItemStackForSlot((short) 0, new ItemStack(Pack.DEPOSIT), false);
        check(carry.load(pack, first, 1, false) == 0 && first.get().getQuantity() == 1, "Keep rejected duplicate");
        pockets.setItemStackForSlot((short) 1, variant(64), false);
        check(carry.unload(pack, false, (short) 0, 25) == 0, "Refuse unloading into full pockets");
        pockets.setItemStackForSlot((short) 1, copper.withQuantity(24), false);
        check(carry.unload(pack, false, (short) 0, 25) == 1 && second.get().getQuantity() == 25, "Limit withdrawal to space");
        check(Cargo.count(Pack.read(pack.get()).items(), copper) == 47, "Conserve copper on partial withdrawal");
    }

    @SuppressWarnings("deprecation")
    private static void checkSavedData() {
        var shell = new ItemStack(Pack.FIELD);
        var bag = Pack.read(shell);
        bag.insert(variant(4));
        var saved = bag.write(shell);
        for (var key : List.of("Version", "Id", "Items", "Sockets", "List", "Protected")) {
            var data = saved.getMetadata().clone();
            data.getDocument("StowagePack").remove(key);
            var damaged = new ItemStack(Pack.FIELD, 1, data);
            check(Pack.read(damaged) == null, "Refuse a stored pack missing " + key);
            check(!damaged.getMetadata().getDocument("StowagePack").containsKey(key), "Leave damaged data intact");
        }
        for (var key : List.of("Items", "Sockets", "List")) {
            var data = saved.getMetadata().clone();
            data.getDocument("StowagePack").getDocument(key).remove("Items");
            check(Pack.read(new ItemStack(Pack.FIELD, 1, data)) == null, "Refuse missing contents within " + key);
        }
        var future = saved.getMetadata().clone();
        future.getDocument("StowagePack").put("Version", new BsonInt32(3));
        check(Pack.read(new ItemStack(Pack.FIELD, 1, future)) == null, "Refuse a future format");
        check(Cargo.count(Pack.read(saved).items(), variant(1)) == 4, "Original pack stays readable");
    }

    @SuppressWarnings("deprecation")
    private static Cabinet store(String kind) {
        var store = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(kind)));
        store.id = UUID.randomUUID();
        return store;
    }

    @SuppressWarnings("deprecation")
    private static void checkDrawer() {
        var drawer = store(Cabinet.DRAWER);
        var ore = new ItemStack(ORE, 48);
        check(drawer.toggleLock(variant(2)) && drawer.put(ore, false) == 0, "Drawer distinguishes same-ID variants");
        check(drawer.put(variant(6), true) == 6 && drawer.contents().isEmpty(), "Simulate insert");
        check(drawer.put(variant(6), false) == 6, "Insert matching variant");
        long before = drawer.revision();
        check(drawer.take(5, stack -> true, true).equals(variant(5)) && drawer.revision() == before, "Simulate pull");
        check(drawer.take(8, stack -> true, false).equals(variant(6)) && drawer.contents().isEmpty(), "Pull last item");
        var restored = Cabinet.CODEC.decode(Cabinet.CODEC.encode(drawer));
        check(restored.id().equals(drawer.id()) && restored.revision() == drawer.revision(), "Keep store identity");
        check(restored.locked() && restored.sample().equals(variant(1)) && restored.contents().isEmpty(), "Persist sample at zero");
        check(restored.put(ore, false) == 0 && restored.put(variant(6), false) == 6, "Respect reloaded lock");
        var stale = restored.take(6, stack -> {
            restored.take(2, any -> true, false);
            return true;
        }, false);
        check(stale == null && Cargo.count(restored.items(), variant(1)) == 4, "Reject a stale re-entrant withdrawal");
        var broken = Cabinet.CODEC.encode(restored).asDocument();
        broken.remove("Items");
        check(!Cabinet.CODEC.decode(broken).available(), "Never replace a missing saved tray with an empty drawer");
        var future = Cabinet.CODEC.encode(restored).asDocument();
        future.put("Version", new BsonInt32(2));
        check(!Cabinet.CODEC.decode(future).available(), "Refuse a future store format");
    }

    private static void checkRouting() {
        var chest = store(Cabinet.CHEST);
        var drawer = store(Cabinet.DRAWER);
        var stores = List.of(chest, drawer);
        var ore = new ItemStack(ORE, 48);
        check(Wall.distribute(stores, ore, true, false) == 0, "Matching mode must leave unassigned stores alone");
        drawer.toggleLock(ore);
        for (int i = 1; i < drawer.slots(); i++) drawer.put(ore.withQuantity(64), false);
        drawer.put(ore.withQuantity(24), false);
        var before = drawer.revision();
        check(Wall.distribute(stores, ore, true, true) == 40 && drawer.revision() == before, "Preview remaining space");
        check(Wall.distribute(stores, ore, true, false) == 40 && chest.contents().isEmpty(), "Keep eight in the pack");
        check(Wall.distribute(stores, ore.withQuantity(8), true, false) == 0, "No second matching transfer");
        check(Wall.distribute(stores, ore.withQuantity(8), false, false) == 8, "Allow ordinary overflow into a chest");
        drawer.take(2, any -> true, false);
        check(Wall.distribute(stores, ore.withQuantity(3), true, false) == 3, "Route between matching stores");
        check(Cargo.count(drawer.items(), ore) == 32 * 64 && Cargo.count(chest.items(), ore) == 9,
            "Prefer a locked drawer over an earlier chest");
    }

    private static void checkCatalogue() {
        var chest = store(Cabinet.CHEST);
        var plain = new ItemStack(ORE, 3);
        chest.put(plain, false);
        chest.put(variant(57), false);
        chest.put(variant(18), false);
        var first = StockView.snapshot(chest);
        check(first.id().equals(chest.id()) && first.slots() == 27 && first.stock().size() == 2, "Separate variants");
        check(first.stock().contains(new StockView.Balance(variant(1), 75)), "Combine like stacks across slots");
        check(first.stock().contains(new StockView.Balance(plain.withQuantity(1), 3)), "Retain plain variant");
        var overlapping = new HashMap<UUID, StockView.Member>();
        for (var view : List.of(first, StockView.snapshot(chest.clone()))) overlapping.putIfAbsent(view.id(), view);
        check(overlapping.size() == 1, "A second view of the same store has the same key");
        chest.take(3, item -> Cargo.same(item, plain), false);
        var next = StockView.snapshot(chest);
        check(next.revision() > first.revision() && next.stock().size() == 1 && first.stock().size() == 2,
            "A transfer invalidates the old snapshot without changing it");
    }
}
