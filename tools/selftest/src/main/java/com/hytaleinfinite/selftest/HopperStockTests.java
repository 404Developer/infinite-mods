package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** An uncapped hopper can collect another player's loose stack. Both contacts must stay closed. */
final class HopperStockTests {
    static final String ID = "Signals_Hopper";
    private static final String STONE = "Rock_Stone";
    private enum Lane {
        ARM, OPEN, NO_FLOOR, LOOSE, PORT, DENY_CAP, DENY_BASE, LATE_OPEN,
        HAND, CONNECTED, STORED, FILLED, UNCAPPED, UNSUPPORTED, ACTIVE, LIVE, REVOKED, REPLACED
    }

    private final EnumMap<Lane, Rig> lanes = new EnumMap<>(Lane.class);
    private final ConstructionCatalogueTests plot;
    private final SelfTest test;
    private final World world;

    HopperStockTests(ConstructionCatalogueTests plot) {
        this.plot = plot;
        world = plot.world();
        test = plot.test();
        for (var lane : Lane.values()) lanes.put(lane, plot.new Rig(lane.ordinal(), ID, 268));
    }

    private FieldMachine side(Rig r) { return FieldMachines.at(world, r.px + 3, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private static Vector3i at(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private void cap(Rig r, String id) { test.place(r.px, r.py + 1, r.pz, id, Direction.UP); }
    private int loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).size();
    }

    private boolean clean(Rig r) { return loose(r) == 0; }

    void run(PretendPlayer visitor, Runnable next) {
        var loaded = PeerWorld.prepare(world, plot.x(), 268, plot.z(), () -> true);
        test.when(loaded::isDone, 8 * world.getTps(), () -> {
            if (test.expect(loaded.getNow(false), "load isolated capped hopper trials")) build(visitor, next);
            else next.run();
        });
    }

    private void build(PretendPlayer visitor, Runnable next) {
        var west = Arrays.stream(RotationTuple.VALUES)
            .filter(p -> Direction.SOUTH.toWorld(p) == Direction.WEST && Direction.UP.toWorld(p) == Direction.UP)
            .findFirst().orElseThrow();
        for (var entry : lanes.entrySet()) {
            var r = entry.getValue();
            r.build(visitor);
            cap(r, STONE);
            if (entry.getKey().ordinal() >= Lane.HAND.ordinal()) {
                test.expect(visitor.place(new ItemStack(ID), at(r), RotationTuple.NONE),
                    entry.getKey() == Lane.HAND ? "Adventure builder pays for " + ID : "fit capped hopper " + entry.getKey());
            }
            test.expect(visitor.place(new ItemStack(FieldMachines.BREAKER), at(r).add(3, 0, 0), west),
                "aim across the hopper without cutting its cap " + entry.getKey());
        }
        cap(lanes.get(Lane.OPEN), "air");
        cap(lanes.get(Lane.PORT), "Signals_Dropper");
        var bare = lanes.get(Lane.NO_FLOOR);
        test.place(bare.px, bare.py - 1, bare.pz, "air", Direction.UP);
        var loose = lanes.get(Lane.LOOSE);
        DroppedItems.drop(world, loose.px + .5, loose.py + .2, loose.pz + .5, new ItemStack(STONE));
        var connected = lanes.get(Lane.CONNECTED);
        test.place(connected.px, connected.py, connected.pz + 1, "Signals_Item_Tube", Direction.UP);
        var live = lanes.get(Lane.LIVE);
        test.place(live.px, live.py, live.pz + 1, "Signals_Constant", Direction.UP);
        test.later(6, () -> {
            for (var r : lanes.values()) {
                r.frame();
                r.frame(r.px + 3, r.py, r.pz);
                var head = side(r);
                if (head.crops()) head.toggleCrops();
                head.cycleMode();
                head.cycleSize();
            }
        });
        test.when(() -> lanes.values().stream().allMatch(r -> r.ready() && Assemblies.isReady(world, r.px + 3, r.py, r.pz)),
            8 * world.getTps(), () -> place(visitor, next));
    }

    private boolean atContact(MachinePermissions.Contact c, Rig r, int dy) {
        return c.x() == r.px && c.y() == r.py + dy && c.z() == r.pz;
    }

    private void place(PretendPlayer visitor, Runnable next) {
        var seen = EnumSet.noneOf(Lane.class);
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || !FieldMachines.PLACER.equals(c.action())) return MachinePermissions.Decision.PASS;
            var late = lanes.get(Lane.LATE_OPEN);
            if (c.kind() == MachinePermissions.Kind.PLACE && atContact(c, late, 0)
                    && late.placer().progressShare() > .9 && seen.add(Lane.LATE_OPEN)) cap(late, "air");
            for (var lane : List.of(Lane.DENY_CAP, Lane.DENY_BASE)) {
                if (c.kind() == MachinePermissions.Kind.USE && atContact(c, lanes.get(lane), lane == Lane.DENY_CAP ? 1 : -1)) {
                    seen.add(lane);
                    return MachinePermissions.Decision.DENY;
                }
            }
            return MachinePermissions.Decision.PASS;
        });
        for (var lane : EnumSet.range(Lane.ARM, Lane.LATE_OPEN)) {
            var r = lanes.get(lane);
            var input = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            var stock = new ItemStack(ID);
            boolean accepted = input != null && input.insert(stock.withMetadata("Storage", Codec.INTEGER, 5), true) == 0
                && input.insert(stock, false) == 1;
            if (test.expect(accepted, lane == Lane.ARM ? "catalogue inlet " + ID : "offer unopened hopper " + lane))
                r.placer().setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            policy.close();
            test.expect(seen.size() == 3, "Placer checks hopper floor, cap and last-moment loss of the cap");
            for (var lane : EnumSet.range(Lane.OPEN, Lane.LATE_OPEN)) {
                var r = lanes.get(lane);
                test.expect(type(r) == BlockType.EMPTY && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(ID))) && (lane == Lane.LOOSE || clean(r)),
                    "keep the hopper and power on invalid contact " + lane);
                r.placer().setEnergy(0);
            }
            var paid = lanes.get(Lane.ARM);
            var stamp = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, paid.px, paid.py, paid.pz);
            test.expect(stamp != null && visitor.ref().getUuid().equals(stamp.getWhoPlacedUuid()),
                "the paid Placer records its builder on " + ID);
            test.expect(ID.equals(type(paid).getId()) && paid.placer().getAmount() == 0 && paid.placer().input().isEmpty()
                    && Direction.UP.toWorld(Blocks.rotation(world, paid.px, paid.py, paid.pz)) == Direction.UP && clean(paid),
                "catalogue install " + ID + " upright between two dry, protected faces");
            dig(visitor, next);
        });
    }

    private int insert(Rig r) {
        var port = ItemLookup.find(world, r.px, r.py, r.pz, Direction.UP);
        return port == null ? 0 : port.insert(new ItemStack(STONE, 3), false);
    }

    private void dig(PretendPlayer visitor, Runnable next) {
        var hand = lanes.get(Lane.HAND);
        long pos = BlockPos.pack(hand.px, hand.py, hand.pz);
        test.expect(FieldFixtures.player(world, pos, type(hand), visitor.ref().getUuid()) == null
                && FieldFixtures.optical(world, pos, type(hand), visitor.ref().getUuid()) == null,
            "hand-fitted " + ID + " remains protected from equipment and beams");
        test.expect(insert(lanes.get(Lane.STORED)) == 3, "stock the protected hopper through its real inlet");
        var filled = lanes.get(Lane.FILLED);
        var event = BreakGuard.observe(world, at(filled), () -> insert(filled));
        var seen = EnumSet.noneOf(Lane.class);
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || !FieldMachines.BREAKER.equals(c.action())) return MachinePermissions.Decision.PASS;
            var denied = lanes.get(Lane.REVOKED);
            if (c.kind() == MachinePermissions.Kind.USE && atContact(c, denied, 1) && side(denied).progressShare() > .9) {
                seen.add(Lane.REVOKED);
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.BREAK) {
                for (var lane : List.of(Lane.UNCAPPED, Lane.UNSUPPORTED, Lane.ACTIVE, Lane.REPLACED)) {
                    var r = lanes.get(lane);
                    if (!atContact(c, r, 0) || side(r).progressShare() <= .9 || !seen.add(lane)) continue;
                    if (lane == Lane.UNSUPPORTED) test.place(r.px, r.py - 1, r.pz, "air", Direction.UP);
                    else cap(r, lane == Lane.REPLACED ? "Signals_Dropper" : "air");
                    if (lane == Lane.ACTIVE) DroppedItems.drop(world, r.px + .5, r.py + 1.1, r.pz + .5, new ItemStack(STONE));
                }
            }
            return MachinePermissions.Decision.PASS;
        });
        side(lanes.get(Lane.ARM)).setEnergy(5240);
        for (var lane : EnumSet.range(Lane.HAND, Lane.REPLACED)) side(lanes.get(lane)).setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            policy.close();
            event.close();
            test.expect(seen.size() == 5 && visitor.ref().getUuid().equals(event.actor()),
                "the final cut rechecks cap, base, port, active collector, fresh payload and permissions");
            for (var lane : EnumSet.range(Lane.CONNECTED, Lane.REPLACED)) {
                var r = lanes.get(lane);
                test.expect(ID.equals(Blocks.withoutState(type(r)).getId()) && side(r).getAmount() == 5240
                        && side(r).output().isEmpty() && clean(r),
                    "guarded hopper survives Dig without duplicate or debit " + lane);
                side(r).setEnergy(0);
            }
            for (var lane : List.of(Lane.ACTIVE, Lane.STORED, Lane.FILLED)) {
                var r = lanes.get(lane);
                var reading = SignalReadings.read(world, r.px, r.py, r.pz, SignalReadings.Kind.ITEMS);
                var port = ItemLookup.find(world, r.px, r.py, r.pz, Direction.DOWN);
                test.expect(reading != null && reading.amount() > 0 && port != null
                        && new ItemStack(STONE).equals(port.extract(1, stack -> true, true)),
                    "the protected hopper still owns its actual cargo " + lane);
            }
            for (var lane : List.of(Lane.HAND, Lane.ARM)) {
                var r = lanes.get(lane);
                var block = type(r);
                var returned = Containers.stacks(side(r).output());
                int loose = loose(r);
                test.expect(block == BlockType.EMPTY && side(r).getAmount() == 0
                        && returned.equals(List.of(new ItemStack(ID))) && loose == 0
                        && STONE.equals(Blocks.type(world, r.px, r.py + 1, r.pz).getId())
                        && STONE.equals(Blocks.type(world, r.px, r.py - 1, r.pz).getId()),
                    lane == Lane.HAND ? "Dig recovers one hand-fitted " + ID + " for 5,240 E without a loose copy"
                        : "catalogue recover " + ID + " as " + ID + " got " + (block == null ? null : block.getId())
                            + " between intact surfaces " + returned + " loose " + loose);
            }
            next.run();
        });
    }
}
