package com.hytaleinfinite.stowage;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.server.core.asset.HytaleAssetStore;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

/**
 * Use separate JVMs for an actual .4 save, its load and break under changed
 * definitions, and its restoration. No working pack definitions or worlds are
 * modified. Package access lets both builds exercise the real production codecs.
 */
@SuppressWarnings("deprecation")
public final class CheckSavedStock {
    private static final String ORE = "Test_Copper";
    private static final String PARTNER = "Test_Partner";
    private static final String BAR = "Ingredient_Bar_Copper";
    private static final String BUNDLE = "Stowage_Copper_Bundle";
    private static final String CRATE = "Stowage_Copper_Crate";
    private static final PrintStream LOG = System.out;

    enum Example {
        DRAWER("Stowage_Drawer_2"),
        LOCK("Stowage_Drawer_2"),
        CHEST("Stowage_Field_Chest"),
        BARREL("Stowage_Field_Limited_Barrel_2"),
        PRESS("Stowage_Compacting_Drawer_3"),
        GROUP("Stowage_Gold_Chest");

        final String id;
        Example(String id) { this.id = id; }
        boolean grouped() { return this == PRESS || this == GROUP; }
        int units() { return grouped() ? 37 + 2 * 9 + 30 * 81 : this == LOCK ? 50_000 : 10_000; }

        boolean missing(String provider) {
            return switch (provider) {
                case "partner" -> !grouped();
                case "base" -> true;
                case "middle" -> grouped();
                default -> false;
            };
        }
    }

    static final class Definition extends Item {
        Definition(String id, int limit) {
            super(id);
            maxStack = limit;
        }
    }

    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void registry(int limit, String removed) throws Exception {
        Options.parse(new String[]{"--bare", "--disable-sentry"});
        var definitions = new HashMap<String, Item>();
        for (String id : StoreKind.blocks()) definitions.put(id, new Definition(id, 64));
        for (String id : Cistern.TYPES.keySet()) definitions.put(id, new Definition(id, 1));
        for (String id : PackCanvas.SHELLS.keySet()) definitions.put(id, new Definition(id, 1));
        for (String id : Fitting.ITEMS.keySet()) definitions.put(id, new Definition(id, 1));
        for (String grade : List.of("8", "16", "24", "32")) {
            String capacity = DrawerFittings.PREFIX + grade;
            definitions.put(capacity, new Definition(capacity, 16));
        }
        for (String id : List.of(ORE, PARTNER, BAR, BUNDLE, CRATE))
            definitions.put(id, new Definition(id, limit));
        if (removed.equals("base")) {
            definitions.remove(ORE);
            definitions.remove(BAR);
        }
        if (removed.equals("middle")) definitions.remove(BUNDLE);
        if (removed.equals("partner")) definitions.remove(PARTNER);
        var bus = new EventBus(false);
        var builder = new HytaleAssetStore.Builder<>(String.class, Item.class, new DefaultAssetMap<>(definitions))
            .setPath("Item/Items").setCodec(Item.CODEC).setKeyFunction(Item::getId);
        AssetRegistry.register(new HytaleAssetStore<>(builder) {
            @Override protected EventBus getEventBus() { return bus; }
        });
        ItemMetadataValidation.registerCodec(Packed.DATA);
        ItemMetadataValidation.registerCodec(FittingRule.DATA);
        ItemMetadataValidation.registerCodec(Pack.DATA);
        ItemMetadataValidation.registerCodec(Cistern.DATA);
    }

    private static void write(String name, BsonValue document) throws IOException {
        var raw = new RawBsonDocument(document.asDocument(), new BsonDocumentCodec()).getByteBuffer();
        try {
            var bytes = new byte[raw.remaining()];
            raw.get(bytes);
            Files.write(Path.of(name + ".bson"), bytes);
        } finally {
            raw.release();
        }
    }

    private static BsonDocument read(String name) throws IOException {
        return new RawBsonDocument(Files.readAllBytes(Path.of(name + ".bson"))).decode(new BsonDocumentCodec());
    }

    private static void install(Cabinet block, String id) {
        var tray = block.gear();
        require(StoreGear.install(tray, new ItemStack(id)) && block.gear(tray), "Install " + id);
    }

    private static void deposit(Cabinet block, String id, int amount) {
        require(block.put(new ItemStack(id, amount), false) == amount, "Seed " + id);
    }

    private static void seed(Example example) throws IOException {
        var block = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(example.id)));
        block.id = UUID.randomUUID();
        if (example.grouped()) {
            if (example == Example.GROUP) install(block, Fitting.COMPRESSION.id);
            deposit(block, BAR, 37);
            deposit(block, BUNDLE, 2);
            deposit(block, CRATE, 30);
            if (example == Example.GROUP) block.compress(0);
            require(block.count(0) == example.units(), "Group three paid forms");
        } else {
            if (example == Example.DRAWER || example == Example.LOCK)
                block.fit(block.fittings().install(DrawerFittings.PREFIX + "32", 4));
            else install(block, StackScale.THIRTY_TWO.id);
            for (int i = 0; i < example.units(); i += 100) deposit(block, ORE, 100);
            deposit(block, PARTNER, 50);
            if (example == Example.LOCK) {
                require(block.toggleLock(1, null), "Remember partner sample");
                require(block.take(50, s -> PARTNER.equals(s.getItemId()), false).getQuantity() == 50,
                    "Empty locked front");
            }
        }
        write(example.name(), Cabinet.CODEC.encode(block));
        var crate = Packed.write(block, new ItemStack(example.id));
        require(crate != null && Packed.sealed(crate), "Seal the old " + example);
        write("old-" + example, ItemStack.CODEC.encode(crate));
    }

    private static void drain(Cabinet block, String id, int expected) {
        var sample = new ItemStack(id);
        require(block.quantity(sample) == expected, id + " advertised as " + block.quantity(sample));
        int removed = 0;
        while (removed < expected) {
            var item = block.take(4096, s -> id.equals(s.getItemId()), false);
            require(!ItemStack.isEmpty(item) && id.equals(item.getItemId())
                && item.getQuantity() > 0 && item.getQuantity() <= item.getItem().getMaxStack(),
                "Short or oversized withdrawal after " + removed + " of " + id);
            removed += item.getQuantity();
        }
        require(removed == expected && block.quantity(sample) == 0
            && ItemStack.isEmpty(block.take(1, s -> id.equals(s.getItemId()), false)),
            "Wrong final balance after extracting " + id);
    }

    private static void verify(Cabinet block, Example example) {
        require(block != null, "Missing " + example);
        if (example.grouped()) {
            drain(block, BAR, example.units());
            require(block.quantity(new ItemStack(CRATE)) == 0 && block.quantity(new ItemStack(BUNDLE)) == 0,
                "Redemption left another spendable form");
        } else {
            drain(block, ORE, example.units());
            drain(block, PARTNER, example == Example.LOCK ? 0 : 50);
            if (example == Example.LOCK) require(block.locked(1)
                && PARTNER.equals(block.sample(1).getItemId()), "Lost the empty lock");
        }
    }

    private static void drop(Example example, String removed) throws IOException {
        var oldShell = ItemStack.CODEC.decode(read("old-" + example));
        write("carried-" + example, ItemStack.CODEC.encode(oldShell));
        if (!example.missing(removed)) verify(Packed.read(oldShell), example);
        var block = Cabinet.CODEC.decode(read(example.name()));
        write("round-" + example, Cabinet.CODEC.encode(block));
        var drops = Packed.drops(block);
        require(drops.size() == 1 && Packed.sealed(drops.getFirst()),
            example + " returned " + drops.size() + " drops instead of one sealed store");
        write("packed-" + example, ItemStack.CODEC.encode(drops.getFirst()));
        if (!example.missing(removed)) {
            verify(Cabinet.CODEC.decode(read("round-" + example)), example);
            verify(Packed.read(ItemStack.CODEC.decode(read("packed-" + example))), example);
        }
    }

    private static void pack(String phase, int limit, String removed) throws IOException {
        if (phase.equals("seed")) {
            var blank = new ItemStack(Pack.IRON);
            var bag = Pack.read(blank);
            require(bag.fit(new ItemStack(StackScale.SIXTEEN.id)), "Install pack fitting");
            for (int i = 0; i < 16; i++) require(bag.manual(new ItemStack(ORE, 100)) == 100, "Pay for cargo");
            require(bag.manual(new ItemStack(PARTNER, 50)) == 50, "Pay for partner cargo");
            write("pack", ItemStack.CODEC.encode(bag.write(blank)));
            return;
        }
        var shell = ItemStack.CODEC.decode(read(phase.equals("drop") ? "pack" : "round-pack"));
        var bag = Pack.read(shell);
        if (removed.equals("base") || removed.equals("partner")) {
            require(bag == null, "Unresolved pack must wait for its provider");
            write("round-pack", ItemStack.CODEC.encode(shell));
            return;
        }
        var sample = new ItemStack(ORE);
        require(bag != null && bag.total(sample) == 1_600 && bag.total(new ItemStack(PARTNER)) == 50,
            "Wrong pack balance");
        if (phase.equals("drop")) write("round-pack", ItemStack.CODEC.encode(bag.write(shell)));
        if (limit < 100) require(bag.manual(sample) == 0, "Pack admitted stock above the new limit");
        bag.debit((short) 0, 1);
        var next = Pack.read(bag.write(shell));
        require(next != null && next.total(sample) == 1_599, "Pack lost stock between withdrawals");
        next.debit((short) 0, 1_599);
        require(next.total(sample) == 0 && next.total(new ItemStack(PARTNER)) == 50,
            "Pack failed exact extraction");
    }

    private static void tank(String phase, int cells, int factor) throws IOException {
        String id = "Stowage_Fluid_Drawer" + (cells == 1 ? "" : "_" + cells);
        String name = id + "-" + factor;
        int old = 32_000 / cells * factor;
        if (phase.equals("seed")) {
            var liquid = Cistern.CODEC.decode(new BsonDocument("Kind", new BsonString(id)));
            require(liquid.fit(DrawerFittings.empty().install(DrawerFittings.PREFIX + factor, 4)), name);
            for (int i = 0; i < cells; i++)
                require(liquid.body(i).insert("Water", old, false) == old && liquid.toggle(i),
                    name + " filling cell " + i);
            write(name, Cistern.CODEC.encode(liquid));
            write("old-" + name, ItemStack.CODEC.encode(liquid.drops().getFirst()));
            return;
        }
        for (boolean boxed : List.of(true, false)) {
            var tank = boxed ? Cistern.read(ItemStack.CODEC.decode(read("old-" + name)))
                : Cistern.CODEC.decode(read(name));
            require(tank != null && tank.intact() && tank.volume() == (long) old * cells, "Open " + name + " boxed " + boxed);
            for (int i = 0; i < cells; i++) {
                var cell = tank.body(i);
                require(cell.amount() == old && cell.capacity() == old / 2 && tank.locked(i), name + " original volume");
                require(cell.insert("Water", 1, true) == 0 && cell.insert("Water", 1, false) == 0,
                    name + " rejected further deposits");
                require(cell.extract("Water", old / 2, false) == old / 2, name + " recover excess");
                tank = Cistern.read(tank.drops().getFirst());
                require(tank != null && tank.locked(i), name + " lock survived packing");
                cell = tank.body(i);
                require(cell.extract("Water", 1, false) == 1 && cell.insert("Water", 5, false) == 1
                    && cell.extract("Water", Integer.MAX_VALUE, false) == old / 2, name + " normal capacity");
            }
            require(tank.volume() == 0, "Exhaust " + name);
        }
    }

    public static void main(String[] args) {
        try {
            String phase = args[0];
            int limit = Integer.parseInt(args[1]);
            String removed = args[2];
            registry(limit, removed);
            if (phase.equals("seed") || phase.equals("volumes")) {
                for (int cells : new int[]{1, 2, 4}) for (int factor : new int[]{8, 16, 24, 32})
                    tank(phase, cells, factor);
                if (phase.equals("volumes")) {
                    LOG.println("PASS volumes 12");
                    System.exit(0);
                }
            }
            int completed = 0;
            for (var example : Example.values()) {
                try {
                    switch (phase) {
                        case "seed" -> seed(example);
                        case "drop" -> drop(example, removed);
                        case "restore" -> {
                            verify(Packed.read(ItemStack.CODEC.decode(read("carried-" + example))), example);
                            verify(Cabinet.CODEC.decode(read("round-" + example)), example);
                            verify(Packed.read(ItemStack.CODEC.decode(read("packed-" + example))), example);
                        }
                        default -> throw new IllegalArgumentException(phase);
                    }
                } catch (Exception | AssertionError problem) {
                    throw new AssertionError(phase + " / " + example + " / " + limit + " / " + removed, problem);
                }
                completed++;
            }
            pack(phase, limit, removed);
            LOG.println("PASS " + phase + " " + (completed + 1));
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace(LOG);
            System.exit(1);
        }
    }
}
