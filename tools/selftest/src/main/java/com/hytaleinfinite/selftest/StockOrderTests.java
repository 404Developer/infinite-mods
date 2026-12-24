package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.freight.CraftOrder;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.OrderLabel;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe;
import com.hytaleinfinite.kinetic.tutorial.RecipeIndex;
import com.hytaleinfinite.kinetic.freight.FreightAccess;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockProgram;
import com.hytaleinfinite.kinetic.freight.StockProgram.Command;
import com.hytaleinfinite.kinetic.freight.StockPeripherals;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import com.hytaleinfinite.kinetic.ui.FreightScreen;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
import org.joml.Vector3i;

/** Continue with the reader, packager, supply and player from FreightScreenTests. */
record StockOrderTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String COPPER = "Ingredient_Bar_Copper";

    private Freight requester() { return Freight.at(world, x - 2, y, z); }
    private Freight supplier() { return Freight.at(world, x, y, z); }
    private ItemVault vault() { return ItemVault.at(world, x, y, z + 1); }

    private boolean trigger() { return FreightSystem.trigger(world, x - 2, y, z); }
    private int signal() {
        var value = SignalReadings.read(world, x - 2, y, z, SignalReadings.Kind.ACTIVITY);
        return value == null ? -1 : value.level();
    }

    private Freight reload(Freight f) {
        var encoded = Freight.CODEC.encode(f, new ExtraInfo());
        test.expect(encoded.equals(Freight.CODEC.encode(f.clone(), new ExtraInfo())), "order and result survive cloning");
        return Freight.CODEC.decode(encoded, new ExtraInfo());
    }

    private void drain() {
        var stock = vault();
        for (int i = 0; i < ItemVault.SLOTS && stock.extract(999, s -> true, false) != null; i++) { }
    }

    private void supply(ItemStack line) {
        int left = line.getQuantity();
        while (left > 0) {
            int count = Math.min(left, line.getItem().getMaxStack());
            if (!test.expect(vault().insert(line.withQuantity(count), false) == count, "deposit real order stock")) return;
            left -= count;
        }
    }

    private void large() {
        drain();
        var paper = new ItemStack(ShoppingListUse.ITEM);
        var lot = new ItemStack(COPPER, 256).withMetadata("Lot", Codec.INTEGER, 61);
        var lines = List.of(new ItemStack(STICK, 256), new ItemStack(IRON, 256), lot);
        lines.forEach(this::supply);
        var nine = java.util.stream.IntStream.range(0, 9)
            .mapToObj(i -> lot.withMetadata("Lot", Codec.INTEGER, i)).toList();
        test.expect(nine.equals(ShoppingListUse.read(ShoppingListUse.write(paper, nine)))
            && List.of(lot.withQuantity(4096)).equals(ShoppingListUse.read(ShoppingListUse.write(paper, List.of(lot.withQuantity(4096)))))
            && ShoppingListUse.write(paper, List.of(lot.withQuantity(4097))) == null
            && ShoppingListUse.write(paper, List.of(lot, lot.withQuantity(2))) == null
            && ShoppingListUse.write(paper, List.of(new ItemStack(Parcel.LARGE))) == null
            && ShoppingListUse.write(paper, List.of(paper)) == null,
            "accept nine distinct 256-unit instructions and reject oversized, duplicate and nested lines");
        test.expect(requester().order(ShoppingListUse.write(paper, lines)) && !requester().allowPartial()
            && signal() == 0 && reload(requester()).orderLines().equals(lines) && trigger(),
            "a large, exact three-line request has no physical overstack");
    }

    private void checkLarge() {
        var press = supplier();
        var saved = reload(press);
        test.expect(vault().contents().isEmpty() && saved.contents().equals(press.contents())
            && saved.contents().size() == 2 && saved.contents().stream().allMatch(Parcel::box),
            "one source ships two saved packages without leaving duplicate loose cargo");
        var port = ItemLookup.find(world, x, y, z, null);
        for (var expected : saved.contents()) {
            var box = port.extract(1, Parcel::box, false);
            test.expect(expected.equals(box) && "12".equals(Parcel.destination(box)) && Parcel.contents(box).size() <= 9
                && Parcel.contents(box).stream().allMatch(s -> s.getQuantity() <= Math.min(64, s.getItem().getMaxStack())),
                "extract only legal physical stacks with the requested address");
        }
        var items = saved.contents().stream().flatMap(box -> Parcel.contents(box).stream()).toList();
        for (var line : requester().orderLines()) {
            test.expect(items.stream().filter(s -> line.equals(s.withQuantity(256))).mapToInt(ItemStack::getQuantity).sum() == 256,
                "each exact variant totals 256 across packages");
        }
        test.expect(press.contents().isEmpty() && requester().activity() == 0 && signal() == 15
            && reload(requester()).lastSuccess() && trigger(), "the last successful result stays high after the animation");
    }

    private void programs(PretendPlayer player, Freight link, Runnable then) {
        var id = player.ref().getUuid();
        var other = java.util.UUID.randomUUID();
        long pos = BlockPos.pack(x - 3, y, z);
        for (String bad : List.of("GOTO 49", "WAIT 0", "DIV 0", "MOD 0", "CALL 0 0 0 bad/name", "CALL 1 0 0 ADD 0 1 2 3 4", "SET $AA", "STORE 1", "SET 2147483648", "DO 0 0 1 MISSING", "READ 16 0 1 RPM",
                "ORDER 0 Ingredient_Stick Home", "COUNT No_Such_Resource", "STOP\nGOTO 1", "X".repeat(113))) {
            String reason = StockProgram.check(List.of("# setup", bad));
            test.expect(reason != null && reason.startsWith("Line 2"), "reject invalid stock instruction at its physical line " + bad);
        }
        test.expect(StockProgram.check(java.util.Collections.nCopies(49, "")) != null
            && StockProgram.check(List.of("READ 1 0 0 RPM", "DO 0 1 0 PULSE", "TRIGGER 1 0 -1", "SHOW -5 0 0 RPM $",
                "LEVEL 0 0 -5 $", "RPM 0 -1 0 96", "ANGLE 0 -1 0 -30", "WAIT 3600", "GOTO 48")) == null,
            "bounded workshop instructions accept relative targets, labels and loops");
        var program = List.of("COUNT " + STICK, "STORE S", "IF >= 8 GOTO 5", "STOP",
            "SUB 4", "STORE O", "ORDER $O " + STICK + " Ore House", "WAIT 2", "COUNT " + STICK, "STOP");
        supply(new ItemStack(STICK, 11));
        var edit = StockProgram.edit(world, pos, link, id, 0, program, Command.RUN);
        if (!test.expect(edit.saved(), "builder starts a checked stock order · " + edit.message())) return;
        var initial = StockProgram.read(link, id);
        test.expect(initial.revision() != 0 && initial.running() && initial.lines().equals(program)
            && StockProgram.read(link, other) == null
            && !StockProgram.edit(world, pos, link, other, initial.revision(), List.of(), Command.STOP).saved()
            && !StockProgram.edit(world, pos, link, id, 0, List.of(), Command.SAVE).saved(),
            "public ledger access grants no program access and old drafts cannot clear a new program");
        test.when(() -> StockProgram.read(link, id).row() == 9, 180, () -> {
            var restored = reload(link);
            var saved = StockProgram.read(restored, id);
            test.expect(Integer.valueOf(11).equals(StockProgram.variable(restored, id, 's'))
                    && Integer.valueOf(7).equals(StockProgram.variable(restored, id, 'O'))
                    && StockProgram.variable(restored, other, 'O') == null,
                "the physical link keeps its original count and computed order size private across a reload");
            test.expect(saved.running() && saved.row() == 9 && saved.value() == 7 && saved.lines().equals(program)
                && saved.revision() != initial.revision() && saved.status().contains("Waiting"),
                "saved progress resumes after the shipment and remembers the two second wait");
            test.when(() -> !StockProgram.read(link, id).running(), 130, () -> {
                var box = ItemLookup.find(world, x, y, z, null).extract(1, Parcel::box, false);
                test.expect(StockProgram.read(link, id).value() == 4 && supplier().contents().isEmpty()
                    && vault().contents().equals(List.of(new ItemStack(STICK, 4)))
                    && box != null && "Ore House".equals(Parcel.destination(box))
                    && Parcel.contents(box).equals(List.of(new ItemStack(STICK, 7))),
                    "a program packed one real order, waited and counted the remaining loaded stock");
                drain();
                test.expect(Blocks.place(world, x - 4, y - 1, z, "Rock_Stone", RotationTuple.NONE)
                    && Blocks.place(world, x - 4, y, z, "Kinetic_Analog_Lever", RotationTuple.NONE),
                    "place a local workshop target for the program");
                var actions = List.of("SET 2147483647", "MUL 2", "MIN 13", "MOD 10", "STORE A", "MAX 8",
                    "MUL $A", "DIV 3", "ADD 1", "STORE L", "SET 1", "LEVEL -1 0 0 $L", "READ -1 0 0 LEVEL",
                    "IF = $L GOTO 13", "STOP");
                test.expect(StockProgram.edit(world, pos, link, id, initial.revision(), actions, Command.RUN).saved(),
                    "start a bounded loop against a workshop device");
                test.later(152, () -> {
                    var state = StockProgram.read(link, id);
                    test.expect(state.running() && state.value() == 9 && state.row() >= 13
                        && StockProgram.edit(world, pos, link, id, state.revision(), List.of("bad"), Command.STOP).saved(),
                        "write and read an analog lever, then stop even with an invalid draft · " + state);
                    var paused = StockProgram.read(link, id);
                    test.expect(!paused.running() && paused.lines().equals(actions)
                        && StockProgram.edit(world, pos, link, id, paused.revision(), List.of(), Command.SAVE).saved()
                        && StockProgram.read(link, id).lines().isEmpty(), "stopping keeps source and saving an empty draft removes it");
                    Blocks.place(world, x - 4, y, z, "air", RotationTuple.NONE);
                    Blocks.place(world, x - 4, y - 1, z, "air", RotationTuple.NONE);
                    test.expect(StockProgram.edit(world, pos, link, id, 0, List.of("GOTO 1"), Command.RUN).saved(),
                        "a self-jump may run only once at each scheduled step");
                    var token = StockProgram.read(link, id).revision();
                    link.cycleNetwork(1);
                    link.cycleNetwork(-1);
                    test.expect(!StockProgram.read(link, id).running()
                        && !StockProgram.edit(world, pos, link, id, token, actions, Command.RUN).saved()
                        && StockProgram.edit(world, pos, link, id, StockProgram.read(link, id).revision(), List.of(), Command.SAVE).saved(),
                        "a network change stops the loop and invalidates its draft even when the channel is restored");
                    peripherals(player, link, () -> editor(player, link, then));
                });
            });
        });
    }

    private void peripherals(PretendPlayer player, Freight link, Runnable then) {
        int gx = x - 4;
        long pos = BlockPos.pack(x - 3, y, z);
        var id = player.ref().getUuid();
        String gear = WorkshopAccess.Device.SEQUENCER.block;
        test.place(gx, y, z, gear, com.hytaleinfinite.api.world.Direction.UP);
        int[] calls = {0};
        var registration = StockPeripherals.register(gear, "twice", 1, (contact, args) -> {
            if (contact.world() != world || !id.equals(contact.operator()) || contact.link() != pos
                    || contact.x() != gx || contact.y() != y || contact.z() != z) return null;
            calls[0]++;
            return 2 * args.getFirst();
        });
        var source = List.of("SET 4", "STORE A", "CALL -1 0 0 TWICE $A", "STORE M",
            "CALL -1 0 0 STEP_MOVE 1 $M -2", "CALL -1 0 0 STEP_WAIT 2", "CALL -1 0 0 STEP_END 3", "STOP");
        test.expect(StockProgram.edit(world, pos, link, id, 0, source, Command.RUN).saved(),
            "start an owner-checked peripheral program");
        test.when(() -> !StockProgram.read(link, id).running(), 150, () -> {
            registration.close();
            var state = StockProgram.read(link, id);
            var access = WorkshopAccess.connect(world, gx, y, z, id);
            test.expect(calls[0] == 1 && state.value() == 1 && access != null
                    && access.program().getFirst().equals(new Sequencer.Step(Sequencer.Mode.MOVE, 8, -2))
                    && access.program().get(1).mode() == Sequencer.Mode.WAIT && access.program().get(2).mode() == Sequencer.Mode.END,
                "a registered method programs three real gearshift slots with the computed value · " + state);
            test.expect(StockProgram.edit(world, pos, link, id, state.revision(), source, Command.RUN).saved(),
                "restart without the provider to check the registration lifetime");
            test.when(() -> !StockProgram.read(link, id).running(), 100, () -> {
                var refused = StockProgram.read(link, id);
                test.expect(calls[0] == 1 && refused.row() == 3 && refused.status().startsWith("Line 3")
                        && Integer.valueOf(0).equals(StockProgram.variable(link, id, 'M')),
                    "the removed peripheral stops the fresh run at its call with cleared variables · " + refused);
                StockProgram.edit(world, pos, link, id, refused.revision(), List.of(), Command.SAVE);
                Blocks.place(world, gx, y, z, "air", RotationTuple.NONE);
                then.run();
            });
        });
    }

    private void editor(PretendPlayer player, Freight link, Runnable then) {
        var id = player.ref().getUuid();
        supply(new ItemStack(STICK, 5));
        player.open(FreightScreen.open(player.ref(), BlockModule.getBlockEntity(world, x - 3, y, z)));
        test.later(5, () -> player.click("Pick0"));
        test.later(10, () -> player.type("Destination", "Depot B"));
        test.later(15, () -> player.click("Code"));
        test.later(20, () -> {
            test.expect("Order".equals(player.text("CodeText")) && "No program".equals(player.text("ProgramStatus")),
                "the link builder opens the program panel on a clean draft");
            player.click("SampleCode");
        });
        test.later(25, () -> player.click("SaveCode"));
        test.later(30, () -> {
            var example = StockProgram.read(link, id);
            test.expect(!example.running() && example.lines().equals(List.of("COUNT " + STICK, "IF >= 1 GOTO 4", "STOP",
                    "ORDER 1 " + STICK + " Depot B", "STOP")) && supplier().contents().isEmpty(),
                "the example uses the cart and address without sending its order · " + example);
            player.click("BlankCode");
        });
        test.later(35, () -> player.click("Pick0"));
        test.later(40, () -> player.type("Script1", "GOTO 7"));
        test.later(45, () -> player.click("PageCode"));
        test.later(50, () -> {
            player.type("Script0", "STOP");
            player.type("Script6", "ADD wrong");
        });
        test.later(55, () -> player.click("RunCode"));
        test.later(60, () -> {
            test.expect(player.text("ProgramHint").startsWith("Line 7") && StockProgram.read(link, id).lines().size() == 5,
                "a bad line on the other page leaves the previous program intact · " + player.text("ProgramHint"));
            player.ref().setLanguage("es-ES");
            var labels = new com.hytaleinfinite.kinetic.KineticText(player.ref());
            var reason = StockProgram.check(List.of("#", "ADD wrong"), labels);
            test.expect("Línea 2 · Usa un número entero".equals(reason),
                "the program error names its physical line in the active language · " + reason);
            player.type("Script6", "ADD 13");
        });
        test.later(65, () -> player.click("RunCode"));
        test.later(111, () -> {
            var saved = StockProgram.read(link, id);
            test.expect(!saved.running() && saved.value() == 18 && saved.lines().size() == 7
                && saved.lines().getFirst().equals("COUNT " + STICK) && "Valor 18".equals(player.text("ProgramValue"))
                && "Listo · Contador · 18".equals(player.text("ProgramStatus"))
                && "Done · Counter · 18".equals(saved.status()),
                "two pages share a counter, skip hidden input and report results per language · " + saved
                    + " · " + player.text("ProgramStatus"));
            player.ref().setLanguage("en-US");
            player.click("PageCode");
        });
        test.later(116, () -> {
            test.expect("13".equals(player.text("ScriptNumber0")), "the next page shows the correct physical rows");
            player.type("Script0", "STORE B");
        });
        test.later(121, () -> player.click("PreviousCode"));
        test.later(126, () -> player.click("SaveCode"));
        test.later(131, () -> {
            var lines = StockProgram.read(link, id).lines();
            test.expect(lines.size() == 13 && lines.get(12).equals("STORE B") && lines.getFirst().equals("COUNT " + STICK),
                "a third page preserves the first page and shares only the visible controls");
            player.click("BlankCode");
        });
        test.later(136, () -> player.click("SaveCode"));
        test.later(141, () -> player.click("Code"));
        test.later(146, () -> {
            test.expect(StockProgram.read(link, id).lines().isEmpty() && player.text("CodeText").equals("Code")
                && player.text("LineTotal").equals("1 / 9") && supplier().contents().isEmpty(),
                "removing the program leaves the original cart ready and unsent");
            player.click(BlockScreen.CLOSE);
        });
        test.later(151, () -> {
            drain();
            then.run();
        });
    }

    private void queue(java.util.UUID player, Freight link, Runnable then) {
        drain();
        supply(new ItemStack(IRON, 51));
        var one = List.of(new ItemStack(IRON));
        var machine = supplier();
        var port = ItemLookup.find(world, x, y, z, null);
        var access = FreightAccess.connect(world, x - 3, y, z, player);
        var press = FreightAccess.connect(world, x, y, z, player);
        var events = new java.util.ArrayList<FreightAccess.Change>();
        var listener = press.watch(events::add);
        test.expect(access.read().stock().stream().anyMatch(entry -> IRON.equals(entry.item()) && entry.count() == 51)
            && !access.order("", one, false).problem().isEmpty() && !press.order("D", one, false).problem().isEmpty()
            && access.order("D", List.of(), false).count() == 0 && vault().contents().equals(List.of(new ItemStack(IRON, 51))),
            "server plugin reads the loaded ledger and bad requests take no stock");
        boolean ok = true;
        for (int n = 0; n < 50; n++) {
            ok &= machine.acceptsOrders(Freight.Demand.PLAYER)
                && machine.acceptsOrders(Freight.Demand.REQUESTER) == (n < 20)
                && machine.acceptsOrders(Freight.Demand.RESTOCK) == (n < 10);
            var result = access.order("Order " + n, one, false);
            ok &= result.count() == 1 && result.problem().isEmpty();
        }
        test.expect(ok && machine.contents().size() == 50 && machine.contents().equals(reload(machine).contents()),
            "a loaded press queues fifty real orders with distinct 10, 20 and 50 box cutoffs");
        test.expect("Stock short or busy".equals(link.dispatch(world, x - 3, y, z, player, "Overflow", one))
            && vault().contents().equals(one), "an overfull press refuses before taking anything");
        test.later(29, () -> {
            listener.close();
            test.expect(!events.isEmpty() && events.getFirst().previous() == null && events.getFirst().current() != null
                && events.getFirst().current().contents().size() == 50
                && events.getFirst().current().contents().getLast().destination().equals("Order 49"),
                "a plugin sees whole queued shipments in order in one initial event");
            test.expect(port.extract(1, item -> "Order 1".equals(Parcel.destination(item)), true) == null,
                "a filter cannot bypass the first sealed order");
            boolean ordered = true;
            for (int n = 0; n < 50; n++) {
                var box = port.extract(1, Parcel::box, false);
                ordered &= ("Order " + n).equals(Parcel.destination(box)) && Parcel.contents(box).equals(one);
                if (n == 0) ordered &= link.dispatch(world, x - 3, y, z, player, "Final", one).isEmpty();
            }
            var last = port.extract(1, Parcel::box, false);
            test.expect(ordered && "Final".equals(Parcel.destination(last)) && Parcel.contents(last).equals(one)
                && machine.contents().isEmpty() && vault().contents().isEmpty(),
                "new orders join the tail and all 51 shipments leave once, in order");
            then.run();
        });
    }

    private void crafts(PretendPlayer player, InventoryComponent.Hotbar bar, short slot, java.util.UUID playerId, Freight link) {
        drain();
        var recipe = RecipeIndex.read("en-US").entries().stream().filter(r -> r.group() == BookRecipe.Group.WALL
            && r.outputs().getFirst().key().equals("Kinetic_Wooden_Bracket")).findFirst().orElseThrow();
        var empty = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 9);
        var craft = CraftOrder.draft(recipe, empty);
        var sheet = new ItemStack(ShoppingListUse.ITEM);
        var plank = new ItemStack("Wood_Blackwood_Planks");
        if (!test.expect(craft != null && craft.fitsParcel(), "prepare a family-based bracket order")) return;
        supply(plank.withQuantity(3));
        supply(new ItemStack(STICK, 4));
        bar.getInventory().setItemStackForSlot(slot, craft.write(sheet, false));
        player.open(FreightScreen.open(player.ref(), BlockModule.getBlockEntity(world, x - 3, y, z)));
        test.later(5, () -> player.click("Load"));
        test.later(10, () -> {
            test.expect("1 craft".equals(player.text("LineTotal")) && player.slots("Product0").equals(List.of("1 Wood_Blackwood_Planks")),
                "the ledger selects available planks for a blank family choice");
            player.click("Add1");
        });
        test.later(15, () -> player.click("Add0"));
        test.later(20, () -> {
            test.expect("2 crafts".equals(player.text("LineTotal")) && "2".equals(player.text("Amount0"))
                && "4".equals(player.text("Amount1")), "either plus key adjusts both ingredients and caps whole crafts at stock");
            player.click("Write");
        });
        test.later(25, () -> {
            var saved = CraftOrder.read(bar.getInventory().getItemStack(slot));
            if (!test.expect(saved != null && saved.count() == 2 && saved.unit().contains(plank), "save the scaled recipe with its chosen material")) return;
            var over = saved.times(3);
            var attempt = link.dispatchAsync(world, x - 3, y, z, playerId, "Short", over.lines(), false, over).getNow(null);
            test.expect(attempt != null && attempt.count() == 0 && "Stock short or busy".equals(attempt.problem())
                && supplier().contents().isEmpty(), "all-or-nothing reserves no partial bracket shipment");
            player.type("Destination", "Brackets");
        });
        test.later(31, () -> player.click("Send"));
        test.later(36, () -> {
            test.expect("0 / 9".equals(player.text("LineTotal")) && vault().contents().equals(List.of(plank)),
                "two whole crafts spend two planks and four sticks");
            player.click(BlockScreen.CLOSE);
        });
        test.later(66, () -> {
            var port = ItemLookup.find(world, x, y, z, null);
            var ids = new java.util.HashSet<java.util.UUID>();
            for (int i = 0; i < 2; i++) {
                var box = port.extract(1, Parcel::box, false);
                var label = OrderLabel.read(box);
                test.expect(label != null && ids.add(label.id()) && label.pattern().size() == 9
                    && label.pattern().get(0).equals(plank.getItemId()) && label.pattern().get(1).equals(STICK)
                    && label.pattern().get(3).equals(STICK) && "Brackets".equals(Parcel.destination(box))
                    && Parcel.contents(box).containsAll(List.of(plank, new ItemStack(STICK, 2))),
                    "each craft has one complete parcel, a distinct label and the bracket layout");
            }
            supply(new ItemStack(STICK, 3));
            var saved = CraftOrder.read(bar.getInventory().getItemStack(slot));
            test.expect(saved != null && requester().order(saved.times(3).write(sheet, true))
                && CraftOrder.read(reload(requester()).sample()) != null && trigger(),
                "a requester keeps the written recipe and asks for up to three complete crafts");
        });
        test.later(102, () -> {
            var port = ItemLookup.find(world, x, y, z, null);
            var box = port.extract(1, Parcel::box, false);
            var label = OrderLabel.read(box);
            test.expect(label != null && label.pattern().size() == 9 && supplier().contents().isEmpty()
                && vault().contents().equals(List.of(new ItemStack(STICK))) && requester().lastSuccess(),
                "some sends only one whole craft and keeps the unmatched stick");
            samples(playerId, link);
        });
    }

    private void samples(java.util.UUID player, Freight link) {
        drain();
        var recipe = RecipeIndex.read("en-US").entries().stream().filter(r -> r.group() == BookRecipe.Group.BENCH
            && r.id().equals("Circuitry_Route_Splicer")).findFirst().orElseThrow();
        var bar = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 9);
        var craft = CraftOrder.draft(recipe, bar);
        if (!test.expect(craft != null && craft.fitsParcel(), "prepare a shipment for the Splicer Workbench bill")) return;
        var shell = new ItemStack(FluidContainers.EMPTY);
        var correct = FluidContainers.fill(shell, "StrangeMatter");
        var other = FluidContainers.fill(shell, "SiliconWash");
        var cow = new MobContainer.Imprint("Cow", 2, 2, 3).item();
        var carriers = new ItemStack(MobContainer.ITEM, 6);
        var cables = new ItemStack("Circuitry_Ultimate_Cable", 2);
        List.of(other, cow, carriers, cables).forEach(this::supply);
        var before = List.copyOf(vault().contents());
        var shortfall = link.dispatchAsync(world, x - 3, y, z, player, "Bench", craft.lines(), false, craft).getNow(null);
        test.expect(shortfall != null && shortfall.count() == 0 && before.equals(vault().contents()) && supplier().contents().isEmpty(),
            "a different liquid in the same sample canister cannot fund a shipment");
        supply(correct);
        var sent = link.dispatchAsync(world, x - 3, y, z, player, "Bench", craft.lines(), false, craft).getNow(null);
        test.expect(sent != null && sent.count() == 9 && vault().contents().size() == 2
            && vault().contents().containsAll(List.of(cow, other)), "the packager keeps the occupied carrier and other sample");
        test.later(30, () -> {
            var box = ItemLookup.find(world, x, y, z, null).extract(1, Parcel::box, false);
            var label = OrderLabel.read(box);
            test.expect(label != null && label.pattern().isEmpty() && "Bench".equals(Parcel.destination(box))
                && Parcel.contents(box).size() == 3 && Parcel.contents(box).containsAll(List.of(correct, carriers, cables))
                && supplier().contents().isEmpty(), "the Workbench gets the exact ingredients with no automatic wall layout");
        });
    }

    void use(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var held = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(ShoppingListUse.ITEM));
        var playerId = player.ref().getUuid();
        var link = Freight.at(world, x - 3, y, z);
        test.expect(FreightAccess.connect(world, x - 3, y, z, java.util.UUID.randomUUID()) == null
            && FreightAccess.connect(world, x - 3, y, z, playerId) != null,
            "freight access respects the existing private owner");
        test.expect(link.togglePrivate(playerId) && Freight.at(world, x, y + 1, z).togglePrivate(playerId),
            "return both test links to the public channel");
        Blocks.place(world, x - 2, y, z, "Kinetic_Stock_Requester", RotationTuple.NONE);
        test.expect(requester().pair(playerId), "join the public ledger from the fresh requester");
        short other = (short) ((slot + 1) % bar.getInventory().getCapacity());
        var prior = bar.getInventory().getItemStack(other);
        var addresses = ClipboardBook.write(new ItemStack(WorkshopKit.CLIPBOARD), false, List.of(
            new ClipboardBook.Line("#Sorting closed", true), new ClipboardBook.Line("#Sorting dock", false),
            new ClipboardBook.Line("#Sorting room", false)));
        bar.getInventory().setItemStackForSlot(other, addresses, false);
        player.open(FreightScreen.open(player.ref(), BlockModule.getBlockEntity(world, x - 3, y, z)));
        test.later(4, () -> {
            player.type("Search", STICK);
            player.click("Step");
            player.click("Step");
            player.click("Step");
            player.click("Partial");
        });
        test.later(9, () -> player.click("Pick0"));
        test.later(13, () -> {
            test.expect("256".equals(player.text("Amount0")) && "Some".equals(player.text("PartialText")),
                "a visitor can order 256 at once and allow partial fulfillment");
            player.click("Write");
        });
        test.later(18, () -> {
            var sheet = bar.getInventory().getItemStack(slot);
            test.expect(List.of(new ItemStack(STICK, 256)).equals(ShoppingListUse.read(sheet)) && requester().order(sheet)
                && reload(requester()).allowPartial() && "4".equals(player.text("Total")),
                "writing a reusable list sets the requester mode without spending stock");
            requester().address(12);
            var endpoint = FreightAccess.connect(world, x - 2, y, z, playerId);
            test.expect(endpoint != null && endpoint.trigger(), "trigger the partial request through freight access");
            bar.getInventory().setItemStackForSlot(slot, new ItemStack("Kinetic_Stock_Requester", 2));
        });
        test.later(21, () -> player.click("Write"));
        test.later(24, () -> {
            test.expect("Enter a delivery address".equals(player.text("Notice")),
                "a held requester needs a destination before writing");
            player.type("Destination", "sOrTinG");
        });
        test.later(25, () -> {
            test.expect("Use Sorting dock  ·  1 / 2".equals(player.text("SuggestText")),
                "the ledger filters personal addresses without offering checked notes · " + player.text("SuggestText"));
            player.click("Forward");
        });
        test.later(27, () -> {
            test.expect("Use Sorting room  ·  2 / 2".equals(player.text("SuggestText")), "browse the next saved destination");
            player.click("Suggest");
        });
        test.later(30, () -> player.click("Write"));
        test.later(32, () -> {
            var stack = bar.getInventory().getItemStack(slot);
            var item = ItemStack.CODEC.decode(ItemStack.CODEC.encode(stack, new ExtraInfo()), new ExtraInfo());
            var at = new Vector3i(x - 4, y, z);
            var place = new PlaceBlockEvent(world.getChunkStore(), item, new Vector3i(at), RotationTuple.NONE);
            actor.getStore().invoke(actor, place);
            test.expect(item.getQuantity() == 2 && !place.isCancelled()
                && Blocks.place(world, at.x, at.y, at.z, item.getItemId(), place.getRotation()),
                "place a saved requester directly from the ledger");
            player.click(BlockScreen.CLOSE);
        });
        var removed = new java.util.ArrayList<FreightAccess.Change>();
        test.later(38, () -> {
            var preset = Freight.at(world, x - 4, y, z);
            test.expect(preset != null && preset.configurable(playerId) && preset.allowPartial()
                && preset.network() == link.network() && preset.destination().equals("Sorting room")
                && preset.orderLines().equals(requester().orderLines()) && !preset.lastSuccess(),
                "a built requester inherits the selected address, channel, partial mode and full quantities");
            var access = FreightAccess.connect(world, x - 4, y, z, playerId);
            access.watch(removed::add);
            Blocks.place(world, x - 4, y, z, "air", RotationTuple.NONE);
            test.expect(access.read() == null && !access.trigger(), "a removed station revokes held plugin access");
        });
        test.later(47, () -> {
            test.expect(removed.size() == 1 && removed.getFirst().current() == null, "a removed station ends the watch once");
            var port = ItemLookup.find(world, x, y, z, null);
            var box = port.extract(1, Parcel::box, false);
            test.expect(signal() == 15 && List.of(new ItemStack(STICK, 4)).equals(Parcel.contents(box)),
                "a short request sends the four available items exactly once");
            large();
        });
        test.later(77, this::checkLarge);
        test.later(82, () -> {
            test.expect(signal() == 0 && !reload(requester()).lastSuccess() && supplier().contents().isEmpty(),
                "a failed retry clears the held result and produces no extra packages");
            Blocks.place(world, x - 4, y - 1, z, "air", RotationTuple.NONE);
            test.expect(Blocks.place(world, x - 4, y - 1, z, "Rock_Stone", RotationTuple.NONE)
                && Blocks.place(world, x - 4, y, z, "Kinetic_Blueprint_Printer", RotationTuple.NONE),
                "build the printer on its stone foundation");
        });
        test.later(87, () -> {
            var printer = BlueprintStation.at(world, x - 4, y, z);
            var cell = new Vector3i(x - 4, y - 1, z);
            if (Fluids.fluid(world, cell.x, cell.y, cell.z) != null) Fluids.set(world, cell.x, cell.y, cell.z, null, 0);
            var drawing = BlueprintStation.survey(world, cell, cell);
            if (!test.expect(printer != null && drawing != null, "prepare a printer with a missing material · station "
                + (printer != null) + ", stone " + Blocks.type(world, cell.x, cell.y, cell.z).getId() + ", fluid " + Fluids.fluid(world, cell.x, cell.y, cell.z) + ", drawing " + (drawing != null))) return;
            printer.inventory().setItemStackForSlot((short) 0, drawing);
            var checklist = ControlNotes.copy(world, new Vector3i(x - 4, y, z), new ItemStack(WorkshopKit.CLIPBOARD));
            bar.getInventory().setItemStackForSlot(slot, checklist);
            printer.inventory().removeItemStackFromSlot((short) 0, false);
            supply(new ItemStack("Rock_Stone", 3));
            player.open(FreightScreen.open(player.ref(), BlockModule.getBlockEntity(world, x - 3, y, z)));
        });
        test.later(92, () -> player.click("Load"));
        test.later(97, () -> {
            test.expect(("1 / " + BlueprintStation.MATERIALS).equals(player.text("LineTotal")) && "1".equals(player.text("Amount0"))
                && player.slots("Product0").equals(List.of("1 Rock_Stone")) && "All".equals(player.text("PartialText")),
                "a real printer shortage becomes an editable full order in the ledger · " + player.text("LineTotal"));
            player.type("Destination", "Print room");
        });
        test.later(102, () -> player.click("Send"));
        test.later(107, () -> {
            test.expect("0 / 9".equals(player.text("LineTotal"))
                && vault().contents().equals(List.of(new ItemStack("Rock_Stone", 2))),
                "a reviewed checklist order uses only the missing stone");
            player.click(BlockScreen.CLOSE);
        });
        test.later(132, () -> {
            var port = ItemLookup.find(world, x, y, z, null);
            var parcel = port.extract(1, Parcel::box, false);
            test.expect("Print room".equals(Parcel.destination(parcel))
                && Parcel.contents(parcel).equals(List.of(new ItemStack("Rock_Stone"))),
                "the printer shipment carries the exact material and address");
            Blocks.place(world, x - 4, y, z, "air", RotationTuple.NONE);
            Blocks.place(world, x - 4, y - 1, z, "air", RotationTuple.NONE);
            crafts(player, bar, slot, playerId, link);
        });
        test.later(275, () -> {
            if (ItemStack.isEmpty(prior)) bar.getInventory().removeItemStackFromSlot(other, false);
            else bar.getInventory().setItemStackForSlot(other, prior, false);
            if (ItemStack.isEmpty(held)) bar.getInventory().removeItemStackFromSlot(slot, false);
            else bar.getInventory().setItemStackForSlot(slot, held, false);
            if (active < 0) bar.setActiveSlot(active, actor, store);
            Blocks.place(world, x - 2, y, z, "air", RotationTuple.NONE);
            queue(playerId, link, () -> programs(player, link,
                () -> new NetworkShopTests(test, world, x, y, z, playerId).use(player, then)));
        });
    }
}
