package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.WorkBlocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Every edit runs on the world thread with the actual player's gathering permissions. */
final class FieldHarvest {
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;

    private FieldHarvest() {}

    private static boolean removable(World world, long pos, BlockType block) {
        return WorkBlocks.ordinary(block) && EquipmentWork.plain(world, pos, block)
            && !EquipmentWork.supportsNeighbour(world, pos, block);
    }

    /** A specimen cut replaces the normal drops with exactly one placeable block. */
    private static boolean specimen(World world, Ref<EntityStore> ref, ItemStack stack, int x, int y, int z,
                                    BlockType block, BooleanSupplier authorized) {
        long pos = BlockPos.pack(x, y, z);
        if (!ref.isValid() || !EquipmentWork.permitted(world, ref, stack, x, y, z, block)
                || !removable(world, pos, block)) return false;
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null) return false;
        var grid = world.getChunkStore();
        var event = new BreakBlockEvent(grid, stack, new Vector3i(x, y, z), block);
        ref.getStore().invoke(ref, event);
        if (event.isCancelled() || !section.isValid() || event.getChunkGrid() != grid || event.getBlockType() != block
            || !new Vector3i(x, y, z).equals(event.getTargetBlock()) || !ref.isValid()
            || !stack.equals(event.getItemInHand()) || !EquipmentWork.permitted(world, ref, stack, x, y, z, block)
            || !authorized.getAsBoolean()
            || !removable(world, pos, block)) return false;
        if (!BlockOperations.setBlock(grid, section, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, FLAGS) || Blocks.type(world, x, y, z) != BlockType.EMPTY) {
            return false;
        }
        DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(block.getItem().getId()));
        ParticleUtil.spawnParticleEffect("Circuitry_Mining_Impact", new Vector3d(x + .5, y + .5, z + .5), ref.getStore());
        return true;
    }

    @Nullable
    static EquipmentWork.Cut measure(World world, int x, int y, int z, boolean pick) {
        var block = Blocks.type(world, x, y, z);
        if (!WorkBlocks.ordinary(block)) return null;
        var tool = EquipmentWork.head(block, "Tool_Pickaxe_Mithril");
        if (tool == null) tool = EquipmentWork.head(block, "Tool_Shovel_Cobalt");
        if (!pick && tool == null) tool = EquipmentWork.head(block, "Tool_Hatchet_Iron");
        return tool == null ? null : new EquipmentWork.Cut(BlockPos.pack(x, y, z), block, tool, 0);
    }

    static boolean axeMaterial(BlockType block) {
        var gathering = block.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        return breaking != null && ("Woods".equals(breaking.getGatherType()) || "Benches".equals(breaking.getGatherType()))
            && EquipmentWork.head(block, "Tool_Hatchet_Mithril") != null;
    }

    static boolean chop(World world, Ref<EntityStore> player, ItemStack held, long pos, BlockType block) {
        if (!axeMaterial(block) || !WorkBlocks.ordinary(block) || EquipmentWork.supportsNeighbour(world, pos, block)) return false;
        var head = EquipmentWork.head(block, "Tool_Hatchet_Mithril");
        return head != null && new EquipmentWork.Cut(pos, block, head, 0).harvest(world, player, player.getStore(), held);
    }

    static boolean pick(World world, Ref<EntityStore> ref, ItemStack held, Vector3i at, Vector3i face,
                        boolean crouching, BooleanSupplier authorized) {
        var cut = measure(world, at.x, at.y, at.z, true);
        if (cut == null) return false;
        boolean area = FieldTools.area(held);
        var block = cut.type();
        if (!area && block.getItem() != null && block.getId().equals(block.getItem().getBlockId())) {
            return specimen(world, ref, held, at.x, at.y, at.z, block, authorized);
        }
        if (!cut.harvest(world, ref, ref.getStore(), held)) return false;
        if (area && !crouching) {
            for (int a = -1; a <= 1; a++) {
                for (int b = -1; b <= 1; b++) {
                    if (a == 0 && b == 0) continue;
                    if (!authorized.getAsBoolean()) return true;
                    var more = measure(world, at.x + (face.x != 0 ? 0 : a),
                        at.y + (face.y != 0 ? 0 : face.x != 0 ? a : b), at.z + (face.z != 0 ? 0 : b), true);
                    if (more != null) more.harvest(world, ref, ref.getStore(), held);
                }
            }
        }
        return true;
    }

    /** A wave moves between patches up to three cells apart. A per-tick budget bounds dense meadows. */
    static final class Wave {
        private final Vector3i origin;
        private final ItemStack held;
        private final ArrayDeque<Long> open = new ArrayDeque<>();
        private final LongOpenHashSet seen = new LongOpenHashSet();
        private final LongOpenHashSet examined = new LongOpenHashSet();

        Wave(Vector3i start, ItemStack held) {
            this.origin = new Vector3i(start);
            this.held = held;
            spread(start.x, start.y, start.z);
        }

        private boolean inRange(int x, int y, int z) {
            return Math.abs(x - origin.x) + Math.abs(y - origin.y) + Math.abs(z - origin.z) < 20;
        }

        private void spread(int x, int y, int z) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        if (!inRange(x + dx, y + dy, z + dz)) continue;
                        long pos = BlockPos.pack(x + dx, y + dy, z + dz);
                        if (seen.add(pos)) open.addLast(pos);
                    }
                }
            }
        }

        boolean advance(World world, Ref<EntityStore> player) {
            for (int i = 0; i < 256 && !open.isEmpty() && player.isValid(); i++) {
                long pos = open.removeFirst();
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                if (examined.contains(pos)) continue;
                var plant = WildPlant.find(world, pos);
                if (plant == null) continue;
                // Both halves can already be queued. Never retry a veto or a listener's replacement.
                boolean fresh = true;
                for (long cell : plant.spaces()) {
                    if (!examined.add(cell) || !inRange(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))) fresh = false;
                }
                if (fresh && plant.clear(world, player, held)) {
                    ParticleUtil.spawnParticleEffect("Circuitry_Mining_Impact", new Vector3d(x + .5, y + .5, z + .5),
                        world.getEntityStore().getStore());
                    spread(x, y, z);
                    break;
                }
            }
            return open.isEmpty();
        }
    }
}
