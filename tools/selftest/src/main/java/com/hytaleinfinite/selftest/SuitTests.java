package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import org.joml.Vector3d;

import static com.hytaleinfinite.circuitry.equipment.Equipment.*;
import static com.hytaleinfinite.selftest.EquipmentTests.item;
import static com.hytaleinfinite.selftest.EquipmentTests.tooltip;

/** One charging socket, a clear landing pad and a visit from the shared simulated player. */
record SuitTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MARK = "SuitFixture";
    private static final short FIRST = 0;

    int schedule() {
        test.step(0, this::clear);
        test.step(3, this::place);
        test.step(8, this::carried);
        test.step(10, this::socket);
        test.step(16, this::finished);
        test.step(21, () -> {
            var pad = ChargeStations.at(world, x + 3, y, z + 3);
            var suit = pad.port(Direction.DOWN).extract(1, s -> of(s) == VECTOR, false);
            test.expect(fuel(suit) == 4_000 && energy(suit) == 0 && pad.inlet().amount() == 0
                && SuitMode.of(suit) == SuitMode.GLIDE, "Turbofuel fills a glider to the final mB without power");
        });
        return 22;
    }

    private void clear() {
        for (int dx = 3; dx <= 8; dx++) {
            for (int dz = 3; dz <= 8; dz++) {
                for (int dy = 9; dy >= -1; dy--) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        test.place(x + dx, y + dy, z + dz, "air", Direction.UP);
                    }
                }
            }
        }
    }

    private void place() {
        for (int dx = 3; dx <= 8; dx++) {
            for (int dz = 3; dz <= 8; dz++) {
                test.place(x + dx, y - 1, z + dz, "Rock_Stone", Direction.UP);
            }
        }
        test.place(x + 3, y, z + 3, ChargeStations.ID, Direction.UP);
    }

    private void carried() {
        for (var kind : new Equipment[]{HELMET, HARNESS, GLOVES, GREAVES, PULSE, VECTOR, ION, RUNNERS}) {
            var initial = item(kind, 0).withMetadata(MARK, Codec.INTEGER, 19);
            var mode = SuitMode.of(initial);
            test.expect(mode != SuitMode.OFF && SuitMode.of(toggle(initial)) != mode,
                kind + " has an independent right-click setting");
            for (int percent : new int[]{0, 1, 34, 67, 100}) {
                var band = percent == 0 ? "" : percent <= 33 ? "_Low" : percent <= 66 ? "_Half" : "_Full";
                long amount = kind.capacity() * percent / 100;
                var piece = charged(toggle(initial), amount);
                var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(piece, new ExtraInfo()), new ExtraInfo());
                var armor = saved.getItem().getArmor();
                test.expect(saved.isValid() && armor != null && armor.getArmorSlot().getValue() == SuitMode.slot(kind)
                        && saved.getItem().getMaxStack() == 1 && saved.getItemId().equals(kind.id() + band)
                        && saved.getItem().getInteractions().containsKey(InteractionType.Primary)
                        && saved.getItem().getInteractions().containsKey(InteractionType.Secondary),
                    kind + " " + percent + "% fits the correct socket with equip and mode bindings");
                test.expect(of(saved) == kind && energy(saved) == amount
                        && Integer.valueOf(19).equals(saved.getFromMetadataOrNull(MARK, Codec.INTEGER))
                        && SuitMode.of(saved) == (kind.jetpack() ? SuitMode.PRECISION : SuitMode.OFF)
                        && tooltip(saved, kind.jetpack() ? "precision" : "standby"),
                    kind + " " + percent + "% saves the exact charge, mode, description and other data");
            }
        }

        var armor = new SimpleItemContainer((short) 4);
        var bar = new SimpleItemContainer((short) 3);
        var storage = new SimpleItemContainer((short) 2);
        short chest = SuitMode.slot(HARNESS);
        short hands = SuitMode.slot(GLOVES);
        armor.setItemStackForSlot(chest, toggle(item(HARNESS, 0)));
        bar.setItemStackForSlot(FIRST, item(BANK, 1_500));
        test.expect(supply(armor, bar, storage) == 1_024 && energy(bar.getItemStack(FIRST)) == 476
                && energy(armor.getItemStack(chest)) == 1_024 && tooltip(armor.getItemStack(chest), "precision"),
            "a bank refills the worn harness and preserves precision mode");
        storage.setItemStackForSlot(FIRST, armor.getItemStack(chest));
        armor.setItemStackForSlot(chest, item(PACK, 999));
        test.expect(supply(armor, bar, storage) == 999 && energy(armor.getItemStack(chest)) == 0
                && energy(storage.getItemStack(FIRST)) == 2_023 && energy(bar.getItemStack(FIRST)) == 476,
            "a worn utility pack can recharge a stowed harness before using the bank");
        armor.setItemStackForSlot(hands, item(GLOVES, 800));
        bar.setItemStackForSlot(FIRST, toggle(item(DRILL, 9_600)));
        bar.setItemStackForSlot((short) 1, item(FORESTRY, 100));
        test.expect(supply(armor, bar, storage) == 512 && energy(armor.getItemStack(hands)) == 288
                && energy(bar.getItemStack(FIRST)) == 10_000 && alternate(bar.getItemStack(FIRST))
                && energy(bar.getItemStack((short) 1)) == 212,
            "gloves share one 512 E budget across powered tools without changing mode");
        armor.setItemStackForSlot(hands, toggle(armor.getItemStack(hands)));
        test.expect(supply(armor, bar, storage) == 0 && energy(armor.getItemStack(hands)) == 288,
            "off gloves cannot drain into tools or other wearables");
        for (var kind : new Equipment[]{HELMET, HARNESS, GLOVES, GREAVES}) {
            armor.setItemStackForSlot(SuitMode.slot(kind), item(kind, 0));
        }
        bar.setItemStackForSlot(FIRST, item(BANK, 1_024));
        test.expect(supply(armor, bar, storage) == 1_024 && energy(bar.getItemStack(FIRST)) == 0
                && energy(armor.getItemStack(SuitMode.slot(HELMET))) == 256
                && energy(armor.getItemStack(chest)) == 256 && energy(armor.getItemStack(hands)) == 256
                && energy(armor.getItemStack(SuitMode.slot(GREAVES))) == 256,
            "one bank pulse reaches all four empty pieces without starving the later slots");
        utilityPack();
        for (var kind : new Equipment[]{HARNESS, ION}) sharing(kind);
    }

    private void sharing(Equipment kind) {
        var armor = new SimpleItemContainer((short) 4);
        var bar = new SimpleItemContainer((short) 4);
        var storage = new SimpleItemContainer((short) 3);
        short chest = SuitMode.slot(kind);
        short hands = SuitMode.slot(GLOVES);
        var normal = fuelled(InductionTests.rank(item(kind, 16_000), 2), 969);
        replace(bar, FIRST, item(DRILL, 0));
        replace(armor, chest, normal);
        test.expect(supply(armor, bar, storage) == 0 && normal.equals(armor.getItemStack(chest)),
            kind + " preserves the original flight-only setting");
        var share = normal.withMetadata("CircuitrySharePower", Codec.BOOLEAN, true);
        var active = toggle(share);
        if (kind == ION) active = toggle(active);
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(active, new ExtraInfo()), new ExtraInfo());
        replace(armor, chest, saved);
        replace(armor, hands, toggle(item(GLOVES, GLOVES.capacity() - 100)));
        replace(bar, (short) 1, item(BATTERY, BATTERY.capacity() - 10));
        replace(bar, (short) 2, item(BANK, 200));
        replace(bar, (short) 3, toggle(item(BANK, 200)));
        replace(storage, FIRST, item(PACK, 100));
        replace(storage, (short) 1, item(FORESTRY, 1_000));
        replace(storage, (short) 2, new ItemStack(BATTERY.id(), 2));
        long sent = supply(armor, bar, storage);
        var pack = armor.getItemStack(chest);
        test.expect(sent == 1_134 && energy(pack) == 16_000 - sent && energy(armor.getItemStack(hands)) == GLOVES.capacity()
                && energy(bar.getItemStack(FIRST)) == 256 && energy(storage.getItemStack((short) 1)) == 1_256
                && energy(bar.getItemStack((short) 1)) == BATTERY.capacity() && energy(bar.getItemStack((short) 2)) == 200
                && energy(bar.getItemStack((short) 3)) == 456 && energy(storage.getItemStack(FIRST)) == 356
                && storage.getItemStack((short) 2).getQuantity() == 2,
            kind + " shares up to 256 E per item without charging its active hotbar supplier · " + sent);
        test.expect(SuitMode.of(pack) == (kind == ION ? SuitMode.GLIDE : SuitMode.PRECISION) && fuel(pack) == 969
                && Glyph.INDUCTION.level(pack) == 2 && Boolean.TRUE.equals(pack.getFromMetadataOrNull("CircuitrySharePower", Codec.BOOLEAN)),
            kind + " retains sharing, mode, fuel and induction across saving and distribution");
        storage.clear();
        bar.clear();
        replace(armor, hands, null);
        replace(bar, FIRST, item(DRILL, 1));
        replace(armor, chest, toggle(saved));
        test.expect(supply(armor, bar, storage) == 0 && energy(bar.getItemStack(FIRST)) == 1,
            kind + " Off suspends automatic power sharing");
        replace(armor, chest, charged(saved, 1_031));
        test.expect(supply(armor, bar, storage) == 7 && energy(bar.getItemStack(FIRST)) == 8
                && energy(armor.getItemStack(chest)) == 1_024 && supply(armor, bar, storage) == 0,
            kind + " reserves the final undiscounted flight pulse without wasting a partial transfer");
        replace(armor, chest, null);
        replace(armor, hands, saved);
        test.expect(supply(armor, bar, storage) == 0 && saved.equals(armor.getItemStack(hands)),
            kind + " cannot share from the wrong equipment slot");
        replace(armor, hands, null);
        replace(armor, chest, saved);
        replace(bar, FIRST, null);
        replace(bar, (short) 1, item(BANK, 512));
        test.expect(supply(armor, bar, storage) == 512 && energy(bar.getItemStack((short) 1)) == 0
                && energy(armor.getItemStack(chest)) == energy(saved) + 512 && supply(armor, bar, storage) == 0,
            kind + " never sends a hotbar bank its payment back");
        replace(armor, chest, saved);
        replace(bar, FIRST, item(MACE, 0));
        var listener = armor.registerChangeEvent(change -> {
            if (energy(armor.getItemStack(chest)) < energy(saved)) replace(armor, chest, saved);
        });
        try {
            test.expect(supply(armor, bar, storage) == 0 && energy(bar.getItemStack(FIRST)) == 0
                    && saved.equals(armor.getItemStack(chest)),
                kind + " ignores a rolled back supplier payment");
        } finally {
            listener.unregister();
        }
    }

    private void utilityPack() {
        var armor = new SimpleItemContainer((short) 4);
        var bar = new SimpleItemContainer((short) 3);
        var storage = new SimpleItemContainer((short) 5);
        short chest = SuitMode.slot(HARNESS);
        short hands = SuitMode.slot(GLOVES);
        var pack = item(PACK, 65_000);
        replace(armor, hands, pack);
        replace(bar, FIRST, item(MACE, 0));
        replace(storage, FIRST, item(RAILGUN, 0));
        test.expect(supply(armor, bar, storage) == 0 && pack.equals(armor.getItemStack(hands)),
            "a utility pack needs the chest socket, even when a foreign inventory allows it in the hands");
        replace(armor, hands, item(GLOVES, GLOVES.capacity()));
        replace(armor, chest, pack);
        replace(bar, (short) 1, item(BANK, 1_000));
        replace(bar, (short) 2, item(BATTERY, BATTERY.capacity() - 1).withMetadata(MARK, Codec.INTEGER, 19)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(Message.raw("Pump"), null)));
        replace(storage, (short) 1, item(HIGH_CAPACITY, 2_000));
        replace(storage, (short) 2, item(BATTERY, 500).withQuantity(2));
        replace(storage, (short) 3, toggle(item(BANK, 999_500)));
        replace(storage, (short) 4, item(PACK, 800));
        long moved = supply(armor, bar, storage);
        test.expect(moved == 50_501 && energy(armor.getItemStack(chest)) == 65_000 - moved
                && energy(armor.getItemStack(hands)) == GLOVES.capacity()
                && energy(bar.getItemStack(FIRST)) == 10_000 && energy(storage.getItemStack(FIRST)) == 10_000
                && energy(storage.getItemStack((short) 4)) == 10_800,
            "a worn pack serves each powered item at up to 10,000 E without a glove bottleneck · " + moved);
        test.expect(energy(bar.getItemStack((short) 1)) == 11_000 && energy(bar.getItemStack((short) 2)) == BATTERY.capacity()
                && Integer.valueOf(19).equals(bar.getItemStack((short) 2).getFromMetadataOrNull(MARK, Codec.INTEGER))
                && "Pump".equals(bar.getItemStack((short) 2).getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC)
                    .getName().getFormattedMessage().rawText)
                && energy(storage.getItemStack((short) 1)) == 12_000 && storage.getItemStack((short) 2).getQuantity() == 2
                && energy(storage.getItemStack((short) 3)) == BANK.capacity() && alternate(storage.getItemStack((short) 3)),
            "banks and single batteries accept only available room, preserving labels, modes and stacked cells");

        storage.clear();
        bar.clear();
        replace(armor, hands, null);
        replace(armor, chest, item(PACK, 1));
        replace(bar, FIRST, item(BANK, 0));
        test.expect(supply(armor, bar, storage) == 1 && supply(armor, bar, storage) == 0
                && energy(bar.getItemStack(FIRST)) == 1 && energy(armor.getItemStack(chest)) == 0,
            "a hotbar bank cannot feed its last unit back into its supplier");
        replace(armor, chest, pack);
        replace(bar, FIRST, item(MACE, 0));
        var listener = armor.registerChangeEvent(change -> {
            if (energy(armor.getItemStack(chest)) < energy(pack)) replace(armor, chest, pack);
        });
        try {
            test.expect(supply(armor, bar, storage) == 0 && energy(bar.getItemStack(FIRST)) == 0
                    && pack.equals(armor.getItemStack(chest)),
                "a concurrent rollback of the provider cannot mint charge in the receiving item");
        } finally {
            listener.unregister();
        }
        var backpack = new SimpleItemContainer((short) 2);
        var combined = new CombinedItemContainer(storage, backpack);
        var packedCells = new SimpleItemContainer((short) 1);
        replace(packedCells, FIRST, item(BATTERY, 999));
        var nested = new ItemStack("Furniture_Crude_Chest_Small").withMetadata("Contents", SimpleItemContainer.CODEC, packedCells);
        replace(bar, FIRST, null);
        replace(backpack, FIRST, nested);
        replace(backpack, (short) 1, item(HIGH_CAPACITY, 980_000));
        replace(armor, chest, item(PACK, 15_000));
        test.expect(supply(armor, bar, combined) == 10_000 && energy(armor.getItemStack(chest)) == 5_000
                && energy(backpack.getItemStack((short) 1)) == 990_000 && nested.equals(backpack.getItemStack(FIRST))
                && supply(armor, bar, combined) == 5_000 && energy(backpack.getItemStack((short) 1)) == 995_000
                && supply(armor, bar, combined) == 0 && nested.equals(backpack.getItemStack(FIRST)),
            "direct backpack cells receive the remaining supply and packed contents stay opaque");
    }

    private void socket() {
        var pad = ChargeStations.at(world, x + 3, y, z + 3);
        var port = ItemLookup.find(world, x + 3, y, z + 3, Direction.UP);
        if (!test.expect(pad != null && port != null, "a real charging station accepts suit deliveries")) {
            return;
        }
        var suit = toggle(item(HARNESS, HARNESS.capacity() - 2_048));
        test.expect(port.insert(suit, true) == 1 && pad.input().isEmpty() && port.insert(suit, false) == 1,
            "the service socket accepts one harness with no simulation side effects");
        pad.setEnergy(2_048);
    }

    private void finished() {
        var pad = ChargeStations.at(world, x + 3, y, z + 3);
        var port = ItemLookup.find(world, x + 3, y, z + 3, Direction.UP);
        var suit = port == null ? null : port.extract(1, stack -> of(stack) == HARNESS, false);
        test.expect(pad != null && pad.getAmount() == 0 && energy(suit) == HARNESS.capacity()
                && SuitMode.of(suit) == SuitMode.PRECISION && tooltip(suit, "precision")
                && pad.input().isEmpty() && pad.output().isEmpty(),
            "charge station automation returns one full harness in the same mode");
        var glider = fuelled(toggle(toggle(item(VECTOR, 0))), 3_827);
        test.expect(port.insert(glider, false) == 1 && pad.inlet().insert("Turbofuel", 173, false) == 173,
            "a glider carries its fuel and setting into the station");
    }

    private static void replace(ItemContainer items, short slot, ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            items.removeItemStackFromSlot(slot, false);
        } else {
            items.setItemStackForSlot(slot, stack, false);
        }
    }

    private static MovementStates grounded() {
        var state = new MovementStates();
        state.onGround = true;
        return state;
    }

    private static MovementStates launch() {
        var state = grounded();
        state.jumping = true;
        state.crouching = true;
        return state;
    }

    private static MovementStates hovering() {
        var state = new MovementStates();
        state.flying = true;
        return state;
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var user = store.getComponent(ref, Player.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
        var manager = store.getComponent(ref, MovementManager.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        if (!test.expect(user != null && bar != null && armor != null && motion != null
                && manager != null && manager.getSettings() != null && user.getGameMode() == GameMode.Adventure
                && manager.getSettings().fly == FlyMode.Disabled, "the visitor starts on foot in Adventure")) {
            then.run();
            return;
        }
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var previous = new MovementStates(motion.getMovementStates());
        double fall = user.getCurrentFallDistance();
        float horizontal = manager.getSettings().horizontalFlySpeed;
        float vertical = manager.getSettings().verticalFlySpeed;
        float speed = manager.getSettings().baseSpeed;
        var worn = armor.getInventory();
        var saved = new ItemStack[worn.getCapacity()];
        for (short i = 0; i < saved.length; i++) {
            saved[i] = worn.getItemStack(i);
            replace(worn, i, null);
        }
        short chest = SuitMode.slot(HARNESS);
        short head = SuitMode.slot(HELMET);
        short legs = SuitMode.slot(GREAVES);
        var oldLight = store.getComponent(ref, DynamicLight.getComponentType());
        var color = oldLight == null ? new ColorLight() : new ColorLight(oldLight.getColorLight());
        byte selected = bar.getActiveSlot();
        short slot = selected < 0 ? FIRST : selected;
        var hand = bar.getInventory().getItemStack(slot);
        var visitorBar = bar.getInventory();
        visitor.stand(x + 6.5, y, z + 6.5);
        motion.setMovementStates(grounded());
        replace(visitorBar, slot, item(HARNESS, 1_000));
        if (selected < 0) {
            bar.setActiveSlot((byte) slot, ref, store);
        }
        test.later(3, () -> {
            test.expect(EquipmentInteraction.activate(world, visitor.ref(), InteractionType.Secondary)
                    && SuitMode.of(visitorBar.getItemStack(slot)) == SuitMode.PRECISION
                    && energy(visitorBar.getItemStack(slot)) == 1_000
                    && !EquipmentInteraction.activate(world, visitor.ref(), InteractionType.Primary),
                "right click changes only the held suit setting and primary cannot mine");
            replace(visitorBar, slot, null);
            replace(worn, head, item(HELMET, 100));
            replace(worn, chest, item(HARNESS, 8_000));
        });
        test.later(6, () -> {
            var light = store.getComponent(ref, DynamicLight.getComponentType());
            test.expect(manager.getSettings().fly == FlyMode.Allowed && energy(worn.getItemStack(chest)) == 8_000,
                "equipping a charged harness permits flight without billing the ground");
            test.expect(light != null && (color.radius == 0 ? light.getColorLight().radius > 0
                    && energy(worn.getItemStack(head)) == 100 : color.equals(light.getColorLight())
                    && energy(worn.getItemStack(head)) == 100), "the passive lamp respects any existing player light");
            motion.setMovementStates(launch());
        });
        test.later(8, () -> {
            test.expect(user.isFlying(ref, store) && energy(worn.getItemStack(chest)) == 6_976
                    && user.getGameMode() == GameMode.Adventure,
                "a crouch jump takes off through native flight in Adventure for one paid pulse");
            visitor.stand(x + 6.5, y + 4, z + 6.5);
            motion.setMovementStates(hovering());
        });
        test.later(15, () -> {
            test.expect(energy(worn.getItemStack(chest)) == 5_952 && user.isFlying(ref, store),
                "hovering continues to use power without more input");
            var down = hovering();
            down.onGround = true;
            down.crouching = true;
            visitor.stand(x + 6.5, y, z + 6.5);
            motion.setMovementStates(down);
        });
        test.later(18, () -> {
            test.expect(!user.isFlying(ref, store) && energy(worn.getItemStack(chest)) == 5_952,
                "crouching onto the landing pad stops flight and stops billing");
            motion.setMovementStates(grounded());
            replace(worn, chest, null);
            replace(worn, head, null);
        });
        test.later(21, () -> {
            var light = store.getComponent(ref, DynamicLight.getComponentType());
            test.expect(manager.getSettings().fly == FlyMode.Disabled
                    && manager.getSettings().horizontalFlySpeed == horizontal && manager.getSettings().verticalFlySpeed == vertical
                    && manager.getSettings().baseSpeed == speed && (light == null ? color.radius == 0 : color.equals(light.getColorLight())),
                "removing the suit restores movement and light without changing walking speed");
            replace(worn, chest, toggle(item(HARNESS, 1_024)));
            motion.setMovementStates(launch());
        });
        test.later(23, () -> {
            test.expect(user.isFlying(ref, store) && energy(worn.getItemStack(chest)) == 512
                    && manager.getSettings().horizontalFlySpeed <= 4 && manager.getSettings().verticalFlySpeed <= 2.5f,
                "precision flight uses slower placement controls and half power");
            motion.setMovementStates(hovering());
        });
        test.later(30, () -> {
            test.expect(user.isFlying(ref, store) && energy(worn.getItemStack(chest)) == 0,
                "the second precision pulse still gives its full paid airtime at zero remaining charge");
        });
        test.later(35, () -> {
            test.expect(!user.isFlying(ref, store) && manager.getSettings().fly == FlyMode.Disabled
                    && energy(worn.getItemStack(chest)) == 0 && tooltip(worn.getItemStack(chest), "precision"),
                "depletion lands the visitor and removes the grant, keeping the selected mode");
            replace(worn, chest, null);
            motion.setMovementStates(grounded());
        });
        test.later(37, () -> {
            replace(worn, legs, item(GREAVES, 512));
            var state = new MovementStates();
            state.falling = true;
            state.fallingFar = true;
            visitor.stand(x + 6.5, y + 4, z + 6.5);
            motion.setMovementStates(state);
            user.setCurrentFallDistance(6);
        });
        test.later(39, () -> {
            test.expect(user.getCurrentFallDistance() == 0 && energy(worn.getItemStack(legs)) == 512,
                "the greaves absorb a hard landing without spending power");
            replace(worn, legs, null);
            visitor.stand(x + 6.5, y, z + 6.5);
            motion.setMovementStates(grounded());
        });
        test.later(42, () -> {
            replace(worn, chest, item(HARNESS, 6_000));
            motion.setMovementStates(launch());
        });
        test.later(44, () -> {
            test.expect(user.isFlying(ref, store), "the refitted flight pack can take off again");
            replace(worn, chest, null);
        });
        test.later(47, () -> {
            test.expect(!user.isFlying(ref, store) && manager.getSettings().fly == FlyMode.Disabled,
                "removing the airborne harness immediately revokes its flight");
            motion.setMovementStates(grounded());
            manager.getSettings().fly = FlyMode.Allowed;
            replace(worn, chest, item(HARNESS, 5_000));
        });
        test.later(50, () -> {
            test.expect(manager.getSettings().fly == FlyMode.Allowed && energy(worn.getItemStack(chest)) == 5_000,
                "a preexisting independent flight grant is left alone");
            replace(worn, chest, null);
        });
        test.later(53, () -> {
            test.expect(manager.getSettings().fly == FlyMode.Allowed, "unequipping leaves another grant intact");
            manager.getSettings().fly = FlyMode.Disabled;
            manager.update(visitor.ref().getPacketHandler());
            var station = ChargeStations.at(world, x + 3, y, z + 3);
            if (station != null) {
                station.setEnergy(25_000);
            }
            replace(worn, chest, toggle(toggle(item(HARNESS, 0))));
            visitor.stand(x + 3.5, y + .5, z + 3.5);
        });
        test.later(57, () -> {
            var piece = worn.getItemStack(chest);
            var station = ChargeStations.at(world, x + 3, y, z + 3);
            test.expect(station != null && station.occupied() && energy(piece) > 0
                    && energy(piece) <= 25_000 - station.getAmount() && tooltip(piece, "standby")
                    && manager.getSettings().fly == FlyMode.Disabled,
                "standing on the pad charges equipped armor without enabling a switched-off harness");
            if (station != null) {
                station.setEnergy(0);
            }
            replace(worn, chest, null);
            visitor.stand(x + 6.5, y, z + 6.5);
        });
        test.later(59, () -> {
            replace(worn, chest, fuelled(item(ION, 4_000), 240));
            replace(worn, legs, item(RUNNERS, 0));
            motion.setMovementStates(launch());
        });
        test.later(62, () -> {
            test.expect(user.isFlying(ref, store) && fuel(worn.getItemStack(chest)) == 180
                && energy(worn.getItemStack(chest)) == 4_000 && manager.getSettings().horizontalFlySpeed > 10,
                "turbo flight uses 60 mB instead of electricity and boosts speed");
            motion.setMovementStates(hovering());
        });
        test.later(70, () -> {
            test.expect(Math.abs(manager.getSettings().baseSpeed - speed * 1.2f) < .001,
                "spring leggings increase walking speed by one fifth without power");
            replace(worn, chest, null);
            replace(worn, legs, null);
            motion.setMovementStates(grounded());
        });
        test.later(81, () -> {
            test.expect(manager.getSettings().baseSpeed == speed && manager.getSettings().fly == FlyMode.Disabled,
                "removing the glider and leggings restores the native movement settings");
        });
        // Start just after passive renewal. Each charge check observes a single paid pulse.
        int phase = Math.floorMod(world.getTick() + 81 + visitor.ref().getUuid().hashCode(), world.getTps());
        int pulse = 81 + Math.floorMod(2 - phase, world.getTps());
        test.later(pulse, () -> {
            var vector = toggle(item(VECTOR, 225));
            replace(worn, chest, InductionTests.rank(Glyph.GUARD.raise(vector, false), 1));
            motion.setMovementStates(launch());
        });
        test.later(pulse + 2, () -> {
            var pack = worn.getItemStack(chest);
            test.expect(user.isFlying(ref, store) && energy(pack) == 1 && Glyph.GUARD.level(pack) == 1
                    && Glyph.INDUCTION.level(pack) == 1 && SuitMode.of(pack) == SuitMode.PRECISION,
                "Precision and Induction I stack on a Vector for a 224 E takeoff with Guard intact");
            replace(worn, chest, null);
            motion.setMovementStates(grounded());
        });
        test.later(pulse + 10, () -> {
            replace(worn, chest, InductionTests.rank(item(HARNESS, 641), 3));
            motion.setMovementStates(launch());
        });
        test.later(pulse + 12, () -> {
            test.expect(user.isFlying(ref, store) && energy(worn.getItemStack(chest)) == 1,
                "the Induction III flight harness takes off for 640 E with one E remaining");
            replace(worn, chest, null);
            motion.setMovementStates(grounded());
        });
        var velocity = store.getComponent(ref, Velocity.getComponentType());
        var priorSpeed = new Vector3d(velocity.getClientVelocity());
        test.later(pulse + 20, () -> {
            visitor.stand(x + 6.5, y + 4, z + 6.5);
            var glide = new MovementStates();
            glide.falling = true;
            glide.jumping = true;
            motion.setMovementStates(glide);
            velocity.setClient(new Vector3d(0, -3, 0));
            replace(worn, chest, InductionTests.rank(toggle(toggle(item(ION, 769))), 2));
        });
        test.later(pulse + 22, () -> {
            test.expect(energy(worn.getItemStack(chest)) == 1 && SuitMode.of(worn.getItemStack(chest)) == SuitMode.GLIDE,
                "a falling Ion glider with Induction II pays 768 E for one boost");
            replace(worn, chest, null);
            velocity.setClient(priorSpeed);
            visitor.stand(x + 6.5, y, z + 6.5);
            motion.setMovementStates(grounded());
        });
        test.later(pulse + 30, () -> {
            replace(worn, chest, InductionTests.rank(fuelled(item(PULSE, PULSE.capacity()), 80), 3));
            motion.setMovementStates(launch());
        });
        test.later(pulse + 32, () -> {
            var pack = worn.getItemStack(chest);
            test.expect(user.isFlying(ref, store) && energy(pack) == PULSE.capacity() && fuel(pack) == 40,
                "even with Induction III a Pulse launch burns 40 mB without drawing charge");
            replace(worn, chest, null);
            motion.setMovementStates(grounded());
        });
        test.later(pulse + 40, () -> {
            visitor.stand(x + 6.5, y + 4, z + 6.5);
            var glide = new MovementStates();
            glide.falling = true;
            glide.jumping = true;
            motion.setMovementStates(glide);
            velocity.setClient(new Vector3d(0, -3, 0));
            replace(worn, chest, toggle(toggle(item(VECTOR, VECTOR.electricPulse() - 1))));
        });
        test.later(pulse + 42, () -> {
            test.expect(energy(worn.getItemStack(chest)) == VECTOR.electricPulse() - 1,
                "an underfunded glide keeps its last units instead of buying a full impulse");
            replace(worn, chest, null);
            velocity.setClient(priorSpeed);
            visitor.stand(x + 6.5, y, z + 6.5);
            motion.setMovementStates(grounded());
        });
        int next = pulse + 48;
        int span = Math.max(1, world.getTps() / 5);
        for (var kind : new Equipment[]{PULSE, VECTOR, HARNESS, ION}) {
            test.later(next, () -> {
                replace(worn, chest, fuelled(item(kind, kind.electricPulse() - 1), kind.fuelPulse() - 1));
                motion.setMovementStates(launch());
            });
            test.later(next + 2, () -> {
                test.expect(!user.isFlying(ref, store) && manager.getSettings().fly == FlyMode.Disabled
                        && energy(worn.getItemStack(chest)) == kind.electricPulse() - 1
                        && fuel(worn.getItemStack(chest)) == kind.fuelPulse() - 1,
                    kind + " preserves both partial supplies when neither buys one flight pulse");
                replace(worn, chest, null);
                motion.setMovementStates(grounded());
            });
            next += 5;
            for (boolean turbo : new boolean[]{false, true}) {
                String label = kind + (turbo ? " final turbo" : " final electric");
                test.later(next, () -> {
                    replace(worn, chest, turbo ? fuelled(item(kind, 0), kind.fuelPulse()) : item(kind, kind.electricPulse()));
                    if (turbo) replace(worn, legs, item(RUNNERS, 0));
                    motion.setMovementStates(launch());
                });
                test.later(next + 2, () -> {
                    test.expect(user.isFlying(ref, store) && energy(worn.getItemStack(chest)) == 0
                            && fuel(worn.getItemStack(chest)) == 0, label + " pulse launches at exact payment");
                    if (user.isFlying(ref, store)) motion.setMovementStates(hovering());
                });
                test.later(next + span - 1, () -> {
                    float expected = (horizontal > 0 ? Math.min(10, horizontal) : 10) * kind.thrust() / 1.5f
                        * (turbo ? 1.2f * 2.5f : 1f);
                    test.expect(user.isFlying(ref, store) && manager.getSettings().fly == FlyMode.Allowed
                            && Math.abs(manager.getSettings().horizontalFlySpeed - expected) < .001,
                        label + " maintains the billed thrust to the end of the pulse");
                });
                test.later(next + span + 2, () -> {
                    test.expect(!user.isFlying(ref, store) && manager.getSettings().fly == FlyMode.Disabled,
                        label + " stops before it can fly on credit");
                    replace(worn, chest, null);
                    replace(worn, legs, null);
                    motion.setMovementStates(grounded());
                });
                next += span + 5;
            }
        }
        int half = Math.max(1, world.getTps() / 2);
        for (var kind : new Equipment[]{HARNESS, ION}) {
            test.later(next, () -> {
                var crouch = grounded();
                crouch.crouching = true;
                motion.setMovementStates(crouch);
                var pack = item(kind, 32_000);
                if (kind == ION) pack = fuelled(pack, 1_200);
                replace(visitorBar, slot, pack);
                test.expect(EquipmentInteraction.activate(world, visitor.ref(), InteractionType.Secondary)
                        && SuitMode.of(visitorBar.getItemStack(slot)) == SuitMode.FLIGHT
                        && Boolean.TRUE.equals(visitorBar.getItemStack(slot).getFromMetadataOrNull("CircuitrySharePower", Codec.BOOLEAN)),
                    kind + " crouch use enables sharing independently from the flight mode");
                replace(worn, chest, visitorBar.getItemStack(slot));
                replace(visitorBar, slot, item(DRILL, DRILL.capacity() - 256));
                motion.setMovementStates(launch());
            });
            test.later(next + 2, () -> motion.setMovementStates(hovering()));
            test.later(next + half + 3, () -> {
                var pack = worn.getItemStack(chest);
                long used = 32_000 - energy(pack) - 256;
                test.expect(user.isFlying(ref, store) && energy(visitorBar.getItemStack(slot)) == DRILL.capacity()
                        && (kind == ION ? fuel(pack) < 1_200 && used == 0 : used > 0 && used % 1_024 == 0),
                    kind + " recharges a carried drill in flight with the correct electric or turbo cost · " + used);
                replace(worn, chest, null);
                replace(visitorBar, slot, pack);
                var crouch = grounded();
                crouch.crouching = true;
                motion.setMovementStates(crouch);
                test.expect(EquipmentInteraction.activate(world, visitor.ref(), InteractionType.Secondary)
                        && SuitMode.of(visitorBar.getItemStack(slot)) == SuitMode.FLIGHT
                        && !Boolean.TRUE.equals(visitorBar.getItemStack(slot).getFromMetadataOrNull("CircuitrySharePower", Codec.BOOLEAN)),
                    kind + " crouch use restores flight-only mode");
                replace(visitorBar, slot, null);
                motion.setMovementStates(grounded());
            });
            next += half + span + 8;
        }
        test.later(next, () -> {
            for (short i = 0; i < saved.length; i++) {
                replace(worn, i, saved[i]);
            }
            replace(visitorBar, slot, hand);
            if (selected < 0) {
                bar.setActiveSlot(selected, ref, store);
            }
            motion.setMovementStates(previous);
            user.setCurrentFallDistance(fall);
            visitor.stand(before.x, before.y, before.z);
            then.run();
        });
    }
}
