package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import com.hytaleinfinite.stowage.TrunkPage;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Second workbench. Exercise normal page input, native placement and actual removal observers. */
final class StoreTests {
    private static final long LEFT = pack(2066, 202, 2053), RIGHT = offset(LEFT, Direction.EAST);
    private static final long BARREL = offset(LEFT, 2, 0, 0), BOX = offset(LEFT, 3, 0, 0);
    private static final long MOVED = offset(LEFT, 4, 0, 0), CASE = offset(LEFT, 5, 0, 0);
    private static final long AGAIN = offset(LEFT, 6, 0, 0), FOUR = offset(LEFT, 6, 0, 1);
    private static final String ORE = "Ore_Copper", TORCH = "Furniture_Crude_Torch", TRUNK = "Stowage_Iron_Travel_Trunk";
    private final World world;
    private final PretendPlayer a, b;
    private final boolean family;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar, pockets;
    private UUID left, right, before;
    private ItemPort stale;
    private static final long DENSE = offset(AGAIN, Direction.EAST);
    private ItemStack transit;
    private MachinePermissions.Registration veto;

    StoreTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.family = family;
        this.check = check;
    }

    private void test(boolean condition, String reason) { check.accept(condition, reason); }
    private Cabinet at(long pos) { return Cabinet.at(world, pos); }
    private void put(long pos, String id) {
        test(Blocks.place(world, x(pos), y(pos), z(pos), id, Direction.UP), "Place " + id);
    }
    private ItemPort port(long pos) { return ItemLookup.find(world, x(pos), y(pos), z(pos), Direction.SOUTH); }
    private StorePage page(PretendPlayer who, long pos) {
        return StorePage.open(who.ref(), BlockModule.getBlockEntity(world, x(pos), y(pos), z(pos)));
    }
    private void open(PretendPlayer who, long pos) {
        var page = page(who, pos);
        test(page != null, "Expected a usable page at " + pos);
        who.open(page);
    }
    private void give(ItemStack held) { bar.setItemStackForSlot((short) 0, held, false); }
    private ItemStack held() { return bar.getItemStack((short) 0); }
    private void place(long pos) {
        var entity = a.ref().getReference();
        test(PretendPlayer.placeHeld(entity, new Vector3i(x(pos), y(pos), z(pos)), RotationTuple.NONE),
            "Native placement at " + pos);
    }
    private List<ItemStack> collect(long pos) {
        var drops = new ArrayList<ItemStack>();
        test(ScatterOnBreak.collect(world, pos, () -> Blocks.place(world, x(pos), y(pos), z(pos), "air", Direction.UP),
            drops::add), "Remove with real break observer");
        return drops;
    }

    private void catalogue(boolean create) {
        int index = 0;
        for (var id : StoreKind.blocks()) {
            long p = pack(2049 + index % 8, 202, 2070 + index / 8);
            index++;
            var spec = StoreKind.of(id);
            boolean ordinary = !spec.armoury() && !spec.compact();
            if (create) {
                put(offset(p, Direction.DOWN), "Rock_Stone");
                put(p, id);
                if (!at(p).controller()) test(port(p).insert(new ItemStack(ORE, 3), false) == (ordinary ? 3 : 0),
                    "Live input " + id);
            }
            test(at(p) != null && at(p).spec() == spec && at(p).slots() == spec.capacity(), "Physical tray " + id);
            if (!at(p).controller() && ordinary) {
                test(port(p).extract(1, s -> ORE.equals(s.getItemId()), true) != null && at(p).count(0) == 3,
                    "Live preview preserves " + id);
            }
        }
    }

    private void build() {
        catalogue(true);
        var entity = a.ref().getReference();
        Player.setGameMode(entity, GameMode.Adventure, entity.getStore());
        var hotbar = entity.getStore().getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, entity, entity.getStore());
        bar = hotbar.getInventory();
        pockets = entity.getStore().getComponent(entity, InventoryComponent.Storage.getComponentType()).getInventory();
        a.stand(x(LEFT) + 2.5, y(LEFT), z(LEFT) + 2.5);
        b.stand(x(LEFT) + .5, y(LEFT), z(LEFT) + 2.5);
        for (long pos : List.of(LEFT, RIGHT, BARREL, BOX, MOVED, CASE, AGAIN, FOUR)) put(offset(pos, Direction.DOWN), "Rock_Stone");
        put(LEFT, Cabinet.CHEST);
        put(RIGHT, Cabinet.CHEST);
        put(BARREL, "Stowage_Copper_Barrel");
        put(BOX, "Stowage_Field_Limited_Barrel_3");
        put(FOUR, "Stowage_Drawer_4");
        give(new ItemStack(StoreKind.kit("Cobalt")));
        left = at(LEFT).id();
        right = at(RIGHT).id();
        test(port(LEFT).insert(new ItemStack(ORE, 7), false) == 7 && port(RIGHT).insert(new ItemStack(TORCH, 9), false) == 9,
            "Seed halves separately");
        put(offset(LEFT, Direction.UP), "Rock_Stone");
        put(offset(BARREL, Direction.UP), "Rock_Stone");
        test(page(a, LEFT) == null && page(a, BARREL) != null, "Chests need lid clearance, barrels do not");
        put(offset(LEFT, Direction.UP), "air");
        open(a, LEFT);
    }

    void play(int step) {
        switch (step) {
            case 0 -> build();
            case 5 -> a.click("Controls");
            case 10 -> a.type("Draft", "West stores");
            case 15 -> a.click("Rename");
            case 20 -> a.click("Pair");
            case 25 -> {
                test(at(LEFT).name().equals("West stores") && right.equals(at(LEFT).partner()) && left.equals(at(RIGHT).partner()),
                    "Joined named chests / " + a.text("Notice"));
                test(port(LEFT).storageKey(LEFT).equals(port(RIGHT).storageKey(RIGHT)) && port(RIGHT).stockSources().size() == 2
                    && port(LEFT).previewInsertFrom(port(RIGHT), new ItemStack(ORE)) == 0,
                    "Both faces share two physical stock sources, no loops");
                test(port(RIGHT).insert(new ItemStack(ORE), false) == 1 && at(LEFT).count(0) == 8,
                    "Matching insert through other half");
                open(b, RIGHT);
                a.click("Upgrade");
            }
            case 30 -> {
                test(at(LEFT).slots() == 27 && held().getQuantity() == 1, "One kit cannot upgrade a pair");
                give(new ItemStack(StoreKind.kit("Cobalt"), 2));
                veto = MachinePermissions.register(c -> c.x() == x(RIGHT) && c.z() == z(RIGHT)
                    && c.kind() == MachinePermissions.Kind.BREAK ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                a.click("Upgrade");
            }
            case 35 -> {
                veto.close();
                test(at(LEFT).slots() == 27 && held().getQuantity() == 2, "Other half veto leaves both unchanged");
                a.click("Upgrade");
            }
            case 40 -> {
                test(at(LEFT).slots() == 108 && at(RIGHT).slots() == 108 && left.equals(at(LEFT).id())
                    && right.equals(at(RIGHT).id()) && ItemStack.isEmpty(held()), "Upgrade both loaded halves / " + a.text("Notice"));
                test(Blocks.withoutState(Blocks.type(world, x(LEFT), y(LEFT), z(LEFT))).getId().equals("Stowage_Cobalt_Chest")
                    && a.hasPage() && b.hasPage(), "Changed physical block with two viewers");
                a.click("Half");
                b.click("Controls");
            }
            case 43 -> b.type("Find","ore_copper");
            case 45 -> {
                test(a.text("Shelf").contains("Other half"), "Select opposite tray");
                a.click("Next");
            }
            case 49 -> test(b.text("Shelf").contains("1 slot") && b.slots("Cargo").contains("8 " + ORE),
                "One search reaches paid stock in the opposite chest");
            case 50 -> a.click("Next");
            case 55 -> a.click("Next");
            case 57 -> {
                test(a.text("Shelf").contains("4 of 8"), "Last page of the selected Cobalt tray");
                a.click("Next");
            }
            case 60 -> {
                test(a.text("Shelf").contains("5 of 8") && a.slots("Cargo").getFirst().equals("8 " + ORE),
                    "One continuous grid across both Cobalt trays");
                a.click("Pair");
            }
            case 65 -> {
                test(at(LEFT).partner() == null && at(RIGHT).partner() == null && at(LEFT).count(0) == 8
                    && at(RIGHT).count(0) == 9 && at(LEFT).name().equals("West stores"), "Split retains stock and name");
                a.click("Pair");
                b.dismiss();
            }
            case 68 -> a.dismiss();
            case 70 -> {
                test(port(LEFT).stockSources().size() == 2
                    && ParcelHandlers.identity(world, LEFT) == ParcelHandlers.identity(world, RIGHT), "Rejoin");
                open(a, BARREL);
            }
            case 75 -> a.click("Controls");
            case 80 -> {
                test(a.hasPage() && a.text("SideTitle").equals("Store controls"), "Open barrel controls / " + a.text("SideTitle"));
                a.click("Rotate");
            }
            case 82 -> a.click("Timber");
            case 85 -> {
                test(Direction.UP.toWorld(Blocks.rotation(world, x(BARREL), y(BARREL), z(BARREL))) == Direction.NORTH,
                    "Turn barrel on its side / " + a.text("Notice"));
                a.click("Flow");
            }
            case 88 -> a.click("Profile");
            case 90 -> {
                var north = ItemLookup.find(world, x(BARREL), y(BARREL), z(BARREL), Direction.NORTH);
                test(north != null && !north.canInsert() && north.canExtract() && north.insert(new ItemStack(ORE), false) == 0
                    && port(BARREL).insert(new ItemStack(ORE), false) == 1, "Independent output-only face");
                a.dismiss();
                give(new ItemStack(StoreKind.kit("Adamantite")));
                bar.setItemStackForSlot((short) 5, new ItemStack(ORE, 7), false);
            }
            case 92 -> open(a, BOX);
            case 95 -> a.click("Front2");
            case 100 -> a.click("Belt", 5, false);
            case 105 -> a.click("Lock");
            case 110 -> a.click("Display");
            case 112 -> a.click("Readout");
            case 115 -> a.click("Cargo", 0, true);
            case 120 -> {
                test(at(BOX).count(2) == 6 && at(BOX).count(0) == 0 && at(BOX).locked(2) && at(BOX).hidden(2),
                    "Select, lock, hide and take one from bottom front / " + a.text("Notice"));
                test(port(BOX).insert(new ItemStack(ORE, 2), false) == 2 && at(BOX).count(2) == 8,
                    "Locked front wins over empty fronts");
                test(port(BOX).insert(new ItemStack(TORCH, 9), false) == 9 && at(BOX).count(0) == 9,
                    "Other material opens first free compartment");
            }
            case 125 -> a.click("Upgrade");
            case 130 -> {
                test(at(BOX).slots() == 150 && at(BOX).count(2) == 8 && at(BOX).count(0) == 9 && at(BOX).locked(2),
                    "Skipped kit preserves each compartment / " + a.text("Notice"));
                stale = port(BOX);
                before = at(BOX).id();
                give(new ItemStack(Packed.TAPE));
                a.click("PackStore");
            }
            case 135 -> {
                test(at(BOX) == null && !stale.canInsert() && ItemStack.isEmpty(held()), "Packing retires the old port / " + a.text("Notice"));
                var slots = Containers.stacks(pockets).stream().filter(s -> Packed.read(s) != null).toList();
                test(slots.size() == 1 && !port(BARREL).canInsertAll(slots), "One sealed shell, no reverse nesting");
                var shell = slots.getFirst();
                if (family) test(!new CarryCase().takes(shell), "Carry Case rejects a taped block");
                test(pockets.removeItemStack(shell).succeeded(), "Take paid packed shell");
                give(shell);
                place(MOVED);
            }
            case 140 -> {
                test(ItemStack.isEmpty(held()) && !before.equals(at(MOVED).id()) && at(MOVED).locked(2)
                    && at(MOVED).count(2) == 8 && at(MOVED).count(0) == 9, "Paid unpack assigns fresh identity and restores fronts");
                a.stand(x(CASE) + .5, y(CASE), z(CASE) + 2.5);
                give(new ItemStack(TRUNK));
                bar.setItemStackForSlot((short) 6, new ItemStack(TORCH, 11), false);
                a.open(TrunkPage.open(world, a.ref()));
            }
            case 145 -> a.click("Belt", 6, false);
            case 150 -> a.click("Cargo", 0, true);
            case 155 -> {
                test(Packed.read(held()).count(0) == 10 && ItemStack.isEmpty(bar.getItemStack((short) 6)),
                    "Stash a stack and withdraw one while carried / " + a.text("Notice"));
                a.dismiss();
                place(CASE);
            }
            case 160 -> {
                test(at(CASE).count(0) == 10 && port(CASE).insert(new ItemStack(ORE, 3), false) == 3
                    && port(CASE).insert(new ItemStack(TRUNK), true) == 0, "Pipe into placed trunk, reject another trunk");
                before = at(CASE).id();
                var drops = collect(CASE);
                test(drops.size() == 1 && Packed.read(drops.getFirst()).count(0) == 13, "Exactly one packed trunk on break");
                transit = drops.getFirst();
                test(port(MOVED).insert(transit, false) == 0, "No packed trunk nesting");
                if (family) test(!new CarryCase().takes(transit), "Carry Case rejects Travel Trunks");
                give(transit);
                place(AGAIN);
            }
            case 165 -> {
                test(!before.equals(at(AGAIN).id()) && at(AGAIN).count(0) == 13 && ItemStack.isEmpty(held()),
                    "Trunk relands with exact contents and new identity");
                open(a, FOUR);
                give(new ItemStack(ORE));
            }
            case 170 -> a.click("Front3");
            case 175 -> a.click("Lock");
            case 180 -> {
                test(at(FOUR).locked(3) && !at(FOUR).locked(0) && at(FOUR).count(3) == 0, "Empty fourth drawer lock");
                a.dismiss();
                test(port(FOUR).insert(new ItemStack(ORE, 3), false) == 3 && at(FOUR).count(3) == 3, "Fill fourth drawer first");
                verify(false);
            }
            case 183 -> {
                a.stand(x(BARREL) + .5, y(BARREL), z(BARREL) + 2.5);
                test(port(BARREL).insert(new ItemStack(TORCH, 3), false) == 3, "Add second search variant");
                open(a, BARREL);
            }
            case 186 -> a.click("Controls");
            case 189 -> a.type("Find", "Crude Torch");
            case 192 -> {
                test(a.text("Shelf").contains("Search") && a.text("Shelf").contains("1 slot"), "Filter barrel tray / " + a.text("Shelf"));
                a.click("Cargo", 0, false);
            }
            case 195 -> {
                test(at(BARREL).count(0) == 1 && at(BARREL).contents().getFirst().getItemId().equals(ORE),
                    "Filtered withdrawal maps to the actual second slot");
                a.dismiss();
                edgeCases();
            }
        }
    }

    private void edgeCases() {
        put(offset(DENSE, Direction.DOWN), "Rock_Stone");
        put(DENSE, "Stowage_Iron_Barrel");
        var port = port(DENSE);
        var stack = new ItemStack(ORE);
        int limit = stack.getItem().getMaxStack();
        for (int i = 0; i < 28; i++) test(port.insert(stack.withQuantity(limit), false) == limit, "Seed dense drop");
        var drops = collect(DENSE);
        test(drops.size() == 1 && Packed.read(drops.getFirst()).count(0) == 28 * limit, "Twenty-eight stacks travel as one");
        var actor = a.ref().getReference();
        a.stand(x(DENSE) + .5, y(DENSE), z(DENSE) + 2.5);
        Player.setGameMode(actor, GameMode.Creative, actor.getStore());
        try {
            give(drops.getFirst());
            place(DENSE);
            test(at(DENSE).count(0) == 28 * limit && new ItemStack("Stowage_Iron_Barrel").equals(held()),
                "Creative places once and keeps only an empty shell");
        } finally {
            Player.setGameMode(actor, GameMode.Adventure, actor.getStore());
        }
        test(!port.canExtract() && port(DENSE).extract(1, item -> true, false).equals(stack),
            "A replaced dense store never revives its old port");
        put(BOX, Cabinet.DRAWER);
        test(Cabinet.toggleLock(world, BOX, a.ref().getUuid(), stack), "Mark an empty drawer");
        var original = at(BOX).id();
        var old = port(BOX);
        var marked = collect(BOX);
        var empty = Packed.read(marked.getFirst());
        test(marked.size() == 1 && empty != null && empty.locked() && empty.count(0) == 0
            && empty.contents().isEmpty() && stack.equals(empty.sample()), "Remember the lock without paying out a sample");
        a.stand(x(BOX) + .5, y(BOX), z(BOX) + 2.5);
        give(marked.getFirst());
        place(BOX);
        test(at(BOX).locked() && at(BOX).count(0) == 0 && !original.equals(at(BOX).id())
            && !old.canExtract() && ItemStack.isEmpty(held()), "One fresh empty drawer on paid placement");
    }

    void verify() { verify(true); }

    private void verify(boolean reloaded) {
        catalogue(false);
        test(Blocks.state(world, x(LEFT), y(LEFT), z(LEFT)).equals("JoinEast")
            && Blocks.state(world, x(RIGHT), y(RIGHT), z(RIGHT)).equals("JoinWest"), "Visible chest union");
        test(at(LEFT).partner().equals(at(RIGHT).id()) && at(LEFT).id().equals(at(RIGHT).partner())
            && at(LEFT).slots() == 108 && at(LEFT).name().equals("West stores")
            && at(LEFT).count(0) == 8 && at(RIGHT).count(0) == 9, "Persistent joined chests");
        var view = StockView.read(world, RIGHT, Direction.EAST, null);
        test(view.members().size() == 2 && view.members().stream().mapToInt(StockView.Member::slots).sum() == 216,
            "Stock bus sees both trays once");
        test(Direction.UP.toWorld(Blocks.rotation(world, x(BARREL), y(BARREL), z(BARREL))) == Direction.NORTH
            && at(BARREL).closed(Direction.NORTH) == 1 && at(BARREL).count(0) == 1, "Remember barrel orientation and port mode");
        test(at(BARREL).style() == 3 && Blocks.state(world, x(BARREL), y(BARREL), z(BARREL)).equals("CedarFlat"),
            "Remember cedar flat top / " + Blocks.state(world, x(BARREL), y(BARREL), z(BARREL)));
        test(!at(MOVED).showAmount(2) && at(MOVED).showFill(2) && at(MOVED).showAmount(0), "Per-front readout survives packing");
        test(at(MOVED).slots() == 150 && at(MOVED).locked(2) && at(MOVED).hidden(2) && at(MOVED).count(2) == 8
            && at(MOVED).count(1) == 0 && at(MOVED).count(0) == 9 && (reloaded ? at(BOX).locked() && at(BOX).count(0) == 0
            && new ItemStack(ORE).equals(at(BOX).sample()) : at(BOX) == null), "Packed compartments and empty lock persist");
        test(at(AGAIN).count(0) == 13 && at(CASE) == null, "No duplicate trunk left behind");
        test(at(FOUR).locked(3) && at(FOUR).count(3) == 3 && at(FOUR).count(0) == 0, "Isolated drawer contents persist");
    }
}
