package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A separate workshop on the second floor of the same loaded chunk. */
final class BulkTests {
    private static final long TRAY = pack(2054, 215, 2054);
    private static final String ORE = "Ore_Copper", TORCH = "Furniture_Crude_Torch";
    private static final long PRESS = pack(2060, 215, 2054), DOUBLE = offset(PRESS, Direction.EAST),
        ARMOURY = offset(DOUBLE, Direction.EAST), DRAWER = offset(PRESS, Direction.WEST),
        TANK = offset(DRAWER, Direction.WEST), CONTROL = offset(PRESS, Direction.NORTH);
    private static final String COPPER = "Ingredient_Bar_Copper", BUNDLE = "Stowage_Copper_Bundle",
        CRATE = "Stowage_Copper_Crate", BOOST = "Stowage_Capacity_8";
    private final World world;
    private final PretendPlayer a;
    private final FrameTests frames;
    private final BiConsumer<Boolean,String> check;
    private final boolean family;
    private ItemContainer bar, pockets;
    private MachinePermissions.Registration veto;
    private static final long PUSH = pack(2066, 215, 2056), PULL = pack(2069, 215, 2056),
        SPRING = pack(2072, 215, 2056), GLASS = pack(2074, 215, 2056), BIN = pack(2066, 215, 2060),
        COLLECT = pack(2069, 215, 2060), GAUGE = pack(2072, 215, 2060);
    private static final String FLUID = "Stowage_Fluid_Drawer";

    BulkTests(World world, PretendPlayer a, PretendPlayer b, boolean family, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.a = a;
        this.frames = new FrameTests(world, b, check);
        this.family = family;
        this.check = check;
    }
    private void test(boolean passed, String reason) { check.accept(passed, reason); }
    private Cabinet at(long p) { return Cabinet.at(world, p); }
    private ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), Direction.SOUTH); }
    private void put(long p, String id) {
        test(Blocks.place(world, x(p), y(p) - 1, z(p), "Rock_Stone", Direction.UP)
            && Blocks.place(world, x(p), y(p), z(p), id, Direction.UP), "Place " + id);
    }
    private void open(long p) {
        var page = StorePage.open(a.ref(), BlockModule.getBlockEntity(world, x(p), y(p), z(p)));
        test(page != null, "Open " + p);
        a.open(page);
    }
    private int count(String id) {
        return Containers.stacks(pockets).stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }
    private void hold(ItemStack item) { bar.setItemStackForSlot((short) 0, item, false); }
    private void above(long p, String id) {
        test(Blocks.place(world, x(p), y(p)+1, z(p), id, Direction.UP), "Place neighbour " + id);
    }
    private FluidPort water(long p) { return FluidLookup.find(world, x(p), y(p), z(p), Direction.SOUTH); }
    private void tool(long p, String id) {
        setup(p);
        hold(new ItemStack("Stowage_Drawer_" + id));
        if (p == SPRING || p == GAUGE) {
            var page = CisternPage.open(a.ref(), BlockModule.getBlockEntity(world, x(p), y(p), z(p)));
            test(page != null, "Open liquid rack");
            a.open(page);
        } else open(p);
    }
    private FluidPort tank() { return FluidLookup.find(world, x(TANK), y(TANK), z(TANK), Direction.SOUTH); }
    private ItemStack axe() {
        return new ItemStack("Tool_Pickaxe_Iron").withDurability(20)
            .withMetadata("TestMaker", com.hypixel.hytale.codec.Codec.STRING, "Eve");
    }

    private void equipment() {
        setup(PRESS);
        put(PRESS, StoreKind.COMPACT + 3);
        put(DOUBLE, StoreKind.COMPACT + 2);
        put(CONTROL, Cabinet.CONTROLLER);
        put(ARMOURY, StoreKind.ARMOURY);
        put(DRAWER, Cabinet.DRAWER);
        put(TANK, "Stowage_Fluid_Drawer");
        var press = port(PRESS);
        var controller = port(CONTROL);
        test(press.storageKey(PRESS).equals(controller.storageKey(CONTROL))
            && controller.previewInsertFrom(press, new ItemStack(COPPER)) == 0, "Direct and controller share one balance");
        test(controller.insert(new ItemStack(CRATE), true) == 1 && at(PRESS).count(0) == 0
            && controller.insert(new ItemStack(CRATE), false) == 1 && press.insert(new ItemStack(COPPER), false) == 1,
            "Build 82 bars via a crate and a bar");
        var member = StockView.read(world, CONTROL, Direction.SOUTH, null).members().getFirst();
        test(member.stock().equals(java.util.List.of(new StockView.Balance(new ItemStack(COPPER), 82)))
            && at(PRESS).count(1) == 9 && at(PRESS).count(2) == 1, "Offer the 82 units only once");
        test(port(DOUBLE).insert(new ItemStack(CRATE), false) == 0 && port(DOUBLE).insert(new ItemStack(BUNDLE), false) == 1
            && port(DOUBLE).extract(1, i -> true, false).equals(new ItemStack(COPPER)), "Two forms, simple port extracts bars");
        test(port(ARMOURY).insert(new ItemStack(ORE), false) == 0 && port(ARMOURY).insert(axe(), false) == 1
            && port(ARMOURY).insert(new ItemStack("Armor_Iron_Chest").withDurability(25), false) == 1,
            "Accept worn tools and armour only");
        hold(new ItemStack(BOOST));
        open(PRESS);
    }
    private void setup(long p) {
        var ref = a.ref().getReference();
        Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        var hot = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte) 0, ref, ref.getStore());
        bar = hot.getInventory();
        pockets = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        a.stand(x(p) + .5, y(p), z(p) + 2.5);
    }

    void play(int step) {
        frames.play(step);
        switch (step) {
            case 0 -> {
                setup(TRAY);
                put(TRAY, Cabinet.CHEST);
                hold(new ItemStack(ORE, 3));
                pockets.setItemStackForSlot((short) 0, new ItemStack(ORE, 9), false);
                pockets.setItemStackForSlot((short) 1, new ItemStack(TORCH, 6), false);
                open(TRAY);
            }
            case 4, 68 -> a.click("Controls");
            case 8, 72 -> a.click("Arrange");
            case 12, 76 -> a.click("Cargo", 7, false);
            case 16 -> a.click("Reserve");
            case 20 -> a.click("Exclude");
            case 24 -> a.click("Exhibit");
            case 28 -> a.click("TurnIcon");
            case 32 -> {
                test(at(TRAY).contents().isEmpty() && at(TRAY).remembered(7) != null
                    && StockView.read(world, TRAY, Direction.SOUTH, null).members().getFirst().stock().isEmpty(),
                    "Sample contributes no stock / " + a.text("Notice"));
                a.click("StowLike");
            }
            case 36 -> {
                test(at(TRAY).count(0) == 9 && count(ORE) == 0 && count(TORCH) == 6, "Match the reservation only");
                a.click("StowAll");
            }
            case 40 -> {
                test(at(TRAY).count(0) == 15 && count(TORCH) == 0, "Deposit all supplies");
                pockets.setItemStackForSlot((short) 0, new ItemStack(ORE), false);
                a.click("TakeLike");
            }
            case 44 -> {
                test(at(TRAY).count(0) == 6 && count(ORE) == 10 && count(TORCH) == 0, "Collect only matching stock");
                a.click("TakeAll");
            }
            case 48 -> {
                test(at(TRAY).contents().isEmpty() && count(TORCH) == 6 && bar.getItemStack((short) 0).getQuantity() == 3,
                    "Take all keeps the hotbar out of transfers");
                a.click("StowLike");
            }
            case 52 -> a.click("DoneSlots");
            case 56 -> a.click("Sort");
            case 60 -> a.dismiss();
            case 64 -> open(TRAY);
            case 80 -> {
                test(a.text("ReserveText").equals("Release") && a.text("SlotName").contains("stocked"),
                    "Reopened reserved slot after sort / " + a.text("SlotName"));
                a.dismiss();
            }
            case 88 -> equipment();
            case 92 -> a.click("Front2");
            case 96 -> a.click("Cargo", 0, false);
            case 100 -> {
                test(at(PRESS).count(0) == 1 && at(PRESS).count(1) == 0 && count(CRATE) == 1,
                    "Take one high form and leave the remainder / " + a.text("Notice"));
                a.click("Arrange");
            }
            case 104, 128, 164 -> a.click("FitCapacity");
            case 108 -> {
                test(at(PRESS).capacity(0) == 8 * 41472,
                    "Fitted press / " + a.text("Notice"));
                a.dismiss();
            }
            case 114 -> {
                hold(new ItemStack(BOOST));
                open(DRAWER);
            }
            case 118 -> a.click("Controls");
            case 123 -> a.click("Arrange");
            case 132 -> {
                var stack = new ItemStack(ORE);
                int max = stack.getItem().getMaxStack();
                for (int i = 0; i < 33; i++) {
                    if (port(DRAWER).insert(stack.withQuantity(max), false) != max) throw new AssertionError("Capacity at " + i);
                }
                test(at(DRAWER).count(0) == 33 * max && at(DRAWER).capacity(0) == 256 * max,
                    "Physical drawer holds excess stock");
                a.dismiss();
            }
            case 136 -> open(DRAWER);
            case 140 -> a.click("Controls");
            case 144 -> a.click("Arrange");
            case 148 -> a.click("Rack0");
            case 152 -> {
                test(a.text("Notice").contains("excess") && count(BOOST) == 0, "No unsafe removal / " + a.text("Notice"));
                a.dismiss();
            }
            case 158 -> {
                hold(new ItemStack(BOOST));
                var page = CisternPage.open(a.ref(), BlockModule.getBlockEntity(world, x(TANK), y(TANK), z(TANK)));
                test(page != null, "Open fluid drawer");
                a.open(page);
            }
            case 169 -> {
                test(tank().capacity() == 128000 && tank().insert("Water", 34000, false) == 34000,
                    "Fitted fluid drawer / " + a.text("Notice"));
                a.dismiss();
            }
            case 176 -> {
                put(PUSH, Cabinet.DRAWER);
                above(PUSH, Cabinet.DRAWER);
                test(port(PUSH).insert(new ItemStack(ORE, 23), false) == 23, "Feed pusher");
                tool(PUSH, "Pusher");
            }
            case 180, 220, 270, 294, 314, 344, 380 -> a.click("Controls");
            case 184, 224, 274, 298, 318, 348, 384 -> a.click("Arrange");
            case 188, 228, 246, 278, 302, 322, 352, 364, 388 -> a.click("UtilityFit");
            case 192 -> {
                test(at(PUSH).count(0) == 23 && a.text("UtilityRunText").contains("Paused"), "Starts paused");
                veto = MachinePermissions.register(c -> c.world() == world && c.y() == y(PUSH) + 1 && c.x() == x(PUSH)
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                a.click("UtilityPulse");
            }
            case 196 -> {
                veto.close();
                test(at(PUSH).count(0) == 23, "Refuse a protected receiver");
                a.click("UtilityPulse");
            }
            case 200 -> {
                test(at(PUSH).count(0) == 19 && at(offset(PUSH, Direction.UP)).count(0) == 4,
                    "Pusher respects quota / " + a.text("Notice"));
                a.click("UtilityRate");
            }
            case 204 -> a.click("UtilityRate");
            case 208 -> a.click("UtilityRun");
            case 212, 238, 262, 286, 306, 336, 358, 372, 396 -> a.dismiss();
            case 216 -> {
                put(PULL, Cabinet.DRAWER);
                above(PULL, Cabinet.CHEST);
                test(port(offset(PULL, Direction.UP)).insert(new ItemStack(TORCH, 9), false) == 9, "Source supplies");
                tool(PULL, "Puller");
            }
            case 232, 250, 282, 326, 354 -> a.click("UtilityPulse");
            case 236 -> {
                test(at(PULL).count(0) == 4 && at(offset(PULL, Direction.UP)).count(0) == 5,
                    "Pull one quota / " + a.text("Notice"));
                a.click("UtilityRun");
            }
            case 242 -> {
                put(SPRING, FLUID);
                above(SPRING, FLUID);
                tool(SPRING, "Spring");
            }
            case 254 -> {
                test(water(SPRING).amount() == 0 && water(offset(SPRING, Direction.UP)).insert("Water", 1000, false) == 1000,
                    "Require a water catalyst");
                a.click("UtilityPulse");
            }
            case 258 -> test(water(SPRING).amount() == 250, "Generate only 250 mB / " + a.text("Notice"));
            case 266 -> {
                put(GLASS, Cabinet.DRAWER);
                above(GLASS, FLUID);
                test(Blocks.place(world, x(GLASS), y(GLASS)-1, z(GLASS), FLUID, Direction.UP)
                    && water(offset(GLASS, Direction.UP)).insert("Water", 1000, false) == 1000
                    && water(offset(GLASS, Direction.DOWN)).insert("Lava", 1000, false) == 1000, "Supply opposing catalysts");
                tool(GLASS, "Obsidian");
            }
            case 290 -> {
                put(BIN, Cabinet.DRAWER);
                tool(BIN, "Provider");
            }
            case 305 -> test(a.text("Notice").contains("Creative") && !ItemStack.isEmpty(bar.getItemStack((short) 0)),
                "Refuse survival provider / " + a.text("Notice"));
            case 310 -> {
                var ore = new ItemStack(ORE);
                int size = ore.getItem().getMaxStack();
                for (int i = 0; i < 32; i++) if (port(BIN).insert(ore.withQuantity(size), false) != size) throw new AssertionError();
                test(Cabinet.toggleLock(world, BIN, a.ref().getUuid(), ore), "Lock overflow target");
                tool(BIN, "Overflow");
            }
            case 324 -> hold(new ItemStack(ORE, 3));
            case 330 -> a.click("UtilityPulse");
            case 333 -> {
                test(a.text("Notice").contains("Confirm") && bar.getItemStack((short) 0).getQuantity() == 3,
                    "Preview exact surplus / " + a.text("Notice"));
                a.click("UtilityPulse");
            }
            case 340 -> {
                test(ItemStack.isEmpty(bar.getItemStack((short) 0)) && at(BIN).count(0) == at(BIN).capacity(0), "Only discard surplus");
                put(COLLECT, Cabinet.DRAWER);
                tool(COLLECT, "Collector");
            }
            case 353 -> DroppedItems.drop(world, x(COLLECT)+.5, y(COLLECT)+1.35, z(COLLECT)+.5, new ItemStack(TORCH, 5));
            case 356 -> {
                test(at(COLLECT).count(0) == 4, "Collector respects the four-item quota");
                a.click("UtilityPulse");
            }
            case 360 -> {
                put(GAUGE, FLUID + "_2");
                test(water(GAUGE).insert("Water", 16000, false) == 16000, "Fill only first front");
                tool(GAUGE, "Signal");
            }
            case 367 -> a.click("UtilityCell");
            case 370 -> a.click("UtilityRun");
            case 376 -> {
                long creative = offset(BIN, Direction.EAST);
                put(creative, Cabinet.DRAWER);
                test(Cabinet.toggleLock(world, creative, a.ref().getUuid(), new ItemStack(ORE)), "Set type for provider");
                tool(creative, "Provider");
                var ref = a.ref().getReference();
                test(a.ref().getUuid().equals(new java.util.UUID(0,44)), "Only grant a test actor");
                PermissionsModule.get().addUserPermission(a.ref().getUuid(), java.util.Set.of(PermissionsModule.ROOT));
                Player.setGameMode(ref, GameMode.Creative, ref.getStore());
            }
            case 392 -> a.click("UtilityPulse");
            case 395 -> {
                test(count(ORE) == new ItemStack(ORE).getItem().getMaxStack() && at(offset(BIN, Direction.EAST)).contents().isEmpty(),
                    "Supply a creative copy without changing the store / " + a.text("Notice"));
                var ref = a.ref().getReference();
                Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
                PermissionsModule.get().removeUserPermission(a.ref().getUuid(), java.util.Set.of(PermissionsModule.ROOT));
            }
            case 399 -> {
                a.dismiss();
                test(port(BIN).insert(new ItemStack(ORE,3),true)==0, "Manual discard does not arm the pipe");
            }
            case 403 -> { setup(BIN); open(BIN); }
            case 407 -> a.click("Controls");
            case 411 -> a.click("Arrange");
            case 415, 427, 431, 459, 463 -> a.click("UtilityRun");
            case 419 -> {
                test(a.text("Notice").contains("PERMANENT LOSS") && a.text("UtilityRunText").contains("Confirm")
                    && port(BIN).insert(new ItemStack(ORE,3),true)==0, "Warning does not spend a delivery / " + a.text("Notice"));
                a.click("UtilityNext");
            }
            case 421, 423 -> a.click("UtilityNext");
            case 435 -> {
                test(a.text("UtilityRunText").contains("Armed") && port(BIN).insert(new ItemStack(ORE,3),false)==3
                    && at(BIN).count(0)==at(BIN).capacity(0), "Confirm destructive drawer overflow / " + a.text("Notice"));
                a.dismiss();
            }
            case 439 -> tool(GAUGE, "Overflow");
            case 443 -> a.click("UtilityNext");
            case 447 -> a.click("UtilityFit");
            case 451 -> a.click("Lock");
            case 455 -> test(water(GAUGE).insert("Water",17,true)==0, "Locked liquid needs fresh approval");
            case 467 -> {
                test(a.text("UtilityRunText").contains("Armed") && water(GAUGE).insert("Water",17,false)==17
                    && water(GAUGE).amount()==16000 && water(GAUGE).insert("Lava",17,false)==0,
                    "Confirmed liquid disposal keeps a full first cell and refuses another liquid / " + a.text("Notice"));
                a.click("UtilityNext");
            }
            case 471 -> {
                test(a.text("UtilityNextText").contains("3 / 3"), "Select third utility independently");
                hold(new ItemStack("Stowage_Drawer_Pusher"));
            }
            case 474 -> a.click("UtilityFit");
            case 478 -> {
                test(!ItemStack.isEmpty(bar.getItemStack((short)0)) && a.text("Notice").contains("Hold a plain"),
                    "An unreviewed hand replacement cannot pay the third socket");
                a.click("UtilityFit");
            }
            case 482 -> {
                test(a.text("UtilityFitText").contains("Pusher") && ItemStack.isEmpty(bar.getItemStack((short)0)),
                    "Third paid socket keeps the other two / " + a.text("Notice"));
                a.dismiss();
            }
            case 488 -> verify();
        }
    }
    void verify() {
        frames.verify();
        test(at(PUSH).count(0) == 0 && at(offset(PUSH, Direction.UP)).count(0) == 23 && at(PULL).count(0) == 9,
            "Scheduled transfer conserves stock");
        test(water(SPRING).amount() == 250 && at(GLASS).count(0) == 1
            && at(GLASS).sample().getItemId().equals("Stowage_Obsidian"), "Generator products");
        test(at(COLLECT).count(0) == 5, "Collect only neighbouring loose items");
        test(port(BIN).insert(new ItemStack(ORE,3),true)==3 && at(BIN).count(0)==at(BIN).capacity(0)
            && water(GAUGE).insert("Water",17,true)==17 && water(GAUGE).amount()==16000,
            "Explicit item and liquid overflow survive reload without changing either balance");
        var reading = SignalReadings.read(world, x(GAUGE), y(GAUGE), z(GAUGE), SignalReadings.Kind.FLUID);
        test(reading != null && reading.level() == 0 && reading.fraction() == .5, "Selected signal and total level");
        test(at(PRESS).count(0) == 1 && at(PRESS).capacity(0) == 8 * 41472
            && at(DOUBLE).count(0) == 8 && at(DOUBLE).count(1) == 0, "Persistent compact balances");
        test(at(ARMOURY).slots() == 4096 && at(ARMOURY).contents().size() == 2
            && axe().equals(port(ARMOURY).extract(1, item -> item.equals(axe()), true)), "Exact worn equipment after load");
        test(at(DRAWER).count(0) == 33 * new ItemStack(ORE).getItem().getMaxStack()
            && tank().amount() == 34000 && tank().capacity() == 128000, "Fitted item and fluid drawers survive");
        test(at(TRAY).reserved(7) && at(TRAY).excluded(7) && at(TRAY).displaySlot() == 7 && at(TRAY).displayTurn() == 1
            && at(TRAY).count(0) == 10 && port(TRAY).extract(25, item -> true, true).equals(new ItemStack(ORE, 10)),
            "Persistent tray design and contents");
    }
}
