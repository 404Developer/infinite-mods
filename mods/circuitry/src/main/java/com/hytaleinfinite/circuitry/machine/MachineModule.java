package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A removable module attaches to one face of a finished machine, including its built parts. */
public final class MachineModule implements Component<ChunkStore>, FluidPorts {
    public static final int LIMIT = 4;
    static final long EXTRA_CAPACITY = 2_000_000;
    static final long EXTRA_INPUT = 2_000;
    // Generator and chiller sockets take only the three standard fittings.
    sealed interface Upgrade permits Kind, Extra {}
    enum Kind implements Upgrade { SPEED, EFFICIENCY, CAPACITOR }
    enum Extra implements Upgrade { YIELD, PROCESSING, SPLICED, RANGE, INVENTORY, CONTROL, FLUID, HARVEST, RECOVERY, TANDEM }

    /** A pulse needs a new rising edge. The last settled level tells the player how to make one. */
    public enum Control {
        HIGH("Keep the signal on for continuous work · F on the lever"),
        LOW("Keep the signal off for continuous work · F on the lever"),
        PULSE_OFF("One cycle per pulse · Turn the signal on (F once on the lever)"),
        PULSE_ON("One cycle per pulse · Turn the signal off, then on (F twice on the lever)"),
        METER("Meter output only · The module allows continuous work");

        final String hint;

        Control(String hint) {
            this.hint = hint;
        }

        String wrenchHint() {
            return this == PULSE_ON || this == PULSE_OFF
                ? "For continuous work, set the module to Run high with the Infinite Wrench"
                : "Use the Infinite Wrench to cycle through high, low, pulse and four meters";
        }
    }

    private static final String CONTROL = "Circuitry_Control_Module";
    private static final String FLUID = "Circuitry_Fluid_Module";
    private static final String[] CONTROL_MODES = {"high", "low", "pulse", "charge", "progress", "active", "stock"};
    private static final int FLOW = 100;

    public static final BuilderCodec<MachineModule> CODEC = BuilderCodec.builder(MachineModule.class, MachineModule::new)
        .append(new KeyedCodec<>("Slot", Codec.INTEGER), (m, v) -> m.slot = Math.max(0, v), m -> m.slot)
        .documentation("Selected inventory slot, operating mode or legacy harvest filter.").add()
        .append(new KeyedCodec<>("Crop", Codec.STRING), (m, v) -> m.crop = v, m -> m.crop)
        .documentation("Exact crop family ID or All. Missing on older modules that stored a slot.").add()
        .append(new KeyedCodec<>("High", Codec.BOOLEAN), (m, v) -> m.high = v, m -> m.high)
        .documentation("Last settled signal level, to avoid retriggering on reload.").add()
        .append(new KeyedCodec<>("Pending", Codec.BOOLEAN), (m, v) -> m.pending = v, m -> m.pending)
        .documentation("A single cycle has been requested and has not yet finished.").add()
        .build();

    private static ComponentType<ChunkStore, MachineModule> type;

    private Direction fitted;
    private boolean bank;
    private boolean high;
    private boolean pending;
    private Pump pump;
    int slot;
    @Nullable
    String crop;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(MachineModule.class, "CircuitryModule", CODEC);
        plugin.getEntityStoreRegistry().registerSystem(new ModulePlacement());
        SignalInputs.register(CONTROL);
        SignalOutputs.register(CONTROL, MachineModule::signal);
        FluidLookup.registerComponent(type);
        InventoryModule.setup();
        HarvestCrops.setup(plugin);
        Inspector.register(MachineModule::inspect);
    }

    public static BlockTracker track(JavaPlugin plugin) {
        BlockTracker tracker = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        return tracker;
    }

    @Nullable
    static Upgrade kind(@Nullable String id) {
        return switch (id) {
            case "Circuitry_Speed_Module" -> Kind.SPEED;
            case "Circuitry_Efficiency_Module" -> Kind.EFFICIENCY;
            case Batteries.CAPACITOR -> Kind.CAPACITOR;
            case "Circuitry_Yield_Module" -> Extra.YIELD;
            case "Circuitry_Processing_Module" -> Extra.PROCESSING;
            case "Circuitry_Spliced_Module" -> Extra.SPLICED;
            case "Circuitry_Range_Module" -> Extra.RANGE;
            case "Circuitry_Inventory_Module" -> Extra.INVENTORY;
            case CONTROL -> Extra.CONTROL;
            case FLUID -> Extra.FLUID;
            case "Circuitry_Harvest_Module" -> Extra.HARVEST;
            case "Circuitry_Recovery_Module" -> Extra.RECOVERY;
            case "Circuitry_Tandem_Module" -> Extra.TANDEM;
            case null, default -> null;
        };
    }

    /** Read the saved mounting direction before a tower burns, even on the first tick after loading. */
    @Nullable
    static Kind mounted(World world, int x, int y, int z, Direction face) {
        return attachment(world, x, y, z, face) instanceof Kind standard ? standard : null;
    }

    @Nullable
    static Upgrade attachment(World world, int x, int y, int z, Direction face) {
        int mx = x + face.dx, mz = z + face.dz;
        if (face.dy != 0 || BlockEntities.get(type, world, mx, y, mz) == null) {
            return null;
        }
        var block = Blocks.withoutState(Blocks.type(world, mx, y, mz));
        return block != null && outward(world, mx, y, mz) == face ? kind(block.getId()) : null;
    }

    @Nullable
    public static MachineModule at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    Direction inventorySide(World world, int x, int y, int z) {
        return mountedAs(world, x, y, z) == Extra.INVENTORY ? fitted : null;
    }

    @Nullable
    FieldMachine harvester(World world, int x, int y, int z) {
        if (mountedAs(world, x, y, z) != Extra.HARVEST) {
            return null;
        }
        FieldMachine machine = ModulePlacement.field(world, x, y, z, fitted);
        return machine != null && machine.kind() == FieldMachine.Kind.BREAKER ? machine : null;
    }

    @Nullable
    private Upgrade mountedAs(World world, int x, int y, int z) {
        var block = fitted == null ? null : Blocks.withoutState(Blocks.type(world, x, y, z));
        return block != null && outward(world, x, y, z) == fitted.opposite() ? kind(block.getId()) : null;
    }

    private static Direction outward(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
    }

    /** Stable ordering for excess modules. Breaking a support releases only its own attachment. */
    static void assign(World world, long[] positions) {
        Arrays.sort(positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            MachineModule module = BlockEntities.get(type, world, x, y, z);
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (module == null || block == null) {
                continue;
            }
            Upgrade kind = kind(block.getId());
            if (kind == null) {
                continue;
            }
            module.fitted = null;
            module.bank = false;
            module.pump = null;
            Direction outward = outward(world, x, y, z);
            if (outward == Direction.UP) {
                // Legacy upright blocks were placed next to a machine without a stored mounting face.
                Direction side = ModulePlacement.support(world, x, y, z, block.getId(), null);
                if (side != null) {
                    Blocks.place(world, x, y, z, block.getId(), ModulePlacement.rotation(side));
                }
                continue;
            }
            Direction side = outward.opposite();
            var support = Blocks.type(world, x + side.dx, y + side.dy, z + side.dz);
            if (support == null) {
                continue; // The adjacent chunk has not loaded.
            }
            if (Blocks.isClear(support)) {
                if (Blocks.place(world, x, y, z, "air", Direction.UP)) {
                    DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(block.getId(), 1));
                }
                continue;
            }
            module.bank = kind == Kind.CAPACITOR && Batteries.socket(world, x, y, z, side);
            if (module.bank) {
                continue;
            }
            PoweredMachine machine = kind == Extra.RANGE || kind == Extra.HARVEST
                ? null : ModulePlacement.processor(world, x, y, z, side);
            boolean working = false;
            if (machine != null && machine.fit(kind)) {
                module.fitted = side;
                working = machine.status() == PoweredMachine.Status.WORKING;
                if (kind == Extra.CONTROL) {
                    boolean enabled = module.allow(world, x, y, z);
                    machine.control(pos, enabled, module.control());
                    working = module.mode() < 3 ? enabled : module.reading(machine) > 0;
                } else if (kind == Extra.FLUID) {
                    working = module.transfer(world, x, y, z, machine, null);
                }
            } else if (kind == Extra.RANGE || kind == Extra.HARVEST || kind == Extra.FLUID) {
                FieldMachine field = ModulePlacement.field(world, x, y, z, side);
                if (field != null && (kind == Extra.RANGE || kind == Extra.HARVEST && field.kind() == FieldMachine.Kind.BREAKER
                        || kind == Extra.FLUID && field.kind() == FieldMachine.Kind.FERTILIZER)) {
                    module.fitted = side;
                    if (kind == Extra.HARVEST && module.crop == null) {
                        // Only this fitting used its saved slot as a crop number.
                        module.crop = HarvestCrops.selected(module);
                        module.slot = 0;
                        BlockEntities.markChanged(world, x, y, z);
                    }
                    working = kind == Extra.FLUID ? module.transfer(world, x, y, z, null, field)
                        : field.working() && (kind == Extra.HARVEST || field.framed());
                }
            } else if (machine == null && kind instanceof Kind) {
                FluidProcessor chiller = ModulePlacement.chiller(world, x, y, z, side);
                CompactGenerator tower = chiller == null ? ModulePlacement.generator(world, x, y, z, side) : null;
                if (chiller != null) {
                    module.fitted = side;
                    working = chiller.working();
                } else if (tower != null) {
                    module.fitted = side;
                    working = tower.generating();
                } else {
                    Generator large = ModulePlacement.largeGenerator(world, x, y, z, side);
                    if (large != null) {
                        module.fitted = side;
                        working = large.generatedLastTick();
                    }
                }
            }
            if (kind != Kind.CAPACITOR) {
                Blocks.setState(world, x, y, z, working ? "On" : Blocks.DEFAULT_STATE);
            }
        }
    }

    /** Select a mode on the fitting itself, so one wrench never edits a neighbouring machine. */
    @Nullable
    public static Message cycle(World world, int x, int y, int z) {
        MachineModule module = at(world, x, y, z);
        var kind = module == null ? null : module.mountedAs(world, x, y, z);
        if (kind == Extra.CONTROL && ModulePlacement.processor(world, x, y, z, module.fitted) != null) {
            module.slot = (module.mode() + 1) % CONTROL_MODES.length;
            module.pending = false;
            module.high = SignalInputs.level(world, x, y, z) > 0;
        } else if (kind == Extra.FLUID && module.pump != null && module.pump.live()) {
            if (module.pump.field == null) {
                module.slot = 1 - module.slot % 2;
                module.pump = null;
            }
        } else {
            return null;
        }
        BlockEntities.markChanged(world, x, y, z);
        if (kind == Extra.FLUID) {
            return Message.translation(module.slot % 2 == 0 ? "circuitry.module.intake" : "circuitry.module.discharge");
        }
        return Message.translation("circuitry.module." + CONTROL_MODES[module.mode()]);
    }

    private int mode() {
        return slot % CONTROL_MODES.length;
    }

    private Control control() {
        return switch (mode()) {
            case 0 -> Control.HIGH;
            case 1 -> Control.LOW;
            case 2 -> high ? Control.PULSE_ON : Control.PULSE_OFF;
            default -> Control.METER;
        };
    }

    private static SignalOutputs.Output signal(World world, int x, int y, int z) {
        var module = at(world, x, y, z);
        Direction face = outward(world, x, y, z);
        var machine = module == null || module.mode() < 3 || module.mountedAs(world, x, y, z) != Extra.CONTROL
            ? null : ModulePlacement.processor(world, x, y, z, module.fitted);
        return new SignalOutputs.Output(machine == null ? 0 : module.reading(machine), face);
    }

    private int reading(PoweredMachine machine) {
        return switch (mode()) {
            case 3 -> new SignalReadings.Reading(SignalReadings.Kind.ENERGY, machine.getAmount(), machine.getCapacity()).level();
            case 4 -> new SignalReadings.Reading(SignalReadings.Kind.ACTIVITY, machine.progressShare(), 1).level();
            case 5 -> machine.status() == PoweredMachine.Status.WORKING ? SignalInputs.MAX : 0;
            case 6 -> {
                double used = 0;
                for (short i = 0; i < machine.outputSlots(); i++) {
                    ItemStack stack = machine.output().getItemStack(i);
                    if (!ItemStack.isEmpty(stack)) {
                        used += (double) stack.getQuantity() / Math.max(1, stack.getItem().getMaxStack());
                    }
                }
                yield new SignalReadings.Reading(SignalReadings.Kind.ITEMS, used, machine.outputSlots()).level();
            }
            default -> 0;
        };
    }

    /** A pulse authorises one complete stroke, even if it must wait for power, supplies or room. */
    private boolean allow(World world, int x, int y, int z) {
        boolean level = SignalInputs.level(world, x, y, z) > 0;
        int mode = mode();
        if (mode != 2) {
            return mode >= 3 || (mode == 0) == level;
        }
        if (level != high) {
            high = level;
            pending |= level;
            BlockEntities.markChanged(world, x, y, z);
        }
        return pending;
    }

    static void completed(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var module = at(world, x, y, z);
        if (module != null && module.pending) {
            module.pending = false;
            BlockEntities.markChanged(world, x, y, z);
        }
    }

    /** The exposed end can couple a tank directly. Pipes may use the other free faces as well. */
    private boolean transfer(World world, int x, int y, int z, @Nullable PoweredMachine machine, @Nullable FieldMachine field) {
        long base = Blocks.base(world, x + fitted.dx, y + fitted.dy, z + fitted.dz);
        boolean drain = machine != null && slot % 2 != 0;
        FluidPort tank = field != null ? field.inlet() : drain ? machine.fluidPort(null) : machine.washWater();
        pump = new Pump(world, x, y, z, this, fitted, base, field, machine, tank, drain);
        if (drain ? tank.amount() == 0 : tank.amount() >= tank.capacity()) {
            return false;
        }
        int tx = x - fitted.dx, ty = y - fitted.dy, tz = z - fitted.dz;
        if (Blocks.base(world, tx, ty, tz) == base) {
            return false;
        }
        var other = FluidLookup.find(world, tx, ty, tz, fitted);
        if (other == null) {
            return false;
        }
        // This host was resolved on this tick. Only cached ports used by pipes need to resolve it again.
        int moved = drain ? FluidLookup.move(tank, other, FLOW) : FluidLookup.move(other, tank, FLOW);
        return pump.changed(moved, false) > 0;
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return pump != null && side != fitted && pump.live() ? pump : null;
    }

    /** No fluid lives on the removable part. Validate old pipe handles against both loaded ends. */
    private record Pump(World world, int x, int y, int z, MachineModule module, Direction side, long base,
                        FieldMachine field, PoweredMachine machine, FluidPort tank, boolean drain) implements FluidPort {
        boolean live() {
            return at(world, x, y, z) == module && module.fitted == side && module.mountedAs(world, x, y, z) == Extra.FLUID
                && module.pump != null && module.pump.drain == drain
                && (field != null ? ModulePlacement.field(world, x, y, z, side) == field
                    : ModulePlacement.processor(world, x, y, z, side) == machine);
        }

        @Override @Nonnull public String fluid() { return live() ? tank.fluid() : ""; }
        @Override public int amount() { return live() ? tank.amount() : 0; }
        @Override public int capacity() { return live() ? tank.capacity() : 0; }
        @Override public boolean canInsert() { return !drain && live(); }
        @Override public boolean canExtract() { return drain && live(); }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            return canInsert() ? changed(tank.insert(id, amount, simulate), simulate) : 0;
        }

        @Override
        public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() ? changed(tank.extract(id, amount, simulate), simulate) : 0;
        }

        private int changed(int moved, boolean simulate) {
            if (!simulate && moved > 0) {
                BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
            }
            return moved;
        }
    }

    /** The breaker already checked permissions, obstructions, maturity and exposed terrain.
     * Rebuilding this job at contact also cancels a stroke if the fitting was removed. */
    @Nullable
    static FieldWork.Job harvest(World world, long from, Direction front, boolean crops, FieldWork.Job ordinary) {
        int x = BlockPos.x(from), y = BlockPos.y(from), z = BlockPos.z(from);
        boolean filtered = false;
        for (Direction side : Direction.ALL) {
            if (side.dy != 0 || side == front || attachment(world, x, y, z, side) != Extra.HARVEST) {
                continue;
            }
            if (!crops) {
                var at = ordinary.at();
                if (Item.getAssetMap().getAsset(at.block().getId()) == null
                        || FieldWork.material(new ItemStack(at.block().getId())) != at.block()) {
                    return null;
                }
                return new FieldWork.Job(at, "Lift", ordinary.cost(), ordinary.seconds(), ordinary.drops());
            }
            var mount = at(world, x + side.dx, y, z + side.dz);
            if (mount == null) {
                return null;
            }
            // Several heads may name different crops. Any matching head can collect this cell.
            if (HarvestCrops.matches(HarvestCrops.selected(mount), ordinary.at().block())) {
                return ordinary;
            }
            filtered = true;
        }
        return filtered ? null : ordinary;
    }

    static boolean lifting(FieldWork.Job job) {
        return "Lift".equals(job.change());
    }

    static boolean room(FieldMachine field, FieldWork.Job job) {
        return ContainerPort.of(field.output()).insert(new ItemStack(job.at().block().getId()), true) == 1;
    }

    /** Replace one plain block without generating its usual fragments, then deliver the intact item. */
    static int lift(World world, FieldMachine field, FieldWork.Job job) {
        var at = job.at();
        if (field.kind() != FieldMachine.Kind.BREAKER || field.crops() || !at.unchanged(world)
                || !FieldWork.plain(world, at) || !room(field, job)
                || !Blocks.place(world, at.x(), at.y(), at.z(), "air", Direction.UP)) {
            return 0;
        }
        ItemStack item = new ItemStack(at.block().getId());
        if (ContainerPort.of(field.output()).insert(item, false) == 0) {
            DroppedItems.drop(world, at.x() + .5, at.y() + .5, at.z() + .5, item);
        }
        return job.cost();
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        MachineModule module = BlockEntities.get(type, world, x, y, z);
        if (module != null) {
            if (module.bank) {
                lines.add("Fitted to a Large Battery");
            } else if (module.fitted != null) {
                lines.add(module.fitted == Direction.UP ? "Fitted under the Powered Furnace"
                    : "Fitted to the machine to the " + module.fitted.name().toLowerCase(java.util.Locale.ROOT));
                var port = InventoryModule.find(world, x, y, z, null);
                if (port != null) {
                    lines.add(port.description() + " · use the Infinite Wrench to change slots");
                }
                var kind = module.mountedAs(world, x, y, z);
                if (kind == Extra.CONTROL) {
                    lines.add(switch (module.mode()) {
                        case 1 -> "Run on low signal";
                        case 2 -> module.pending ? "Pulse accepted · one cycle pending" : "Waiting for a rising pulse";
                        case 3, 4, 5, 6 -> "Send " + CONTROL_MODES[module.mode()] + " · "
                            + signal(world, x, y, z).level() + " / 15 from the outer face";
                        default -> "Run on high signal";
                    });
                    Control control = module.control();
                    if (module.mode() != 2 || !module.pending) {
                        lines.add(control.hint);
                    }
                    lines.add(control.wrenchHint());
                    lines.add("A direct signal to the machine always pauses work");
                } else if (kind == Extra.FLUID && module.pump != null) {
                    lines.add(module.pump.drain ? "Pump out separated fluid" : "Draw wash water");
                    lines.add(module.pump.amount() + " / " + module.pump.capacity() + " mB · up to " + FLOW + " mB/t from adjacent tanks");
                    if (module.pump.field == null) {
                        lines.add("Use the Infinite Wrench to reverse the pump");
                    }
                } else if (kind == Extra.HARVEST) {
                    lines.add("Crops · " + HarvestCrops.name(HarvestCrops.selected(module)) + " · press F to choose");
                    lines.add("Terrain · lift exposed blocks intact");
                } else if (kind == Extra.RECOVERY || kind == Extra.TANDEM) {
                    lines.add(kind == Extra.RECOVERY ? "Extra batch and increased yield" : "Extra batch and improved efficiency");
                }
            } else {
                lines.add("Mount on a finished machine with a free slot");
            }
        }
    }

    @Override
    public MachineModule clone() {
        var copy = new MachineModule();
        copy.slot = slot;
        copy.crop = crop;
        copy.high = high;
        copy.pending = pending;
        return copy;
    }
}
