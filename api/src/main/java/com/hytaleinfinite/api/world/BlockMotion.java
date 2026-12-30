package com.hytaleinfinite.api.world;

import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
import com.hypixel.hytale.builtin.randomtick.procedures.SpreadToProcedure;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RequiredBlockFaceSupport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.connectedblocks.builtin.StairLikeConnectedBlockRuleSet;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.WireFaces;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.LongUnaryOperator;
import java.util.function.LongPredicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Moves single-cell building blocks together on the world thread. All positions use
 * {@link BlockPos}. The caller chooses the assembly, checks its path and handles any moving
 * mechanism. This class checks every source and landing space before writing any of them.
 */
public final class BlockMotion {
    /** An upper bound on work per operation. A particular machine may carry fewer blocks. */
    public static final int MAX_BLOCKS = 2048;

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;
    private static final Block AIR = new Block(BlockType.EMPTY_ID, BlockType.EMPTY, RotationTuple.NONE);
    private static final Map<String, MobileStorage> STORAGES = Registrations.table();
    private static final Map<String, Capture> FITTINGS = Registrations.table();
    private static final Map<String, Capture> PUSHED = Registrations.table();
    private static final Set<String> MOUNTED_FITTINGS = Registrations.names();
    private static final Set<String> FLOOR_FITTINGS = Registrations.names();
    private static final Set<String> FURNITURE = new HashSet<>();
    private static final Set<String> CULTIVATED = new HashSet<>();
    private static final Set<String> PLANTS = new HashSet<>();
    private static final Set<String> REBUILDABLE = Registrations.names();
    private static final Set<String> SHAPES = Set.of("Block", "Corner", "T", "Cross", "Topper", "Post", "End", "Foot",
        "Corner_Left", "Corner_Right", "Inverted_Corner_Left", "Inverted_Corner_Right");
    private static final Map<String, Set<String>> FINISHED_SHAPES = new HashMap<>();

    /** Register exact cosmetic suffixes on a known set of passive connected shapes at asset setup. */
    public static void registerShapeFinishes(String id, Set<String> finishes) {
        var allowed = new HashSet<>(SHAPES);
        for (String finish : finishes) {
            allowed.add(Blocks.finished(Blocks.DEFAULT_STATE, finish));
            for (String shape : SHAPES) allowed.add(Blocks.finished(shape, finish));
        }
        FINISHED_SHAPES.put(id, Set.copyOf(allowed));
    }

    private static final Set<String> GLASS_JOINS = glassJoins();

    private static Set<String> glassJoins() {
        var names = new HashSet<String>();
        for (int mask = 1; mask < 64; mask++) {
            StringBuilder name = new StringBuilder("Join");
            for (var side : Direction.ALL) if ((mask & 1 << side.ordinal()) != 0) name.append(side.name().charAt(0));
            names.add(name.toString());
        }
        return Set.copyOf(names);
    }

    private BlockMotion() {}

    /** Mounted actors cannot be moved as standing passengers. Their provider follows a successful exchange. */
    public interface Seats {
        /** Occupied seats in this selection. Return null if a rider has started dismounting. */
        @Nullable Map<Long, Ref<EntityStore>> riders(World world, Set<Long> selected);

        /** Apply the permutation together, so swapping seats never evicts one of the passengers. */
        void land(World world, Map<Long, Long> seats);
    }

    @Nullable static Seats seats;

    public static void registerSeats(Seats provider) {
        if (seats != null) throw new IllegalStateException("Seat provider already installed");
        seats = provider;
    }

    /** Blocks in a half-open box. The upper bounds are outside the selection. */
    public record LoadArea(int x, int y, int z, int endX, int endY, int endZ) implements LongPredicate {
        @Override public boolean test(long pos) {
            int a = BlockPos.x(pos), b = BlockPos.y(pos), c = BlockPos.z(pos);
            return a >= x && a < endX && b >= y && b < endY && c >= z && c < endZ;
        }
    }

    /** A load can include ordinary blocks with no component of their own, even while stationary. */
    @FunctionalInterface
    public interface LoadCheck {
        boolean includes(World world, long pos);

        /** Providers with indexed positions can test those directly, including occupied air. */
        default boolean intersects(World world, LoadArea area) {
            for (int y = area.y; y < area.endY; y++) {
                for (int z = area.z; z < area.endZ; z++) {
                    for (int x = area.x; x < area.endX; x++) {
                        if (includes(world, BlockPos.pack(x, y, z))) return true;
                    }
                }
            }
            return false;
        }
    }

    @Nullable private static LoadCheck loadCheck;

    public static void registerLoadCheck(@Nonnull LoadCheck provider) {
        if (loadCheck != null) throw new IllegalStateException("Load provider already installed");
        loadCheck = provider;
    }

    /** Check a whole selection on the world's thread before moving it. */
    public static boolean intersectsLoad(World world, LoadArea area) {
        return loadCheck != null && loadCheck.intersects(world, area);
    }

    /** Check the packed cell on the world thread before removing it independently. */
    public static boolean partOfLoad(World world, long pos) {
        return loadCheck != null && loadCheck.includes(world, pos);
    }

    /**
     * Opt in at setup only for a block whose entire component data can be rebuilt from its type and
     * neighbours after placement. Stored items, charge, settings and other persistent data cannot travel.
     */
    public static void registerRebuildable(@Nonnull String blockId) {
        Registrations.add(REBUILDABLE, blockId);
    }

    /** A machine may change its display state without becoming a different block on a bearing. */
    public static boolean registered(String id) {
        return FITTINGS.containsKey(id) || REBUILDABLE.contains(id);
    }

    /** Moving platforms can use the same opt-in snapshot as a translating or rotating drive.
     * Each origin must follow the full lift, restore and rollback protocol in Settings. */
    @Nullable public static Capture fitting(String id) { return FITTINGS.get(id); }

    /** Capture a detached copy of a fitting's settings. Returning null refuses the move. */
    @FunctionalInterface
    public interface Capture {
        @Nullable Settings capture(World world, long source);
    }

    /** Restore either at the destination on success, or back at the source on rollback. */
    @FunctionalInterface
    public interface Settings {
        boolean restore(World world, long position);

        /** Detach any native slots that would otherwise drop when the block is removed. */
        default boolean lift(World world, long position) { return true; }

        /** A failed exchange can also remove a freshly restored fitting. */
        default void withdraw(World world, long position) {}

        /** Refuse a partial assembly before any source cell changes. */
        default boolean canMove(Map<Long, Long> destinations) { return true; }

        /** References internal to a moving build can follow their target. Rollbacks retain the original references. */
        default boolean restoreMoved(World world, long position, Map<Long, Long> destinations) {
            return restore(world, position);
        }
    }

    private record Fitting(long from, long to, Settings settings) {}

    /** Health is indexed by cell, even when two identical blocks exchange places without a block write. */
    private record Cracks(float damage) implements Settings {
        private boolean set(World world, long pos, float amount) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var ref = Blocks.sectionRef(world, x, y, z);
            if (ref == null) return false;
            int index = ChunkUtil.indexBlock(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
            var store = world.getChunkStore().getStore();
            var type = BlockHealthModule.get().getBlockHealthSectionComponentType();
            var health = amount > 0 ? store.ensureAndGetComponent(ref, type) : store.getComponent(ref, type);
            if (health == null) return amount == 0;
            health.clearHealth(index);
            if (amount > 0) health.damage(index, amount, Instant.now());
            return Math.abs(health.getHealth(index) - (1f - amount)) < 1e-5f;
        }

        @Override public boolean lift(World world, long pos) { return set(world, pos, 0); }
        @Override public boolean restore(World world, long pos) { return set(world, pos, damage); }
        @Override public void withdraw(World world, long pos) { set(world, pos, 0); }
    }

    /** For components with explicit snapshots, including any private slots. These cannot be cut as scenery. */
    public static void registerFitting(String block, Capture capture) {
        if (!Registrations.add(FITTINGS, block, capture)) {
            throw new IllegalArgumentException("Fitting already registered for " + block);
        }
    }

    /** A working part that a bare push can shift along with its settings. Every other drive still refuses it. */
    public static void registerPushed(String id, Capture capture) {
        if (!Registrations.add(PUSHED, id, capture)) {
            throw new IllegalArgumentException("Pushed part already registered for " + id);
        }
    }

    public static void registerCultivated(String id, Capture capture) {
        registerFitting(id, capture);
        CULTIVATED.add(id);
    }

    public static void registerPlant(String id, Capture capture) {
        registerMountedFitting(id, capture);
        PLANTS.add(id);
    }

    /** Native furniture can fill several cells. Only its origin has settings and needs a moving floor. */
    public static void registerFurniture(String id, Capture capture) {
        registerFloorFitting(id, capture);
        FURNITURE.add(id);
    }

    public static boolean furniture(String id) { return FURNITURE.contains(id); }

    /** Follow the native footprint in either direction, including when a drive first touches the far end. */
    public static boolean collectFurniture(World world, long pos, String id, LongPredicate add) {
        if (!FURNITURE.contains(id)) return true;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        long origin = Blocks.origin(world, x, y, z);
        if (origin != pos) return add.test(origin);
        for (long space : Blocks.spaces(world, x, y, z)) {
            if (space != pos && !add.test(space)) return false;
        }
        return true;
    }

    /** A fitting that also needs a single moving support, such as a cooking fire. */
    public static void registerMountedFitting(String block, Capture capture) {
        registerFitting(block, capture);
        Registrations.add(MOUNTED_FITTINGS, block);
    }

    /** A switch or straight track may have no unique native support rule. Its local floor travels with it. */
    public static void registerFloorFitting(String id, Capture capture) {
        registerMountedFitting(id, capture);
        Registrations.add(FLOOR_FITTINGS, id);
    }

    /** Whether this source can be included in a move. Attachment and destination checks follow in move. */
    public static boolean movable(@Nonnull World world, long pos) {
        Cell cell = read(world, pos);
        return cell != null && cell.block().movable(false);
    }

    /**
     * Whether {@link #push} can take this block, including a working part in a state fit to travel. A liquid
     * in the same cell doesn't count here. It never travels, so the owner has to drain it before the push.
     */
    public static boolean pushable(@Nonnull World world, long pos) {
        Cell cell = read(world, pos, false, Purpose.PUSH, true);
        if (cell == null || !cell.block().movable(true)) return false;
        var part = cell.block().pushed();
        return part == null || part.capture(world, pos) != null;
    }

    /** An assembly may also carry closed, single-cell storage with a safe landing. */
    public static boolean carryable(@Nonnull World world, long pos) {
        Cell cell = read(world, pos, true);
        return cell != null && (cell.container || cell.block().fillerCell() || cell.block().movable(false) || cell.block().mount() != null);
    }

    /** A stateless environmental change that leaves no outstanding work when the block moves. */
    public interface SurfaceWeathering extends com.hypixel.hytale.server.core.asset.type.blocktick.config.RandomTickProcedure {}

    public static boolean passiveSurface(BlockType type) {
        var tick = type.getRandomTickProcedure();
        return tick == null || tick instanceof SpreadToProcedure || tick instanceof SurfaceWeathering;
    }

    /** Construction states are paid as their base material. Exclude machines and operational states. */
    public static boolean buildingShape(@Nullable BlockType type) {
        if (type == null || type.isUnknown() || type.getBlockEntity() != null) return false;
        var base = Blocks.withoutState(type);
        if (base == null || base.getBlockEntity() != null) return false;
        String id = base.getId();
        var rule = type.getConnectedBlockRuleSet();
        if (rule != null && id.endsWith("_Glass") && base.getState() != null
                && GLASS_JOINS.containsAll(base.getState().getStateNames())) {
            return !type.isState() || type.getCurrentInteractionState() != null
                && GLASS_JOINS.contains(type.getCurrentInteractionState());
        }
        if (rule != null && !(rule instanceof StairLikeConnectedBlockRuleSet)
            && !id.endsWith("_Fence") && !id.endsWith("_Pane") && !id.endsWith("_Wall") && !id.endsWith("_Bars")
            && !id.endsWith("_Window") && !id.endsWith("_Pillar") && !id.endsWith("_Girder")) return false;
        var states = base.getState();
        if (states == null || states.getStateNames().isEmpty()) return !type.isState();
        var shapes = FINISHED_SHAPES.getOrDefault(id, SHAPES);
        return shapes.containsAll(states.getStateNames())
            && (!type.isState() || type.getCurrentInteractionState() != null && shapes.contains(type.getCurrentInteractionState()));
    }

    /** The one face holding a small decoration, including its current wall rotation. */
    @Nullable
    public static Direction mount(BlockType type, RotationTuple rotation) {
        if (!fixture(type)) return null;
        String id = Blocks.withoutState(type).getId();
        if (FLOOR_FITTINGS.contains(id) || hinge(id)) return Direction.of(Blocks.rotate(rotation, 0, -1, 0));
        if (id.endsWith("_Ladder")) {
            // The ladder hitbox sits against local north. It has no explicit physics rule.
            return Direction.of(Blocks.rotate(rotation, 0, 0, -1));
        }
        if (!type.hasSupport()) return null;
        var rules = type.getSupport(rotation.index());
        if (rules == null) return null;
        if (rules.size() == 2 && Blocks.withoutState(type).getId().contains("_Lantern")) {
            // Some standing lanterns also accept rope above. Follow the chosen placement variant.
            int dy = Blocks.withoutState(type).getId().endsWith("_Ceiling") ? 1 : -1;
            return Direction.of(Blocks.rotate(rotation, 0, dy, 0));
        }
        if (decoration(id)) {
            for (var support : rules.keySet()) {
                var d = support.getDirection();
                var side = Direction.of(d.x(), d.y(), d.z());
                if (side != null) return side;
            }
            return null;
        }
        if (rules.size() != 1) return null;
        var face = rules.keySet().iterator().next().getDirection();
        return Direction.of(face.x(), face.y(), face.z());
    }

    private static boolean decoration(String id) {
        return id.startsWith("Furniture_") && (id.endsWith("_Sign") || id.contains("_Banner")
            || id.endsWith("_Shelf") || id.endsWith("_Painting") || id.endsWith("_Platform")
            || id.endsWith("_Pot") || id.endsWith("_Planter") || id.endsWith("_Vase"));
    }

    /** A shelf or hanging sign can rest on either end. Match the actual moving support. */
    public static boolean backed(BlockType type, RotationTuple rotation, long pos, LongPredicate follows) {
        var mount = mount(type, rotation);
        if (mount == null) return false;
        if (!decoration(Blocks.withoutState(type).getId())) return follows.test(BlockPos.offset(pos, mount));
        for (var support : type.getSupport(rotation.index()).keySet()) {
            var d = support.getDirection();
            var side = Direction.of(d.x(), d.y(), d.z());
            if (side != null && follows.test(BlockPos.offset(pos, side))) return true;
        }
        return false;
    }

    private static boolean fullBacking(World world, long pos, long backing) {
        int x = BlockPos.x(backing), y = BlockPos.y(backing), z = BlockPos.z(backing);
        var block = Blocks.type(world, x, y, z);
        if (block == null || block == BlockType.EMPTY) return false;
        var faces = block.getSupporting(Blocks.rotation(world, x, y, z).index());
        var delta = new Vector3i(BlockPos.x(pos) - x, BlockPos.y(pos) - y, BlockPos.z(pos) - z);
        return faces != null && BlockPhysicsUtil.doesMatchFaceType(new Vector3i(), "Full", BlockFace.lookup(delta), faces);
    }

    public static boolean hinge(String id) {
        return id.startsWith("Furniture_") && id.endsWith("_Trapdoor")
            || id.startsWith("Wood_") && id.endsWith("_Fence_Gate");
    }

    public static boolean fixture(@Nullable BlockType type) {
        if (type == null || type == BlockType.EMPTY) return false;
        var base = Blocks.withoutState(type);
        String id = base.getId();
        boolean mounted = MOUNTED_FITTINGS.contains(id);
        if (!(mounted || hinge(id) || decoration(id) && type.hasSupport() && type.getFallingBlockSettings() == null
                && type.getExplosionConfig() == null && !type.isTrigger() || id.equals("Deco_Campfire_Off") || id.equals("Wood_Torch_Wall") || id.equals("Deco_Lantern") || id.equals("Deco_Lantern_Ceiling")
            || id.startsWith("Plant_Moss_Rug_") || id.equals("Plant_Vine_Rug")
            || id.startsWith("Furniture_") && (id.endsWith("_Torch") || id.endsWith("_Candle") || id.endsWith("_Ladder")
                || id.endsWith("_Brazier") || id.endsWith("_Lantern") || id.endsWith("_Lantern_Ceiling")))) return false;
        if (!mounted && (type.getBlockEntity() != null || base.getBlockEntity() != null) || type.getFarming() != null && !PLANTS.contains(id)
                || type.getTickProcedure() != null || type.getDamageToEntities() > 0) return false;
        var bounds = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        return bounds != null && (!bounds.protrudesUnitBox() || FURNITURE.contains(id));
    }

    public static boolean attachedTo(World world, long pos, long backing) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        if (!fixture(type) || Blocks.origin(world, x, y, z) != pos) return false;
        return backed(type, Blocks.rotation(world, x, y, z), pos, p -> p == backing)
            && (!decoration(Blocks.withoutState(type).getId()) || fullBacking(world, pos, backing));
    }

    /** Live, local slots only. Return null while busy and the same view for the lifetime of the component. */
    @FunctionalInterface
    public interface StorageAccess {
        @Nullable ItemContainer slots(World world, int x, int y, int z);

        /** Extra local data such as a player's custom name and link identity. Do not copy the slots here. */
        default @Nullable Settings details(World world, long source) { return null; }

        /** Local configuration that must travel with the slots, independent of the block rotation. */
        default int setting(World world, int x, int y, int z) { return 0; }
        default boolean restore(World world, int x, int y, int z, int setting) { return setting == 0; }
    }

    /** Explicit opt-in for empty, standard, single-block storage. A moving box may
     * have a persistent link, shared volume or live lease that ordinary removal would lose. */
    public interface StockStorage extends StorageAccess {
        /** Check the site or support for external attachments, including those on ordinary stone. */
        boolean detached(World world, long pos);
        /** Additional live checks beyond the empty slots and exact saved component defaults. */
        boolean available(World world, int x, int y, int z);
        /** A work surface can also collect loose items crossing the cell above it. */
        default boolean collectsDrops() { return false; }
    }

    @Nullable
    public static StockStorage stockStorage(@Nullable BlockType type) {
        var storage = registeredStorage(type);
        return storage != null && storage.access instanceof StockStorage stock ? stock : null;
    }

    /** A machine's private feed and returns travel as closed storage, separate from shared cargo. */
    public interface ActiveStorage extends StorageAccess {
        /** Fired only after the entire carrier has committed a new cell. */
        void arrived(World world, long position);

        /** Resolve the outlet in the carried block's rotated frame. */
        default Direction outlet(RotationTuple rotation) {
            return Direction.of(Blocks.rotate(rotation, 0, 0, 1));
        }

        /** Before a movement pulse, an empty feed may take one compatible item from the build. */
        default boolean refill(int setting, ItemContainer slots, Iterable<ItemContainer> stores) { return false; }

        /** A detached carrier keeps the slots and program in its own save data. */
        boolean validSetting(int setting);
        void pass(World world, long position, Direction front, int setting, ItemContainer slots);
    }

    @Nullable public static ActiveStorage activeStorage(String block) {
        var entry = STORAGES.get(block);
        return entry != null && entry.access instanceof ActiveStorage device ? device : null;
    }

    record MobileStorage(int capacity, StorageAccess access) {}

    /** Opt in single-cell inventories that are safe to lift and recreate without a native chest window. */
    public static void registerStorage(String block, int capacity, StorageAccess access) {
        if (capacity <= 0 || capacity > Short.MAX_VALUE
                || !Registrations.add(STORAGES, block, new MobileStorage(capacity, access))) {
            throw new IllegalArgumentException("Invalid or duplicate mobile storage " + block);
        }
    }

    @Nullable
    static MobileStorage registeredStorage(@Nullable BlockType type) {
        var base = Blocks.withoutState(type);
        return base == null || STORAGES.isEmpty() ? null : STORAGES.get(base.getId());
    }

    public static int storageSetting(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var special = registeredStorage(Blocks.type(world, x, y, z));
        return special == null ? 0 : special.access.setting(world, x, y, z);
    }

    public static boolean restoreStorageSetting(World world, long pos, int setting) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var special = registeredStorage(Blocks.type(world, x, y, z));
        return special == null ? setting == 0 : special.access.restore(world, x, y, z, setting);
    }

    public static int storageCapacity(@Nullable BlockType type) {
        var special = registeredStorage(type);
        if (special != null) return special.capacity;
        var template = storageTemplate(type);
        return template == null ? 0 : template.getCapacity();
    }

    /** The template alone does not guarantee that a particular box is closed or safe to take. */
    @Nullable
    public static ItemContainerBlock storageTemplate(@Nullable BlockType type) {
        var base = Blocks.withoutState(type);
        if (base == null || base.getBench() != null) return null;
        var data = base.getBlockEntity();
        if (data == null || data.getArchetype().count() != 1
                || !data.getArchetype().contains(ItemContainerBlock.getComponentType())) return null;
        var template = data.getComponent(ItemContainerBlock.getComponentType());
        return template != null && (template.getDroplist() == null || template.getDroplist().isBlank()) ? template : null;
    }

    /** Borrow the live slots of a closed box on the world thread. Reacquire after every move. */
    @Nullable
    public static ItemContainer storage(World world, long pos) {
        Cell cell = read(world, pos, true);
        return cell != null && cell.container ? StorageTransfer.storage(world, pos) : null;
    }

    /** Whether a player or creature intersects this cell. Use this before extending a head. */
    public static boolean occupied(@Nonnull World world, long pos) {
        return occupied(world, pos, null);
    }

    static boolean occupied(World world, long pos, @Nullable FloorRiders riders) {
        if (!world.isInThread()) {
            return true;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Vector3d low = new Vector3d(x, y, z);
        Vector3d high = new Vector3d(x + 1, y + 1, z + 1);
        for (var ref : Creatures.touching(world, low, high)) {
            if (riders == null || !riders.aboard(ref)) return true;
        }
        // A player may have teleported here since the last spatial index update.
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store && (riders == null || !riders.aboard(ref))
                    && Creatures.isIn(store, ref, low, high)) {
                return true;
            }
        }
        return false;
    }

    /** Check one swept path without treating its own passengers as bystanders.
     * Keep the result only during the calling world tick. A move repeats all checks at commit. */
    @Nullable public static Clearance clearance(World world, Map<Long, Long> moves, Direction axis, int turns,
                                                Map<Long, Long> platforms) {
        return clearance(world, moves, axis, turns, platforms, Set.of());
    }

    /** Include the same swept cells that the drive will reserve on commit. */
    @Nullable public static Clearance clearance(World world, Map<Long, Long> moves, Direction axis, int turns,
                                                Map<Long, Long> platforms, Set<Long> swept) {
        if (!world.isInThread() || moves.isEmpty() || moves.size() > MAX_BLOCKS) return null;
        var riders = FloorRiders.plan(world, moves, axis, turns, platforms, swept);
        return riders == null ? null : new Clearance(world, riders);
    }

    /**
     * For carriers with their own block transaction. Check exits together and apply the returned
     * displacement only after a successful landing in this world tick. A null plan vetoes the move.
     */
    @Nullable public static Runnable stepAside(World world, Set<Long> swept, Set<Ref<EntityStore>> bystanders) {
        if (!world.isInThread() || swept.isEmpty() || bystanders.isEmpty()) return null;
        return FloorRiders.stepAside(world, swept, bystanders);
    }

    public static final class Clearance {
        private final World world;
        private final FloorRiders riders;

        private Clearance(World world, FloorRiders riders) {
            this.world = world;
            this.riders = riders;
        }

        public boolean occupied(long pos) { return BlockMotion.occupied(world, pos, riders); }

        public boolean path(long pos) {
            Cell cell = read(world, pos, true);
            return cell != null && cell.passable(world) && !occupied(pos);
        }
    }

    /** Preflight a single mounted step. Only build the passenger plan when a destination has an occupant. */
    public static final class Passage {
        private final World world;
        private final long[] cells;
        private final LongUnaryOperator target;
        private boolean planned;
        private Clearance clearance;

        public Passage(World world, long[] cells, Direction way) {
            this(world, cells, p -> BlockPos.offset(p, way));
        }

        public Passage(World world, long[] cells, LongUnaryOperator target) {
            this.world = world;
            this.cells = cells;
            this.target = target;
        }

        public boolean occupied(long to) {
            if (!BlockMotion.occupied(world, to)) return false;
            if (!planned) {
                planned = true;
                Map<Long, Long> moves = HashMap.newHashMap(cells.length);
                for (long p : cells) moves.put(p, target.applyAsLong(p));
                clearance = BlockMotion.clearance(world, moves, Direction.UP, 0, Map.of());
            }
            return clearance == null || clearance.occupied(to);
        }

        public boolean landing(long from, long to) {
            Cell cell = read(world, to, true);
            return cell != null && cell.passable(world)
                && (BlockPos.offset(from, Direction.UP) == to || !occupied(to));
        }
    }

    /** Strict empty space. Plants, fluids, equipment, occupants and unloaded cells all obstruct movement. */
    public static boolean clear(@Nonnull World world, long pos) {
        Cell cell = read(world, pos);
        return cell != null && cell.block().empty() && !occupied(world, pos);
    }

    /** Strict empty space, whoever may be standing in it. */
    public static boolean vacant(@Nonnull World world, long pos) {
        Cell cell = read(world, pos);
        return cell != null && cell.block().empty();
    }

    /** Empty space, or a cell with nothing in it but a liquid that the owner drains before it fills the cell. */
    public static boolean open(@Nonnull World world, long pos) {
        Cell cell = read(world, pos, false, Purpose.PUSH, true);
        return cell != null && cell.block().empty();
    }

    /** Space reserved for a moving load. An upward step validates standing passengers during carry(). */
    public static boolean landing(@Nonnull World world, long from, long to) {
        Cell cell = read(world, to, true);
        return cell != null && cell.passable(world)
            && (BlockPos.offset(from, Direction.UP) == to || !occupied(world, to));
    }

    /** A swept cell can contain water, lava and light cover. A bystander always stops it. */
    public static boolean path(@Nonnull World world, long pos) {
        Cell cell = read(world, pos, true);
        return cell != null && cell.passable(world) && !occupied(world, pos);
    }

    /** Dry air or water. A solid, a second liquid, a filler or a bystander still blocks the cell. */
    public static boolean openWater(World world, long pos) {
        Cell cell = read(world, pos, true);
        return cell != null && cell.block().empty() && (cell.water == null || Fluids.isWater(cell.water))
            && !occupied(world, pos);
    }

    /** A checked surface for a multi-cell placement. Keep the old cover until the entire line commits. */
    @Nullable
    public static Surface surface(World world, long pos) {
        Cell old = read(world, pos, true);
        if (old == null || old.damage > 0 || occupied(world, pos) || old.water != null && !Fluids.isWater(old.water)
            || old.block.type.getFarming() != null) return null;
        if (!old.block.empty()) {
            var type = old.block.type;
            String id = type.getId();
            if ("Soil_Snow_Half".equals(id)) {
                var rules = world.getGameplayConfig().getWorldConfig();
                if (old.container || type.getBlockEntity() != null || !rules.isBlockGatheringAllowed()
                    || !rules.isBlockBreakingAllowed(type) || supportsNeighbour(world, pos, Map.of(pos, old), false)) return null;
            } else if ((!id.startsWith("Plant_Grass_") && !id.startsWith("Plant_Flower_"))
                || !old.passable(world)) return null;
        }
        return new Surface(old);
    }

    /** Liquids or loose cover a printer can displace in a single cell, never a solid floor or loaded inventory. */
    @Nullable public static Surface printSurface(World world, long pos) {
        Cell old = read(world, pos, true);
        if (old == null || old.block.empty() && old.water == null || !old.passable(world) || occupied(world, pos)
            || !old.block.empty() && supportsNeighbour(world, pos, Map.of(pos, old), false)) return null;
        return new Surface(old);
    }

    public static final class Surface {
        private final Cell old;
        private Settings saved;
        private Surface(Cell old) { this.old = old; }

        public boolean covered() { return !old.block.empty(); }

        /** Permission handlers may have replaced a plant, changed the liquid, or unloaded the section. */
        public boolean clear(World world) {
            if (!equals(surface(world, old.pos))) return false;
            return !covered() || old.write(world, AIR);
        }

        /** Capture crop progress just before the write. A failed placement restores the plant and fluid. */
        public boolean clearForPrint(World world) {
            if (!equals(printSurface(world, old.pos))) return false;
            var capture = old.block.fitting();
            if (capture != null && (saved = capture.capture(world, old.pos)) == null) return false;
            if (covered() && !old.write(world, AIR)) {
                restore(world);
                return false;
            }
            if (old.water == null || Fluids.set(world, BlockPos.x(old.pos), BlockPos.y(old.pos), BlockPos.z(old.pos), null, 0))
                return true;
            restore(world);
            return false;
        }

        public boolean preserveWater(World world) {
            if (old.water == null) return true;
            int x = BlockPos.x(old.pos), y = BlockPos.y(old.pos), z = BlockPos.z(old.pos);
            return Fluids.fluid(world, x, y, z) == old.water && Fluids.level(world, x, y, z) == old.level
                || Fluids.set(world, x, y, z, old.water.getId(), old.level);
        }

        public void restore(World world) {
            if (!old.matches(AIR)) return;
            if (covered()) {
                if (old.write(world, old.block) && saved != null) saved.restore(world, old.pos);
            } else preserveWater(world);
        }

        public void complete(World world) {
            replaced(world);
            drops(world);
        }

        /** Detach old face links before installing those belonging to the incoming assembly. */
        public void replaced(World world) {
            if (covered()) Blocks.replaced(world, old.pos);
        }

        /** Resolve the removed cover only after the new assembly and its face links have committed. */
        public void drops(World world) {
            if (!covered()) return;
            old.dropCover(world);
        }

        @Override public boolean equals(Object o) { return o instanceof Surface s && old.equals(s.old); }
        @Override public int hashCode() { return old.hashCode(); }
    }

    /** Install a single moving head in passable terrain. Never break a target during preview. */
    public static boolean extend(World world, long pos, String key, Direction face) {
        if (!canEdit(world)) return false;
        Cell old = read(world, pos, true);
        if (old == null || !old.passable(world) || occupied(world, pos)) return false;
        var type = BlockType.getAssetMap().getAsset(key);
        if (type == null || type.isUnknown() || type == BlockType.EMPTY) return false;
        Block next = new Block(BlockType.getAssetMap().getIndex(key), type,
            RotationTuple.VALUES[Blocks.rotationFacing(face)]);
        var capture = old.block.fitting();
        var saved = capture == null ? null : capture.capture(world, pos);
        if (capture != null && saved == null) return false;
        if (!old.write(world, next)) {
            if (!old.matches(old.block())) {
                old.write(world, old.block());
                if (saved != null) saved.restore(world, pos);
            }
            return false;
        }
        old.displaced(world);
        return true;
    }

    /** Shift a nonempty set of distinct cells one space. The order of the array does not matter. */
    public static boolean translate(@Nonnull World world, @Nonnull long[] blocks, @Nonnull Direction direction) {
        return shift(world, blocks, direction, false, false);
    }

    /**
     * A bare push by an owner that moves everyone out of the way itself. Signal parts fitted to the
     * load don't stop it either, as they come off by themselves once their support has gone.
     */
    public static boolean push(@Nonnull World world, @Nonnull long[] blocks, @Nonnull Direction direction) {
        return shift(world, blocks, direction, false, true);
    }

    /** Shift a mounted load. Unlike a bare push, the owner can also take a closed container along. */
    public static boolean carry(@Nonnull World world, @Nonnull long[] blocks, @Nonnull Direction direction) {
        return shift(world, blocks, direction, true, false);
    }

    private static boolean shift(World world, long[] blocks, Direction direction, boolean cargo, boolean bare) {
        if (blocks.length == 0 || blocks.length > MAX_BLOCKS) {
            return false;
        }
        Map<Long, Long> destinations = HashMap.newHashMap(blocks.length);
        for (long pos : blocks) {
            long next = BlockPos.offset(pos, direction);
            if (BlockPos.x(next) - BlockPos.x(pos) != direction.dx || BlockPos.z(next) - BlockPos.z(pos) != direction.dz
                    || BlockPos.y(next) - BlockPos.y(pos) != direction.dy
                    || destinations.put(pos, next) != null) {
                return false;
            }
        }
        return move(world, destinations, Direction.UP, 0, cargo, Map.of(), Set.of(), true, bare);
    }

    /**
     * Install each source at the caller's destination, turning its orientation around world Y.
     * One positive quarter turn sends +Z to +X. Cycles, overlaps and fixed pivots are allowed.
     * Refuses competing writes, blocked or unloaded cells and changes that could detach a neighbour.
     * Returns true only if the complete destination layout is present.
     */
    public static boolean move(@Nonnull World world, @Nonnull Map<Long, Long> destinations, int quarterTurns) {
        return move(world, destinations, Direction.UP, quarterTurns);
    }

    /** Same transaction for a ceiling or wall-mounted drive. Floor attachments stay upright. */
    public static boolean move(@Nonnull World world, @Nonnull Map<Long, Long> destinations,
                               @Nonnull Direction axis, int quarterTurns) {
        return move(world, destinations, axis, quarterTurns, false);
    }

    public static boolean carry(@Nonnull World world, @Nonnull Map<Long, Long> destinations,
                                @Nonnull Direction axis, int quarterTurns) {
        return move(world, destinations, axis, quarterTurns, true);
    }

    private static boolean move(World world, Map<Long, Long> destinations, Direction axis, int quarterTurns, boolean cargo) {
        return move(world, destinations, axis, quarterTurns, cargo, Map.of());
    }

    /** A level platform moves along with a spindle but its local up direction stays fixed.
     * Keys are source cells and values are the spindle cells they ride on. */
    public static boolean carry(World world, Map<Long, Long> destinations, Direction axis, int quarterTurns,
                                Map<Long, Long> platforms) {
        return move(world, destinations, axis, quarterTurns, true, platforms);
    }

    private static boolean move(World world, Map<Long, Long> destinations, Direction axis, int quarterTurns,
                                boolean cargo, Map<Long, Long> platforms) {
        return move(world, destinations, axis, quarterTurns, cargo, platforms, Set.of(), true, false);
    }

    /** Carry a turning load and step bystanders clear of the turning arc in the same transaction. */
    public static boolean carry(World world, Map<Long, Long> destinations, Direction axis, int quarterTurns,
                                Map<Long, Long> platforms, Set<Long> swept) {
        return move(world, destinations, axis, quarterTurns, true, platforms, swept, true, false);
    }

    private static boolean move(World world, Map<Long, Long> destinations, Direction axis, int quarterTurns,
                                boolean cargo, Map<Long, Long> platforms, Set<Long> swept, boolean closeViewers,
                                boolean bare) {
        if (!canEdit(world) || destinations.isEmpty() || destinations.size() > MAX_BLOCKS) {
            return false;
        }
        // Capture all the sources first. A cell can be both a destination and a source.
        var containers = new ArrayList<StorageTransfer>();
        var open = new ArrayList<Long>();
        var fittings = new ArrayList<Fitting>();
        Map<Long, Cell> before = new TreeMap<>();
        Map<Long, Block> after = HashMap.newHashMap(destinations.size());
        for (var entry : destinations.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                return false;
            }
            long from = entry.getKey();
            Cell source = read(world, from, cargo, bare ? Purpose.PUSH : Purpose.MOVE);
            if (source == null || before.put(from, source) != null) return false;
            var mount = cargo ? source.block().mount() : null;
            if (mount == null && !source.container && !source.block().movable(bare) && !source.block().fillerCell()) {
                return false;
            }
            int turns = platforms.containsKey(from) ? 0 : quarterTurns;
            if (axis.dy == 0 && (turns & 3) != 0 && (source.container || source.block().needsFloor() || source.block().furniture())) return false;
            if (source.container) {
                var transfer = StorageTransfer.plan(world, from, entry.getValue());
                if (transfer != null) containers.add(transfer);
                else if (closeViewers) open.add(from);
                else return false;
            } else if (bare || cargo && !source.block().fillerCell()) {
                Capture fitting = bare ? source.block().pushed() : source.block().fitting();
                if (fitting != null) {
                    Settings snapshot = fitting.capture(world, from);
                    if (snapshot == null) return false;
                    fittings.add(new Fitting(from, entry.getValue(), snapshot));
                }
            }
            if (source.damage > 0) fittings.add(new Fitting(from, entry.getValue(), new Cracks(source.damage)));
            Block turned = source.block().turn(axis, turns);
            if (mount != null) {
                // The original support has to follow, and still occupy the rotated backing cell.
                if (!backed(source.block.type, source.block.rotation, from, p -> {
                    Long support = destinations.get(p);
                    return support != null && (!decoration(Blocks.withoutState(source.block.type).getId()) || fullBacking(world, from, p))
                        && backed(turned.type, turned.rotation, entry.getValue(), there -> there == support);
                })) return false;
            }
            if (after.put(entry.getValue(), turned) != null) {
                return false;
            }
        }
        for (Cell source : before.values()) {
            if (source.block.furniture() && !completeFurniture(world, source, before, after, destinations)) return false;
        }
        for (Fitting fitting : fittings) if (!fitting.settings.canMove(destinations)) return false;
        FloorRiders riders = cargo ? FloorRiders.plan(world, destinations, axis, quarterTurns, platforms, swept) : null;
        if (cargo && riders == null) return false;
        for (long to : after.keySet()) {
            if (!before.containsKey(to)) {
                Cell target = read(world, to, cargo);
                if (target == null || !(cargo ? target.passable(world) : target.block().empty())) {
                    return false;
                }
                var cover = target.block.fitting();
                if (cover != null) {
                    var saved = cover.capture(world, to);
                    if (saved == null) return false;
                    // A displaced plant only returns on rollback. The arriving block owns this cell on success.
                    fittings.add(new Fitting(to, to, new Settings() {
                        @Override public boolean restore(World world, long pos) { return saved.restore(world, pos); }
                        @Override public boolean restoreMoved(World world, long pos, Map<Long, Long> plan) { return true; }
                    }));
                }
                before.put(to, target);
            }
            if (!bare && occupied(world, to, riders)) {
                return false;
            }
            Block landing = after.get(to);
            if (landing.needsFloor() && !supported(world, to, before, after)) {
                return false;
            }
        }
        // Each position is written once in stable order, including when a ring rotates in place.
        var edits = new ArrayList<Cell>();
        for (Cell cell : before.values()) {
            Block replacement = after.getOrDefault(cell.pos(), AIR);
            if (cell.block().equals(replacement)) {
                continue;
            }
            if (!cell.block().empty() && supportsNeighbour(world, cell.pos(), before, bare)) {
                return false;
            }
            edits.add(cell);
        }
        if (!open.isEmpty()) {
            for (long pos : open) if (!StorageTransfer.closeViewers(world, pos)) return false;
            // Closing the lid may change the native pose and fire inventory events. Re-read the complete plan once.
            return move(world, destinations, axis, quarterTurns, cargo, platforms, swept, false, bare);
        }
        // Removal callbacks for a moving fitting must not pay out its internal stock,
        // including when a failed installation has to be rolled back.
        if (containers.isEmpty() && fittings.isEmpty()) {
            if (!apply(world, edits, after, containers, fittings, destinations)) return false;
        } else if (!StorageTransfer.during(world, pos -> destinations.containsKey(pos) || after.containsKey(pos),
                () -> apply(world, edits, after, containers, fittings, destinations))) return false;
        KineticNetworks.moved(world, destinations);
        if (riders != null) riders.land(world);
        for (var cell : edits) {
            if (!cell.block.empty() && !destinations.containsKey(cell.pos)) cell.displaced(world);
            Blocks.refreshJoins(world, BlockPos.x(cell.pos), BlockPos.y(cell.pos), BlockPos.z(cell.pos),
                cell.block.type(), after.getOrDefault(cell.pos, AIR).type());
        }
        return true;
    }

    /** Require every native filler to belong to a selected origin and keep its exact offset after the turn. */
    private static boolean completeFurniture(World world, Cell source, Map<Long, Cell> before, Map<Long, Block> after,
                                             Map<Long, Long> destinations) {
        long pos = source.pos;
        long to = destinations.get(pos);
        if (source.block.fillerCell()) {
            long origin = source.block.origin(pos);
            Cell root = before.get(origin);
            return root != null && !root.block.fillerCell() && root.block.id == source.block.id
                && root.block.rotation.index() == source.block.rotation.index()
                && destinations.get(origin) == after.get(to).origin(to)
                && after.get(destinations.get(origin)).rotation.index() == after.get(to).rotation.index();
        }
        for (long cell : Blocks.spaces(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) {
            Cell part = before.get(cell);
            if (part == null || part.block.origin(cell) != pos) return false;
        }
        return true;
    }

    /** Check the final floor, including a block moving with the load or one vacating its support. */
    private static boolean supported(World world, long to, Map<Long, Cell> before, Map<Long, Block> after) {
        long below = BlockPos.offset(to, Direction.DOWN);
        Block floor = after.get(below);
        if (floor == null) {
            if (before.containsKey(below) || BlockPos.y(to) == 0) {
                return false;
            }
            Cell existing = read(world, below);
            if (existing == null) {
                return false;
            }
            floor = existing.block();
        }
        var faces = floor.type().getSupporting(floor.rotation().index());
        return !floor.empty() && faces != null
            && BlockPhysicsUtil.doesMatchFaceType(new Vector3i(), "Full", BlockFace.UP, faces);
    }

    @SuppressWarnings("deprecation") // Store.isProcessing guards mutations while the chunk store is iterating.
    private static boolean canEdit(World world) {
        return world.isInThread() && !world.getChunkStore().getStore().isProcessing();
    }

    /** Read the exact saved id and orientation, refusing anything that needs more data to rebuild. */
    @Nullable
    private static Cell read(World world, long pos) {
        return read(world, pos, false);
    }

    @Nullable
    private static Cell read(World world, long pos, boolean cargo) {
        return read(world, pos, cargo, Purpose.MOVE);
    }

    /** Survey only. A dry, undamaged origin with no assembly parts can still have live components.
     * This does not authorize moving the block, removing it or copying any of its contents. */
    public static boolean intact(World world, long pos) {
        Cell cell = read(world, pos, false, Purpose.SURVEY);
        return cell != null && !cell.block().empty();
    }

    /** Whether a single solid face below the block is its complete support rule. */
    public static boolean needsFullFloor(BlockType type, RotationTuple rotation) {
        return new Block(0, type, rotation).fullFloor();
    }

    /** Full floor support at the final orientation, including a block placed earlier in the plan. */
    public static boolean canStand(World world, long pos, BlockType type, RotationTuple rotation) {
        if (!type.hasSupport()) return true;
        if (BlockPos.y(pos) <= 0 || !needsFullFloor(type, rotation)) return false;
        long below = BlockPos.offset(pos, Direction.DOWN);
        int x = BlockPos.x(below), y = BlockPos.y(below), z = BlockPos.z(below);
        var floor = Blocks.type(world, x, y, z);
        if (floor == null || floor == BlockType.EMPTY) return false;
        var faces = floor.getSupporting(Blocks.rotation(world, x, y, z).index());
        return faces != null && BlockPhysicsUtil.doesMatchFaceType(new Vector3i(), "Full", BlockFace.UP, faces);
    }

    /** A tool may continue breaking a cracked block. Moving it would lose its health state. */
    public static boolean cuttable(World world, long pos) {
        Cell cell = read(world, pos, false, Purpose.CUT);
        return cell != null && cell.block().movable(false);
    }

    private enum Purpose { MOVE, PUSH, SURVEY, CUT }

    @Nullable
    private static Cell read(World world, long pos, boolean cargo, Purpose purpose) {
        return read(world, pos, cargo, purpose, false);
    }

    @Nullable
    private static Cell read(World world, long pos, boolean cargo, Purpose purpose, boolean wet) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!world.isInThread() || !inBounds(world, x, y, z)) {
            return null;
        }
        Ref<ChunkStore> ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) {
            return null;
        }
        var store = world.getChunkStore().getStore();
        var section = store.getComponent(ref, BlockSection.getComponentType());
        var data = store.getComponent(ref, BlockComponentSection.getComponentType());
        var fluids = store.getComponent(ref, FluidSection.getComponentType());
        var health = store.getComponent(ref, BlockHealthModule.get().getBlockHealthSectionComponentType());
        int index = ChunkUtil.indexBlock(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
        Fluid water = null;
        int level = 0;
        if (fluids != null && fluids.getFluidId(index) != Fluid.EMPTY_ID && !Fluids.drained(world, pos)) {
            water = fluids.getFluid(index);
            if (!wet && (!cargo || water == null || !Fluids.isWater(water) && !water.getId().startsWith("Lava"))) return null;
            level = fluids.getFluidLevel(index);
        }
        if (section == null
                || (health != null && (health.isFragile(index) || purpose == Purpose.SURVEY && health.isDamaged(index)))
                || Assemblies.base(world, pos) != pos || Assemblies.parts(world, pos).length != 0) {
            return null;
        }
        int id = section.get(index);
        BlockType type = BlockType.getAssetMap().getAsset(id);
        if (type == null || type.isUnknown()) {
            return null;
        }
        boolean moving = purpose == Purpose.MOVE || purpose == Purpose.PUSH;
        if (moving && MovementRules.current().fixed(type)) return null;
        Block block = new Block(id, type, section.getRotation(index), section.getFiller(index));
        if (block.fillerCell() && (!cargo || purpose != Purpose.MOVE || !block.furniture())) return null;
        boolean pushed = purpose == Purpose.PUSH && block.pushed() != null;
        if (!cargo && purpose != Purpose.SURVEY && block.fitting() != null && !pushed) return null;
        boolean container = data != null && data.hasBlockComponents(index) && !block.rebuildable()
            && block.fitting() == null && !pushed;
        if (purpose != Purpose.SURVEY && container && (!cargo
                || !block.fullFloor() && (type.hasSupport() || registeredStorage(type) == null)
                || !StorageTransfer.canCarry(world, pos))) return null;
        float damage = health != null && health.isDamaged(index) ? 1f - health.getHealth(index) : 0;
        if (moving && !(damage >= 0 && damage < 1)) return null;
        return new Cell(pos, ref, section, block, container, water, level, damage);
    }

    private static boolean inBounds(World world, int x, int y, int z) {
        return y >= 0 && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
            ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
    }

    /** Check the face pointing back toward the changing cell, including rotated supports. */
    private static boolean supportsNeighbour(World world, long pos, Map<Long, Cell> assembly, boolean bare) {
        for (BlockFace face : BlockFace.VALUES) {
            var d = face.getDirection();
            long neighbour = BlockPos.offset(pos, -d.x(), -d.y(), -d.z());
            int x = BlockPos.x(neighbour), y = BlockPos.y(neighbour), z = BlockPos.z(neighbour);
            if (assembly.containsKey(neighbour) || !inBounds(world, x, y, z)) {
                continue;
            }
            var section = Blocks.section(world, x, y, z);
            if (section == null) {
                return true;
            }
            int id = section.get(x, y, z);
            if (id == BlockType.EMPTY_ID) {
                continue;
            }
            var neighbourType = BlockType.getAssetMap().getAsset(id);
            if (neighbourType == null || neighbourType.isUnknown()) {
                return true;
            }
            int rotation = section.getRotationIndex(x, y, z);
            var moving = assembly.get(pos).block().type();
            if (bare ? dependsOn(neighbourType, rotation, face, moving)
                    : dependsOn(world, x, y, z, neighbourType, rotation, face, moving)) {
                return true;
            }
        }
        return false;
    }

    /** Check a live neighbour, including surface attachments whose paid faces are stored in the world. */
    public static boolean dependsOn(World world, int x, int y, int z, @Nonnull BlockType neighbour, int rotation,
                                    @Nonnull BlockFace face, @Nullable BlockType moving) {
        return dependsOn(neighbour, rotation, face, moving)
            || WireFaces.backedBy(world, x, y, z, neighbour, rotation, face);
    }

    /** Protect attachments, but a tag-only connection cannot depend on an unrelated material. */
    public static boolean dependsOn(@Nonnull BlockType neighbour, int rotation, @Nonnull BlockFace face,
                                    @Nullable BlockType moving) {
        if (!neighbour.hasSupport()) {
            return false;
        }
        var rules = neighbour.getSupport(rotation);
        var options = rules == null ? null : rules.get(face);
        if (options == null) {
            return false;
        }
        for (var rule : options) {
            // A trunk looks sideways for other trunks. A roof panel beside it is not holding it up.
            if (rule.getSupport() != RequiredBlockFaceSupport.Match.IGNORED || rule.getTagId() == null
                    || rule.getTagIndex() < 0 || moving == null || moving.hasTag(rule.getTagIndex())) {
                return true;
            }
        }
        return false;
    }

    private static boolean apply(World world, ArrayList<Cell> edits, Map<Long, Block> after,
                                 ArrayList<StorageTransfer> containers, ArrayList<Fitting> fittings,
                                 Map<Long, Long> destinations) {
        int written = 0;
        boolean committed = false;
        int installed = 0;
        try {
            for (var cargo : containers) if (!cargo.lift(world)) return false;
            for (Fitting fitting : fittings) if (!fitting.settings.lift(world, fitting.from)) return false;
            for (Cell cell : edits) {
                if (!cell.matches(cell.block())) {
                    return false;
                }
                written++;
                if (!cell.write(world, after.getOrDefault(cell.pos(), AIR))) {
                    return false;
                }
            }
            // A write can notify nearby blocks. Check the final arrangement as a whole too.
            for (Cell cell : edits) {
                if (!cell.matches(after.getOrDefault(cell.pos(), AIR))) {
                    return false;
                }
            }
            for (Fitting fitting : fittings) {
                installed++;
                if (!fitting.settings.restoreMoved(world, fitting.to, destinations)) return false;
            }
            for (var cargo : containers) if (!cargo.reserve(world)) return false;
            for (var cargo : containers) if (!cargo.install(world)) return false;
            StorageTransfer.landed(world, containers);
            committed = true;
            return true;
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("A block move failed in world %s", world.getName());
            return false;
        } finally {
            if (!committed) {
                for (var cargo : containers) cargo.withdraw();
                for (int i = installed - 1; i >= 0; i--) {
                    Fitting fitting = fittings.get(i);
                    fitting.settings.withdraw(world, fitting.to);
                }
                rollback(world, edits, written);
                for (var cargo : containers) cargo.restore(world);
                for (Fitting fitting : fittings) {
                    if (!fitting.settings.restore(world, fitting.from)) {
                        LOGGER.atWarning().log("Could not restore fitting at %d in %s", fitting.from, world.getName());
                    }
                }
            }
        }
    }

    /** Include the failed write, since the server may already have changed the cell. */
    private static void rollback(World world, ArrayList<Cell> edits, int written) {
        while (written > 0) {
            Cell cell = edits.get(--written);
            try {
                if (!cell.matches(cell.block()) && !cell.write(world, cell.block())) {
                    LOGGER.atSevere().log("Could not restore block at %s in world %s", BlockPos.toString(cell.pos()), world.getName());
                }
            } catch (RuntimeException failure) {
                LOGGER.atSevere().withCause(failure).log("Block restoration failed at %s in world %s",
                    BlockPos.toString(cell.pos()), world.getName());
            }
        }
    }

    private record Cell(long pos, Ref<ChunkStore> ref, BlockSection section, Block block, boolean container,
                        @Nullable Fluid water, int level, float damage) {
        boolean passable(World world) {
            if (damage > 0) return false;
            if (block.empty()) return true;
            var type = block.type();
            var base = Blocks.withoutState(type);
            String id = base.getId();
            boolean grass = id.startsWith("Plant_Grass_") && !type.isState()
                && (type.getGathering() == null || !type.getGathering().isHarvestable());
            boolean plant = PLANTS.contains(id);
            boolean snow = "Soil_Snow_Half".equals(id);
            boolean soft = (plant || id.startsWith("Plant_Flower_") && !type.isState()
                || fixture(type) && (id.endsWith("_Torch") || id.equals("Wood_Torch_Wall") || id.endsWith("_Candle")))
                && base.getGathering() != null && base.getGathering().isSoft() && base.getGathering().getSoft() != null;
            if (container || !grass && !soft && !snow || type.getDamageToEntities() > 0
                || !plant && (type.getFarming() != null || base.getFarming() != null
                    || type.getBlockEntity() != null || base.getBlockEntity() != null)
                || Blocks.spaces(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).length != 1) return false;
            var rules = world.getGameplayConfig().getWorldConfig();
            return rules.isBlockGatheringAllowed() && rules.isBlockBreakingAllowed(type);
        }

        /** Resolve native soft drops once, only after the complete move and cargo transfer succeeded. */
        void displaced(World world) {
            if (block.empty()) return;
            Blocks.replaced(world, pos);
            dropCover(world);
        }

        void dropCover(World world) {
            var base = Blocks.withoutState(block.type());
            if (base.getId().startsWith("Plant_Grass_")) return;
            if ("Soil_Snow_Half".equals(base.getId())) {
                DroppedItems.scatter(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
                    java.util.List.of(new ItemStack(base.getId())));
                return;
            }
            var gathering = block.type().getGathering();
            var soft = gathering != null && gathering.isSoft() && gathering.getSoft() != null
                ? gathering.getSoft() : base.getGathering().getSoft();
            String table = soft.getDropListId();
            String item = soft.getItemId();
            var drops = table != null && !table.isBlank()
                ? java.util.List.copyOf(ItemModule.get().getRandomItemDrops(table))
                : java.util.List.of(new ItemStack(item == null || item.isBlank() ? base.getId() : item));
            DroppedItems.scatter(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), drops);
        }

        boolean matches(Block expected) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            return ref.isValid() && section.get(x, y, z) == expected.id()
                && section.getFiller(x, y, z) == expected.filler()
                && (expected.empty() || section.getRotationIndex(x, y, z) == expected.rotation().index());
        }

        boolean write(World world, Block next) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            // Overlapping footprints can replace an upper door cell or bed end with its origin.
            // Equal block types otherwise hide a filler-only change from the server.
            if (next.furniture() && section.get(x, y, z) == next.id()
                && section.getFiller(x, y, z) != next.filler() && !write(world, AIR)) return false;
            boolean changed = BlockOperations.setBlock(world.getChunkStore(), ref, x, y, z,
                next.id(), next.type(), next.rotation().index(), next.filler(), FLAGS);
            // Fluids belong to their original world cell, never to the block passing through.
            if (water != null && (Fluids.fluid(world, x, y, z) != water || Fluids.level(world, x, y, z) != level)
                    && !Fluids.set(world, x, y, z, water.getId(), level)) return false;
            return changed && matches(next);
        }
    }

    private record Block(int id, BlockType type, RotationTuple rotation, int filler) {
        Block(int id, BlockType type, RotationTuple rotation) {
            this(id, type, rotation, FillerBlockUtil.NO_FILLER);
        }

        boolean furniture() {
            return !empty() && FURNITURE.contains(Blocks.withoutState(type).getId());
        }

        boolean fillerCell() { return filler != FillerBlockUtil.NO_FILLER; }

        long origin(long pos) {
            return fillerCell() ? BlockPos.offset(pos, -FillerBlockUtil.unpackX(filler),
                -FillerBlockUtil.unpackY(filler), -FillerBlockUtil.unpackZ(filler)) : pos;
        }

        boolean empty() {
            return id == BlockType.EMPTY_ID;
        }

        boolean rebuildable() {
            return !empty() && REBUILDABLE.contains(Blocks.withoutState(type).getId());
        }

        @Nullable Capture fitting() {
            return empty() ? null : FITTINGS.get(Blocks.withoutState(type).getId());
        }

        @Nullable Capture pushed() {
            return empty() ? null : PUSHED.get(Blocks.withoutState(type).getId());
        }

        @Nullable Direction mount() {
            return fillerCell() ? null : BlockMotion.mount(type, rotation);
        }

        boolean trunk() {
            return !type.isState() && type.shouldIgnoreSupportWhenPlaced() && "Wood".equals(type.getGroup())
                && type.getState() != null && type.getState().getStateNames().equals(Set.of("Stripped"));
        }

        boolean needsFloor() {
            return !fillerCell() && fullFloor() && (Blocks.withoutState(type).getId().startsWith("Soil_")
                || Blocks.withoutState(type).getBlockEntity() != null);
        }

        boolean fullFloor() {
            if (!type.hasSupport()) return false;
            var rules = type.getSupport(rotation.index());
            var down = rules == null ? null : rules.get(BlockFace.DOWN);
            return down != null && rules.size() == 1 && down.length == 1 && "Full".equals(down[0].getFaceType())
                && down[0].getTagId() == null && down[0].getBlockTypeId() == null && down[0].getBlockSetId() == null;
        }

        boolean simpleShape() {
            return buildingShape(type) || trunk();
        }

        boolean movable(boolean bare) {
            boolean settings = fitting() != null || bare && pushed() != null;
            if (empty() || type.getMaterial() != BlockMaterial.Solid
                    || type.getBench() != null || type.getFarming() != null && !CULTIVATED.contains(Blocks.withoutState(type).getId())
                    || (type.hasSupport() && !(needsFloor() && Blocks.withoutState(type).getId().startsWith("Soil_")) && !trunk())
                    || type.getSeats() != null || type.getBeds() != null
                    || type.getFallingBlockSettings() != null || type.getExplosionConfig() != null
                    || type.getDamageToEntities() > 0
                    || type.isTrigger() || type.getTickProcedure() != null
                    || !passiveSurface(type)
                    || (type.getInteractions() != null && !type.getInteractions().isEmpty() && !rebuildable() && !settings)
                    || (!simpleShape() && !rebuildable() && !settings)) {
                return false;
            }
            float hardness = BlockBreaking.hardness(type);
            if (hardness < 0 || (hardness == 0 && (!type.isCubeDrawType() || type.hasSupport()))) {
                return false;
            }
            var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
            return boxes != null && !boxes.protrudesUnitBox();
        }

        Block turn(Direction axis, int steps) {
            if ((steps & 3) == 0) return this;
            var frame = AxialRotation.about(axis);
            int next = filler;
            if (fillerCell()) {
                // Native furniture stays upright. Rotate its horizontal offset about the origin.
                var east = frame.turn(Direction.EAST, steps);
                var south = frame.turn(Direction.SOUTH, steps);
                int dx = FillerBlockUtil.unpackX(filler), dz = FillerBlockUtil.unpackZ(filler);
                next = FillerBlockUtil.pack(dx * east.dx + dz * south.dx, FillerBlockUtil.unpackY(filler),
                    dx * east.dz + dz * south.dz);
            }
            return new Block(id, type, frame.turn(rotation, steps), next);
        }
    }
}
