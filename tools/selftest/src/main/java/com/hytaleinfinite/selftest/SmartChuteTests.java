package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.ui.FeedPage;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Five independent vertical runs, including a test supply above the player's adjustable chute. */
record SmartChuteTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String SMART = "Kinetic_Smart_Chute";
    private static final String PLAIN = "Kinetic_Chute";
    private static final String CRATE = "Kinetic_Creative_Supply_Crate";
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";

    int schedule(int start) {
        test.step(0, () -> {
            for (int i = 0; i <= 12; i++) {
                for (int h = 4; h >= 0; h--) {
                    Blocks.place(world, x + i, y + h, z, "air", UP);
                }
            }
        });
        test.step(start, this::build);
        test.step(start + 5, this::load);
        test.step(start + 24, this::paused);
        test.step(start + 48, this::shortBatch);
        test.step(start + 72, this::delivered);
        test.step(start + 98, () -> test.expect(count(0, 0, STICK) == 9 && count(0, 2, STICK) == 0
            && count(0, 2, IRON) == 5, "up to releases the short remainder and leaves other items alone"));
        return start + 99;
    }

    private void put(int i, int h, String id) { test.place(x + i, y + h, z, id, UP); }

    private Chute chute(int i, int h) { return Chutes.at(world, x + i, y + h, z); }

    private ItemContainer chest(int i, int h) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y + h, z).getItemContainer();
    }

    private int count(int i, int h, String id) {
        return Containers.stacks(chest(i, h)).stream().filter(s -> s.getItemId().equals(id))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    // Direct placement skips the face check that the player must pass before placing a chest.
    private void chestSupport(int i) {
        BlockType chute = Blocks.type(world, x + i, y + 1, z);
        var faces = chute.getSupporting(Blocks.rotation(world, x + i, y + 1, z).index());
        for (String id : new String[]{CHEST, "Furniture_Crude_Chest_Large"}) {
            var required = BlockType.getAssetMap().getAsset(id).getSupport(0).get(BlockFace.DOWN);
            test.expect(faces != null && BlockPhysicsUtil.doesMatchFaceType(
                new Vector3i(), required[0].getFaceType(), BlockFace.UP, faces),
                chute.getId() + " supports the base of " + id);
        }
    }

    private void build() {
        for (int i : new int[]{0, 3, 6, 9, 12}) {
            put(i, 0, CHEST);
            put(i, 1, i == 6 ? PLAIN : SMART);
            if (i == 0 || i == 6) {
                chestSupport(i);
            }
            if (i == 3 || i == 6) {
                put(i, 2, i == 3 ? PLAIN : SMART);
                put(i, 3, CHEST);
            } else {
                put(i, 2, i == 12 ? CRATE : CHEST);
            }
        }
        put(1, 0, "Rock_Stone");
        put(1, 1, "Signals_Lever");
    }

    private void load() {
        Chute first = chute(0, 1);
        test.expect(first.smart() && first.amount() == 64 && !first.exact() && first.sample() == null,
            "a new smart chute accepts any item up to 64");
        first.amount(-1);
        test.expect(first.amount() == 1, "the minimum batch is one");
        first.amount(65);
        test.expect(first.amount() == 64, "the maximum batch is 64");
        first.amount(4);
        first.toggleExact();
        first.sample(new ItemStack(STICK, 9));
        ItemPort side = ItemLookup.find(world, x, y + 1, z, WEST);
        test.expect(side.insert(new ItemStack(IRON, 4), false) == 0
            && side.insert(new ItemStack(STICK, 7), true) == 4 && first.isEmpty()
            && side.insert(new ItemStack(STICK, 7), false) == 4, "side input respects the sample, limit and simulation");
        Chute saved = Chute.CODEC.decode(Chute.CODEC.encode(first, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.smart() && saved.amount() == 4 && saved.exact() && saved.sample().getQuantity() == 1
            && saved.contents().size() == 1 && saved.items().getQuantity() == 4,
            "only the load can scatter on break and it saves separately from the sample");
        test.expect(LeverInteraction.use(world, x + 1, y + 1, z), "pause the chute with a batch in flight");
        chest(0, 2).addItemStack(new ItemStack(IRON, 5));
        chest(0, 2).addItemStack(new ItemStack(STICK, 3));

        chute(3, 1).sample(new ItemStack(STICK, 1));
        chute(3, 1).amount(2);
        chest(3, 3).addItemStack(new ItemStack(IRON, 3));
        chest(3, 3).addItemStack(new ItemStack(STICK, 7));
        chute(6, 2).amount(23);
        chute(6, 2).toggleExact();
        chest(6, 3).addItemStack(new ItemStack(STICK, 27));

        chute(9, 1).amount(4);
        chute(9, 1).toggleExact();
        ItemContainer full = chest(9, 0);
        for (short i = 0; i < full.getCapacity(); i++) {
            full.setItemStackForSlot(i, new ItemStack(IRON, 1));
        }
        int max = new ItemStack(STICK, 1).getItem().getMaxStack();
        full.setItemStackForSlot((short) 0, new ItemStack(STICK, max - 3));
        chest(9, 2).addItemStack(new ItemStack(STICK, 4));
        chute(12, 1).amount(3);
        ItemPort supply = ItemLookup.find(world, x + 12, y + 2, z, DOWN);
        var restricted = KineticSettings.CODEC.decode(
            new org.bson.BsonDocument("CreativeCrateAlwaysActive", org.bson.BsonBoolean.FALSE), new ExtraInfo());
        test.expect(!SupplyCrate.enabled(world, restricted), "explicit server restrictions pause supply in an empty world");
        test.expect(SupplyCrate.enabled(world) && !supply.canInsert() && !supply.canExtract()
            && supply.insert(new ItemStack(STICK, 4), false) == 0, "default automation permits an empty world but still needs a configured crate");
    }

    private void paused() {
        chestSupport(0);
        Chute first = chute(0, 1);
        test.expect(first.powered() && "Paused".equals(Blocks.state(world, x, y + 1, z))
            && first.items().getQuantity() == 4 && count(0, 0, STICK) == 0
            && first.port(DOWN).extract(1, s -> true, false) == null && !first.port(UP).canInsert(),
            "a live signal stops the falling load and both external ports");
        test.expect(LeverInteraction.use(world, x + 1, y + 1, z), "resume the chute");
        test.expect(count(9, 2, STICK) == 4 && chute(9, 1).isEmpty(),
            "three spaces below cannot start an exact batch of four");
        chest(9, 0).clear();
    }

    private void shortBatch() {
        test.expect(count(0, 0, STICK) == 4 && count(0, 2, STICK) == 3 && chute(0, 1).isEmpty(),
            "the paused load arrives once and a short batch stays upstairs");
        chest(0, 2).addItemStack(new ItemStack(STICK, 2));
    }

    private void delivered() {
        test.expect(count(0, 0, STICK) == 8 && count(0, 2, STICK) == 1, "exactly four leave the source");
        chute(0, 1).toggleExact();
        test.expect(count(3, 0, STICK) == 7 && count(3, 3, IRON) == 3 && chute(3, 2).isEmpty(),
            "a filter below an ordinary chute leaves mismatches upstairs and receives the whole load in parts");
        test.expect(count(6, 0, STICK) == 23 && count(6, 3, STICK) == 4 && chute(6, 1).isEmpty(),
            "a larger batch through an ordinary chute arrives without loss or duplication");
        test.expect(count(9, 0, STICK) == 4 && count(9, 2, STICK) == 0, "making room restarts the exact batch");
    }

    private FeedPage page(PretendPlayer player, int h) {
        return FeedPage.open(player.ref(), BlockModule.getBlockEntity(world, x + 12, y + h, z));
    }

    /** Exercise both real pages and a retained port across a change of game mode. */
    void use(ScreenTests screens, PretendPlayer player, Runnable then) {
        player.keepUp(true);
        var ref = player.ref().getReference();
        var store = ref.getStore();
        GameMode before = store.getComponent(ref, Player.getComponentType()).getGameMode();
        if (before != GameMode.Creative) {
            Player.setGameMode(ref, GameMode.Creative, store);
        }
        ItemContainer bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        SupplyCrate crate = SupplyCrate.at(world, x + 12, y + 2, z);
        ItemPort side = ItemLookup.find(world, x + 12, y + 2, z, EAST);
        int lx = x + 12, ly = y + 3, lz = z - 1;
        test.expect(Blocks.place(world, lx, ly - 1, lz, FreightSystem.BLOCKS.get(Freight.PACKAGER), RotationTuple.NONE),
            "place a packager behind the crate");
        test.place(lx, ly, lz, FreightSystem.BLOCKS.get(Freight.LINK), UP);
        test.later(3, () -> {
            Freight.at(world, lx, ly, lz).cycleNetwork(89);
            bar.setItemStackForSlot((short) 1, new ItemStack(STICK, 11));
            FeedPage page = page(player, 1);
            screens.checkFeed("a smart chute", page, false);
            player.open(page);
        });
        test.later(6, () -> {
            player.click("Hotbar", 1, false);
            player.click("Limit");
            player.click("Plus");
        });
        test.later(9, () -> {
            test.expect(chute(12, 1).exact() && chute(12, 1).amount() == 4 && "4".equals(player.text("Amount"))
                && player.slots("Sample0").equals(List.of("1 " + STICK)), "the drawer sets the sample and exact count");
            player.click("Sample0", 0, true);
        });
        test.later(12, () -> {
            test.expect(chute(12, 1).sample() == null && bar.getItemStack((short) 1).getQuantity() == 11,
                "clearing the chute neither gives nor takes a sample");
            player.click("Hotbar", 1, true);
            player.click(BlockScreen.CLOSE);
        });
        test.later(15, () -> {
            FeedPage page = page(player, 2);
            screens.checkFeed("a creative supply crate", page, false);
            player.open(page);
        });
        test.later(18, () -> player.click("Hotbar", 1, false));
        test.later(21, () -> {
            SupplyCrate saved = SupplyCrate.CODEC.decode(SupplyCrate.CODEC.encode(crate, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.sample() != null && STICK.equals(saved.sample().getItemId())
                && saved.sample().getQuantity() == 1 && player.slots("Sample0").equals(List.of("1 " + STICK)),
                "the reusable supply saves just one example");
            test.expect(side.extract(0, s -> true, false) == null && side.extract(1, s -> false, true) == null,
                "the crate respects limits and requesting filters");
            for (Direction face : ALL) {
                ItemPort port = ItemLookup.find(world, x + 12, y + 2, z, face);
                ItemStack maximum = port.extract(Integer.MAX_VALUE, s -> true, true);
                ItemStack first = port.extract(3, s -> STICK.equals(s.getItemId()), false);
                ItemStack second = port.extract(3, s -> true, false);
                test.expect(maximum != null && maximum.getQuantity() == maximum.getItem().getMaxStack()
                    && first != null && first.getQuantity() == 3 && second != null && second.getQuantity() == 3,
                    "simulated and repeated real draws from " + face + " respect the item's stack limit");
            }
            test.expect(!side.canInsert() && side.insert(new ItemStack(STICK, 1), false) == 0
                && "Reject".equals(player.text("IntakeText")), "the default crate refuses incoming items");
            test.expect(!crate.listed() && "Local".equals(player.text("ListingText"))
                && Freight.at(world, lx, ly, lz).ledger(world, lx, ly, lz).isEmpty(), "a new supply stays local");
            player.click("Intake");
            player.click("Listing");
        });
        test.later(27, () -> {
            SupplyCrate saved = SupplyCrate.CODEC.decode(SupplyCrate.CODEC.encode(crate, new ExtraInfo()), new ExtraInfo());
            var iron = new ItemStack(IRON, 7);
            test.expect(saved.destroysInputs() && "Delete".equals(player.text("IntakeText"))
                && side.canInsertAll(List.of(iron, iron)), "explicit item disposal survives a save");
            for (Direction face : ALL) {
                ItemPort port = ItemLookup.find(world, x + 12, y + 2, z, face);
                test.expect(port.canInsert() && port.insert(iron, true) == 7 && port.insert(iron, false) == 7
                    && STICK.equals(crate.sample().getItemId()), "disposal leaves the selected supply intact on " + face);
            }
        });
        test.later(33, () -> {
            var link = Freight.at(world, lx, ly, lz);
            var saved = SupplyCrate.CODEC.decode(SupplyCrate.CODEC.encode(crate, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.listed() && "Listed".equals(player.text("ListingText"))
                && link.ledger(world, lx, ly, lz).equals(List.of(new Freight.Stock(STICK, Integer.MAX_VALUE))),
                "the listed example appears in the ledger as unlimited");
            var who = player.ref().getUuid();
            int amount = new ItemStack(STICK, 1).getItem().getMaxStack() + 3;
            var result = link.dispatch(world, lx, ly, lz, who, "Tool Shed", List.of(new ItemStack(STICK, amount)), false);
            var parts = Freight.at(world, lx, ly - 1, lz).contents().stream().flatMap(p -> Parcel.contents(p).stream()).toList();
            test.expect(result.count() == amount && parts.size() == 2 && parts.stream().allMatch(s -> STICK.equals(s.getItemId()))
                && parts.stream().mapToInt(ItemStack::getQuantity).sum() == amount
                && link.offers(world, lx, ly, lz, who).stream().anyMatch(o -> o.count() == Integer.MAX_VALUE),
                "only the two requested stacks ship and stock stays infinite (" + result + ")");
        });
        test.later(52, () -> {
            int delivered = count(12, 0, STICK);
            test.expect(delivered >= 8 && delivered % 4 == 0 && !player.seen().contains("#TopIdle"),
                "the supply feeds repeated exact batches into a real chest and its header moves (" + delivered + ")");
            player.ref().setLanguage("es-ES");
            player.click("Sample0", 0, false);
        });
        test.later(55, () -> {
            test.expect("Eliminar".equals(player.text("IntakeText")) && "En lista".equals(player.text("ListingText"))
                && player.text("Status").contains("Elimina todas las entradas"),
                "the active viewer sees the disposal warning and both supply options in their language");
            player.ref().setLanguage("en-US");
            test.expect(!side.canExtract() && side.insert(new ItemStack(IRON, 3), false) == 3
                && crate.sample() == null && bar.getItemStack((short) 1).getQuantity() == 11,
                "clearing the crate stops even cached ports without paying out a sample");
            player.click("Hotbar", 1, false);
        });
        test.later(58, () -> {
            test.expect(side.canExtract(), "the crate can be set up again");
            var at = new Vector3i(x + 12, y + 2, z);
            var board = ControlNotes.copy(world, at, new ItemStack(WorkshopKit.CLIPBOARD));
            crate.configure(world, player.ref(), new ItemStack(IRON));
            crate.toggleInputs(world, player.ref());
            crate.toggleListing(world, player.ref());
            var other = ControlNotes.copy(world, at, new ItemStack(WorkshopKit.CLIPBOARD));
            test.expect(board != null && ControlNotes.drawing(world, at).isEmpty() && !ControlNotes.paste(world, at, board)
                && !crate.listed() && !crate.destroysInputs() && IRON.equals(crate.sample().getItemId())
                && ControlNotes.paste(world, at, board, player.ref()) && crate.listed() && crate.destroysInputs()
                && STICK.equals(crate.sample().getItemId()), "only an active Creative editor can paste supply, intake and listing");
            Player.setGameMode(ref, GameMode.Adventure, store);
            test.expect(other != null && !ControlNotes.paste(world, at, other, player.ref()),
                "a saved crate preset cannot carry Creative permission to Adventure");
            crate.configure(world, player.ref(), new ItemStack(IRON, 1));
            crate.toggleInputs(world, player.ref());
            crate.toggleListing(world, player.ref());
            test.expect(crate.listed() && Freight.at(world, lx, ly, lz).ledger(world, lx, ly, lz)
                    .equals(List.of(new Freight.Stock(STICK, Integer.MAX_VALUE))),
                "a configured supply remains listed for stock requests in Adventure");
            test.expect(crate.destroysInputs() && side.canInsert() && side.insert(new ItemStack(IRON, 1), false) == 1,
                "the configured sink keeps working without letting Adventure players change its setting");
            test.expect(page(player, 2) == null && STICK.equals(crate.sample().getItemId())
                && side.canExtract() && new ItemStack(STICK, 4).equals(side.extract(4, s -> true, false)),
                "leaving Creative locks the drawer and editing while the chosen supply keeps flowing");
        });
        test.later(62, () -> {
            test.expect(!player.hasPage(), "the supply drawer shuts on leaving Creative");
            test.place(lx, ly, lz, "air", UP);
            test.place(lx, ly - 1, lz, "air", UP);
            put(12, 2, "air");
            bar.clear();
            if (before == GameMode.Creative) {
                Player.setGameMode(ref, before, store);
            }
            then.run();
        });
    }
}
