package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** One item, two native cells. Both the filler and its surroundings can change during the stroke. */
final class DoorSignalTests {
    static final String ID = "Signals_Automatic_Door";
    private final SelfTest test;
    private final World world;
    private final Rig hand, powered, deniedPlace, wired, latePlace, deniedCut, lateCut, pair, latched, tuned;
    private final List<Rig> fitting, installed;

    DoorSignalTests(ConstructionCatalogueTests plot) {
        test = plot.test();
        world = plot.world();
        fitting = List.of(powered = plot.new Rig(5, ID, 286), deniedPlace = plot.new Rig(6, ID, 286),
            wired = plot.new Rig(7, ID, 286), latePlace = plot.new Rig(8, ID, 286));
        installed = List.of(hand = plot.new Rig(9, ID, 286), deniedCut = plot.new Rig(10, ID, 286),
            lateCut = plot.new Rig(11, ID, 286), pair = plot.new Rig(12, ID, 286),
            latched = plot.new Rig(13, ID, 286), tuned = plot.new Rig(14, ID, 286));
    }

    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private BlockType type(Rig r, int dy) { return Blocks.type(world, r.px, r.py + dy, r.pz); }
    private boolean empty(Rig r) { return type(r, 0) == BlockType.EMPTY && type(r, 1) == BlockType.EMPTY; }

    private boolean whole(Rig r) {
        var base = type(r, 0);
        return ID.equals(Blocks.withoutState(base).getId()) && type(r, 1) == base
            && Blocks.origin(world, r.px, r.py + 1, r.pz) == pos(r);
    }

    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    void run(PretendPlayer visitor, Runnable next) {
        fitting.forEach(r -> r.build(visitor));
        installed.forEach(r -> r.build(visitor));
        test.later(6, () -> {
            fitting.forEach(Rig::frame);
            installed.forEach(Rig::frame);
        });
        test.when(() -> fitting.stream().allMatch(Rig::ready) && installed.stream().allMatch(Rig::ready),
            8 * world.getTps(), () -> install(visitor, next));
    }

    private void install(PretendPlayer visitor, Runnable next) {
        var builder = visitor.ref().getUuid();
        var item = new ItemStack(ID);
        test.expect(!powered.placer().takes(item.withMetadata("Leaf", Codec.INTEGER, 1)), "reject a forged door leaf");
        for (var r : installed)
            test.expect(visitor.place(item, new Vector3i(r.px, r.py, r.pz), RotationTuple.NONE), "fit one automatic door");
        test.place(pair.px + 1, pair.py, pair.pz, ID, Direction.UP);
        test.place(wired.px + 1, wired.py + 1, wired.pz, "Signals_Lamp", Direction.UP);
        test.expect("latched".equals(ControlInteraction.adjust(world, pos(latched), false))
                && "hold3".equals(ControlInteraction.adjust(world, pos(tuned), true)), "latch and tune separate doors");
        var denied = new AtomicBoolean();
        var stale = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !builder.equals(c.builder()) || !FieldMachines.PLACER.equals(c.action())
                    || c.kind() != MachinePermissions.Kind.PLACE) return MachinePermissions.Decision.PASS;
            if (c.x() == deniedPlace.px && c.z() == deniedPlace.pz && c.y() == deniedPlace.py + 1
                    && deniedPlace.placer().progressShare() > .9) {
                denied.set(true);
                return MachinePermissions.Decision.DENY;
            }
            if (c.x() == latePlace.px && c.z() == latePlace.pz && c.y() == latePlace.py + 1
                    && latePlace.placer().progressShare() > .9 && stale.compareAndSet(false, true))
                test.place(c.x(), c.y(), c.z(), "Rock_Stone", Direction.UP);
            return MachinePermissions.Decision.PASS;
        });
        powered.supply();
        for (var r : List.of(deniedPlace, wired, latePlace)) {
            var inlet = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            test.expect(inlet != null && inlet.insert(item, false) == 1, "feed one protected door");
            r.placer().setEnergy(400);
        }
        test.later(3 * world.getTps(), () -> {
            policy.close();
            test.expect(denied.get() && stale.get(), "both Placer callbacks reach the door filler");
            for (var r : List.of(deniedPlace, wired, latePlace)) {
                test.expect(type(r, 0) == BlockType.EMPTY && clean(r) && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(item))
                        && (r == latePlace ? "Rock_Stone".equals(type(r, 1).getId()) : empty(r)),
                    "an upper claim, occupied filler or adjacent upper receiver prevents the whole installation");
                r.placer().setEnergy(0);
            }
            var stamp = BlockEntities.get(PlacedByInteractionComponent.getComponentType(),
                world, powered.px, powered.py, powered.pz);
            if (test.expect(stamp != null && builder.equals(stamp.getWhoPlacedUuid()) && whole(powered) && clean(powered)
                    && Direction.SOUTH.toWorld(Blocks.rotation(world, powered.px, powered.py, powered.pz)) == Direction.SOUTH
                    && "Closed".equals(Blocks.state(world, powered.px, powered.py, powered.pz)),
                    "the Placer pays for a single closed leaf facing the stroke")) powered.startDig();
            dig(visitor, next);
        });
    }

    private void dig(PretendPlayer visitor, Runnable next) {
        var builder = visitor.ref().getUuid();
        var refused = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() == world && builder.equals(c.builder()) && FieldMachines.BREAKER.equals(c.action())
                    && c.kind() == MachinePermissions.Kind.BREAK && c.x() == deniedCut.px
                    && c.y() == deniedCut.py + 1 && c.z() == deniedCut.pz && deniedCut.breaker().progressShare() > .9) {
                refused.set(true);
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        var above = new Vector3i(lateCut.px, lateCut.py + 1, lateCut.pz);
        var event = BreakGuard.observe(world, above, () ->
            test.place(above.x + 1, above.y, above.z, "Signals_Constant", Direction.UP));
        installed.forEach(r -> r.breaker().setEnergy(5240));
        test.later(4 * world.getTps(), () -> {
            event.close();
            policy.close();
            test.expect(refused.get() && builder.equals(event.actor()), "Dig rechecks top claims and wiring at contact");
            test.expect(empty(hand) && clean(hand) && hand.breaker().getAmount() == 0
                    && Containers.stacks(hand.breaker().output()).equals(List.of(new ItemStack(ID))),
                "Dig removes both hand-placed cells and recovers exactly one door");
            powered.finish();
            test.expect(empty(powered) && clean(powered), "no extra upper block or refund after powered recovery");
            for (var r : List.of(deniedCut, lateCut, pair, latched, tuned)) {
                test.expect(whole(r) && clean(r) && r.breaker().getAmount() == 5240 && r.breaker().output().isEmpty(),
                    "preserve both cells of guarded door at " + r.px + "/" + r.pz);
                r.breaker().setEnergy(0);
            }
            var paired = Controls.at(world, pos(pair));
            var open = Controls.at(world, pos(latched));
            var configured = Controls.at(world, pos(tuned));
            test.expect(paired != null && paired.leaf() != 0 && open != null && open.latched()
                    && configured != null && configured.setting() == 1,
                "the companion keeps the door pair, latch and configured delay");
            next.run();
        });
    }
}
