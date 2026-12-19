package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.kinetic.instruments.GaugePanels;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.ui.StockMarketPage;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.AddressBook;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightFacing;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.freight.StockTuning;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

final class StockTuningTests {
    private static final String LINK = "Kinetic_Stock_Link";
    private static final String REQUESTER = "Kinetic_Stock_Requester";
    private static final String GAUGE = "Kinetic_Factory_Gauge";
    private static final List<Direction> FACES = List.of(UP, DOWN, EAST, WEST, NORTH, SOUTH);
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Ref<EntityStore> actor;
    private InventoryComponent.Hotbar bar;
    private short slot;

    StockTuningTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x + 5;
        this.y = y + 6;
        this.z = z + 5;
    }

    private Vector3i machine(int i) { return new Vector3i(x + i % 3 * 6, y, z + i / 3 * 6); }
    private Vector3i mount(int i) {
        var d = FACES.get(i);
        return machine(i).add(d.dx, d.dy, d.dz);
    }

    private void clear() {
        for (int i = -4; i <= 16; i++) for (int j = -4; j <= 10; j++) for (int h = -5; h <= 5; h++)
            Blocks.place(world, x + i, y + h, z + j, "air", UP);
    }

    private void build() {
        for (int i = 0; i < FACES.size(); i++) {
            var at = machine(i);
            var rear = FACES.get(i).dz == 0 ? SOUTH : EAST;
            for (var r : RotationTuple.VALUES) {
                if (Blocks.rotate(r, 0, 1, 0).y == 1 && Blocks.rotate(r, 0, 0, 1).equals(rear.dx, 0, rear.dz)) {
                    Blocks.place(world, at.x, y, at.z, "Kinetic_Packager", r);
                    break;
                }
            }
            Blocks.place(world, at.x + rear.dx, y, at.z + rear.dz, ItemVault.BLOCK, UP);
        }
        place(new ItemStack(LINK), new Vector3i(x, y, z + 10), null, false);
        place(new ItemStack(LINK), new Vector3i(x - 1, y, z + 10), null, false);
        place(new ItemStack(REQUESTER), new Vector3i(x - 2, y, z + 10), null, false);
        place(new ItemStack(GAUGE), new Vector3i(x - 3, y, z + 10), null, false);
    }

    private ItemStack mark(PretendPlayer visitor, String id, int expected) {
        var at = new Vector3i(x, y, z + 10);
        visitor.stand(x + .5, y, z + 8.5);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(id, 3), false);
        actor.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                var manager = buffer.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, buffer);
                var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context,
                    new Vector3i(at), Blocks.type(world, at.x, y, at.z));
                buffer.invoke(actor, event);
                test.expect(event.isCancelled() != REQUESTER.equals(id),
                    "a held requester can use the link ledger while other controls copy its channel");
            }
        });
        var tuned = bar.getInventory().getItemStack(slot);
        test.expect(tuned.getQuantity() == 3 && StockTuning.channel(tuned) == expected,
            "copy channel " + expected + " onto the stack of " + id);
        return tuned;
    }

    private void place(ItemStack held, Vector3i at, Direction d, boolean cancel) {
        var event = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(at), RotationTuple.NONE);
        actor.getStore().invoke(actor, event);
        if (cancel) event.setCancelled(true);
        var facing = Direction.of(Blocks.rotate(event.getRotation(), 0, 1, 0));
        boolean placed = Blocks.place(world, at.x, at.y, at.z, held.getItemId(), event.getRotation());
        test.expect((d == null || facing == d) && cancel == event.isCancelled() && placed,
            "mount " + held.getItemId() + " · expected " + d + ", got " + facing);
    }

    private void install(PretendPlayer visitor) {
        var reader = Freight.at(world, x, y, z + 10);
        var fresh = java.util.stream.Stream.of(reader.stockGroup(),
            Freight.at(world, x - 1, y, z + 10).stockGroup(), Freight.at(world, x - 2, y, z + 10).stockGroup(),
            StockMarket.at(world, x - 3, y, z + 10).stockGroup()).filter(java.util.Objects::nonNull).distinct().count();
        test.expect(fresh == 4 && reader.networkLabel().equals("K1") && !reader.locked(),
            "each blank link, requester and gauge starts a separate group even for one builder");
        reader.cycleNetwork(6);
        test.expect(reader.networkLabel().equals("K7"), "the number can change within a paired group");
        var held = mark(visitor, LINK, 7);
        var store = actor.getStore();
        for (int i = 0; i < FACES.size(); i++) {
            var at = machine(i);
            var d = FACES.get(i);
            var rear = d.dz == 0 ? SOUTH : EAST;
            var vault = ItemVault.at(world, at.x + rear.dx, y, at.z + rear.dz);
            test.expect(vault != null && vault.insert(new ItemStack("Ingredient_Bar_Iron", i + 1), false) == i + 1,
                "give each supplier a distinct amount · " + d);
            double height = BlockHit.eye(store, actor).y - store.getComponent(actor, TransformComponent.getComponentType()).getPosition().y;
            visitor.stand(at.x + .5 + d.dx * 3, at.y + .5 + d.dy * 3 - height, at.z + .5 + d.dz * 3);
            store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(-d.dx + .001, -d.dy, -d.dz));
            var hit = com.hytaleinfinite.api.kinetic.KineticPlacement.clicked(world, store, actor, mount(i));
            test.expect(at.equals(hit), "sight the supply press on " + d + " · " + hit);
            place(held, mount(i), d, false);
        }
        place(held, new Vector3i(x + 3, y, z + 10), null, true);
    }

    private void check(PretendPlayer visitor) {
        UUID owner = visitor.ref().getUuid(), other = new UUID(2391, 144);
        var reader = Freight.at(world, x, y, z + 10);
        test.expect(reader.ledger(world, x, y, z + 10).equals(List.of(new Freight.Stock("Ingredient_Bar_Iron", 21))),
            "all six mounting faces supply the same paired stock ledger");
        var info = new com.hypixel.hytale.codec.ExtraInfo();
        var saved = Freight.CODEC.decode(Freight.CODEC.encode(reader, info), info);
        test.expect(reader.stockGroup().equals(saved.stockGroup()) && !reader.pair(other)
            && reader.stockGroup().equals(reader.clone().stockGroup()), "save, clone and protect the pairing");
        for (int i = 0; i < FACES.size(); i++) {
            var p = mount(i);
            var link = Freight.at(world, p.x, p.y, p.z);
            test.expect(link != null && link.network() == 7 && link.configurable(owner) && link.accessible(other)
                && !link.configurable(other) && !link.togglePrivate(other) && !link.clone().configurable(other),
                "only the builder can lock or retune the public link · " + FACES.get(i));
        }
        var cancelled = Freight.at(world, x + 3, y, z + 10);
        test.expect(cancelled.network() == 1 && cancelled.configurable(other), "a cancelled placement cannot claim a later block");
        test.expect(cancelled.stockGroup() != null && cancelled.pair(owner) && cancelled.stockGroup() == null,
            "a separate blank placement can opt in to public numbered stock");
        var numbered = Freight.CODEC.decode(Freight.CODEC.encode(cancelled, info), info);
        test.expect(numbered.stockGroup() == null && numbered.networkLabel().equals("1"),
            "a saved numbered channel remains public when reloaded");
        cancelled.cycleNetwork(6);
        test.expect(cancelled.ledger(world, x + 3, y, z + 10).isEmpty() && cancelled.pair(owner)
            && cancelled.network() == reader.network() && !cancelled.stockGroup().equals(reader.stockGroup())
            && cancelled.ledger(world, x + 3, y, z + 10).isEmpty() && cancelled.pair(owner) && cancelled.stockGroup() == null,
            "neither the same public number nor an independently paired reader can reach these six suppliers");
        var press = Freight.at(world, machine(0).x, machine(0).y, machine(0).z);
        var first = Freight.at(world, mount(0).x, mount(0).y, mount(0).z);
        test.expect(press.togglePrivate(owner) && !press.togglePrivate(other) && !press.clone().accessible(other)
            && !press.canDismantle() && reader.ledger(world, x, y, z + 10).equals(List.of(new Freight.Stock("Ingredient_Bar_Iron", 20))),
            "a locked packager removes its inventory even from public links on that press");
        test.expect(reader.togglePrivate(owner), "tune the reader to a private network");
        test.expect(reader.ledger(world, x, y, z + 10).isEmpty() && first.togglePrivate(owner)
            && reader.ledger(world, x, y, z + 10).equals(List.of(new Freight.Stock("Ingredient_Bar_Iron", 1)))
            && press.togglePrivate(owner) && !press.togglePrivate(other),
            "only a matching owner link can use the locked packager or change its lock");
        place(mark(visitor, REQUESTER, -7), new Vector3i(x + 5, y, z + 10), null, false);
        place(mark(visitor, GAUGE, -7), new Vector3i(x + 7, y, z + 10), null, false);
    }

    private void multi(PretendPlayer visitor, StockMarket gauge) {
        var at = new Vector3i(x + 7, y, z + 10);
        visitor.stand(at.x + .5, y, at.z - 2.5);
        var store = actor.getStore();
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var stance = motion.getMovementStates();
        var crouching = new MovementStates();
        crouching.crouching = true;
        motion.setMovementStates(crouching);
        var hand = bar.getInventory();
        var paired = hand.getItemStack(slot);
        for (int dx : new int[]{1, 4, 9, 10}) {
            var gaugePos = new Vector3i(x + dx, y, z + 10);
            place(paired, gaugePos, null, false);
        }
        hand.setItemStackForSlot(slot, new ItemStack(GAUGE, 2), false);
        store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                var manager = buffer.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
                for (int press = 0; press < 4; press++) {
                    if (press == 1) hand.setItemStackForSlot(slot, paired, false);
                    var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, buffer);
                    var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context,
                        new Vector3i(at), Blocks.type(world, at.x, y, at.z));
                    buffer.invoke(actor, event);
                    test.expect(event.isCancelled() && hand.getItemStack(slot).getQuantity() == (press == 1 ? 2 : 1),
                        "fit another gauge without consuming a fifth · " + press);
                }
            }
        });
        motion.setMovementStates(stance);
        test.expect(gauge.panel(1).stockGroup() != null && !gauge.stockGroup().equals(gauge.panel(1).stockGroup())
            && gauge.stockGroup().equals(gauge.panel(2).stockGroup()),
            "an extra blank gauge gets a separate group while a preset panel keeps the copied group");
        if (!test.expect(gauge.panelCount() == 4 && gauge.contents().equals(List.of(new ItemStack(GAUGE, 3)))
            && !gauge.canDismantle(), "a full plate returns three extra gauges on break")) return;
        hand.setItemStackForSlot(slot, new ItemStack("Ingredient_Bar_Iron"), false);
        for (int i = 0; i < 4; i++) {
            var panel = gauge.panel(i);
            var hit = new BlockHit(NORTH, i % 2 == 0 ? .2 : -.2, i < 2 ? .2 : -.2, -.3);
            test.expect(gauge.pointing(world, at, hit) == panel, "point at quadrant " + i);
            var owner = visitor.ref().getUuid();
            panel.act(world, at.x, y, at.z, hand, slot, owner, "Sample", 0);
            panel.act(world, at.x, y, at.z, hand, slot, owner, "Scope", 0);
            if (i == 2) panel.act(world, at.x, y, at.z, hand, slot, owner, "AccessNetwork", 0);
        }
        Blocks.place(world, x + 8, y, z + 10, Instruments.LINK, RotationTuple.NONE);
        test.expect(Instruments.configure(world, x + 8, y, z + 10, 13, Instrument.Port.LEFT, Instrument.Mode.GAUGE, 0, "", ""),
            "point one Display Link at a four-panel gauge");
        var saved = StockMarket.CODEC.encode(gauge, new ExtraInfo());
        var read = StockMarket.CODEC.decode(saved, new ExtraInfo());
        test.expect(read.panelCount() == 4 && saved.equals(StockMarket.CODEC.encode(read, new ExtraInfo()))
            && saved.equals(StockMarket.CODEC.encode(gauge.clone(), new ExtraInfo()))
            && gauge.clone().panel(2) != gauge.panel(2), "round trip the four independent gauges without sharing edits");
        store.getComponent(actor, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(0, 0, -1));
        visitor.keepUp(true);
        visitor.open(StockMarketPage.open(visitor.ref(), BlockModule.getBlockEntity(world, at.x, y, at.z)));
        test.later(3, () -> {
            visitor.click("Panel");
            visitor.click("Higher");
        });
        test.later(8, () -> {
            test.expect(gauge.panel(1).target() == 65 && gauge.target() == 64 && "Panel 2/4".equals(visitor.text("PanelText")),
                "cycle to a different gauge and change only its target");
            String readout = GaugePanels.visible(world, at.x, y, at.z);
            test.expect(gauge.current() == 1 && gauge.panel(1).current() == 0 && gauge.panel(2).current() == 20
                && gauge.panel(3).current() == 1 && readout.split(" · ").length == 4,
                "four live panels respect separate channels and public or private ownership · " + readout);
            var report = Instrument.at(world, x + 8, y, z + 10);
            test.expect(report.text().split("[|]").length == 4 && report.value() == 1 && report.text().contains("20 LOW"),
                "one link renders each mounted panel in slot order · " + report.text());
            if (visitor.hasPage()) visitor.dismiss();
            visitor.keepUp(false);
        });
    }

    private void wand(PretendPlayer visitor, int dx, boolean crouch) {
        var at = new Vector3i(x + dx, y, z + 10);
        visitor.stand(at.x + .5, y, at.z - 2.5);
        var store = actor.getStore();
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        var stance = motion.getMovementStates();
        var pressing = new MovementStates();
        pressing.crouching = crouch;
        motion.setMovementStates(pressing);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack("Kinetic_Routing_Wand"), false);
        store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (actor.equals(chunk.getReferenceTo(i))) {
                var manager = buffer.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, buffer);
                var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context,
                    new Vector3i(at), Blocks.type(world, at.x, y, at.z));
                buffer.invoke(actor, event);
                test.expect(event.isCancelled(), "the Routing Wand selects a gauge at " + dx);
            }
        });
        motion.setMovementStates(stance);
    }

    private String set(PretendPlayer visitor, int dx, String action) {
        var gauge = StockMarket.at(world, x + dx, y, z + 10);
        return gauge.act(world, x + dx, y, z + 10, bar.getInventory(), slot, visitor.ref().getUuid(), action, 0);
    }

    private void networks(PretendPlayer visitor) {
        var bronze = new ItemStack("Ingredient_Bar_Bronze");
        var shaft = new ItemStack("Kinetic_Shaft");
        var hand = bar.getInventory();
        hand.setItemStackForSlot(slot, bronze, false);
        set(visitor, 1, "Sample");
        hand.setItemStackForSlot(slot, shaft, false);
        set(visitor, 4, "Sample");
        set(visitor, 4, "AccessNetwork");
        hand.setItemStackForSlot(slot, new ItemStack("Kinetic_Cogwheel"), false);
        set(visitor, 10, "Sample");
        set(visitor, 10, "Scope");
        set(visitor, 10, "Scope");
        var product = StockMarket.at(world, x + 10, y, z + 10);
        Blocks.place(world, x + 10, y, z + 8, "Kinetic_Packager", RotationTuple.NONE);
        Blocks.place(world, x + 10, y + 1, z + 8, "Kinetic_Chain_Station", RotationTuple.NONE);
        var tray = com.hytaleinfinite.kinetic.conveyor.ChainNode.at(world, x + 10, y + 1, z + 8);
        tray.address("Engine works");
        test.expect(set(visitor, 10, "Suggest").contains("Engine works") && product.destination().equals("Engine works"),
            "choose the address of a receiving tray over a press");
        for (int origin : new int[]{1, 4}) {
            wand(visitor, origin, false);
            wand(visitor, 10, false);
        }
        for (int origin : new int[]{1, 4, 1}) {
            wand(visitor, origin, false);
            wand(visitor, 8, false);
        }
        var monitor = Instrument.at(world, x + 8, y, z + 10);
        var restored = Instrument.CODEC.decode(Instrument.CODEC.encode(monitor, new ExtraInfo()), new ExtraInfo());
        test.expect(monitor.mode() == Instrument.Mode.GAUGE_ROW && monitor.clone().gaugeRows() == 2 && restored.gaugeRows() == 2,
            "a repeated gauge mark keeps exactly two rows across a save");
        var saved = StockMarket.CODEC.encode(product, new ExtraInfo());
        var copy = StockMarket.CODEC.decode(saved, new ExtraInfo());
        if (!test.expect(copy.routes().size() == 2 && copy.list().equals(List.of(bronze, shaft))
            && saved.equals(StockMarket.CODEC.encode(product.clone(), new ExtraInfo())),
            "one private and one shared input fill the saved cogwheel recipe")) return;
        wand(visitor, 4, false);
        wand(visitor, 10, false);
        test.expect(product.routes().getLast().style() == 1 && copy.routes().getLast().style() == 0,
            "selecting the same connection again changes only its path");
        wand(visitor, 4, false);
        wand(visitor, 10, true);
        test.expect(product.routes().size() == 1 && product.list().size() == 2,
            "disconnecting keeps the bill of materials");
        wand(visitor, 4, false);
        wand(visitor, 10, false);
        var first = Freight.at(world, x, y, z);
        var second = Freight.at(world, x + 6, y, z);
        var metals = ItemVault.at(world, x, y, z + 1);
        var shafts = ItemVault.at(world, x + 6, y, z + 1);
        test.expect(metals.insert(bronze, false) == 1 && set(visitor, 10, "Request").equals("Stock short or busy")
            && first.contents().isEmpty() && metals.contents().contains(bronze),
            "a shortage on the second network takes nothing from the first");
        hand.setItemStackForSlot(slot, bronze, false);
        set(visitor, 4, "Sample");
        test.expect(shafts.insert(shaft, false) == 1 && set(visitor, 10, "Request").equals("Check ingredient gauge")
            && first.contents().isEmpty() && second.contents().isEmpty(), "a retuned source stops both withdrawals");
        hand.setItemStackForSlot(slot, shaft, false);
        set(visitor, 4, "Sample");
        wand(visitor, 4, true);
        wand(visitor, 1, false);
        test.expect(StockMarket.at(world, x + 1, y, z + 10).sample().equals(bronze),
            "a moving gauge cannot overwrite an occupied panel");
        wand(visitor, 4, true);
        wand(visitor, 9, false);
        var moved = StockMarket.at(world, x + 9, y, z + 10);
        test.expect(StockMarket.at(world, x + 4, y, z + 10).sample() == null && shaft.equals(moved.sample())
            && !moved.locked() && "K7".equals(moved.networkLabel())
            && copy.routes().getLast().source(world, com.hytaleinfinite.api.world.BlockPos.pack(x + 10, y, z + 10), product) == moved,
            "even a connection saved before the move finds the new position");
        String result = set(visitor, 10, "Request");
        if (!test.expect(product.pending() == 1 && first.contents().size() == 1 && second.contents().size() == 1,
            "draw one complete set across both networks · " + result)) return;
        var a = com.hytaleinfinite.kinetic.freight.OrderLabel.read(first.contents().getFirst());
        var b = com.hytaleinfinite.kinetic.freight.OrderLabel.read(second.contents().getFirst());
        test.expect(a != null && b != null && a.id().equals(b.id()) && a.total() == 2 && a.part() != b.part()
            && a.pattern().size() == 9 && a.pattern().equals(b.pattern()) && a.pattern().get(3).equals(shaft.getItemId()),
            "separate presses share a single order id and the complete two-cell pattern");
    }

    private void faceStores(PretendPlayer visitor) {
        var store = actor.getStore();
        var eye = BlockHit.eye(store, actor);
        double height = eye.y - store.getComponent(actor, TransformComponent.getComponentType()).getPosition().y;
        for (int i = 0; i < FACES.size(); i++) {
            var at = machine(i);
            var face = FACES.get(i);
            var target = mount(i);
            test.place(at.x, y, at.z, ItemVault.BLOCK, UP);
            visitor.stand(at.x + .5 + face.dx * 3, y + .5 + face.dy * 3 - height, at.z + .5 + face.dz * 3);
            store.getComponent(actor, HeadRotation.getComponentType()).setRotation(
                Rotation3f.lookAt(-face.dx + .001, -face.dy, -face.dz));
            for (var name : List.of(GAUGE, "Kinetic_Repackager", "Kinetic_Packager")) {
                var held = new ItemStack(name);
                bar.getInventory().setItemStackForSlot(slot, held, false);
                var event = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(target), RotationTuple.NONE);
                store.invoke(actor, event);
                var out = Direction.of(Blocks.rotate(event.getRotation(), 0, 0, -1));
                var turned = FreightFacing.turn(event.getRotation(), face);
                test.expect(!event.isCancelled() && out == face && !turned.equals(event.getRotation())
                    && Blocks.place(world, target.x, target.y, target.z, name, event.getRotation()),
                    name + " takes its supply from the clicked store · outlet " + face);
                if (GAUGE.equals(name)) {
                    var hit = BlockHit.of(world, target, new org.joml.Vector3d(
                        target.x + .5 + 2 * face.dx, target.y + .5 + 2 * face.dy, target.z + .5 + 2 * face.dz),
                        new org.joml.Vector3d(-face.dx, -face.dy, -face.dz));
                    test.expect(hit.face() == face && hit.x() * face.dx + hit.y() * face.dy + hit.z() * face.dz < -.25,
                        "the entire gauge fits flat against the support · " + face);
                }
                if (!name.equals("Kinetic_Packager")) Blocks.place(world, target.x, target.y, target.z, "air", UP);
            }
            var vault = ItemVault.at(world, at.x, y, at.z);
            test.expect(vault != null && vault.insert(new ItemStack("Ingredient_Bar_Copper", i + 1), false) == i + 1
                && FreightSystem.trigger(world, target.x, target.y, target.z), "start the shipping press facing " + face);
        }
    }

    private void sent() {
        for (int i = 0; i < FACES.size(); i++) {
            var at = mount(i);
            var face = FACES.get(i);
            var press = Freight.at(world, at.x, at.y, at.z);
            var user = actor.getStore().getComponent(actor, PlayerRef.getComponentType()).getUuid();
            test.expect(press.configurable(user) && !press.togglePrivate(new UUID(42, 72)),
                "the real packager placement reserves its lock to the placer · " + face);
            var guest = new UUID(42, 72);
            test.expect(AddressBook.apply(world, at.x, at.y, at.z, user, "West quay")
                    && press.accessible(guest) && !press.configurable(guest)
                    && !AddressBook.apply(world, at.x, at.y, at.z, null, "Unknown dock")
                    && !AddressBook.apply(world, at.x, at.y, at.z, guest, "Other dock")
                    && "West quay".equals(press.destination()) && press.clone().configurable(user)
                    && !press.clone().configurable(guest), "sharing press use keeps its address builder-only · " + face);
            var inlet = ItemLookup.find(world, at.x, at.y, at.z, face.opposite());
            var outlet = ItemLookup.find(world, at.x, at.y, at.z, face);
            var box = outlet == null ? null : outlet.extract(1, Parcel::box, false);
            test.expect(inlet != null && !inlet.canInsert() && Parcel.contents(box)
                .equals(List.of(new ItemStack("Ingredient_Bar_Copper", i + 1))),
                "rear intake stays clear and the exact order exits toward " + face);
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        actor = visitor.ref().getReference();
        var store = actor.getStore();
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var home = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var look = new Rotation3f(head.getRotation());
        byte active = bar.getActiveSlot();
        slot = (short) Math.max(0, active);
        var before = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
        new ParcelHandTests(test, world).use(visitor);
        clear();
        test.later(5, this::build);
        test.later(11, () -> install(visitor));
        test.later(19, () -> check(visitor));
        test.later(24, () -> {
            UUID owner = visitor.ref().getUuid(), other = new UUID(14, 26);
            var gauge = StockMarket.at(world, x + 7, y, z + 10);
            var requester = Freight.at(world, x + 5, y, z + 10);
            test.expect("K7".equals(gauge.networkLabel()) && Freight.at(world, x, y, z + 10).stockGroup().equals(requester.stockGroup())
                && "K7".equals(gauge.clone().networkLabel()), "copy the hidden channel onto a requester and a gauge");
            test.expect(gauge != null && requester != null && gauge.locked() && gauge.network() == 7 && gauge.editable(owner) && !gauge.editable(other)
                && requester.locked() && requester.network() == 7 && requester.accessible(owner) && !requester.accessible(other),
                "private placements pair with the builder's own channel and deny other users");
            test.expect(!AddressBook.apply(world, x, y, z + 10, owner, "Depot")
                    && !AddressBook.apply(world, x + 5, y, z + 10, other, "Wrong way")
                    && AddressBook.apply(world, x + 5, y, z + 10, owner, "Foundry")
                    && requester.destination().equals("Foundry"),
                "a stock link has no address field and only the builder can redirect a requester");
            multi(visitor, gauge);
            test.later(10, () -> networks(visitor));
            test.later(17, () -> {
                test.expect(GaugePanels.arrows(world, x + 10, y, z + 10) == 2, "both ingredient arrows have live geometry");
                var monitor = Instrument.at(world, x + 8, y, z + 10);
                var lines = monitor.text().split("[|]");
                test.expect(lines.length == 2 && lines[0].contains("BRONZE") && lines[1].contains("SHAFT"),
                    "the list follows a moved gauge without duplicating or reordering it · " + monitor.text());
                wand(visitor, 9, false);
                wand(visitor, 8, true);
                test.expect(monitor.gaugeRows() == 1, "crouching at the link removes the marked gauge alone");
                wand(visitor, 8, true);
                test.expect(monitor.gaugeRows() == 0, "with no mark, clear the link and go back to the attached plate");
                clear();
            });
            test.later(23, () -> {
                test.expect(GaugePanels.arrows(world, x + 10, y, z + 10) == 0, "clearing the panel removes both arrows");
                faceStores(visitor);
                if (ItemStack.isEmpty(before)) bar.getInventory().removeItemStackFromSlot(slot, false);
                else bar.getInventory().setItemStackForSlot(slot, before, false);
                if (active < 0) bar.setActiveSlot(active, actor, store);
                head.setRotation(look);
                visitor.stand(home.x, home.y, home.z);
                test.later(39, () -> {
                    sent();
                    clear();
                    test.later(5, () -> new StockKeeperTests(test, world, x, y, z).use(visitor,
                        () -> new PostedClipboardTests(test, world, x, y, z).use(visitor,
                        () -> new SignTests(test, world, x, y, z).use(visitor,
                            () -> new PlacedParcelTests(test, world, x, y, z).use(visitor, then)))));
                });
            });
        });
    }
}
