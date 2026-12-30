package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.StorePage;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.SharedPage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Isolated, supported wall. Exercise the same linking buttons and live ports as players and machines. */
final class NetworkTests {
    private Cabinet oldBinding;
    private static final int Y = 195;
    private static final long HUB = p(2060, 2060), SECOND = p(2067, 2065), FIRST = p(2061, 2060),
        BRIDGE = p(2062, 2060), GAP = p(2063, 2060), LAST = p(2064, 2060), TAIL = p(2065, 2060),
        GROUP = p(2053, 2053), REMOTE = p(2054, 2053), DRAWER = p(2064, 2064), FAR = p(2069, 2064),
        FLUID = p(2065, 2064), INPUT = p(2054, 2066), OUTPUT = p(2056, 2066), IO = p(2058, 2066),
        ACCESS = p(2060, 2066), EXTRA = p(2062, 2066), STRAY = p(2054, 2067),
        ORPHAN = p(2070, 2068), LEAF = p(2067, 2066);
    private static final String CU = "Ingredient_Bar_Copper", FE = "Ingredient_Bar_Iron";
    private final World world;
    private final PretendPlayer a, b;
    private ItemPort north;
    private FluidPort northTank;
    private ItemStack reserved;
    private final NetworkFamilyTests devices;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar, pockets;
    private MachinePermissions.Registration deny;
    private final ChannelTests channels;
    private static long p(int x, int z) { return pack(x, Y, z); }

    NetworkTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        devices = family ? new NetworkFamilyTests(world, check) : null;
        channels = new ChannelTests(world, a, b, check);
        this.check = check;
    }

    private void test(boolean ok, String text) { check.accept(ok, "Network / " + text); }
    private void put(long at, String id) {
        test(Blocks.place(world, x(at), y(at), z(at), id, Direction.UP), "Place " + id);
    }
    private void place(long at, String id) {
        put(offset(at, Direction.DOWN), "Rock_Stone");
        put(at, id);
    }
    private ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), Direction.UP); }
    private FluidPort tank(long p) { return FluidLookup.find(world, x(p), y(p), z(p), Direction.UP); }
    private Cabinet store(long p) { return Cabinet.at(world, p); }
    private void hold(ItemStack item) { bar.setItemStackForSlot((short) 0, item, false); }
    private void notice(String fragment) { test(a.text("Notice").contains(fragment), fragment + " / " + a.text("Notice")); }
    private void stand(long at) { a.stand(x(at)+.5, y(at), z(at)+2.5); }
    private void link(long at) {
        stand(at);
        var page = NetworkPage.open(world, a.ref(), new Vector3i(x(at), y(at), z(at)));
        test(page != null, "Link tool page at " + at);
        a.open(page);
    }
    private void second(long at) {
        b.stand(x(at)+.5, y(at), z(at)+2.5);
        var page = NetworkPage.open(world, b.ref(), new Vector3i(x(at), y(at), z(at)));
        test(page != null, "Second controller tool");
        b.open(page);
    }
    private void prepare() {
        var ref = a.ref().getReference();
        Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, ref, ref.getStore());
        bar = hotbar.getInventory();
        bar.clear();
        pockets = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        pockets.clear();
        hold(new ItemStack(NetworkTool.LINK));
        bar.setItemStackForSlot((short) 1, new ItemStack("Stowage_Range_Fitting"), false);
        place(HUB, Cabinet.CONTROLLER);
        place(SECOND, Cabinet.CONTROLLER);
        place(ORPHAN, "Stowage_Store_IO");
        place(LEAF, Cabinet.CHEST);
        var actor = b.ref().getReference();
        Player.setGameMode(actor, GameMode.Adventure, actor.getStore());
        var other = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        other.setActiveSlot((byte) 0, actor, actor.getStore());
        other.getInventory().setItemStackForSlot((short) 0, new ItemStack(NetworkTool.LINK), false);
        second(SECOND);
        place(FIRST, Cabinet.CHEST);
        place(BRIDGE, "Stowage_Store_Connector");
        place(LAST, "Stowage_Field_Barrel");
        place(TAIL, "Stowage_Iron_Travel_Trunk");
        place(GROUP, "Stowage_Wall_Link");
        place(REMOTE, Cabinet.CHEST);
        place(DRAWER, Cabinet.DRAWER);
        place(FAR, Cabinet.DRAWER + "_2");
        place(FLUID, "Stowage_Fluid_Drawer");
        place(INPUT, "Stowage_Store_Input");
        place(OUTPUT, "Stowage_Store_Output");
        place(IO, "Stowage_Store_IO");
        place(ACCESS, "Stowage_Store_Access");
        place(EXTRA, "Stowage_Store_Access");
        place(STRAY, Cabinet.CHEST);
        test(port(HUB).stockSources().size() == 3, "Fresh controller follows the connector");
        test(port(INPUT) == null || !port(INPUT).canInsert(), "Unbound port stays closed");
        test(port(FIRST).insert(new ItemStack(CU), false) == 1 && port(DRAWER).insert(new ItemStack(CU), false) == 1,
            "Competing matches");
        link(HUB);
    }

    private void directions() {
        var input = port(INPUT);
        var output = port(OUTPUT);
        var stack = new ItemStack(CU, 4);
        test(input.canInsert() && !input.canExtract() && !output.canInsert() && output.canExtract(), "One-way item rules");
        test(ItemStack.isEmpty(input.extract(1, s -> true, false)) && output.insert(stack, false) == 0, "Reverse item feed refused");
        test(input.insert(stack, true) == 4 && store(DRAWER).count(0) == 1 && input.insert(stack, false) == 4
            && store(DRAWER).count(0) == 5, "Dedicated lock wins over existing chest sample");
        test(port(IO).stockSources().size() == 6 && port(ACCESS).stockSources().size() == 6
            && port(EXTRA).stockSources().size() == 6, "Do not walk out of a port into the stray chest");
        test(port(IO).storageKey(IO).equals(port(HUB).storageKey(HUB))
            && port(EXTRA).previewInsertFrom(port(DRAWER), stack) == 0, "No feedback from overlapping entrance");
        var fi = tank(INPUT);
        var fo = tank(OUTPUT);
        test(fi != null && fo != null && fi.canInsert() && !fi.canExtract() && !fo.canInsert() && fo.canExtract()
            && FluidLookup.identity(fi).equals(FluidLookup.identity(fo)), "One-way views share the original tank");
        test(fi.insert("Water", 600, false) == 600 && fo.insert("Water", 10, false) == 0
            && fi.extract("Water", 10, false) == 0 && fo.extract("Water", 40, false) == 40, "Fluid directions");
        var source = output.stockSources().stream().filter(s -> s.storageBase(OUTPUT) == DRAWER).findFirst().orElseThrow();
        deny(HUB);
        test(!input.canInsert() && !output.canExtract() && !source.canExtract() && fi.insert("Water", 100, false) == 0,
            "Retained item and liquid views recheck controller permission");
        deny.close();
        deny(DRAWER);
        test(!source.canExtract() && output.stockSources().size() == 5 && store(DRAWER).count(0) == 5, "Per-store claim rechecked");
        deny.close();
    }
    private void deny(long at) {
        deny = MachinePermissions.register(c -> c.world() == world && c.x() == x(at) && c.y() == y(at) && c.z() == z(at)
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }

    private void transferScreen() {
        var blank = new ItemStack(Pack.IRON);
        var bag = Pack.read(blank);
        test(bag.fit(new ItemStack(Pack.RESTOCK)) && bag.target(new ItemStack(CU), 1), "Fit local restock pack");
        hold(new ItemStack(Pack.TAG));
        bar.setItemStackForSlot((short) 1, bag.write(blank), false);
        stand(SECOND);
        var page = StorePage.open(a.ref(), BlockModule.getBlockEntity(world, x(SECOND), Y, z(SECOND)));
        test(page != null, "Open replacement controller");
        a.open(page);
    }
    private void openKey(long p) {
        stand(p);
        var page = SharedPage.open(world, a.ref(), new Vector3i(x(p), y(p), z(p)));
        test(page != null, "Open empty group");
        a.open(page);
    }

    void play(int step) {
        channels.play(step);
        if (devices != null) devices.play(step);
        switch (step) {
            case 5, 40 -> b.click("Select");
            case 10, 25, 45, 65, 80, 95, 115 -> b.dismiss();
            case 15, 50 -> second(ORPHAN);
            case 20, 75, 90 -> b.click("Add");
            case 30 -> {
                var retained = port(ORPHAN);
                oldBinding = store(ORPHAN).clone();
                test(retained != null && retained.insert(new ItemStack(CU), false) == 1, "Live secondary port");
                put(SECOND, "air");
                test(!retained.canInsert() && !retained.canExtract(), "Disconnected controller closes cached handles");
                put(SECOND, Cabinet.CONTROLLER);
                test((port(ORPHAN) == null || !port(ORPHAN).canInsert()) && !retained.canInsert()
                    && port(LEAF).extract(1, s -> true, true) != null, "New controller cannot inherit the old binding");
            }
            case 35 -> second(SECOND);
            case 55 -> {
                test(b.text("Binding").contains("Isolated"), "Breaking a controller releases the old endpoint");
                b.click("Add");
            }
            case 60 -> {
                test(port(ORPHAN) != null && port(ORPHAN).canInsert(), "Editor can bind the replacement");
                b.click("Recover");
            }
            case 62 -> test(port(ORPHAN).canInsert() && b.text("Notice").contains("live"),
                "Recovery cannot sever a live link");
            case 70 -> {
                place(p(2070, 2069), Cabinet.DRAWER);
                second(p(2070, 2069));
            }
            case 85 -> {
                place(p(2071, 2069), "Stowage_Fluid_Drawer");
                second(p(2071, 2069));
            }
            case 100 -> second(SECOND);
            case 103 -> {
                test(b.text("Binding").startsWith("3 direct"), "Controller tracks item, fluid and relay identities");
                b.dismiss();
                put(p(2070, 2069), "air");
                put(p(2071, 2069), "air");
                put(ORPHAN, "air");
            }
            case 108 -> second(SECOND);
            case 112 -> test(b.text("Binding").startsWith("0 direct"),
                "Breaking linked stores clears all three records without an operator");
            case 118 -> {
                // Simulate a previously unloaded member from a save predating automatic cleanup.
                put(ORPHAN, "Stowage_Store_IO");
                var ref = BlockModule.getBlockEntity(world, x(ORPHAN), Y, z(ORPHAN));
                @SuppressWarnings("unchecked")
                var type = (ComponentType<ChunkStore, Cabinet>) ChunkStore.REGISTRY.getData()
                    .getComponentType("StowageCabinet");
                ref.getStore().replaceComponent(ref, type, oldBinding);
            }
            case 122 -> second(ORPHAN);
            case 126 -> {
                test(!b.ref().hasPermission("stowage.network.recover", false)
                    && b.text("Binding").contains("Linked"), "An editor finds the original stale binding");
                b.click("Recover");
            }
            case 131 -> {
                test(b.text("Binding").contains("Isolated"), "An editor can clear a proven orphan");
                b.dismiss();
            }
            case 135 -> put(ORPHAN, "air");
        }
        switch (step) {
            case 0 -> prepare();
            case 5, 155, 185 -> a.click("Select");
            case 2 -> a.click("Connected");
            case 10 -> {
                test(port(HUB).stockSources().size() == 1, "Legacy adjacency excludes connector");
                a.click("Connected");
            }
            case 15 -> {
                test(port(HUB).stockSources().size() == 3, "Cross one clear gap from a connector");
                var held = port(HUB).stockSources().stream().filter(source -> source.storageBase(HUB) == TAIL).findFirst().orElseThrow();
                deny(BRIDGE);
                test(!held.canExtract() && port(HUB).stockSources().size() == 1, "A retained downstream handle rechecks its connector");
                deny.close();
                put(GAP, "Rock_Stone");
                test(!held.canExtract() && port(HUB).stockSources().size() == 1, "Gap obstruction closes the downstream branch");
                put(GAP, "air");
                test(held.canExtract() && port(HUB).stockSources().size() == 3, "Opening a gap re-enables the cached branch");
                a.dismiss();
            }
            case 20 -> link(FAR);
            case 25 -> a.click("Add");
            case 30 -> { notice("Outside"); a.dismiss(); }
            case 35 -> link(HUB);
            case 40 -> a.click("RangeUp");
            case 44 -> {
                test(ItemStack.isEmpty(bar.getItemStack((short) 1)), "Pay one fitting");
                a.dismiss();
            }
            case 50 -> link(DRAWER);
            case 55 -> a.click("Lock");
            case 60 -> a.click("Samples");
            case 65 -> a.click("Counts");
            case 70 -> a.click("First");
            case 75 -> {
                test(store(DRAWER).locked() && store(DRAWER).hidden(0) && !store(DRAWER).showAmount(0),
                    "Tool locks and hides the loaded sample");
                test(a.text("Detail").contains(CU), "Tool reveals concealed stock");
                a.dismiss();
            }
            case 80, 165 -> link(FAR);
            case 85, 90, 100, 105 -> a.click("AddBox");
            case 89 -> deny(FLUID);
            case 95 -> {
                deny.close();
                test(port(HUB).stockSources().size() == 3 && tank(HUB) == null, "Protected region changes nothing");
            }
            case 110 -> {
                test(port(HUB).stockSources().size() == 5 && tank(HUB) != null, "Region includes both item and fluid drawers");
                a.dismiss();
            }
            case 115, 180 -> link(HUB);
            case 120 -> a.click("RangeDown");
            case 125 -> { notice("distant"); a.dismiss(); }
            case 130 -> link(GROUP);
            case 135, 170 -> a.click("Add");
            case 140 -> {
                test(port(HUB).stockSources().size() == 6, "Link seeds a separate group");
                a.dismiss();
            }
            case 150 -> link(SECOND);
            case 159, 190 -> a.dismiss();
            case 175 -> { notice("other controller"); a.dismiss(); }
            case 200 -> link(INPUT);
            case 215 -> link(OUTPUT);
            case 230 -> link(IO);
            case 245 -> link(ACCESS);
            case 260 -> link(EXTRA);
            case 205, 220, 235, 250, 265 -> a.click("Add");
            case 210, 225, 240, 255, 270 -> { notice("Linked"); a.dismiss(); }
            case 275 -> directions();
            case 280 -> {
                hold(new ItemStack(CU, 6));
                pockets.setItemStackForSlot((short) 0, new ItemStack(CU, 8), false);
                pockets.setItemStackForSlot((short) 1, new ItemStack(FE, 3), false);
                var page = StorePage.open(a.ref(), BlockModule.getBlockEntity(world, x(EXTRA), Y, z(EXTRA)));
                test(page != null, "Second access point opens the return panel");
                a.open(page);
            }
            case 285 -> a.click("Controls");
            case 290 -> a.click("StowHand");
            case 295 -> a.click("StowPockets");
            case 300 -> {
                test(store(DRAWER).count(0) == 19 && ItemStack.isEmpty(bar.getItemStack((short) 0))
                    && ItemStack.isEmpty(pockets.getItemStack((short) 0)) && pockets.getItemStack((short) 1).getQuantity() == 3,
                    "Held and match-only deposits leave unassigned types alone");
                a.dismiss();
            }
            case 565 -> {
                hold(new ItemStack(NetworkTool.LINK));
                north = ItemLookup.find(world, x(ACCESS), Y, z(ACCESS), Direction.NORTH);
                northTank = FluidLookup.find(world, x(ACCESS), Y, z(ACCESS), Direction.NORTH);
                test(north.canInsert() && northTank.canInsert(), "Open sided access");
                link(ACCESS);
            }
            case 570, 580, 585 -> a.click("Flow");
            case 575 -> {
                test(!north.canInsert() && north.canExtract() && port(ACCESS).canInsert()
                    && !northTank.canInsert() && tank(ACCESS).canInsert(), "Tightening a face revokes held views only there");
                a.click("Flow");
            }
            case 590 -> {
                test(north.canInsert() && north.canExtract() && northTank.canInsert(), "Re-open the same face");
                a.dismiss();
            }
            case 600 -> transferScreen();
            case 605 -> a.click("Bind");
            case 610, 635 -> a.click("Restock");
            case 615 -> {
                test(a.text("Preview").contains("1 out"), "Preview one requested bar");
                reserved = port(SECOND).stockSources().getFirst().extract(1, s -> CU.equals(s.getItemId()), false);
                test(reserved != null, "Reserve the requested supply for another consumer");
                a.click("Confirm");
            }
            case 620 -> {
                test(a.text("Notice").contains("Things changed") && a.text("Preview").contains("0 out")
                    && Pack.read(bar.getItemStack((short) 1)).items().isEmpty(), "Refresh stale quantity without acting");
                a.click("Confirm");
            }
            case 630 -> test(port(LEAF).insert(reserved, false) == 1, "Release competing reservation");
            case 640 -> {
                test(a.text("Preview").contains("1 out"), "Restock once the reservation clears");
                stand(GROUP);
                a.click("Confirm");
            }
            case 645 -> {
                test(Pack.read(bar.getItemStack((short) 1)).items().isEmpty()
                    && port(LEAF).extract(1, s -> true, true) != null, "Out-of-reach click cannot debit the store");
                a.dismiss();
            }
            case 660 -> {
                place(p(2070,2054), Cabinet.CHEST);
                place(p(2072,2054), Cabinet.CHEST);
                hold(new ItemStack(NetworkTool.KEY));
                openKey(p(2070,2054));
            }
            case 665 -> a.click("Create");
            case 670 -> a.click("Copy");
            case 675, 695, 720, 735 -> a.dismiss();
            case 680, 725 -> openKey(p(2072,2054));
            case 685 -> a.click("Join");
            case 690 -> {
                notice("Joined");
                a.click("Reset");
            }
            case 700 -> {
                test(port(p(2072,2054)).canInsert(), "Secondary cannot reset the primary");
                openKey(p(2070,2054));
            }
            case 705, 710 -> a.click("Reset");
            case 715 -> test(!port(p(2072,2054)).canInsert() && port(p(2070,2054)).canInsert(), "Retire all secondary handles");
            case 730 -> a.click("Forget");
            case 740 -> test(port(p(2072,2054)).canInsert()
                && !port(p(2072,2054)).storageKey(0).equals(port(p(2070,2054)).storageKey(0)), "Restore two independent placements");
        }
    }

    void verify() {
        channels.verify();
        test(port(ACCESS).stockSources().size() == 6 && port(EXTRA).storageKey(EXTRA).equals(port(HUB).storageKey(HUB)),
            "Restore connected routes, region and entrances");
        test(store(DRAWER).locked() && store(DRAWER).hidden(0) && !store(DRAWER).showAmount(0)
            && store(DRAWER).count(0) == 19, "Restore labelled drawer");
        test(tank(OUTPUT).amount() == 560 && !tank(INPUT).canExtract(), "Restore fluid link and rights");
    }
}
