package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.ui.ChargeStationPage;
import com.hytaleinfinite.circuitry.ui.DronePage;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A private row in the delivery yard. The player visits only after the first flight has landed. */
record DroneScreenTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private static final int ROW = 24;
    private static final int SOURCE = 3, DEST = 9, DRILL = 15, LASER = 21, CHARGER = 25;
    private static final String STICK = "Ingredient_Stick";
    private static final String BANK = "Circuitry_Power_Bank";

    int schedule() {
        int link = 3 * world.getTps() + 65;
        int launch = link + (int) Math.ceil(DroneStation.STOW_SECONDS * world.getTps());
        test.step(0, this::clear);
        test.step(10, this::place);
        test.step(22, this::assemble);
        test.step(link, this::link);
        test.step((link + launch) / 2, () -> {
            for (int dx : new int[]{SOURCE, DEST}) {
                DroneStation pad = station(dx);
                var page = DronePage.open(InstrumentSnapshot.viewer(), world, pos(dx));
                test.expect(page != null && pad != null && pad.status() == DroneStation.Status.STOWING
                        && pad.stowProgress() > 0 && pad.stowProgress() < 1 && pad.cargoCount() == 0
                        && "Stowing drone".equals(InstrumentSnapshot.read(page).labels().get("#Status")),
                    "station " + dx + " reports stowing before it accepts a flight");
            }
        });
        test.step(launch + 20, () -> {
            inspect(SOURCE, DroneStation.Status.FLYING);
            inspect(DEST, DroneStation.Status.RECEIVING);
            test.expect(STICK.equals(station(SOURCE).sampleType()) && STICK.equals(station(DEST).sampleType()),
                "both ends of a flight can copy the cargo type after automatic dispatch");
        });
        int landed = launch + 5 * world.getTps();
        test.step(landed, () -> {
            DroneStation pad = station(DEST);
            if (test.expect(pad != null && pad.cargoCount() == 0 && count(pad.output(), STICK) == 7,
                    "the completed flight is in the receiving tray exactly once")) {
                test.expect(STICK.equals(pad.sampleType()) && station(SOURCE).sampleType().isEmpty(),
                    "only the receiving tray retains a sample after landing");
                var page = DronePage.open(InstrumentSnapshot.viewer(), world, pos(DEST));
                test.expect(page != null && InstrumentSnapshot.read(page).header(false),
                    "the station parks its courier on arrival");
            }
        });
        return landed + 1;
    }

    private Vector3i pos(int dx) {
        return new Vector3i(x + dx, y, z + ROW);
    }

    private DroneStation station(int dx) {
        return Transmission.at(world, x + dx, y, z + ROW);
    }

    private void clear() {
        for (int dx = 1; dx <= 26; dx++) {
            for (int dz = 21; dz <= 26; dz++) {
                for (int dy = 3; dy >= 0; dy--) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    private void place() {
        test.place(x + SOURCE, y, z + ROW, DronePage.ID, Direction.UP);
        test.place(x + DEST, y, z + ROW, DronePage.ID, Direction.UP);
        test.place(x + DRILL, y, z + ROW, MiningPage.DRILL, Direction.UP);
        test.place(x + LASER, y, z + ROW, MiningPage.LASER, Direction.UP);
        test.place(x + CHARGER, y, z + ROW, ChargeStationPage.ID, Direction.UP);
    }

    private void assemble() {
        var viewer = InstrumentSnapshot.viewer();
        test.expect(DronePage.open(viewer, world, pos(SOURCE)) == null
                && MiningPage.drill(viewer, world, pos(DRILL)) == null
                && MiningPage.laser(viewer, world, pos(LASER)) == null,
            "unfinished stations and miners refuse an operational menu");
        for (int dx : new int[]{SOURCE, DEST, DRILL, LASER}) {
            var parts = Assemblies.of(world).missing(x + dx, y, z + ROW);
            for (var part : parts) {
                long p = part.pos();
                test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), Direction.UP);
            }
        }
    }

    private void link() {
        var page = DronePage.open(InstrumentSnapshot.viewer(), world, pos(SOURCE));
        screens.checkFeed("a docked drone station", page, false);
        DroneStation sender = station(SOURCE);
        if (test.expect(sender != null && Transmission.link(world, BlockPos.pack(x + SOURCE, y, z + ROW),
                BlockPos.pack(x + DEST, y, z + ROW)), "the menu fixtures link through both completed stations")) {
            sender.input().setItemStackForSlot((short) 0, new ItemStack(STICK, 7));
            sender.insert(sender.cost(), false);
        }
    }

    private void inspect(int dx, DroneStation.Status expected) {
        DroneStation pad = station(dx);
        var page = DronePage.open(InstrumentSnapshot.viewer(), world, pos(dx).add(0, 0, -1));
        if (!test.expect(page != null && pad != null && pad.status() == expected,
                "a built frame opens the " + expected + " station")) {
            return;
        }
        screens.checkFeed("a drone in transit", page, true);
        var view = InstrumentSnapshot.read(page);
        test.expect(view.power() && view.header(true) && view.controls().containsAll(Set.of(
                "#Previous", "#Next", "#CopyFilter", "#ClearFilter", "#Storage", "#Hotbar", "#Faces", "#Dispatch",
                "#Input1", "#Input2", "#Input3", "#Output1", "#Output2", "#Output3")),
            "both ends bind channel, filter, six trays and six power faces");
        test.expect(view.labels().getOrDefault("#Cargo", "").contains("7")
                && view.labels().getOrDefault("#Used", "").equals(Format.number(pad.cost()) + " E")
                && view.labels().getOrDefault("#Route", "").contains(Format.number(pad.distance()))
                && ((int) (pad.progress() * 100) + "%").equals(view.labels().get("#Percent")),
            "both stations show the same parcel, trip cost, distance and live flight progress");
    }

    private static int count(ItemContainer items, String type) {
        return Containers.stacks(items).stream().filter(stack -> type.equals(stack.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private static ItemContainer stash(ItemContainer items) {
        ItemContainer copy = new SimpleItemContainer(items.getCapacity());
        Containers.copy(items, copy);
        items.clear();
        return copy;
    }

    /** Exercise server-bound page events with the existing connected test player. */
    static void use(SelfTest test, World world, PretendPlayer player, int x, int y, int z, Runnable then) {
        int row = z + ROW;
        int dest = x + DEST;
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var origin = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var inventory = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        var pad = Transmission.at(world, dest, y, row);
        var page = DronePage.open(player.ref(), world, new Vector3i(dest, y, row));
        var drill = MiningPage.drill(player.ref(), world, new Vector3i(x + DRILL, y, row));
        var laser = MiningPage.laser(player.ref(), world, new Vector3i(x + LASER, y, row));
        var charger = ChargeStationPage.placed(player.ref(), BlockModule.getBlockEntity(world, x + CHARGER, y, row));
        if (!test.expect(pad != null && page != null && drill != null && laser != null && charger != null,
                "the delivery yard has all four operational pages for player clicks")) {
            then.run();
            return;
        }
        var savedItems = stash(inventory);
        var savedHotbar = stash(hotbar);
        inventory.setItemStackForSlot((short) 2, new ItemStack(STICK, 3));
        inventory.setItemStackForSlot((short) 3, Equipment.charged(new ItemStack(BANK, 1), 0));
        player.keepUp(true);
        player.stand(dest + .5, y + 2, row + .5);
        player.open(page);
        test.later(3, () -> {
            test.expect(player.slots("Output1").equals(List.of("7 " + STICK)), "the player sees the delivered items");
            player.click("Faces");
            player.click("Dispatch");
            player.click("Previous");
            player.click("Storage", 2, true);
        });
        test.later(6, () -> {
            test.expect(pad.allFaces() && pad.direct() && "All faces".equals(player.text("FacesLabel"))
                    && "Direct dispatch".equals(player.text("DispatchLabel")),
                "the two cargo controls change the station and display the new settings");
            player.click("Faces");
            player.click("Dispatch");
            test.expect(pad.address() == 16 && player.text("Address").contains("16")
                    && player.slots("Input1").equals(List.of("1 " + STICK)) && count(inventory, STICK) == 2,
                "channel one wraps to sixteen and a right click loads one item");
            player.click("CopyFilter");
            player.click("Next");
        });
        test.later(9, () -> {
            test.expect(!pad.allFaces() && !pad.direct(), "restore split faces and paired flights without changing the trays");
            test.expect(pad.address() == 1 && STICK.equals(pad.filter()) && count(pad.input(), STICK) == 1
                    && !player.text("Filter").isBlank(), "copying the outbound item type does not consume its stack");
            var second = DronePage.open(InstrumentSnapshot.viewer(), world, new Vector3i(dest, y, row));
            test.expect(second != null && player.text("Filter").equals(InstrumentSnapshot.read(second).labels().get("#Filter")),
                "a second viewer sees the same saved filter");
            player.click("Storage", 3, false);
            player.click("Output1", 0, false);
        });
        test.later(12, () -> {
            test.expect(count(inventory, BANK) == 1 && count(pad.input(), BANK) == 0 && pad.output().isEmpty()
                    && count(inventory, STICK) + count(hotbar, STICK) == 9,
                "the filter rejects a bank and the collection click returns all seven items once");
            player.click("ClearFilter");
            player.click("Input1", 0, false);
            player.click("TopSide");
        });
        test.later(15, () -> {
            test.expect(pad.filter().isEmpty() && pad.input().isEmpty()
                    && count(inventory, STICK) + count(hotbar, STICK) == 10
                    && BlockSides.energy(world, dest, y, row, Direction.UP) == SideMode.OFF,
                "the player can clear the rule, reclaim the sample and stop top-side power");
            player.click("TopSide");
            player.click(BlockScreen.CLOSE);
        });
        test.later(18, () -> player.open(drill));
        test.later(21, () -> {
            player.click("Storage", 3, false);
            player.click("TopSide");
        });
        test.later(24, () -> {
            test.expect(player.slots("Output1").equals(List.of("")) && count(inventory, BANK) == 1
                    && BlockSides.energy(world, x + DRILL, y, row, Direction.UP) == SideMode.OFF,
                "the drill rejects an insertion but accepts a power-side click");
            player.click(BlockScreen.CLOSE);
        });
        test.later(27, () -> player.open(laser));
        test.later(30, () -> {
            test.expect(player.slots("Output3").equals(List.of("")) && player.seen().contains("#TopIdle"),
                "the idle laser exposes its third tray without an active beam");
            player.click("Storage", 3, false);
        });
        test.later(33, () -> {
            test.expect(count(inventory, BANK) == 1, "the laser's collection trays remain output-only");
            player.click(BlockScreen.CLOSE);
        });
        test.later(36, () -> {
            player.stand(x + CHARGER + .5, y + 1, row + 1.5);
            player.open(charger);
        });
        test.later(39, () -> {
            test.expect(player.slots("Storage").size() > 3 && ("1 " + BANK).equals(player.slots("Storage").get(3))
                    && player.slots("Input").equals(List.of("")), "the charger opens on the bank in storage and an empty socket");
            player.click("Storage", 2, false);
        });
        test.later(43, () -> {
            test.expect(player.hasPage() && player.slots("Input").equals(List.of("")) && count(inventory, STICK) == 10
                    && count(inventory, BANK) == 1, "ordinary sticks cannot occupy a service socket");
            // The labels of charged items are refreshed every two seconds, and that can fall on the step of a click.
            var labelled = inventory.getItemStack((short) 3);
            Equipment.updateMeters(inventory);
            test.expect(inventory.getItemStack((short) 3) == labelled, "a charge label that is right leaves its item alone");
            player.click("Storage", 3, false);
        });
        test.later(46, () -> {
            test.expect(player.slots("Input").equals(List.of("1 " + BANK)) && count(inventory, BANK) == 0
                    && player.text("ItemEnergy").contains("1,000,000"),
                "the charger accepts an empty power bank and shows its separate seven-digit capacity · "
                    + player.slots("Input") + " · " + count(inventory, BANK) + " · " + player.text("ItemEnergy"));
            player.click("Input", 0, false);
        });
        test.later(49, () -> {
            test.expect(player.slots("Input").equals(List.of("")) && count(inventory, BANK) + count(hotbar, BANK) == 1,
                "the player gets the exact bank back from the unpowered charger");
            player.click(BlockScreen.CLOSE);
        });
        test.later(52, () -> {
            test.expect(!player.hasPage(), "the last station closes with its fitted close button");
            inventory.clear();
            hotbar.clear();
            Containers.copy(savedItems, inventory);
            Containers.copy(savedHotbar, hotbar);
            player.stand(origin.x, origin.y, origin.z);
            then.run();
        });
    }
}
