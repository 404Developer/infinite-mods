package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticChain;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticShape;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.fan.Fan;
import com.hytaleinfinite.kinetic.fluid.FluidValve;
import com.hytaleinfinite.kinetic.fluid.HosePulley;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.power.Dynamo;
import com.hytaleinfinite.kinetic.power.HandCrank;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.SpeedController;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import com.hytaleinfinite.kinetic.power.WaterWheel;
import com.hytaleinfinite.kinetic.power.Windmill;
import com.hytaleinfinite.kinetic.power.Windmills;
import com.hytaleinfinite.kinetic.steam.SteamPart;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Explicit stock items. Devices carry their own inventory, jobs, link state and settings
 * in addition to the shaft, so a disconnected rotation node alone is insufficient. */
public record RotaryStock(String id, Set<Class<?>> parts) implements KineticBlock.StockMachine {
    public static void setup() {
        register("Kinetic_Adjustable_Chain_Drive", KineticChain.class);
        register("Kinetic_Chain_Drive", KineticChain.class);
        register("Kinetic_Drill", Drill.class);
        register("Kinetic_Dynamo", Dynamo.class, BlockSides.class);
        register("Kinetic_Fan", Fan.class);
        register("Kinetic_Fluid_Valve", FluidValve.class);
        register("Kinetic_Harvester", Harvester.class);
        register("Kinetic_Mechanical_Saw", Saw.class);
        register("Kinetic_Millstone", Millstone.class);
        register("Kinetic_Mixer", Mixer.class);
        register("Kinetic_Press", Press.class);
        register("Kinetic_Rotation_Speed_Controller", SpeedController.class);
        register("Kinetic_Sequenced_Gearshift", Sequencer.class);
        register("Kinetic_Hand_Crank", HandCrank.class, KineticSource.class);
        register("Kinetic_Valve_Handle", ValveHandle.class, KineticSource.class);
        register("Kinetic_Creative_Motor", KineticSource.class);
        register("Kinetic_Mechanical_Pump", MechanicalPump.class);
        register("Kinetic_Crushing_Wheel", CrushingWheel.class);
        register("Kinetic_Mechanical_Crafter", MechanicalCrafter.class);
        register("Kinetic_Mechanical_Arm", HandlingUnit.class);
        register("Kinetic_Weighted_Ejector", HandlingUnit.class);
        register("Kinetic_Deployer", Deployer.class);
        register("Kinetic_Clock", Instrument.class);
        register(Instruments.BOARD, Instrument.class);
        register("Kinetic_Chain_Conveyor", ChainNode.class);
        register("Kinetic_Chain_Junction", ChainNode.class);
        register("Kinetic_Turntable", Bearing.class);
        register("Kinetic_Mechanical_Bearing", Bearing.class);
        register("Kinetic_Clockwork_Bearing", Bearing.class);
        register(LinearMotion.CARRIAGE);
        register(MobileWorkshop.CAR);
        register("Kinetic_Sail");
        register("Kinetic_Sail_Frame");
        register("Kinetic_Gantry_Shaft", LinearDrive.class);
        register("Kinetic_Mechanical_Piston", LinearDrive.class);
        register("Kinetic_Sticky_Mechanical_Piston", LinearDrive.class);
        register(Elevators.PULLEY, Elevator.class);
        register("Kinetic_Hose_Pulley", HosePulley.class);
        register("Kinetic_Windmill_Bearing", Windmill.class, KineticSource.class);
        register("Kinetic_Water_Wheel", WaterWheel.class, KineticSource.class);
        register("Kinetic_Steam_Engine", SteamPart.Engine.class, KineticSource.class);
        register("Kinetic_Large_Water_Wheel", WaterWheel.class, KineticSource.class);
        register("Kinetic_Rope_Pulley", LinearDrive.class);
    }

    private static void register(String id, Class<?>... parts) {
        KineticBlock.registerStock(id, new RotaryStock(id, Set.of(parts)));
    }

    private boolean panel() { return id.equals("Kinetic_Sail") || id.equals("Kinetic_Sail_Frame"); }

    @Override public boolean clear(World world, long pos) {
        return !StorageTransfer.moving(world, pos) && Bonds.detached(world, pos)
            && (!Elevators.PULLEY.equals(id) || Elevators.freePulley(world, pos))
            // A neighbouring wool block can join a sail sheet without a shaft or a glue bond.
            && (!panel() || !Windmills.wool(world, pos))
            && (!Instruments.BOARD.equals(id) || Instruments.clearDisplay(world, pos, id));
    }

    @Override public boolean collectsDrops() {
        return parts.contains(Millstone.class) || parts.contains(Saw.class)
            || id.equals("Kinetic_Weighted_Ejector") || id.equals("Kinetic_Turntable");
    }

    @Override public boolean suspended() { return id.equals("Kinetic_Rope_Pulley"); }

    @Override public boolean pairsAcrossGap() { return parts.contains(CrushingWheel.class); }

    @Override public boolean idleState(@Nonnull String state) {
        return parts.contains(Sequencer.class) && state.equals("Idle");
    }

    @Override public boolean supports(@Nonnull BlockType block) {
        if (!id.equals(block.getId()) || block.getBlockEntity() == null) return false;
        var drive = KineticBlock.of(block);
        if (drive == null || drive.carried() != panel()) return false;
        if (parts.isEmpty() && drive.shape() != (panel() ? KineticShape.NONE : KineticShape.FACE)) return false;
        var schema = block.getBlockEntity().getArchetype();
        if (schema.count() != parts.size() + 1 || !schema.contains(KineticBlock.getComponentType())) return false;
        for (int i = schema.getMinIndex(); i < schema.length(); i++) {
            var type = schema.get(i);
            if (type == null || type == KineticBlock.getComponentType()) continue;
            if (!parts.contains(type.getTypeClass()) || ChunkStore.REGISTRY.getData().getComponentCodec(type) == null) return false;
        }
        return true;
    }

    @Override public void installed(@Nonnull World world, long pos, @Nonnull UUID builder) {
        MachineOwners.printed(world, id, new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)), builder);
    }

    @Override public boolean pristine(@Nonnull World world, long pos, @Nonnull UUID builder) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (ref == null || !ref.isValid() || block == null || !supports(block)
                || KineticNetworks.of(world).stroke(x, y, z) >= 0) return false;
        var schema = block.getBlockEntity().getArchetype();
        for (int i = schema.getMinIndex(); i < schema.length(); i++) {
            var type = schema.get(i);
            if (type != null && type != KineticBlock.getComponentType()
                    && !pristine(world, pos, ref, block, type, builder)) return false;
        }
        return true;
    }

    private <T extends Component<ChunkStore>> boolean pristine(World world, long pos, Ref<ChunkStore> ref, BlockType block,
                                                               ComponentType<ChunkStore, T> type, UUID builder) {
        T live = ref.getStore().getComponent(ref, type);
        T template = block.getBlockEntity().getComponent(type);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        if (live == null || template == null || codec == null || !idle(live, world.getTick())) return false;
        if (live instanceof MachineOwners.Machine machine) {
            if (!builder.equals(machine.owner())) return false;
            @SuppressWarnings("unchecked")
            T expected = (T) template.clone();
            if (expected == template || !(expected instanceof MachineOwners.Machine controller)) return false;
            controller.bind(builder);
            template = expected;
        }
        if (live instanceof Elevator && !Elevators.loose(world, pos)) return false;
        if (live instanceof LinearDrive drive && template instanceof LinearDrive initial
                && (id.equals("Kinetic_Mechanical_Piston") || id.equals("Kinetic_Sticky_Mechanical_Piston"))) {
            return drive.factoryRack(world, pos, initial);
        }
        return codec.encode(template, new ExtraInfo()).equals(codec.encode(live, new ExtraInfo()));
    }

    /** Also reject live work and reservations that are deliberately absent from save data. */
    private static boolean idle(Component<ChunkStore> part, long tick) {
        return switch (part) {
            case MechanicalCrafter crafter -> crafter.idle() && crafter.canPack();
            case ValveHandle handle -> !handle.turning();
            case Sequencer shift -> shift.playing() < 0;
            case Press press -> !press.falling && press.compacting == null;
            case Drill drill -> drill.hold == null && drill.hurting == 0;
            case Saw saw -> saw.drive.hold == null && saw.drive.hurting == 0 && saw.load.isEmpty();
            case CrushingWheel wheel -> wheel.contents().isEmpty();
            case HandlingUnit handling -> handling.idleStock(tick);
            case ChainNode chain -> chain.connections() == 0 && chain.loadCount() == 0 && chain.spoolsOwned() == 0;
            case Deployer arm -> arm.idleStock();
            case Fan fan -> fan.idleStock();
            case MechanicalPump pump -> pump.buffered() == 0 && pump.throughput() == 0 && !pump.relaying();
            case LinearDrive drive -> drive.idleStock();
            case Windmill mill -> !mill.isTurning() && mill.rotorSize() == 0 && mill.issue() == null;
            case SteamPart.Engine engine -> engine.detached();
            case Bearing bearing -> bearing.size() == 0 && bearing.issue() == null
                && (bearing.state() == Bearing.State.RELEASED || bearing.state() == Bearing.State.STOPPED);
            default -> true;
        };
    }
}
