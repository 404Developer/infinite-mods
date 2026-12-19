package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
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
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.ui.ModuleControlPage;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A removable module attaches to one face of a finished machine, including its built parts. */
public final class MachineModule implements Component<ChunkStore>, FluidPorts {
    public static final int LIMIT = 4;
    static final long EXTRA_CAPACITY = 2_000_000;
    static final long EXTRA_INPUT = 2_000;
    /** A single plug can carry several distinct effects. The widest circuits need a second slot. */
    sealed interface Upgrade permits Kind, Extra {
        int effects();

        default int slots() { return Integer.bitCount(effects()) > 3 ? 2 : 1; }
    }

    // Generators still take only these three physical fittings.
    enum Kind implements Upgrade {
        SPEED(1), EFFICIENCY(2), CAPACITOR(4);

        private final int effects;
        Kind(int effects) { this.effects = effects; }
        @Override public int effects() { return effects; }
    }

    enum Extra implements Upgrade {
        PROCESSING(8), YIELD(16), RANGE(32), HARVEST(64), FLUID(128), INVENTORY(256), CONTROL(512),
        CULTIVATION(RANGE, HARVEST), IRRIGATION(RANGE, FLUID),

        SPLICED(Kind.SPEED, Kind.EFFICIENCY), DRIVE(Kind.SPEED, Kind.CAPACITOR), RESERVE(Kind.EFFICIENCY, Kind.CAPACITOR),
        THROUGHPUT(Kind.SPEED, PROCESSING), TANDEM(Kind.EFFICIENCY, PROCESSING), BUFFER(Kind.CAPACITOR, PROCESSING),
        EXTRACTION(Kind.SPEED, YIELD), SALVAGE(Kind.EFFICIENCY, YIELD), COLLECTION(Kind.CAPACITOR, YIELD),
        RECOVERY(PROCESSING, YIELD),

        DYNAMO(SPLICED, Kind.CAPACITOR), PRECISION(SPLICED, PROCESSING), MOMENTUM(DRIVE, PROCESSING),
        ECONOMY(RESERVE, PROCESSING), PROSPECTOR(SPLICED, YIELD), EXCAVATION(DRIVE, YIELD),
        CONCENTRATION(RESERVE, YIELD), SIFTING(Kind.SPEED, RECOVERY), RECLAMATION(Kind.EFFICIENCY, RECOVERY),
        SORTING(Kind.CAPACITOR, RECOVERY),

        INDUSTRY(DYNAMO, PROCESSING), REFINEMENT(DYNAMO, YIELD), PRODUCTION(SPLICED, RECOVERY),
        SEPARATION(DRIVE, RECOVERY), PURIFICATION(RESERVE, RECOVERY), MASTERY(INDUSTRY, YIELD);

        private final int effects;
        Extra(int effects) { this.effects = effects; }
        Extra(Upgrade first, Upgrade second) { this(first.effects() | second.effects()); }
        @Override public int effects() { return effects; }
    }

    private static final Map<String, Upgrade> UPGRADES = upgrades();

    private static Map<String, Upgrade> upgrades() {
        Map<String, Upgrade> result = new HashMap<>();
        result.put("Circuitry_Speed_Module", Kind.SPEED);
        result.put("Circuitry_Efficiency_Module", Kind.EFFICIENCY);
        result.put(Batteries.CAPACITOR, Kind.CAPACITOR);
        for (Extra extra : Extra.values()) {
            String name = extra.name().charAt(0) + extra.name().substring(1).toLowerCase(Locale.ROOT);
            result.put("Circuitry_" + name + "_Module", extra);
        }
        return Map.copyOf(result);
    }

    static boolean includes(@Nullable Upgrade fitting, Upgrade effect) {
        return fitting != null && (fitting.effects() & effect.effects()) == effect.effects();
    }

    static boolean speed(@Nullable Upgrade fitting) { return includes(fitting, Kind.SPEED); }
    static boolean efficiency(@Nullable Upgrade fitting) { return includes(fitting, Kind.EFFICIENCY); }
    static boolean capacitor(@Nullable Upgrade fitting) { return includes(fitting, Kind.CAPACITOR); }
    static boolean chillerCompatible(@Nullable Upgrade fitting) {
        return fitting != null && (fitting.effects() & ~Extra.DYNAMO.effects()) == 0;
    }

    private static String effects(Upgrade kind) {
        StringJoiner effects = new StringJoiner(" · ");
        if (speed(kind)) effects.add("Speed");
        if (efficiency(kind)) effects.add("Efficiency");
        if (capacitor(kind)) effects.add("Capacitor");
        if (includes(kind, Extra.PROCESSING)) effects.add("Extra batch");
        if (includes(kind, Extra.YIELD)) effects.add("Yield");
        if (includes(kind, Extra.RANGE)) effects.add("Range");
        if (includes(kind, Extra.HARVEST)) effects.add("Harvest");
        if (includes(kind, Extra.FLUID)) effects.add("Water");
        return effects.toString();
    }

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
                : "Press F for all modes and slot meters · Infinite Wrench cycles the presets";
        }
    }

    public static final int MAX_PULSES = 16;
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
        .append(new KeyedCodec<>("Queued", Codec.INTEGER), (m, v) -> m.queued = Math.clamp(v, 0, MAX_PULSES - 1), m -> m.queued)
        .documentation("Additional rising edges waiting behind the pending cycle.").add()
        .build();

    private static ComponentType<ChunkStore, MachineModule> type;

    private Direction fitted;
    private boolean bank;
    private boolean braced;
    private boolean high;
    private boolean pending;
    private int queued;
    private Pump pump;
    int slot;
    @Nullable
    String crop;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(MachineModule.class, "CircuitryModule", CODEC);
        for (String id : UPGRADES.keySet()) {
            BlockMotion.registerFloorFitting(id, (world, pos) -> CarriedComponent.capture(world, pos, type, null));
        }
        plugin.getEntityStoreRegistry().registerSystem(new ModulePlacement());
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, ModuleControlPage.class, ModuleControlPage.ID, ModuleControlPage::placed);
        SignalInputs.register(ModuleControlPage.ID);
        SignalOutputs.register(ModuleControlPage.ID, MachineModule::signal);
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
        return id == null ? null : UPGRADES.get(id);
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
        if (!includes(mountedAs(world, x, y, z), Extra.HARVEST)) {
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
            module.braced = false;
            module.pump = null;
            Direction outward = outward(world, x, y, z);
            if (outward == Direction.UP) {
                // Legacy upright blocks were placed next to a machine without a stored mounting face.
                Direction side = ModulePlacement.support(world, x, y, z, block.getId(), null);
                if (side != null) {
                    Blocks.place(world, x, y, z, block.getId(), ModulePlacement.rotation(side));
                } else if (ModulePlacement.isolated(world, x, y, z)) {
                    release(world, x, y, z, block.getId());
                }
                continue;
            }
            Direction side = outward.opposite();
            var support = Blocks.type(world, x + side.dx, y + side.dy, z + side.dz);
            if (support == null) {
                continue; // The adjacent chunk has not loaded.
            }
            if (Blocks.isClear(support)) {
                release(world, x, y, z, block.getId());
                continue;
            }
            module.bank = kind == Kind.CAPACITOR && Batteries.socket(world, x, y, z, side);
            if (module.bank) {
                Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
                continue;
            }
            PoweredMachine machine = includes(kind, Extra.RANGE) || kind == Extra.HARVEST
                ? null : ModulePlacement.processor(world, x, y, z, side);
            // The bracket belongs to the physical mount even when the rack has no free slots.
            module.braced = machine != null && ModulePlacement.braced(world, x, y, z, side);
            boolean working = false;
            if (machine != null && machine.fit(kind)) {
                module.fitted = side;
                working = machine.status() == PoweredMachine.Status.WORKING;
                if (kind == Extra.CONTROL) {
                    boolean enabled = module.allow(world, x, y, z);
                    machine.control(pos, enabled, module.control());
                    // The active state follows this tick's completed rack, inventory and work.
                    continue;
                } else if (kind == Extra.FLUID) {
                    working = module.transfer(world, x, y, z, machine, null);
                }
            } else if (includes(kind, Extra.RANGE) || kind == Extra.HARVEST || kind == Extra.FLUID) {
                FieldMachine field = ModulePlacement.field(world, x, y, z, side);
                if (field != null && ModulePlacement.accepts(field, kind)) {
                    module.fitted = side;
                    if (includes(kind, Extra.HARVEST) && module.crop == null) {
                        // Only this fitting used its saved slot as a crop number.
                        module.crop = HarvestCrops.selected(module);
                        module.slot = 0;
                        BlockEntities.markChanged(world, x, y, z);
                    }
                    boolean pumping = includes(kind, Extra.FLUID) && module.transfer(world, x, y, z, null, field);
                    working = pumping || field.working() && (includes(kind, Extra.HARVEST)
                        || includes(kind, Extra.RANGE) && field.framed());
                }
            } else if (machine == null && chillerCompatible(kind)) {
                FluidProcessor chiller = ModulePlacement.chiller(world, x, y, z, side);
                CompactGenerator tower = chiller == null && kind instanceof Kind
                    ? ModulePlacement.generator(world, x, y, z, side) : null;
                if (chiller != null) {
                    module.fitted = side;
                    working = chiller.working();
                } else if (tower != null) {
                    module.fitted = side;
                    working = tower.generating();
                } else if (kind instanceof Kind) {
                    Generator large = ModulePlacement.largeGenerator(world, x, y, z, side);
                    if (large != null) {
                        module.fitted = side;
                        working = large.generatedLastTick();
                    }
                }
            }
            Blocks.setState(world, x, y, z, module.state(working && kind != Kind.CAPACITOR));
        }
    }

    private String state(boolean on) {
        return braced ? (on ? "BracedOn" : "Braced") : (on ? "On" : Blocks.DEFAULT_STATE);
    }

    private static void release(World world, int x, int y, int z, String id) {
        if (Blocks.place(world, x, y, z, "air", Direction.UP)) {
            DroppedItems.drop(world, x + .5, y + .5, z + .5, new ItemStack(id, 1));
        }
    }

    /** Select a mode on the fitting itself, so one wrench never edits a neighbouring machine. */
    @Nullable
    public static Message cycle(World world, int x, int y, int z) {
        MachineModule module = at(world, x, y, z);
        var kind = module == null ? null : module.mountedAs(world, x, y, z);
        if (kind == Extra.CONTROL) {
            ControlMode next = module.mode().next();
            return module.select(world, x, y, z, next) ? Message.translation("circuitry.module." + next.label()) : null;
        } else if (includes(kind, Extra.FLUID) && module.pump != null && module.pump.live()) {
            if (module.pump.field == null) {
                module.slot = 1 - module.slot % 2;
                module.pump = null;
            }
        } else {
            return null;
        }
        BlockEntities.markChanged(world, x, y, z);
        return Message.translation(module.slot % 2 == 0 ? "circuitry.module.intake" : "circuitry.module.discharge");
    }

    public ControlMode mode() {
        return slot < ControlMode.MODES.size() ? ControlMode.MODES.get(slot) : ControlMode.HIGH;
    }

    public int pulses() {
        return pending && mode() == ControlMode.PULSE ? 1 + queued : 0;
    }

    /** A detached, disabled or replaced fitting can neither read nor configure a processor. */
    @Nullable
    public PoweredMachine controller(World world, int x, int y, int z) {
        var machine = at(world, x, y, z) == this && mountedAs(world, x, y, z) == Extra.CONTROL
            ? ModulePlacement.processor(world, x, y, z, fitted) : null;
        return machine != null && machine.controlledBy(BlockPos.pack(x, y, z)) ? machine : null;
    }

    public boolean select(World world, int x, int y, int z, ControlMode choice) {
        PoweredMachine machine = controller(world, x, y, z);
        if (machine == null || choice == null || !choice.available(machine)) {
            return false;
        }
        if (mode() != choice) {
            slot = choice.ordinal();
            pending = false;
            queued = 0;
            // Setting pulse while a lever is held must not issue an order.
            high = SignalInputs.level(world, x, y, z) > 0;
            BlockEntities.markChanged(world, x, y, z);
        }
        return true;
    }

    private Control control() {
        return switch (mode()) {
            case HIGH -> Control.HIGH;
            case LOW -> Control.LOW;
            case PULSE -> high ? Control.PULSE_ON : Control.PULSE_OFF;
            default -> Control.METER;
        };
    }

    private static SignalOutputs.Output signal(World world, int x, int y, int z) {
        var module = at(world, x, y, z);
        Direction face = outward(world, x, y, z);
        var machine = module == null || !module.mode().meter() ? null : module.controller(world, x, y, z);
        return new SignalOutputs.Output(machine == null ? 0 : module.mode().level(machine), face);
    }

    /** A pulse authorises one complete stroke, even if it must wait for power, supplies or room. */
    private boolean allow(World world, int x, int y, int z) {
        boolean level = SignalInputs.level(world, x, y, z) > 0;
        ControlMode mode = mode();
        if (mode != ControlMode.PULSE) {
            return mode.meter() || (mode == ControlMode.HIGH) == level;
        }
        if (level != high) {
            high = level;
            if (level) {
                queued = pending ? Math.min(MAX_PULSES - 1, queued + 1) : 0;
                pending = true;
            }
            BlockEntities.markChanged(world, x, y, z);
        }
        return pending;
    }

    static void report(World world, long pos, PoweredMachine machine) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var module = at(world, x, y, z);
        if (module == null) {
            return;
        }
        if (module.pending && machine.status() == PoweredMachine.Status.WORKING && machine.progressShare() == 0) {
            module.pending = module.queued > 0;
            module.queued = Math.max(0, module.queued - 1);
            BlockEntities.markChanged(world, x, y, z);
        }
        boolean on = module.mode().meter() ? module.mode().level(machine) > 0 : !machine.gated() && !machine.pausedBySignal();
        Blocks.setState(world, x, y, z, module.state(on));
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
            return at(world, x, y, z) == module && module.fitted == side && includes(module.mountedAs(world, x, y, z), Extra.FLUID)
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
            if (side.dy != 0 || side == front || !includes(attachment(world, x, y, z, side), Extra.HARVEST)) {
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
                if (kind != null && Integer.bitCount(kind.effects()) > 1) {
                    lines.add(effects(kind));
                }
                PoweredMachine processor = ModulePlacement.processor(world, x, y, z, module.fitted);
                if (kind != null && processor != null) {
                    lines.add(kind.slots() + (kind.slots() == 1 ? " slot" : " slots") + " · "
                        + processor.slotsUsed() + " / " + processor.moduleLimit() + " in use");
                }
                if (kind == Extra.CONTROL) {
                    lines.add(switch (module.mode()) {
                        case HIGH -> "Run on high signal";
                        case LOW -> "Run on low signal";
                        case PULSE -> module.pending ? "Requested cycles · " + module.pulses() + " / " + MAX_PULSES
                            : "Waiting for a rising pulse";
                        default -> "Send " + module.mode().label() + " · "
                            + signal(world, x, y, z).level() + " / 15 from the outer face";
                    });
                    Control control = module.control();
                    if (!module.pending) {
                        lines.add(control.hint);
                    }
                    lines.add(control.wrenchHint());
                    lines.add("A direct signal to the machine always pauses work");
                } else if (includes(kind, Extra.FLUID) && module.pump != null) {
                    lines.add(module.pump.drain ? "Pump out separated fluid" : "Draw wash water");
                    lines.add(module.pump.amount() + " / " + module.pump.capacity() + " mB · up to " + FLOW + " mB/t from adjacent tanks");
                    if (module.pump.field == null) {
                        lines.add("Use the Infinite Wrench to reverse the pump");
                    }
                } else if (includes(kind, Extra.HARVEST)) {
                    lines.add("Crops · " + HarvestCrops.name(HarvestCrops.selected(module)) + " · press F to choose");
                    lines.add("Terrain · lift exposed blocks intact");
                }
            } else {
                var block = Blocks.withoutState(Blocks.type(world, x, y, z));
                var kind = kind(block == null ? null : block.getId());
                var host = ModulePlacement.processor(world, x, y, z, outward(world, x, y, z).opposite());
                if (kind != null && host != null && host.accepts(kind) && !host.hasRoom(kind)) {
                    lines.add(kind == Extra.CONTROL && host.controlModules() > 0
                        ? "Inactive · another Control Module is already fitted"
                        : "Inactive · needs " + kind.slots() + (kind.slots() == 1 ? " slot" : " slots")
                            + " · " + host.slotsUsed() + " / " + host.moduleLimit() + " in use");
                    lines.add("Remove a fitting or upgrade the machine cores");
                } else {
                    lines.add("Mount on a finished machine with a free slot");
                }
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
        copy.queued = queued;
        return copy;
    }
}
