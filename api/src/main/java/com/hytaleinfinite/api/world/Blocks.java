package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.ConnectedBlocksUtil;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.builtin.RoofConnectedBlockRuleSet;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.builtin.StairLikeConnectedBlockRuleSet;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.ObjLongConsumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Reading and changing blocks through chunk sections, which is how the server stores them. Every
 * method returns null (or does nothing) when the block's chunk isn't loaded. Call these on the
 * world's thread.
 */
public final class Blocks {
    /** The state every block starts in. */
    public static final String DEFAULT_STATE = "default";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final List<ObjLongConsumer<World>> REPLACED = new CopyOnWriteArrayList<>();

    private static final List<java.util.function.Predicate<String>> JOINING = new CopyOnWriteArrayList<>();

    private Blocks() {}

    /** Opt in plain structural blocks that should reshape after printer and tool edits. */
    public static void registerJoining(java.util.function.Predicate<String> applies) {
        JOINING.add(applies);
    }

    /**
     * Observe a player break or a replacement of an occupied cell by this class's place methods.
     * The listener receives the world and packed position. State changes and atomic moves have
     * separate lifecycles so a listener can retain attachments across those changes.
     */
    public static void onReplaced(@Nonnull ObjLongConsumer<World> listener) {
        REPLACED.add(listener);
    }

    static void replaced(World world, long pos) {
        for (var listener : REPLACED) {
            try {
                listener.accept(world, pos);
            } catch (RuntimeException e) {
                LOGGER.atWarning().withCause(e).log("A block replacement listener failed in world %s", world.getName());
            }
        }
    }

    @Nullable
    public static Ref<ChunkStore> sectionRef(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> ref = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
        return ref != null && ref.isValid() ? ref : null;
    }

    @Nullable
    public static BlockSection section(@Nonnull World world, int x, int y, int z) {
        Ref<ChunkStore> ref = sectionRef(world, x, y, z);
        return ref == null ? null : world.getChunkStore().getStore().getComponent(ref, BlockSection.getComponentType());
    }

    @Nullable
    public static BlockType type(@Nonnull World world, int x, int y, int z) {
        BlockSection section = section(world, x, y, z);
        return section == null ? null : BlockType.getAssetMap().getAsset(section.get(x, y, z));
    }

    @Nonnull
    public static RotationTuple rotation(@Nonnull World world, int x, int y, int z) {
        BlockSection section = section(world, x, y, z);
        return section == null ? RotationTuple.NONE : section.getRotation(x, y, z);
    }

    /**
     * Where the block filling x, y, z has its place, packed (see {@link BlockPos}): a block bigger
     * than one block space, as a large chest is, keeps its data at just one of those it fills. So
     * does a machine built from parts (see {@link com.hytaleinfinite.api.assembly.Assembly}): each
     * of them counts as the machine.
     */
    public static long base(@Nonnull World world, int x, int y, int z) {
        return Assemblies.base(world, origin(world, x, y, z));
    }

    /** As {@link #base}; but for a part that's built into a machine, where the part itself has its place. */
    public static long origin(@Nonnull World world, int x, int y, int z) {
        BlockSection section = section(world, x, y, z);
        int filler = section == null ? FillerBlockUtil.NO_FILLER : section.getFiller(x, y, z);
        if (filler == FillerBlockUtil.NO_FILLER) {
            return BlockPos.pack(x, y, z);
        }
        return BlockPos.pack(x - FillerBlockUtil.unpackX(filler), y - FillerBlockUtil.unpackY(filler), z - FillerBlockUtil.unpackZ(filler));
    }

    /**
     * Every block space filled by the block that has its place at x, y, z, packed; that one first.
     * Those of a machine built from parts are filled by its parts too.
     */
    @Nonnull
    public static long[] spaces(@Nonnull World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        long[] parts = Assemblies.parts(world, pos);
        BlockBoundingBoxes boxes = protruding(world, pos);
        if (boxes == null && parts.length == 0) {
            return new long[] {pos};
        }
        LongLinkedOpenHashSet spaces = new LongLinkedOpenHashSet();
        addSpaces(world, pos, boxes, spaces);
        for (long part : parts) {
            addSpaces(world, part, protruding(world, part), spaces);
        }
        return spaces.toLongArray();
    }

    /** The spaces a block at this position would fill as the given type, turned the way it stands. */
    @Nonnull
    public static long[] spaces(@Nonnull World world, long pos, @Nullable BlockType as) {
        LongLinkedOpenHashSet spaces = new LongLinkedOpenHashSet();
        addSpaces(world, pos, protruding(as), spaces);
        return spaces.toLongArray();
    }

    /** The boxes of a block that fills more than its own block space; null if it doesn't. */
    @Nullable
    private static BlockBoundingBoxes protruding(World world, long pos) {
        return protruding(type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
    }

    @Nullable
    private static BlockBoundingBoxes protruding(@Nullable BlockType type) {
        BlockBoundingBoxes boxes = type == null ? null : BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        return boxes == null || !boxes.protrudesUnitBox() ? null : boxes;
    }

    private static void addSpaces(World world, long pos, @Nullable BlockBoundingBoxes boxes, LongLinkedOpenHashSet spaces) {
        spaces.add(pos);
        if (boxes != null) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            FillerBlockUtil.forEachFillerBlock(
                boxes.get(rotation(world, x, y, z).index()), (dx, dy, dz) -> spaces.add(BlockPos.pack(x + dx, y + dy, z + dz)));
        }
    }

    /**
     * What a block fills of its space, as boxes measured from the space's corner: none for a clear
     * block, one from 0 to 1 each way for a full one. A space that's part of a bigger block gives
     * the part of it there, which may reach out of the space.
     */
    @Nonnull
    public static Box[] boxes(@Nonnull World world, int x, int y, int z) {
        BlockType type = type(world, x, y, z);
        if (type == null || type.getMaterial() == BlockMaterial.Empty || type.getId().equals(BlockType.EMPTY_KEY)) {
            return new Box[0];
        }
        BlockBoundingBoxes boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null) {
            return new Box[] {new Box(Box.UNIT)};
        }
        // Collision follows the individual part, even if its ports resolve to a shared controller.
        long base = origin(world, x, y, z);
        int bx = BlockPos.x(base);
        int by = BlockPos.y(base);
        int bz = BlockPos.z(base);
        BlockBoundingBoxes.RotatedVariantBoxes turned = boxes.get(rotation(world, bx, by, bz).index());
        Box[] all = turned.hasDetailBoxes() ? turned.getDetailBoxes() : new Box[] {turned.getBoundingBox()};
        Box[] here = new Box[all.length];
        for (int i = 0; i < all.length; i++) {
            here[i] = new Box(all[i]).offset(bx - x, by - y, bz - z);
        }
        return here;
    }

    /** A walk-through part still belongs to its machine until the player takes the machine apart. */
    public static boolean reservedPart(@Nullable BlockType type) {
        return type != null && type.getMaterial() == BlockMaterial.Empty && !type.getId().equals(BlockType.EMPTY_KEY)
            && AssemblyPart.of(type) != null;
    }

    /** Whether the space is available for placement or block motion, with or without fluid. False for null. */
    public static boolean isClear(@Nullable BlockType type) {
        return type != null && (type.getId().equals(BlockType.EMPTY_KEY)
            || type.getMaterial() == BlockMaterial.Empty && !reservedPart(type));
    }

    /** The block's model-space vector turned the way the block is placed. */
    @Nonnull
    public static Vector3i rotate(@Nonnull RotationTuple rotation, int x, int y, int z) {
        Vector3i v = new Vector3i(x, y, z);
        rotation.applyRotationTo(v);
        return v;
    }

    /**
     * The component of this type that the block type declares in its block entity (the values
     * from its JSON), looking through states to the block they belong to. Null if it has none.
     */
    @Nullable
    public static <T extends Component<ChunkStore>> T template(@Nullable BlockType type, @Nullable ComponentType<ChunkStore, T> componentType) {
        if (type == null || componentType == null) {
            return null;
        }
        T found = fromHolder(type.getBlockEntity(), componentType);
        if (found == null && type.isState()) {
            BlockType base = type.getBlockForState(DEFAULT_STATE);
            if (base != null && base != type) {
                found = fromHolder(base.getBlockEntity(), componentType);
            }
        }
        return found;
    }

    @Nullable
    private static <T extends Component<ChunkStore>> T fromHolder(@Nullable Holder<ChunkStore> holder, ComponentType<ChunkStore, T> componentType) {
        return holder == null ? null : holder.getComponent(componentType);
    }

    /** The block type that a state belongs to; any other block type as it is. */
    @Nullable
    public static BlockType withoutState(@Nullable BlockType type) {
        if (type == null || !type.isState()) {
            return type;
        }
        BlockType base = type.getBlockForState(DEFAULT_STATE);
        return base == null ? type : base;
    }

    /** The ordinary building block paid for a connected shape. A hollow roof over an open
     * span is a separate block asset, but it names the same billable roof in its drop. */
    @Nullable
    public static BlockType buildingBase(@Nullable BlockType type) {
        var base = withoutState(type);
        if (base == null || !(base.getConnectedBlockRuleSet() instanceof RoofConnectedBlockRuleSet)
            || !base.getId().endsWith("_Hollow") || !BlockMotion.buildingShape(base)) return base;
        var gathering = base.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        String item = breaking == null ? null : breaking.getItemId();
        if (item == null || !base.getId().equals(item + "_Hollow")) return base;
        var regular = BlockType.getAssetMap().getAsset(item);
        return regular != null && regular.getConnectedBlockRuleSet() instanceof RoofConnectedBlockRuleSet
            && BlockMotion.buildingShape(regular) ? regular : base;
    }

    /** The first rotation that turns a model's +Y toward the given face. */
    public static int rotationFacing(@Nonnull Direction direction) {
        for (RotationTuple rotation : RotationTuple.VALUES) {
            if (Direction.of(rotate(rotation, 0, 1, 0)) == direction) {
                return rotation.index();
            }
        }
        return RotationTuple.NONE_INDEX;
    }

    /**
     * Puts a block (or "air") with its model's +Y toward {@code facing}. The chunk must be loaded.
     * Returns whether it was placed.
     */
    public static boolean place(@Nonnull World world, int x, int y, int z, @Nonnull String id, @Nonnull Direction facing) {
        return place(world, x, y, z, id, facing, SetBlockSettings.NONE);
    }

    /**
     * As {@link #place}; but if a bigger block fills the space (see {@link #origin}), that's left
     * as it is everywhere else.
     */
    public static boolean placeOver(@Nonnull World world, int x, int y, int z, @Nonnull String id, @Nonnull Direction facing) {
        return place(world, x, y, z, id, facing, SetBlockSettings.NO_BREAK_FILLER);
    }

    /** As {@link #place}; but turned this way. */
    public static boolean place(@Nonnull World world, int x, int y, int z, @Nonnull String id, @Nonnull RotationTuple rotation) {
        return place(world, x, y, z, id, rotation.index(), SetBlockSettings.NONE);
    }

    /** Turn a single-cell block in place. Keep its exact state, inventory, and component references.
     * Callers must check machine-specific clearance and refresh connections after the turn. */
    public static boolean reorient(@Nonnull World world, int x, int y, int z, @Nonnull RotationTuple rotation) {
        if (!world.isInThread() || base(world, x, y, z) != BlockPos.pack(x, y, z)) return false;
        var ref = sectionRef(world, x, y, z);
        BlockSection section = ref == null ? null
            : world.getChunkStore().getStore().getComponent(ref, BlockSection.getComponentType());
        if (section == null || rotation.equals(section.getRotation(x, y, z))) return false;
        int id = section.get(x, y, z);
        var type = BlockType.getAssetMap().getAsset(id);
        if (type == null || type.isUnknown() || id == BlockType.EMPTY_ID || reservedPart(type)) return false;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null || boxes.protrudesUnitBox()) return false;
        int flags = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
            | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER | SetBlockSettings.NO_UPDATE_STATE;
        return BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z, id, type,
            rotation.index(), FillerBlockUtil.NO_FILLER, flags);
    }

    private static boolean place(World world, int x, int y, int z, String id, Direction facing, int settings) {
        return place(world, x, y, z, id, rotationFacing(facing), settings);
    }

    private static boolean place(World world, int x, int y, int z, String id, int rotation, int settings) {
        Ref<ChunkStore> section = sectionRef(world, x, y, z);
        if (section == null) {
            return false;
        }
        BlockType type;
        int blockId;
        if ("air".equalsIgnoreCase(id) || BlockType.EMPTY_KEY.equals(id)) {
            type = BlockType.EMPTY;
            blockId = BlockType.EMPTY_ID;
        } else {
            type = BlockType.getAssetMap().getAsset(id);
            if (type == null) {
                return false;
            }
            blockId = BlockType.getAssetMap().getIndex(id);
        }
        BlockSection before = world.getChunkStore().getStore().getComponent(section, BlockSection.getComponentType());
        int previous = before == null ? BlockType.EMPTY_ID : before.get(x, y, z);
        boolean occupied = previous != BlockType.EMPTY_ID;
        boolean changed = BlockOperations.setBlock(
            world.getChunkStore(), section, x, y, z, blockId, type, rotation, FillerBlockUtil.NO_FILLER, settings);
        if (changed && occupied) {
            replaced(world, BlockPos.pack(x, y, z));
        }
        if (changed) refreshJoins(world, x, y, z, occupied ? BlockType.getAssetMap().getAsset(previous) : null, type);
        return changed;
    }

    /** Re-evaluate simple connected building shapes after a committed edit. Bulk edits must wait
     * until all cells passed verification, so a new corner cannot invalidate an adjacent write. */
    public static void refreshJoins(World world, int x, int y, int z, @Nullable BlockType old, @Nullable BlockType placed) {
        if (!shaped(placed) && !shaped(old)) return;
        refreshJoin(world, x, y, z);
        for (var side : Direction.ALL) refreshJoin(world, x + side.dx, y + side.dy, z + side.dz);
    }

    /** The orientation of a simple junction is selected by its neighbors. */
    public static boolean joining(@Nullable BlockType block) {
        return shaped(block) && !(block.getConnectedBlockRuleSet() instanceof StairLikeConnectedBlockRuleSet);
    }

    private static boolean shaped(@Nullable BlockType block) {
        if (block == null || block.getConnectedBlockRuleSet() == null || !BlockMotion.buildingShape(block)) return false;
        String id = withoutState(block).getId();
        for (var matcher : JOINING) if (matcher.test(id)) return true;
        return false;
    }

    private static void refreshJoin(World world, int x, int y, int z) {
        var ref = sectionRef(world, x, y, z);
        if (ref == null) return;
        var chunk = world.getChunkStore();
        var section = chunk.getStore().getComponent(ref, BlockSection.getComponentType());
        if (section == null) return;
        var block = BlockType.getAssetMap().getAsset(section.get(x, y, z));
        if (!shaped(block)) return;
        var rotation = section.getRotation(x, y, z);
        var up = Direction.of(rotate(rotation, 0, 1, 0));
        if (up != Direction.UP && !(up == Direction.DOWN && block.getConnectedBlockRuleSet() instanceof StairLikeConnectedBlockRuleSet))
            return;
        int turn = rotation.index();
        var join = ConnectedBlocksUtil.getDesiredConnectedBlockType(chunk, new Vector3i(x, y, z), block, turn,
            new Vector3i(0, 1, 0), false).orElse(null);
        if (join == null || turn == join.rotationIndex() && block.getId().equals(join.blockTypeKey())) return;
        var shape = BlockType.getAssetMap().getAsset(join.blockTypeKey());
        if (shape == null || buildingBase(block) != buildingBase(shape)) return;
        int flags = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
            | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
            | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
            | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;
        BlockOperations.setBlock(chunk, ref, x, y, z, BlockType.getAssetMap().getIndex(shape.getId()), shape,
            join.rotationIndex(), FillerBlockUtil.NO_FILLER, flags);
    }

    /**
     * Sends the block to players again as it is: for one whose game shows something else there, as
     * after a placement the server moved or refused.
     */
    public static void resend(@Nonnull World world, int x, int y, int z) {
        BlockSection section = section(world, x, y, z);
        if (section != null) {
            section.invalidateBlock(x, y, z);
        }
    }

    /** The block's current state, or {@link #DEFAULT_STATE}. */
    @Nonnull
    public static String state(@Nonnull World world, int x, int y, int z) {
        BlockType type = type(world, x, y, z);
        if (type == null || !type.isState()) {
            return DEFAULT_STATE;
        }
        String name = Objects.requireNonNullElse(type.getCurrentInteractionState(), DEFAULT_STATE);
        int split = name.indexOf(FINISH);
        if (split < 0) return name;
        String operation = name.substring(0, split);
        return operation.equals("Default") ? DEFAULT_STATE : operation;
    }

    private static final String FINISH = "_Finish_";

    /** Cosmetic suffix shared across the operating states of a paintable block. */
    public static String finish(World world, int x, int y, int z) {
        var type = type(world, x, y, z);
        String name = type == null ? null : type.getCurrentInteractionState();
        int split = name == null ? -1 : name.indexOf(FINISH);
        return split < 0 ? "" : name.substring(split + FINISH.length());
    }

    public static String finished(String state, String finish) {
        if (finish.isEmpty()) return state;
        return (DEFAULT_STATE.equals(state) ? "Default" : state) + FINISH + finish;
    }

    public static boolean setFinish(World world, int x, int y, int z, String finish) {
        return changeState(world, x, y, z, finished(state(world, x, y, z), finish));
    }

    /**
     * Switches the block's state (and with it its model, texture or animation). No-op if it's
     * already in it. Returns false if it has no such state.
     */
    public static boolean setState(@Nonnull World world, int x, int y, int z, @Nonnull String state) {
        if (state.equals(state(world, x, y, z))) {
            return true;
        }
        return changeState(world, x, y, z, finished(state, finish(world, x, y, z)));
    }

    /**
     * As {@link #setState}, for a state that reaches into spaces where something else may stand. That
     * stays where it is, and the block fills only the spaces that are empty or already its own.
     */
    public static boolean fitState(@Nonnull World world, int x, int y, int z, @Nonnull String state) {
        var ref = sectionRef(world, x, y, z);
        var section = section(world, x, y, z);
        var type = type(world, x, y, z);
        var next = variant(type, state);
        if (ref == null || section == null || next == null) return false;
        long pos = BlockPos.pack(x, y, z);
        int id = BlockType.getAssetMap().getIndex(next.getId());
        int rotation = section.getRotationIndex(x, y, z);
        // The settings of the game's own state changes. Extra spaces are filled one at a time below.
        int flags = SetBlockSettings.NO_UPDATE_STATE | SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.FORCE_CHANGED
            | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS | SetBlockSettings.NO_SET_FILLER;
        BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z, id, next, rotation, FillerBlockUtil.NO_FILLER, flags);
        for (long space : spaces(world, pos, next)) {
            int sx = BlockPos.x(space), sy = BlockPos.y(space), sz = BlockPos.z(space);
            var there = space == pos ? null : sectionRef(world, sx, sy, sz);
            if (there == null || type(world, sx, sy, sz) != BlockType.EMPTY) continue;
            BlockOperations.setBlock(world.getChunkStore(), there, sx, sy, sz, id, next, rotation,
                FillerBlockUtil.pack(sx - x, sy - y, sz - z), flags | SetBlockSettings.NO_BREAK_FILLER);
        }
        return true;
    }

    /** Looks up an appearance without changing the world. Returns null for an undeclared state. */
    @Nullable
    public static BlockType variant(@Nullable BlockType type, @Nonnull String state) {
        BlockType owner = stateOwner(type, state);
        return owner == null ? null : owner.getBlockForState(state);
    }

    // Server-selected visual variants only repeat their own name in the client catalogue.
    // Never borrow transitions from an unrelated block or override explicit local transitions.
    @Nullable
    private static BlockType stateOwner(@Nullable BlockType type, String state) {
        if (type == null) return null;
        if (type.getBlockForState(state) != null) return type;
        if (!type.isState() || type.getState() == null) return null;
        String current = type.getCurrentInteractionState();
        var names = type.getState().getStateNames();
        if (current == null || names == null || !names.contains(current)
                || names.size() != (names.contains(DEFAULT_STATE) ? 2 : 1) || type.getBlockForState(current) != type) return null;
        BlockType base = withoutState(type);
        return base != type && base.getBlockForState(current) == type && base.getBlockForState(state) != null
            ? base : null;
    }

    private static boolean changeState(World world, int x, int y, int z, String state) {
        Ref<ChunkStore> ref = sectionRef(world, x, y, z);
        BlockType type = stateOwner(type(world, x, y, z), state);
        if (ref == null || type == null) {
            return false;
        }
        BlockOperations.setBlockInteractionState(world.getChunkStore(), ref, x, y, z, type, state, true);
        return true;
    }
}
