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
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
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

/** Separate Adventure placements from the paid Placer lanes so Dig can fail independently. */
record RotaryStockTests(ConstructionCatalogueTests survey) {
    private static final List<String> STOCK = List.of(
        "Kinetic_Adjustable_Chain_Drive", "Kinetic_Chain_Drive", "Kinetic_Drill",
        "Kinetic_Dynamo", "Kinetic_Fan", "Kinetic_Fluid_Valve",
        "Kinetic_Harvester", "Kinetic_Mechanical_Saw", "Kinetic_Millstone",
        "Kinetic_Mixer", "Kinetic_Press", "Kinetic_Rotation_Speed_Controller",
        "Kinetic_Sequenced_Gearshift", "Kinetic_Hand_Crank", "Kinetic_Valve_Handle",
        "Kinetic_Mechanical_Pump", "Kinetic_Crushing_Wheel", "Kinetic_Mechanical_Crafter",
        "Kinetic_Mechanical_Arm", "Kinetic_Weighted_Ejector", "Kinetic_Deployer",
        "Kinetic_Clock", "Kinetic_Chain_Conveyor", "Kinetic_Chain_Junction",
        "Kinetic_Turntable", "Kinetic_Mechanical_Bearing", "Kinetic_Clockwork_Bearing",
        "Kinetic_Gantry_Shaft", "Kinetic_Mechanical_Piston", "Kinetic_Sticky_Mechanical_Piston",
        "Kinetic_Hose_Pulley", "Kinetic_Windmill_Bearing", "Kinetic_Water_Wheel",
        "Kinetic_Steam_Engine", "Kinetic_Large_Water_Wheel", "Kinetic_Rope_Pulley", "Kinetic_Display_Board");

    static boolean stock(String id) { return STOCK.contains(id) || RailStockTests.stock(id); }

    void run(PretendPlayer visitor, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        var plot = new ConstructionCatalogueTests(test, world, survey.x(), survey.z() + 320);
        var loaded = PeerWorld.prepare(world, plot.x(), 196, plot.z(), () -> true)
            .thenCombine(PeerWorld.prepare(world, plot.x(), 228, plot.z(), () -> true), (a, b) -> a && b);
        test.when(loaded::isDone, 30 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load isolated rotary stock lanes")) {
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
            if (r.id.equals("Kinetic_Rope_Pulley")) {
                plot.test().place(r.px, r.py - 1, r.pz, "air", Direction.UP);
                plot.test().place(r.px + 1, r.py, r.pz, "Rock_Stone", Direction.UP);
            }
            rigs.add(r);
        }
        var test = survey.test();
        test.later(6, () -> rigs.forEach(Rig::frame));
        test.when(() -> rigs.stream().allMatch(Rig::ready), 20 * survey.world().getTps(), () ->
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
        var owner = visitor.ref().getUuid();
        for (var r : hand) test.expect(visitor.place(new ItemStack(r.id), at(r), RotationTuple.NONE),
            "Adventure builder pays for " + r.id);
        for (var r : powered) {
            var stack = new ItemStack(r.id);
            var port = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            test.expect(port != null && port.insert(stack.withMetadata("Sample", Codec.INTEGER, 1), false) == 0
                    && port.insert(stack, true) == 1 && r.placer().input().isEmpty() && port.insert(stack, false) == 1,
                "catalogue inlet " + r.id + " accepts one plain rotary item and rejects metadata");
            r.placer().setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            for (var r : hand) {
                var placed = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, r.px, r.py, r.pz);
                test.expect(placed != null && owner.equals(placed.getWhoPlacedUuid())
                        && r.id.equals(Blocks.withoutState(type(r)).getId()) && clean(r)
                        && FieldFixtures.player(world, pos(r), type(r), owner) == null
                        && FieldFixtures.optical(world, pos(r), type(r), owner) == null,
                    "native builder stamp and tool protections on " + r.id);
                r.breaker().setEnergy(5240);
            }
            for (var r : powered) {
                var part = BlockEntities.get(KineticBlock.getComponentType(), world, r.px, r.py, r.pz);
                var pose = Blocks.rotation(world, r.px, r.py, r.pz);
                var node = KineticNetworks.of(world).node(r.px, r.py, r.pz);
                test.expect(part != null && owner.equals(part.builder()) && r.id.equals(Blocks.withoutState(type(r)).getId())
                        && r.placer().getAmount() == 0 && r.placer().input().isEmpty() && clean(r)
                        && node != null && node.network().status() == KineticNetworks.Status.IDLE
                        && oriented(r, part, pose),
                    "catalogue install " + r.id + " for 400 E got " + type(r).getId() + " " + r.placer().status());
                r.breaker().setEnergy(5240);
            }
        });
        test.later(6 * world.getTps(), () -> {
            for (var r : hand) recover(r, "hand-fitted");
            for (var r : powered) recover(r, "machine-fitted");
            new RotaryGuardTests(plot).run(visitor, () -> new DisplayStockTests(plot).run(visitor,
                () -> new RailStockTests(plot).run(visitor, next)));
        });
    }

    private static boolean oriented(Rig r, KineticBlock part, RotationTuple turn) {
        return switch (r.id) {
            case "Kinetic_Drill", "Kinetic_Fan", "Kinetic_Mechanical_Saw", "Kinetic_Dynamo",
                    "Kinetic_Hand_Crank", "Kinetic_Valve_Handle", "Kinetic_Windmill_Bearing" ->
                part.front(turn) == Direction.SOUTH;
            default -> Direction.DOWN.toWorld(turn) == Direction.DOWN && Direction.SOUTH.toWorld(turn) == Direction.SOUTH;
        };
    }

    private void recover(Rig r, String source) {
        var output = Containers.stacks(r.breaker().output());
        boolean clear = clean(r);
        String heading = source.equals("machine-fitted") ? "catalogue recover " + r.id + " as "
            : "Dig spends 5,240 E and returns one " + source + " ";
        survey.test().expect(type(r) == BlockType.EMPTY && r.breaker().getAmount() == 0
                && output.equals(List.of(new ItemStack(r.id))) && clear,
            heading + r.id + " got " + type(r).getId() + " " + r.breaker().status()
                + " " + output + " loose " + (clear ? "0" : "present"));
    }
}
