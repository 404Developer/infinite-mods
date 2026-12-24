package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailPost;
import com.hytaleinfinite.kinetic.rail.Trackside;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.rail.RailPost.*;

/** A post consumes its owner's explicit, live F selection. Only a settled post whose
 * track was removed and whose native link has been cleared is eligible for Dig. */
final class PostStockTests {
    private enum Lane {
        STOP(STATION), SIGNAL(LIGHT), DETECTOR(OBSERVER),
        HAND_STOP(STATION), HAND_SIGNAL(LIGHT), HAND_DETECTOR(OBSERVER),
        FAR(LIGHT), CANCEL(STATION), SWAP(OBSERVER), DENIED_RAIL(LIGHT),
        DENIED_BED(OBSERVER), NATIVE(STATION), MAIL(STATION), NEW_OWNER(LIGHT),
        NEW_BOND(STATION), SWEEP(LIGHT), FOREIGN(OBSERVER), TAMPER(STATION),
        BUSY(OBSERVER), DENIED_CUT(LIGHT), STATION_MAIL(STATION), CLAIMED(OBSERVER),
        ADJACENT(LIGHT), MISSING(STATION),
        POST_CLAIM(STATION), POST_REVOKE(LIGHT), POST_RENEW(OBSERVER);
        final String id;
        Lane(String id) { this.id = id; }
    }

    private static final List<Lane> PAID = List.of(Lane.STOP, Lane.SIGNAL, Lane.DETECTOR);
    private static final List<Lane> HAND = List.of(Lane.HAND_STOP, Lane.HAND_SIGNAL, Lane.HAND_DETECTOR);
    private static final List<Lane> BLOCKED = List.of(Lane.FAR, Lane.CANCEL, Lane.SWAP, Lane.DENIED_RAIL,
        Lane.DENIED_BED, Lane.NATIVE, Lane.MAIL, Lane.NEW_OWNER, Lane.POST_CLAIM, Lane.POST_REVOKE, Lane.POST_RENEW);
    private static final List<Lane> CREATION = List.of(Lane.POST_CLAIM, Lane.POST_REVOKE, Lane.POST_RENEW);
    private static volatile PostStockTests active;
    private boolean deniedAfterAdd;
    private final SelfTest test;
    private final World world;
    private final ConstructionCatalogueTests plot;
    private final EnumMap<Lane, Rig> rigs = new EnumMap<>(Lane.class);
    private final EnumSet<Lane> observed = EnumSet.noneOf(Lane.class);

    PostStockTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 576);
        for (var lane : Lane.values()) {
            int i = lane.ordinal();
            int height = CREATION.contains(lane) ? 178 : 200 + 32 * (i / 6) + 10 * (i / 3 % 2);
            rigs.put(lane, plot.new Rig(6 + 5 * (i % 3), lane.id, height));
        }
    }

    static boolean stock(String id) { return STATION.equals(id) || LIGHT.equals(id) || OBSERVER.equals(id); }

    private Rig r(Lane lane) { return rigs.get(lane); }
    private long post(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private long line(Rig r) { return BlockPos.offset(post(r), 8, 0, 0); }
    private long floor(Rig r) { return BlockPos.offset(post(r), Direction.DOWN); }
    private BlockType at(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private int loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 4),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).size();
    }

    void run(PretendPlayer owner, Runnable done) {
        var loaded = PeerWorld.prepare(world, plot.x(), 200, plot.z(), () -> true);
        for (int y : new int[]{178, 232, 264, 296})
            loaded = loaded.thenCombine(PeerWorld.prepare(world, plot.x(), y, plot.z(), () -> true), (a, b) -> a && b);
        var ready = loaded;
        test.when(ready::isDone, 20 * world.getTps(), () -> {
            if (!test.expect(ready.getNow(false), "load the trackside lanes")) {
                done.run();
                return;
            }
            var ref = owner.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            var before = bar.getActiveItem();
            Player.setGameMode(ref, GameMode.Adventure, store);
            owner.stand(plot.x() + 1.5, 315, plot.z() + 1.5);
            test.later(12, () -> {
                for (var r : rigs.values()) {
                    r.build(owner);
                    test.place(r.px + 8, r.py - 1, r.pz, "Rock_Stone", Direction.UP);
                    test.expect(owner.place(new ItemStack("Kinetic_Rail"),
                        new Vector3i(r.px + 8, r.py, r.pz), RotationTuple.NONE), "Adventure rail for " + r.id);
                }
                test.later(6, () -> rigs.values().forEach(Rig::frame));
                test.when(() -> rigs.values().stream().allMatch(Rig::ready), 20 * world.getTps(), () -> {
                    var policy = claims(owner.ref().getUuid());
                    active = this;
                    Runnable restore = () -> {
                        if (ItemStack.isEmpty(before)) bar.getInventory().removeItemStackFromSlot(bar.getActiveSlot());
                        else bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), before, false);
                        Player.setGameMode(ref, mode, store);
                        owner.stand(start.x, start.y, start.z);
                        done.run();
                    };
                    visit(owner, bar, 0, () -> {
                        active = null;
                        policy.close();
                        new PostSessionTests(plot).run(owner, restore);
                    });
                });
            });
        });
    }

    private void visit(PretendPlayer owner, InventoryComponent.Hotbar bar, int i, Runnable done) {
        if (i == Lane.values().length) {
            linked(owner, done);
            return;
        }
        var lane = Lane.values()[i];
        var r = r(lane);
        var item = new ItemStack(r.id);
        var site = new Vector3i(r.px, r.py, r.pz);
        owner.stand(r.px + 8.5, r.py + 2, r.pz + 2.5);
        if (PAID.contains(lane))
            test.expect(!r.placer().takes(item) && !owner.place(item, site, RotationTuple.NONE), "no implicit track " + r.id);
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), item, false);
        test.expect(Trackside.select(world, owner.ref(), line(r), false), "select the exact line " + lane);
        if (!PAID.contains(lane) && !BLOCKED.contains(lane)) {
            test.expect(PretendPlayer.placeHeld(owner.ref().getReference(), site, RotationTuple.NONE)
                && ItemStack.isEmpty(bar.getActiveItem()), "pay for the post by hand " + lane);
            var stock = StockFitting.of(r.id);
            var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
            test.expect(ref != null && RailPost.at(world, post(r)) != null && RailPost.linked(world, post(r)) == null
                && (stock == null || !stock.pristine(world, post(r), at(r), ref, owner.ref().getUuid())),
                "pending native post resists early Dig " + lane);
            test.later(5, () -> visit(owner, bar, i + 1, done));
            return;
        }
        var inlet = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
        var wrong = new ItemStack(r.id.equals(LIGHT) ? STATION : LIGHT);
        test.expect(inlet != null && inlet.insert(wrong, false) == 0
            && inlet.insert(item.withMetadata("Stamp", Codec.INTEGER, 2), false) == 0
            && inlet.insert(item, true) == 1 && r.placer().input().isEmpty() && inlet.insert(item, false) == 1,
            PAID.contains(lane) ? "catalogue inlet " + r.id : "feed protected post " + lane);
        if (lane == Lane.FAR) owner.stand(r.px + 8.5, r.py + 16, r.pz + 2.5);
        if (lane == Lane.MAIL) mail(r);
        var listener = r.placer().input().registerChangeEvent(event -> {
            if (!r.placer().input().isEmpty()) return;
            if (lane == Lane.CANCEL && observed.add(lane))
                test.expect(Trackside.select(world, owner.ref(), line(r), true), "clear F during debit");
            if (lane == Lane.SWAP && observed.add(lane)) {
                BlockBreaking.shatter(world, r.px + 8, r.py, r.pz);
                test.expect(owner.place(new ItemStack("Kinetic_Rail"),
                    new Vector3i(r.px + 8, r.py, r.pz), RotationTuple.NONE), "replace the chosen component during debit");
            }
        });
        r.placer().setEnergy(400);
        test.later(2 * world.getTps(), () -> {
            listener.unregister();
            test.expect(item.equals(bar.getActiveItem()), "the machine leaves the builder's hotbar alone " + lane);
            if (PAID.contains(lane)) {
                test.expect(paired(r) && r.id.equals(Blocks.withoutState(at(r)).getId())
                    && r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                    && !r.placer().takes(item) && loose(r) == 0,
                    "catalogue install " + r.id + " got " + Blocks.withoutState(at(r)).getId() + " " + r.placer().status());
            } else {
                test.expect(at(r) == BlockType.EMPTY && r.placer().getAmount() == 400 && loose(r) == 0
                    && Containers.stacks(r.placer().input()).equals(List.of(item))
                    && Rail.at(world, r.px + 8, r.py, r.pz) != null,
                    "refused post keeps payment " + lane + " " + r.placer().status());
                r.placer().setEnergy(0);
                owner.stand(r.px + 8.5, r.py + 2, r.pz + 2.5);
                boolean stale = lane == Lane.CANCEL || lane == Lane.SWAP || lane == Lane.NEW_OWNER || lane == Lane.POST_REVOKE;
                test.expect(r.placer().takes(item) != stale, "retain only a valid selection " + lane);
                Trackside.select(world, owner.ref(), line(r), true);
            }
            visit(owner, bar, i + 1, done);
        });
    }

    private boolean paired(Rig r) {
        var rail = Rail.at(world, r.px + 8, r.py, r.pz);
        return rail != null && RailPost.linked(world, post(r)) == rail && RailPost.target(world, post(r)) == line(r);
    }

    private void linked(PretendPlayer owner, Runnable done) {
        owner.stand(plot.x() + 1.5, 315, plot.z() + 1.5);
        for (var lane : Lane.values()) if (!BLOCKED.contains(lane) && paired(r(lane))) r(lane).breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            for (var lane : Lane.values()) {
                if (BLOCKED.contains(lane)) continue;
                var r = r(lane);
                test.expect(paired(r) && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty()
                    && loose(r) == 0, "protect a live post and rail " + lane);
                r.breaker().setEnergy(0);
                BlockBreaking.shatter(world, r.px + 8, r.py, r.pz);
            }
            test.later(12, () -> detached(owner.ref().getUuid(), done));
        });
    }

    private void detached(UUID builder, Runnable done) {
        for (var lane : Lane.values()) {
            if (BLOCKED.contains(lane)) continue;
            var r = r(lane);
            test.expect(RailPost.at(world, post(r)) != null && RailPost.linked(world, post(r)) == null
                && r.id.equals(at(r).getId()) && builder.equals(HandFixtureTests.owner(world, r))
                && FieldFixtures.optical(world, post(r), at(r), builder) == null
                && FieldFixtures.player(world, post(r), at(r), builder) == null, "owned loose Dig-only post " + lane);
        }
        stamp(r(Lane.FOREIGN), 0, false);
        stamp(r(Lane.MISSING), 0, true);
        var busy = r(Lane.BUSY);
        test.expect(Blocks.setState(world, busy.px, busy.py, busy.pz, "Active"), "non-default detector appearance");
        var adjacent = r(Lane.ADJACENT);
        test.place(adjacent.px + 1, adjacent.py, adjacent.pz, "Signals_Lamp", Direction.UP);
        mail(r(Lane.STATION_MAIL));
        var swept = r(Lane.SWEEP);
        long center = BlockPos.offset(post(swept), 2, 0, 0);
        KineticNetworks.of(world).reserveOrbit(center, new long[]{post(swept)});
        for (var lane : Lane.values()) {
            var r = r(lane);
            if (!BLOCKED.contains(lane) && RailPost.at(world, post(r)) != null) r.breaker().setEnergy(5240);
        }
        test.later(4 * world.getTps(), () -> {
            test.expect(deniedAfterAdd && observed.containsAll(CREATION), "recheck actual block-add observers before linking");
            test.expect(observed.containsAll(List.of(Lane.NEW_OWNER, Lane.CANCEL, Lane.SWAP, Lane.DENIED_RAIL,
                Lane.DENIED_BED, Lane.NATIVE, Lane.NEW_BOND, Lane.TAMPER, Lane.DENIED_CUT, Lane.CLAIMED)),
                "final track, support and post checks " + observed);
            for (var lane : Lane.values()) {
                if (BLOCKED.contains(lane)) continue;
                var r = r(lane);
                var output = Containers.stacks(r.breaker().output());
                int lost = loose(r);
                if (PAID.contains(lane) || HAND.contains(lane)) {
                    test.expect(at(r) == BlockType.EMPTY && RailPost.at(world, post(r)) == null
                        && r.breaker().getAmount() == 0 && lost == 0 && output.equals(List.of(new ItemStack(r.id))),
                        (PAID.contains(lane) ? "catalogue recover " : "Dig a hand-paid loose post ") + r.id + " as "
                        + r.id + " got " + at(r).getId() + " " + r.breaker().status() + " " + output + " loose " + lost);
                } else {
                    test.expect(r.id.equals(Blocks.withoutState(at(r)).getId()) && r.breaker().getAmount() == 5240
                        && output.isEmpty() && lost == 0, "protect changed or denied post " + lane);
                    r.breaker().setEnergy(0);
                }
            }
            KineticNetworks.of(world).reserveOrbit(center, new long[0]);
            done.run();
        });
    }

    private void mail(Rig r) {
        test.place(r.px - 4, r.py - 1, r.pz, "Rock_Stone", Direction.UP);
        test.place(r.px - 4, r.py, r.pz, "Kinetic_Postbox", Direction.UP);
    }

    private void stamp(Rig r, int dx, boolean remove) {
        var ref = BlockModule.getBlockEntity(world, r.px + dx, r.py, r.pz);
        var type = PlacedByInteractionComponent.getComponentType();
        if (remove) ref.getStore().removeComponent(ref, type);
        else ref.getStore().putComponent(ref, type, new PlacedByInteractionComponent(new UUID(0, 908)));
    }

    private MachinePermissions.Registration claims(UUID builder) {
        return MachinePermissions.register(c -> {
            if (c.world() != world || !builder.equals(c.builder())) return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (FieldMachines.PLACER.equals(c.action()) && c.kind() == MachinePermissions.Kind.USE) {
                if (cell == line(r(Lane.POST_CLAIM)) && observed.contains(Lane.POST_CLAIM)) {
                    deniedAfterAdd = true;
                    return MachinePermissions.Decision.DENY;
                }
                var rail = r(Lane.DENIED_RAIL);
                var bed = r(Lane.DENIED_BED);
                if (cell == line(rail) && rail.placer().progressShare() > .9) {
                    observed.add(Lane.DENIED_RAIL);
                    return MachinePermissions.Decision.DENY;
                }
                if (cell == BlockPos.offset(line(bed), Direction.DOWN) && bed.placer().progressShare() > .9) {
                    observed.add(Lane.DENIED_BED);
                    return MachinePermissions.Decision.DENY;
                }
                var changed = r(Lane.NEW_OWNER);
                if (cell == line(changed) && changed.placer().progressShare() > .9 && observed.add(Lane.NEW_OWNER))
                    stamp(changed, 8, false);
            }
            if (FieldMachines.BREAKER.equals(c.action())) {
                for (var lane : List.of(Lane.DENIED_CUT, Lane.CLAIMED)) {
                    var r = r(lane);
                    if (cell == (lane == Lane.DENIED_CUT ? floor(r) : post(r)) && r.breaker().progressShare() > .9) {
                        observed.add(lane);
                        return MachinePermissions.Decision.DENY;
                    }
                }
                var joined = r(Lane.NEW_BOND);
                if (cell == post(joined) && joined.breaker().progressShare() > .9 && observed.add(Lane.NEW_BOND))
                    test.expect(Bonds.join(world, floor(joined), post(joined)) == 1, "glue a loose post during Dig");
                var tamper = r(Lane.TAMPER);
                if (cell == post(tamper) && tamper.breaker().progressShare() > .9 && observed.add(Lane.TAMPER))
                    stamp(tamper, 0, false);
            }
            return MachinePermissions.Decision.PASS;
        });
    }

    /** This listener runs after the block was created, before its track may be modified. */
    static final class Creation extends RefSystem<ChunkStore> {
        @Override public Query<ChunkStore> getQuery() { return BlockModule.BlockStateInfo.getComponentType(); }

        @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                                            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
            var probe = active;
            if (probe == null || reason != AddReason.SPAWN || store.getExternalData().getWorld() != probe.world) return;
            var here = BlockEntities.position(ref, buffer);
            if (here == null) return;
            for (var lane : CREATION) {
                var r = probe.r(lane);
                if (!here.equals(r.px, r.py, r.pz)) continue;
                probe.observed.add(lane);
                if (lane != Lane.POST_CLAIM)
                    Trackside.select(probe.world, r.operator.ref(), probe.line(r), lane == Lane.POST_REVOKE);
                return;
            }
        }

        @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                                             @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {}
    }

    static final class Contact extends EntityEventSystem<EntityStore, UseBlockEvent.Pre> {
        Contact() { super(UseBlockEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull UseBlockEvent.Pre event) {
            var probe = active;
            if (probe == null || store.getExternalData().getWorld() != probe.world) return;
            var r = probe.r(Lane.NATIVE);
            var held = event.getContext().getHeldItem();
            if (!event.getTargetBlock().equals(r.px + 8, r.py, r.pz) || !new ItemStack(r.id).equals(held)
                    || !r.operator.ref().getUuid().equals(chunk.getComponent(i, PlayerRef.getComponentType()).getUuid())) return;
            probe.observed.add(Lane.NATIVE);
            event.setCancelled(true);
        }
    }
}
