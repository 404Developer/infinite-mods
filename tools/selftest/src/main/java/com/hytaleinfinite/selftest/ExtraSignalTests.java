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
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Buy each unpowered signal device twice, once from the builder's hand and once from a powered inlet. */
record ExtraSignalTests(ConstructionCatalogueTests survey) {
    private static final List<String> STOCK = stock();

    private static List<String> stock() {
        var ids = new ArrayList<>(List.of("Signals_Gate", "Signals_Trapdoor", "Signals_Dropper",
            "Signals_Utility_Dispenser", "Signals_AND", "Signals_AND3", "Signals_Bundled_Gate",
            "Signals_Comparator", "Signals_Data_Latch", "Signals_Data_Register", "Signals_Diode",
            "Signals_Multiplexer", "Signals_OR", "Signals_OR3", "Signals_Pulse_Extender", "Signals_Pulse_Gate",
            "Signals_Repeater", "Signals_Toggle_Gate", "Signals_XOR", "Signals_Pressure_Plate",
            "Signals_Light_Weighted_Pressure_Plate", "Signals_Heavy_Weighted_Pressure_Plate",
            "Signals_Distributor", "Signals_Item_Tube", "Signals_Filter_Tube", "Signals_Loading_Tube"));
        for (var colour : List.of("White", "Orange", "Magenta", "Light_Blue", "Yellow", "Lime", "Pink", "Gray",
                "Light_Gray", "Cyan", "Purple", "Blue", "Brown", "Green", "Red", "Black")) {
            ids.add("Signals_Item_Tube_" + colour);
        }
        return List.copyOf(ids);
    }

    static boolean stock(String id) { return STOCK.contains(id) || HopperStockTests.ID.equals(id); }

    void run(PretendPlayer visitor, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 128);
        var loaded = PeerWorld.prepare(world, plot.x(), 196, plot.z(), () -> true)
            .thenCombine(PeerWorld.prepare(world, plot.x(), 228, plot.z(), () -> true), (a, b) -> a && b);
        test.when(loaded::isDone, 8 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load separate isolated signal devices")) {
                next.run();
                return;
            }
            var ref = visitor.ref().getReference();
            var store = ref.getStore();
            var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
            var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
            Player.setGameMode(ref, GameMode.Adventure, store);
            visitor.stand(plot.x() + 1.5, 254, plot.z() + 1.5);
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
            var r = plot.new Rig(i, STOCK.get(i % STOCK.size()), 196 + 10 * (i / 20));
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

    private void exercise(ConstructionCatalogueTests plot, PretendPlayer visitor, List<Rig> hand,
                          List<Rig> powered, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var head = powered.getFirst().placer();
        test.expect(STOCK.size() == 42 && STOCK.stream().noneMatch(id -> head.takes(
            new ItemStack(id).withMetadata("Channel", Codec.INTEGER, 3))), "reject forged stock for all 42 isolated signal devices");
        test.expect(head.takes(new ItemStack("Signals_Timer"))
                && !head.takes(new ItemStack("Signals_Timer").withMetadata("Remaining", Codec.INTEGER, 3)),
            "only accept a new timer without a stored countdown");
        for (var r : hand) test.expect(visitor.place(new ItemStack(r.id), at(r), RotationTuple.NONE),
            "Adventure builder pays for " + r.id);
        powered.forEach(Rig::supply);
        test.later(2 * world.getTps(), () -> {
            for (var r : hand) {
                var type = type(r);
                test.expect(r.id.equals(type.getId()) && clean(r)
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
                if (test.expect(r.id.equals(type(r).getId()) && Direction.DOWN.toWorld(pose) == Direction.DOWN
                        && Direction.SOUTH.toWorld(pose) == Direction.SOUTH && clean(r),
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
            new SignalStockGuardTests(plot).run(visitor, () -> new HopperStockTests(plot).run(visitor, next));
        });
    }
}
