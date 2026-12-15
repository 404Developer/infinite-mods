package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.protocol.FlyMode;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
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
        return 17;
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
        for (var kind : new Equipment[]{HELMET, HARNESS, GLOVES, GREAVES}) {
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
                        && SuitMode.of(saved) == (kind == HARNESS ? SuitMode.PRECISION : SuitMode.OFF)
                        && tooltip(saved, kind == HARNESS ? "precision" : "standby"),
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
                    && energy(worn.getItemStack(head)) == 84 : color.equals(light.getColorLight())
                    && energy(worn.getItemStack(head)) == 100), "the paid lamp respects any existing player light");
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
            test.expect(!user.isFlying(ref, store) && manager.getSettings().fly == FlyMode.Disabled
                    && energy(worn.getItemStack(chest)) == 0 && tooltip(worn.getItemStack(chest), "precision"),
                "depletion lands the visitor and removes the grant, keeping the selected mode");
            replace(worn, chest, null);
            motion.setMovementStates(grounded());
        });
        test.later(32, () -> {
            replace(worn, legs, item(GREAVES, 512));
            var state = new MovementStates();
            state.falling = true;
            state.fallingFar = true;
            visitor.stand(x + 6.5, y + 4, z + 6.5);
            motion.setMovementStates(state);
            user.setCurrentFallDistance(6);
        });
        test.later(34, () -> {
            test.expect(user.getCurrentFallDistance() == 0 && energy(worn.getItemStack(legs)) == 384,
                "the greaves alone pay for braking a hard fall");
            replace(worn, legs, null);
            visitor.stand(x + 6.5, y, z + 6.5);
            motion.setMovementStates(grounded());
        });
        test.later(37, () -> {
            replace(worn, chest, item(HARNESS, 6_000));
            motion.setMovementStates(launch());
        });
        test.later(39, () -> {
            test.expect(user.isFlying(ref, store), "the refitted flight pack can take off again");
            replace(worn, chest, null);
        });
        test.later(42, () -> {
            test.expect(!user.isFlying(ref, store) && manager.getSettings().fly == FlyMode.Disabled,
                "removing the airborne harness immediately revokes its flight");
            motion.setMovementStates(grounded());
            manager.getSettings().fly = FlyMode.Allowed;
            replace(worn, chest, item(HARNESS, 5_000));
        });
        test.later(45, () -> {
            test.expect(manager.getSettings().fly == FlyMode.Allowed && energy(worn.getItemStack(chest)) == 5_000,
                "a preexisting independent flight grant is left alone");
            replace(worn, chest, null);
        });
        test.later(48, () -> {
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
        test.later(52, () -> {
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
        test.later(54, () -> {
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
