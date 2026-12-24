package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.EnumMap;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** An ECS observer can interact with a just-created portable case before block placement returns. */
final class BatteryObserverTests {
    private static final String ID = Batteries.HIGH_CAPACITY;
    private static final long PARTIAL = 763_501, NOMINAL = 1_000_000;
    private static volatile BatteryObserverTests active;
    private enum Lane { CONTROL, TOP_UP, ALMOST_FULL, FULL, MAXIMUM, DRAW, BLANK, REPLACE, REPLACE_CHARGED, HAND }
    private static final class Seen {
        Battery first, replacement;
        long before, transfer;
    }
    private final SelfTest test;
    private final World world;
    private final ConstructionCatalogueTests plot;
    private final EnumMap<Lane, Rig> rigs = new EnumMap<>(Lane.class);
    private final EnumMap<Lane, Seen> seen = new EnumMap<>(Lane.class);
    private final long maximum;

    BatteryObserverTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 640);
        maximum = template().portableCapacity();
        for (var lane : Lane.values()) rigs.put(lane, plot.new Rig(5 + lane.ordinal(), ID, 200));
    }

    @SuppressWarnings("unchecked")
    private static ComponentType<ChunkStore, Battery> type() {
        return (ComponentType<ChunkStore, Battery>) ChunkStore.REGISTRY.getData().getComponentType(Battery.ID);
    }

    private static Battery template() { return Blocks.template(BlockType.getAssetMap().getAsset(ID), type()); }

    private ItemStack stock(Lane lane) {
        long q = switch (lane) {
            case BLANK -> 0;
            case ALMOST_FULL -> NOMINAL - 3;
            case FULL -> NOMINAL;
            case MAXIMUM -> maximum;
            default -> PARTIAL;
        };
        return q == 0 ? new ItemStack(ID) : ItemEnergy.with(new ItemStack(ID), q, Math.max(NOMINAL, q));
    }

    void run(PretendPlayer owner, Runnable done) {
        var loaded = PeerWorld.prepare(world, plot.x(), 200, plot.z(), () -> true);
        test.when(loaded::isDone, 20 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the portable observer lanes")) {
                done.run();
                return;
            }
            rigs.values().forEach(r -> r.build(owner));
            test.later(6, () -> rigs.values().forEach(Rig::frame));
            test.when(() -> rigs.values().stream().allMatch(Rig::ready), 20 * world.getTps(), () -> {
                test.expect(maximum > NOMINAL && template().getAmount() == 0, "start with an empty portable template");
                active = this;
                for (var lane : Lane.values()) {
                    var r = rigs.get(lane);
                    if (lane == Lane.HAND) {
                        var ref = owner.ref().getReference();
                        var mode = ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode();
                        Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
                        test.expect(owner.place(stock(lane), new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE),
                            "hand payment still uses the native charge ledger");
                        Player.setGameMode(ref, mode, ref.getStore());
                        continue;
                    }
                    var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                    test.expect(port != null && port.insert(stock(lane), false) == 1, "one portable unit in " + lane);
                    r.placer().setEnergy(400);
                }
                test.later(3 * world.getTps(), () -> {
                    active = null;
                    for (var lane : Lane.values()) observe(lane);
                    test.expect(template().getAmount() == 0, "portable stock never writes the shared template");
                    test.later(4 * world.getTps(), () -> {
                        for (var lane : Lane.values()) recovered(lane);
                        boundary(owner, done);
                    });
                });
            });
        });
    }

    private void observe(Lane lane) {
        var r = rigs.get(lane);
        var s = seen.get(lane);
        var battery = Batteries.at(world, r.px, r.py, r.pz);
        var loose = DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 4),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3));
        long charge = ItemEnergy.get(stock(lane));
        var input = Containers.stacks(r.placer().input());
        long delta = switch (lane) {
            case TOP_UP, BLANK -> 137;
            case ALMOST_FULL -> 3;
            case DRAW -> -169;
            default -> 0;
        };
        long left = settled(lane, charge + delta);
        long initial = s == null ? -1 : s.before;
        long original = s == null ? -1 : s.first.getAmount();
        long actual = battery == null ? -1 : battery.getAmount();
        test.expect(s != null && (lane == Lane.HAND || initial == charge) && original == charge + delta && s.transfer == delta
                && battery == (s.replacement == null ? s.first : s.replacement) && actual == left
                && r.placer().getAmount() == 0 && input.isEmpty() && loose.isEmpty(),
            "portable observer " + lane + " saw " + initial + " original " + original + " live " + actual
                + " budget " + r.placer().getAmount() + " stock " + input.size() + " loose " + loose.size());
        if (battery != null && input.isEmpty()) r.breaker().setEnergy(5240);
    }

    private long settled(Lane lane, long original) {
        return switch (lane) {
            case REPLACE -> 0;
            case REPLACE_CHARGED -> 37;
            default -> original;
        };
    }

    private void recovered(Lane lane) {
        var r = rigs.get(lane);
        var s = seen.get(lane);
        long actual = settled(lane, ItemEnergy.get(stock(lane)) + (s == null ? 0 : s.transfer));
        var item = actual == 0 ? new ItemStack(ID) : ItemEnergy.with(new ItemStack(ID), actual, Math.max(NOMINAL, actual));
        var loose = DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 4),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3));
        test.expect(Blocks.type(world, r.px, r.py, r.pz) == BlockType.EMPTY
                && r.placer().getAmount() == 0 && r.placer().input().isEmpty() && loose.isEmpty()
                && r.breaker().getAmount() == 0 && Containers.stacks(r.breaker().output()).equals(List.of(item)),
            "Dig returns one portable case carrying " + actual + " E after " + lane);
    }

    /** The arm remains active in its own section while its target falls asleep during payment. */
    private void boundary(PretendPlayer owner, Runnable done) {
        int far = (plot.z() & ~31) + 32;
        var other = new ConstructionCatalogueTests(test, world, plot.x(), far - 2);
        var r = other.new Rig(1, ID, 200);
        var loaded = PeerWorld.prepare(world, r.px, r.py, r.pz, () -> true);
        test.when(loaded::isDone, 20 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the portable payment boundary")) {
                done.run();
                return;
            }
            r.build(owner);
            test.later(6, () -> {
                r.frame();
                var machine = r.placer();
                var section = Blocks.sectionRef(world, r.px, r.py, r.pz);
                var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
                var item = stock(Lane.MAXIMUM);
                machine.input().setItemStackForSlot((short) 0, item);
                int[] attempts = {0};
                var listener = machine.input().registerChangeEvent(event -> {
                    if (machine.input().isEmpty() && attempts[0]++ == 0)
                        section.getStore().ensureAndGetComponent(section, sleeping);
                });
                machine.setEnergy(400);
                test.when(() -> attempts[0] > 0, 4 * world.getTps(), () -> test.later(2, () -> {
                    listener.unregister();
                    section.getStore().tryRemoveComponent(section, sleeping);
                    test.expect(attempts[0] == 1 && machine.getAmount() == 400
                            && Containers.stacks(machine.input()).equals(List.of(item))
                            && Blocks.type(world, r.px, r.py, r.pz) == BlockType.EMPTY,
                        "a sleeping target retains the complete portable reserve in the inlet");
                    test.later(3 * world.getTps(), () -> {
                        var b = Batteries.at(world, r.px, r.py, r.pz);
                        test.expect(b != null && b.getAmount() == maximum && machine.input().isEmpty()
                                && machine.getAmount() == 0,
                            "waking the target restores the paid portable reserve exactly once");
                        done.run();
                    });
                }));
            });
        });
    }

    static final class Watch extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() { return BlockModule.BlockStateInfo.getComponentType(); }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            var probe = active;
            if (probe == null || reason != AddReason.SPAWN || store.getExternalData().getWorld() != probe.world) return;
            var here = BlockEntities.position(ref, buffer);
            if (here == null) return;
            for (var lane : Lane.values()) {
                var r = probe.rigs.get(lane);
                if (!here.equals(r.px, r.py, r.pz) || probe.seen.containsKey(lane)) continue;
                var battery = buffer.getComponent(ref, type());
                if (battery == null) return;
                var s = new Seen();
                probe.seen.put(lane, s);
                s.first = battery;
                s.before = battery.getAmount();
                switch (lane) {
                    case TOP_UP, ALMOST_FULL, FULL, MAXIMUM, BLANK -> s.transfer = battery.insert(137, false);
                    case DRAW -> s.transfer = -battery.extract(169, false);
                    case REPLACE, REPLACE_CHARGED -> {
                        s.replacement = (Battery) template().clone();
                        if (lane == Lane.REPLACE_CHARGED) s.replacement.setEnergy(37);
                        buffer.replaceComponent(ref, type(), s.replacement);
                    }
                    default -> {}
                }
                return;
            }
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {}
    }
}
