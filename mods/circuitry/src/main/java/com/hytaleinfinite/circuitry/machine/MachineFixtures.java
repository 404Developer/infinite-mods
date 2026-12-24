package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.assembly.Blueprint;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.PrismSeed;
import com.hytaleinfinite.circuitry.reactor.FissionCharge;
import com.hytaleinfinite.circuitry.reactor.FissionGrid;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import org.bson.BsonDocument;

/** Only bare machines whose entire saved state is represented by one new item. */
final class MachineFixtures {
    static final String CREATIVE = "Circuitry_Creative_Power_Source";
    private static final String CREATIVE_TANK = "Kinetic_Creative_Fluid_Tank";

    static boolean section(String id) {
        return "Kinetic_Fluid_Tank".equals(id) || CREATIVE_TANK.equals(id);
    }

    static boolean creativeOnly(String id) {
        return CREATIVE.equals(id) || CREATIVE_TANK.equals(id) || "Kinetic_Creative_Supply_Crate".equals(id)
            || DriveFixtures.CREATIVE_MOTOR.equals(id);
    }
    private static final Set<String> REACTOR = java.util.Arrays.stream(FissionGrid.Part.values())
        .map(part -> part.id).filter(id -> !id.isEmpty()).collect(java.util.stream.Collectors.toUnmodifiableSet());

    private MachineFixtures() {}

    /** Use the actual item and template. A new Circuitry device needs a codec for every component. */
    static boolean supported(BlockType block) {
        String id = block.getId();
        boolean fitting = SignalFittings.fitting(id);
        boolean tank = section(id);
        if (!id.startsWith("Circuitry_") && !fitting && !tank || !HarvestLoot.specimen(block)
                || id.equals("Circuitry_Field_Rift") || id.equals(ArcaneMachines.GRAND + "_Crown")) return false;
        var schema = block.getBlockEntity().getArchetype();
        for (int i = schema.getMinIndex(); i < schema.length(); i++) {
            var type = schema.get(i);
            if (type == null) continue;
            if (ChunkStore.REGISTRY.getData().getComponentCodec(type) == null) return false;
            var component = type.getTypeClass();
            // Both sectional tanks have a registered provider. Only that provider can
            // confirm that a live, apparently empty section is outside a larger volume.
            if (tank) return schema.count() == 1 && BlockMotion.fitting(id) != null
                && TankExchange.Host.class.isAssignableFrom(component);
            // Other building palettes register identical stateless hatches, shutters and lights.
            // Their latch lives on the model. Do not infer support for another mod's controllers.
            if (fitting && component != SignalFittings.class) return false;
            if (component != BlockSides.class && component != Assembly.class && component != AssemblyPart.class
                    && component != EnergyCable.class && component != SignalFittings.class
                    && !component.getPackageName().startsWith("com.hytaleinfinite.circuitry.")) return false;
        }
        return schema.count() > 0;
    }

    /** Operating, latched, open or manually armed models are state, even with empty inventories. */
    static boolean passive(BlockType block) {
        String state = block.getCurrentInteractionState();
        if (state == null) return false;
        if (SignalFittings.fitting(Blocks.withoutState(block).getId())) {
            return state.equals(Blocks.DEFAULT_STATE) || state.equals("Closed");
        }
        return switch (state) {
            case "Armed", "Manual", "Open", "Opening", "Closing", "Locked", "LockedOn", "Shut", "ConnectedShut",
                 "Burning", "Running", "Working", "Pressed", "Flashing", "Pulse", "LeftPulse", "RightPulse",
                 "Extending", "Retracting", "Fit", "Fold", "Unfold" -> false;
            case "Built" -> ArcaneMachines.GRAND.equals(Blocks.withoutState(block).getId());
            default -> !state.startsWith("Live_") && !state.startsWith("LiveFlow_");
        };
    }

    /** An offline permission actor has no Creative privileges. Recheck mode in the local world at contact. */
    static boolean creative(@Nullable World world, @Nullable UUID builder) {
        if (builder == null || Universe.get() == null) return false;
        var owner = Universe.get().getPlayer(builder);
        var ref = owner == null ? null : owner.getReference();
        if (ref == null || !ref.isValid()) return false;
        var current = ref.getStore().getExternalData().getWorld();
        return current != null && current.isInThread() && (world == null || current == world)
            && current.getPlayerRefs().contains(owner) && CreativePower.enabled(current);
    }

    /** A yet-empty site has no input reading. Look for adjacent wiring and transmitters too. */
    private static boolean inert(World world, long pos) {
        if (SignalInputs.level(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != 0) return false;
        for (var side : Direction.ALL) {
            var next = Blocks.withoutState(FieldWork.block(world, BlockPos.offset(pos, side)));
            if (next == null || next.isUnknown() || next.getId().startsWith("Signals_") || SignalOutputs.source(next) != null) {
                return false;
            }
        }
        return true;
    }

    /** Never finish a neighbour's build, claim loose parts or release an existing assembly. */
    static boolean separate(World world, long pos, BlockType block, RotationTuple facing) {
        if (Assemblies.base(world, pos) != pos) return false;
        String id = block.getId();
        var parts = Assemblies.parts(world, pos);
        if (parts.length != 0) {
            // The five Archive crown cells are integral, with no separate material or removal drop.
            if (!ArcaneMachines.GRAND.equals(id) || parts.length != 5
                    || !Assemblies.isReady(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) return false;
            for (long part : parts) if (!crown(world, pos, part)) return false;
            return true;
        }
        if ((FissionCharge.SMALL.equals(id) || FissionCharge.LARGE.equals(id)) && !inert(world, pos)) return false;
        if (WorkArea.MARKER.equals(id) || REACTOR.contains(id)) {
            // Even an unpowered or partly built frame can belong to a running controller.
            for (var face : Direction.ALL) {
                var next = Blocks.withoutState(FieldWork.block(world, BlockPos.offset(pos, face)));
                if (next == null || (WorkArea.MARKER.equals(id) ? WorkArea.MARKER.equals(next.getId())
                        : REACTOR.contains(next.getId()))) return false;
            }
        }
        if (AssemblyPart.of(block) != null && requested(world, pos, id)) return false;
        var assembly = Assembly.of(block);
        if (assembly == null) return true;
        if (assembly.blueprint().spots().isEmpty()) return false;
        for (var spot : assembly.blueprint().spots()) {
            long where = spot.at(pos, facing);
            var part = FieldWork.block(world, where);
            if (part == null || part.isUnknown() || AssemblyPart.of(part) != null) return false;
        }
        return true;
    }

    /** Each generated cell must still belong to the original Archive with just its built-in part marker. */
    static boolean crown(World world, long base, long pos) {
        var controller = Blocks.withoutState(FieldWork.block(world, base));
        var block = Blocks.withoutState(FieldWork.block(world, pos));
        if (controller == null || block == null || !ArcaneMachines.GRAND.equals(controller.getId())
                || !(ArcaneMachines.GRAND + "_Crown").equals(block.getId()) || Assemblies.base(world, pos) != base
                || BlockPos.y(pos) != BlockPos.y(base) + 1
                || Math.abs(BlockPos.x(pos) - BlockPos.x(base)) + Math.abs(BlockPos.z(pos) - BlockPos.z(base)) > 1) return false;
        var ref = BlockModule.getBlockEntity(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (ref == null || !ref.isValid()) return false;
        var schema = ref.getStore().getArchetype(ref);
        return schema.count() == 2 && schema.contains(BlockModule.BlockStateInfo.getComponentType())
            && schema.contains(AssemblyPart.getComponentType());
    }

    /** A controller may be waiting for this part even before its first assembly update. */
    private static boolean requested(World world, long pos, String id) {
        int r = Blueprint.REACH;
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) for (int dy = -r; dy <= r; dy++) {
            long at = BlockPos.offset(pos, dx, dy, dz);
            var assembly = Assembly.of(FieldWork.block(world, at));
            if (assembly == null) continue;
            var turn = Blocks.rotation(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
            for (var spot : assembly.blueprint().spots()) {
                if (spot.at(at, turn) == pos && new Assemblies.Missing(pos, spot.part(), true).accepts(id)) return true;
            }
        }
        return false;
    }

    static boolean empty(World world, FieldWork.Cell at, Ref<ChunkStore> ref, @Nullable UUID builder, boolean portable) {
        return empty(world, at, ref, builder, portable, false);
    }

    static boolean empty(World world, FieldWork.Cell at, Ref<ChunkStore> ref, @Nullable UUID builder, boolean portable,
                         boolean disconnect) {
        int x = at.x(), y = at.y(), z = at.z();
        var block = Blocks.withoutState(at.block());
        if (BlockScreen.viewedAt(world, x, y, z) || !separate(world, at.pos(), block, at.rotation())
                || creativeOnly(block.getId()) && !creative(world, builder)) return false;
        return pristine(world, at, ref, builder, portable, disconnect);
    }

    /** Callers that keep the assembly parts in place still need all the saved stock and settings checks. */
    static boolean pristine(World world, FieldWork.Cell at, Ref<ChunkStore> ref, @Nullable UUID builder, boolean portable,
                            boolean disconnect) {
        int x = at.x(), y = at.y(), z = at.z();
        var block = Blocks.withoutState(at.block());
        if (!at.ownerAllows(builder)) return false;
        var fitting = StockFitting.of(block.getId());
        if (fitting != null) return builder != null && fitting.pristine(world, at.pos(), block, ref, builder);
        if (DriveFixtures.candidate(block.getId())) return DriveFixtures.idle(world, at, ref, builder);
        var stock = SignalStock.of(block.getId());
        if (stock != null && !stock.idle(world, at)) return false;
        var template = block.getBlockEntity().getArchetype();
        for (int i = template.getMinIndex(); i < template.length(); i++) {
            var type = template.get(i);
            if (type == null) continue;
            if (!pristine(ref, at, block, type, builder, portable, disconnect)) return false;
            // Only an explicit hand disconnection may split a trunk. The complete codec
            // comparison above protects buffered energy, item remainders and saved settings.
            var device = type.getTypeClass();
            if (device == ItemPipe.class || device == FluidPipe.class || device == EnergyCable.class) {
                if (disconnect && device == EnergyCable.class) {
                    var network = EnergyNetworks.of(world).network(x, y, z);
                    if (network != null && (network.energy() > 0 || network.isTooLarge())) return false;
                }
                for (var side : Direction.ALL) {
                    var neighbour = FieldWork.block(world, BlockPos.offset(at.pos(), side));
                    if (neighbour == null || !disconnect && Blocks.template(neighbour, type) != null) return false;
                }
            }
        }
        return true;
    }

    /** Compare the same complete codecs used for saving, including hidden work, links and side settings. */
    private static <T extends Component<ChunkStore>> boolean pristine(Ref<ChunkStore> ref, FieldWork.Cell at, BlockType block,
                                                                      ComponentType<ChunkStore, T> type, @Nullable UUID builder,
                                                                      boolean portable, boolean disconnect) {
        T live = ref.getStore().getComponent(ref, type);
        if (live == null || live instanceof CompostBin bin && !bin.empty()) return false;
        boolean carried = portable && live instanceof Battery;
        if (!carried && live instanceof EnergyStorage store && store.getAmount() != 0) return false;
        var defaults = block.getBlockEntity().getComponent(type);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        if (defaults == null || codec == null) return false;
        var expected = codec.encode(defaults, new ExtraInfo());
        var actual = codec.encode(live, new ExtraInfo());
        var stock = SignalStock.of(block.getId());
        if (stock != null) return stock.pristine(at, expected, actual);
        if (section(block.getId())) {
            if (!(live instanceof TankExchange.Host tank) || !tank.isolatedEmptySection()) return false;
            // Reading the Creative port creates empty trays lazily. The provider has
            // checked both queues. Keep shutters, selection, contents and sample exact.
            if (actual.isDocument() && expected.isDocument() && !expected.asDocument().containsKey("Exchange"))
                actual.asDocument().remove("Exchange");
        }
        // The provider sets Mounted when the physical support has been sampled. Wire
        // parts must have had that sample. FieldMount rechecks the live face at contact.
        boolean wire = SimpleSignals.wire(block.getId());
        if ((wire || SimpleSignals.control(block.getId()))
                && "InfiniteSignalPart".equals(ChunkStore.REGISTRY.getData().getComponentId(type))
                && expected.isDocument() && actual.isDocument() && actual.asDocument().isBoolean("Mounted")
                && actual.asDocument().getBoolean("Mounted").getValue()) {
            actual.asDocument().remove("Mounted");
            expected.asDocument().remove("Mounted");
        } else if (wire) return false;
        // A delivered stack can leave the old sender address behind. A fluid pipe can have
        // a round-robin cursor. Neither is cargo or a player setting. Never ignore Pending.
        if (disconnect && (live instanceof ItemPipe || live instanceof FluidPipe)) {
            String cursor = live instanceof ItemPipe ? "Origin" : "Next";
            expected.asDocument().remove(cursor);
            actual.asDocument().remove(cursor);
        }
        if (carried) {
            // Dig binds the exact charge to its output stack. Every other setting must
            // still match the factory template, including the socket and output limit.
            expected.asDocument().remove("Energy");
            actual.asDocument().remove("Energy");
        }
        if (builder != null && actual.isDocument()) {
            // A placement identity is redundant only for the builder recovering their own new block.
            // Keep locks, sharing, configured routes, running jobs and all other ownership fields.
            var doc = actual.asDocument();
            if (live instanceof FieldMachine || live instanceof FluidPump || live instanceof PrismSeed
                    || live instanceof PoweredMachine machine && machine.remembersBuilder()
                    || live instanceof MachineModule || live instanceof ItemFilter) {
                own(doc, "Builder", builder);
            } else if (live instanceof SoulMachine || live instanceof ArcaneMachine) {
                own(doc, "Owner", builder);
            } else if (live instanceof MiningMachine) {
                own(doc, "Builder", builder);
                if (doc.isDocument("Plot")) own(doc.getDocument("Plot"), "Owner", builder);
            }
        }
        // Legacy Harvest settings migrate slot zero to an explicit "All" on first mount.
        if (live instanceof MachineModule module && defaults instanceof MachineModule original
                && HarvestCrops.ALL.equals(module.crop) && original.crop == null && module.slot == 0
                && MachineModule.includes(MachineModule.kind(block.getId()), MachineModule.Extra.HARVEST)) {
            actual.asDocument().remove("Crop");
        }
        return expected.equals(actual);
    }

    private static void own(BsonDocument data, String key, UUID builder) {
        if (data.isString(key) && builder.toString().equals(data.getString(key).getValue())) data.remove(key);
    }
}
