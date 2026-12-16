package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.ArcanePage;
import com.hytaleinfinite.circuitry.arcane.Runes;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.ui.ChargeStationPage;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Inspect what reaches an open F menu, including changes that keep the same item ID and count. */
record MachineMenuTests(SelfTest test, World world, int x, int y, int z) {
    private static final int LOOM = 4, CHARGER = 11, ROW = 4;
    private static final String PICK = "Tool_Pickaxe_Iron";
    private static final String TEMPERED = PICK + "_Circuitry_Tempered";
    private static final String PRIVATE = "MachineMenuPrivate";
    private static final String DRILL_NAME = "Workshop drill";
    private static final String NOTES = "Return to the east shed.";

    int schedule() {
        test.step(0, this::clear);
        test.step(4, () -> {
            for (int dx : List.of(LOOM, CHARGER)) {
                test.place(x + dx, y, z + ROW + 2, "Rock_Stone", UP);
                test.place(x + dx, y + 1, z + ROW, dx == LOOM ? ArcaneMachines.LOOM : ChargeStations.ID, UP);
            }
        });
        return new ProductionGateTests(test, world, x, y, z).schedule();
    }

    private void clear() {
        for (int dx : List.of(LOOM, CHARGER)) {
            for (int dy = 4; dy >= 0; dy--) {
                for (int dz = ROW; dz <= ROW + 2; dz++) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private static ItemContainer save(ItemContainer items) {
        var saved = new SimpleItemContainer(items.getCapacity());
        Containers.copy(items, saved);
        items.clear();
        return saved;
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var start = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var storage = ref.getStore().getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
        var savedStorage = save(storage);
        var savedBar = save(bar);
        player.keepUp(true);
        var id = player.ref().getUuid();
        var slots = new LiveSlots();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (id.equals(who.getUuid()) && packet instanceof CustomPage page) slots.read(page);
        });
        // Schedule cleanup independently of all assertions, also on a missing block or page.
        test.later(154, () -> {
            PacketAdapters.deregisterOutbound(watcher);
            test.expect(!slots.leaked, "F menus keep server-only item data out of their grids");
            if (player.hasPage()) player.dismiss();
            storage.clear();
            bar.clear();
            Containers.copy(savedStorage, storage);
            Containers.copy(savedBar, bar);
            player.stand(start.x, start.y, start.z);
            clear();
            test.later(3, then);
        });
        test.later(96, () -> charge(player, slots, bar, storage));
        var pick = new ItemStack(PICK).withMetadata(PRIVATE, Codec.STRING, "workshop");
        storage.setItemStackForSlot((short) 0, pick);
        storage.setItemStackForSlot((short) 1, new ItemStack(ArcaneMachine.CRYSTAL));
        temper(player, slots, storage, pick);
    }

    private void temper(PretendPlayer player, LiveSlots slots, ItemContainer storage, ItemStack pick) {
        player.stand(x + LOOM + .5, y + 1, z + ROW + 2.5);
        var loom = ArcaneMachines.at(world, x + LOOM, y + 1, z + ROW);
        var block = BlockModule.getBlockEntity(world, x + LOOM, y + 1, z + ROW);
        var page = ArcanePage.placed(player.ref(), block, ArcaneMachine.Kind.RUNE);
        if (!test.expect(page != null && loom != null, "open the Rune Loom with F")) return;
        loom.setEnergy(6_000);
        String title = Format.name(pick.getItem(), player.ref().getLanguage()) + " · Temper I";
        int session = slots.opens.get() + 1;
        player.open(page);
        test.later(4, () -> {
            test.expect(slots.at("Storage", 0).is(PICK), "ordinary iron pick starts in storage");
            player.click("Storage", 0, false);
            player.click("Storage", 1, false);
        });
        test.later(9, () -> {
            test.expect(slots.at("Input0", 0).is(PICK) && slots.at("Input1", 0).is(ArcaneMachine.CRYSTAL)
                && slots.at("Storage", 0).empty(), "pick and rune appear in the loom trays");
            player.click("Start");
        });
        test.later(20, () -> test.expect(loom.progress() > 0 && slots.at("Output0", 0).empty(),
            "tempering starts before any finished pick is visible"));
        test.later(77, () -> {
            var result = loom.output().getItemStack((short) 0);
            var mark = Runes.mark(result);
            double max = pick.getMaxDurability() * 1.25;
            String full = Format.number((float) max);
            test.expect(mark != null && mark.action() == Runes.Action.TEMPER && mark.rank() == 1
                && TEMPERED.equals(result.getItemId()) && result.getDurability() == max && result.getMaxDurability() == max
                && result.getItem().getIcon() != null && !result.getItem().getIcon().isBlank()
                && !result.getItem().getIcon().equals(pick.getItem().getIcon())
                && "workshop".equals(result.getFromMetadataOrNull(PRIVATE, Codec.STRING))
                && loom.getAmount() == 0 && loom.input().isEmpty(), "one crystal and 6,000 E produce the distinct Temper I pick");
            test.expect(player.text("Selection").contains("Temper I") && player.text("Detail").contains(full + " / " + full)
                && !player.text("Detail").contains("→"),
                "open loom names the finished rank and shows its actual durability, saw "
                    + player.text("Selection") + " and " + player.text("Detail"));
            test.expect(slots.at("Input0", 0).empty() && slots.at("Input1", 0).empty(),
                "consumed loom ingredients clear their tooltips");
            checkPick(slots.at("Output0", 0), title, "loom output");
            player.click("Output0", 0, false);
        });
        test.later(84, () -> {
            checkPick(slots.at("Storage", 0), title, "player storage");
            test.expect(player.hasPage() && slots.opens.get() == session && slots.at("Output0", 0).empty()
                && loom.output().isEmpty() && Runes.mark(storage.getItemStack((short) 0)) != null,
                "take the inscribed pick without reopening the loom or leaving a stale output");
            player.click("Storage", 0, false);
        });
        test.later(90, () -> {
            checkPick(slots.at("Input0", 0), title, "reloaded loom input");
            test.expect(player.hasPage() && slots.opens.get() == session && slots.at("Storage", 0).empty(),
                "same loom session clears the carried name when the pick goes back in");
            player.click("Input0", 0, false);
        });
        test.later(93, () -> {
            test.expect(loom.input().isEmpty() && Runes.mark(storage.getItemStack((short) 0)) != null,
                "empty the loom before leaving");
            storage.clear();
            player.dismiss();
        });
    }

    private void checkPick(Slot slot, String title, String where) {
        test.expect(slot.is(TEMPERED) && title.equals(slot.name)
            && slot.description.contains("+25% maximum durability"), "Tempered pick tooltip in " + where + ", saw " + slot);
    }

    private void charge(PretendPlayer player, LiveSlots slots, ItemContainer bar, ItemContainer storage) {
        player.stand(x + CHARGER + .5, y + 1, z + ROW + 2.5);
        var station = ChargeStations.at(world, x + CHARGER, y + 1, z + ROW);
        var block = BlockModule.getBlockEntity(world, x + CHARGER, y + 1, z + ROW);
        var page = ChargeStationPage.placed(player.ref(), block);
        if (!test.expect(page != null && station != null, "open the Charge Station with F")) return;
        var label = new ItemDisplayMetadata(Message.raw(DRILL_NAME), Message.raw(NOTES));
        var drill = new ItemStack(Equipment.DRILL.id()).withMetadata(ItemDisplayMetadata.KEYED_CODEC, label);
        bar.setItemStackForSlot((short) 0, Equipment.toggle(Equipment.charged(drill, 1_000)));
        station.setEnergy(0);
        int session = slots.opens.get() + 1;
        player.open(page);
        test.later(4, () -> {
            checkDrill(slots, player, "Hotbar", "_Low", 1_000);
            player.click("Hotbar", 0, false);
        });
        // Stop at exact charges so that UI observations do not depend on tick order or transfer rate.
        test.later(9, () -> {
            test.expect(slots.at("Hotbar", 0).empty(), "drill leaves no hotbar label");
            checkDrill(slots, player, "Input", "_Low", 1_000);
            station.setEnergy(1_000);
        });
        test.later(15, () -> {
            checkDrill(slots, player, "Input", "_Low", 2_000);
            station.setEnergy(3_000);
        });
        test.later(25, () -> {
            checkDrill(slots, player, "Input", "_Half", 5_000);
            station.setEnergy(5_000);
        });
        test.later(42, () -> {
            checkDrill(slots, player, "Output", "_Full", 10_000);
            test.expect(slots.at("Input", 0).empty() && station.input().isEmpty() && station.getAmount() == 0,
                "charge completed once with no stale input meter");
            player.click("Output", 0, false);
        });
        test.later(49, () -> {
            checkDrill(slots, player, "Storage", "_Full", 10_000);
            var returned = storage.getItemStack((short) 0);
            test.expect(player.hasPage() && slots.opens.get() == session && slots.at("Output", 0).empty()
                && station.output().isEmpty() && Equipment.energy(returned) == 10_000 && Equipment.alternate(returned),
                "drill returns fully charged with its original mode in the same charger session");
            player.dismiss();
        });
    }

    private void checkDrill(LiveSlots slots, PretendPlayer player, String grid, String suffix, int charge) {
        var slot = slots.at(grid, 0);
        String meter = Format.number(charge) + " / 10,000 E";
        test.expect(slot.is(Equipment.DRILL.id() + suffix) && DRILL_NAME.equals(slot.name)
            && slot.description.contains(meter) && slot.description.contains("Follow ore seam")
            && slot.description.contains(NOTES) && slot.description.indexOf(" / ") == slot.description.lastIndexOf(" / "),
            grid + " shows one current drill meter " + meter + " with mode and custom label, saw " + slot);
        if (grid.equals("Input") || grid.equals("Output")) {
            test.expect(meter.equals(player.text("ItemEnergy")),
                "charger label agrees with " + meter + ", saw " + player.text("ItemEnergy"));
        }
    }

    private record Slot(String id, int quantity, String name, String description) {
        private static final BsonString BLANK = new BsonString("");

        static Slot read(BsonDocument slot) {
            var item = slot.get("ItemStack");
            var stack = item != null && item.isDocument() ? item.asDocument() : new BsonDocument();
            return new Slot(stack.getString("Id", BLANK).getValue(),
                stack.isNumber("Quantity") ? stack.getNumber("Quantity").intValue() : 0,
                slot.getString("Name", BLANK).getValue(), slot.getString("Description", BLANK).getValue());
        }

        boolean is(String item) { return quantity == 1 && item.equals(id); }
        boolean empty() { return id.isEmpty() && quantity == 0 && name.isEmpty() && description.isEmpty(); }
    }

    /** PretendPlayer records quantities. Retain the actual hover strings sent with each slot too. */
    private static final class LiveSlots {
        final AtomicInteger opens = new AtomicInteger();
        private final Map<String, List<Slot>> grids = new ConcurrentHashMap<>();
        volatile boolean leaked;

        void read(CustomPage page) {
            if (page.isInitial) {
                opens.incrementAndGet();
                grids.clear();
            }
            if (page.commands == null) return;
            for (var command : page.commands) {
                if (command.selector == null || !command.selector.endsWith(".Slots") || command.data == null) continue;
                if (command.data.contains(PRIVATE) || command.data.contains("CircuitryRune")) leaked = true;
                grids.put(command.selector, BsonDocument.parse(command.data).getArray("0").stream()
                    .map(value -> Slot.read(value.asDocument())).toList());
            }
        }

        Slot at(String grid, int index) {
            var row = grids.get("#" + grid + ".Slots");
            return row == null || index >= row.size() ? new Slot("missing", -1, "", "") : row.get(index);
        }
    }
}
