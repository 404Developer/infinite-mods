package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalNetwork;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Compare each untouched hand installation to an authorized Placer and Dig round-trip. */
record SpecialSignalTests(ConstructionCatalogueTests survey) {
    private static final String SURFACE = "Signals_Surface_Wire";
    private static final List<String> STOCK = List.of(
        "Signals_NAND", "Signals_NAND3", "Signals_NOR", "Signals_NOR3", "Signals_NOT", "Signals_XNOR",
        "Signals_Latch", "Signals_Torch", "Signals_Constant", "Signals_Daylight_Sensor", "Signals_Observer",
        "Signals_Automatic_Gate", "Signals_Target_Pad", "Signals_Piston", "Signals_Sticky_Piston",
        "Signals_Trapped_Reader", "Signals_Tripwire_Hook", "Signals_Wire_Post", "Signals_Wire_Relay", SURFACE);

    static boolean stock(String id) {
        return STOCK.contains(id) || DoorSignalTests.ID.equals(id) || ListenerSignalTests.ID.equals(id);
    }

    void run(PretendPlayer visitor, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 128);
        var loaded = PeerWorld.prepare(world, plot.x(), 260, plot.z(), () -> true)
            .thenCombine(PeerWorld.prepare(world, plot.x(), 292, plot.z(), () -> true), (a, b) -> a && b);
        test.when(loaded::isDone, 8 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the isolated control and sensor test lanes")) {
                next.run();
                return;
            }
            var ref = visitor.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            visitor.stand(plot.x() + 1.5, 286, plot.z() + 1.5);
            test.later(12, () -> build(plot, visitor, () -> {
                Player.setGameMode(ref, mode, store);
                visitor.stand(start.x, start.y, start.z);
                next.run();
            }));
        });
    }

    private void build(ConstructionCatalogueTests plot, PretendPlayer visitor, Runnable next) {
        var rigs = new ArrayList<Rig>();
        for (int i = 0; i < 2 * STOCK.size(); i++) {
            // HopperStockTests occupies the same columns at 268, including its intake and cap.
            int lane = i % STOCK.size();
            var r = plot.new Rig(lane, STOCK.get(lane), i < STOCK.size() ? 306 : 276);
            r.build(visitor);
            rigs.add(r);
        }
        var test = survey.test();
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 8 * survey.world().getTps(), () ->
            exercise(plot, visitor, rigs.subList(0, STOCK.size()), rigs.subList(STOCK.size(), rigs.size()), next));
    }

    private BlockType type(Rig r) { return Blocks.type(survey.world(), r.px, r.py, r.pz); }
    private static Vector3i at(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private static long pos(Rig r) { return BlockPos.pack(r.px, r.py, r.pz); }

    private boolean clean(Rig r) {
        return DroppedItems.within(survey.world(), new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    private boolean settled(Rig r) {
        var world = survey.world();
        if (!r.id.equals(Blocks.withoutState(type(r)).getId()) || !clean(r)) return false;
        int signal = SignalNetwork.of(world).strength(r.px, r.py, r.pz);
        String state = Blocks.state(world, r.px, r.py, r.pz);
        return switch (r.id) {
            case "Signals_NAND", "Signals_NAND3", "Signals_NOR", "Signals_NOR3", "Signals_NOT", "Signals_XNOR"
                -> signal == 15 && "Gate4".equals(state);
            case "Signals_Torch" -> signal == 15 && "High".equals(state);
            case "Signals_Constant" -> signal == 15;
            case SURFACE -> signal == 0 && "F1_0".equals(state) && WireFaces.provider() != null
                && new WireFaces.State(1 << Direction.DOWN.ordinal(), 0).equals(WireFaces.provider().read(world, at(r)));
            case "Signals_Latch" -> signal == 0 && "Gate8".equals(state)
                && SignalLogic.at(world, r.px, r.py, r.pz).rearOutput() == 15;
            case "Signals_Daylight_Sensor" -> (signal == 0 ? Blocks.DEFAULT_STATE : "Level" + signal).equals(state);
            case "Signals_Automatic_Gate" -> signal == 0 && "Closed".equals(state);
            default -> signal == 0 && Blocks.DEFAULT_STATE.equals(state);
        };
    }

    private void exercise(ConstructionCatalogueTests plot, PretendPlayer visitor, List<Rig> hand,
                          List<Rig> powered, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var head = powered.getFirst().placer();
        test.expect(STOCK.size() == 20 && STOCK.stream().noneMatch(id -> head.takes(
                new ItemStack(id).withMetadata("Channel", Codec.INTEGER, 3))),
            "reject forged control and sensor stock");
        for (var id : List.of("Signals_Piston_Head", "Signals_Sticky_Piston_Head")) {
            test.expect(!head.takes(new ItemStack(id)), "reject generated piston parts " + id);
        }
        for (var r : hand) test.expect(visitor.place(new ItemStack(r.id), at(r), RotationTuple.NONE),
            "Adventure builder pays for " + r.id);
        powered.forEach(Rig::supply);
        test.later(2 * world.getTps(), () -> {
            for (var r : hand) {
                var type = type(r);
                test.expect(settled(r)
                        && FieldFixtures.player(world, pos(r), type, visitor.ref().getUuid()) == null
                        && FieldFixtures.optical(world, pos(r), type, visitor.ref().getUuid()) == null,
                    "hand-fitted " + r.id + " remains protected from equipment and beams");
                r.breaker().setEnergy(5240);
            }
            for (var r : powered) {
                var owner = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, r.px, r.py, r.pz);
                test.expect(owner != null && visitor.ref().getUuid().equals(owner.getWhoPlacedUuid()),
                    "the paid Placer records its builder on " + r.id);
                var pose = Blocks.rotation(world, r.px, r.py, r.pz);
                if (test.expect(settled(r) && Direction.DOWN.toWorld(pose) == Direction.DOWN
                        && Direction.SOUTH.toWorld(pose) == Direction.SOUTH,
                        "the arm aims " + r.id + " along its stroke over a dry support")) r.startDig();
            }
        });
        test.later(6 * world.getTps(), () -> {
            for (var r : hand) {
                var drops = Containers.stacks(r.breaker().output());
                test.expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                        && drops.equals(List.of(new ItemStack(r.id))) && clean(r),
                    "Dig recovers one hand-fitted " + r.id + " for 5,240 E without a loose copy");
            }
            for (var r : powered) {
                if (r.placer().getAmount() == 0 && r.placer().input().isEmpty()) r.finish();
            }
            surface(visitor, hand.getLast(), powered.getLast(), () -> new SpecialSignalGuardTests(plot).run(visitor,
                () -> new DoorSignalTests(plot).run(visitor,
                    () -> new ListenerSignalTests(survey).run(visitor,
                        () -> new SpanSignalTests(survey).run(visitor, next)))));
        });
    }

    /** A paid second face changes the stock before a single-face Dig can land. Even an
     * empty native drop table requires a free slot for the provider's one item refund. */
    private void surface(PretendPlayer visitor, Rig folded, Rig full, Runnable next) {
        var world = survey.world();
        var test = survey.test();
        var provider = WireFaces.provider();
        for (var r : List.of(folded, full)) {
            var tray = r.breaker().output();
            var item = new ItemStack(SURFACE);
            if (!test.expect(provider != null && type(r) == BlockType.EMPTY && Containers.stacks(tray).equals(List.of(item))
                    && tray.removeItemStackFromSlot((short) 0).succeeded() && visitor.place(item, at(r), RotationTuple.NONE),
                    "fit the returned single face again at " + r.py)) {
                next.run();
                return;
            }
        }
        var block = new ItemStack("Rock_Stone");
        var tray = full.breaker().output();
        for (short i = 0; i < tray.getCapacity(); i++) tray.setItemStackForSlot(i, block);
        var event = BreakGuard.observe(world, at(folded), () -> {
            test.place(folded.px + 1, folded.py, folded.pz, block.getItemId(), Direction.UP);
            test.expect(provider.fit(world, at(folded), Direction.EAST, "Signals_Wire"),
                "fit a second paid material during the original break");
        });
        folded.breaker().setEnergy(5240);
        full.breaker().setEnergy(5240);
        test.later(3 * world.getTps(), () -> {
            event.close();
            int wall = 1 << Direction.EAST.ordinal();
            var expected = new WireFaces.State(wall | 1 << Direction.DOWN.ordinal(), wall);
            test.expect(visitor.ref().getUuid().equals(event.actor()) && expected.equals(provider.read(world, at(folded)))
                    && folded.breaker().getAmount() == 5240 && folded.breaker().output().isEmpty() && clean(folded),
                "preserve both faces and all energy when another strip arrives at contact");
            folded.breaker().setEnergy(0);
            test.expect(settled(full) && full.breaker().getAmount() == 5240
                    && Containers.stacks(tray).equals(java.util.Collections.nCopies(tray.getCapacity(), block)),
                "reserve output space for the single native surface wire refund");
            tray.removeItemStackFromSlot((short) 0);
            test.later(3 * world.getTps(), () -> {
                test.expect(type(full) == BlockType.EMPTY && clean(full) && full.breaker().getAmount() == 0
                        && new ItemStack(SURFACE).equals(tray.getItemStack((short) 0))
                        && Containers.stacks(tray).stream().filter(block::equals).count() == tray.getCapacity() - 1,
                    "deliver the one recovered face to its free slot without touching any existing stack");
                next.run();
            });
        });
    }
}
