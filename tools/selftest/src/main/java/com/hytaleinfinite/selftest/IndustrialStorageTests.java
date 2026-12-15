package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.storage.BulkStore;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import com.hytaleinfinite.circuitry.storage.TankPour;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Real harvest drops, both pipe directions, a blocked overflow and a complete player handoff. */
final class IndustrialStorageTests {
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STICK = "Ingredient_Stick";
    private static final int ROW = 4, PIPES = 11, TOUR = 20;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private ItemStack tankDrop, caseDrop, bulkDrop;
    private ItemPort oldCase, oldStore;
    private FluidPort oldTank;

    IndustrialStorageTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(13, this::fill);
        test.step(22, this::jam);
        test.step(31, this::harvest);
        test.step(38, this::collect);
        test.step(62, () -> pipeArrival(false));
        test.step(112, () -> pipeArrival(true));
        return 116;
    }

    private static <T> T saved(Codec<T> codec, T value) {
        return codec.decode(codec.encode(value, new ExtraInfo()), new ExtraInfo());
    }

    private void place(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private void clear() {
        for (int row : new int[]{ROW, PIPES, TOUR}) {
            for (int i = 1; i <= 26; i++) {
                for (int h = 1; h >= 0; h--) {
                    if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z + row))) {
                        place(i, h, row, "air");
                    }
                }
                if (Blocks.isClear(Blocks.type(world, x + i, y - 1, z + row))) {
                    place(i, -1, row, "Rock_Stone");
                }
            }
        }
    }

    private List<ItemStack> sweep() {
        var collector = new SimpleItemContainer((short) 64);
        // Harvest only the three devices in this lane. Dismantling the previous pipe and
        // player fixtures can release their contents elsewhere on the same floor.
        DroppedItems.collect(world, new Vector3d(x, y - 1, z + ROW - 2), new Vector3d(x + 19, y + 5, z + ROW + 3),
            ContainerPort.of(collector));
        return Containers.stacks(collector);
    }

    private void build() {
        sweep();
        place(3, 0, ROW, PortableTank.SMALL);
        place(9, 0, ROW, CarryCase.ITEM);
        place(15, 0, ROW, BulkStore.SMALL);
        place(21, 0, ROW, PortableTank.LARGE);
        place(24, 0, ROW, BulkStore.LARGE);
        place(3, 0, PIPES, PortableTank.SMALL);
        place(5, 0, PIPES, PortableTank.LARGE);
        place(4, 0, PIPES, "Circuitry_Fluid_Pipe");
        place(9, 0, PIPES, CarryCase.ITEM);
        place(11, 0, PIPES, BulkStore.SMALL);
        place(10, 0, PIPES, "Circuitry_Item_Pipe");
        place(20, 0, PIPES, BulkStore.SMALL);
        place(20, 1, PIPES, BulkStore.SMALL);
    }

    private int level(int dx, int dy, int row) {
        var meter = SignalReadings.read(world, x + dx, y + dy, z + row, SignalReadings.Kind.AUTO);
        return meter == null ? -1 : meter.level();
    }

    private void fill() {
        oldTank = FluidLookup.find(world, x + 3, y, z + ROW, EAST);
        oldCase = ItemLookup.find(world, x + 9, y, z + ROW, WEST);
        oldStore = ItemLookup.find(world, x + 15, y, z + ROW, NORTH);
        if (!test.expect(oldTank != null && oldCase != null && oldStore != null, "portable storage exposes typed ports")) {
            return;
        }
        test.expect(EnergyLookup.find(world, x + 3, y, z + ROW, WEST) == null
                && ItemLookup.find(world, x + 3, y, z + ROW, NORTH) == null
                && FluidLookup.find(world, x + 9, y, z + ROW, SOUTH) == null,
            "passive shells cannot attract the wrong cable or pipe");
        testTanks();
        testCase();
        testStores();
        var source = FluidLookup.find(world, x + 3, y, z + PIPES, EAST);
        var tray = ItemLookup.find(world, x + 9, y, z + PIPES, EAST);
        test.expect(source != null && tray != null && source.insert("Steam", 300, false) == 300
                && tray.insert(new ItemStack(STICK, 3), false) == 3, "stock both pipe lines");
        test.expect("circuitry.fluidRouting.pull".equals(turn(4, WEST))
                && "circuitry.routing.pull".equals(turn(10, WEST)), "both pipes pull from portable storage");
    }

    private void testTanks() {
        var tank = PortableTank.at(world, x + 3, y, z + ROW);
        var large = PortableTank.at(world, x + 21, y, z + ROW);
        test.expect(oldTank.capacity() == 16_000 && large != null && large.capacity() == 256_000
                && oldTank.insert("steam", 1, false) == 0 && oldTank.insert("Diesel", Integer.MAX_VALUE, true) == 16_000
                && oldTank.amount() == 0 && oldTank.insert("Diesel", 8_000, false) == 8_000
                && oldTank.insert("Water", 500, false) == 0 && level(3, 0, ROW) == 8,
            "tank capacities, case-sensitive fluid, simulated intake, type isolation and half-full signal");
        test.expect(FluidLookup.move(oldTank, FluidLookup.find(world, x + 3, y, z + ROW, DOWN), 300) == 0,
            "different faces cannot send a tank into itself");
        for (String fluid : List.of("Water", "Lava", "Naphtha", "Diesel", "CrudeOil", "HeavyOil", "Biofuel", "Steam")) {
            var copy = large.clone();
            test.expect(copy.insert(fluid, Integer.MAX_VALUE, false) == 256_000 && large.amount() == 0
                    && saved(PortableTank.CODEC, copy).extract(fluid, Integer.MAX_VALUE, false) == 256_000
                    && copy.extract(fluid, 256_000, false) == 256_000 && copy.fluid().isEmpty(),
                "a full reinforced reservoir saves and drains " + fluid);
        }
        StorageUse.adjust(world, x + 3, y, z + ROW);
        test.expect(oldTank.canInsert() && oldTank.extract("Diesel", 1, false) == 0, "inlet valve stops extraction");
        StorageUse.adjust(world, x + 3, y, z + ROW);
        test.expect(oldTank.canExtract() && oldTank.insert("Diesel", 1, false) == 0, "outlet valve stops insertion");
        StorageUse.adjust(world, x + 3, y, z + ROW);
        test.expect(tank.valve() == SideMode.OFF && !oldTank.canExtract() && level(3, 0, ROW) == 8
                && FluidLookup.find(world, x + 3, y, z + ROW, UP) == null,
            "sealed tank disables retained pipe handles and still reports its contents");
    }

    private static ItemStack charged(int count) {
        return new ItemStack(IRON, count).withMetadata(ItemEnergy.KEY, 713L);
    }

    private void testCase() {
        var tray = CarryCase.at(world, x + 9, y, z + ROW);
        for (String id : List.of(CarryCase.ITEM, BulkStore.SMALL, BulkStore.LARGE, PortableTank.SMALL, PortableTank.LARGE)) {
            var nested = new ItemStack(id, 1);
            test.expect(!tray.takes(nested) && oldCase.insert(nested, true) == 0 && oldCase.insert(nested, false) == 0
                    && oldStore.insert(nested, false) == 0, "no nested storage through an open menu or pipe for " + id);
        }
        var battery = ItemEnergy.with(new ItemStack("Circuitry_Battery"), 713, 100_000);
        test.expect(oldCase.insert(battery, true) == 1 && tray.used() == 0 && oldCase.insert(battery, false) == 1
                && tray.items().setItemStackForSlot((short) 17, new ItemStack(STICK, 6)).succeeded()
                && tray.used() == 2 && level(9, 0, ROW) > 0,
            "case menu and port share both trays");
        var saved = saved(CarryCase.CODEC, tray);
        var copy = tray.clone();
        copy.items().clear();
        test.expect(tray.used() == 2 && saved.used() == 2 && ItemEnergy.get(saved.items().getItemStack((short) 0)) == 713
                && saved.items().getItemStack((short) 17).getQuantity() == 6, "slot order and metadata survive independent saves");
        StorageUse.adjust(world, x + 9, y, z + ROW);
        test.expect(!oldCase.canExtract() && oldCase.canInsert(), "case can be a delivery-only endpoint");
        StorageUse.adjust(world, x + 9, y, z + ROW);
        test.expect(oldCase.canExtract() && !oldCase.canInsert(), "case can be a pickup-only endpoint");
        StorageUse.adjust(world, x + 9, y, z + ROW);
        test.expect(!oldCase.canExtract() && !oldCase.canInsert() && tray.takes(new ItemStack(STICK, 1)),
            "sealing automation leaves player access intact");
    }

    private BulkStore overflow(int dy) { return BulkStore.at(world, x + 20, y + dy, z + PIPES); }

    private void testStores() {
        var store = BulkStore.at(world, x + 15, y, z + ROW);
        var large = BulkStore.at(world, x + 24, y, z + ROW);
        test.expect(large.capacity() == 65_536 && store.capacity() == 8_192 && store.toggleLock(charged(1))
                && oldStore.insert(new ItemStack(IRON, 2), false) == 0 && oldStore.insert(charged(8), true) == 8
                && store.count() == 0 && oldStore.insert(charged(8), false) == 8
                && oldStore.extract(3, s -> false, false) == null && oldStore.extract(8, s -> true, false).getQuantity() == 8,
            "lock reserves the exact item variant without minting a sample");
        var saved = saved(BulkStore.CODEC, store);
        test.expect(saved.locked() && saved.count() == 0 && ItemEnergy.get(saved.sample()) == 713
                && oldStore.insert(new ItemStack(STICK, 1), false) == 0 && oldStore.insert(charged(7), false) == 7,
            "lock and exact filter survive a complete drain");
        var buffer = overflow(1);
        overflow(0).toggleLock(new ItemStack(STICK, 1));
        var unit = new ItemStack(IRON, 1);
        int maximum = unit.getItem().getMaxStack();
        for (int left = buffer.capacity(); left > 0; left -= maximum) {
            int request = Math.min(left, maximum);
            if (!test.expect(buffer.insert(unit.withQuantity(request), false) == request, "fill nominal buffer")) break;
        }
        test.expect(buffer.insert(unit, false) == 0 && buffer.extract(Integer.MAX_VALUE, s -> true, true).getQuantity() == maximum
                && buffer.count() == 8_192, "nominal limit and legal extraction size");
        StorageUse.adjust(world, x + 20, y + 1, z + PIPES);
        test.expect(buffer.insert(unit.withQuantity(maximum), false) == maximum && buffer.insert(unit, false) == 0,
            "overflow accepts at most one more stack");
    }

    private void jam() {
        var buffer = overflow(1);
        int maximum = new ItemStack(IRON).getItem().getMaxStack();
        var copy = saved(BulkStore.CODEC, buffer);
        test.expect(copy.overflow() && copy.queued() == maximum && copy.count() == 8_192 + maximum
                && level(20, 1, PIPES) == 15 && "Overflow".equals(Blocks.state(world, x + 20, y + 1, z + PIPES))
                && overflow(0).count() == 0, "blocked surplus is visible, bounded and saved");
        test.expect("Diesel4".equals(Blocks.state(world, x + 3, y, z + ROW))
                && "LockedLow".equals(Blocks.state(world, x + 15, y, z + ROW))
                && Inspector.inspect(world, x + 3, y, z + ROW).stream().anyMatch(line -> line.contains("Diesel")),
            "typed liquid gauge, type-lock light and probe match the stores");
        overflow(0).toggleLock(null);
    }

    private void harvest() {
        test.expect(sweep().isEmpty(), "storage harvest lane starts free of loose items");
        test.expect(overflow(0).count() == new ItemStack(IRON).getItem().getMaxStack()
                && overflow(1).count() == 8_192 && overflow(1).queued() == 0,
            "unblocking the outlet releases only the surplus, once");
        StorageUse.adjust(world, x + 20, y + 1, z + PIPES);
        for (int dx : new int[]{3, 9, 15}) {
            var at = new Vector3i(x + dx, y, z + ROW);
            var type = Blocks.type(world, at.x, at.y, at.z);
            var drops = type.getGathering().getBreaking();
            var section = Blocks.section(world, at.x, at.y, at.z);
            BlockHarvestUtils.naturallyRemoveBlock(at, type, section.getFiller(at.x, at.y, at.z),
                drops.getQuantity(), drops.getItemId(), drops.getDropListId(), 0,
                Blocks.sectionRef(world, at.x, at.y, at.z), world.getEntityStore().getStore(), world.getChunkStore().getStore());
        }
    }

    private void collect() {
        List<ItemStack> drops = sweep();
        tankDrop = drop(drops, PortableTank.SMALL);
        caseDrop = drop(drops, CarryCase.ITEM);
        bulkDrop = drop(drops, BulkStore.SMALL);
        var tank = PortableTank.unpack(tankDrop);
        test.expect(drops.size() == 3 && tank != null && tank.amount() == 8_000 && tank.valve() == SideMode.OFF
                && tank.fluid().equals("Diesel") && caseDrop != null && bulkDrop != null,
            "one exact portable drop per harvested storage block, no loose contents or duplicate shells, got "
                + drops.stream().map(s -> s.getQuantity() + " " + s.getItemId()).toList());
        test.expect(oldTank.extract("Diesel", 5, false) == 0 && oldCase.extract(1, s -> true, false) == null
                && oldStore.extract(1, s -> true, false) == null && oldStore.insert(charged(2), false) == 0,
            "cached handles cannot reclaim packed goods");
    }

    private static ItemStack drop(List<ItemStack> stacks, String id) {
        return stacks.stream().filter(s -> s.getQuantity() == 1 && id.equals(s.getItemId())).findFirst().orElse(null);
    }

    private String turn(int dx, Direction side) {
        return PipeInteraction.adjust(world, x + dx, y, z + PIPES, new BlockHit(side, .45 * side.dx, 0, 0));
    }

    private void pipeArrival(boolean back) {
        var sender = PortableTank.at(world, x + 3, y, z + PIPES);
        var receiver = PortableTank.at(world, x + 5, y, z + PIPES);
        var tray = CarryCase.at(world, x + 9, y, z + PIPES);
        var store = BulkStore.at(world, x + 11, y, z + PIPES);
        test.expect(sender.amount() == (back ? 300 : 0) && receiver.amount() == (back ? 0 : 300)
                && (back ? sender : receiver).fluid().equals("Steam")
                && store.count() == (back ? 0 : 3) && tray.used() == (back ? 1 : 0)
                && (!back || tray.items().getItemStack((short) 0).getQuantity() == 3),
            "typed fluid and items arrive intact through real pipes " + (back ? "on return" : "outbound"));
        for (int dx : new int[]{4, 10}) {
            if (back) {
                place(dx, 0, PIPES, "air");
            } else {
                turn(dx, WEST);
                turn(dx, WEST);
                turn(dx, EAST);
            }
        }
    }

    /** Use the actual player inventory and placement event. Adventure consumes the item as the game would. */
    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte slot = bar.getActiveSlot();
        if (slot < 0) bar.setActiveSlot((byte) 0, ref, store);
        var inventory = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var backup = new SimpleItemContainer(inventory.getCapacity());
        Containers.copy(inventory, backup);
        try {
            if (!test.expect(tankDrop != null && caseDrop != null && bulkDrop != null, "all portable drops reached the visitor")) {
                return;
            }
            inventory.clear();
            visitor.stand(x + 12.5, y + 1, z + TOUR + 1.5);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
            placeDrop(ref, 6, caseDrop, false, true);
            test.expect(CarryCase.at(world, x + 6, y, z + TOUR).used() == 0,
                "a cancelled placement cannot feed the next plain shell");
            placeDrop(ref, 9, caseDrop, false, false);
            var tray = CarryCase.at(world, x + 9, y, z + TOUR);
            test.expect(tray.used() == 2 && tray.automation() == SideMode.OFF
                    && ItemEnergy.get(tray.items().getItemStack((short) 0)) == 713
                    && tray.items().getItemStack((short) 17).getQuantity() == 6,
                "first and last slots, energy metadata and sealed mode return on Adventure placement");
            placeDrop(ref, 12, tankDrop, false, false);
            var tank = PortableTank.at(world, x + 12, y, z + TOUR);
            test.expect(tank.amount() == 8_000 && tank.fluid().equals("Diesel") && tank.valve() == SideMode.OFF,
                "a placed tank contains the harvested volume and valve position");
            StorageUse.adjust(world, x + 12, y, z + TOUR);
            canisters(ref, bar, tank);
            inventory.clear();
            Player.setGameMode(ref, GameMode.Creative, store);
            placeDrop(ref, 15, bulkDrop, true, false);
            var bulk = BulkStore.at(world, x + 15, y, z + TOUR);
            var active = bar.getActiveSlot();
            var hand = bar.getInventory();
            var plain = hand.getItemStack(active);
            test.expect(bulk.count() == 7 && bulk.locked() && ItemEnergy.get(bulk.sample()) == 713
                    && plain != null && new ItemStack(BulkStore.SMALL, 1).equals(plain),
                "Creative placement leaves an empty shell and restores just one payload");
            placeDrop(ref, 18, plain, true, false);
            test.expect(BulkStore.at(world, x + 18, y, z + TOUR).count() == 0,
                "placing the retained Creative shell again cannot duplicate its contents");
            hand.removeItemStackFromSlot(active, false);
            var pos = new Vector3i(x + 15, y, z + TOUR);
            test.expect(StorageUse.use(world, ref, pos, false) && bulk.count() == 0 && bulk.locked()
                    && charged(7).equals(hand.getItemStack(active)) && StorageUse.use(world, ref, pos, false)
                    && bulk.count() == 7 && ItemStack.isEmpty(hand.getItemStack(active))
                    && StorageUse.use(world, ref, pos, true) && !bulk.locked(),
                "manual withdrawal, deposit and unlocking conserve the charged stack in Creative");
        } finally {
            if (store.getComponent(ref, Player.getComponentType()).getGameMode() != mode) Player.setGameMode(ref, mode, store);
            inventory.clear();
            Containers.copy(backup, inventory);
            visitor.stand(origin.x, origin.y, origin.z);
            test.later(2, then);
        }
    }

    private void placeDrop(Ref<EntityStore> ref, int dx, ItemStack stack, boolean creative, boolean cancel) {
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        bar.getInventory().setItemStackForSlot(slot, stack, false);
        var pos = new Vector3i(x + dx, y, z + TOUR);
        var event = new PlaceBlockEvent(world.getChunkStore(), stack, pos, RotationTuple.NONE);
        store.invoke(ref, event);
        test.expect(!event.isCancelled(), "valid storage item passes placement checks at " + dx);
        if (cancel) event.setCancelled(true);
        if (!cancel && !creative) bar.getInventory().removeItemStackFromSlot(slot, false);
        place(dx, 0, TOUR, stack.getItemId());
    }

    private void canisters(Ref<EntityStore> ref, InventoryComponent.Hotbar bar, PortableTank tank) {
        var pos = new Vector3i(x + 12, y, z + TOUR);
        var inventory = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        short slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        for (short i = 0; i < inventory.getCapacity(); i++) {
            inventory.setItemStackForSlot(i, new ItemStack(STICK), false);
        }
        hand.setItemStackForSlot(slot, new ItemStack(FluidContainers.EMPTY, 2), false);
        test.expect(!StorageUse.use(world, ref, pos, false) && tank.amount() == 8_000 && hand.getItemStack(slot).getQuantity() == 2,
            "stacked canisters need room for the return before debiting the tank");
        inventory.clear();
        hand.setItemStackForSlot(slot, new ItemStack(FluidContainers.EMPTY, 1), false);
        test.expect(StorageUse.use(world, ref, pos, false) && tank.amount() == 7_000
                && FluidContainers.fluid(hand.getItemStack(slot)).equals("Diesel")
                && StorageUse.use(world, ref, pos, false) && tank.amount() == 8_000 && FluidContainers.empty(hand.getItemStack(slot)),
            "a canister receives and returns exactly 1,000 mB in hand");
        hand.setItemStackForSlot(slot, new ItemStack(FluidContainers.WATER), false);
        test.expect(!StorageUse.use(world, ref, pos, false) && tank.amount() == 8_000
                && FluidContainers.fluid(hand.getItemStack(slot)).equals("Water"), "wrong fluid never consumes a canister");
        hand.setItemStackForSlot(slot, new ItemStack(PortableTank.LARGE), false);
        test.expect(TankPour.transfer(world, ref, pos, WEST, false) && tank.amount() == 0
                && PortableTank.unpack(hand.getItemStack(slot)).amount() == 8_000
                && TankPour.transfer(world, ref, pos, WEST, true) && tank.amount() == 8_000
                && PortableTank.unpack(hand.getItemStack(slot)).amount() == 0,
            "one held tank draws through a targeted face and pours the same volume back");
    }
}
