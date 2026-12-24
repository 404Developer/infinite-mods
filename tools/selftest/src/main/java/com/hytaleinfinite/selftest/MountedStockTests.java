package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Loose canvas and carriages. A powered Placer and an Adventure builder each pay for one. */
final class MountedStockTests {
    private static final String SAIL = "Kinetic_Sail", FRAME = "Kinetic_Sail_Frame";
    private static final String CAR = "Kinetic_Gantry_Carriage", WORK = "Kinetic_Work_Carriage";
    private static final String WOOL = "Cloth_Block_Wool_Blue", AXLE = "Kinetic_Gantry_Shaft";

    private enum Lane {
        CANVAS(SAIL), RIM(FRAME), GANTRY(CAR), TOOL(WORK),
        HAND_CANVAS(SAIL), HAND_RIM(FRAME), HAND_GANTRY(CAR), HAND_TOOL(WORK),
        NEW_WOOL(SAIL), NEW_AXLE(CAR), DENIED_SITE(WORK), NO_FLOOR(FRAME),
        TINT(SAIL), BONDED(FRAME), ON_AXLE(CAR), OTHER(WORK),
        DENIED_CUT(SAIL), WOOL_SHEET(FRAME), NEW_BOND(WORK), CHANGED_OWNER(CAR),
        NEW_SWEEP(FRAME), IN_SWEEP(SAIL), LINED_UP(SAIL), NEW_RAIL(WORK);
        final String id;
        Lane(String id) { this.id = id; }
    }

    private static final List<Lane> STOCK = List.of(Lane.CANVAS, Lane.RIM, Lane.GANTRY, Lane.TOOL);
    private static final List<Lane> HAND = List.of(Lane.HAND_CANVAS, Lane.HAND_RIM, Lane.HAND_GANTRY, Lane.HAND_TOOL);
    private static final List<Lane> BLOCKED = List.of(Lane.NEW_WOOL, Lane.NEW_AXLE, Lane.DENIED_SITE,
        Lane.NO_FLOOR, Lane.NEW_SWEEP);
    private final ConstructionCatalogueTests plot;
    private final SelfTest test;
    private final World world;
    private final EnumMap<Lane, Rig> rigs = new EnumMap<>(Lane.class);
    private final EnumSet<Lane> observed = EnumSet.noneOf(Lane.class);

    MountedStockTests(ConstructionCatalogueTests survey) {
        test = survey.test();
        world = survey.world();
        plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 384);
        for (var lane : Lane.values())
            rigs.put(lane, plot.new Rig(lane.ordinal() % 20, lane.id, lane.ordinal() < 20 ? 268 : 300));
    }

    static boolean stock(String id) { return SAIL.equals(id) || FRAME.equals(id) || CAR.equals(id) || WORK.equals(id); }

    void run(PretendPlayer owner, Runnable done) {
        var loaded = PeerWorld.prepare(world, plot.x(), 268, plot.z(), () -> true)
            .thenCombine(PeerWorld.prepare(world, plot.x(), 300, plot.z(), () -> true), (a, b) -> a && b);
        test.when(loaded::isDone, 15 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the detached panel and carriage stock lanes")) {
                done.run();
                return;
            }
            var ref = owner.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            owner.stand(plot.x() + 1.5, 315, plot.z() + 1.5);
            test.later(12, () -> {
                rigs.values().forEach(r -> r.build(owner));
                test.later(6, () -> rigs.values().forEach(Rig::frame));
                test.when(() -> rigs.values().stream().allMatch(Rig::ready), 12 * world.getTps(),
                    () -> exercise(owner, () -> {
                        Player.setGameMode(ref, mode, store);
                        owner.stand(start.x, start.y, start.z);
                        done.run();
                    }));
            });
        });
    }

    private Rig r(Lane lane) { return rigs.get(lane); }
    private long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }
    private long floor(Rig r) { return BlockPos.offset(pos(r), Direction.DOWN); }
    private BlockType at(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private static Vector3i point(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private int loose(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).size();
    }

    private void exercise(PretendPlayer owner, Runnable done) {
        var builder = owner.ref().getUuid();
        var head = r(Lane.TOOL).placer();
        for (var metal : List.of("Copper", "Adamantite")) {
            var wearable = new ItemStack("Kinetic_" + metal + "_Backtank");
            var shell = new ItemStack("Kinetic_Mounted_" + metal + "_Backtank");
            test.expect(wearable.getBlockKey() == null && !head.takes(wearable) && !head.takes(shell),
                "a wearable and its generated mounting shell are separate from stock " + metal);
        }
        for (var lane : Lane.values()) {
            var r = r(lane);
            var item = new ItemStack(r.id);
            if (STOCK.contains(lane) || BLOCKED.contains(lane)) {
                var inlet = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
                test.expect(inlet != null && inlet.insert(item.withMetadata("Setting", Codec.INTEGER, 3), false) == 0
                        && inlet.insert(item, true) == 1 && r.placer().input().isEmpty() && inlet.insert(item, false) == 1,
                    STOCK.contains(lane) ? "catalogue inlet " + r.id : "feed guarded mounting lane " + lane);
            } else {
                test.expect(owner.place(item, point(r), RotationTuple.NONE), "Adventure mounting " + lane);
            }
        }

        var paired = r(Lane.LINED_UP);
        put(paired, 1, -1, "Rock_Stone");
        test.expect(owner.place(new ItemStack(FRAME), point(paired).add(1, 0, 0), RotationTuple.NONE),
            "pay for the frame beside another canvas");
        reserve(r(Lane.IN_SWEEP), true);
        put(r(Lane.NO_FLOOR), 0, -1, "air");
        put(r(Lane.ON_AXLE), 1, 0, AXLE);
        put(r(Lane.WOOL_SHEET), 1, 0, WOOL);
        var dyed = r(Lane.TINT);
        test.expect(Blocks.setState(world, dyed.px, dyed.py, dyed.pz, "TintBlue"), "dye the paid canvas");
        test.expect(bond(r(Lane.BONDED)), "glue the frame to its support");
        drive(r(Lane.OTHER)).installed(new UUID(0, 881), null);
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !builder.equals(c.builder())) return MachinePermissions.Decision.PASS;
            long cell = BlockPos.pack(c.x(), c.y(), c.z());
            if (FieldMachines.PLACER.equals(c.action())) {
                for (var lane : List.of(Lane.NEW_WOOL, Lane.NEW_AXLE)) {
                    var site = r(lane);
                    if (cell == pos(site) && site.placer().progressShare() > .9 && observed.add(lane))
                        put(site, 1, 0, lane == Lane.NEW_WOOL ? WOOL : AXLE);
                }
                var sweep = r(Lane.NEW_SWEEP);
                if (cell == pos(sweep) && sweep.placer().progressShare() > .9 && observed.add(Lane.NEW_SWEEP))
                    reserve(sweep, true);
                var site = r(Lane.DENIED_SITE);
                if (cell == floor(site) && site.placer().progressShare() > .9) {
                    observed.add(Lane.DENIED_SITE);
                    return MachinePermissions.Decision.DENY;
                }
            }
            if (FieldMachines.BREAKER.equals(c.action())) {
                var site = r(Lane.DENIED_CUT);
                if (cell == floor(site) && site.breaker().progressShare() > .9) {
                    observed.add(Lane.DENIED_CUT);
                    return MachinePermissions.Decision.DENY;
                }
                var carriage = r(Lane.NEW_RAIL);
                if (cell == pos(carriage) && carriage.breaker().progressShare() > .9 && observed.add(Lane.NEW_RAIL))
                    put(carriage, 1, 0, AXLE);
                var joined = r(Lane.NEW_BOND);
                if (cell == pos(joined) && joined.breaker().progressShare() > .9 && observed.add(Lane.NEW_BOND))
                    test.expect(bond(joined), "bond a work carriage at final Dig contact");
                var claimed = r(Lane.CHANGED_OWNER);
                if (cell == pos(claimed) && claimed.breaker().progressShare() > .9 && observed.add(Lane.CHANGED_OWNER))
                    drive(claimed).installed(new UUID(0, 882), null);
            }
            return MachinePermissions.Decision.PASS;
        });
        for (var lane : STOCK) r(lane).placer().setEnergy(400);
        for (var lane : BLOCKED) r(lane).placer().setEnergy(400);
        test.later(3 * world.getTps(), () -> installed(builder));
        test.later(7 * world.getTps(), () -> {
            policy.close();
            inspected();
            reserve(r(Lane.IN_SWEEP), false);
            reserve(r(Lane.NEW_SWEEP), false);
            done.run();
        });
    }

    private void reserve(Rig r, boolean active) {
        KineticNetworks.of(world).reserveOrbit(BlockPos.offset(pos(r), 2, 0, 0), active ? new long[]{pos(r)} : new long[0]);
    }

    private void put(Rig r, int dx, int dy, String block) {
        test.place(r.px + dx, r.py + dy, r.pz, block, Direction.UP);
    }

    private boolean bond(Rig r) { return Bonds.join(world, floor(r), pos(r)) == 1; }

    private KineticBlock drive(Rig r) {
        return BlockEntities.get(KineticBlock.getComponentType(), world, r.px, r.py, r.pz);
    }

    private void installed(UUID builder) {
        for (var lane : BLOCKED) {
            var r = r(lane);
            test.expect(at(r) == BlockType.EMPTY && r.placer().getAmount() == 400 && loose(r) == 0
                    && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))),
                "blocked mount keeps stock and charge " + lane);
            r.placer().setEnergy(0);
        }
        for (var lane : STOCK) {
            var r = r(lane);
            var drive = drive(r);
            var node = KineticNetworks.of(world).node(r.px, r.py, r.pz);
            test.expect(drive != null && builder.equals(drive.builder()) && r.id.equals(at(r).getId())
                    && drive.front(Blocks.rotation(world, r.px, r.py, r.pz)) == Direction.SOUTH
                    && node != null && node.network().size() == 1 && node.network().status() == KineticNetworks.Status.IDLE
                    && r.placer().input().isEmpty() && r.placer().getAmount() == 0 && loose(r) == 0,
                "catalogue install " + r.id + " got " + at(r).getId() + " " + r.placer().status());
        }
        for (var lane : HAND) {
            var r = r(lane);
            var stamp = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, r.px, r.py, r.pz);
            test.expect(stamp != null && builder.equals(stamp.getWhoPlacedUuid()) && r.id.equals(at(r).getId())
                    && FieldFixtures.optical(world, pos(r), at(r), builder) == null
                    && FieldFixtures.player(world, pos(r), at(r), builder) == null && loose(r) == 0,
                "hand-paid mount stays Dig-only " + r.id);
        }
        for (var lane : Lane.values()) if (!BLOCKED.contains(lane)) r(lane).breaker().setEnergy(5240);
    }

    private void inspected() {
        test.expect(observed.containsAll(List.of(Lane.NEW_WOOL, Lane.NEW_AXLE, Lane.DENIED_SITE,
                Lane.DENIED_CUT, Lane.NEW_BOND, Lane.CHANGED_OWNER, Lane.NEW_RAIL, Lane.NEW_SWEEP)),
            "recheck mounting contacts " + observed);
        for (var lane : Lane.values()) {
            if (BLOCKED.contains(lane)) continue;
            var r = r(lane);
            var output = Containers.stacks(r.breaker().output());
            if (STOCK.contains(lane) || HAND.contains(lane)) {
                int lost = loose(r);
                test.expect(at(r) == BlockType.EMPTY && r.breaker().getAmount() == 0 && lost == 0
                        && output.equals(List.of(new ItemStack(r.id))),
                    (STOCK.contains(lane) ? "catalogue recover " : "Dig the hand-paid mount ") + r.id + " as "
                        + r.id + " got " + at(r).getId() + " " + r.breaker().status() + " " + output + " loose " + lost);
            } else {
                test.expect(r.id.equals(Blocks.withoutState(at(r)).getId()) && r.breaker().getAmount() == 5240
                        && output.isEmpty() && loose(r) == 0, "protect bonded, changed or denied mount " + lane);
            }
        }
        var dyed = r(Lane.TINT);
        test.expect("TintBlue".equals(Blocks.state(world, dyed.px, dyed.py, dyed.pz)), "preserve the dyed canvas");
    }
}
