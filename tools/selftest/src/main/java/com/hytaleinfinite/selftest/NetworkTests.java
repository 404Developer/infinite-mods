package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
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
import java.util.List;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Isolated, supported wall. Exercise the same linking buttons and live ports as players and machines. */
final class NetworkTests {
    private static final int Y = 195;
    private static final long HUB = p(2060, 2060), SECOND = p(2067, 2065), FIRST = p(2061, 2060),
        BRIDGE = p(2062, 2060), GAP = p(2063, 2060), LAST = p(2064, 2060), TAIL = p(2065, 2060),
        GROUP = p(2053, 2053), REMOTE = p(2054, 2053), DRAWER = p(2064, 2064), FAR = p(2069, 2064),
        FLUID = p(2065, 2064), INPUT = p(2054, 2066), OUTPUT = p(2056, 2066), IO = p(2058, 2066),
        ACCESS = p(2060, 2066), EXTRA = p(2062, 2066), STRAY = p(2054, 2067);
    private static final String CU = "Ingredient_Bar_Copper", FE = "Ingredient_Bar_Iron";
    private final World world;
    private final PretendPlayer a, b;
    private final boolean family;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar, pockets;
    private MachinePermissions.Registration deny;
    private ItemPort old;
    private static long p(int x, int z) { return pack(x, Y, z); }

    NetworkTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.a = a;
        this.b = b;
        this.family = family;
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
        test(port(HUB).stockSources().size() == 1, "Legacy adjacency excludes connector");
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

    void play(int step) {
        switch (step) {
            case 0 -> prepare();
            case 5, 155, 185 -> a.click("Select");
            case 10 -> a.click("Connected");
            case 15 -> {
                test(port(HUB).stockSources().size() == 3, "Cross one clear gap from a connector");
                put(GAP, "Rock_Stone");
                test(port(HUB).stockSources().size() == 1, "Gap obstruction closes the downstream branch");
                put(GAP, "air");
                test(port(HUB).stockSources().size() == 3, "Opening a gap re-enables the cached branch");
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
        }
    }

    void verify() {
        test(port(ACCESS).stockSources().size() == 6 && port(EXTRA).storageKey(EXTRA).equals(port(HUB).storageKey(HUB)),
            "Restore connected routes, region and entrances");
        test(store(DRAWER).locked() && store(DRAWER).hidden(0) && !store(DRAWER).showAmount(0)
            && store(DRAWER).count(0) == 19, "Restore labelled drawer");
        test(tank(OUTPUT).amount() == 560 && !tank(INPUT).canExtract(), "Restore fluid link and rights");
    }
}
