package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Local +Y points out from the support. A module's saved rotation identifies its one host. */
public final class ModulePlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    ModulePlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        var held = event.getItemInHand();
        String id = held == null ? null : held.getBlockKey();
        Vector3i target = event.getTargetBlock();
        if (target == null || MachineModule.kind(id) == null && !SteamTurbines.BOILER.equals(id)) {
            return;
        }
        World world = store.getExternalData().getWorld();
        boolean automated = FieldContacts.placing(event);
        Vector3i hit = automated ? null : KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
        Direction clicked = automated ? Direction.of(Blocks.rotate(event.getRotation(), 0, -1, 0))
            : hit == null ? null : Direction.of(hit.x - target.x, hit.y - target.y, hit.z - target.z);
        Direction support = support(world, target.x, target.y, target.z, id, clicked);
        // Resolve the physical face first. Older saves may have more plugs than active slots,
        // but a new player placement needs room for the whole fitting on that exact controller.
        Direction side = support != null ? support : clicked;
        var fitting = MachineModule.kind(id);
        var machine = fitting == null || side == null ? null : processor(world, target.x, target.y, target.z, side, fitting);
        if (support == null || machine != null && !machine.canFit(id)) {
            event.setCancelled(true);
            Blocks.resend(world, target.x, target.y, target.z);
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player != null) {
                if (machine != null && fitting != null && machine.accepts(fitting) && !machine.hasRoom(fitting)) {
                    player.sendMessage(Message.translation("circuitry.placement.slots")
                        .param("need", fitting.slots()).param("used", machine.slotsUsed()).param("limit", machine.moduleLimit()));
                } else {
                    player.sendMessage(Message.translation(hint(id)));
                }
            }
            return;
        }
        event.setRotation(rotation(support));
    }

    private static String hint(String id) {
        if (SteamTurbines.BOILER.equals(id)) {
            return "circuitry.placement.boiler";
        }
        return switch (MachineModule.kind(id)) {
            case MachineModule.Kind.CAPACITOR -> "circuitry.placement.capacitor";
            case MachineModule.Extra.INVENTORY, MachineModule.Extra.CONTROL -> "circuitry.placement.slot";
            case MachineModule.Extra.RANGE -> "circuitry.placement.range";
            case MachineModule.Extra.SPECIMEN -> "circuitry.placement.specimen";
            case MachineModule.Extra extra when MachineModule.includes(extra, MachineModule.Extra.YIELD) -> "circuitry.placement.yield";
            case MachineModule.Extra.HARVEST, MachineModule.Extra.CULTIVATION -> "circuitry.placement.harvest";
            case MachineModule.Extra.IRRIGATION -> "circuitry.placement.irrigation";
            case MachineModule.Extra.FLUID -> "circuitry.placement.fluid";
            case MachineModule.Extra extra when MachineModule.chillerCompatible(extra) -> "circuitry.placement.chillerSplice";
            case MachineModule.Extra extra -> "circuitry.placement.processor";
            default -> "circuitry.placement.module";
        };
    }

    /** The mounting pad points toward the host. The top rim (local -Z) stays upright on every wall. */
    public static RotationTuple rotation(Direction support) {
        Direction outward = support.opposite();
        for (var rotation : RotationTuple.VALUES) {
            if (Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == outward
                    && (outward.dy != 0 || Blocks.rotate(rotation, 0, 0, -1).y == 1)) {
                return rotation;
            }
        }
        return RotationTuple.get(Blocks.rotationFacing(outward));
    }

    /** Resolve mounting geometry even for a dormant over-capacity plug. Never swap the clicked host. */
    @Nullable
    public static Direction support(World world, int x, int y, int z, String id, @Nullable Direction clicked) {
        if (SteamTurbines.BOILER.equals(id)) {
            if (clicked != null && burner(world, x, y, z, clicked)) {
                return clicked;
            }
            for (Direction side : Direction.ALL) {
                if (burner(world, x, y, z, side)) {
                    return side;
                }
            }
            return null;
        }
        var upgrade = MachineModule.kind(id);
        if (upgrade == null) {
            return null;
        }
        if (clicked != null) {
            var machine = processor(world, x, y, z, clicked, upgrade);
            if (machine != null) {
                return machine.accepts(upgrade) ? clicked : null;
            }
        }
        if (clicked != null && UpgradeRack.accepts(world,
                BlockPos.offset(BlockPos.pack(x, y, z), clicked), upgrade)) return clicked;
        if (clicked == null) {
            // A reach action or restored fitting can have no client hit face. Only infer an unambiguous rack.
            Direction inferred = null;
            for (Direction side : SIDES) {
                if (!UpgradeRack.accepts(world, BlockPos.offset(BlockPos.pack(x, y, z), side), upgrade)) continue;
                if (inferred != null) return null;
                inferred = side;
            }
            if (inferred != null) return inferred;
        }
        if (upgrade instanceof MachineModule.Extra extra) {
            if (clicked != null && accepts(world, x, y, z, clicked, extra)) {
                return clicked;
            }
            for (Direction side : SIDES) {
                if (accepts(world, x, y, z, side, extra)) {
                    return side;
                }
            }
            return null;
        }
        boolean capacitor = Batteries.CAPACITOR.equals(id);
        if (clicked != null && (generator(world, x, y, z, clicked) != null
                || largeGenerator(world, x, y, z, clicked) != null || chiller(world, x, y, z, clicked) != null
                || capacitor && Batteries.socket(world, x, y, z, clicked))) {
            return clicked;
        }
        if (capacitor) {
            for (Direction side : SIDES) {
                if (Batteries.socket(world, x, y, z, side)) {
                    return side;
                }
            }
        }
        for (Direction side : SIDES) {
            var machine = processor(world, x, y, z, side);
            if (machine != null || generator(world, x, y, z, side) != null
                    || largeGenerator(world, x, y, z, side) != null || chiller(world, x, y, z, side) != null) {
                return side;
            }
        }
        return null;
    }

    private static boolean accepts(World world, int x, int y, int z, Direction side, MachineModule.Extra extra) {
        if (MachineModule.includes(extra, MachineModule.Extra.RANGE)
                || extra == MachineModule.Extra.HARVEST || extra == MachineModule.Extra.FLUID) {
            var field = field(world, x, y, z, side);
            if (field != null) {
                return accepts(field, extra);
            }
        }
        var machine = processor(world, x, y, z, side);
        return machine != null ? machine.accepts(extra)
            : MachineModule.chillerCompatible(extra) && chiller(world, x, y, z, side) != null;
    }

    static boolean accepts(FieldMachine field, MachineModule.Upgrade kind) {
        if (MachineModule.includes(kind, MachineModule.Extra.HARVEST)) {
            return field.kind() == FieldMachine.Kind.BREAKER;
        }
        if (MachineModule.includes(kind, MachineModule.Extra.FLUID)) {
            return field.kind() == FieldMachine.Kind.FERTILIZER;
        }
        return kind == MachineModule.Extra.RANGE;
    }

    /** Direct fittings keep the working face clear. An extender routes its free sockets
     * to exactly one controller, including when the branch turns or rises. */
    @Nullable
    static FieldMachine field(World world, int x, int y, int z, Direction side) {
        long support = BlockPos.offset(BlockPos.pack(x, y, z), side);
        var pad = Blocks.withoutState(Blocks.type(world, BlockPos.x(support), BlockPos.y(support), BlockPos.z(support)));
        if (pad != null && UpgradeRack.extendsRack(MachineModule.kind(pad.getId()))) {
            Long root = UpgradeRack.controller(world, support);
            if (root == null) return null;
            var field = FieldMachines.at(world, BlockPos.x(root), BlockPos.y(root), BlockPos.z(root));
            return field != null && field.kind() != FieldMachine.Kind.CUTTER ? field : null;
        }
        if (side.dy != 0) {
            return null;
        }
        int bx = x + side.dx, bz = z + side.dz;
        long base = Blocks.base(world, bx, y, bz);
        int cx = BlockPos.x(base), cz = BlockPos.z(base);
        var field = FieldMachines.at(world, cx, y, cz);
        if (field == null || field.kind() == FieldMachine.Kind.CUTTER || !Assemblies.isReady(world, cx, y, cz)) {
            return null;
        }
        Direction front = FieldMachines.front(world, cx, y, cz);
        int reach = FieldMachines.socketReach(field.kind(), front, side);
        if (front == side.opposite() || x + reach * side.dx != cx || z + reach * side.dz != cz) {
            return null;
        }
        return field;
    }

    static boolean burner(World world, int x, int y, int z, Direction side) {
        return generator(world, x, y, z, side) != null || largeGenerator(world, x, y, z, side) != null
            || BoilerRack.canFit(world, BlockPos.offset(BlockPos.pack(x, y, z), side));
    }

    @Nullable
    static FluidProcessor chiller(World world, int x, int y, int z, Direction side) {
        if (side.dy != 0) {
            return null;
        }
        long pos = Blocks.base(world, x + side.dx, y, z + side.dz);
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        var processor = FluidProcessors.direct(world, bx, by, bz);
        if (processor == null || !processor.chiller() || y != by || !Assemblies.isReady(world, bx, by, bz)) {
            return null;
        }
        Direction face = FluidProcessors.socket(world, bx, by, bz);
        return side == face.opposite() && x == bx + 2 * face.dx && z == bz + 2 * face.dz ? processor : null;
    }

    @Nullable
    static Generator largeGenerator(World world, int x, int y, int z, Direction side) {
        if (side.dy != 0) {
            return null;
        }
        long base = Blocks.base(world, x + side.dx, y, z + side.dz);
        int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
        Generator generator = Generators.at(world, bx, by, bz);
        if (generator == null || !generator.large() || y != by || !Assemblies.isReady(world, bx, by, bz)) {
            return null;
        }
        Direction front = Generators.front(world, bx, by, bz);
        if (side == front.opposite() && x == bx + front.dx && z == bz + front.dz
                || side == front && x == bx - front.dx * 3 && z == bz - front.dz * 3) {
            return generator;
        }
        return null;
    }

    @Nullable
    static CompactGenerator generator(World world, int x, int y, int z, Direction side) {
        if (side.dy != 0) {
            return null;
        }
        long pos = Blocks.base(world, x + side.dx, y, z + side.dz);
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        CompactGenerator tower = CompactGenerators.at(world, bx, by, bz);
        if (tower == null || !Assemblies.isReady(world, bx, by, bz)
                || bx != x + side.dx || bz != z + side.dz || (y != by && y != by + 1)) {
            return null;
        }
        return CompactGenerators.socketFace(world, bx, by, bz) == side.opposite() ? tower : null;
    }

    /** Older upright modules have no saved face. Leave room for a missing upper part during assembly. */
    static boolean isolated(World world, int x, int y, int z) {
        for (Direction side : SIDES) {
            int sx = x + side.dx, sz = z + side.dz;
            if (!Blocks.isClear(Blocks.type(world, sx, y, sz))) {
                return false; // Includes a neighbour in an unloaded chunk.
            }
            var below = Blocks.type(world, sx, y - 1, sz);
            if (Assembly.of(below) != null || AssemblyPart.of(below) != null) {
                return false;
            }
        }
        return true;
    }

    /** These upper walls are open over a fixed deck. The furnace has a solid casing on both rows. */
    static boolean braced(World world, int x, int y, int z, Direction side) {
        if (side.dy != 0) {
            return false;
        }
        long base = Blocks.base(world, x + side.dx, y, z + side.dz);
        if (BlockPos.y(base) != y - 1) {
            return false;
        }
        var block = Blocks.withoutState(Blocks.type(world, BlockPos.x(base), y - 1, BlockPos.z(base)));
        return block != null && switch (block.getId()) {
            case "Circuitry_Assembler", "Circuitry_Foundry", "Circuitry_Grinder", PoweredMachine.CENTRIFUGE -> true;
            default -> false;
        };
    }

    @Nullable
    static PoweredMachine processor(World world, int x, int y, int z, Direction side) {
        return processor(world, x, y, z, side, null);
    }

    @Nullable
    static PoweredMachine processor(World world, int x, int y, int z, Direction side, @Nullable MachineModule.Upgrade fitting) {
        var support = Blocks.type(world, x + side.dx, y + side.dy, z + side.dz);
        if (support != null && UpgradeRack.extendsRack(MachineModule.kind(Blocks.withoutState(support).getId()))) {
            Long anchor = UpgradeRack.controller(world, BlockPos.offset(BlockPos.pack(x, y, z), side));
            return anchor == null ? null : PoweredMachines.at(world, BlockPos.x(anchor), BlockPos.y(anchor), BlockPos.z(anchor));
        }
        if (side == Direction.DOWN && fitting != MachineModule.Extra.ACCEPTOR) return null;
        if (support == null || Blocks.isClear(support)) {
            return null;
        }
        long pos = Blocks.base(world, x + side.dx, y + side.dy, z + side.dz);
        int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
        PoweredMachine machine = PoweredMachines.at(world, bx, by, bz);
        if (machine == null || !Assemblies.isReady(world, bx, by, bz)
                || Assemblies.base(world, BlockPos.pack(x, y, z)) == pos) {
            return null;
        }
        if (side == Direction.UP && fitting != MachineModule.Extra.ACCEPTOR) {
            var block = Blocks.withoutState(Blocks.type(world, bx, by, bz));
            if (block == null || !"Circuitry_Powered_Furnace".equals(block.getId())) {
                return null;
            }
        }
        return machine;
    }
}
