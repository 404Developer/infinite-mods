package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.chunkgrid.ChunkGridAttachment;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Real wagon assembly, travel and retirement on the optional native grid renderer. */
record GridWagonTests(SelfTest test, World world, int x, int y, int z) {
    private static final int LENGTH = 9;
    private static final ItemStack SUPPLIES = new ItemStack("Ingredient_Bar_Iron", 23);

    void run(Runnable done) {
        if (!test.expect(KineticSettings.current().nativeTrainGrids(), "native carriage configuration enabled in the isolated yard")) {
            done.run();
            return;
        }
        var east = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
        for (int i = -1; i <= LENGTH; i++) {
            for (int dy = -1; dy <= 3; dy++) for (int dz = -2; dz <= 1; dz++) {
                if (Blocks.type(world, x + i, y + dy, z + dz) != BlockType.EMPTY)
                    test.place(x + i, y + dy, z + dz, "air", Direction.UP);
            }
            test.place(x + i, y - 1, z, "Rock_Stone", Direction.UP);
            test.expect(Blocks.place(world, x + i, y, z, Railways.TRACK.get(Rail.STRAIGHT), east),
                "lay the grid trial track " + i);
        }
        test.later(10, () -> assemble(done));
    }

    private void assemble(Runnable done) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(Railways.WAGON));
        test.expect(RailOrders.use(world, x, y, z, hand, (short) 0, true) == RailOrders.Result.PARKED,
            "park a wagon at the grid test stop");
        long origin = BlockPos.pack(x, y, z);
        long floor = BlockPos.offset(origin, Direction.UP);
        long wing = BlockPos.offset(floor, Direction.NORTH);
        long chest = BlockPos.offset(wing, Direction.UP);
        test.place(x, y + 1, z, "Rock_Stone", Direction.UP);
        test.place(x, y + 1, z - 1, "Rock_Stone_Brick", Direction.UP);
        test.place(x, y + 2, z - 1, "Furniture_Crude_Chest_Small", Direction.UP);
        var slots = BlockMotion.storage(world, chest);
        if (!test.expect(slots != null && slots.setItemStackForSlot((short) 2, SUPPLIES, false).succeeded()
            && Bonds.join(world, floor, wing) == 1 && Bonds.join(world, wing, chest) == 1
            && WagonBody.attach(world, origin, false) == 3 && slots.isEmpty(), "load two deck tiles and one ordinary chest")) {
            done.run();
            return;
        }
        test.when(() -> carrier() != null, 160, () -> inspect(hand, done));
    }

    private Ref<EntityStore> carrier() {
        var refs = WagonDisplays.bodyEntities(world, x, y, z);
        for (var ref : refs) {
            if (ref.isValid() && ref.getStore().getComponent(ref, ChunkGridAttachment.getComponentType()) != null) return ref;
        }
        return null;
    }

    private void inspect(SimpleItemContainer hand, Runnable done) {
        var carrier = carrier();
        if (!test.expect(carrier != null && carrier.isValid(), "wagon uses a live native attachment")) {
            done.run();
            return;
        }
        var store = carrier.getStore();
        var refs = WagonDisplays.bodyEntities(world, x, y, z);
        test.expect(refs.size() == 3 && refs.stream().filter(carrier::equals).count() == 2 && refs.stream().distinct().count() == 2,
            "the two deck tiles share one carrier while the chest stays a separate interaction target");
        var attachment = store.getComponent(carrier, ChunkGridAttachment.getComponentType());
        var grid = attachment.getChunkGrid();
        int id = grid.getNetworkId();
        var section = grid.getChunkSectionReferenceAtBlock(0, 0, 1);
        if (!test.expect(section != null && section.isValid(), "the wagon owns a bounded deck section")) {
            done.run();
            return;
        }
        var blocks = section.getStore().getComponent(section, BlockSection.getComponentType());
        test.expect(blocks.get(0, 0, 1) == BlockType.getAssetMap().getIndex("Rock_Stone")
            && blocks.get(0, 0, 0) == BlockType.getAssetMap().getIndex("Rock_Stone_Brick")
            && blocks.get(0, 1, 0) == BlockType.EMPTY_ID
            && attachment.getPivotPoint().equals(new Vector3d(.5, -.5, 1.5)), "signed offsets pivot about the rail without a duplicate chest");
        var cell = new Vector3i(0, 0, 1);
        var stone = BlockType.getAssetMap().getAsset("Rock_Stone");
        var hit = new DamageBlockEvent(grid, null, cell, stone, 1, 1);
        var take = new BreakBlockEvent(grid, null, cell, stone);
        var put = new PlaceBlockEvent(grid, new ItemStack("Rock_Stone"), cell, RotationTuple.NONE);
        store.invoke(carrier, hit);
        store.invoke(carrier, take);
        store.invoke(carrier, put);
        test.expect(hit.isCancelled() && take.isCancelled() && put.isCancelled(), "players cannot mine, replace or damage the displayed deck");
        double start = store.getComponent(carrier, TransformComponent.getComponentType()).getPosition().x;
        test.expect(RailOrders.use(world, x, y, z, hand, (short) 0, false) == RailOrders.Result.RELEASED, "release the native grid train");
        test.when(this::arrived, 260, () -> {
            if (!test.expect(arrived(), "the grid wagon arrives at the end of its run")) {
                done.run();
                return;
            }
            test.later(5, () -> {
                test.expect(carrier.isValid() && Math.abs(store.getComponent(carrier, TransformComponent.getComponentType())
                    .getPosition().x - start - LENGTH) < .01 && world.getChunkStore().getChunkGridByNetworkId(id) == grid,
                    "one native carrier travels the full line without replacement");
                if (!Rail.at(world, x + LENGTH, y, z).parked()) RailOrders.use(world, x + LENGTH, y, z, hand, (short) 0, false);
                long destination = BlockPos.pack(x + LENGTH, y, z);
                test.expect(WagonBody.attach(world, destination, true) == 3, "set the grid wagon down as real blocks");
                var box = BlockMotion.storage(world, BlockPos.offset(destination, 0, 2, -1));
                test.expect(box != null && SUPPLIES.equals(box.getItemStack((short) 2)) && !carrier.isValid()
                    && grid.isDisposed() && world.getChunkStore().getChunkGridByNetworkId(id) == null,
                    "restore one inventory and retire the temporary carrier and its grid ID");
                done.run();
            });
        });
    }

    private boolean arrived() {
        var rail = Rail.at(world, x + LENGTH, y, z);
        return rail != null && rail.occupied() && rail.phase() == 0;
    }
}
