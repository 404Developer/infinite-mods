package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemTool;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.TreePlants;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import com.hytaleinfinite.circuitry.machine.WorkBlocks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Survey the loaded cells at the moment of use. No cached targets or background breaking jobs. */
public final class EquipmentWork {
    private static final int REACH = 5;
    private static final int SEAM = 9;

    private EquipmentWork() {}

    public static double reach(@Nullable AugmentProfile profile) {
        if (profile == null) return REACH;
        double range = profile.active(Implant.REACH) ? REACH * 1.3 : REACH;
        return profile.active(Implant.DISTANT) ? range * 2 : range;
    }

    /** Only the extra reach of a fitted arm. Keep native tools, protection events and gathering power. */
    public record Extended(short slot, ItemStack held, Vector3i at, BlockType material) {
        @Nullable
        public static Extended aim(World world, Ref<EntityStore> ref, AugmentProfile profile) {
            double distance = reach(profile);
            if (distance <= REACH || !world.isInThread() || !ref.isValid()) return null;
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            if (bar == null || bar.getActiveSlot() < 0) return null;
            short slot = bar.getActiveSlot();
            var held = bar.getInventory().getItemStack(slot);
            if (ItemStack.isEmpty(held) || held.getMaxDurability() > 0 && held.isBroken()) return null;
            var id = held.getItemId();
            if (!(id.startsWith("Tool_Pickaxe_") || id.startsWith("Tool_Hatchet_") || id.startsWith("Tool_Shovel_"))) return null;
            var look = TargetUtil.getLook(ref, ref.getStore());
            var eye = look.getPosition();
            if (!validRay(eye, look.getDirection())) return null;
            var hit = FieldRay.aim(world, ref, eye, look.getDirection(), distance);
            var at = hit.block();
            if (at == null || hit.end().distanceSquared(eye) <= REACH * REACH) return null;
            var material = Blocks.type(world, at.x, at.y, at.z);
            return material != null && head(material, id) != null ? new Extended(slot, held, at, material) : null;
        }

        public boolean strike(World world, Ref<EntityStore> ref, AugmentProfile profile) {
            if (!equals(aim(world, ref, profile))) return false;
            var store = ref.getStore();
            var player = store.getComponent(ref, Player.getComponentType());
            var section = Blocks.sectionRef(world, at.x, at.y, at.z);
            if (player == null || section == null || !plain(world, BlockPos.pack(at.x, at.y, at.z), material)) return false;
            var hand = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()).getInventory();
            boolean wear = player.getGameMode() != GameMode.Creative && held.getMaxDurability() > 0;
            if (!BlockHarvestUtils.performBlockDamage(ref, ref, new Vector3i(at), held, held.getItem().getTool(),
                    null, false, 1f, 0, false, section, store, world.getChunkStore().getStore())) return false;
            if (wear && ref.isValid()) {
                Equipment.replace(hand, slot, held, held.withDurability(Math.max(0, held.getDurability() - 1)));
            }
            return true;
        }
    }

    /** Bad aim data is not a request to run the motor in open air. */
    public static boolean validRay(Vector3d eye, Vector3d aim) {
        double length = aim.lengthSquared();
        return eye.isFinite() && Double.isFinite(length) && length >= 1e-8;
    }

    /** Traverse the server's eye ray, stopping on a missing section, fluid or the first non-air cell. */
    @Nullable
    public static Vector3i target(World world, Vector3d eye, Vector3d aim) {
        return target(world, eye, aim, REACH);
    }

    @Nullable
    static Vector3i target(World world, Vector3d eye, Vector3d aim, double reach) {
        if (!world.isInThread() || !validRay(eye, aim)) {
            return null;
        }
        Vector3d ray = new Vector3d(aim).normalize();
        int x = (int) Math.floor(eye.x), y = (int) Math.floor(eye.y), z = (int) Math.floor(eye.z);
        double tx = firstFace(x, eye.x, ray.x), ty = firstFace(y, eye.y, ray.y), tz = firstFace(z, eye.z, ray.z);
        for (double distance = 0; distance <= reach;) {
            if (y < 1 || !inBounds(world, x, y, z)) {
                return null;
            }
            var here = Blocks.type(world, x, y, z);
            if (here == null || Fluids.fluid(world, x, y, z) != null) {
                return null;
            }
            if (here != BlockType.EMPTY) {
                return new Vector3i(x, y, z);
            }
            distance = Math.min(tx, Math.min(ty, tz));
            if (distance == tx) {
                x += ray.x > 0 ? 1 : -1;
                tx += Math.abs(1 / ray.x);
            }
            if (distance == ty) {
                y += ray.y > 0 ? 1 : -1;
                ty += Math.abs(1 / ray.y);
            }
            if (distance == tz) {
                z += ray.z > 0 ? 1 : -1;
                tz += Math.abs(1 / ray.z);
            }
        }
        return null;
    }

    private static double firstFace(int cell, double p, double v) {
        return v == 0 ? Double.POSITIVE_INFINITY : (cell + (v > 0 ? 1 : 0) - p) / v;
    }

    private static boolean inBounds(World world, int x, int y, int z) {
        long packed = BlockPos.pack(x, y, z);
        return y >= 0 && BlockPos.y(packed) == y && BlockPos.x(packed) == x && BlockPos.z(packed) == z
            && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x),
                ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
    }

    /** Read-only preview. Executing a stroke always requires a fresh survey and the actual player. */
    public record Estimate(int blocks, long cost) {}

    public static Estimate preview(World world, ItemStack stack, Vector3i at) {
        var cuts = plan(world, stack, at);
        return new Estimate(cuts.size(), Equipment.operatingCost(stack, cost(cuts)));
    }

    static long cost(List<Cut> cuts) {
        long sum = 0;
        for (var cut : cuts) {
            sum += cut.cost;
        }
        return sum;
    }

    /** Queued axe cuts and synchronous tool callbacks must still see the original
     * orientation and native plant, even if the block ID has not changed. */
    private record Timber(int rotation, @Nullable Ref<ChunkStore> source) {
        static Timber read(World world, long p) {
            int x = BlockPos.x(p), y = BlockPos.y(p), z = BlockPos.z(p);
            return new Timber(Blocks.rotation(world, x, y, z).index(), BlockModule.getBlockEntity(world, x, y, z));
        }
    }

    record Cut(long pos, BlockType type, ItemTool tool, int cost, @Nullable Set<Long> stems,
               @Nullable DrillFixture fixture, @Nullable Timber timber) {
        Cut(long pos, BlockType type, ItemTool tool, int cost) { this(pos, type, tool, cost, null, null, null); }
        Cut(long pos, BlockType type, ItemTool tool, int cost, Set<Long> stems) {
            this(pos, type, tool, cost, stems, null, null);
        }

        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }

        private boolean unchanged(World world) {
            return (timber == null || timber.equals(Timber.read(world, pos)))
                && plain(world, pos, type, timber != null);
        }

        boolean standing(World world) {
            return unchanged(world) && !playerAbove(world) && !supportsNeighbour(world, pos, type, true);
        }

        /** Keep the player attached to every block's native damage, protection and drop events. */
        boolean harvest(World world, Ref<EntityStore> player, ComponentAccessor<EntityStore> entities, ItemStack held) {
            var kind = Equipment.of(held);
            boolean timber = kind == Equipment.FORESTRY || FieldTools.AXE.equals(held.getItemId());
            if (!permitted(world, player, held, x(), y(), z(), type) || !unchanged(world)
                    || playerAbove(world) || stems != null && !naturalLeaf(world, pos, stems)
                    || (timber || kind == Equipment.DRILL || FieldTools.PICK.equals(held.getItemId()))
                        && supportsNeighbour(world, pos, type, timber)) {
                return false;
            }
            var section = Blocks.sectionRef(world, x(), y(), z());
            if (section == null) {
                return false;
            }
            var loot = RuneHarvest.inspect(type, held, null);
            if (loot != null) return RuneHarvest.cut(world, player, entities, held, this, loot);
            BlockHarvestUtils.performBlockDamage(player, player, new Vector3i(x(), y(), z()), held, tool, null,
                false, 100f, 0, false, section, entities, world.getChunkStore().getStore());
            return Blocks.type(world, x(), y(), z()) == BlockType.EMPTY;
        }

        /** A player may have stepped or teleported here since the spatial index was last refreshed. */
        private boolean playerAbove(World world) {
            var store = world.getEntityStore().getStore();
            var min = new Vector3d(x(), y(), z());
            var max = new Vector3d(x() + 1, y() + 2, z() + 1);
            for (var player : world.getPlayerRefs()) {
                var ref = player.getReference();
                if (ref != null && ref.isValid() && ref.getStore() == store && Creatures.isIn(store, ref, min, max)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Check the same block claim for a basic hand cut, a paid motor stroke and an enchanted harvest. */
    static boolean permitted(World world, Ref<EntityStore> actor, ItemStack tool, int x, int y, int z, BlockType block) {
        if (!MachinePermissions.registered()) return true;
        if (!actor.isValid()) return false;
        var owner = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        return owner != null && MachinePermissions.check(new MachinePermissions.Contact(world, owner.getUuid(), x, y, z,
            Direction.DOWN, MachinePermissions.Kind.BREAK, tool.getItemId(), block, tool, "")) != MachinePermissions.Decision.DENY
            && actor.equals(ChargeStations.live(world, owner)) && Blocks.type(world, x, y, z) == block;
    }

    static List<Cut> plan(World world, ItemStack stack, @Nullable Vector3i at) {
        return plan(world, stack, at, null);
    }

    static List<Cut> plan(World world, ItemStack stack, @Nullable Vector3i at, @Nullable UUID builder) {
        var kind = Equipment.of(stack);
        if (kind == null || !kind.tool() || at == null || at.y < 1 || !world.isInThread()
                || !inBounds(world, at.x, at.y, at.z) || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) {
            return List.of();
        }
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (block == null || block == BlockType.EMPTY || block.isUnknown()) {
            return List.of();
        }
        boolean group = Equipment.alternate(stack);
        return kind == Equipment.DRILL ? drill(world, pos, block, group, builder) : timber(world, pos, block, group);
    }

    public static boolean plain(World world, long pos, BlockType block) {
        return plain(world, pos, block, false);
    }

    private static boolean plain(World world, long pos, BlockType block, boolean timber) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        boolean fruit = timber && TreePlants.fruit(world, pos, block);
        if (y < 1 || !inBounds(world, x, y, z) || Blocks.type(world, x, y, z) != block
                || !fruit && (block.isState() || block.getBlockEntity() != null) || BlockBreaking.hardness(block) < 0
                || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(block)
                || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
                || Blocks.base(world, x, y, z) != pos || Blocks.spaces(world, x, y, z).length != 1
                || !fruit && BlockModule.getBlockEntity(world, x, y, z) != null && !(timber && TreePlants.grown(world, pos, block))
                || Fluids.fluid(world, x, y, z) != null) {
            return false;
        }
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null) {
            return false;
        }
        var physics = world.getChunkStore().getStore().getComponent(section, BlockPhysics.getComponentType());
        int mask = ChunkUtil.SIZE_MASK;
        if (physics != null && physics.isDeco(x & mask, y & mask, z & mask)) {
            return false;
        }
        // Protect anyone standing over the block, including the operator.
        return Creatures.touching(world, new Vector3d(x, y, z), new Vector3d(x + 1, y + 2, z + 1)).isEmpty();
    }

    @Nullable
    static ItemTool head(BlockType block, String item) {
        var gathering = block.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        var measure = Item.getAssetMap().getAsset(item);
        var tool = measure == null ? null : measure.getTool();
        if (breaking != null && tool != null && tool.getSpecs() != null) {
            for (var spec : tool.getSpecs()) {
                if (spec.getGatherType() != null && spec.getGatherType().equals(breaking.getGatherType())
                        && !spec.isIncorrect() && spec.getQuality() >= breaking.getQuality() && spec.getPower() > 0) {
                    return tool;
                }
            }
        }
        return null;
    }

    private static int price(BlockType block) {
        return Math.max(1, (int) Math.ceil(10 * BlockBreaking.hardness(block)));
    }

    /** A neighbouring liquid or free-standing fixture is harmless. Keep the actual floor and anchors. */
    public static boolean supportsNeighbour(World world, long pos, BlockType block) {
        return supportsNeighbour(world, pos, block, false);
    }

    private static boolean supportsNeighbour(World world, long pos, BlockType block, boolean timber) {
        return supportsNeighbour(world, pos, block, timber, false);
    }

    private static boolean supportsNeighbour(World world, long pos, BlockType block, boolean timber, boolean fruitFirst) {
        if (BlockMotion.occupied(world, pos) || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return true;
        for (var face : BlockFace.VALUES) {
            var d = face.getDirection();
            int x = BlockPos.x(pos) - d.x(), y = BlockPos.y(pos) - d.y(), z = BlockPos.z(pos) - d.z();
            var adjacent = Blocks.type(world, x, y, z);
            if (adjacent == null || adjacent.isUnknown()) return true;
            if (adjacent == BlockType.EMPTY || adjacent.getId().startsWith("Plant_Grass_")) continue;
            if (fruitFirst && face == BlockFace.DOWN && TreePlants.fruit(world, BlockPos.pack(x, y, z), adjacent)) continue;
            // The tree survey already accounts for natural branches and foliage. A container or
            // workbench mounted on a trunk still needs its support, even for a single-log cut.
            boolean fixture = adjacent.getBlockEntity() != null || adjacent.getBench() != null
                || BlockModule.getBlockEntity(world, x, y, z) != null;
            // A broad grown oak has side trunks supporting its original sapling cell.
            // Only the native farm-only trunk can behave like ordinary wood here.
            if (timber && (!fixture || TreePlants.grown(world, BlockPos.pack(x, y, z), adjacent))) continue;
            if (face == BlockFace.DOWN && (fixture || !WorkBlocks.ordinary(adjacent))
                    || BlockMotion.dependsOn(world, x, y, z, adjacent, Blocks.rotation(world, x, y, z).index(), face, block)) return true;
        }
        return false;
    }

    @Nullable
    private static BlockType dry(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return !inBounds(world, x, y, z) || Fluids.fluid(world, x, y, z) != null ? null : Blocks.type(world, x, y, z);
    }

    /** Natural ore blocks only. Resource nodes and deep seams have their own extraction rules. */
    public static boolean naturalOre(String id) {
        return id.startsWith("Ore_") || id.equals("Circuitry_Uranium_Ore");
    }

    /** The optional seam follows only this exact ore through shared faces, never across a gap. */
    private static List<Cut> drill(World world, long origin, BlockType block, boolean group, @Nullable UUID builder) {
        if (!WorkBlocks.ordinary(block)) {
            if (group) return List.of();
            var fixture = DrillFixture.inspect(world, origin, builder);
            if (fixture == null) return List.of();
            var base = fixture.material();
            var tool = head(base, "Tool_Pickaxe_Mithril");
            if (tool == null) tool = head(base, "Tool_Shovel_Cobalt");
            if (tool == null) return List.of();
            return List.of(new Cut(origin, block, tool, price(base), null, fixture, null));
        }
        boolean ore = naturalOre(block.getId());
        var head = head(block, "Tool_Pickaxe_Mithril");
        if (head == null) head = head(block, "Tool_Shovel_Cobalt");
        if (head == null) {
            return List.of();
        }
        var seen = new HashSet<Long>();
        var pending = new ArrayDeque<Long>();
        var cuts = new ArrayList<Cut>();
        pending.add(origin);
        seen.add(origin);
        while (!pending.isEmpty() && cuts.size() < SEAM) {
            long pos = pending.removeFirst();
            if (!plain(world, pos, block) || supportsNeighbour(world, pos, block)) {
                return List.of();
            }
            if (group && ore) for (var side : Direction.ALL) {
                long neighbour = BlockPos.offset(pos, side);
                if (within(neighbour, origin, 2, 2) && seen.add(neighbour) && dry(world, neighbour) == block) {
                    pending.addLast(neighbour);
                }
            }
            cuts.add(new Cut(pos, block, head, price(block)));
        }
        return cuts;
    }

    private static boolean within(long pos, long origin, int radius, int height) {
        return Math.abs(BlockPos.x(pos) - BlockPos.x(origin)) <= radius
            && Math.abs(BlockPos.y(pos) - BlockPos.y(origin)) <= height
            && Math.abs(BlockPos.z(pos) - BlockPos.z(origin)) <= radius;
    }

    static List<Cut> timber(World world, long root, BlockType block, boolean group) {
        if (!TreeSurvey.trunk(block.getId())) return List.of();
        List<Long> logs = List.of(root);
        List<Long> leaves = List.of();
        if (group) {
            var tree = TreeSurvey.scan(root, root, pos -> {
                var type = dry(world, pos);
                return type == null || type.isUnknown() ? null : type == BlockType.EMPTY ? "" : type.getId();
            });
            if (tree == null || tree.foliage().isEmpty() || tree.wood().size() < 2 || !tree.naturalGrain(world)) return List.of();
            logs = tree.wood();
            leaves = tree.foliage();
        }
        var cuts = new ArrayList<Cut>();
        var fruit = new ArrayList<Cut>();
        for (long pos : logs) {
            var wood = dry(world, pos);
            boolean berries = group && pos != root && TreePlants.crystal(wood);
            if (wood == null || !plain(world, pos, wood, true) || supportsNeighbour(world, pos, wood, true, berries)) {
                return List.of();
            }
            var head = head(wood, "Tool_Hatchet_Iron");
            if (head == null) return List.of();
            cuts.add(new Cut(pos, wood, head, pos == root ? price(wood) : 5, null, null, Timber.read(world, pos)));
            if (berries) {
                long above = BlockPos.offset(pos, Direction.UP);
                var bush = dry(world, above);
                if (TreePlants.winterBush(bush)) {
                    if (!plain(world, above, bush, true) || supportsNeighbour(world, above, bush, true)) return List.of();
                    fruit.add(new Cut(above, bush, head, 0, null, null, Timber.read(world, above)));
                }
            }
        }
        // The root must be permitted before any extra cuts.
        cuts.subList(1, cuts.size()).sort(Comparator.comparingInt(Cut::y).reversed());
        if (!leaves.isEmpty()) {
            var wood = new HashSet<>(logs);
            var attached = new HashSet<>(logs);
            var crown = new ArrayList<Cut>();
            // TreeSurvey lists unshared foliage from the stem out. Never follow a route
            // through protected cells to a roof or hedge on the other side of a building.
            for (long pos : leaves) {
                var leaf = dry(world, pos);
                if (BlockPos.y(pos) < BlockPos.y(root) || leaf == null || leaf.getGathering() == null
                        || !leaf.getGathering().isSoft() || !plain(world, pos, leaf)
                        || !naturalLeaf(world, pos, wood) || supportsNeighbour(world, pos, leaf, true)) continue;
                for (var side : Direction.ALL) {
                    if (attached.contains(BlockPos.offset(pos, side))) {
                        attached.add(pos);
                        // The timber charge covers its foliage. Charging per leaf would make
                        // the largest natural crowns impossible to fell with a full battery.
                        crown.add(new Cut(pos, leaf, cuts.getFirst().tool(), 0, wood));
                        break;
                    }
                }
            }
            // Work inwards while branches still support the canopy. Native tool damage
            // handles each leaf's drop table and break veto exactly like the trunk.
            cuts.addAll(1, crown.reversed());
        }
        // Native claims, break events and immediate support checks apply to the bush
        // separately. Its supporting trunk is still guarded until the bush is actually gone.
        cuts.addAll(1, fruit);
        return cuts;
    }

    /** A queued axe must still leave any new building, fixture or neighbouring tree intact. */
    private static boolean naturalLeaf(World world, long pos, Set<Long> stems) {
        for (var side : Direction.ALL) {
            long neighbour = BlockPos.offset(pos, side);
            var block = dry(world, neighbour);
            if (block == null) return false;
            if (block == BlockType.EMPTY) continue;
            String id = block.getId();
            if (id.startsWith("Plant_Leaves_") && !id.endsWith("_Floor")) continue;
            if (!stems.contains(neighbour) || !(TreeSurvey.trunk(id) || id.contains("_Branch_"))) return false;
        }
        return true;
    }
}
