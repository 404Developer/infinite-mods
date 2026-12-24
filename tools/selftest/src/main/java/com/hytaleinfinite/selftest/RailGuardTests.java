package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailOrders.Result;
import com.hytaleinfinite.kinetic.rail.RailPost;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TrackBuilder;
import com.hytaleinfinite.kinetic.rail.Trackside;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Exercise real connection, reservation and loading actions during paid installation and Dig. */
final class RailGuardTests {
    private final SelfTest test;
    private final World world;
    private final List<Rig> rigs = new ArrayList<>();
    private final ItemStack cargo = new ItemStack("Ingredient_Bar_Copper", 7).withMetadata("RailLot", Codec.INTEGER, 22);
    private final ItemStack wagon = new ItemStack(Railways.WAGON);

    RailGuardTests(ConstructionCatalogueTests plot) {
        test = plot.test();
        world = plot.world();
        for (String item : List.of("Wide_Rail", "Wide_Ramp_Rail", "Rail_Stop", "Rail", "Rail",
                "Cart_Assembler", "Detector_Rail", "Rail", "Rail", "Rail",
                "Rail", "Rail_Stop", "Rail", "Rail", "Curved_Rail",
                "Rail", "Rail", "Rail", "Rail", "Wide_Rail"))
            rigs.add(plot.new Rig(rigs.size(), "Kinetic_" + item, 132));
    }

    void run(PretendPlayer owner, Runnable next) {
        rigs.forEach(r -> r.build(owner));
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 20 * world.getTps(), () -> install(owner, next));
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private static long offset(Rig r, int dx, int dy, int dz) { return BlockPos.offset(pos(r), dx, dy, dz); }
    private static Vector3i at(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.withoutState(Blocks.type(world, r.px, r.py, r.pz)); }
    private Rail track(Rig r) { return Rail.at(world, r.px, r.py, r.pz); }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    private void put(Rig r, int dx, int dy, int dz, String id) {
        test.place(r.px + dx, r.py + dy, r.pz + dz, id, Direction.UP);
    }

    private boolean held(Rig r) {
        return r.id.equals(type(r).getId()) && track(r) != null && clean(r)
            && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty();
    }

    private boolean paid(Rig r) {
        return type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0 && clean(r)
            && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id)));
    }

    private ItemStack use(Rig r, int dz, ItemStack item, boolean crouch, Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (!ItemStack.isEmpty(item)) hand.setItemStackForSlot((short) 0, item);
        var result = RailOrders.use(world, r.px, r.py, r.pz + dz, hand, (short) 0, crouch);
        test.expect(result == expected, "rail action " + expected + " returned " + result);
        return hand.getItemStack((short) 0);
    }

    private static InventoryComponent.Hotbar hotbar(PretendPlayer owner) {
        var ref = owner.ref().getReference();
        return ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    private void select(PretendPlayer owner, Rig r, String item) {
        var bar = hotbar(owner);
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), new ItemStack(item), false);
        owner.stand(r.px + 2.5, r.py, r.pz + 2.5);
        test.expect(Trackside.select(world, owner.ref(), pos(r), false), "mark " + r.id + " with " + item);
    }

    private void install(PretendPlayer owner, Runnable next) {
        var wide = rigs.get(0);
        var ramp = rigs.get(1);
        var stop = rigs.get(2);
        var grade = rigs.get(3);
        var late = rigs.get(4);
        var clamp = rigs.get(5);
        var mark = rigs.get(7);
        var free = rigs.get(8);
        var post = rigs.get(9);
        var tray = rigs.get(11);
        var unbound = rigs.get(15);
        var framed = rigs.get(19);
        var bar = hotbar(owner);
        var previous = bar.getActiveItem();
        var inlet = ItemLookup.find(world, unbound.px, unbound.py, unbound.pz - unbound.reach, Direction.UP);
        for (String item : List.of(RailPost.STATION, RailPost.LIGHT, RailPost.OBSERVER)) {
            test.expect(inlet != null && inlet.insert(new ItemStack(item), false) == 0
                    && !owner.place(new ItemStack(item), at(unbound), RotationTuple.NONE) && type(unbound) == BlockType.EMPTY,
                "no unselected post by hand or Placer " + item);
        }
        for (int i = 0; i < rigs.size(); i++) {
            var r = rigs.get(i);
            if (i <= 5 || r == free) {
                var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                test.expect(port != null && port.insert(new ItemStack(r.id), false) == 1, "offer paid " + r.id);
            } else if (r == unbound) put(r, 0, 0, 0, r.id);
            else if (r != framed) test.expect(owner.place(new ItemStack(r.id), at(r), RotationTuple.NONE),
                "fit protected " + r.id + " in lane " + i);
        }
        put(stop, 4, 0, 0, Freight.POSTBOX_ITEM);
        put(grade, 0, -1, 1, "Kinetic_Ramp_Rail");
        put(post, -16, -1, 0, "Rock_Stone");
        put(tray, -3, 0, 0, ChainConveyors.STATION);
        put(framed, 0, -1, 1, "Rock_Stone");
        test.expect(owner.place(new ItemStack(framed.id), at(framed).add(0, 0, 1), RotationTuple.NONE),
            "center the wide track beneath a one-column gantry");
        for (int x = -1; x <= 1; x++) for (int z = 0; z <= 2; z++)
            if (x != 0 || z != 1) put(framed, x, 5, z, WorkArea.MARKER);
        var entity = EntityStore.REGISTRY.newHolder();
        entity.addComponent(TransformComponent.getComponentType(), new TransformComponent(
            new Vector3d(clamp.px + .5, clamp.py + .1, clamp.pz + .5), Rotation3f.ZERO));
        entity.addComponent(MinecartComponent.getComponentType(), new MinecartComponent("Rail_Kart"));
        entity.addComponent(Velocity.getComponentType(), new Velocity(new Vector3d()));
        entity.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        var store = world.getEntityStore().getStore();
        var cart = store.addEntity(entity, AddReason.SPAWN);
        var train = rigs.get(18);
        var side = new AtomicBoolean();
        var rise = new AtomicBoolean();
        var connected = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.PLACER.equals(c.action()) || !owner.ref().getUuid().equals(c.builder()))
                return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(late) && late.placer().progressShare() > .9 && connected.compareAndSet(false, true))
                put(late, 0, 0, 1, late.id);
            if (c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            if (cell == offset(wide, 1, 0, 0)) side.set(true);
            else if (cell == offset(ramp, 1, 1, 0)) rise.set(true);
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        test.later(5, () -> {
            owner.stand(train.px + 2.5, train.py, train.pz + 2.5);
            use(train, 0, wagon, true, Result.PARKED);
            use(train, 0, cargo, false, Result.LOADED);
            var check = new BreakBlockEvent(world.getChunkStore(), new ItemStack(FieldMachines.BREAKER), at(train), type(train));
            BlockBreaks.consult(owner.ref().getReference(), check);
            test.expect(check.isCancelled(), "an occupied rail vetoes a permission probe");
        });
        test.later(12, () -> {
            test.expect(track(train) != null && !track(train).wreck() && train.id.equals(type(train).getId())
                    && track(train).parked() && cargo.equals(track(train).cargo()),
                "a read-only break probe never derails the train or refunds its track");
            test.expect(ChainConveyors.anchor(world, pos(tray), offset(tray, -3, 0, 0)).startsWith("Station linked"),
                "anchor a parcel tray beyond the ordinary fitting contacts");
            select(owner, post, RailPost.STATION);
            test.expect(owner.place(new ItemStack(RailPost.STATION), at(post).add(-16, 0, 0), RotationTuple.NONE),
                "place a station post at full reach");
            owner.stand(mark.px + .5, mark.py, mark.pz + 3.5);
            bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), new ItemStack(mark.id, 12), false);
            test.expect(TrackBuilder.use(world, owner.ref(), pos(mark), bar.getActiveItem(), false), "select a line near the arm");
            mark.breaker().setEnergy(5240);
            for (var r : List.of(wide, ramp, stop, grade, late, clamp, free)) r.placer().setEnergy(400);
        });
        test.later(3 * world.getTps(), () -> {
            policy.close();
            test.expect(side.get() && rise.get() && connected.get(), "claims include the side and high ramp before payment");
            for (var r : List.of(wide, ramp, stop, grade, late, clamp)) {
                test.expect(type(r) == BlockType.EMPTY && clean(r) && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))),
                    "blocked Placer keeps a full budget and " + r.id + " at lane " + rigs.indexOf(r));
            }
            test.expect(held(mark) && free.id.equals(type(free).getId()) && free.placer().getAmount() == 0
                    && free.placer().input().isEmpty() && new ItemStack(mark.id, 12).equals(bar.getActiveItem()),
                "keep the selected rail and inventory while installing an independent rail");
            TrackBuilder.use(world, owner.ref(), pos(mark), bar.getActiveItem(), true);
            if (cart != null && cart.isValid()) store.removeEntity(cart, RemoveReason.REMOVE);
            put(stop, 4, 0, 0, "air");
            put(grade, 0, -1, 1, "air");
            put(late, 0, 0, 1, "air");
            select(owner, rigs.get(16), RailPost.OBSERVER);
            owner.stand(mark.px + .5, mark.py + 6, mark.pz + 3.5);
            test.later(3 * world.getTps(), () -> {
                for (var r : List.of(wide, ramp, stop, grade, late, clamp)) {
                    test.expect(r.id.equals(type(r).getId()) && track(r) != null && clean(r)
                            && r.placer().getAmount() == 0 && r.placer().input().isEmpty(),
                        "pay for one rail after clearance " + r.id + " at lane " + rigs.indexOf(r));
                }
                test.expect(paid(mark), "release the selected line for paid Dig");
                guard(owner, () -> {
                    if (ItemStack.isEmpty(previous)) bar.getInventory().removeItemStackFromSlot(bar.getActiveSlot());
                    else bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), previous, false);
                    next.run();
                });
            });
        });
    }

    private void guard(PretendPlayer owner, Runnable next) {
        var wide = rigs.get(0);
        var ramp = rigs.get(1);
        var stop = rigs.get(2);
        var branch = rigs.get(3);
        var turn = rigs.get(4);
        var filtered = rigs.get(6);
        var post = rigs.get(9);
        var stock = rigs.get(10);
        var tray = rigs.get(11);
        var late = rigs.get(12);
        var moving = rigs.get(13);
        var marked = rigs.get(16);
        var glued = rigs.get(17);
        var train = rigs.get(18);
        var framed = rigs.get(19);
        var exposed = List.of(wide, ramp, stop, branch, turn, filtered, post, tray, late, moving, rigs.get(15), marked, glued, train);
        if (!test.expect(exposed.stream().allMatch(r -> track(r) != null), "start with live rail fittings")) {
            next.run();
            return;
        }
        put(stop, 4, 0, 0, Freight.POSTBOX_ITEM);
        put(branch, 0, 0, 1, branch.id);
        put(turn, 1, 1, 1, "Kinetic_Curved_Rail");
        test.expect(cargo.equals(use(filtered, 0, cargo, false, Result.FILTERED)), "set a detector programme with a sample");
        test.expect(RailPost.linked(world, offset(post, -16, 0, 0)) == track(post),
            "the outside station post still points at this rail");
        test.expect(Bonds.join(world, pos(glued), offset(glued, 0, -1, 0)) <= 0 && !Bonds.selectable(world, pos(glued)),
            "track pickup never grants glue selection");
        put(glued, 1, -1, 0, "Rock_Stone");
        test.expect(Bonds.join(world, offset(glued, 0, -1, 0), offset(glued, 1, -1, 0)) == 1,
            "bond two support blocks under an empty rail");
        framed.breaker().cycleSize();
        var side = new AtomicBoolean();
        var rise = new AtomicBoolean();
        var arrival = new AtomicBoolean();
        var connection = new AtomicBoolean();
        var reservation = new AtomicBoolean();
        var watch = MachinePermissions.register(c -> {
            if (c.world() != world || !FieldMachines.BREAKER.equals(c.action()) || !owner.ref().getUuid().equals(c.builder()))
                return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (cell == pos(late) && late.breaker().progressShare() > .9 && arrival.compareAndSet(false, true)) {
                use(late, 0, wagon, true, Result.PARKED);
                use(late, 0, cargo, false, Result.LOADED);
            }
            if (cell == pos(moving) && moving.breaker().progressShare() > .9 && connection.compareAndSet(false, true)) {
                test.expect(Blocks.place(world, moving.px, moving.py, moving.pz + 1, moving.id, RotationTuple.NONE),
                    "connect the approach as the cutter arrives");
                test.later(3, () -> approach(moving, reservation));
            }
            if (c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            if (cell == offset(wide, 1, 0, 0)) side.set(true);
            else if (cell == offset(ramp, 1, 1, 0)) rise.set(true);
            else return MachinePermissions.Decision.PASS;
            return MachinePermissions.Decision.DENY;
        });
        for (var r : exposed) r.breaker().setEnergy(5240);
        framed.breaker().setEnergy(5240);
        stock.breaker().setEnergy(5240);
        test.later(5 * world.getTps(), () -> {
            watch.close();
            test.expect(side.get() && rise.get() && arrival.get() && connection.get() && reservation.get(),
                "Dig rechecks overhang claims, changed cargo and an approaching service");
            test.expect(paid(stock), "independent empty rail stays recoverable");
            for (var r : exposed) test.expect(held(r), "Dig preserves lane " + rigs.indexOf(r) + " " + r.id
                + " got " + type(r).getId() + " " + r.breaker().status() + " " + r.breaker().getAmount());
            test.expect(framed.breaker().framed() && framed.breaker().plotWidth() == 1 && framed.breaker().plotDepth() == 1
                    && framed.breaker().output().isEmpty() && framed.breaker().getAmount() == 5240
                    && Rail.at(world, framed.px, framed.py, framed.pz + 1) != null,
                "a wide bed must fit inside the entire framed Dig plot");
            test.expect(Railways.mailStop(world, offset(stop, 4, 0, 0)) == pos(stop)
                    && ChainNode.at(world, tray.px - 3, tray.py, tray.pz).atTrain()
                    && RailPost.linked(world, offset(post, -16, 0, 0)) == track(post),
                "retain both freight services and the linked post outside the Dig columns");
            for (var r : List.of(late, train)) {
                test.expect(track(r) != null && track(r).contents().equals(List.of(wagon, cargo))
                    && track(r).parked(), "rail keeps one paid wagon and exact cargo at lane " + rigs.indexOf(r));
            }
            if (track(late) != null) {
                test.expect(cargo.equals(use(late, 0, null, true, Result.COLLECTED))
                        && wagon.equals(use(late, 0, null, true, Result.RECOVERED)),
                    "recover the late load and wagon independently");
            }
            select(owner, marked, RailPost.OBSERVER);
            test.expect(Trackside.select(world, owner.ref(), pos(marked), true), "clear the pending detector post");
            owner.stand(marked.px + .5, marked.py + 6, marked.pz + 3.5);
            put(stop, 4, 0, 0, "air");
            put(branch, 0, 0, 1, "air");
            put(turn, 1, 1, 1, "air");
            test.later(4 * world.getTps(), () -> {
                for (var r : List.of(wide, ramp, stop, branch, turn, late, marked))
                    test.expect(paid(r), "return one detached rail after clearing lane " + rigs.indexOf(r));
                for (var r : exposed) r.breaker().setEnergy(0);
                framed.breaker().setEnergy(0);
                next.run();
            });
        });
    }

    private void approach(Rig moving, AtomicBoolean reservation) {
        use(moving, 1, wagon, true, Result.PARKED);
        use(moving, 1, cargo, false, Result.LOADED);
        use(moving, 1, null, false, Result.RELEASED);
        var arriving = Rail.at(world, moving.px, moving.py, moving.pz + 1);
        test.when(() -> arriving != null && arriving.phase() > 0, 2 * world.getTps(), () -> {
            if (arriving != null && arriving.phase() > 0 && cargo.equals(arriving.cargo())
                    && held(moving) && !track(moving).occupied())
                reservation.set(wagon.equals(use(moving, 0, wagon, false, Result.BUSY)));
            test.expect(reservation.get(), "an in-flight wagon reserves the unoccupied target before crossing it");
        });
    }
}
