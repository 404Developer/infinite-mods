package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard;
import com.hytaleinfinite.kinetic.instruments.OutfitStand;
import com.hytaleinfinite.kinetic.instruments.RemoteControl;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.building.Cladding;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

record BeltDrawingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHAFT = "Kinetic_Shaft";
    private static Vector3i forbidden;
    private static boolean blocked;

    static void forbid(Vector3i pos) {
        forbidden = pos;
        blocked = false;
    }

    static boolean refused() { return blocked; }

    static final class Protection extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Protection() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (forbidden != null && forbidden.equals(event.getTargetBlock()) && event.getItemInHand() != null
                    && BeltBuilder.ITEM.equals(event.getItemInHand().getItemId())) {
                event.setCancelled(true);
                blocked = true;
            }
        }
    }

    private void routing(PretendPlayer visitor, BlueprintStation printer, Runnable then) {
        var p = new Vector3i(x + 1, y + 4, z);
        var materials = List.of("Kinetic_Filtered_Funnel", "Kinetic_Sorting_Tunnel", Handling.ARM, Deployer.BLOCK);
        for (int i = 0; i < materials.size(); i++) test.place(p.x, p.y, p.z + i, materials.get(i), UP);
        var gate = BeltGate.at(world, p.x, p.y, p.z);
        var sorter = BeltGate.at(world, p.x, p.y, p.z + 1);
        var arm = HandlingUnit.at(world, p.x, p.y, p.z + 2);
        if (!test.expect(gate != null && sorter != null && arm != null, "set up routing examples on a production drawing")) {
            then.run();
            return;
        }
        var iron = new ItemStack("Ingredient_Bar_Iron");
        var shaft = new ItemStack(SHAFT);
        var exact = new HandlingFilter().matchData(true).sample(iron.withMetadata("Lot", Codec.INTEGER, 23));
        gate.sample(0, RoutingTools.write(new ItemStack(Handling.FILTER), exact));
        test.expect(BlueprintStation.survey(world, p, p) == null, "never silently erase the custom data needed by an exact sample");
        var inner = RoutingTools.write(new ItemStack(Handling.FILTER), new HandlingFilter().sample(iron));
        var rule = new HandlingFilter().sample(inner).sample(shaft);
        var card = RoutingTools.write(new ItemStack(Handling.FILTER), rule);
        gate.sample(0, card);
        gate.amount(12);
        gate.flow(BeltGate.Flow.COLLECT);
        if (!gate.exact()) gate.toggleExact();
        sorter.mode(BeltGate.Mode.FORCED_SPLIT);
        for (int i = 0; i < 4; i++) if (((sorter.windows() ^ 1) & (1 << i)) != 0) sorter.toggleWindow(BeltGate.SIDES.get(i));
        sorter.sample(0, card);
        sorter.sample(3, iron);
        arm.configureFilter(rule);
        Deployers.filter(world, p.x, p.y, p.z + 3, card);
        var sheet = BlueprintStation.survey(world, p, new Vector3i(p).add(0, 0, 3));
        if (!test.expect(sheet != null && printer.accepts(0, sheet), "save a funnel, sorting tunnel, arm and deployer on one drawing · "
                + materials.stream().map(id -> id + "=" + BlueprintStation.supply(new ItemStack(id))).toList())) {
            then.run();
            return;
        }
        var supply = printer.inventory();
        supply.setItemStackForSlot((short) 0, ItemStack.CODEC.decode(ItemStack.CODEC.encode(sheet, new ExtraInfo()), new ExtraInfo()));
        for (short i = 0; i < 4; i++) supply.setItemStackForSlot((short) (i + 1), new ItemStack(materials.get(i)));
        printer.configure(world, new Vector3i(x, y, z), new int[]{1, 1, 3, 4, 5});
        test.later(7, () -> {
            for (var button : List.of("Preview", "Print")) printer.click(world, x, y, z, visitor.ref(), button);
        });
        test.later(85, () -> {
            int h = y + 4, line = z + 5;
            var a = BeltGate.at(world, x + 6, h, line);
            var b = BeltGate.at(world, x + 5, h, line);
            var c = HandlingUnit.at(world, x + 4, h, line);
            var d = Deployer.at(world, x + 3, h, line);
            test.expect(printer.progress() == 4 && !printer.running() && printer.contents().size() == 1,
                "four configured parts cost four ordinary items · " + printer.status());
            test.expect(a != null && a.flow() == BeltGate.Flow.COLLECT && a.exact() && a.amount() == 12
                && HandlingFilter.read(a.samples().getItemStack((short) 0)).accepts(iron), "restore exact batches of twelve and a nested filter");
            test.expect(b != null && b.mode() == BeltGate.Mode.FORCED_SPLIT && b.windows() == 2
                && ItemStack.isEmpty(b.samples().getItemStack((short) 0)) && iron.equals(b.samples().getItemStack((short) 2))
                && HandlingFilter.read(b.samples().getItemStack((short) 1)).accepts(shaft),
                "turn and reflect each window and rule from north to east and west to south");
            test.expect(c != null && c.cargo() == null && c.filter() != null && c.filter().accepts(iron)
                && !c.filter().accepts(new ItemStack("Rock_Stone")), "the arm starts with its filter and no cargo");
            test.expect(d != null && ItemStack.isEmpty(d.hand()) && d.supplyRule() != null && d.supplyRule().accepts(shaft)
                && d.supplyRule().accepts(iron), "the deployer starts with its nested rule and an empty hand");
            then.run();
        });
    }

    private void placard(PretendPlayer visitor, BlueprintStation printer, Runnable then) {
        var p = new Vector3i(x + 2, y + 7, z);
        var dest = new Vector3i(x + 4, y + 7, z);
        test.place(p.x, p.y, p.z, Instruments.PLACARD, SOUTH);
        var bag = new SimpleItemContainer((short) 1);
        var iron = new ItemStack("Ingredient_Bar_Iron");
        var custom = iron.withMetadata("Lot", Codec.INTEGER, 72);
        bag.setItemStackForSlot((short) 0, custom);
        test.expect(ItemPlacard.use(world, p, false, bag, (short) 0) == ItemPlacard.Action.MOUNTED
            && BlueprintStation.survey(world, p, p) == null
            && ItemPlacard.use(world, p, true, bag, (short) 0) == ItemPlacard.Action.TAKEN
            && custom.equals(bag.getItemStack((short) 0)), "a custom placard item stays intact when the drawing is refused");
        bag.setItemStackForSlot((short) 0, iron);
        var mounted = ItemPlacard.use(world, p, false, bag, (short) 0);
        var plan = BlueprintStation.survey(world, p, p);
        if (!test.expect(mounted == ItemPlacard.Action.MOUNTED && plan != null && printer.accepts(0, plan),
                "save a placard and a plain displayed bar on one sheet · " + mounted + " · plate " + BlueprintStation.supply(new ItemStack(Instruments.PLACARD))
                    + " · bar " + BlueprintStation.billable(iron) + " · capture " + (plan != null))) {
            then.run();
            return;
        }
        var stock = printer.inventory();
        stock.setItemStackForSlot((short) 0, plan);
        stock.setItemStackForSlot((short) 1, new ItemStack(Instruments.PLACARD));
        printer.configure(world, new Vector3i(x, y, z), new int[]{0, 0, 4, 7, 0});
        var port = printer.port(UP);
        int shots = printer.shots();
        test.expect(printer.total() == 2 && printer.materials().size() == 2 && port.insert(iron, true) == 1
            && port.insert(custom, true) == 0 && port.insert(new ItemStack("Ingredient_Bar_Copper"), true) == 0,
            "accept the requested sample separately from the backing, rejecting unrelated bars and custom data");
        java.util.function.Consumer<String> click = key -> printer.click(world, x, y, z, visitor.ref(), key);
        test.later(6, () -> {
            click.accept("Preview");
            click.accept("Print");
        });
        test.later(28, () -> {
            var d = Instrument.at(world, dest.x, dest.y, dest.z);
            test.expect(printer.running() && printer.progress() == 1 && d != null && d.displayItem() == null
                && printer.shots() == shots - 1, "a missing sample leaves a paid blank placard · " + printer.status());
            test.expect(port.insert(iron, false) == 1, "supply one sample through the printer port");
        });
        test.later(75, () -> {
            var a = Instrument.at(world, p.x, p.y, p.z);
            var b = Instrument.at(world, dest.x, dest.y, dest.z);
            test.expect(a != null && b != null && iron.equals(a.displayItem()) && iron.equals(b.displayItem())
                && !printer.running() && printer.progress() == 2 && printer.shots() == shots - 2 && printer.contents().size() == 1,
                "mount exactly one paid bar without taking the original · " + printer.status());
            if (b != null && ItemPlacard.use(world, dest, true, bag, (short) 0) == ItemPlacard.Action.TAKEN) {
                bag.setItemStackForSlot((short) 0, custom);
                ItemPlacard.use(world, dest, false, bag, (short) 0);
            }
            click.accept("Preview");
            test.expect(b != null && custom.equals(b.displayItem()) && printer.status().contains("Occupied placard"),
                "a repeat preview cannot replace an occupied stand · " + printer.status());
            click.accept("Stop");
            then.run();
        });
    }

    private void parked(PretendPlayer visitor, BlueprintStation printer, Runnable then) {
        var origin = new Vector3i(x + 2, y + 7, z + 4);
        var end = new Vector3i(origin).add(0, 0, 1);
        var dest = new Vector3i(x + 5, y + 7, z + 4);
        String track = Railways.TRACK.get(Rail.STRAIGHT);
        var hand = new SimpleItemContainer((short) 1);
        var cargo = new ItemStack("Ingredient_Bar_Iron", 6).withMetadata("Lot", Codec.INTEGER, 83);
        var remote = new ItemStack(RemoteControl.ITEM).withMetadata("Lot", Codec.INTEGER, 19);
        test.place(origin.x, origin.y, origin.z, track, UP);
        test.place(end.x, end.y, end.z, Instruments.STAND, UP);
        test.later(7, () -> {
            hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CHEST));
            test.expect(RailOrders.use(world, origin.x, origin.y, origin.z, hand, (short) 0, true) == RailOrders.Result.PARKED,
                "park a cart on the survey rail");
            hand.setItemStackForSlot((short) 0, cargo);
            test.expect(RailOrders.use(world, origin.x, origin.y, origin.z, hand, (short) 0, false) == RailOrders.Result.LOADED,
                "stock the original chest cart");
            hand.setItemStackForSlot((short) 0, remote);
            test.expect(ItemPlacard.handset(world, end, hand, (short) 0), "install the original remote on a stand");
            var sheet = BlueprintStation.survey(world, origin, end);
            if (!test.expect(sheet != null && printer.accepts(0, sheet), "save the frame and control stand · "
                + BlueprintStation.supply(new ItemStack(track)) + " " + BlueprintStation.supply(new ItemStack(Instruments.STAND))
                + " " + BlueprintStation.billable(new ItemStack(CartWorks.CHEST)))) {
                then.run();
                return;
            }
            var stock = printer.inventory();
            stock.setItemStackForSlot((short) 0, sheet);
            stock.setItemStackForSlot((short) 1, new ItemStack(track));
            stock.setItemStackForSlot((short) 2, new ItemStack(Instruments.STAND));
            printer.configure(world, new Vector3i(x, y, z), new int[]{0, 0, 5, 7, 4});
            var port = printer.port(UP);
            int shots = printer.shots();
            test.expect(printer.total() == 4 && printer.materials().size() == 4 && port.insert(remote, true) == 0,
                "charge each backing and each plain attachment separately");
            java.util.function.Consumer<String> click = key -> printer.click(world, x, y, z, visitor.ref(), key);
            click.accept("Preview");
            click.accept("Print");
            test.later(53, () -> {
                var rail = Rail.at(world, dest.x, dest.y, dest.z);
                test.expect(rail != null && !rail.occupied() && printer.running() && printer.progress() == 2,
                    "do not issue a cart without a paid frame · " + printer.status());
                test.expect(port.insert(new ItemStack(CartWorks.CHEST), false) == 1
                    && port.insert(new ItemStack(RemoteControl.ITEM), false) == 1, "supply a blank handset and bare frame");
            });
            test.later(109, () -> {
                var a = Rail.at(world, origin.x, origin.y, origin.z);
                var b = Rail.at(world, dest.x, dest.y, dest.z);
                var stand = Instrument.at(world, dest.x, dest.y, dest.z + 1);
                test.expect(a != null && b != null && a.cartSupplies().equals(List.of(cargo)) && b.cartSupplies().isEmpty()
                    && b.parked() && new ItemStack(CartWorks.CHEST).equals(b.frame())
                    && stand != null && new ItemStack(RemoteControl.ITEM).equals(stand.displayItem())
                    && remote.equals(Instrument.at(world, end.x, end.y, end.z).displayItem())
                    && !printer.running() && printer.shots() == shots - 4 && printer.contents().size() == 1,
                    "print a parked empty cart and a blank handset without copying stock or metadata · " + printer.status());
                click.accept("Preview");
                test.expect(printer.materials().stream().allMatch(row -> row.needed() == 0), "a matching parked frame is already paid");
                click.accept("Stop");
                carriage(visitor, printer, then);
            });
        });
    }

    private void carriage(PretendPlayer visitor, BlueprintStation printer, Runnable then) {
        var origin = new Vector3i(x + 1, y + 7, z + 7);
        var dest = new Vector3i(x + 5, y + 7, z + 7);
        String track = Railways.TRACK.get(Rail.STRAIGHT);
        long pivot = BlockPos.pack(origin.x, origin.y, origin.z);
        long base = BlockPos.offset(pivot, UP);
        test.place(origin.x, origin.y, origin.z, track, UP);
        test.place(origin.x, origin.y + 1, origin.z, "Rock_Stone", UP);
        test.place(origin.x, origin.y + 2, origin.z, "Rock_Basalt", UP);
        test.later(7, () -> {
            var hand = new SimpleItemContainer((short) 1);
            hand.setItemStackForSlot((short) 0, new ItemStack(Railways.WAGON));
            test.expect(RailOrders.use(world, origin.x, origin.y, origin.z, hand, (short) 0, true) == RailOrders.Result.PARKED
                && Bonds.join(world, base, BlockPos.offset(base, UP)) == 1 && WagonBody.attach(world, pivot, false) == 2,
                "raise an original two-block mast over a parked wagon");
            test.expect(BlueprintStation.survey(world, origin, new Vector3i(origin).add(0, 1, 0)) == null,
                "refuse a survey cutting off a raised mast");
            var sheet = BlueprintStation.survey(world, origin, new Vector3i(origin).add(0, 2, 0));
            if (!test.expect(sheet != null && printer.accepts(0, sheet), "record the whole raised mast and parking rail")) {
                then.run();
                return;
            }
            var stock = printer.inventory();
            stock.setItemStackForSlot((short) 0, sheet);
            stock.setItemStackForSlot((short) 1, new ItemStack(track));
            stock.setItemStackForSlot((short) 2, new ItemStack("Rock_Stone"));
            stock.setItemStackForSlot((short) 3, new ItemStack("Rock_Basalt"));
            stock.setItemStackForSlot((short) 4, new ItemStack(Railways.WAGON));
            printer.configure(world, new Vector3i(x, y, z), new int[]{0, 0, 5, 7, 7});
            int shots = printer.shots();
            test.expect(printer.total() == 4 && printer.materials().size() == 4, "include raised materials and frame exactly once");
            java.util.function.Consumer<String> click = key -> printer.click(world, x, y, z, visitor.ref(), key);
            click.accept("Preview");
            click.accept("Print");
            test.later(104, () -> {
                var source = Rail.at(world, origin.x, origin.y, origin.z);
                var to = Rail.at(world, dest.x, dest.y, dest.z);
                test.expect(source != null && source.body() != null && to != null && to.body() != null
                    && to.body().parts().size() == 2 && !printer.running() && printer.shots() == shots - 4
                    && printer.contents().size() == 1, "raise a freshly paid deck and leave its original intact · " + printer.status());
                click.accept("Preview");
                test.expect(printer.status().contains("Occupied rail"), "refuse to print through an assembled body · " + printer.status());
                click.accept("Stop");
                long at = BlockPos.pack(dest.x, dest.y, dest.z);
                test.expect(WagonBody.attach(world, at, true) == 2 && Bonds.group(world, BlockPos.offset(at, UP)).length == 2,
                    "the printed mast has its own two-block joint on set-down");
                long root = BlockPos.offset(at, UP);
                var paid = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(new long[] { root, BlockPos.offset(root, UP) });
                test.place(dest.x + 1, dest.y + 1, dest.z, "Rock_Stone", UP);
                test.expect(Bonds.join(world, root, BlockPos.offset(root, EAST)) == 1, "add a neighbouring owner's block");
                com.hytaleinfinite.kinetic.rail.RailDrawing.raise(world, at, 3, paid);
                test.expect(to != null && to.body() == null && Bonds.group(world, root).length == 3,
                    "a matching count cannot pull an unpaid neighbour onto the wagon");
                outfit(visitor, printer, then);
            });
        });
    }

    private void outfit(PretendPlayer visitor, BlueprintStation printer, Runnable then) {
        var p = new Vector3i(x + 1, y + 10, z + 5);
        var dest = new Vector3i(x + 5, y + 10, z + 5);
        test.place(p.x, p.y, p.z, Instruments.OUTFIT, UP);
        test.later(7, () -> {
            var armor = List.of(new ItemStack("Armor_Iron_Head"), new ItemStack("Armor_Iron_Chest"),
                new ItemStack("Armor_Iron_Hands"), new ItemStack("Armor_Iron_Legs"));
            var hand = new SimpleItemContainer((short) 1);
            var marked = armor.getFirst().withMetadata("Owner", Codec.INTEGER, 391);
            hand.setItemStackForSlot((short) 0, marked);
            test.expect(OutfitStand.MOUNTED.equals(OutfitStand.use(world, p, false, hand, (short) 0))
                && BlueprintStation.survey(world, p, p) == null, "refuse to flatten custom armor into a fresh item");
            OutfitStand.use(world, p, true, hand, (short) 0);
            for (var piece : armor) {
                hand.setItemStackForSlot((short) 0, piece);
                test.expect(OutfitStand.MOUNTED.equals(OutfitStand.use(world, p, false, hand, (short) 0)),
                    "prepare the " + piece.getItemId() + " display");
            }
            var sheet = BlueprintStation.survey(world, p, p);
            if (!test.expect(sheet != null && printer.accepts(0, sheet), "save an equipped stand")) {
                then.run();
                return;
            }
            var stock = printer.inventory();
            stock.setItemStackForSlot((short) 0, sheet);
            stock.setItemStackForSlot((short) 1, new ItemStack(Instruments.OUTFIT));
            printer.configure(world, new Vector3i(x, y, z), new int[]{1, 0, 5, 10, 5});
            var port = printer.port(UP);
            int shots = printer.shots();
            test.expect(printer.total() == 5 && printer.materials().size() == 5 && port.insert(marked, true) == 0
                && armor.stream().allMatch(piece -> port.insert(piece, false) == 1), "charge the rack plus four unmodified pieces");
            java.util.function.Consumer<String> click = key -> printer.click(world, x, y, z, visitor.ref(), key);
            click.accept("Preview");
            click.accept("Print");
            test.later(121, () -> {
                var to = Instrument.at(world, dest.x, dest.y, dest.z);
                test.expect(to != null && to.outfit().equals(armor) && Instrument.at(world, p.x, p.y, p.z).outfit().equals(armor)
                    && !printer.running() && printer.shots() == shots - 5 && printer.contents().size() == 1,
                    "print a rotated rack and four independent pieces · " + printer.status());
                if (to != null) {
                    OutfitStand.use(world, dest, true, hand, (short) 0);
                    click.accept("Preview");
                    test.expect(printer.materials().stream().mapToInt(row -> row.needed()).sum() == 1
                        && armor.getFirst().equals(hand.getItemStack((short) 0)), "charge only the missing helmet");
                    click.accept("Stop");
                    hand.setItemStackForSlot((short) 0, marked);
                    OutfitStand.use(world, dest, false, hand, (short) 0);
                    test.later(7, () -> {
                        click.accept("Preview");
                        test.expect(printer.status().contains("Occupied stand") && to.outfit().getFirst().equals(marked),
                            "protect the owner's replacement piece · " + printer.status());
                        click.accept("Stop");
                        then.run();
                    });
                } else then.run();
            });
        });
    }

    private void frame(PretendPlayer visitor, BlueprintStation printer, Runnable then) {
        var original = new Vector3i(x + 2, y + 7, z + 2);
        long from = com.hytaleinfinite.api.world.BlockPos.pack(original.x, original.y, original.z);
        long to = com.hytaleinfinite.api.world.BlockPos.pack(x + 4, y + 7, z + 2);
        var block = new ItemStack("Kinetic_Cladding_Panel");
        var finish = new ItemStack("Rock_Basalt");
        var bag = new SimpleItemContainer((short) 1);
        test.place(original.x, original.y, original.z, block.getItemId(), UP);
        bag.setItemStackForSlot((short) 0, finish);
        Cladding.use(world, from, false, bag, (short) 0);
        var sheet = BlueprintStation.survey(world, original, original);
        if (!test.expect(sheet != null && printer.accepts(0, sheet), "capture a panel and its fitted finish on one sheet")) {
            then.run();
            return;
        }
        var inventory = printer.inventory();
        inventory.setItemStackForSlot((short) 0, sheet);
        inventory.setItemStackForSlot((short) 1, block);
        printer.configure(world, new Vector3i(x, y, z), new int[]{1, 0, 4, 7, 2});
        int shots = printer.shots();
        test.expect(printer.total() == 2 && printer.materials().size() == 2, "count the rotated frame and surface separately");
        java.util.function.Consumer<String> click = key -> printer.click(world, x, y, z, visitor.ref(), key);
        test.later(6, () -> {
            click.accept("Preview");
            click.accept("Print");
        });
        test.later(28, () -> {
            var panel = Cladding.at(world, to);
            test.expect(printer.running() && printer.progress() == 1 && panel != null && panel.material().isEmpty()
                && printer.shots() == shots - 1, "the printer leaves a bare paid frame until supplied · " + printer.status());
            test.expect(printer.port(UP).insert(finish, false) == 1, "feed one plain stone for the finish");
        });
        test.later(75, () -> {
            var panel = Cladding.at(world, to);
            test.expect(panel != null && panel.contents().equals(List.of(finish)) && Cladding.at(world, from).contents().equals(panel.contents())
                && !printer.running() && printer.progress() == 2 && printer.shots() == shots - 2 && printer.contents().size() == 1,
                "fit one paid finish after turning the frame without taking the original · " + printer.status());
            click.accept("Preview");
            test.expect(printer.materials().stream().allMatch(row -> row.needed() == 0), "a completed finish is free to preview again");
            click.accept("Stop");
            if (panel != null) {
                Cladding.use(world, to, true, bag, (short) 0);
                bag.setItemStackForSlot((short) 0, new ItemStack("Rock_Stone"));
                Cladding.use(world, to, false, bag, (short) 0);
                // The printer debounces successive previews for five ticks.
                test.later(6, () -> {
                    click.accept("Preview");
                    test.expect(panel.material().equals("Rock_Stone") && printer.status().contains("Occupied frame"),
                        "a different paid finish blocks replacement · " + panel.material() + " · " + printer.status());
                    click.accept("Stop");
                    then.run();
                });
            } else then.run();
        });
    }

    void run(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        if (mode == GameMode.Creative) Player.setGameMode(actor, GameMode.Adventure, store);
        visitor.stand(x + .5, y + 1, z + 2.5);
        for (int i : new int[]{0, 2, 4}) test.place(x - 2, y, z + i, SHAFT, EAST);
        var start = new Vector3i(x - 2, y, z);
        var end = new Vector3i(start).add(0, 0, 4);
        BeltBuilder.build(world, BeltBuilder.plan(world, start, end));
        var cargo = new ItemStack("Ingredient_Bar_Iron", 7);
        test.place(x, y, z, "Kinetic_Blueprint_Printer", UP);
        var at = new Vector3i(x, y, z);
        test.later(4, () -> {
            test.expect(Belts.use(world, x - 2, y, z + 2, cargo, new ArrayList<>()) == 7, "load seven bars on the source belt");
            test.expect(BlueprintStation.survey(world, start, new Vector3i(end).add(0, 0, -1)) == null
                && BlueprintStation.survey(world, new Vector3i(start).add(0, 0, 1), end) == null,
                "the survey must include both ends of a belt");
            var sheet = BlueprintStation.survey(world, start, end);
            var printer = BlueprintStation.at(world, x, y, z);
            if (!test.expect(sheet != null && printer != null && printer.accepts(0, sheet), "save a five-block belt with an intermediate pulley")) {
                Player.setGameMode(actor, mode, store);
                then.run();
                return;
            }
            var supply = printer.inventory();
            supply.setItemStackForSlot((short) 0, sheet);
            supply.setItemStackForSlot((short) 1, new ItemStack(SHAFT, 3));
            supply.setItemStackForSlot((short) 2, new ItemStack(BeltBuilder.ITEM));
            supply.setItemStackForSlot((short) 3, new ItemStack(BlueprintStation.POWDER));
            printer.configure(world, at, new int[]{1, 1, 3, 0, 5});
            test.expect(printer.total() == 4 && printer.materials().size() == 2
                && printer.materials().stream().allMatch(row -> row.needed() == row.available()),
                "three shafts and one connector cover all five segments including the pulley · " + printer.materials());
            java.util.function.Consumer<String> click = key -> printer.click(world, x, y, z, visitor.ref(), key);
            click.accept("Preview");
            test.later(4, () -> {
                var ghost = visitor.blueprint;
                test.expect(ghost != null && ghost.blocksChange.length == 5, "project the entire turned belt, including both spans");
                Blocks.place(world, x + 4, y, z + 5, "Rock_Stone", UP);
                click.accept("Print");
                test.expect(!printer.running() && printer.status().contains("Blocked belt") && printer.shots() == 0,
                    "a blocked middle segment cancels the job before any shafts are spent · " + printer.status());
                Blocks.place(world, x + 4, y, z + 5, "air", UP);
            });
            test.later(10, () -> {
                blocked = false;
                forbidden = new Vector3i(x + 4, y, z + 5);
                click.accept("Preview");
                click.accept("Print");
            });
            test.later(82, () -> {
                forbidden = null;
                test.expect(blocked && !printer.running() && printer.progress() == 3 && printer.shots() == 397
                    && new ItemStack(BeltBuilder.ITEM).equals(supply.getItemStack((short) 2))
                    && Belts.at(world, x + 7, y, z + 5) == null && Belts.at(world, x + 5, y, z + 5) == null,
                    "a denied belt segment leaves all paid shafts in place and refunds the connector · " + printer.status());
                click.accept("Preview");
                test.expect(printer.materials().stream().allMatch(row -> row.needed() == (row.item().equals(SHAFT) ? 0 : 1)),
                    "the retry reuses the three existing shafts");
                click.accept("Print");
            });
            test.later(108, () -> {
                boolean complete = true;
                for (int i = 0; i < 5; i++) {
                    var belt = Belts.at(world, x + 7 - i, y, z + 5);
                    complete &= belt != null && belt.index() == i && belt.length() == 5
                        && (belt.kind() == Belt.Kind.PULLEY) == (i == 2);
                }
                test.expect(complete && printer.shots() == 396 && printer.contents().size() == 1 && !printer.running(),
                    "the turned and mirrored line runs west through its single pulley for one more shot · " + printer.status());
                test.expect(Belts.things(world, x - 2, y, z).equals(List.of(cargo))
                    && Belts.things(world, x + 7, y, z + 5).isEmpty(), "cargo stays on the original belt only");
                click.accept("Preview");
                test.expect(printer.materials().stream().allMatch(row -> row.needed() == 0), "a finished belt costs nothing on a repeat preview");
                click.accept("Stop");
                routing(visitor, printer, () -> placard(visitor, printer, () -> frame(visitor, printer, () -> parked(visitor, printer, () -> {
                    Player.setGameMode(actor, mode, store);
                    then.run();
                }))));
            });
        });
    }
}
