package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Assembly Glue on ordinary blocks, including separate selections whose faces touch. */
record GlueTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";
    private static final String PLANKS = "Wood_Hardwood_Planks";
    private static final String BRICK = "Rock_Stone_Brick";
    private static final String BASALT = "Rock_Basalt";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::corners);
        test.step(10, this::persistence);
        test.step(15, this::movement);
        test.step(18, this::grass);
        test.step(20, this::replacement);
        test.step(22, this::track);
        test.step(25, this::limits);
        for (int level = 0; level < 8; level++) {
            int dy = level;
            test.step(3 + level * 2, () -> layer(dy, STONE));
            test.step(39 + level, () -> layer(dy, "air"));
        }
        test.step(27, this::capacity);
        test.step(29, this::unpack);
        test.step(30, this::prepareVisitor);
        return 60;
    }

    private long at(int dx, int dz) {
        return BlockPos.pack(x + dx, y + 2, z + dz);
    }

    private void put(long pos, String id) {
        test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), id, UP);
    }

    private boolean is(long pos, String id) {
        var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return type != null && id.equals(type.getId());
    }

    private boolean group(long first, long... others) {
        long[] found = Bonds.group(world, first);
        if (found.length != others.length + 1 || found[0] != first) {
            return false;
        }
        var expected = new HashSet<Long>();
        for (long other : others) {
            expected.add(other);
        }
        for (int i = 1; i < found.length; i++) {
            if (!expected.remove(found[i])) {
                return false;
            }
        }
        return true;
    }

    private void clear() {
        for (int dy = 4; dy >= 0; dy--) {
            for (int dx = 1; dx <= 23; dx++) {
                for (int dz = 1; dz <= 20; dz++) {
                    int bx = x + dx, by = y + dy, bz = z + dz;
                    if (Blocks.type(world, bx, by, bz) != BlockType.EMPTY) {
                        Blocks.place(world, bx, by, bz, "air", UP);
                    }
                    if (Fluids.fluid(world, bx, by, bz) != null) {
                        Fluids.set(world, bx, by, bz, null, 0);
                    }
                }
            }
        }
    }

    private void corners() {
        long a = at(2, 2), b = at(3, 2), c = at(3, 3);
        long d = BlockPos.offset(c, UP), e = BlockPos.offset(d, EAST);
        long outside = at(1, 2), island = BlockPos.offset(e, 2, 0, 0), hole = at(4, 2);
        for (long p : new long[]{a, b, c, d, e, outside, island}) {
            put(p, STONE);
        }
        test.expect(Bonds.selectable(world, a) && Bonds.join(world, a, a) == 0
            && !Bonds.selectable(world, hole) && Bonds.join(world, a, hole) == Bonds.INVALID && group(a),
            "Assembly Glue requires two occupied corners to make a bond");
        test.expect(Bonds.join(world, e, a) == 4 && group(d, a, b, c, e) && group(outside)
            && Bonds.linked(world, c, d) && Bonds.linked(world, d, c) && !Bonds.linked(world, a, c),
            "reversed corners glue a three-dimensional stair through holes, excluding its outside neighbour");
        test.expect(Bonds.join(world, a, e) == 0 && Bonds.join(world, outside, island) == Bonds.DISCONNECTED
            && group(outside) && group(island) && group(a, b, c, d, e),
            "replaying the box and attempting to extend it to an island leave exactly the old bonds");
        test.expect(Bonds.release(world, c) == 4 && Bonds.release(world, a) == 0
            && group(a) && group(d) && is(a, STONE) && is(e, STONE),
            "release from the middle clears both ends without breaking the assembly");
        long far = BlockPos.offset(a, 1_000_000, 0, 0);
        test.expect(Bonds.join(world, far, BlockPos.offset(far, EAST)) == Bonds.UNLOADED
            && Blocks.sectionRef(world, BlockPos.x(far), BlockPos.y(far), BlockPos.z(far)) == null,
            "an unloaded selection is refused without fetching its chunk");
    }

    private void persistence() {
        // A path around three sides of a square. Regenerating all touching faces would close the gap.
        long a = at(9, 2), b = at(10, 2), c = at(10, 3), d = at(9, 3);
        put(a, STONE);
        put(b, PLANKS);
        put(c, BASALT);
        put(d, BRICK);
        test.expect(Bonds.join(world, a, b) == 1 && Bonds.join(world, b, c) == 1
            && Bonds.join(world, c, d) == 1 && group(d, a, b, c) && !Bonds.linked(world, d, a),
            "overlapping selections share a member without filling in a touching face");
        var snapshot = Bonds.snapshot(world);
        var copy = reload(ChunkStore.REGISTRY.getData().getResourceType("KineticBonds"), a, b);
        var nearby = Bonds.nearby(world, x + 10, y + 2.5, z + 3, 2);
        var edge = new Bonds.Face(a, b);
        test.expect(nearby.size() == 3 && nearby.contains(edge) && nearby.contains(new Bonds.Face(b, c))
            && nearby.contains(new Bonds.Face(d, c)) && !nearby.contains(new Bonds.Face(a, d)),
            "the glue view shows each real seam once and leaves touching unjoined faces open");
        test.expect(Bonds.nearby(world, x - 14, y + 2.5, z + 2.5, 24).contains(edge)
            && !Bonds.nearby(world, x - 14.01, y + 2.5, z + 2.5, 24).contains(edge),
            "nearby glue follows the actual center of the shared face out to 24 blocks");
        long[] cargo = {c, a, d, b};
        int[] links = Bonds.capture(world, cargo);
        long[] partial = {b, c, d};
        int[] inside = Bonds.capture(world, partial);
        test.expect(links.length == 6 && inside.length == 4,
            "packing a selection records each internal bond once and omits outside links");
        test.expect(Bonds.release(world, partial, inside) == Bonds.INVALID && group(a, b, c, d),
            "a partial vehicle manifest cannot sever an outside connection");
        test.expect(Bonds.release(world, cargo, links) == 3 && group(a) && group(c)
            && Bonds.release(world, cargo, links) == Bonds.INVALID
            && Bonds.nearby(world, x + 10, y + 2.5, z + 3, 2).isEmpty(),
            "picking up a load clears all original bonds and visible seams exactly once");
        test.expect(snapshot.has(c, d) && copy != null && copy.has(a, b) && copy.has(b, c) && copy.has(c, d)
            && !copy.has(d, a) && !copy.has(a, c) && group(a),
            "a saved glue snapshot keeps the open seam independently of the live world");

        long[] square = {a, b, c, d};
        put(b, "air");
        test.expect(Bonds.restore(world, cargo, links) == Bonds.INVALID && group(a) && group(c) && group(d),
            "rolling back a partially removed load waits for the missing block before restoring any bond");
        put(b, PLANKS);
        test.expect(Bonds.restore(world, new long[]{a, b, b, d}, new int[]{0, 1}) == Bonds.INVALID && group(a),
            "a manifest with two parts in the same cell is refused");
        for (int[] bad : new int[][]{{0, 1, 0, 2}, {0, 1, 1, 0}, {0, 1, 2}, {0, 1, 2, 4}}) {
            test.expect(Bonds.restore(world, square, bad) < 0 && group(a) && group(b) && group(c) && group(d),
                "a bad cargo manifest leaves its valid prefix unapplied " + Arrays.toString(bad));
        }
        test.expect(Bonds.restore(world, cargo, links) == 3 && Bonds.restore(world, cargo, links) == 0
            && group(a, b, c, d) && !Bonds.linked(world, a, d),
            "putting a cancelled load back preserves the exact seam in cargo order");
        Bonds.relocate(world, square, square.clone());
        test.expect(group(a, b, c, d) && !Bonds.linked(world, a, d), "an unchanged mapping keeps all bonds");

        if (test.expect(BlockMotion.move(world, Map.of(a, d, b, a, c, b, d, c), 1), "the square turns in place")) {
            Bonds.relocate(world, square, new long[]{d, a, b, c});
            test.expect(is(a, PLANKS) && is(b, BASALT) && is(c, BRICK) && is(d, STONE)
                && group(d, a, b, c) && Bonds.linked(world, d, a) && !Bonds.linked(world, c, d),
                "a full overlap turns the unglued seam with the four materials");
        }
        test.expect(Bonds.release(world, a) == 3, "rotated square retains exactly its three selected bonds");
    }

    /** Round-trip the world's registered resource without replacing any live data. */
    @Nullable
    private <T extends Resource<ChunkStore>> Bonds reload(@Nullable ResourceType<ChunkStore, T> type, long a, long b) {
        var registry = ChunkStore.REGISTRY.getData();
        var codec = type == null ? null : registry.getResourceCodec(type);
        if (!test.expect(codec != null, "Assembly Glue registers a persistent chunk store resource")) return null;
        T live = world.getChunkStore().getStore().getResource(type);
        T fresh = registry.createResource(type);
        if (!test.expect(live instanceof Bonds current && current.has(a, b)
                && fresh instanceof Bonds empty && fresh != live && !empty.has(a, b),
                "a fresh world's glue resource starts empty at the same coordinates")) return null;
        var saved = codec.encode(live, new ExtraInfo());
        return codec.decode(saved, new ExtraInfo()) instanceof Bonds copy ? copy : null;
    }

    private void movement() {
        long a = at(2, 7), b = at(3, 7), c = at(4, 7), d = at(5, 7), wall = at(6, 7);
        put(a, STONE);
        put(b, PLANKS);
        put(c, BRICK);
        put(wall, BASALT);
        long[] source = {c, a, b}, target = {d, b, c};
        test.expect(Bonds.join(world, a, c) == 2, "a beam has two bonds");
        if (test.expect(BlockMotion.translate(world, source, EAST), "the beam slides one block")) {
            Bonds.relocate(world, source, target);
        }
        test.expect(group(a) && group(c, b, d) && group(wall) && is(b, STONE) && is(c, PLANKS) && is(d, BRICK),
            "overlapping translation leaves no glue on the old end or the adjacent wall");
        test.expect(!BlockMotion.translate(world, target, EAST)
            && is(b, STONE) && is(c, PLANKS) && is(d, BRICK) && is(wall, BASALT) && group(c, b, d),
            "an obstructed move leaves both the blocks and their bonds in place");

        long south = BlockPos.offset(c, SOUTH), north = BlockPos.offset(c, NORTH);
        if (test.expect(BlockMotion.move(world, Map.of(b, south, c, c, d, north), 1), "the beam turns around its center")) {
            Bonds.relocate(world, target, new long[]{north, south, c});
            test.expect(group(c, north, south) && group(b) && group(d), "a fixed pivot retains both moving ends");
        }
        // Exchange the center for a temporary moving block and then put the original back.
        long proxy = at(8, 7);
        put(proxy, BASALT);
        for (String id : new String[]{BASALT, PLANKS}) {
            if (test.expect(BlockMotion.move(world, Map.of(c, proxy, proxy, c), 0), "exchange the beam center")) {
                Bonds.rebind(world, c);
                test.expect(is(c, id) && group(c, north, south) && group(proxy),
                    "a deliberate material change can retain its own glue across the swap");
            }
        }
        test.expect(Bonds.release(world, c) == 2, "the restored beam releases as one");
    }

    /** Two eyes can see different parts of a single sheet. Neither view owns the graph. */
    private void grass() {
        long first = at(19, 15), last = at(21, 17);
        var expected = new HashSet<Bonds.Face>();
        for (int dx = 18; dx <= 22; dx++) {
            for (int dz = 14; dz <= 18; dz++) {
                long cell = at(dx, dz);
                put(cell, "Soil_Grass");
                if (dx < 19 || dx > 21 || dz < 15 || dz > 17) continue;
                if (dx < 21) expected.add(new Bonds.Face(cell, BlockPos.offset(cell, EAST)));
                if (dz < 17) expected.add(new Bonds.Face(cell, BlockPos.offset(cell, SOUTH)));
            }
        }
        test.expect(Bonds.join(world, first, last) == 12 && Bonds.group(world, first).length == 9
                && group(at(18, 15)) && group(at(22, 17)), "only the chosen grass square bonds in a larger lawn");
        var west = Bonds.nearby(world, x + 19, y + 2.5, z + 16.5, 2);
        var east = Bonds.nearby(world, x + 22, y + 2.5, z + 16.5, 2);
        var all = Bonds.nearby(world, x + 20.5, y + 2.5, z + 16.5, 3);
        var union = new HashSet<>(west);
        union.addAll(east);
        var westEdge = new Bonds.Face(first, BlockPos.offset(first, SOUTH));
        var eastEdge = new Bonds.Face(BlockPos.offset(last, NORTH), last);
        test.expect(west.size() == 8 && east.size() == 8 && west.contains(westEdge) && !west.contains(eastEdge)
                && east.contains(eastEdge) && !east.contains(westEdge)
                && union.equals(expected) && all.size() == 12 && Set.copyOf(all).equals(expected),
            "opposite viewers get independent overlapping sets of real grass joins without duplicates");

        put(last, "air");
        put(last, "Soil_Grass");
        expected.removeIf(face -> face.b() == last);
        var current = Bonds.nearby(world, x + 20.5, y + 2.5, z + 16.5, 3);
        test.expect(group(last) && Bonds.group(world, first).length == 8 && current.size() == 10
                && Set.copyOf(current).equals(expected) && all.size() == 12,
            "replacing a corner with matching grass leaves a notch and does not rewrite an earlier view");
        test.expect(Bonds.release(world, first) == 10
                && Bonds.nearby(world, x + 20.5, y + 2.5, z + 16.5, 3).isEmpty(),
            "releasing the notched patch removes all visible joins");
        for (int dx = 18; dx <= 22; dx++) {
            for (int dz = 14; dz <= 18; dz++) put(at(dx, dz), "air");
        }
    }

    private void replacement() {
        long a = at(11, 7), b = at(12, 7), c = at(13, 7), d = at(14, 7), e = at(15, 7);
        for (long p : new long[]{a, b, c, d, e}) {
            put(p, STONE);
        }
        test.expect(Bonds.join(world, a, e) == 4, "join a five-block span");
        put(c, "air");
        put(c, STONE);
        test.expect(group(b, a) && group(c) && group(d, e),
            "even immediate replacement with the same stone cuts both incident bonds and preserves the ends");
        test.expect(Bonds.join(world, b, d) == 2 && group(c, a, b, d, e), "gluing just the bridge reunites both ends");
        put(c, BRICK);
        test.expect(group(a, b) && group(c) && group(e, d), "a different material cannot inherit the removed block's glue");
        put(c, STONE);
        test.expect(group(c) && Bonds.release(world, b) == 1 && group(d, e) && Bonds.release(world, d) == 1,
            "putting back the original block never revives its old links");
    }

    private void track() {
        for (boolean wide : new boolean[]{false, true}) {
            long track = at(wide ? 12 : 5, 10);
            long support = BlockPos.offset(track, DOWN);
            String id = (wide ? Railways.WIDE_TRACK : Railways.TRACK).get(Rail.STRAIGHT);
            put(support, STONE);
            test.place(BlockPos.x(track), BlockPos.y(track), BlockPos.z(track), id, NORTH);
            test.expect(!Bonds.selectable(world, track) && Bonds.join(world, support, track) == Bonds.INVALID
                && group(support) && is(track, id), "Assembly Glue leaves " + id + " and its support independent");
        }
    }

    private void limits() {
        long first = at(2, 13), last = at(17, 20), edge = at(17, 13);
        long extra = at(18, 13), end = at(18, 14);
        long[] others = new long[127];
        int n = 0;
        for (int dx = 2; dx <= 17; dx++) {
            for (int dz = 13; dz <= 20; dz++) {
                long p = at(dx, dz);
                put(p, STONE);
                if (p != first) {
                    others[n++] = p;
                }
            }
        }
        put(extra, STONE);
        put(end, STONE);
        test.expect(Bonds.join(world, first, BlockPos.offset(first, 128, 0, 0)) == Bonds.TOO_LARGE
            && Bonds.join(world, first, BlockPos.offset(first, 127, 16, 15)) == Bonds.TOO_LARGE
            && group(first) && group(edge), "reject overlong and oversized boxes before reading or gluing a prefix");
        int bonds = 15 * 8 + 16 * 7;
        test.expect(Bonds.join(world, first, last) == bonds && group(first, others),
            "the full sixteen by eight sheet accepts every internal face once");
        test.expect(Bonds.join(world, extra, end) == 1 && Bonds.join(world, first, extra) == 1
            && Bonds.group(world, first).length == 130 && Bonds.linked(world, edge, extra),
            "a seventeen-block selection now joins two groups beyond the former 128-block limit");
        test.expect(Bonds.release(world, first) == bonds + 2 && group(end),
            "the larger assembly releases together without adding a second side seam");
    }

    /** A 16 by 16 by 8 solid load above the small fixtures. Spread the placement across ticks. */
    private long corner() {
        return BlockPos.pack(x + 2, y + 6, z + 1);
    }

    private void layer(int level, String material) {
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                long pos = BlockPos.offset(corner(), dx, level, dz);
                if (!is(pos, material)) put(pos, material);
            }
        }
    }

    private static final int FULL_FACES = 2 * 15 * 16 * 8 + 7 * 16 * 16;

    private void capacity() {
        long first = corner(), last = BlockPos.offset(first, 15, 7, 15);
        long edge = BlockPos.offset(first, 15, 0, 0), extra = BlockPos.offset(edge, EAST), end = BlockPos.offset(extra, SOUTH);
        if (!is(extra, STONE)) put(extra, STONE);
        if (!is(end, STONE)) put(end, STONE);
        test.expect(Bonds.join(world, last, first) == FULL_FACES && Bonds.group(world, first).length == 2048
            && Bonds.join(world, first, last) == 0, "glue all 2,048 blocks and each of 5,632 seams exactly once");
        test.expect(Bonds.join(world, extra, end) == 1 && Bonds.join(world, edge, extra) == Bonds.TOO_LARGE
            && Bonds.group(world, first).length == 2048 && group(extra, end) && !Bonds.linked(world, edge, extra),
            "a short bridge cannot merge two groups past the 2,048-block limit");
        test.expect(Bonds.release(world, end) == 1 && Bonds.linked(world, first, BlockPos.offset(first, UP)),
            "the refused merge leaves both loads independently releasable");
        put(extra, "air");
        put(end, "air");
        var saved = reload(ChunkStore.REGISTRY.getData().getResourceType("KineticBonds"), first, BlockPos.offset(first, EAST));
        test.expect(saved != null && saved.has(last, BlockPos.offset(last, WEST)) && saved.has(last, BlockPos.offset(last, DOWN)),
            "the registered world save keeps the far corner of a full load");
    }

    private void unpack() {
        var cargo = Bonds.group(world, corner());
        var pairs = Bonds.capture(world, cargo);
        test.expect(cargo.length == 2048 && pairs.length == FULL_FACES * 2
            && Bonds.release(world, cargo, pairs) == FULL_FACES && group(corner())
            && Bonds.restore(world, cargo, pairs) == FULL_FACES,
            "full-load capture, atomic pickup and restoration preserve every part index");
        test.expect(Bonds.release(world, corner()) == FULL_FACES, "release the restored load as one assembly");
    }

    private void prepareVisitor() {
        for (int dx = 20; dx <= 23; dx++) {
            for (int dz = 6; dz <= 8; dz++) {
                test.place(x + dx, y, z + dz, STONE, UP);
            }
        }
        // The far click would form a legal continuous selection if the reach check were skipped.
        for (int dx = 13; dx <= 20; dx++) {
            put(at(dx, 3), BASALT);
        }
        put(at(21, 3), STONE);
        put(at(22, 3), PLANKS);
        put(BlockPos.offset(at(22, 3), UP), BRICK);
    }

    /** Exercise the same selection handler as a player using the glue on a block. */
    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var before = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        long remote = at(13, 3), first = at(21, 3), middle = at(22, 3), last = BlockPos.offset(middle, UP);
        String marker = "Kinetic_Blueprint_Outline " + (x + 22.5) + " " + (y + 2.5) + " " + (z + 3.5);
        int seen = visitor.particles().size();
        visitor.stand(x + 21.5, y + 1, z + 7.5);
        try {
            test.expect(CabinGlue.use(world, ref, remote, false) == Bonds.INVALID && !CabinGlue.selected(world, ref, remote),
                "a distant first corner cannot begin a selection");
            test.expect(CabinGlue.use(world, ref, first, false) == 0 && CabinGlue.selected(world, ref, first)
                && CabinGlue.use(world, ref, first, false) == 0 && !CabinGlue.selected(world, ref, first) && group(first),
                "clicking the same Assembly Glue corner twice cancels without applying glue");
            test.expect(CabinGlue.use(world, ref, first, false) == 0, "select the old first corner");
            put(first, "air");
            put(first, STONE);
            test.expect(CabinGlue.use(world, ref, last, false) < 0 && !CabinGlue.selected(world, ref, first) && group(first),
                "a first corner replaced with identical stone cancels the selection before joining");
            test.expect(CabinGlue.use(world, ref, first, false) == 0 && CabinGlue.use(world, ref, remote, false) == Bonds.INVALID
                && CabinGlue.selected(world, ref, first) && group(first) && group(remote),
                "an out-of-reach second click preserves the first corner for another try");
            test.expect(CabinGlue.use(world, ref, last, false) == 2 && !CabinGlue.selected(world, ref, first)
                && group(middle, first, last) && group(at(20, 3)),
                "the second reachable click joins exactly the three selected blocks");
            test.expect(Inspector.inspect(world, x + 22, y + 2, z + 3).stream()
                .anyMatch(line -> line.contains("Assembly Glue") && line.contains("3 blocks")),
                "the Probe shows the size of the glued selection on any member");
            test.expect(CabinGlue.use(world, ref, last, false) == 0 && CabinGlue.use(world, ref, first, false) == 0
                && !CabinGlue.selected(world, ref, last) && group(first, middle, last),
                "selecting the same blocks in reverse adds no extra bonds");
            test.expect(CabinGlue.use(world, ref, middle, true) == 2 && group(first) && group(middle) && group(last)
                && is(first, STONE) && is(middle, PLANKS) && is(last, BRICK),
                "crouching with Assembly Glue releases the whole selection and keeps all three blocks");
        } finally {
            visitor.stand(before.x, before.y, before.z);
            BooleanSupplier outlined = () -> visitor.particles().stream().skip(seen).anyMatch(marker::equals);
            test.when(outlined, 20, () -> {
                test.expect(outlined.getAsBoolean(),
                    "the visitor sees the middle block outlined after gluing the two corners");
                then.run();
            });
        }
    }
}
