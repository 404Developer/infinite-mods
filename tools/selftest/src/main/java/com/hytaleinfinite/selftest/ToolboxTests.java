package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MouseButtonEvent;
import com.hypixel.hytale.protocol.MouseButtonState;
import com.hypixel.hytale.protocol.MouseButtonType;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerMouseButtonEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.kinetic.workshop.ToolboxLinks;
import com.hytaleinfinite.kinetic.workshop.ToolboxPage;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Player damage, break and placement events followed by their real block-entity transitions. */
record ToolboxTests(SelfTest test, World world, Vector3i at) {
    private static final String ID = "Kinetic_Toolbox_Blue";

    private static void put(ItemContainer items, short slot, ItemStack stack) {
        if (ItemStack.isEmpty(stack)) items.removeItemStackFromSlot(slot, false);
        else items.setItemStackForSlot(slot, stack, false);
    }

    private static short packed(ItemContainer bag) {
        for (short i = 0; i < bag.getCapacity(); i++) if (Toolbox.packed(bag.getItemStack(i)) != null) return i;
        return -1;
    }

    private Toolbox box() { return Toolbox.at(world, at.x, at.y, at.z); }

    private boolean place(PretendPlayer visitor, ItemContainer bar, short slot, ItemStack stack, boolean creative) {
        put(bar, slot, stack);
        var ref = visitor.ref().getReference();
        var event = new PlaceBlockEvent(world.getChunkStore(), stack, new Vector3i(at), RotationTuple.NONE);
        ref.getStore().invoke(ref, event);
        if (event.isCancelled()) return false;
        if (!creative) put(bar, slot, null);
        return Blocks.place(world, at.x, at.y, at.z, ID, RotationTuple.NONE) && box() != null;
    }

    private void take(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var type = Blocks.type(world, at.x, at.y, at.z);
        var event = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(at), type);
        ref.getStore().invoke(ref, event);
        test.expect(!event.isCancelled() && Blocks.place(world, at.x, at.y, at.z, "air", RotationTuple.NONE),
            "lift the toolbox after the protection event");
    }

    void run(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var player = store.getComponent(ref, Player.getComponentType());
        var mode = player.getGameMode();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var active = hotbar.getActiveSlot();
        if (active < 0) hotbar.setActiveSlot((byte) 0, ref, store);
        var bar = hotbar.getInventory();
        short slot = hotbar.getActiveSlot();
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var original = new ItemStack[bag.getCapacity()];
        for (short i = 0; i < original.length; i++) original[i] = bag.getItemStack(i);
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        visitor.stand(at.x + 2.5, at.y, at.z + .5);
        Blocks.place(world, at.x, at.y - 1, at.z, "Rock_Stone", RotationTuple.NONE);
        var shafts = new ItemStack("Kinetic_Shaft", 19);
        var sample = new ItemStack("Ingredient_Crystal_Cyan", 4);
        Runnable finish = () -> {
            for (short i = 0; i < original.length; i++) put(bag, i, original[i]);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            if (player.getGameMode() != mode) Player.setGameMode(ref, mode, store);
            visitor.stand(before.x, before.y, before.z);
            then.run();
        };
        test.later(3, () -> {
            var tag = new ItemDisplayMetadata(Message.raw("Bridge kit"), Message.raw("East trestle"));
            var shell = new ItemStack(ID).withMetadata(ItemDisplayMetadata.KEYED_CODEC, tag);
            if (!test.expect(place(visitor, bar, slot, shell, false), "place a named blue toolbox")) {
                finish.run();
                return;
            }
            var box = box();
            test.expect(box.insert(shafts, false) == 19 && box.insert(sample, false) == 4 && box.cycle() == SideMode.OFF,
                "prepare two occupied drawers with automation disabled");
            var type = Blocks.type(world, at.x, at.y, at.z);
            var hit = new DamageBlockEvent(world.getChunkStore(), null, new Vector3i(at), type, 0, .1f);
            store.invoke(ref, hit);
            test.expect(hit.getDamage() == 1 && !hit.isCancelled(), "a bare hand can lift a toolbox in one strike");
            var tap = new DamageBlockEvent(world.getChunkStore(), shafts, new Vector3i(at), type, 0, .1f);
            store.invoke(ref, tap);
            test.expect(tap.getDamage() == 1 && !tap.isCancelled(), "one strike also works while holding supplies");
            var stopped = new DamageBlockEvent(world.getChunkStore(), sample, new Vector3i(at), type, 0, .1f);
            stopped.setCancelled(true);
            store.invoke(ref, stopped);
            test.expect(stopped.isCancelled() && stopped.getDamage() == .1f, "the toolbox respects a cancelled strike");
            var veto = new BreakBlockEvent(world.getChunkStore(), null, new Vector3i(at), type);
            store.invoke(ref, veto);
            veto.setCancelled(true);
            test.later(3, () -> {
                test.expect(box() == box && box.count(0) == 19 && packed(bag) == -1,
                    "a cancelled pickup leaves the real stock untouched and pays nothing");
                take(visitor);
            });
            test.later(7, () -> {
                var index = packed(bag);
                if (!test.expect(index >= 0 && box() == null, "receive one carried toolbox directly in inventory")) {
                    finish.run();
                    return;
                }
                var full = bag.getItemStack(index);
                ItemMetadataValidation.requireValid(full.getMetadata());
                var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(full, new ExtraInfo()), new ExtraInfo());
                var contents = Toolbox.packed(saved);
                test.expect(ID.equals(saved.getItemId()) && saved.getQuantity() == 1 && contents != null
                    && contents.count(0) == 19 && contents.count(1) == 4 && contents.mode() == SideMode.OFF
                    && "Bridge kit".equals(saved.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getName().getRawText()),
                    "the item codec keeps finish, name, mode and exact drawers");
                put(bag, index, null);
                test.expect(packed(bag) == -1 && place(visitor, bar, slot, saved, false)
                    && box().contents().equals(java.util.List.of(shafts, sample)) && box().mode() == SideMode.OFF,
                    "set down the only copy and recover the stocked drawers");
                if (box() == null) {
                    finish.run();
                    return;
                }
                take(visitor);
                for (short i = 0; i < bag.getCapacity(); i++) put(bag, i, new ItemStack("Rock_Stone"));
                test.later(5, () -> {
                    var ground = new SimpleItemContainer((short) 3);
                    for (var drop : DroppedItems.within(world, new Vector3d(at).sub(2, 1, 2), new Vector3d(at).add(3, 3, 3))) {
                        if (!drop.isValid()) continue;
                        var item = store.getComponent(drop, ItemComponent.getComponentType());
                        if (item != null && ID.equals(item.getItemStack().getItemId()))
                            DroppedItems.collect(world, drop, ContainerPort.of(ground));
                    }
                    var dropped = ground.getItemStack((short) 0);
                    test.expect(full.equals(dropped) && ItemStack.isEmpty(ground.getItemStack((short) 1)),
                        "when inventory is full a single sealed toolbox lands at the block");
                    if (!ItemStack.isEmpty(dropped)) {
                        Player.setGameMode(ref, GameMode.Creative, store);
                        var data = Toolbox.CODEC.encode(Toolbox.packed(dropped), new ExtraInfo()).asDocument();
                        var id = Codec.UUID_STRING.encode(java.util.UUID.randomUUID(), new ExtraInfo());
                        data.put("BoxId", id);
                        var template = dropped.withMetadata("KineticPackedToolbox", Codec.BSON_DOCUMENT, data);
                        test.expect(place(visitor, bar, slot, template, true) && template.equals(bar.getItemStack(slot))
                            && box().count(0) == 19 && box().count(1) == 4
                            && !id.equals(Toolbox.CODEC.encode(box(), new ExtraInfo()).asDocument().get("BoxId"))
                            && id.equals(Toolbox.CODEC.encode(Toolbox.packed(template), new ExtraInfo()).asDocument().get("BoxId")),
                            "creative placement keeps the sealed toolbox and gives each copy an independent link");
                    }
                    if (box() == null) {
                        finish.run();
                        return;
                    }
                    Player.setGameMode(ref, GameMode.Adventure, store);
                    for (short i = 0; i < bag.getCapacity(); i++) put(bag, i, null);
                    test.later(5, () -> drawers(visitor, bar, slot, finish));
                });
            });
        });
    }

    private void drawers(PretendPlayer visitor, ItemContainer bar, short active, Runnable finish) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var storage = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        var spare = (short) ((active + 1) % bar.getCapacity());
        var rock = new ItemStack("Rock_Stone", 8);
        var sample = new ItemStack("Ingredient_Crystal_Cyan", 4);
        put(storage, (short) 0, sample.withQuantity(5));
        put(storage, (short) 1, rock);
        var page = ToolboxPage.open(visitor.ref(), world, at);
        if (!test.expect(page != null, "open all eight stock drawers")) {
            finish.run();
            return;
        }
        visitor.keepUp(true);
        visitor.open(page);
        test.later(5, () -> {
            test.expect("Bridge kit".equals(visitor.text("Title")) && "19".equals(visitor.text("Count0"))
                && "4".equals(visitor.text("Count1")) && visitor.slots("Drawer7").size() == 4
                && visitor.slots("Belt").size() == bar.getCapacity(), "all four slots per drawer and the real hotbar appear");
            test.expect(visitor.hasPage() && ItemStack.isEmpty(bar.getItemStack(spare)),
                "a fresh drawer page has an empty destination · " + visitor.hasPage() + " / " + bar.getItemStack(spare));
            visitor.click("Belt", spare, false);
        });
        test.later(9, () -> visitor.click("Drawer1", 2, false));
        test.later(13, () -> {
            test.expect(visitor.hasPage() && visitor.text("Choice").equals("Drawer 2     /     Hotbar " + (spare + 1)),
                "choose by grid cell · " + visitor.hasPage() + " / " + visitor.text("Choice"));
            CanisterTests.FORBID.set(new Vector3i(at));
            visitor.click("Take");
        });
        test.later(16, () -> {
            CanisterTests.FORBID.remove();
            test.expect(ItemStack.isEmpty(bar.getItemStack(spare)) && box().count(1) == 4
                && "Toolbox unavailable".equals(visitor.text("Notice")),
                "a protection veto on an open drawer leaves stock and hotbar unchanged · " + visitor.text("Notice"));
            visitor.click("Take");
        });
        test.later(19, () -> {
            test.expect(sample.equals(bar.getItemStack(spare)) && ItemStack.isEmpty(bar.getItemStack(active))
                && box().count(1) == 0, "take only from the selected drawer into the chosen slot · " + visitor.text("Notice") + " / " + bar.getItemStack(spare) + " / " + box().count(1));
            visitor.click("Store");
        });
        test.later(22, () -> {
            test.expect(ItemStack.isEmpty(bar.getItemStack(spare)) && box().count(1) == 4,
                "return the chosen slot without moving other items");
            visitor.click("Drawer1", 0, true);
        });
        test.later(26, () -> {
            var links = store.getComponent(ref, ToolboxLinks.type());
            test.expect(links != null && links.size() == 1 && sample.equals(bar.getItemStack(spare))
                && "Unlink slot".equals(visitor.text("LinkText")), "right-clicking a drawer links the selected slot · " + visitor.text("Notice") + " / " + visitor.text("Choice") + " / " + visitor.text("LinkText"));
            visitor.click("Return");
        });
        test.later(30, () -> {
            var links = store.getComponent(ref, ToolboxLinks.type());
            test.expect(links != null && links.size() == 0 && box().count(0) == 19 && box().count(1) == 9
                && ItemStack.isEmpty(storage.getItemStack((short) 0)) && rock.equals(storage.getItemStack((short) 1))
                && ItemStack.isEmpty(bar.getItemStack(spare)), "return all matching items and end this box's links without touching stone · " + visitor.text("Notice") + " / " + box().count(1) + " / " + storage.getItemStack((short) 0));
            visitor.click("Close");
        });
        test.later(34, () -> wheel(visitor, bar, spare, finish));
    }

    private void wheel(PretendPlayer visitor, ItemContainer bar, short spare, Runnable finish) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var links = store.getComponent(ref, ToolboxLinks.type());
        visitor.input("Kinetic_Toolbox_Wheel", com.hypixel.hytale.protocol.InputActionTrigger.Started);
        test.later(6, () -> {
            visitor.input("Kinetic_Toolbox_Wheel", com.hypixel.hytale.protocol.InputActionTrigger.Completed);
            int choice = -1;
            for (int i = 0; i < 8; i++) if ("Bridge kit".equals(visitor.text("Name" + i))) choice = i;
            if (!test.expect(choice >= 0 && visitor.hasPage() && visitor.slots("Icon" + choice).contains("1 " + ID),
                "open the nearby wheel by key and see the named blue box · " + visitor.text("Name0") + visitor.slots("Icon0"))) {
                if (visitor.hasPage()) visitor.click("Close");
                test.later(3, finish);
                return;
            }
            visitor.click("Icon" + choice, 0, false);
            test.later(5, () -> {
                test.expect("Bridge kit".equals(visitor.text("Title")) && visitor.text("Count0").endsWith("19")
                    && visitor.text("Count1").endsWith("9") && visitor.text("Count7").equals("Empty"),
                    "show stocked and empty drawers around the wheel");
                visitor.click("Belt", spare, false);
            });
            test.later(10, () -> visitor.click("Icon1", 0, false));
            test.later(16, () -> {
                test.expect(links != null && links.size() == 1 && new ItemStack("Ingredient_Crystal_Cyan", 9)
                    .equals(bar.getItemStack(spare)) && box().count(1) == 0, "choose a drawer to refill the indicated slot");
                visitor.click("Unlink");
            });
            test.later(21, () -> {
                test.expect(links != null && links.size() == 0, "disconnect from the wheel");
                visitor.click("Back");
            });
            int target = choice;
            test.later(26, () -> visitor.click("Icon" + target, 0, true));
            test.later(31, () -> {
                test.expect(visitor.hasPage() && visitor.slots("Drawer0").contains("19 Kinetic_Shaft")
                    && visitor.text("Count1").equals("Empty"), "open a nearby toolbox directly from the wheel");
                visitor.stand(at.x + 12.5, at.y, at.z + .5);
            });
            test.later(36, () -> {
                test.expect(!visitor.hasPage(), "walking out of reach closes remote drawers");
                visitor.stand(at.x + 5.5, at.y, at.z + .5);
                pick(visitor, bar, finish);
            });
        });
    }

    private boolean middle(PretendPlayer visitor, Vector3i target) {
        var ref = visitor.ref().getReference();
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        var button = new MouseButtonEvent(MouseButtonType.Middle, MouseButtonState.Pressed, (byte) 1);
        var event = new PlayerMouseButtonEvent(ref, player, visitor.ref(), 0L, null, target, null,
            new org.joml.Vector2f(), button);
        HytaleServer.get().getEventBus().dispatchFor(PlayerMouseButtonEvent.class).dispatch(event);
        return event.isCancelled();
    }

    private void pick(PretendPlayer visitor, ItemContainer bar, Runnable finish) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var hotbar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var active = hotbar.getActiveSlot();
        var old = new Rotation3f(head.getRotation());
        head.setRotation(new Rotation3f());
        var aim = new Vector3d(BlockHit.eye(store, actor)).fma(4, new Vector3d(head.getDirection()));
        var target = new Vector3i((int) Math.floor(aim.x), (int) Math.floor(aim.y), (int) Math.floor(aim.z));
        var held = new ItemStack("Ingredient_Crystal_Cyan", 6);
        put(bar, active, held);
        var shafts = new ItemStack("Kinetic_Shaft", 19);
        test.expect(Blocks.place(world, target.x, target.y, target.z, "Kinetic_Shaft", RotationTuple.NONE),
            "aim at a shaft beyond the box");
        test.later(4, () -> {
            Player.setGameMode(actor, GameMode.Creative, store);
            test.expect(!middle(visitor, target) && box().count(0) == 19, "creative picking uses no stock");
            Player.setGameMode(actor, GameMode.Adventure, store);
            test.expect(!middle(visitor, at) && box().count(0) == 19, "ignore a client target off the server ray");
            var seen = com.hytaleinfinite.kinetic.workshop.WorkshopAim.find(world, actor, 10);
            var actual = Blocks.withoutState(Blocks.type(world, target.x, target.y, target.z));
            test.expect(target.equals(seen) && actual != null && actual.getItem() != null
                && "Kinetic_Shaft".equals(actual.getItem().getId()),
                "server crosshair matches target · " + target + " / " + seen + " / " + actual.getId()
                    + " / " + (actual.getItem() == null ? "-" : actual.getItem().getId())
                    + " / " + BlockHit.eye(store, actor) + " / " + head.getDirection());
            boolean picked = middle(visitor, target);
            short slot = hotbar.getActiveSlot();
            test.expect(picked && slot != active && shafts.equals(bar.getItemStack(slot))
                && held.equals(bar.getItemStack(active)) && box().count(0) == 0,
                "middle click takes real supplies and selects a free slot · " + picked + " / " + bar.getItemStack(slot));
            if (picked && shafts.equals(bar.getItemStack(slot))) {
                put(bar, slot, null);
                var mode = box().mode();
                while (!box().canInsert()) box().cycle();
                box().insert(shafts, false);
                while (box().mode() != mode) box().cycle();
            }
            hotbar.setActiveSlot(active, actor, store);
            test.later(10, () -> visitor.input("Kinetic_Toolbox_Pick", com.hypixel.hytale.protocol.InputActionTrigger.Started));
            test.later(16, () -> {
                test.expect(shafts.equals(bar.getItemStack(hotbar.getActiveSlot())) && box().count(0) == 0,
                    "the alternate key can also pick a block from a drawer");
                Blocks.place(world, target.x, target.y, target.z, "air", RotationTuple.NONE);
                head.setRotation(old);
                short chosen = hotbar.getActiveSlot();
                paint(visitor, bar, chosen, () -> {
                    hotbar.setActiveSlot(active, actor, store);
                    finish.run();
                });
            });
        });
    }

    private void move() {
        long home = BlockPos.pack(at.x, at.y, at.z);
        long away = BlockPos.offset(home, Direction.WEST);
        Blocks.place(world, at.x - 1, at.y, at.z, "air", RotationTuple.NONE);
        Blocks.place(world, at.x - 1, at.y - 1, at.z, "Rock_Stone", RotationTuple.NONE);
        var stock = BlockMotion.storage(world, home);
        if (!test.expect(BlockMotion.carryable(world, home) && stock != null && stock.getCapacity() == 32,
            "the named box exposes eight four-stack drawers to a moving workshop")) return;
        boolean[] ran = {false};
        test.expect(!StorageTransfer.carry(world, java.util.Map.of(home, away), () -> {
            ran[0] = stock.isEmpty();
            return false;
        }, () -> {}) && ran[0] && box().count(0) == 19 && box().mode() == SideMode.OFF,
            "aborted lift puts back the slots and casing");
        if (!test.expect(BlockMotion.carry(world, new long[]{home}, Direction.WEST) && box() == null && stock.isEmpty(),
            "a stocked toolbox moves and empties its old slots")) return;
        var there = Toolbox.at(world, at.x - 1, at.y, at.z);
        var moving = BlockMotion.storage(world, away);
        var stack = new ItemStack("Ingredient_Crystal_Pink", 8);
        var port = ContainerPort.of(moving);
        test.expect(there != null && there.count(0) == 19 && there.mode() == SideMode.OFF
            && port.insert(stack, false) == 8 && stack.equals(moving.getItemStack((short) 4))
            && port.insert(new ItemStack(ID), false) == 0
            && !moving.canAddItemStackToSlot((short) 8, stack, false, true),
            "shared storage keeps types separate, refuses nested boxes and reserves one drawer per item");
        test.expect(BlockMotion.carry(world, new long[]{away}, Direction.EAST)
            && box() != null && box().count(0) == 19 && box().count(1) == 8,
            "return the moving storage with its new cargo");
    }

    private void paint(PretendPlayer visitor, ItemContainer bar, short slot, Runnable finish) {
        test.expect(Toolbox.TINTS.size() == 17 && java.util.Set.copyOf(Toolbox.TINTS.values()).size() == 17,
            "sixteen colours and brass have separate pigments and shells");
        Toolbox.TINTS.forEach((material, id) -> test.expect(new ItemStack(material).isValid() && new ItemStack(id).isValid(),
            "live ingredients for " + id));
        var box = box();
        if (!test.expect(box != null && box.mode() == SideMode.OFF, "a named, automation-disabled box to paint")) {
            finish.run();
            return;
        }
        var shafts = new ItemStack("Kinetic_Shaft", 19);
        test.expect(shafts.equals(bar.getItemStack(slot)), "reuse the single stack picked from the box");
        var rotation = Blocks.rotation(world, at.x, at.y, at.z);
        visitor.open(ToolboxPage.open(visitor.ref(), world, at));
        test.later(5, () -> visitor.click("Store"));
        test.later(10, () -> {
            test.expect(box.count(0) == 19, "store real shafts in a box ready for a new finish");
            visitor.click("Link");
        });
        var ref = visitor.ref().getReference();
        var links = ref.getStore().getComponent(ref, ToolboxLinks.type());
        var paint = new ItemStack("Plant_Flower_Common_Lime", 2);
        short brush = (short) ((slot + 1) % bar.getCapacity());
        test.later(15, () -> {
            put(bar, brush, paint);
            visitor.click("Belt", brush, false);
        });
        test.later(20, () -> {
            test.expect(visitor.text("TintText").equals("Paint Lime"), "preview the chosen finish before spending a tint");
            visitor.click("Tint");
        });
        test.later(25, () -> {
            var now = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
            test.expect(now != null && "Kinetic_Toolbox_Lime".equals(now.getId()) && box() == box
                && paint.withQuantity(1).equals(bar.getItemStack(brush)) && box.mode() == SideMode.OFF
                && "Bridge kit".equals(visitor.text("Title")) && rotation.equals(Blocks.rotation(world, at.x, at.y, at.z)),
                "one pigment repaints in place and keeps name, facing, automation and component · " + visitor.text("Notice"));
            test.expect(links.size() == 1 && shafts.equals(bar.getItemStack(slot)), "the existing supply link survives");
            visitor.click("Tint");
        });
        test.later(30, () -> {
            test.expect(paint.withQuantity(1).equals(bar.getItemStack(brush)), "repeating the same colour costs nothing");
            visitor.click("Close");
        });
        String number = Integer.toString(slot + 1);
        test.later(42, () -> {
            test.expect(number.equals(visitor.tools.get("Ready" + number)), "a linked hotbar number lights up near the box · " + visitor.tools);
            visitor.stand(at.x + ToolboxLinks.range() + 2.5, at.y, at.z + .5);
        });
        test.later(54, () -> {
            test.expect(number.equals(visitor.tools.get("Away" + number)) && "".equals(visitor.tools.get("Ready" + number)),
                "the link stays numbered but dims outside refill range · " + visitor.tools);
            visitor.stand(at.x + 2.5, at.y, at.z + .5);
        });
        test.later(66, () -> {
            test.expect(number.equals(visitor.tools.get("Ready" + number)) && "".equals(visitor.tools.get("Away" + number)),
                "the same mark relights on return");
            visitor.open(ToolboxPage.open(visitor.ref(), world, at));
        });
        test.later(71, () -> visitor.click("Return"));
        test.later(76, () -> {
            test.expect(links.size() == 0 && box.count(0) == 19, "return stock through the repainted screen · " + box.count(0) + " / " + visitor.text("Notice"));
            visitor.click("Close");
        });
        test.later(84, this::move);
        test.later(89, () -> take(visitor));
        test.later(94, () -> {
            var bag = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            int shells = 0;
            for (short i = 0; i < bag.getCapacity(); i++) {
                var stack = bag.getItemStack(i);
                if (ItemStack.isEmpty(stack) || !stack.getItemId().startsWith(Toolbox.PREFIX)) continue;
                var saved = Toolbox.packed(stack);
                test.expect("Kinetic_Toolbox_Lime".equals(stack.getItemId()) && saved != null && saved.count(0) == 19,
                    "recoloured shell carries the stock on pickup");
                shells++;
            }
            test.expect(shells == 1, "no duplicate shell on repaint");
            int loose = 0;
            for (var drop : DroppedItems.within(world, new Vector3d(at).sub(2, 1, 2), new Vector3d(at).add(3, 3, 3))) {
                if (!drop.isValid()) continue;
                var item = ref.getStore().getComponent(drop, ItemComponent.getComponentType());
                if (item != null && item.getItemStack().getItemId().startsWith(Toolbox.PREFIX)) loose++;
            }
            test.expect(loose == 0, "a moving toolbox never scatters a spare shell");
            finish.run();
        });
    }
}
