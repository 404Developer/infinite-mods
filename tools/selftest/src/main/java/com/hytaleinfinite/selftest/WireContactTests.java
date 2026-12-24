package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.mining.LaserEndpoint;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bson.BsonBoolean;
import org.bson.BsonInt32;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Active and interrupted circuits must survive a stroke, including changes during a paid contact. */
final class WireContactTests {
    private static final String WIRE = "Signals_Wire", STONE = "Rock_Stone";
    private final SelfTest test;
    private final World world;
    private final Rig wall, ceiling, bare, corner, changed, denied, live, dark, junction, beyond, tap, ribbon;
    private final Rig marked, foreign, unbound, folded;
    private final List<Rig> fitting, placed;

    WireContactTests(ConstructionCatalogueTests plot) {
        test = plot.test();
        world = plot.world();
        wall = plot.new Rig(4, "Signals_Channel_Tap", 216);
        ceiling = plot.new Rig(5, WIRE, 216);
        bare = plot.new Rig(6, WIRE, 216);
        corner = plot.new Rig(7, WIRE, 216);
        changed = plot.new Rig(8, WIRE, 216);
        denied = plot.new Rig(9, WIRE, 216);
        live = plot.new Rig(10, WIRE, 216);
        dark = plot.new Rig(11, WIRE, 216);
        junction = plot.new Rig(12, "Signals_Junction", 216);
        beyond = plot.new Rig(13, "Signals_Insulated_Blue", 216);
        tap = plot.new Rig(14, "Signals_Channel_Tap", 216);
        ribbon = plot.new Rig(15, "Signals_Ribbon_Display", 216);
        marked = plot.new Rig(16, WIRE, 216);
        foreign = plot.new Rig(17, WIRE, 216);
        unbound = plot.new Rig(18, WIRE, 216);
        folded = plot.new Rig(19, "Signals_Surface_Wire", 216);
        fitting = List.of(wall, ceiling, bare, corner, changed, denied);
        placed = List.of(live, dark, junction, beyond, tap, ribbon, marked, foreign, unbound, folded);
    }

    private static Vector3i at(Rig r) { return new Vector3i(r.px, r.py, r.pz); }
    private BlockType type(Rig r) { return Blocks.type(world, r.px, r.py, r.pz); }
    private boolean clean(Rig r) {
        return DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 2),
            new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    private FieldMachine side() { return FieldMachines.at(world, ceiling.px + 3, ceiling.py, ceiling.pz); }

    void run(PretendPlayer visitor, Runnable next) {
        fitting.forEach(r -> r.build(visitor));
        placed.forEach(r -> r.build(visitor, r != unbound));
        for (var r : List.of(wall, ceiling, bare)) test.place(r.px, r.py - 1, r.pz, "air", Direction.UP);
        for (var r : List.of(ceiling, corner)) test.place(r.px, r.py + 1, r.pz, STONE, Direction.UP);
        test.place(wall.px, wall.py, wall.pz + 1, STONE, Direction.UP);
        var west = java.util.Arrays.stream(RotationTuple.VALUES)
            .filter(p -> Direction.SOUTH.toWorld(p) == Direction.WEST && Direction.UP.toWorld(p) == Direction.UP)
            .findFirst().orElseThrow();
        test.expect(visitor.place(new ItemStack(FieldMachines.BREAKER), at(ceiling).add(3, 0, 0), west),
            "aim across the hanging wire without touching its ceiling");
        test.later(6, () -> {
            fitting.forEach(Rig::frame);
            placed.forEach(Rig::frame);
            ceiling.frame(ceiling.px + 3, ceiling.py, ceiling.pz);
            if (side().crops()) side().toggleCrops();
            side().cycleMode();
            side().cycleSize();
        });
        test.when(() -> fitting.stream().allMatch(Rig::ready) && placed.stream().allMatch(Rig::ready)
            && Assemblies.isReady(world, ceiling.px + 3, ceiling.py, ceiling.pz), 8 * world.getTps(),
            () -> start(visitor, next));
    }

    private void start(PretendPlayer visitor, Runnable next) {
        for (var r : placed) {
            if (r != folded) test.expect(visitor.place(new ItemStack(r.id), at(r), RotationTuple.NONE),
                "hand-fit guarded wire part in lane " + r.px + "/" + r.pz);
        }
        for (var r : List.of(live, dark)) {
            test.place(r.px + 1, r.py - 1, r.pz, STONE, Direction.UP);
            test.place(r.px + 1, r.py, r.pz, WIRE, Direction.UP);
        }
        test.place(live.px + 2, live.py, live.pz, "Signals_Constant", Direction.UP);
        test.place(beyond.px, beyond.py - 2, beyond.pz, "Signals_Constant", Direction.UP);
        test.place(folded.px + 1, folded.py, folded.pz, STONE, Direction.UP);
        var provider = WireFaces.provider();
        test.expect(provider != null && provider.fit(world, at(folded), Direction.DOWN, WIRE)
                && provider.fit(world, at(folded), Direction.EAST, folded.id),
            "two separately paid materials share the folded cell");
        var raced = new AtomicBoolean();
        var refused = new AtomicBoolean();
        var claim = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || !FieldMachines.PLACER.equals(c.action())) return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.USE && c.x() == denied.px
                    && c.z() == denied.pz && c.y() == denied.py - 1) {
                refused.set(true);
                return MachinePermissions.Decision.DENY;
            }
            if (c.kind() == MachinePermissions.Kind.PLACE && c.x() == changed.px
                    && c.z() == changed.pz && c.y() == changed.py
                    && changed.placer().progressShare() > .9 && raced.compareAndSet(false, true))
                test.place(changed.px + 1, changed.py + 1, changed.pz, "Signals_Constant", Direction.UP);
            return MachinePermissions.Decision.PASS;
        });
        for (var r : fitting) {
            var input = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
            test.expect(input != null && input.insert(new ItemStack(r.id), false) == 1,
                "offer one guarded " + r.id + " at " + r.px + "/" + r.pz);
            r.placer().setEnergy(400);
        }
        test.later(2 * world.getTps(), () -> {
            claim.close();
            test.expect(raced.get() && refused.get(), "a diagonal source appears at contact and another backing is denied");
            for (var r : List.of(bare, corner, changed, denied)) {
                test.expect(type(r) == BlockType.EMPTY && r.placer().getAmount() == 400
                        && Containers.stacks(r.placer().input()).equals(List.of(new ItemStack(r.id))) && clean(r),
                    "an unsafe or denied wire contact retains stock and energy at " + r.px + "/" + r.pz);
                r.placer().setEnergy(0);
            }
            for (var r : List.of(wall, ceiling)) {
                var pose = Blocks.rotation(world, r.px, r.py, r.pz);
                test.expect(r.id.equals(type(r).getId()) && r.placer().getAmount() == 0 && r.placer().input().isEmpty()
                        && Direction.DOWN.toWorld(pose) == (r == wall ? Direction.SOUTH : Direction.UP)
                        && Direction.SOUTH.toWorld(pose) == (r == wall ? Direction.UP : Direction.SOUTH) && clean(r),
                    "fit the sole " + (r == wall ? "wall" : "ceiling") + " backing and point the part along it");
            }
            // Reuse the refused sites to exercise a generated part and two late edits.
            test.place(bare.px, bare.py - 1, bare.pz, STONE, Direction.UP);
            test.place(bare.px, bare.py, bare.pz, WIRE, Direction.UP);
            test.place(corner.px, corner.py + 1, corner.pz, "air", Direction.UP);
            for (var r : List.of(corner, denied)) test.expect(visitor.place(new ItemStack(WIRE), at(r), RotationTuple.NONE),
                "pay for a new wire after the old contact is cleared at " + r.px + "/" + r.pz);
            test.later(world.getTps(), () -> dig(visitor, next));
        });
    }

    private <T extends Component<ChunkStore>> void edit(Rig r, ComponentType<ChunkStore, T> type, String field, BsonValue value) {
        var ref = BlockModule.getBlockEntity(world, r.px, r.py, r.pz);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var saved = codec.encode(ref.getStore().getComponent(ref, type), new ExtraInfo()).asDocument();
        saved.put(field, value);
        ref.getStore().replaceComponent(ref, type, codec.decode(saved, new ExtraInfo()));
    }

    private boolean move(Rig r, Direction side) {
        long pad = BlockPos.offset(BlockPos.pack(r.px, r.py, r.pz), side);
        return BlockMotion.move(world, Map.of(pad, BlockPos.offset(pad, side)), 0);
    }

    private void dig(PretendPlayer visitor, Runnable next) {
        var part = ChunkStore.REGISTRY.getData().getComponentType("InfiniteSignalPart");
        edit(tap, part, "Channel", new BsonInt32(12));
        edit(ribbon, part, "Channel", new BsonInt32(4));
        var ref = BlockModule.getBlockEntity(world, marked.px, marked.py, marked.pz);
        ref.getStore().ensureAndGetComponent(ref, LaserEndpoint.getComponentType());
        var stamp = BlockModule.getBlockEntity(world, foreign.px, foreign.py, foreign.pz);
        stamp.getStore().putComponent(stamp, PlacedByInteractionComponent.getComponentType(),
            new PlacedByInteractionComponent(new UUID(0, 603)));
        test.expect(!move(wall, Direction.SOUTH), "movement cannot detach a wall tap");
        test.expect(!move(ceiling, Direction.UP), "movement cannot detach a ceiling wire");
        test.expect(!move(folded, Direction.EAST), "protect the additional wall backing of folded wiring");
        test.expect(!move(folded, Direction.DOWN), "protect the original floor backing of folded wiring");
        var claim = new AtomicBoolean();
        var boundary = new AtomicBoolean();
        var unmounted = new AtomicBoolean();
        var policy = MachinePermissions.register(c -> {
            if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                    || !FieldMachines.BREAKER.equals(c.action())) return MachinePermissions.Decision.PASS;
            if (c.kind() == MachinePermissions.Kind.BREAK && c.y() == corner.py && c.z() == corner.pz) {
                if (c.x() == corner.px && corner.breaker().progressShare() > .9 && boundary.compareAndSet(false, true))
                    edit(corner, part, "Boundary", new BsonInt32(1 << 9));
                if (c.x() == denied.px && denied.breaker().progressShare() > .9 && unmounted.compareAndSet(false, true))
                    edit(denied, part, "Mounted", BsonBoolean.FALSE);
            }
            if (c.kind() != MachinePermissions.Kind.USE || c.x() != wall.px || c.y() != wall.py
                    || c.z() != wall.pz + 1) return MachinePermissions.Decision.PASS;
            claim.set(true);
            return MachinePermissions.Decision.DENY;
        });
        var event = BreakGuard.observe(world, at(junction), () -> edit(junction, part, "Closed", new BsonInt32(3)));
        var protectedParts = new java.util.ArrayList<>(placed);
        protectedParts.addAll(List.of(bare, corner, denied));
        protectedParts.forEach(r -> r.breaker().setEnergy(5240));
        wall.breaker().setEnergy(5240);
        ceiling.breaker().setEnergy(5240);
        test.later(4 * world.getTps(), () -> {
            policy.close();
            event.close();
            test.expect(claim.get() && visitor.ref().getUuid().equals(event.actor()),
                "Dig checks its wall and detects a junction port edit in the native listener");
            var lit = Blocks.state(world, live.px, live.py, live.pz);
            var unlit = Blocks.state(world, dark.px, dark.py, dark.pz);
            test.expect(lit.startsWith("Bright") && unlit.startsWith("Dark"),
                "preserve live propagation and idle connections · " + lit + " / " + unlit);
            test.expect(boundary.get() && unmounted.get(), "late boundary memory and unmounted state both cancel Dig");
            for (var r : protectedParts) {
                test.expect(r.id.equals(Blocks.withoutState(type(r)).getId()) && r.breaker().getAmount() == 5240
                        && r.breaker().output().isEmpty() && clean(r),
                    "retain protected wiring without a drop or debit at " + r.px + "/" + r.pz + " · " + r.id);
                r.breaker().setEnergy(0);
            }
            for (var r : List.of(wall, ceiling))
                test.expect(r.id.equals(type(r).getId()) && r.breaker().getAmount() == 5240
                        && r.breaker().output().isEmpty() && clean(r),
                    "leave the denied tap and load-bearing ceiling intact · " + r.id);
            ceiling.breaker().setEnergy(0);
            side().setEnergy(5240);
        });
        test.later(8 * world.getTps(), () -> {
            for (var r : List.of(wall, ceiling)) {
                var head = r == wall ? r.breaker() : side();
                test.expect(type(r) == BlockType.EMPTY && head.getAmount() == 0
                        && Containers.stacks(head.output()).equals(List.of(new ItemStack(r.id))) && clean(r),
                    "recover a detached " + r.id + " once from its approved face · " + type(r).getId() + " " + head.status());
            }
            test.expect(move(wall, Direction.SOUTH) && move(ceiling, Direction.UP),
                "the identical structural blocks can move after the wires are collected");
            next.run();
        });
    }
}
