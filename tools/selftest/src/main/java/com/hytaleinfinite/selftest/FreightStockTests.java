package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.freight.StockTuning;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Opposing paid heads for stock that must remain disconnected and at its factory settings. */
final class FreightStockTests {
    private static final List<String> PARTS = List.of(
        "Kinetic_Packager", "Kinetic_Repackager", "Kinetic_Stock_Link", "Kinetic_Stock_Requester",
        "Kinetic_Delivery_Port", "Kinetic_Postbox", "Kinetic_Factory_Gauge", "Kinetic_Sale_Table",
        "Kinetic_Parcel_Filter", "Kinetic_Market_Cloth", "Kinetic_Creative_Supply_Crate");
    private final ConstructionCatalogueTests plot;
    private final SelfTest test;
    private final World world;
    private final List<Rig> parts = new ArrayList<>();

    FreightStockTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 448);
        for (String id : PARTS) parts.add(plot.new Rig(parts.size(), id, 295));
    }

    static boolean stock(String id) { return PARTS.contains(id); }
    private long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private Rig part(String key) { return parts.get(PARTS.indexOf("Kinetic_" + key)); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private int loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 1, r.py - 2, r.pz - 1),
            new Vector3d(r.px + 2, r.py + 5, r.pz + 2)).size();
    }

    void run(PretendPlayer owner, Runnable done) {
        var loaded = PeerWorld.prepare(world, plot.x(), 264, plot.z(), () -> true)
            .thenCombine(PeerWorld.prepare(world, plot.x(), 296, plot.z(), () -> true), (a, b) -> a && b);
        test.when(loaded::isDone, 30 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load an isolated freight yard")) {
                done.run();
                return;
            }
            var ref = owner.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            owner.stand(plot.x() + 1.5, 300, plot.z() + 1.5);
            test.later(12, () -> build(owner, () -> {
                Player.setGameMode(ref, mode, store);
                owner.stand(start.x, start.y, start.z);
                done.run();
            }));
        });
    }

    private void build(PretendPlayer owner, Runnable done) {
        parts.forEach(r -> r.build(owner));
        test.later(6, () -> parts.forEach(Rig::frame));
        test.when(() -> parts.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
            var ref = owner.ref().getReference();
            test.expect(!part("Creative_Supply_Crate").placer().takes(new ItemStack("Kinetic_Creative_Supply_Crate")),
                "an Adventure builder cannot insert a Creative Supply Crate");
            Player.setGameMode(ref, GameMode.Creative, ref.getStore());
            for (var r : parts) {
                var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                var item = new ItemStack(r.id);
                test.expect(port != null && port.insert(ItemEnergy.with(item, 1, 2), false) == 0
                    && port.insert(item, true) == 1 && r.placer().input().isEmpty()
                    && port.insert(item, false) == 1, "catalogue inlet " + r.id);
                r.placer().setEnergy(400);
            }
            test.later(5 * world.getTps(), () -> installed(owner, done));
        });
    }

    private void installed(PretendPlayer owner, Runnable done) {
        checkOperators(owner);
        for (var r : parts) {
            test.expect(r.id.equals(Blocks.withoutState(type(r)).getId()) && r.placer().input().isEmpty()
                    && r.placer().getAmount() == 0 && loose(r) == 0
                    && owner.ref().getUuid().equals(HandFixtureTests.owner(world, r))
                    && Blocks.rotate(Blocks.rotation(world, r.px, r.py, r.pz), 0, 1, 0).y == 1,
                "catalogue install " + r.id + " got " + type(r).getId() + " " + r.placer().status());
            if (type(r) != BlockType.EMPTY) r.breaker().setEnergy(5240);
        }
        test.later(4 * world.getTps(), () -> {
            for (var r : parts) {
                var drops = Containers.stacks(r.breaker().output());
                int count = loose(r);
                test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                        && drops.equals(List.of(new ItemStack(r.id))) && count == 0
                        && "Rock_Stone".equals(Blocks.type(world, r.px, r.py - 1, r.pz).getId()),
                    "catalogue recover " + r.id + " as " + r.id + " got " + type(r).getId()
                        + " " + r.breaker().status() + " " + drops + " loose " + count);
            }
            if (parts.stream().allMatch(r -> type(r) == BlockType.EMPTY)) hand(owner, done);
            else done.run();
        });
    }

    private void hand(PretendPlayer owner, Runnable done) {
        var ref = owner.ref().getReference();
        Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        for (var r : parts) {
            if (r == part("Creative_Supply_Crate")) Player.setGameMode(ref, GameMode.Creative, ref.getStore());
            r.placer().setEnergy(0);
            r.breaker().output().clear();
            r.breaker().setEnergy(0);
            test.expect(owner.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                "hand fit disconnected " + r.id);
        }
        test.later(8, () -> {
            checkOperators(owner);
            for (var r : parts) {
                test.expect(owner.ref().getUuid().equals(HandFixtureTests.owner(world, r)), "paid hand stamp " + r.id);
                r.breaker().setEnergy(5240);
            }
            test.later(5 * world.getTps(), () -> {
                for (var r : parts) {
                    test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0 && loose(r) == 0
                            && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id))),
                        "Dig recovers one hand-fitted " + r.id + " · " + type(r).getId() + " " + r.breaker().status());
                }
                if (parts.stream().allMatch(r -> type(r) == BlockType.EMPTY)) protect(owner, done);
                else done.run();
            });
        });
    }

    private Freight freight(Rig r) { return Freight.at(world, r.px, r.py, r.pz); }
    private StockMarket counter(Rig r) { return StockMarket.at(world, r.px, r.py, r.pz); }

    private void checkOperators(PretendPlayer owner) {
        var placed = owner.ref().getUuid();
        var other = UUID.randomUUID();
        for (String name : List.of("Packager", "Stock_Link", "Stock_Requester")) {
            var f = freight(part(name));
            test.expect(f != null && f.configurable(placed) && !f.configurable(other),
                "preserve the freight builder on " + name);
        }
        for (String name : List.of("Factory_Gauge", "Sale_Table", "Market_Cloth")) {
            var m = counter(part(name));
            test.expect(m != null && m.controlsAccess(placed) && !m.controlsAccess(other),
                "preserve the counter owner on " + name);
        }
        var link = freight(part("Stock_Link"));
        var requester = freight(part("Stock_Requester"));
        var gauge = counter(part("Factory_Gauge"));
        test.expect(link != null && requester != null && gauge != null
                && Stream.of(link.stockGroup(), requester.stockGroup(), gauge.stockGroup())
                    .filter(Objects::nonNull).distinct().count() == 3,
            "all three stock hosts have independent, nonempty network keys");
    }

    private Rig paired() { return plot.new Rig(12, "Kinetic_Stock_Link", 295); }

    private void pin(Runnable action) {
        var loaded = PeerWorld.prepare(world, plot.x(), 296, plot.z(), () -> true);
        test.when(loaded::isDone, 30 * world.getTps(), () -> {
            test.expect(loaded.getNow(false), "load the saved freight yard");
            action.run();
        });
    }

    private List<Rig> restartRigs() {
        var selected = new ArrayList<>(parts);
        selected.add(paired());
        return selected;
    }

    private void control(boolean pause) {
        var port = part("Delivery_Port");
        test.place(port.px + 1, port.py, port.pz, pause ? "Signals_Constant" : "air", Direction.UP);
    }

    private void sleepingPlacement(PretendPlayer builder) {
        // The dedicated server normally wakes this yard one tick after the keep-loaded request.
        // Force that same boundary even when a slow test has already allowed it to wake.
        var first = part("Packager");
        var at = new Vector3i(first.px, first.py, first.pz - 3);
        var section = Blocks.sectionRef(world, at.x, at.y, at.z);
        var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
        var actor = builder.ref().getReference();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var hand = bar.getInventory();
        short slot = bar.getActiveSlot();
        var before = hand.getItemStack(slot);
        var stock = new ItemStack("Circuitry_Block_Placer");
        try {
            hand.setItemStackForSlot(slot, stock, false);
            section.getStore().ensureComponent(section, sleeping);
            boolean placed = PretendPlayer.placeHeld(actor, new Vector3i(at), RotationTuple.NONE);
            test.expect(!placed && stock.equals(hand.getItemStack(slot))
                    && Blocks.type(world, at.x, at.y, at.z) == BlockType.EMPTY,
                "leave the builder's paid head in hand until its section can record an owner");
        } finally {
            if (ItemStack.isEmpty(before)) hand.removeItemStackFromSlot(slot);
            else hand.setItemStackForSlot(slot, before, false);
            section.getStore().tryRemoveComponent(section, sleeping);
        }
    }

    void prepareRestart(PretendPlayer builder, Runnable next) {
        pin(() -> {
            var body = builder.ref().getReference();
            var store = body.getStore();
            var mode = store.getComponent(body, Player.getComponentType()).getGameMode();
            Player.setGameMode(body, GameMode.Adventure, store);
            builder.stand(plot.x() + 1.5, 300, plot.z() + 1.5);
            sleepingPlacement(builder);
            var rigs = restartRigs();
            rigs.forEach(r -> r.build(builder));
            test.later(6, () -> rigs.forEach(Rig::frame));
            test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
                Player.setGameMode(body, GameMode.Creative, store);
                test.expect(CreativePower.enabled(world)
                        && part("Creative_Supply_Crate").placer().takes(new ItemStack("Kinetic_Creative_Supply_Crate")),
                    "a Creative operator must be present at the freight yard before saving a crate");
                rigs.forEach(Rig::supply);
                test.later(4 * world.getTps(), () -> {
                    Player.setGameMode(body, mode, store);
                    boolean paid = rigs.stream().allMatch(r -> r.id.equals(Blocks.withoutState(type(r)).getId())
                        && r.placer().getAmount() == 0 && r.placer().input().isEmpty());
                    if (!test.expect(paid, "install twelve detached freight fittings for restart")) {
                        next.run();
                        return;
                    }
                    var link = paired();
                    var copy = StockTuning.preset(new ItemStack("Kinetic_Stock_Requester"), freight(link),
                        "Test address", List.of(new ItemStack("Rock_Basalt")), false);
                    BlockEntities.markChanged(world, link.px, link.py, link.pz);
                    test.expect(copy != null, "export one of the two distinct pairing keys before shutdown");
                    var port = part("Delivery_Port");
                    var input = ItemLookup.find(world, port.px, port.py, port.pz, null);
                    test.expect(input != null && input.insert(parcel(), false) == 1, "pay for a restart parcel");
                    test.when(() -> freight(port).flight() > 0, world.getTps() * 3, () -> {
                        control(true);
                        test.later(12, next);
                    });
                });
            });
        });
    }

    private ItemStack parcel() {
        // Supply a known wrapper. A newly drawn random wrapper differs between both server boots.
        return Parcel.seal(List.of(new ItemStack("Rock_Basalt", 3)), "1", new ItemStack(Parcel.SMALL));
    }

    void saving() {
        var privateLink = freight(part("Stock_Link"));
        var publicLink = freight(paired());
        test.expect(privateLink != null && publicLink != null && privateLink.stockGroup() != null
                && publicLink.stockGroup() != null && !privateLink.stockGroup().equals(publicLink.stockGroup())
                && Freight.CODEC.encode(privateLink, new ExtraInfo()).asDocument().getBoolean("UnusedGroup").getValue()
                && !Freight.CODEC.encode(publicLink, new ExtraInfo()).asDocument().getBoolean("UnusedGroup").getValue(),
            "only the unshared stock key is available for recovery");
        var source = freight(part("Delivery_Port"));
        var target = freight(part("Postbox"));
        test.expect(source != null && source.flight() > 0 && source.contents().equals(List.of(parcel()))
                && target != null && target.contents().isEmpty(), "the paid parcel remains at its sender across shutdown");
    }

    void resume(Runnable done) {
        pin(() -> {
            var rigs = restartRigs();
            test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * world.getTps(), () -> {
                saving();
                test.expect(world.getPlayerRefs().isEmpty(), "no owner authorizes a Creative freight stroke after reboot");
                for (var r : rigs) {
                    if (test.expect(r.id.equals(Blocks.withoutState(type(r)).getId()) && r.ready(),
                            "recover the correct saved body before Dig " + r.id)) r.breaker().setEnergy(5240);
                }
                test.later(4 * world.getTps(), () -> {
                    for (var r : rigs) {
                        boolean protectedBody = r == rigs.getLast() || r == part("Delivery_Port")
                            || r == part("Creative_Supply_Crate") || r == part("Postbox");
                        boolean ok = protectedBody ? type(r) != BlockType.EMPTY && r.breaker().getAmount() == 5240
                            && r.breaker().progressShare() == 0 && r.breaker().output().isEmpty()
                            : type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                                && Containers.stacks(r.breaker().output()).equals(List.of(new ItemStack(r.id)));
                        test.expect(ok && loose(r) == 0,
                            (protectedBody ? "hold reserved freight after restart " : "autonomous freight recovery ")
                                + r.id + " at " + r.px + "/" + r.pz + " got " + type(r).getId());
                        r.breaker().setEnergy(0);
                    }
                    control(false);
                    test.later(5 * world.getTps(), () -> {
                        var source = freight(part("Delivery_Port"));
                        var target = freight(part("Postbox"));
                        test.expect(target != null && target.contents().equals(List.of(parcel()))
                                && source != null && source.contents().isEmpty() && world.getPlayerRefs().isEmpty(),
                            "deliver the saved parcel exactly once after the remote hold opens");
                        done.run();
                    });
                });
            });
        });
    }

    private void protect(PretendPlayer owner, Runnable done) {
        var ownerRef = owner.ref().getReference();
        Player.setGameMode(ownerRef, GameMode.Creative, ownerRef.getStore());
        for (var r : parts) {
            r.breaker().output().clear();
            test.expect(owner.place(new ItemStack(r.id), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                "prepare protected freight station " + r.id);
        }
        test.later(9, () -> {
            var press = part("Packager");
            var unpack = part("Repackager");
            var register = part("Stock_Link");
            var courier = part("Delivery_Port");
            var post = part("Postbox");
            var till = part("Sale_Table");
            var floor = BlockPos.offset(pos(till), Direction.DOWN);
            var cloth = part("Market_Cloth");
            var sample = new ItemStack("Rock_Basalt", 3);
            var box = Parcel.seal(List.of(sample), 1);
            var dispatch = ItemLookup.find(world, courier.px, courier.py, courier.pz, null);
            test.expect(dispatch != null && dispatch.insert(box, false) == 1, "dispatch one sealed parcel at an empty address");
            var follower = part("Stock_Requester");
            var order = StockTuning.preset(new ItemStack(follower.id), freight(register), "West", List.of(sample), false);
            test.expect(order != null && StockTuning.channel(order) != 0, "copy the fresh key to an otherwise unplaced requester");
            freight(follower).address("Stockroom");
            freight(unpack).address("Pier");
            counter(part("Parcel_Filter")).address("Outbound");
            var gauge = counter(part("Factory_Gauge"));
            test.expect(gauge.leaveGroup(owner.ref().getUuid()), "disconnect a new gauge from its private network");
            test.expect(FreightSystem.trigger(world, press.px, press.py, press.pz), "reserve an empty packager stroke");
            var crate = part("Creative_Supply_Crate");
            var supply = SupplyCrate.at(world, crate.px, crate.py, crate.pz);
            supply.configure(world, owner.ref(), sample);
            boolean[] hit = new boolean[2];
            var permissions = MachinePermissions.register(c -> {
                if (c.world() != world || !FieldMachines.BREAKER.equals(c.action())
                        || !owner.ref().getUuid().equals(c.builder())) return MachinePermissions.Decision.PASS;
                long at = BlockPos.pack(c.x(), c.y(), c.z());
                if (at == floor && c.kind() == MachinePermissions.Kind.USE) {
                    hit[0] = true;
                    return MachinePermissions.Decision.DENY;
                }
                if (at == pos(cloth) && !hit[1] && cloth.breaker().progressShare() > .9) {
                    hit[1] = true;
                    counter(cloth).address("Last chance");
                }
                return MachinePermissions.Decision.PASS;
            });
            test.when(() -> freight(courier).flight() > 0, world.getTps() * 3, () -> {
                test.expect(freight(courier).flight() > 0 && freight(post).contents().isEmpty(),
                    "the otherwise unconfigured Postbox is already a flight destination");
                parts.forEach(r -> r.breaker().setEnergy(5240));
                test.later(9, () -> {
                    test.expect(post.breaker().progressShare() == 0 && courier.breaker().progressShare() == 0
                            && freight(courier).flight() > 0 && freight(post).contents().isEmpty(),
                        "a destination does not begin breaking while the parcel is still on its way");
                    courier.breaker().setEnergy(0);
                });
                test.later(5 * world.getTps(), () -> {
                    permissions.close();
                    test.expect(hit[0] && hit[1], "honor the market floor claim and recheck a listing at contact");
                    for (var r : parts) {
                        test.expect(type(r) != BlockType.EMPTY && Blocks.withoutState(type(r)).getId().equals(r.id)
                                && r.breaker().getAmount() == (r == courier ? 0 : 5240)
                                && r.breaker().output().isEmpty() && loose(r) == 0,
                            "protected freight stock survives Dig unchanged " + r.id + " got " + type(r).getId());
                        r.breaker().setEnergy(0);
                    }
                    var received = freight(post);
                    test.expect(received != null && received.contents().equals(List.of(box))
                            && freight(courier) != null && freight(courier).contents().isEmpty()
                            && supply.sample() != null && freight(register) != null && freight(register).stockGroup() != null,
                        "the courier delivers once while the crate and exported stock key stay in place");
                    connectedStop(post, box, done);
                });
            });
        });
    }

    private void connectedStop(Rig post, ItemStack box, Runnable done) {
        var bin = ItemLookup.find(world, post.px, post.py, post.pz, null);
        test.expect(bin != null && box.equals(bin.extract(1, box::equals, false)), "empty the delivery before checking rail service");
        int sx = post.px + 4;
        test.place(sx, post.py - 1, post.pz, "Rock_Stone", Direction.UP);
        test.place(sx, post.py, post.pz, "Kinetic_Rail_Stop", Direction.UP);
        test.later(12, () -> {
            test.expect(Railways.mailStop(world, pos(post)) == BlockPos.pack(sx, post.py, post.pz),
                "assign the empty Postbox to a rail stop four blocks away");
            post.breaker().setEnergy(5240);
            test.later(4 * world.getTps(), () -> {
                test.expect(type(post) != BlockType.EMPTY && post.breaker().getAmount() == 5240
                        && post.breaker().output().isEmpty(), "a remote rail stop keeps its empty Postbox");
                test.place(sx, post.py, post.pz, "air", Direction.UP);
                test.later(4 * world.getTps(), () -> {
                    test.expect(type(post) == BlockType.EMPTY && post.breaker().getAmount() == 0 && loose(post) == 0
                            && Containers.stacks(post.breaker().output()).equals(List.of(new ItemStack(post.id))),
                        "after departure and stop removal a single terminal refund reaches the tray");
                    done.run();
                });
            });
        });
    }
}
