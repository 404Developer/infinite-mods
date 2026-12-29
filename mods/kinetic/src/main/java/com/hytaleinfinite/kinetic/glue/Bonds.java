package com.hytaleinfinite.kinetic.glue;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.BondGraph.Cell;
import com.hytaleinfinite.kinetic.motion.MotionSettings;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

/** Saved face bonds between ordinary blocks. Each world owns its graph, independent of loaded chunks. */
public final class Bonds implements Resource<ChunkStore> {
    public static final String ID = "KineticBonds";
    public static final int MAX_SIDE = 128;
    public static final int MAX_BLOCKS = 2048;
    /** Include air in the scan budget so a hollow selection cannot cost millions of world reads. */
    public static final int MAX_VOLUME = MAX_SIDE * 16 * 16;
    public static final int VIEW_RANGE = 24;
    public static final int INVALID = -1;
    public static final int TOO_LARGE = -2;
    public static final int UNLOADED = -3;
    public static final int DISCONNECTED = -4;

    public static final BuilderCodec<Bonds> CODEC = BuilderCodec.builder(Bonds.class, Bonds::new)
        .documentation("Faces held together by assembly glue in this world.")
        .append(new KeyedCodec<>("Faces", Codec.STRING_ARRAY), (b, rows) -> b.graph.load(rows), b -> b.graph.save())
        .documentation("Packed position, bonded faces and stable block identifier at each end.").add()
        .build();

    private static final Set<String> DRIVE_PARTS = Set.of(LinearMotion.HEAD, LinearMotion.STICKY_HEAD,
        LinearMotion.ROD, LinearMotion.ROPE, LinearMotion.HOOK);
    private static ResourceType<ChunkStore, Bonds> type;
    private final BondGraph graph = new BondGraph();

    public static void setup(KineticPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(Bonds.class, ID, CODEC);
        BlockMotion.registerLoadCheck(new BlockMotion.LoadCheck() {
            @Override public boolean includes(World world, long pos) {
                return partOfLoad(world, pos);
            }

            @Override public boolean intersects(World world, BlockMotion.LoadArea area) {
                Bonds bonds = of(world);
                return bonds == null || bonds.graph.intersects(area) || KineticNetworks.of(world).intersectsLoad(area)
                    || Bearings.swinging(world, area) || GantryDisplays.intersectsLoad(world, area);
            }
        });
    }

    /** Unlike a glue selection this check also applies to fillers and other non-selectable cells. */
    private static boolean partOfLoad(World world, long pos) {
        Bonds bonds = of(world);
        if (bonds == null || bonds.graph.attached(pos)) return true;
        var network = KineticNetworks.of(world);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        // A rotor's swept area excludes the cells occupied by its own sails.
        return network.isCarried(x, y, z) || network.carrying(x, y, z) != null || network.isSwept(x, y, z)
            || Bearings.swinging(world, pos) || GantryDisplays.hidden(world, pos)
            || GantryDisplays.sceneryMoving(world, pos) || GantryDisplays.mounted(world, pos);
    }

    public static void start() {
        WorldTicks.register(world -> {
            Bonds bonds = of(world);
            if (bonds != null) bonds.graph.sweep(view(world));
        });
    }

    @Nullable
    @SuppressWarnings("deprecation") // Chunk-store iteration is not a safe time to change a saved resource.
    private static Bonds of(World world) {
        if (world == null || type == null || !world.isInThread() || world.getChunkStore() == null) return null;
        var store = world.getChunkStore().getStore();
        return store == null || store.isShutdown() || store.isProcessing() ? null : store.getResource(type);
    }

    private static BondGraph.View view(World world) {
        return new LoadedView(world);
    }

    /** A section is reused only within one synchronous graph operation. No chunk is requested or retained. */
    private static final class LoadedView implements BondGraph.View {
        private final World world;
        private long key;
        private Ref<ChunkStore> ref;
        private BlockSection section;

        LoadedView(World world) {
            this.world = world;
        }

        /** State changes keep the original material. A filler or unknown block cannot stand in for an owner. */
        @Override @Nullable
        public Cell read(long pos, boolean editing) {
            return read(pos, editing, false);
        }

        @Nullable
        private Cell read(long pos, boolean editing, boolean track) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (y < 0) return Cell.INVALID_CELL;
            int cx = ChunkUtil.chunkCoordinate(x), cy = ChunkUtil.chunkCoordinate(y), cz = ChunkUtil.chunkCoordinate(z);
            long next = BlockPos.pack(cx, cy, cz);
            if (ref == null || key != next || !ref.isValid()) {
                if (!world.getChunkStore().canContainSection(cx, cy, cz)) return null;
                ref = Blocks.sectionRef(world, x, y, z);
                if (ref == null) return null;
                key = next;
                section = world.getChunkStore().getStore().getComponent(ref, BlockSection.getComponentType());
            }
            if (section == null) return null;
            int index = ChunkUtil.indexBlock(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
            if (section.getFiller(index) != FillerBlockUtil.NO_FILLER) return Cell.INVALID_CELL;
            int asset = section.get(index);
            if (asset == BlockType.EMPTY_ID) return Cell.AIR;
            BlockType block = BlockType.getAssetMap().getAsset(asset);
            if (block == null || block.isUnknown()) return Cell.INVALID_CELL;
            BlockType base = Blocks.withoutState(block);
            if (base == null || Blocks.isClear(base) && !BlockMotion.fixture(block)) return Cell.INVALID_CELL;
            String id = base.getId();
            if (editing) {
                String state = block.isState() ? block.getCurrentInteractionState() : null;
                if (!track && (Railways.TRACK.contains(id) || Railways.STANDARD_TRACK.contains(id)
                        || Railways.WIDE_TRACK.contains(id)) || DRIVE_PARTS.contains(id)
                        || state != null && state.startsWith("Sliding") && !GantryDisplays.mounted(world, pos)
                        || Bearings.swinging(world, pos) || GantryDisplays.hidden(world, pos)
                        || GantryDisplays.sceneryMoving(world, pos)
                        || KineticNetworks.of(world).isSwept(x, y, z)) {
                    return new Cell(id, false);
                }
                var health = world.getChunkStore().getStore().getComponent(ref,
                    BlockHealthModule.get().getBlockHealthSectionComponentType());
                if (health != null && health.isFragile(index)) return new Cell(id, false);
            }
            return new Cell(id, true);
        }
    }

    /** An automatic installation or recovery needs a site free of bonds and moving loads. */
    public static boolean detached(World world, long pos) {
        return detached(world, pos, false);
    }

    /** A rail is never a glue selection. Check its health, motion and every bond anyway
     * before returning it as stock, without making it selectable by a player or a mover. */
    public static boolean detachedTrack(World world, long pos) {
        return Rail.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null && detached(world, pos, true);
    }

    private static boolean detached(World world, long pos, boolean track) {
        if (GantryDisplays.mounted(world, pos)) return false;
        if (Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == BlockType.EMPTY)
            return !Bearings.swinging(world, pos) && !GantryDisplays.hidden(world, pos)
                && !GantryDisplays.sceneryMoving(world, pos);
        if (of(world) == null) return false;
        Cell cell = new LoadedView(world).read(pos, true, track);
        if (cell == null || !cell.selectable()) return false;
        for (var face : Direction.ALL) if (linked(world, pos, BlockPos.offset(pos, face))) return false;
        return true;
    }

    public static boolean selectable(World world, long pos) {
        if (of(world) == null) return false;
        Cell cell = view(world).read(pos, true);
        return cell != null && cell.selectable();
    }

    public static boolean linked(World world, long a, long b) {
        Bonds bonds = of(world);
        return bonds != null && bonds.graph.linked(view(world), a, b);
    }

    /** Both endpoints are packed block positions. From a to b is always east, up or south. */
    public record Face(long a, long b) {}

    /** Loaded, intact faces whose centers are within the viewer's radius, capped at VIEW_RANGE. */
    public static List<Face> nearby(World world, double x, double y, double z, int radius) {
        Bonds bonds = of(world);
        return bonds == null ? List.of() : bonds.graph.nearby(view(world), x, y, z, radius);
    }

    /** The start is always first. Movers must validate the full result, including any sleeping members. */
    public static long[] group(World world, long start) {
        Bonds bonds = of(world);
        return bonds == null ? new long[] {start} : bonds.graph.group(view(world), start);
    }

    /** Join every touching pair inside the inclusive selection. The result counts newly bonded faces. */
    public static int join(World world, long first, long second) {
        Bonds bonds = of(world);
        return bonds == null ? INVALID : bonds.graph.join(view(world), first, second);
    }

    public static int release(World world, long start) {
        Bonds bonds = of(world);
        return bonds == null ? INVALID : bonds.graph.release(view(world), start);
    }

    /** Detach only an unchanged vehicle manifest. Any omitted or extra face leaves the graph intact. */
    public static int release(World world, long[] positions, int[] pairs) {
        Bonds bonds = of(world);
        return bonds == null ? INVALID : bonds.graph.release(view(world), positions, pairs);
    }

    /** Submit the entire source to target mapping once, immediately after a successful block move. */
    public static void relocate(World world, long[] from, long[] to) {
        MotionSettings.relocate(world, from, to);
        Bonds bonds = of(world);
        if (bonds != null) bonds.graph.relocate(view(world), from, to);
    }

    /** An elevator swapped a paid block and its temporary carrier at the same location. */
    public static void rebind(World world, long pos) {
        Bonds bonds = of(world);
        if (bonds != null) bonds.graph.rebind(view(world), pos);
    }

    /** The ordered positions are the same part order used by the vehicle's saved manifest. */
    public static int[] capture(World world, long[] positions) {
        Bonds bonds = of(world);
        return bonds == null ? new int[0] : bonds.graph.capture(view(world), positions);
    }

    /** Restore after the complete vehicle has been placed. A bad pair rejects the whole set. */
    public static int restore(World world, long[] positions, int[] pairs) {
        Bonds bonds = of(world);
        return bonds == null ? INVALID : bonds.graph.restore(view(world), positions, pairs);
    }

    /** Remove faces before a new block of the very same type can inherit them. */
    public static void replaced(World world, long pos) {
        Bonds bonds = of(world);
        if (bonds != null) bonds.graph.forget(pos);
    }

    /** An independent snapshot for save checks that need to inspect raw faces without loading chunks. */
    public static Bonds snapshot(World world) {
        Bonds bonds = of(world);
        return bonds == null ? new Bonds() : bonds.clone();
    }

    public boolean has(long first, long second) {
        return graph.has(first, second);
    }

    @Override
    public Bonds clone() {
        Bonds copy = new Bonds();
        copy.graph.copyFrom(graph);
        return copy;
    }
}
