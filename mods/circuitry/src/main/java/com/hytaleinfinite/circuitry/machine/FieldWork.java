package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockTypeFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CropGrowth;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.api.world.TreeGrowth;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import com.hytaleinfinite.circuitry.storage.IndustrialStorage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Forward-facing plots. A saved cursor is an index, never permission to edit a saved world position. */
final class FieldWork {
    private static final int SEARCH = 32;
    private static final String SPIRAL_ROOTS = "Wood_Spiral_Roots";
    private static final int BREAK_COST = 15 * 8 + 40 * 128;
    private static final double BREAK_SECONDS = 2.75;
    private static final Set<String> TERRAIN = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Marble", "Rock_Slate",
        "Rock_Sandstone", "Soil_Dirt", "Soil_Grass", "Soil_Sand", "Soil_Clay");

    private FieldWork() {}

    /** Quarry shortens both travel and the cut. Only the cut depends on material hardness.
     * The eightfold drive and its electrical cost are applied separately by the controller. */
    private static double breakSeconds(FieldMachine machine, BlockType block) {
        if (!machine.quarry()) return BREAK_SECONDS;
        float hardness = BlockBreaking.hardness(block);
        double resistance = hardness >= 0 && Float.isFinite(hardness) ? Math.sqrt(Math.min(hardness, 100)) : 1;
        return .15 * (15 + 40 * resistance) / 20;
    }

    record Cell(long pos, BlockType block, @Nullable Fluid fluid, int level, @Nullable Ref<ChunkStore> source,
                RotationTuple rotation, @Nullable PlacedByInteractionComponent placement) {
        Cell(long pos, BlockType block) { this(pos, block, null, 0); }
        Cell(long pos, BlockType block, @Nullable Fluid fluid, int level) {
            this(pos, block, fluid, level, null, RotationTuple.NONE, null);
        }

        static Cell read(World world, long pos, BlockType block) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var liquid = Fluids.fluid(world, x, y, z);
            // Replacing or reorienting a machine invalidates a pending stroke, even if its ID stays the same.
            // A grown trunk can retain the farming component of its sapling or buried bed.
            var source = block == null || Blocks.withoutState(block).getBlockEntity() == null && !TreeSurvey.trunk(block.getId())
                ? null : BlockModule.getBlockEntity(world, x, y, z);
            return new Cell(pos, block, liquid, liquid == null ? 0 : Fluids.level(world, x, y, z), source,
                block == null || block == BlockType.EMPTY ? RotationTuple.NONE : Blocks.rotation(world, x, y, z), placement(source));
        }

        @Nullable
        private static PlacedByInteractionComponent placement(@Nullable Ref<ChunkStore> source) {
            return source == null || !source.isValid() ? null
                : source.getStore().getComponent(source, PlacedByInteractionComponent.getComponentType());
        }

        /** Native placement adds a separate owner marker to the live block entity. */
        boolean ownerAllows(@Nullable UUID actor) {
            return placement == null || actor != null && actor.equals(placement.getWhoPlacedUuid());
        }

        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }
        boolean unchanged(World world) {
            return block == Blocks.type(world, x(), y(), z()) && Fluids.fluid(world, x(), y(), z()) == fluid
                && (fluid == null || Fluids.level(world, x(), y(), z()) == level)
                && (block == BlockType.EMPTY || rotation.equals(Blocks.rotation(world, x(), y(), z())))
                && (source == null || source.isValid() && source == BlockModule.getBlockEntity(world, x(), y(), z())
                    && placement == placement(source));
        }
    }

    record Job(Cell at, String change, int cost, double seconds, List<Cell> drops, List<Cell> footprint, ItemStack offered,
               @Nullable FieldMount mount, @Nullable String feed) {
        Job(Cell at, String change, int cost, double seconds, List<Cell> drops) {
            this(at, change, cost, seconds, drops, drops, ItemStack.EMPTY, null, null);
        }

        Job across(List<Cell> spaces) { return new Job(at, change, cost, seconds, drops, spaces, offered, mount, feed); }
        Job mounted(FieldMount fitting) { return new Job(at, change, cost, seconds, drops, footprint, offered, fitting, feed); }

        String key(boolean quarry) {
            return at.pos() + "/" + at.block().getId() + "/" + change + "/" + cost + (quarry ? "/quarry" : "");
        }

        boolean matches(World world, FieldMachine m) {
            if (!at.unchanged(world)) {
                return false;
            }
            if (m.kind() == Kind.PLACER) {
                var stock = m.input().getItemStack((short) 0);
                return !ItemStack.isEmpty(stock) && offered.equals(stock.withQuantity(1));
            }
            if (m.kind() == Kind.FERTILIZER) {
                var bag = m.input().getItemStack((short) 0);
                return m.inlet().amount() >= FieldMachine.DOSE && m.inlet().fluid().equals(feed)
                    && offered.equals(m.takes(bag) ? bag : ItemStack.EMPTY);
            }
            if (m.kind() == Kind.BREAKER && FieldPower.carrying(this)) {
                return offered.equals(FieldPower.payload(world, at));
            }
            return true;
        }
    }

    /** Limit a search to 32 plots and at most 512 shaft cells. Partial searches continue on the next tick. */
    static int scanLimit(FieldMachine m) {
        return Math.min(SEARCH, 512 / Math.max(1, m.digDepth()));
    }

    @Nullable
    static Job find(World world, long from, Direction front, FieldMachine m) {
        int count = m.squares();
        int scan = Math.min(count, scanLimit(m));
        for (int step = 0; step < scan; step++) {
            int index = (m.cursor + step) % count;
            Job job = plan(world, from, front, m, index);
            if (job != null) {
                m.cursor = index;
                return job;
            }
        }
        if (count > scan) {
            m.cursor = (m.cursor + scan) % count;
        }
        return null;
    }

    @Nullable
    static Job plan(World world, long from, Direction front, FieldMachine m, int index) {
        return plan(world, from, front, m, index, null);
    }

    /** A reserved unit is no longer in the inlet. Reuse the complete planning path with
     * that exact item and check permissions separately, before the final read-only scan. */
    @Nullable
    private static Job plan(World world, long from, Direction front, FieldMachine m, int index, @Nullable ItemStack reserved) {
        if (front.dy != 0 || index < 0 || index >= m.squares()) {
            return null;
        }
        // Build the farthest row first so a new wall cannot obstruct the remaining placements.
        int width = m.plotWidth();
        int column = index % width;
        int depth = index / width;
        if (m.kind() == Kind.PLACER) {
            depth = m.plotDepth() - 1 - depth;
        }
        long pos;
        if (m.framed()) {
            pos = m.area.cell(depth * width + column);
        } else {
            int across = column - width / 2;
            int reach = depth + 1;
            pos = BlockPos.offset(from, across * front.dz + reach * front.dx, 0, reach * front.dz - across * front.dx);
        }
        long surface = pos;
        boolean digging = m.kind() == Kind.BREAKER && m.digDepth() > 0;
        int layers = m.kind() == Kind.FERTILIZER ? 3 : m.digDepth();
        var fluids = m.clearLiquids() ? new ArrayList<Cell>() : null;
        for (int layer = 0; layer < layers && block(world, pos) == BlockType.EMPTY; layer++) {
            if (fluids != null) {
                var liquid = Cell.read(world, pos, BlockType.EMPTY);
                if (liquid.fluid != null) {
                    if (!FieldFixtures.freeLiquid(world, liquid)) return null;
                    fluids.add(liquid);
                }
            } else if (!digging && Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null) {
                return null;
            }
            if (layer + 1 == layers || BlockPos.y(pos) <= 1) break;
            pos = BlockPos.offset(pos, Direction.DOWN);
        }
        if (digging) {
            // A tall model is hit at its top. Resolve only the same column, within this stroke's depth.
            long base = Blocks.base(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (base != pos && BlockPos.x(base) == BlockPos.x(pos) && BlockPos.z(base) == BlockPos.z(pos)
                    && BlockPos.y(base) < BlockPos.y(pos) && BlockPos.y(surface) - BlockPos.y(base) < layers
                    && (Blocks.origin(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == base
                        || MachineFixtures.crown(world, base, pos))) pos = base;
        } else if (m.kind() == Kind.FERTILIZER && BlockPos.y(surface) - BlockPos.y(pos) < layers - 1) {
            // Some crops grow an upper cell before their final stage. Follow only that
            // crop's own filler to an in-range root. Growth rechecks and claims both cells.
            long root = BlockPos.offset(pos, Direction.DOWN);
            if (Blocks.origin(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == root) {
                var stalk = block(world, pos);
                if (stalk == null || single(stalk) || !crop(stalk) || block(world, root) != stalk) return null;
                pos = root;
            }
        } else if (m.kind() == Kind.PLACER) {
            var stock = reserved != null ? reserved : m.input().getItemStack((short) 0);
            if (!ItemStack.isEmpty(stock) && ArcaneMachines.GRAND.equals(stock.getItemId())) {
                // The Archive's origin sits two blocks above its feet, just as on player placement.
                pos = BlockPos.offset(pos, 0, 2, 0);
            }
        }
        boolean wet = fluids != null && !fluids.isEmpty();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var here = block(world, pos);
        if (here == null || here.isUnknown() || y < 1
                || !wet && (m.kind() == Kind.PLACER) != (here == BlockType.EMPTY)
                || Blocks.base(world, x, y, z) != pos || !digging && Fluids.fluid(world, x, y, z) != null) {
            return null;
        }
        var rules = world.getGameplayConfig().getWorldConfig();
        Cell at = Cell.read(world, pos, here);
        Job candidate = switch (m.kind()) {
            case PLACER -> rules.isBlockPlacementAllowed() ? placement(world, at, m, front,
                reserved != null ? reserved : m.input().getItemStack((short) 0)) : null;
            case FERTILIZER -> rules.isBlockPlacementAllowed() ? growth(world, at, m) : null;
            case CUTTER -> rules.isBlockGatheringAllowed() ? FieldTree.plan(world, from, at, m) : null;
            case BREAKER -> {
                if (!rules.isBlockGatheringAllowed()) yield null;
                var footprint = here == BlockType.EMPTY || !rules.isBlockBreakingAllowed(here) ? null
                    : digging ? FieldFixtures.dig(world, m, at, BlockPos.y(surface)) : List.of(at);
                if (footprint == null) {
                    if (!wet || !rules.isBlockBreakingAllowed(BlockType.EMPTY)) yield null;
                    yield new Job(fluids.getFirst(), "Drain", BREAK_COST, breakSeconds(m, BlockType.EMPTY), List.of())
                        .across(List.copyOf(fluids));
                }
                if (m.crops()) {
                    var crop = CropHarvest.inspect(world, pos, m);
                    if (crop == null) yield null;
                    if (crop.stalk()) footprint = List.of(at, neighbor(world, at, 1));
                } else if (!digging && !exposed(world, from, at, m.framed())) {
                    yield null;
                }
                var job = MachineModule.harvest(world, m,
                    new Job(at, m.uproot() ? "Uproot" : "", BREAK_COST, breakSeconds(m, here), List.of(at)));
                if (job == null) yield null;
                if (digging && FieldPower.portable(here)) {
                    var payload = FieldPower.payload(world, at);
                    if (payload == null) yield null;
                    job = new Job(at, "PortableBattery", job.cost, job.seconds, job.drops, job.footprint, payload, null, null);
                }
                if (digging && FieldMount.attached(world, at)) {
                    var fitting = FieldMount.removal(world, at, front);
                    if (fitting == null || !fitting.fits(m, Blocks.withoutState(here).getId())) yield null;
                    job = job.mounted(fitting);
                }
                if (!wet) yield job.across(footprint);
                fluids.addAll(footprint);
                yield job.across(List.copyOf(fluids));
            }
        };
        // Trace the row only for a viable target. Empty beds in a large plot stay cheap to skip.
        if (candidate == null) {
            return null;
        }
        for (int distance = 1; distance <= depth; distance++) {
            long point = BlockPos.offset(surface, -distance * front.dx, 0, -distance * front.dz);
            var between = block(world, point);
            // A suspended model may extend into the arm's path. The approved footprint
            // already accounts for this filler, including its individual permission check.
            if (digging && between != null && between != BlockType.EMPTY
                    && Blocks.base(world, BlockPos.x(point), BlockPos.y(point), BlockPos.z(point)) == at.pos
                    && candidate.footprint.stream().anyMatch(cell -> cell.pos == point)) continue;
            if (between == null || between != BlockType.EMPTY && !crop(between)
                    && !(m.kind() == Kind.FERTILIZER && (between.getId().startsWith("Plant_Sapling_")
                    || between.getId().startsWith("Plant_Grass_") || between.getId().startsWith("Soil_")))
                    || !digging && Fluids.fluid(world, BlockPos.x(point), BlockPos.y(point), BlockPos.z(point)) != null) {
                return null;
            }
        }
        return reserved != null || permitted(world, front, m, candidate, m.input().getItemStack((short) 0)) ? candidate : null;
    }

    /** Re-evaluate claims when planning and at contact, including each cell of a tree stroke. */
    private static boolean permitted(World world, Direction front, FieldMachine m, Job job, @Nullable ItemStack hand) {
        if (!MachinePermissions.registered()) return true;
        var direction = m.framed() || m.digDepth() > 0 ? Direction.DOWN : front;
        if (ItemStack.isEmpty(hand)) hand = ItemStack.EMPTY;
        if (job.mount != null) {
            String action = m.kind() == Kind.PLACER ? FieldMachines.PLACER : FieldMachines.BREAKER;
            for (var pad : job.mount.supports()) {
                if (!permit(world, m, pad, direction, MachinePermissions.Kind.USE, action, hand, job.change)) return false;
            }
        }
        if (m.kind() == Kind.PLACER || m.kind() == Kind.FERTILIZER) {
            boolean place = m.kind() == Kind.PLACER;
            String action = place ? FieldMachines.PLACER : FieldMachines.FERTILIZER;
            var kind = place ? MachinePermissions.Kind.PLACE : MachinePermissions.Kind.USE;
            if (!permit(world, m, job.at, direction, kind, action, hand, job.change)) return false;
            String result = FieldSeeds.SPORES.equals(job.change) ? FieldSeeds.RED : job.change;
            for (var cell : job.footprint) {
                if (place && FieldThorns.candidate(job.change)) {
                    var choices = cell.pos == job.at.pos ? Set.of(job.change) : FieldThorns.offspring(job.change);
                    for (var plant : choices) {
                        if (cell.pos != job.at.pos && !permit(world, m, cell, direction, kind, action, hand, plant)
                                || !permit(world, m, cell, direction, MachinePermissions.Kind.ATTACK, action, hand, plant)) return false;
                    }
                } else if (cell.pos != job.at.pos && !permit(world, m, cell, direction, kind, action, hand, result)) return false;
            }
            return true;
        }
        String action = m.kind() == Kind.CUTTER ? FieldMachines.CUTTER : FieldMachines.BREAKER;
        if (!permit(world, m, job.at, direction, MachinePermissions.Kind.BREAK, action, hand, "")) return false;
        for (var cell : job.footprint) {
            if (m.clearLiquids() && cell.fluid != null && !permit(world, m, cell, direction, MachinePermissions.Kind.USE,
                    action, hand, cell.fluid.getId())) return false;
            if (cell.pos != job.at.pos && !permit(world, m, cell, direction, MachinePermissions.Kind.BREAK, action, hand, ""))
                return false;
        }
        return true;
    }

    private static boolean permit(World world, FieldMachine machine, Cell cell, Direction direction, MachinePermissions.Kind kind,
                                  String action, ItemStack hand, String product) {
        return MachinePermissions.check(new MachinePermissions.Contact(world, machine.builder, cell.x(), cell.y(), cell.z(),
            direction, kind, action, cell.block(), hand, product)) != MachinePermissions.Decision.DENY;
    }

    @Nullable
    static BlockType block(World world, long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** No containers, machine components, fillers or larger models on either side of a transfer. */
    static boolean plain(World world, Cell at) {
        return solidCell(world, at) && Fluids.fluid(world, at.x(), at.y(), at.z()) == null;
    }

    static boolean solidCell(World world, Cell at) {
        return !at.block.isState() && BlockBreaking.hardness(at.block) >= 0
            && Blocks.base(world, at.x(), at.y(), at.z()) == at.pos
            && Blocks.spaces(world, at.x(), at.y(), at.z()).length == 1
            && BlockModule.getBlockEntity(world, at.x(), at.y(), at.z()) == null;
    }

    private static boolean exposed(World world, long controller, Cell at, boolean framed) {
        if (!TERRAIN.contains(at.block.getId()) || !plain(world, at)) {
            return false;
        }
        for (Direction direction : Direction.ALL) {
            long pos = BlockPos.offset(at.pos, direction);
            var neighbour = block(world, pos);
            if (neighbour == null || Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null) {
                return false;
            }
            if (framed && direction.dy == 0 && WorkArea.MARKER.equals(Blocks.withoutState(neighbour).getId())) {
                continue;
            }
            if (neighbour != BlockType.EMPTY && (direction == Direction.UP || !TERRAIN.contains(neighbour.getId())
                    && Blocks.base(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != controller)) {
                return false;
            }
        }
        return !occupied(world, at, 2);
    }

    /** Match seed packets to actual crops and require plain stock for ordinary building blocks. */
    @Nullable
    static BlockType material(@Nullable ItemStack stack) {
        return material(null, null, stack);
    }

    @Nullable
    static BlockType material(@Nullable World world, @Nullable FieldMachine machine, @Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null || !stack.isValid()) return null;
        String id = stack.getItemId();
        if (MachineFixtures.creativeOnly(id) && (machine == null || !MachineFixtures.creative(world, machine.builder))) {
            return null;
        }
        if (IndustrialStorage.isStorage(id)) {
            return IndustrialStorage.placeable(stack) ? BlockType.getAssetMap().getAsset(id) : null;
        }
        boolean plain = stack.equals(new ItemStack(id, stack.getQuantity()));
        if (FieldSeeds.packet(stack)) return plain ? FieldSeeds.crop(stack) : null;
        if (!stack.getItem().hasBlockType() || !id.equals(stack.getItem().getBlockId())) return null;
        var block = BlockType.getAssetMap().getAsset(id);
        if (block == null || !id.equals(block.getId()) || !plain && !FieldPower.valid(block, stack)) return null;
        // Native tools cannot cut these roots. Only native support loss can release the item.
        // Keep this exception out of FieldFixtures and the harvest module's material lookup.
        if (SPIRAL_ROOTS.equals(id)) return plain && machine != null && machine.kind() == Kind.PLACER
            && machine.builder != null && spiralRoots(block) ? block : null;
        if (StockFitting.of(id) instanceof StockFitting.Selected active && (machine == null
                || machine.kind() != Kind.PLACER || machine.builder == null || !active.selected(world, machine.builder))) return null;
        return FieldFixtures.supported(block) ? block : null;
    }

    private static boolean spiralRoots(BlockType block) {
        var rules = block.hasSupport() ? block.getSupport(RotationTuple.NONE.index()) : null;
        var top = rules != null && rules.size() == 1 ? rules.get(BlockFace.UP) : null;
        return top != null && top.length == 1 && "Full".equals(top[0].getFaceType()) && !block.shouldIgnoreSupportWhenPlaced()
            && block.getMaterial() == BlockMaterial.Empty && single(block) && !block.isState() && !block.isTrigger()
            && block.getGathering() == null && block.getBlockEntity() == null && block.getFarming() == null
            && block.getTickProcedure() == null && block.getFallingBlockSettings() == null && block.getBench() == null
            && block.getExplosionConfig() == null && block.getDamageToEntities() == 0
            && (block.getInteractions() == null || block.getInteractions().isEmpty());
    }

    /** Require a single, dry, independent ceiling in addition to normal support physics. */
    private static boolean rootCeiling(World world, Cell at, FieldMount mount) {
        if (mount.supports().size() != 1 || Blocks.rotate(mount.turn(), 0, 1, 0).y != 1) return false;
        var ceiling = mount.supports().getFirst();
        return ceiling.pos == BlockPos.offset(at.pos, Direction.UP) && ceiling.fluid == null
            && WorkBlocks.ordinary(ceiling.block) && ceiling.block.getFallingBlockSettings() == null
            && Blocks.base(world, ceiling.x(), ceiling.y(), ceiling.z()) == ceiling.pos
            && FieldFixtures.noData(world, ceiling.x(), ceiling.y(), ceiling.z())
            && FieldMount.valid(world, ceiling.pos, ceiling.block, ceiling.rotation);
    }

    static boolean single(BlockType block) {
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

    private static boolean crop(BlockType block) {
        var base = Blocks.withoutState(block);
        return base != null && base.getFarming() != null
            && (base.getId().startsWith("Plant_Crop_") || FieldFlowers.SEEDS.contains(base.getId())
                || HarvestCrops.matches(HarvestCrops.ALL, base))
            && Assembly.of(block) == null && Blocks.template(block, ItemContainerBlock.getComponentType()) == null;
    }

    static boolean grounded(World world, int x, int y, int z, BlockType floor) {
        return Blocks.base(world, x, y, z) == BlockPos.pack(x, y, z)
            && floor.getMaterial() == BlockMaterial.Solid && floor.isCubeDrawType() && single(floor)
            && (floor.isFullySupportive() || TERRAIN.contains(floor.getId()) || floor.getId().equals("Rock_Stone_Cobble"))
            && BlockModule.getBlockEntity(world, x, y, z) == null;
    }

    @Nullable
    private static Job placement(World world, Cell at, FieldMachine m, Direction front, @Nullable ItemStack stock) {
        var place = material(world, m, stock);
        int x = at.x(), y = at.y(), z = at.z();
        int floor = y - (place != null && ArcaneMachines.GRAND.equals(place.getId()) ? 3 : 1);
        BlockType below = Blocks.type(world, x, floor, z);
        if (place == null || below == null || !PlacedBlockTracker.awake(world, x, y, z)
                || BlockModule.getBlockEntity(world, x, y, z) != null
                || m.builder == null && !FieldSeeds.packet(stock) && (SurvivalFixtures.ITEMS.contains(place.getId())
                    || FieldPlants.plantingOnly(place.getId()))) return null;
        var mount = FieldMount.placement(world, at, place, front, m.builder);
        if (mount == null || !mount.fits(m, place.getId())
                || SPIRAL_ROOTS.equals(place.getId()) && !rootCeiling(world, at, mount)) return null;
        // A gantry can span a gap with a self-supporting tile. Fixtures, falling material and
        // anchored decoration still need their normal foundations.
        boolean span = m.bridge() && !place.hasSupport() && place.getFallingBlockSettings() == null
            && WorkBlocks.ordinary(place);
        if (FieldSeeds.packet(stock)) {
            mount = FieldSeeds.bed(world, at, stock, place, mount);
            if (mount == null) return null;
        } else if (FieldPlants.stock(place.getId())) {
            mount = FieldPlants.bed(world, at, place, mount, true);
            if (mount == null) return null;
        } else if (FieldSeeds.cap(place)) {
            mount = FieldSeeds.capBed(world, at, place, mount);
            if (mount == null) return null;
        } else if (place.getId().startsWith("Plant_Sapling_")) {
            if (!below.getId().startsWith("Soil_") || BlockModule.getBlockEntity(world, x, y - 1, z) != null
                    || !FieldMount.valid(world, at.pos, place, mount.turn())) return null;
            mount = new FieldMount(front, mount.turn(), List.of(Cell.read(world, BlockPos.pack(x, y - 1, z), below)));
        } else if (crop(place)) {
            if (BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) == null) {
                return null;
            }
        } else if (!span && mount.supports().isEmpty() && !grounded(world, x, floor, z, below)) {
            return null;
        }
        var spaces = FieldFixtures.place(world, m, at, place, mount.turn());
        if (spaces == null) return null;
        if (spaces.size() > 1 && mount.supports().isEmpty() && mount.needsFloor(place)) {
            mount = mount.floor(world, at, place, spaces);
            if (mount == null) return null;
        } else if (PressurePlate.IDS.contains(place.getId()) || SurvivalFixtures.FLOORED.contains(place.getId())) {
            // Consult the owner of the supporting floor for heavy native devices and signal plates.
            mount = new FieldMount(front, mount.turn(), List.of(Cell.read(world, BlockPos.pack(x, floor, z), below)));
        }
        if (FieldThorns.candidate(place.getId()) || FieldSeeds.SPORES.equals(place.getId()) || FieldSeeds.cap(place)) {
            var spread = FieldThorns.candidate(place.getId()) ? FieldThorns.site(world, m, at, place, mount)
                : FieldSeeds.spread(world, m, at, place, mount);
            if (spread == null) return null;
            spaces = spread.cells();
            mount = spread.mount();
        }
        return new Job(at, place.getId(), 10 * 8 + 5 * 64, .75, List.of(), spaces,
            stock.withQuantity(1), mount, null);
    }

    /** Keep both feet and heads out of a new solid block. Check the supporting surface when removing a block. */
    static boolean occupied(World world, Cell at, int height) {
        int x = at.x(), y = at.y(), z = at.z();
        return !Creatures.touching(world, new Vector3d(x, y, z), new Vector3d(x + 1, y + height, z + 1)).isEmpty();
    }

    /** A growth stage can occupy its own column at most two blocks high. */
    static boolean cropFits(BlockType stage, int rotation) {
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(stage.getHitboxTypeIndex());
        if (boxes == null) {
            return false;
        }
        var box = boxes.get(rotation).getBoundingBox();
        return box.min.x >= 0 && box.min.z >= 0 && box.min.y >= 0 && box.max.x <= 1 && box.max.z <= 1 && box.max.y <= 2;
    }

    /** The only extra space a crop may use is its own stalk directly above it. */
    private static boolean cropSpace(World world, Cell at, BlockType next) {
        if (BlockEntities.get(ItemContainerBlock.getComponentType(), world, at.x(), at.y(), at.z()) != null) {
            return false;
        }
        if (single(at.block) && single(next)) {
            return true;
        }
        if (!cropFits(next, Blocks.rotation(world, at.x(), at.y(), at.z()).index())) {
            return false;
        }
        int x = at.x(), y = at.y() + 1, z = at.z();
        var upper = Blocks.type(world, x, y, z);
        return upper != null && (upper == BlockType.EMPTY || Blocks.origin(world, x, y, z) == at.pos)
            && BlockModule.getBlockEntity(world, x, y, z) == null
            && Fluids.fluid(world, x, y, z) == null && !occupied(world, at, 2);
    }

    private record Stage(String set, int index, String state, BlockType type) {}

    /** Read the crop's actual sequence, including the shorter regrowth cycle on perennial plants. */
    @Nullable
    private static Stage advance(World world, Cell at, FieldMachine machine) {
        if (!SurvivalFixtures.canGrow(world, at, machine.builder)) return null;
        int stages = machine.strength();
        var crop = Blocks.withoutState(at.block);
        var data = crop.getFarming();
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, at.x(), at.y(), at.z());
        if (plant == null || data.getStages() == null || at.block.getGathering() == null || at.block.getGathering().isHarvestable()) {
            return null;
        }
        String set = plant.getCurrentStageSet();
        if (set == null || !data.getStages().containsKey(set)) {
            set = data.getStartingStageSet();
        }
        set = CropGrowth.stageSet(world, at.x(), at.y(), at.z(), crop.getId(), set);
        if (set == null) return null;
        FarmingStageData[] steps = data.getStages().get(set);
        if (steps == null) {
            return null;
        }
        String state = Blocks.state(world, at.x(), at.y(), at.z());
        for (int i = 0; i < steps.length - 1; i++) {
            if (steps[i] instanceof BlockStateFarmingStageData current && state.equals(current.getState())
                    || steps[i] instanceof BlockTypeFarmingStageData root && at.block.getId().equals(root.getBlock())) {
                int index = Math.min(i + stages, steps.length - 1);
                if (steps[index] instanceof BlockStateFarmingStageData next) {
                    BlockType grown = crop.getBlockForState(next.getState());
                    if (grown != null && grown != at.block && cropSpace(world, at, grown)) {
                        return new Stage(set, index, next.getState(), grown);
                    }
                } else if (steps[index] instanceof BlockTypeFarmingStageData end && index == steps.length - 1) {
                    var grown = BlockType.getAssetMap().getAsset(end.getBlock());
                    if (FieldFlowers.ready(world, at, grown) && cropSpace(world, at, grown)) {
                        return new Stage(set, index, end.getBlock(), grown);
                    }
                }
                break;
            }
        }
        return null;
    }

    /** These cells have already been checked for availability by the space and growth rules. */
    private static Cell neighbor(World world, Cell at, int dy) {
        long pos = BlockPos.offset(at.pos, 0, dy, 0);
        return Cell.read(world, pos, block(world, pos));
    }

    @Nullable
    private static Job growth(World world, Cell at, FieldMachine m) {
        String change;
        var spaces = new ArrayList<Cell>(2);
        int x = at.x(), y = at.y(), z = at.z();
        if (at.block.getId().startsWith("Plant_Sapling_")) {
            if (!TreeGrowth.ready(world, x, y, z) || !FieldMount.valid(world, at.pos, at.block, at.rotation)) return null;
            // The native tree can replace the bed with its buried root.
            var bed = neighbor(world, at, -1);
            if (bed.block == null || bed.block.isUnknown() || bed.fluid != null
                    || !Blocks.withoutState(bed.block).getId().startsWith("Soil_")) return null;
            spaces.add(bed);
            spaces.add(neighbor(world, at, 1));
            spaces.add(neighbor(world, at, 2));
            if (!TreeSpace.survey(world, m, at, bed, spaces)) return null;
            change = "Tree";
        } else if (SoulMachine.BLOOM.equals(Blocks.withoutState(at.block).getId())
                && SoulMachines.growBloom(world, x, y, z, m.strength(), true)) {
            change = "Bloom";
        } else if (crop(at.block)) {
            var stage = advance(world, at, m);
            if (stage == null) return null;
            var root = Blocks.withoutState(at.block);
            if (FieldFlowers.WALL_LEAF.equals(root.getId())) {
                var wall = FieldFlowers.wall(world, at, root, at.rotation);
                if (wall == null || !FieldMount.valid(world, at.pos, stage.type, at.rotation)) return null;
                spaces.addAll(wall);
            } else if (FieldPlants.needsContact(root.getId())) {
                // Packet crops can grow from crystal soil alone. Preserve every active water or gold contact.
                var faces = FieldPlants.contacts(world, at, root.getId());
                if (faces == null || faces.isEmpty() && SurvivalFixtures.stamped(at.source)) return null;
                spaces.addAll(faces);
            }
            if (!single(at.block) || !single(stage.type)) spaces.add(neighbor(world, at, 1));
            if (stage.type.getFarming() == null || drySoil(world, at) != null) {
                var pad = neighbor(world, at, -1);
                if (!spaces.contains(pad)) spaces.add(pad);
            }
            change = stage.state;
        } else if (at.block.getId().equals("Soil_Grass")) {
            if (Blocks.type(world, x, y + 1, z) != BlockType.EMPTY || Fluids.fluid(world, x, y + 1, z) != null
                    || BlockModule.getBlockEntity(world, x, y + 1, z) != null || occupied(world, at, 2)) return null;
            spaces.add(neighbor(world, at, 1));
            change = m.strength() > 1 ? "Plant_Grass_Lush_Tall" : "Plant_Grass_Lush";
        } else if (at.block.getId().equals("Plant_Grass_Lush_Short") || at.block.getId().equals("Plant_Grass_Lush")) {
            if (occupied(world, at, 1) || BlockModule.getBlockEntity(world, x, y, z) != null) return null;
            change = "Plant_Grass_Lush_Tall";
        } else {
            var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
            var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
            if (soil == null || soil.getWateredUntil() != null && soil.getWateredUntil().isAfter(now)) return null;
            change = "Water";
        }
        var bag = m.input().getItemStack((short) 0);
        return new Job(at, change, 10 * 8 + 20 * 128, 1.5, List.of(), List.copyOf(spaces),
            m.takes(bag) ? bag : ItemStack.EMPTY, null, m.inlet().fluid());
    }

    @Nullable
    private static TilledSoilBlock drySoil(World world, Cell at) {
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, at.x(), at.y() - 1, at.z());
        if (soil == null) return null;
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        return soil.getWateredUntil() == null || !soil.getWateredUntil().isAfter(now) ? soil : null;
    }

    private static boolean grow(World world, Job job, FieldMachine m) {
        Cell at = job.at;
        int x = at.x(), y = at.y(), z = at.z();
        return switch (job.change) {
            case "Tree" -> TreeGrowth.grow(world, x, y, z, null);
            case "Bloom" -> SoulMachines.growBloom(world, x, y, z, m.strength(), false);
            case "Water" -> {
                var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
                if (soil == null) yield false;
                var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
                soil.setWateredUntil(now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY));
                BlockEntities.markChanged(world, x, y, z);
                yield true;
            }
            case "Plant_Grass_Lush", "Plant_Grass_Lush_Tall" ->
                Blocks.place(world, x, at.block.getId().equals("Soil_Grass") ? y + 1 : y, z, job.change, Direction.UP);
            default -> growCrop(world, job, m);
        };
    }

    private static boolean growCrop(World world, Job job, FieldMachine machine) {
        var at = job.at;
        Stage stage = advance(world, at, machine);
        if (stage == null || !stage.state.equals(job.change)) return false;
        int x = at.x(), y = at.y(), z = at.z();
        if (stage.type.getFarming() == null) {
            if (!FieldFlowers.bloom(world, at, stage.type)) return false;
        } else if (!Blocks.setState(world, x, y, z, stage.state) || Blocks.type(world, x, y, z) != stage.type) {
            return false;
        }
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        if (plant != null) {
            plant.setCurrentStageSet(stage.set);
            plant.setGrowthProgress(stage.index);
            plant.setLastTickGameTime(now);
            BlockEntities.markChanged(world, x, y, z);
        }
        var soil = drySoil(world, at);
        if (soil != null && job.footprint.stream().anyMatch(cell -> cell.y() == y - 1 && cell.unchanged(world))) {
            soil.setWateredUntil(now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY));
            BlockEntities.markChanged(world, x, y - 1, z);
        }
        return true;
    }

    /** Signals are settled once before the machine tick. If a listener changes a
     * neighbouring control, wait for the next sample instead of using its old level. */
    record Payer(Cell head, @Nullable UUID owner, BlockType[] neighbours) {
        static Payer read(World world, long pos, FieldMachine machine) {
            var neighbours = new BlockType[Direction.ALL.length];
            for (var side : Direction.ALL) neighbours[side.ordinal()] = block(world, BlockPos.offset(pos, side));
            return new Payer(Cell.read(world, pos, block(world, pos)), machine.builder, neighbours);
        }

        boolean ready(World world, FieldMachine machine, Job job, @Nullable ItemStack expected) {
            var remaining = machine.input().getItemStack((short) 0);
            if (ItemStack.isEmpty(expected) ? !ItemStack.isEmpty(remaining) : !expected.equals(remaining)) return false;
            if (!head.unchanged(world) || !head.ownerAllows(owner) || job.mount == null) return false;
            // A sleeping section stores a new block as a holder. Its later LOAD skips
            // the SPAWN callbacks that bind this payment's builder and item metadata.
            for (var cell : job.footprint) {
                if (!PlacedBlockTracker.awake(world, cell.x(), cell.y(), cell.z())) return false;
            }
            for (var side : Direction.ALL) {
                if (block(world, BlockPos.offset(head.pos, side)) != neighbours[side.ordinal()]) return false;
            }
            return FieldMachines.ready(world, head.pos, job.mount.front(), machine, job, owner);
        }

        void refund(World world, FieldMachine machine, ItemStack item) {
            // An attended choice can expire during payment. Restore this already accepted unit
            // to the same builder's machine even though its inlet must now refuse new stock.
            boolean filter = !(StockFitting.of(item.getItemId()) instanceof StockFitting.Selected);
            if (FieldMachines.at(world, head.x(), head.y(), head.z()) == machine && Objects.equals(owner, machine.builder)
                    && Cell.read(world, head.pos, block(world, head.pos)).ownerAllows(owner)
                    && machine.input().addItemStackToSlot((short) 0, item, true, filter).succeeded()) return;
            DroppedItems.drop(world, head.x() + .5, head.y() + .5, head.z() + .5, item);
        }
    }

    private static boolean place(World world, Payer payer, Job job, FieldMachine m, List<Runnable> installed) {
        var at = job.at;
        String id = job.change;
        var stock = m.input().getItemStack((short) 0);
        if (ItemStack.isEmpty(stock) || !job.offered.equals(stock.withQuantity(1)) || !payer.ready(world, m, job, stock))
            return false;
        var debit = m.input().removeItemStackFromSlot((short) 0, stock, 1, true, true);
        if (!debit.succeeded()) return false;
        boolean placed = false;
        try {
            var front = job.mount.front();
            // The debit, the native contact and the final claim check can all call other
            // plugins. Never introduce a second native placement event for one stroke.
            if (!payer.ready(world, m, job, debit.getSlotAfter()) || !job.equals(plan(world, payer.head.pos, front, m, m.cursor, job.offered)))
                return false;
            if (FieldContacts.needed(m) && !FieldContacts.approved(world, m, job, installed)) return false;
            if (!payer.ready(world, m, job, debit.getSlotAfter()) || !permitted(world, front, m, job, stock)) return false;
            if (!payer.ready(world, m, job, debit.getSlotAfter()) || !job.equals(plan(world, payer.head.pos, front, m, m.cursor, job.offered))
                    || FieldThorns.candidate(id) && !FieldThorns.clear(world, at, id)) return false;
            placed = IndustrialStorage.isStorage(id) ? IndustrialStorage.place(world, at.x(), at.y(), at.z(), job.offered)
                : FieldPower.install(world, job, m, () -> payer.ready(world, m, job, debit.getSlotAfter())
                    && permitted(world, front, m, job, stock) && payer.ready(world, m, job, debit.getSlotAfter()));
            if (!placed) return false;
            if (FieldSeeds.SPORES.equals(id) || FieldThorns.candidate(id)) {
                if (FieldSeeds.SPORES.equals(id)) FieldSeeds.planted(world, at);
                QuarryGround.protect(world, at.pos);
            } else {
                for (var cell : job.footprint) QuarryGround.protect(world, cell.pos);
            }
            return true;
        } finally {
            if (!placed) payer.refund(world, m, job.offered);
        }
    }

    static int finish(World world, long pos, FieldMachine m, Job job, @Nullable Payer payer, List<Runnable> settled) {
        // Policy callbacks can change a later cell or the feed after the final survey has read them.
        if (!job.matches(world, m)) return 0;
        for (var cell : job.footprint) if (!cell.unchanged(world)) return 0;
        if (m.kind() == Kind.BREAKER && job.change.equals("Drain")) {
            return m.clearLiquids() && FieldFixtures.clearLiquids(world, job.footprint) ? job.cost : 0;
        }
        // A policy callback runs after the plan's inventory check. Read the same live fixture
        // once more without invoking listeners before handing it to the native break path.
        if (m.kind() == Kind.BREAKER && m.digDepth() > 0 && (!FieldFixtures.stillClear(world, m, job)
                || job.mount != null && !job.mount.equals(FieldMount.removal(world, job.at, job.mount.front())))) return 0;
        int spent = switch (m.kind()) {
            case PLACER -> payer != null && place(world, payer, job, m, settled) ? job.cost : 0;
            case FERTILIZER -> job.equals(growth(world, job.at, m)) && grow(world, job, m) ? job.cost : 0;
            case BREAKER, CUTTER -> FieldDrops.harvest(world, m, job, new FieldDrops.Tray(world, pos, m, settled));
        };
        if (spent > 0 && m.clearLiquids()) FieldFixtures.clearLiquids(world, job.footprint);
        return spent;
    }
}
