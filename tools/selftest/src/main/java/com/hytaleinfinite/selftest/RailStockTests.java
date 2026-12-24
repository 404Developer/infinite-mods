package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Separate Adventure placements from the paid Placer lanes so Dig can fail independently. */
record RailStockTests(ConstructionCatalogueTests survey) {
    private static final List<String> STOCK = java.util.stream.Stream.of(Railways.TRACK, Railways.STANDARD_TRACK, Railways.WIDE_TRACK)
        .flatMap(List::stream).toList();

    static boolean stock(String id) { return STOCK.contains(id); }

    void run(PretendPlayer visitor, Runnable next) {
        var test = survey.test();
        var world = survey.world();
        // The post office checks a five-block sphere around each stop. Some stock lanes
        // cross the east, west or north edge. The guard stops at y=132 also reach y=127.
        // Leave the southern section to the sleeping-boundary payment test.
        int x = survey.x(), z = survey.z();
        var sections = List.of(
            new Vector3i(x, 127, z),
            new Vector3i(x, 132, z), new Vector3i(x - 32, 132, z), new Vector3i(x, 132, z - 32),
            new Vector3i(x, 164, z), new Vector3i(x - 32, 164, z), new Vector3i(x, 164, z - 32),
            // A stop at local x=28, y=162 also reaches the eastern section at y=159.
            new Vector3i(x + 32, 132, z), new Vector3i(x + 32, 164, z));
        var loaded = sections.stream().map(p -> PeerWorld.prepare(world, p.x, p.y, p.z, () -> true)).toList();
        test.when(() -> loaded.stream().allMatch(f -> f.isDone()), 40 * world.getTps(), () -> {
            if (test.expect(loaded.stream().allMatch(f -> f.getNow(false)) && STOCK.size() == 33,
                    "load all three gauge lanes and the complete mail search around each stop"))
                build(survey, visitor, next);
            else next.run();
        });
    }

    private void build(ConstructionCatalogueTests plot, PretendPlayer visitor, Runnable next) {
        var rigs = new ArrayList<Rig>();
        for (int i = 0; i < 2 * STOCK.size(); i++) {
            var r = plot.new Rig(i, STOCK.get(i % STOCK.size()), 142 + 10 * (i / 20));
            r.build(visitor);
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
                "catalogue inlet " + r.id + " accepts one plain rail and rejects metadata");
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
                var stamp = BlockEntities.get(PlacedByInteractionComponent.getComponentType(), world, r.px, r.py, r.pz);
                var pose = Blocks.rotation(world, r.px, r.py, r.pz);
                var track = Rail.at(world, r.px, r.py, r.pz);
                test.expect(stamp != null && owner.equals(stamp.getWhoPlacedUuid()) && r.id.equals(Blocks.withoutState(type(r)).getId())
                        && r.placer().getAmount() == 0 && r.placer().input().isEmpty() && clean(r)
                        && track != null && !track.occupied() && track.flex() == null && !track.wreck()
                        && Direction.DOWN.toWorld(pose) == Direction.DOWN && Direction.SOUTH.toWorld(pose) == Direction.SOUTH,
                    "catalogue install " + r.id + " for 400 E got " + type(r).getId() + " " + r.placer().status());
                r.breaker().setEnergy(5240);
            }
        });
        test.later(6 * world.getTps(), () -> {
            for (var r : hand) recover(r, "hand-fitted");
            for (var r : powered) recover(r, "machine-fitted");
            new RailGuardTests(plot).run(visitor, () -> new PlacerPaymentTests(plot).run(visitor, next));
        });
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
