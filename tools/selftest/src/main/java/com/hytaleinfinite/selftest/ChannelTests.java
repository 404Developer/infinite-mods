package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.ReturnTrip;
import com.hytaleinfinite.stowage.SharedPage;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.stowage.StoreKind;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

final class ChannelTests {
    static final String SHORE = "Stowage_Shore";
    private static final String CU = "Ingredient_Bar_Copper";
    static final long LEFT = pack(2071,195,2073), HUB = pack(2072,195,2073), RIGHT = pack(2073,195,2073),
        ONE = pack(2054,195,2074), TWO = pack(2056,195,2074), OTHER = pack(2058,195,2074),
        BAG = pack(2063,195,2074), ALSO = pack(2065,195,2074);
    private final World world;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar, pockets;
    private CompletableFuture<World> shore;
    private CompletableFuture<Boolean> moved;
    private ItemStack shell;
    private int crossing, ready;
    private ItemPort stale;

    ChannelTests(World world, PretendPlayer a, PretendPlayer b, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.check = check;
    }
    private void test(boolean ok, String text) { check.accept(ok, "Channels / " + text); }
    private void place(long p, String id) {
        test(Blocks.place(world, x(p), y(p)-1, z(p), "Rock_Stone", Direction.UP)
            && Blocks.place(world, x(p), y(p), z(p), id, Direction.UP), "Place " + id);
    }
    private ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), Direction.UP); }
    private int count(long p) {
        var stock = port(p).extract(25, s -> CU.equals(s.getItemId()), true);
        return ItemStack.isEmpty(stock) ? 0 : stock.getQuantity();
    }
    private void hold(ItemStack item) { bar.setItemStackForSlot((short) 0, item, false); }
    private void open(PretendPlayer user, long p) {
        user.stand(x(p)+.5, y(p), z(p)+2.5);
        var page = SharedPage.open(world, user.ref(), new Vector3i(x(p), y(p), z(p)));
        test(page != null, "Open shared panel at " + p);
        user.open(page);
    }
    private void notice(String expected) {
        test(a.text("Notice").contains(expected), expected + " / " + a.text("Notice"));
    }
    private ItemStack drop(long p) {
        var drops = new ArrayList<ItemStack>();
        test(ScatterOnBreak.collect(world, p, () -> Blocks.place(world, x(p), y(p), z(p), "air", Direction.UP),
            drops::add) && drops.size() == 1, "One endpoint shell");
        return drops.getFirst();
    }
    private static ItemContainer hand(PretendPlayer player) {
        var ref = player.ref().getReference();
        Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, ref, ref.getStore());
        return hotbar.getInventory();
    }

    private void start() {
        var ref = a.ref().getReference();
        bar = hand(a);
        bar.clear();
        pockets = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        pockets.clear();
        hold(new ItemStack(NetworkTool.KEY));
        place(LEFT, Cabinet.CHEST);
        place(HUB, Cabinet.CONTROLLER);
        place(RIGHT, Cabinet.CHEST);
        place(ONE, StoreKind.ECHO);
        place(TWO, StoreKind.ECHO);
        place(OTHER, StoreKind.ECHO);
        place(BAG, Pack.IRON);
        place(ALSO, Pack.IRON);
        test(!port(ONE).canInsert(), "Unbound Echo has no hidden inventory");
        test(port(LEFT).insert(new ItemStack(CU), false) == 1, "Load first store");
        open(a, LEFT);
    }

    private void trip() {
        a.stand(x(HUB)+.5, y(HUB), z(HUB)+2.5);
        var tag = new ReturnTrip.Slot(bar, (short) 0);
        var bag = new ReturnTrip.Slot(bar, (short) 1);
        hold(new ItemStack(Pack.TAG));
        var blank = new ItemStack(Pack.IRON);
        var pack = Pack.read(blank);
        test(pack.fit(new ItemStack(Pack.DEPOSIT)) && pack.fit(new ItemStack(Pack.RESTOCK)) && pack.target(new ItemStack(CU), 2),
            "Configure both fittings");
        pack.items().setItemStackForSlot((short) 0, new ItemStack(CU, 8), false);
        bar.setItemStackForSlot(bag.index(), pack.write(blank), false);
        var actor = a.ref().getUuid();
        test(ReturnTrip.bind(world, HUB, actor, tag), "Bind at the controller");
        var quote = ReturnTrip.preview(world, HUB, actor, bag, tag, ReturnTrip.Mode.BOTH);
        test(quote.stowed() == 6 && count(LEFT) == 8, "Keep requested supplies before stowing");
        var source = port(RIGHT).stockSources().getFirst();
        test(source.extractStock(new ItemStack(CU), 2, false) == 2 && !quote.current() && !quote.confirm()
            && source.extractStock(new ItemStack(CU), 1, true) == 1, "Competing bulk pull invalidates the quote and renews a live view");
        var fresh = ReturnTrip.preview(world, HUB, actor, bag, tag, ReturnTrip.Mode.BOTH);
        test(fresh.confirm() && !fresh.confirm() && count(RIGHT) == 12 && count(LEFT) == 12
            && Pack.read(bag.get()).items().getItemStack((short) 0).getQuantity() == 2, "Exactly one transfer to the shared tray");
    }

    private void cross(World to) {
        var ref = b.ref().getReference();
        var store = ref.getStore();
        var facing = store.getComponent(ref, TransformComponent.getComponentType()).getRotation();
        b.nextWorld();
        store.putComponent(ref, Teleport.getComponentType(),
            Teleport.createForPlayer(to, new Vector3d(x(TWO)+.5, y(TWO), z(TWO)+2.5), facing));
    }
    private void arrival(int step) {
        if (crossing == 0 || crossing == 4) return;
        var peer = shore.getNow(null);
        if (crossing == 1 && b.arrived(peer.getWorldConfig().getUuid())) {
            ready = step+14;
            crossing = 2;
        }
        if (crossing == 2 && step >= ready) {
            moved = CompletableFuture.supplyAsync(() -> {
                hand(b);
                boolean ok = b.place(shell, new Vector3i(x(TWO), y(TWO), z(TWO)), RotationTuple.NONE);
                var port = ItemLookup.find(peer, x(TWO), y(TWO), z(TWO), Direction.UP);
                boolean changed = ok && port != null && port.insert(new ItemStack(CU, 3), false) == 3;
                cross(world);
                return changed;
            }, peer);
            crossing = 3;
        }
        if (crossing == 3 && moved.isDone() && b.arrived(world.getWorldConfig().getUuid())) {
            test(moved.getNow(false) && count(ONE) == 10, "Re-place a loaded Echo view in another world and write back once");
            crossing = 4;
        }
    }

    @SuppressWarnings("deprecation")
    void play(int step) {
        arrival(step);
        switch (step) {
            case 3 -> shore = Universe.get().addWorld(SHORE, "Void", null).thenCompose(peer ->
                PeerWorld.prepare(peer, x(TWO), y(TWO), z(TWO), () ->
                    Blocks.place(peer, x(TWO), y(TWO)-1, z(TWO), "Rock_Stone", Direction.UP)
                    && Blocks.place(peer, x(TWO), y(TWO)-1, z(TWO)+2, "Rock_Stone", Direction.UP))
                    .thenApply(ok -> ok ? peer : null));
            case 310 -> start();
            case 315, 325, 410, 510 -> a.click("Create");
            case 320 -> {
                notice("Empty");
                test(count(LEFT) == 1 && port(LEFT).extract(1, item -> true, false) != null, "Reject a loaded primary");
            }
            case 330, 415, 515 -> { notice("Primary"); a.click("Copy"); }
            case 335, 420, 520 -> { notice("Code saved"); a.dismiss(); }
            case 340 -> {
                pockets.setItemStackForSlot((short) 0, new ItemStack(CU, 8), false);
                open(a, RIGHT);
            }
            case 345, 445, 530 -> a.click("Join");
            case 350 -> {
                notice("Joined");
                test(port(HUB).stockSources().size() == 1 && port(LEFT).storageKey(LEFT).equals(port(RIGHT).storageKey(RIGHT)),
                    "One stock member through both chests");
            }
            case 355 -> a.click("Pockets", 0, false);
            case 360 -> {
                test(count(LEFT) == 8 && ItemStack.isEmpty(pockets.getItemStack((short) 0)), "Move through the shared screen / " + a.text("Notice") + " / " + count(LEFT));
                a.click("Leave");
            }
            case 365 -> { notice("Empty the channel"); a.dismiss(); }
            case 370 -> trip();
            case 375 -> {
                var before = port(HUB).stockSources().getFirst();
                var snapshot = StockView.read(world, HUB, null, null);
                test(snapshot.members().size() == 1 && snapshot.members().getFirst().stock().getFirst().quantity() == 12,
                    "Quantitative report uses the channel identity");
                var removed = drop(LEFT);
                test(Packed.read(removed).contents().isEmpty() && count(RIGHT) == 12 && !before.canExtract(),
                    "Deleting primary leaves the balance and invalidates its old route");
            }
            case 405 -> { hold(new ItemStack(NetworkTool.LINK)); open(a, ONE); }
            case 425 -> {
                hand(b).setItemStackForSlot((short) 0, bar.getItemStack((short) 0), false);
                open(b, OTHER);
            }
            case 430 -> b.click("Join");
            case 435 -> {
                test(b.text("Notice").contains("private") && !port(OTHER).canInsert(), "Reject another owner's copied code");
                b.dismiss();
            }
            case 440 -> open(a, TWO);
            case 450 -> {
                notice("Joined");
                stale = port(TWO);
                test(stale.insert(new ItemStack(CU, 7), false) == 7 && count(ONE) == 7
                    && port(ONE).previewInsertFrom(stale, new ItemStack(CU)) == 0, "One Echo balance and no self-transfer");
                a.dismiss();
            }
            case 455 -> {
                shell = drop(TWO);
                test(Packed.read(shell).contents().isEmpty() && count(ONE) == 7 && !stale.canInsert(), "Break only the Echo shell");
                var peer = shore.getNow(null);
                test(peer != null, "Second world loaded on its own thread");
                cross(peer);
                crossing = 1;
            }
            case 505 -> { hold(new ItemStack(NetworkTool.KEY)); open(a, BAG); }
            case 525 -> open(a, ALSO);
            case 535 -> {
                notice("Joined");
                var input = port(ALSO);
                var key = ParcelHandlers.identity(world, BAG);
                test(input.insert(new ItemStack(CU, 13), false) == 13 && count(BAG) == 13
                    && port(BAG).previewInsertFrom(input, new ItemStack(CU)) == 0, "Shared packs have one quantity and no feedback");
                test(key != null && key == ParcelHandlers.identity(world, ALSO), "Both pack views retain one live parcel key");
                var copper = new ItemStack(CU);
                var peer = port(BAG);
                test(input.extract(1,held -> copper.equals(peer.extract(1,copper::isStackableWith,false)),false)==null
                    && count(BAG)==12 && count(ALSO)==12 && input.insert(copper,false)==1 && count(BAG)==13,
                    "A competing withdrawal during a predicate invalidates only the older trial");
                stale = input;
                a.dismiss();
            }
            case 540 -> {
                var carried = drop(ALSO);
                test(Pack.read(carried) == null && count(BAG) == 13, "Do not expose a second ordinary bag");
                test(stale.stockSources().isEmpty() && stale.stockInputs(new ItemStack(CU)).isEmpty()
                    && stale.extract(1,s -> true,false)==null && stale.insert(new ItemStack(CU),false)==0,
                    "The removed shared pack advertises no inputs or stock");
                hold(carried);
                var page = SharedPage.carried(world, a.ref());
                test(page instanceof SharedPage, "Open a carried shared pack");
                a.open(page);
            }
            case 545 -> a.click("Cargo", 0, true);
            case 550 -> {
                test(count(BAG) == 12 && pockets.getItemStack((short) 0).getQuantity() == 1,
                    "One item from a carried view debits the placed view");
                a.dismiss();
            }
            case 555 -> {
                test(PretendPlayer.placeHeld(a.ref().getReference(), new Vector3i(x(ALSO), y(ALSO), z(ALSO)), RotationTuple.NONE)
                    && count(ALSO) == 12, "Re-place a pack without copying cargo");
            }
            case 795 -> test(crossing == 4, "Witness returned from Echo world");
        }
    }

    void verify() {
        test(count(RIGHT) == 12 && count(HUB) == 12 && Cabinet.at(world, LEFT) == null, "A surviving view reopens after restart");
        test(count(ONE) == 10, "Cross-world Echo balance survives restart");
        test(ParcelHandlers.identity(world, BAG) != null && ParcelHandlers.identity(world, BAG) == ParcelHandlers.identity(world, ALSO),
            "One shared pack parcel identity after reload");
        test(count(BAG) == 12 && count(ALSO) == 12 && port(ALSO).storageKey(ALSO).equals(port(BAG).storageKey(BAG)),
            "Both pack identities retain one balance");
    }
}
