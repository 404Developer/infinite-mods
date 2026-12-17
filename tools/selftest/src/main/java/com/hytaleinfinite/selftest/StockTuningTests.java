package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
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
        Blocks.place(world, x, y, z + 10, LINK, UP);
        Freight.at(world, x, y, z + 10).cycleNetwork(6);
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
        test.expect(reader.pair(visitor.ref().getUuid()) && reader.networkLabel().equals("K7") && reader.stockGroup() != null,
            "start a distinct paired network without changing the channel");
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
            clear();
            test.later(5, () -> {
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
