package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** An isolated operator, two active machine ports and a single physical press balance. */
final class VendingTests {
    private static final long PRESS = pack(2072,124,2050), HUB = offset(PRESS,WEST), WET = offset(PRESS,0,0,3);
    private static final long PULL = offset(PRESS,0,0,6), INPUT = offset(PULL,UP);
    private static final long DRY_OUT = offset(PRESS,2,0,0), LIQUID_OUT = offset(WET,2,0,0);
    private static final String WATER = "Water", FLUID = "Stowage_Fluid_Drawer", PROVIDER = "Stowage_Drawer_Provider";
    private static final ItemStack BUNDLE = new ItemStack("Stowage_Copper_Bundle");
    private static final ItemStack BAR = new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack CRATE = new ItemStack("Stowage_Copper_Crate");
    private static final int USER = 949;
    private static final long BARREL = pack(2064,124,2050), PACK = pack(2055,124,2050);
    private static final String SUPPLY = "Stowage_Creative_Supply";
    private final World world;
    private final PretendPlayer user = new PretendPlayer(USER);
    private final BiConsumer<Boolean,String> check;
    private final boolean pipes;
    private int joined = -1, step;
    private ItemContainer hand;
    private ItemPort items;
    private FluidPort liquid, old;
    private MachinePermissions.Registration deny;
    private int startItems, startLiquid, lastLevel, lastStroke;
    private boolean completed;

    VendingTests(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
        String suite = System.getProperty("infinite.test", "");
        pipes = suite.startsWith("stowageCircuitry") || suite.startsWith("stowageFamily");
    }

    private void test(boolean ok, String what) {
        check.accept(ok, "Provider " + step + " / " + what + (ok || hand == null ? "" : " / " + user.text("Notice")));
    }

    private void permissions(boolean enabled) {
        var id = user.ref().getUuid();
        test(id.equals(new UUID(0,USER)), "Only grant an isolated test account");
        var permissions = PermissionsModule.get();
        if (enabled) permissions.addUserPermission(id, Set.of(PermissionsModule.ROOT));
        else permissions.removeUserPermission(id, Set.of(PermissionsModule.ROOT));
        test(user.ref().hasPermission(PermissionsModule.ROOT,false) == enabled, "Operator permission changed");
    }

    private void creative(boolean yes) {
        var ref = user.ref().getReference();
        Player.setGameMode(ref, yes ? GameMode.Creative : GameMode.Adventure, ref.getStore());
    }

    private void put(long p, String id) {
        test(Blocks.place(world, x(p), y(p), z(p), id, UP), "Place " + id);
    }
    private void build(long p, String id) {
        put(offset(p,DOWN), "Rock_Stone");
        put(p,id);
    }

    private Cabinet drawer(long p) { return Cabinet.at(world, p); }
    private int count(long p) { return drawer(p).count(0); }
    private ItemPort port(long p) { return ItemLookup.find(world,x(p),y(p),z(p),EAST); }
    private FluidPort tank(long p) { return FluidLookup.find(world,x(p),y(p),z(p),EAST); }
    private void hold(String id) { hand.setItemStackForSlot((short)0,new ItemStack(id),false); }
    private void open(long p, String id) {
        if (user.hasPage()) user.dismiss();
        user.stand(x(p)+.5, y(p), z(p)+2.5);
        hold(id);
        var ref = BlockModule.getBlockEntity(world, x(p), y(p), z(p));
        var page = p == WET ? CisternPage.open(user.ref(),ref) : StorePage.open(user.ref(),ref);
        test(page != null, "Open physical drawer");
        user.open(page);
    }

    private void setup() {
        user.keepUp(true);
        var ref = user.ref().getReference();
        var hot = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,ref.getStore());
        hand = hot.getInventory();
        hand.clear();
        creative(true);
        test(!user.ref().hasPermission(PermissionsModule.ROOT,false), "Unprivileged Creative account");
        build(BARREL, "Stowage_Iron_Barrel");
        build(PACK, "Stowage_Iron_Pack");
        build(PRESS, StoreKind.COMPACT + 3);
        build(HUB, Cabinet.CONTROLLER);
        build(WET, FLUID);
        build(PULL, StoreKind.COMPACT + 3);
        put(INPUT, StoreKind.COMPACT + 3);
        put(offset(WET,UP), FLUID);
        build(DRY_OUT, Cabinet.DRAWER);
        build(LIQUID_OUT, FLUID);
        for (long p : List.of(PRESS,INPUT))
            test(port(p).insert(CRATE,false) == 1 && port(p).insert(BAR,false) == 1, "82 base units");
        items = port(PRESS);
        test(CRATE.equals(items.extract(8,CRATE::isStackableWith,true)) && count(PRESS) == 82
            && BUNDLE.withQuantity(2).equals(port(HUB).extract(2,BUNDLE::isStackableWith,false))
            && count(PRESS) == 64 && items.insert(BUNDLE.withQuantity(2),false) == 2, "Filtered reversible forms and exact payment");
        test(items.stockSources().getFirst().extract(1,BUNDLE::isStackableWith,false) == null
            && items.stockSources().getFirst().extractStock(CRATE,1,false) == 0
            && BAR.equals(items.extract(1,it -> true,true)) && count(PRESS) == 82, "Stock and unfiltered offers remain canonical");
        test(Cabinet.toggleLock(world,PRESS,user.ref().getUuid(),null), "Lock press");
        put(offset(PRESS,UP), Cabinet.DRAWER);
        old = tank(WET);
        test(old.insert(WATER,1234,false) == 1234 && tank(offset(WET,UP)).insert(WATER,31249,false) == 31249,
            "Load paid liquid and leave 751 mB of room");
        open(PRESS,PROVIDER);
    }

    private void reserved() {
        test(count(PRESS) == 82 && drawer(PRESS).count(1) == 9 && drawer(PRESS).count(2) == 1,
            "Press balance is one crate and one bar");
        test(StockView.read(world, PRESS, EAST, null).members().getFirst().stock().isEmpty()
            && port(PRESS).stockSources().getFirst().extractStock(BAR, 1, false) == 0
            && port(PRESS).extractStock(BUNDLE, 10, true) == 0 && port(PRESS).extractStock(BAR, 10, true) == 0,
            "Neither the reserved sample nor copies enter the paid catalogue");
        port(PRESS).visitStock((s,n) -> { throw new AssertionError("Synthetic stock " + s + " x " + n); });
    }

    private void itemChecks() {
        reserved();
        test(items.extract(1,BAR::isStackableWith,false) == null && items.extract(1,CRATE::isStackableWith,false) == null,
            "Only selected form may vend");
        for (var source : List.of(items,port(HUB))) {
            test(StockTransfer.extract(source, 3, s -> true, true) == null
                && StockTransfer.extract(source, 3, s -> true, false) == null && count(PRESS) == 82,
                "Vending press cannot pay through a counted route");
            test(BUNDLE.withQuantity(3).equals(source.extract(3,BUNDLE::isStackableWith,true))
                && BUNDLE.withQuantity(3).equals(source.extract(3,BUNDLE::isStackableWith,false)), "Preview and copy through item route");
        }
        test(items.extract(1,offer -> { permissions(false); return true; },false) == null && count(PRESS) == 82,
            "Revoke during consumer callback");
        test(items.extract(10,s -> true,false) == null && count(PRESS) == 82, "Revocation never spends the paid seed");
        permissions(true);
    }

    private void liquidChecks() {
        liquid = tank(WET);
        test(old.extract(WATER, 12, false) == 0 && FluidLookup.identity(liquid) == FluidLookup.identity(tank(WET)),
            "Retire old handle while retaining one reservoir identity");
        test(liquid.extract("Lava", 200, false) == 0 && liquid.extract(WATER,403,true) == 403
            && liquid.extract(WATER,403,false) == 403 && liquid.amount() == 1234
            && liquid.balance(user.ref().getUuid()) == null, "Real mB only, no progression exchange or wrong liquid");
        test(FluidLookup.move(liquid,tank(WET),123) == 0, "Cannot copy into the same balance");
        test(StockTransfer.preserve(liquid::amount) == 0
            && StockTransfer.preserve(() -> liquid.extract(WATER,7,false)) == 0
            && StockTransfer.preserve(() -> liquid.insert(WATER,7,false)) == 0
            && liquid.amount() == 1234, "Supply liquid is neither storage nor payment");
        creative(false);
        blocked("Adventure mode");
        creative(true);
        deny = MachinePermissions.register(c -> c.world() == world && (c.x() == x(PRESS) && c.y() == y(PRESS))
            && user.ref().getUuid().equals(c.builder()) ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try { blocked("Operator claim withdrawn"); } finally { deny.close(); }
        deny = MachinePermissions.register(c -> c.world() == world && c.x() == x(PRESS) && c.y() == y(PRESS)
            && c.kind() == MachinePermissions.Kind.BREAK && user.ref().getUuid().equals(c.builder())
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try { blocked("Edit claim withdrawn with Use still allowed"); } finally { deny.close(); }
        deny = MachinePermissions.register(c -> c.world() == world && c.x() == x(PRESS) && c.y() == y(PRESS)
            && c.builder() == null ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        try { blocked("Machine claim withdrawn"); } finally { deny.close(); }
    }

    private void blocked(String reason) {
        test(items.extract(1,s -> true,false) == null && liquid.extract(WATER,1,false) == 0
            && count(PRESS) == 82, reason);
    }

    private void installPipes() {
        test(port(DRY_OUT).insert(BUNDLE,false) == 1, "Seed the input inventory");
        int room = drawer(DRY_OUT).capacity(0) - 6;
        test(room > 0 && port(DRY_OUT).stockInputs(BUNDLE).getFirst().insertStock(BUNDLE,room,false) == room,
            "Exactly five item spaces");
        test(tank(LIQUID_OUT).insert(WATER,31323,false) == 31323, "Exactly 677 mB of room");
        startItems = count(DRY_OUT);
        startLiquid = tank(LIQUID_OUT).amount();
        build(offset(PRESS,EAST),"Circuitry_Item_Pipe");
        build(offset(WET,EAST),"Circuitry_Fluid_Pipe");
        VendingPipes.start(world,PRESS,false);
        VendingPipes.start(world,WET,true);
    }

    private long stock(long p) {
        long[] total = {0};
        port(p).visitStock((key,n) -> {
            test(BAR.isStackableWith(key), "Only actual cargo counted");
            total[0] += n;
        });
        return total[0];
    }

    private void supplied(long p, int tick) {
        switch (tick) {
            case 0 -> {
                test(port(p).insert(BAR.withQuantity(2),false) == 2 && stock(p) == 2, "Load two paid bars");
                open(p,SUPPLY);
            }
            case 5 -> user.click("Rig");
            case 10 -> user.click("Belt",0,false);
            case 15 -> {
                test(ItemStack.isEmpty(hand.getItemStack((short)0)), "Fit issued Creative Supply");
                user.click("Cargo",0,false);
            }
            case 20 -> {
                test(stock(p) == 1 && user.text("SupplyVendText").contains("Vend"), "One seed isolated from real stock");
                user.click("SupplyVend");
            }
            case 25 -> {
                test(user.text("Notice").contains("unlimited") && BAR.equals(port(p).extract(5,s -> true,true)),
                    "The first click only previews the machine grant");
                user.click("SupplyVend");
            }
            case 30 -> {
                var direct = port(p);
                test(BAR.equals(StockTransfer.extract(direct,7,s -> true,true)), "Paid request ignores machine copies");
                test(user.text("SupplyVendText").contains("Stop") && BAR.withQuantity(7).equals(direct.extract(7,s -> true,false))
                    && stock(p) == 1 && direct.extractStock(BAR,7,true) == 1
                    && BAR.equals(direct.stockSources().getFirst().extract(7,s -> true,true)),
                    "Issued fitting copies only at the machine port");
                test(direct.extract(7,s -> { permissions(false); return true; },false) == null
                    && direct.extract(7,s -> true,false) == null && stock(p) == 1, "Revocation protects even matching cargo");
                permissions(true);
                user.click("SupplyVend");
            }
            case 35 -> {
                test(BAR.equals(port(p).extract(5,s -> true,true)), "Disable restores ordinary paid output");
                user.click("SupplyVend");
            }
            case 40 -> user.click("SupplyVend");
            case 45 -> {
                test(BAR.withQuantity(5).equals(port(p).extract(5,s -> true,true)), "Re-arm only by fresh confirmation");
                user.dismiss();
                if (pipes) {
                    long sink = offset(p,2,0,0);
                    build(sink,Cabinet.DRAWER);
                    test(port(sink).insert(BAR,false) == 1, "Seed receiver");
                    int wanted = drawer(sink).capacity(0) - 4;
                    test(port(sink).stockInputs(BAR).getFirst().insertStock(BAR,wanted,false) == wanted, "Leave three spaces");
                    build(offset(p,EAST),"Circuitry_Item_Pipe");
                    VendingPipes.start(world,p,false);
                }
            }
        }
    }

    private void checkSupply(long p, boolean active) {
        var offer = port(p).extract(4,s -> true,true);
        test(stock(p) == 1 && (active ? BAR.withQuantity(4).equals(offer) : offer == null),
            "Only the paid bar is stocked and a session grant is required at " + p);
        if (pipes) {
            long sink = offset(p,2,0,0);
            test(count(sink) == drawer(sink).capacity(0), "Circuitry took three copies from the issued fitting");
        }
    }

    void play(int tick) {
        if (tick == 0) user.join();
        if (completed) return;
        if (tick == 580) throw new AssertionError("Provider trial timed out");
        if (joined < 0) {
            if (!user.hasJoined()) return;
            joined = tick + 12;
        }
        step = tick - joined;
        if (step >= 126 && step <= 142) {
            var sink = tank(offset(WET,UP));
            if (step == 126) {
                test(sink.extract(WATER,1249,false) == 1249, "Create a measured opening for timed pushes");
                lastLevel = sink.amount();
            } else if (lastLevel < 32000 && sink.amount() != lastLevel) {
                test(sink.amount() == Math.min(32000,lastLevel + 500) && (lastStroke == 0 || step - lastStroke == 4),
                    "500 mB every four ticks until the partial final stroke");
                lastLevel = sink.amount();
                lastStroke = step;
            }
            if (step == 142) test(lastLevel == 32000 && tank(WET).amount() == 1234, "Timed Pusher reached capacity");
        }
        if (step >= 200 && step <= 245) supplied(BARREL,step - 200);
        if (step >= 254 && step <= 299) supplied(PACK,step - 254);
        switch (step) {
            case 0 -> setup();
            case 5, 138 -> user.click("Controls");
            case 9, 142 -> user.click("Arrange");
            case 13 -> user.click("UtilityFit");
            case 17 -> {
                test(user.text("Notice").contains("Creative") && !ItemStack.isEmpty(hand.getItemStack((short)0)),
                    "Creative alone cannot install");
                permissions(true);
                user.click("UtilityFit");
            }
            case 21, 150 -> user.click("UtilityCell");
            case 25 -> user.click("UtilityRun");
            case 29 -> {
                test(user.text("Notice").contains("unlimited") && count(PRESS) == 82
                    && BAR.equals(items.extract(1,s -> true,true)), "Warning is not authority");
                user.click("UtilityRun");
            }
            case 33 -> {
                itemChecks();
                hold("Stowage_Drawer_Pusher");
                user.click("UtilityNext");
            }
            case 37, 101 -> user.click("UtilityFit");
            case 41 -> user.click("UtilityCell");
            case 45, 105, 109, 113, 154 -> user.click("UtilityPulse");
            case 50 -> {
                test(count(offset(PRESS,UP)) == 4 && count(PRESS) == 82, "Pusher supplies exactly four copies of the chosen form");
                permissions(false);
                user.click("UtilityPulse");
            }
            case 55 -> {
                test(count(offset(PRESS,UP)) == 4 && count(PRESS) == 82, "Revoked Pusher cannot use paid stock");
                permissions(true);
                user.dismiss();
            }
            case 60 -> open(WET,PROVIDER);
            case 65 -> {
                test(user.hasPage(), "Liquid utility menu remains open");
                user.click("Lock");
            }
            case 70 -> {
                test(user.text("LockText").contains("Unlock"), "Lock paid water");
                user.click("UtilityFit");
            }
            case 75 -> {
                test(user.text("UtilityFitText").contains("Provider"), "Paid liquid Provider installed");
                user.click("UtilityRun");
            }
            case 80 -> {
                test(user.text("UtilityRunText").contains("Allow"), "Confirm the selected liquid");
                user.click("UtilityRun");
            }
            case 146 -> user.click("UtilityFit");
            case 86 -> {
                test(user.text("UtilityRunText").contains("Stop"), "Only explicit second consent enables vending");
                liquidChecks();
                hold("Stowage_Drawer_Pusher");
                user.click("UtilityNext");
            }
            case 108 -> test(tank(offset(WET,UP)).amount() == 31749, "First push is 500 mB");
            case 119 -> {
                test(!liquid.canExtract(), "Installing the Pusher retired the retained pipe");
                liquid = tank(WET);
                test(tank(offset(WET,UP)).amount() == 32000 && liquid.amount() == 1234, "251 mB then nothing into a full destination");
                user.click("UtilityRun");
            }
            case 124 -> {
                test(user.text("UtilityRunText").contains("Running"), "Enable automatic liquid Pusher");
                user.dismiss();
                liquid = tank(WET);
            }
            case 133 -> open(PULL,"Stowage_Drawer_Puller");
            case 159 -> {
                test(count(INPUT) == 46 && count(PULL) == 36, "A real Puller buys four bundles at nine bars each");
                user.dismiss();
                user.stand(x(PRESS)+.5,y(PRESS),z(PRESS)+2.5);
                permissions(false);
                if (pipes) installPipes();
            }
            case 193 -> {
                blocked("Paused before starting connected pipes");
                if (pipes) test(count(DRY_OUT) == startItems && tank(LIQUID_OUT).amount() == startLiquid, "No unauthorised deliveries");
                permissions(true);
            }
            case 316 -> open(WET,FluidContainers.EMPTY);
            case 322 -> user.click("Fill");
            case 328 -> {
                test(WATER.equals(FluidContainers.fluid(hand.getItemStack((short)0))) && liquid.amount() == 234
                    && liquid.extract(WATER,500,false) == 234 && liquid.amount() == 234,
                    "A paid canister spends 1,000 mB while a pipe can only copy the remaining 234 mB");
                user.click("Pour");
            }
            case 334 -> {
                test(FluidContainers.EMPTY.equals(hand.getItemStack((short)0).getItemId()) && liquid.amount() == 1234,
                    "One filled canister returns the same 1,000 mB");
                user.dismiss();
            }
            case 359 -> {
                checkSupply(BARREL,true);
                checkSupply(PACK,true);
                if (pipes) test(count(DRY_OUT) == startItems + 5 && tank(LIQUID_OUT).amount() == startLiquid + 677,
                    "Live Circuitry pipes filled only the five slots and 677 mB available / " + count(DRY_OUT) + ", " + tank(LIQUID_OUT).amount());
                reserved();
                test(liquid.amount() == 1234, "Liquid vending never spends the original");
                test(user.ref().hasPermission(PermissionsModule.ROOT,false), "Operator still authorised at logout");
                user.disconnect();
            }
            case 385 -> {
                try {
                    checkSupply(BARREL,false);
                    checkSupply(PACK,false);
                    blocked("Offline operator");
                } finally {
                    PermissionsModule.get().removeUserPermission(new UUID(0, USER), Set.of(PermissionsModule.ROOT));
                }
                completed = true;
            }
        }
    }

    void verify() {
        items = port(PRESS);
        liquid = tank(WET);
        reserved();
        blocked("No inherited grant on restart");
        checkSupply(BARREL,false);
        checkSupply(PACK,false);
        test(liquid.amount() == 1234 && count(offset(PRESS,UP)) == 4 && tank(offset(WET,UP)).amount() == 32000
            && count(INPUT) == 46 && count(PULL) == 36, "Exact paid and copied amounts on restart");
        if (pipes) test(count(DRY_OUT) == drawer(DRY_OUT).capacity(0) && tank(LIQUID_OUT).amount() == 32000,
            "Both full pipe destinations persisted");
    }
}
