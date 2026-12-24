package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Load both tanks at once, then break and place a fully charged controller. */
record TaintedReserveTests(SelfTest test, World world, int x, int y, int z) {
    private static final long LIMIT = 500_000_000L;

    void schedule(int ready) {
        test.step(0, this::clear);
        test.step(3, () -> test.place(x, y, z, FluidProcessors.TAINTED, UP));
        test.step(12, this::frame);
        test.step(ready, this::fill);
        test.step(ready + 3, this::topUp);
        test.step(ready + 7, this::saveAndBreak);
        test.step(ready + 17, this::replace);
        test.step(ready + 26, () -> {
            test.expect(machine() != null && machine().tainted() && machine().getAmount() == LIMIT,
                "placing the dropped Tainted Refinery restores all 500 million E");
            clear();
        });
    }

    private void clear() {
        for (int dx = -3; dx <= 3; dx++) for (int dy = 2; dy >= -1; dy--) for (int dz = -3; dz <= 3; dz++) {
            Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
        }
    }

    private FluidProcessor machine() { return FluidProcessors.at(world, x, y, z); }

    private void frame() {
        for (var part : Assemblies.of(world).missing(x, y, z)) {
            test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
        }
    }

    private void fill() {
        var p = machine();
        var port = EnergyLookup.find(world, x, y, z, UP);
        var feed = FluidLookup.find(world, x, y, z, UP);
        test.expect(p.tainted() && p.multiplier() == 1 && p.select("steam") && port != null
            && port.getCapacity() == LIMIT && p.fittedCapacity() == LIMIT && p.inputLimit() == LIMIT,
            "assembled Tainted Refinery exposes 500 million E reserve and per-tick input");
        test.expect(feed != null && feed.capacity() == 16000 && feed.insert("Lava", 20000, true) == 16000
            && feed.insert("Lava", 20000, false) == 16000 && feed.insert("Lava", 1, false) == 0,
            "the feed accepts exactly sixteen buckets through a real inlet");
        test.expect(port != null && port.insert(Long.MAX_VALUE, true) == LIMIT && port.insert(300_000_000L, false) == 300_000_000L
            && port.insert(Long.MAX_VALUE, false) == 200_000_000L && port.insert(1, false) == 0,
            "the full power limit can arrive in one tick across multiple transfers");
        var ordinary = new FluidProcessor();
        test.expect(ordinary.getCapacity() == 50_000 && ordinary.inputLimit() == 512 && ordinary.inlet().capacity() == 8000
            && ordinary.outlet(0).capacity() == 8000, "the ordinary refinery keeps its own settings");
    }

    private void topUp() {
        var p = machine();
        var output = FluidLookup.find(world, x, y, z, DOWN);
        test.expect(p.getAmount() == 0 && p.inlet().amount() == 12000 && output != null
            && output.capacity() == 16000 && output.extract("Steam", 20000, true) == 16000,
            "a paid burst fills the sixteen-bucket outlet with exactly four batches of steam");
        test.expect(p.inlet().insert("Lava", 4000, false) == 4000 && p.insert(LIMIT, false) == LIMIT,
            "refill both the feed and the reserve while the outlet is full");
    }

    private void saveAndBreak() {
        // Support loose drops during the delayed pickup in this floating test rig.
        EnergyDropTests.floor(world, x, y - 1, z);
        var p = machine();
        var saved = FluidProcessor.CODEC.decode(FluidProcessor.CODEC.encode(p, new ExtraInfo()), new ExtraInfo());
        for (var sample : new FluidProcessor[]{p, saved, p.clone()}) {
            test.expect(sample.getAmount() == LIMIT && sample.inlet().amount() == 16000 && sample.outlet(0).amount() == 16000
                && "Lava".equals(sample.inlet().fluid()) && "Steam".equals(sample.outlet(0).fluid()),
                "a full outlet protects the entire charge and both sixteen-bucket tanks through save and clone");
        }
        var at = new Vector3i(x, y, z);
        var type = Blocks.type(world, x, y, z);
        var drops = type.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(at, type, 0, drops.getQuantity(), drops.getItemId(),
            drops.getDropListId(), 0, Blocks.sectionRef(world, x, y, z),
            world.getEntityStore().getStore(), world.getChunkStore().getStore());
        EnergyDropTests.inspect(test, world, x, y, z, FluidProcessors.TAINTED, LIMIT);
    }

    private void replace() {
        var items = new SimpleItemContainer((short) 12);
        DroppedItems.collect(world, new Vector3d(x - 2, y - 20, z - 2),
            new Vector3d(x + 3, y + 4, z + 3), ContainerPort.of(items));
        var found = Containers.stacks(items).stream().filter(s -> FluidProcessors.TAINTED.equals(s.getItemId())).toList();
        if (!test.expect(found.size() == 1 && ItemEnergy.get(found.getFirst()) == LIMIT,
                "the broken refinery drops exactly one controller carrying the entire energy reserve")) return;
        var target = new Vector3i(x, y, z);
        KeepEnergy.place(world, new PlaceBlockEvent(null, found.getFirst(), target, RotationTuple.NONE));
        test.place(x, y, z, FluidProcessors.TAINTED, UP);
    }
}
