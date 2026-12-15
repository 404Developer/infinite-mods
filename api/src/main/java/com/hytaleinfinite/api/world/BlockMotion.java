package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Creatures;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Moves inert, single-cell building blocks together on the world thread. All positions use
 * {@link BlockPos}. The caller chooses the assembly, checks its path and handles any moving
 * mechanism. This class checks every source and landing space before writing any of them.
 */
public final class BlockMotion {
    /** An upper bound on work per operation. A particular machine may carry fewer blocks. */
    public static final int MAX_BLOCKS = 256;

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
        | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
        | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;
    private static final Block AIR = new Block(BlockType.EMPTY_ID, BlockType.EMPTY, RotationTuple.NONE);

    private BlockMotion() {}

    /** Whether this source can be included in a move. Attachment and destination checks follow in move. */
    public static boolean movable(@Nonnull World world, long pos) {
        Cell cell = read(world, pos);
        return cell != null && cell.block().movable();
    }

    /** Whether a player or creature intersects this cell. Use this before extending a head. */
    public static boolean occupied(@Nonnull World world, long pos) {
        if (!world.isInThread()) {
            return true;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Vector3d low = new Vector3d(x, y, z);
        Vector3d high = new Vector3d(x + 1, y + 1, z + 1);
        if (!Creatures.touching(world, low, high).isEmpty()) {
            return true;
        }
        // A player may have teleported here since the last spatial index update.
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store && Creatures.isIn(store, ref, low, high)) {
                return true;
            }
        }
        return false;
    }

    /** Strict empty space. Plants, fluids, equipment, occupants and unloaded cells all obstruct movement. */
    public static boolean clear(@Nonnull World world, long pos) {
        Cell cell = read(world, pos);
        return cell != null && cell.block().empty() && !occupied(world, pos);
    }

    /** Shift a nonempty set of distinct cells one space. The order of the array does not matter. */
    public static boolean translate(@Nonnull World world, @Nonnull long[] blocks, @Nonnull Direction direction) {
        if (blocks.length == 0 || blocks.length > MAX_BLOCKS) {
            return false;
        }
        Map<Long, Long> destinations = HashMap.newHashMap(blocks.length);
        for (long pos : blocks) {
            long next = BlockPos.offset(pos, direction);
            if (BlockPos.x(next) - BlockPos.x(pos) != direction.dx || BlockPos.z(next) - BlockPos.z(pos) != direction.dz
                    || destinations.put(pos, next) != null) {
                return false;
            }
        }
        return move(world, destinations, 0);
    }

    /**
     * Install each source at the caller's destination, turning its orientation around world Y.
     * One positive quarter turn sends +Z to +X. Cycles, overlaps and fixed pivots are allowed.
     * Refuses competing writes, blocked or unloaded cells and changes that could detach a neighbour.
     * Returns true only if the complete destination layout is present.
     */
    public static boolean move(@Nonnull World world, @Nonnull Map<Long, Long> destinations, int quarterTurns) {
        if (!canEdit(world) || destinations.isEmpty() || destinations.size() > MAX_BLOCKS) {
            return false;
        }
        // Capture all the sources first. A cell can be both a destination and a source.
        Map<Long, Cell> before = new TreeMap<>();
        Map<Long, Block> after = HashMap.newHashMap(destinations.size());
        for (var entry : destinations.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                return false;
            }
            long from = entry.getKey();
            Cell source = read(world, from);
            if (source == null || !source.block().movable() || before.put(from, source) != null) {
                return false;
            }
            Block turned = source.block().turn(quarterTurns);
            if (after.put(entry.getValue(), turned) != null) {
                return false;
            }
        }
        for (long to : after.keySet()) {
            if (!before.containsKey(to)) {
                Cell target = read(world, to);
                if (target == null || !target.block().empty()) {
                    return false;
                }
                before.put(to, target);
            }
            if (occupied(world, to)) {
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
            if (!cell.block().empty() && supportsNeighbour(world, cell.pos(), before)) {
                return false;
            }
            edits.add(cell);
        }
        return apply(world, edits, after);
    }

    @SuppressWarnings("deprecation") // Store.isProcessing guards mutations while the chunk store is iterating.
    private static boolean canEdit(World world) {
        return world.isInThread() && !world.getChunkStore().getStore().isProcessing();
    }

    /** Read the exact saved id and orientation, refusing anything that needs more data to rebuild. */
    @Nullable
    private static Cell read(World world, long pos) {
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
        if (section == null || section.getFiller(index) != FillerBlockUtil.NO_FILLER
                || (data != null && data.hasBlockComponents(index))
                || (fluids != null && fluids.getFluidId(x, y, z) != Fluid.EMPTY_ID)
                || (health != null && (health.isDamaged(index) || health.isFragile(index)))
                || Assemblies.base(world, pos) != pos || Assemblies.parts(world, pos).length != 0) {
            return null;
        }
        int id = section.get(index);
        BlockType type = BlockType.getAssetMap().getAsset(id);
        if (type == null || type.isUnknown()) {
            return null;
        }
        return new Cell(pos, ref, section, new Block(id, type, section.getRotation(index)));
    }

    private static boolean inBounds(World world, int x, int y, int z) {
        return y >= 0 && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
            ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
    }

    /** Check the face pointing back toward the changing cell, including rotated supports. */
    private static boolean supportsNeighbour(World world, long pos, Map<Long, Cell> assembly) {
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
            if (neighbourType.hasSupport()) {
                var needs = neighbourType.getSupport(section.getRotationIndex(x, y, z));
                if (needs != null && needs.containsKey(face)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean apply(World world, ArrayList<Cell> edits, Map<Long, Block> after) {
        int written = 0;
        try {
            for (Cell cell : edits) {
                if (!cell.matches(cell.block())) {
                    return rollback(world, edits, written);
                }
                written++;
                if (!cell.write(world, after.getOrDefault(cell.pos(), AIR))) {
                    return rollback(world, edits, written);
                }
            }
            // A write can notify nearby blocks. Check the final arrangement as a whole too.
            for (Cell cell : edits) {
                if (!cell.matches(after.getOrDefault(cell.pos(), AIR))) {
                    return rollback(world, edits, written);
                }
            }
            return true;
        } catch (RuntimeException failure) {
            LOGGER.atWarning().withCause(failure).log("A block move failed in world %s", world.getName());
            return rollback(world, edits, written);
        }
    }

    /** Include the failed write, since the server may already have changed the cell. */
    private static boolean rollback(World world, ArrayList<Cell> edits, int written) {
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
        return false;
    }

    private record Cell(long pos, Ref<ChunkStore> ref, BlockSection section, Block block) {
        boolean matches(Block expected) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            return ref.isValid() && section.get(x, y, z) == expected.id()
                && section.getFiller(x, y, z) == FillerBlockUtil.NO_FILLER
                && (expected.empty() || section.getRotationIndex(x, y, z) == expected.rotation().index());
        }

        boolean write(World world, Block next) {
            return BlockOperations.setBlock(world.getChunkStore(), ref, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
                next.id(), next.type(), next.rotation().index(), FillerBlockUtil.NO_FILLER, FLAGS) && matches(next);
        }
    }

    private record Block(int id, BlockType type, RotationTuple rotation) {
        boolean empty() {
            return id == BlockType.EMPTY_ID;
        }

        boolean movable() {
            if (empty() || type.getMaterial() != BlockMaterial.Solid || type.isState() || type.getBlockEntity() != null
                    || type.getBench() != null || type.getFarming() != null || type.hasSupport()
                    || type.getSeats() != null || type.getBeds() != null
                    || type.getFallingBlockSettings() != null || type.getExplosionConfig() != null
                    || type.getConnectedBlockRuleSet() != null || type.getDamageToEntities() > 0
                    || type.isTrigger() || type.getTickProcedure() != null || type.getRandomTickProcedure() != null
                    || (type.getInteractions() != null && !type.getInteractions().isEmpty())
                    || (type.getState() != null && !type.getState().getStateNames().isEmpty())
                    || BlockBreaking.hardness(type) <= 0) {
                return false;
            }
            var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
            return boxes != null && !boxes.protrudesUnitBox();
        }

        Block turn(int steps) {
            if ((steps & 3) == 0) {
                return this;
            }
            // World yaw is the outer rotation. Keeping pitch and roll also preserves the
            // exact saved tuple over a full turn when two tuples have the same orientation.
            Rotation yaw = rotation.yaw().add(Rotation.ofDegrees(90 * (steps & 3)));
            return new Block(id, type, RotationTuple.of(yaw, rotation.pitch(), rotation.roll()));
        }
    }
}
