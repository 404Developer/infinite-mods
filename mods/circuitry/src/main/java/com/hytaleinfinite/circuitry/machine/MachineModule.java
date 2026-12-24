package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockConfigSync;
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
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A removable module attaches to one face of a finished machine, including its built parts. */
public final class MachineModule implements BlockConfigSync.Configurable<MachineModule>, FluidPorts {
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
        SYNERGY(1024), ACCEPTOR(2048), HUNTER(4096), BURST(8192), QUARRY(16384),
        EXTENDER(32768), BANK(65536), HEART(131072), SPECIMEN(262144),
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

    private boolean provides(@Nullable Upgrade fitting, Upgrade effect, long tick) {
        return includes(fitting, effect) || fitting == Extra.HEART && socketTick >= tick - 1
            && contents.stream().anyMatch(id -> includes(kind(id), effect));
    }

    static boolean attached(World world, int x, int y, int z, Direction side, Upgrade effect) {
        var fitting = attachment(world, x, y, z, side);
        if (fitting != Extra.HEART) return includes(fitting, effect);
        var module = at(world, x + side.dx, y + side.dy, z + side.dz);
        return module != null && module.provides(fitting, effect, world.getTick());
    }

    static boolean speed(@Nullable Upgrade fitting) { return includes(fitting, Kind.SPEED); }
    static boolean efficiency(@Nullable Upgrade fitting) { return includes(fitting, Kind.EFFICIENCY); }
    static boolean capacitor(@Nullable Upgrade fitting) { return includes(fitting, Kind.CAPACITOR); }
    static boolean driveCompatible(@Nullable Upgrade fitting) {
        return fitting != null && (fitting.effects() & ~Extra.DYNAMO.effects()) == 0;
    }

    static boolean chillerCompatible(@Nullable Upgrade fitting) {
        return fitting != null && (fitting.effects() & ~Extra.INDUSTRY.effects()) == 0;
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
        if (includes(kind, Extra.FLUID)) effects.add("Fluid");
        if (kind instanceof Extra extra && extra.effects() >= Extra.SYNERGY.effects()) effects.add(extra.name().toLowerCase(Locale.ROOT));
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
        .append(new KeyedCodec<>("Heart", Codec.BOOLEAN), (m, v) -> m.heart = v, m -> m.heart)
        .documentation("This block is the housing of a spliced fitting.").add()
        .append(new KeyedCodec<>("Integrated", Codec.BOOLEAN), (m, v) -> m.integrated = v, m -> m.integrated)
        .documentation("Built from the modules alone, with no separate housing to return.").add()
        .append(new KeyedCodec<>("Fittings", Codec.STRING), (m, v) -> m.contents = unpack(v), m -> String.join(",", m.contents))
        .documentation("Ordered list of components inside a spliced heart.").add()
        .append(new KeyedCodec<>("Slot", Codec.INTEGER), (m, v) -> m.slot = Math.max(0, v), m -> m.slot)
        .documentation("Selected inventory slot, operating mode or legacy harvest filter.").add()
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (m, v) -> m.builder = v, m -> m.builder)
        .documentation("Installer of a pipe, signal or power fitting, for unattended access checks.").add()
        .append(new KeyedCodec<>("Exchange", Codec.BOOLEAN), (m, v) -> m.exchange = v, m -> m.exchange)
        .documentation("Allow a selected tray to accept and return items in both directions.").add()
        .append(new KeyedCodec<>("IncludeLiquid", Codec.BOOLEAN), (m, v) -> m.includeLiquid = v, m -> m.includeLiquid)
        .documentation("Include the corresponding drone tank in individual cargo readings.").add()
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

    List<String> contents = List.of();
    private boolean heart;
    boolean integrated;

    @Override public void copySettingsFrom(@Nonnull MachineModule template) { heart = template.heart; }

    private List<ItemStack> returns() {
        if (!heart && contents.isEmpty()) return List.of();
        var result = new java.util.ArrayList<ItemStack>();
        if (!integrated) result.add(new ItemStack(Splicing.HEART));
        for (String id : contents) result.add(new ItemStack(id));
        return result;
    }
    private long socketTick = Long.MIN_VALUE;
    private long inputTick = Long.MIN_VALUE;
    private long accepted;
    private long socketLimit;
    private boolean wired;

    void enableSocket(long tick, Upgrade kind) {
        long count = kind == Extra.ACCEPTOR ? 1 :
            contents.stream().filter(id -> kind(id) == Extra.ACCEPTOR).count();
        socketLimit = 5_000 * count;
        socketTick = tick;
    }

    private boolean checkingPower;
    private boolean checkingFluid;

    boolean acceptsPower(World world, long pos, long base) {
        if (checkingPower) return false;
        checkingPower = true;
        try {
            return permitted(world, pos, base, Extra.ACCEPTOR, builder);
        } finally {
            checkingPower = false;
        }
    }

    // A neighbour may run just before this tick's module assignment. The plug stays
    // connected even when its entire transfer allowance has already been spent.
    boolean powerSocket(long tick) {
        return socketLimit > 0 && socketTick >= tick - 1;
    }

    long available(long tick) {
        if (!powerSocket(tick)) return 0;
        return socketLimit - (inputTick == tick ? accepted : 0);
    }

    void receive(long tick, long amount) {
        accepted = (inputTick == tick ? accepted : 0) + amount;
        inputTick = tick;
    }
    private Direction fitted;
    private UpgradeRack rack;
    private MachineSlots installed;
    @Nullable private UUID builder;
    private boolean includeLiquid;
    private boolean exchange;
    private long revision;

    public boolean includeLiquid() { return includeLiquid; }
    public boolean exchange() { return exchange; }
    public int selection() { return slot; }
    long revision() { return revision; }
    public int used() { return rack == null ? 0 : rack.used(); }
    public int limit() { return rack == null ? 0 : rack.limit(); }

    void unbind() {
        installed = null;
        rack = null;
    }

    /** A rack acts on a control only if the complete fitting fits in this tick's slot budget. */
    boolean bind(World world, long pos, long base, UpgradeRack active, Upgrade kind) {
        rack = active;
        installed = MachineSlots.at(world, base);
        socketTick = world.getTick();
        if (installed == null || kind != Extra.CONTROL || mode().meter()) return false;
        // Only batch processors support queued pulses. A moved pulse fitting remains inert here.
        if (mode() == ControlMode.PULSE) return false;
        return !permitted(world, pos, base, kind, builder)
            || !allow(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    static List<String> unpack(String saved) {
        if (saved == null || saved.length() > 1600) return List.of();
        // A rack can include seven physical supports in addition to the 29 ordinary fittings.
        var parts = Arrays.stream(saved.split(",")).filter(id -> canSplice(kind(id)) || kind(id) == Extra.EXTENDER)
            .limit(Splicing.LIMIT + 7).toList();
        if (parts.size() > Splicing.LIMIT) {
            long supports = parts.stream().filter(id -> UpgradeRack.extendsRack(kind(id))).count();
            if (supports > 7 || parts.size() - supports > Splicing.LIMIT) return parts.subList(0, Splicing.LIMIT);
        }
        return parts;
    }

    static boolean canSplice(Upgrade kind) {
        return chillerCompatible(kind) || kind == Extra.BANK || kind == Extra.SYNERGY || kind == Extra.ACCEPTOR || kind == Extra.BURST
            || kind == Extra.QUARRY || kind == Extra.HUNTER || kind == Extra.SPECIMEN || kind == Extra.FLUID || includes(kind, Extra.RANGE) || kind == Extra.HARVEST
            || kind != null && (kind.effects() & ~(Extra.MASTERY.effects())) == 0;
    }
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
        PlacedBlockTracker.setup(plugin);
        plugin.getEntityStoreRegistry().registerSystem(new ModulePlacement());
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, ModuleControlPage.class, ModuleControlPage.ID, ModuleControlPage::placed);
        SignalInputs.register(ModuleControlPage.ID);
        SignalOutputs.register(ModuleControlPage.ID, MachineModule::signal);
        FluidLookup.registerComponent(type);
        EnergyLookup.registerProvider(UpgradeRack::port);
        plugin.getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(type) {});
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(type, MachineModule::returns, true) {});
        InventoryModule.setup();
        HarvestCrops.setup(plugin);
        Inspector.register(MachineModule::inspect);
    }

    public static BlockTracker track(JavaPlugin plugin) {
        BlockTracker tracker = new PlacedBlockTracker<>(type, UPGRADES.keySet()) {
            @Override protected void installed(MachineModule module, ItemStack stack, UUID builder) {
                if (module.heart) Splicing.install(module, stack);
                module.builder = builder;
            }
        };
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
        if (!provides(mountedAs(world, x, y, z), Extra.HARVEST, world.getTick())) {
            return null;
        }
        FieldMachine machine = ModulePlacement.field(world, x, y, z, fitted);
        if (machine != null) for (var entry : machine.sockets()) {
            if (entry.module() == this && entry.harvest()) return machine;
        }
        return null;
    }

    @Nullable
    private Upgrade mountedAs(World world, int x, int y, int z) {
        var block = fitted == null ? null : Blocks.withoutState(Blocks.type(world, x, y, z));
        return block != null && outward(world, x, y, z) == fitted.opposite() ? kind(block.getId()) : null;
    }

    static Direction outward(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0));
    }

    /** Stable ordering for excess modules. Breaking a support releases only its own attachment. */
    static void assign(World world, long[] positions) {
        Arrays.sort(positions);
        // Reserve the extra sockets before assigning any plug, independent of coordinate order.
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            var fitting = block == null ? null : kind(block.getId());
            if (UpgradeRack.extendsRack(fitting)) {
                var host = ModulePlacement.processor(world, x, y, z, outward(world, x, y, z).opposite());
                if (host != null) host.extend(fitting == Extra.BANK);
            }
        }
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
            // The wire may be older than this fitting, or a waiting plug can gain a
            // rack slot without any of its neighbours changing. Only rebuild on changes.
            boolean wired = module.powerSocket(world.getTick());
            if (wired != module.wired) {
                module.wired = wired;
                EnergyNetworks.of(world).refresh(x, y, z);
            }
            module.fitted = null;
            module.bank = false;
            module.braced = false;
            module.pump = null;
            Direction outward = outward(world, x, y, z);
            if (outward == Direction.UP && !UpgradeRack.accepts(world, BlockPos.offset(pos, Direction.DOWN), kind)) {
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
            PoweredMachine machine = ModulePlacement.processor(world, x, y, z, side, kind);
            if (machine != null && !machine.splicer() && (includes(kind, Extra.RANGE) || kind == Extra.HARVEST)) machine = null;
            // The bracket belongs to the physical mount even when the rack has no free slots.
            module.braced = machine != null && ModulePlacement.braced(world, x, y, z, side);
            boolean working = false;
            if (machine != null && machine.fit(kind)) {
                if (kind == Extra.HEART) for (String id : module.contents) machine.effect(kind(id));
                if (kind == Extra.HEART || kind == Extra.ACCEPTOR) module.enableSocket(world.getTick(), kind);
                module.fitted = side;
                if (kind == Extra.INVENTORY || kind == Extra.CONTROL) {
                    Long base = UpgradeRack.controller(world, BlockPos.offset(pos, side));
                    module.installed = base == null ? null : MachineSlots.at(world, base);
                    module.rack = null;
                    module.socketTick = world.getTick();
                }
                working = machine.status() == PoweredMachine.Status.WORKING;
                if (kind == Extra.CONTROL) {
                    boolean enabled = module.installed != null
                        && (module.mode().meter() || module.permitted(world, pos, module.installed.base(), kind, module.builder))
                        && module.allow(world, x, y, z);
                    machine.control(pos, enabled, module.control());
                    // The active state follows this tick's completed rack, inventory and work.
                    continue;
                } else if (machine.isCentrifuge() && module.provides(kind, Extra.FLUID, world.getTick())) {
                    working = module.transfer(world, x, y, z, machine, null);
                }
            } else if (kind == Extra.HEART) {
                var field = ModulePlacement.field(world, x, y, z, side);
                if (field != null) {
                    module.fitted = side;
                    if (field.kind() == FieldMachine.Kind.FERTILIZER && module.provides(kind, Extra.FLUID, world.getTick())) {
                        working = module.transfer(world, x, y, z, null, field);
                    }
                    working |= field.working();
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
            if (module.fitted == null && machine == null && UpgradeRack.accepts(world, BlockPos.offset(pos, side), kind)) {
                module.fitted = side;
            }
            if (kind == Extra.CONTROL && machine == null) {
                working = module.mode().meter() ? signal(world, x, y, z).level() > 0
                    : module.rack != null && !module.rack.paused();
            }
            Blocks.setState(world, x, y, z, module.state(working && kind != Kind.CAPACITOR));
        }
    }

    private String state(boolean on) {
        return braced ? (on ? "BracedOn" : "Braced") : (on ? "On" : Blocks.DEFAULT_STATE);
    }

    private static void release(World world, int x, int y, int z, String id) {
        if (Blocks.place(world, x, y, z, "air", Direction.UP) && !Splicing.HEART.equals(id)) {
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
            if (next == ControlMode.PULSE && module.installed != null && !module.installed.acceptsPulse()) {
                next = next.next();
            }
            return module.select(world, x, y, z, next) ? Message.translation("circuitry.module." + next.label()) : null;
        } else if (module != null && module.provides(kind, Extra.FLUID, world.getTick()) && module.pump != null && module.pump.live()) {
            if (module.pump.field == null) {
                module.slot = 1 - module.slot % 2;
                module.revision++;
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

    private boolean permitted(World world, long pos, long base, Upgrade kind, @Nullable UUID user) {
        if (!MachinePermissions.registered()) return true;
        String action = kind == Extra.CONTROL ? ModuleControlPage.ID
            : kind == Extra.ACCEPTOR ? "Circuitry_Acceptor_Module"
            : kind == Extra.FLUID ? "Circuitry_Fluid_Module" : InventoryModule.ID;
        var path = UpgradeRack.contacts(world, pos, base);
        if (path == null) return false;
        for (var cell : path) if (!allowed(world, cell, user, action)) return false;
        // Even the last permission hook can change a selection or detach part of the connection.
        return path.getFirst().fitting() == this && path.equals(UpgradeRack.contacts(world, pos, base));
    }

    private static boolean allowed(World world, UpgradeRack.Contact cell, @Nullable UUID user, String action) {
        long p = cell.pos();
        return MachinePermissions.check(new MachinePermissions.Contact(world, user, BlockPos.x(p), BlockPos.y(p),
            BlockPos.z(p), cell.face(), MachinePermissions.Kind.USE, action, cell.block(), ItemStack.EMPTY, ""))
            != MachinePermissions.Decision.DENY;
    }

    private boolean readingSlots;
    private boolean editingSlots;

    /** A policy may inspect the same port or meter while checking a claim. Hide it until authorized. */
    @Nullable
    public MachineSlots slots(World world, int x, int y, int z, boolean inventory, @Nullable UUID user) {
        if (readingSlots || editingSlots) return null;
        readingSlots = true;
        try {
            return checkedSlots(world, x, y, z, inventory, user);
        } finally {
            readingSlots = false;
        }
    }

    /** A newly authorized selector edit may invalidate an outstanding read, but cannot nest another edit. */
    @Nullable
    private MachineSlots edit(World world, int x, int y, int z, boolean inventory) {
        if (editingSlots) return null;
        editingSlots = true;
        try {
            return checkedSlots(world, x, y, z, inventory, null);
        } finally {
            editingSlots = false;
        }
    }

    /** Verify the physical chain, the last admitted rack and the live controller identity. */
    @Nullable
    private MachineSlots checkedSlots(World world, int x, int y, int z, boolean inventory, @Nullable UUID user) {
        var host = installed;
        var kind = inventory ? Extra.INVENTORY : Extra.CONTROL;
        if (host == null || socketTick < world.getTick() - 1 || at(world, x, y, z) != this
                || mountedAs(world, x, y, z) != kind) return null;
        long pos = BlockPos.pack(x, y, z);
        Long base = UpgradeRack.controller(world, BlockPos.offset(pos, fitted));
        if (base == null || base != host.base() || !permitted(world, pos, base, kind, builder)
                || user != null && !user.equals(builder) && !permitted(world, pos, base, kind, user)) return null;
        if (host.device() instanceof PoweredMachine processor && (!inventory && !processor.controlledBy(pos)
                || ModulePlacement.processor(world, x, y, z, fitted) != processor)) return null;
        var current = MachineSlots.at(world, base);
        return host.equals(current) ? current : null;
    }

    /** Retained for existing processor controls. */
    @Nullable
    public PoweredMachine controller(World world, int x, int y, int z) {
        var host = slots(world, x, y, z, false, null);
        return host != null && host.device() instanceof PoweredMachine machine ? machine : null;
    }

    public boolean route(World world, int x, int y, int z, int index, boolean both) {
        var host = edit(world, x, y, z, true);
        if (host == null || !host.valid(index) || both && !host.exchangeable()) return false;
        if (slot != index || exchange != both) {
            slot = index;
            exchange = both;
            revision++;
            BlockEntities.markChanged(world, x, y, z);
        }
        return true;
    }

    public boolean toggleLiquid(World world, int x, int y, int z) {
        var host = edit(world, x, y, z, false);
        if (host == null || !host.drone()) return false;
        includeLiquid = !includeLiquid;
        revision++;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public boolean select(World world, int x, int y, int z, ControlMode choice) {
        var host = edit(world, x, y, z, false);
        if (host == null || choice == null || !choice.available(host)) return false;
        if (mode() != choice) {
            slot = choice.ordinal();
            revision++; // Recheck a pending field or laser contact under the new control mode.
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
        var host = module == null || !module.mode().meter() ? null : module.slots(world, x, y, z, false, null);
        return new SignalOutputs.Output(host == null ? 0 : host.level(world, module.mode(), module.includeLiquid), face);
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
        boolean on = module.mode().meter() ? signal(world, x, y, z).level() > 0 : !machine.gated() && !machine.pausedBySignal();
        Blocks.setState(world, x, y, z, module.state(on));
    }

    /** The exposed end can couple a tank directly. Pipes may use the other free faces as well. */
    private boolean transfer(World world, int x, int y, int z, @Nullable PoweredMachine machine, @Nullable FieldMachine field) {
        if (field != null && !field.pumping(this)) return false;
        Long base = UpgradeRack.controller(world, BlockPos.offset(BlockPos.pack(x, y, z), fitted));
        if (base == null) return false;
        boolean drain = machine != null && slot % 2 != 0;
        FluidPort tank = field != null ? field.inlet() : drain ? machine.fluidPort(null) : machine.washWater();
        var stroke = new Pump(world, x, y, z, this, fitted, base, field, machine, tank, drain, revision);
        pump = stroke;
        if (machine != null) machine.couple(this);
        if (drain ? tank.amount() == 0 : tank.amount() >= tank.capacity()) {
            return false;
        }
        int tx = x - fitted.dx, ty = y - fitted.dy, tz = z - fitted.dz;
        long target = Blocks.base(world, tx, ty, tz);
        if (target == base) return false;
        var reservoirs = FluidLookup.findAll(world, tx, ty, tz, fitted);
        if (reservoirs.isEmpty() || !stroke.canReach(BlockPos.pack(tx, ty, tz), target)) return false;
        // Pick one compatible reservoir and share a single stroke.
        for (var other : reservoirs) {
            int moved = drain ? FluidLookup.move(tank, other, FLOW) : FluidLookup.move(other, tank, FLOW);
            if (moved > 0) return stroke.changed(moved, false) > 0;
        }
        return false;
    }

    boolean canAdjustPump(UUID user) {
        return pump == null || pump.live(user);
    }

    boolean connectedTo(PoweredMachine host) {
        return pump != null && pump.machine == host && pump.live();
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return pump != null && side != fitted && pump.live() ? pump : null;
    }

    /** Check the controller's claim as well as the exposed port when setting a pipe by hand. */
    @Nullable public Long fluidController() {
        return pump != null && pump.live() ? pump.base() : null;
    }

    /** No fluid lives on the removable part. Validate old pipe handles against both loaded ends. */
    private record Pump(World world, int x, int y, int z, MachineModule module, Direction side, long base,
                        FieldMachine field, PoweredMachine machine, FluidPort tank, boolean drain, long revision) implements FluidPort {
        private boolean attached() {
            return module.revision == revision && module.pump != null && module.pump.drain == drain
                && module.pump.base == base && module.fitted == side && at(world, x, y, z) == module
                && module.provides(module.mountedAs(world, x, y, z), Extra.FLUID, world.getTick())
                && (field != null ? field.inlet() == tank && field.pumping(module) && ModulePlacement.field(world, x, y, z, side) == field
                    : ModulePlacement.processor(world, x, y, z, side) == machine);
        }

        boolean live() { return live(module.builder); }

        boolean live(@Nullable UUID actor) {
            if (module.checkingFluid || !attached()) return false;
            if (!MachinePermissions.registered()) return true;
            module.checkingFluid = true;
            try {
                return module.permitted(world, BlockPos.pack(x, y, z), base, Extra.FLUID, actor) && attached();
            } finally {
                module.checkingFluid = false;
            }
        }

        /** Only the automatic stroke acts on a neighbouring block for the pump's builder. */
        private boolean canReach(long cell, long target) {
            if (module.pump != this || !attached()) return false;
            if (!MachinePermissions.registered()) return true;
            Direction out = side.opposite();
            var contact = UpgradeRack.Contact.read(world, cell, out);
            var host = cell == target ? contact : UpgradeRack.Contact.read(world, target, out);
            if (contact == null || host == null) return false;
            var peer = at(world, BlockPos.x(target), BlockPos.y(target), BlockPos.z(target));
            if (!allowed(world, contact, module.builder, "Circuitry_Fluid_Module")
                    || target != cell && !allowed(world, host, module.builder, "Circuitry_Fluid_Module")
                    || peer != null && (peer.pump == null || peer.pump.base == base || !peer.pump.live(module.builder))
                    || !live()) return false;
            return contact.equals(UpgradeRack.Contact.read(world, cell, out))
                && host.equals(UpgradeRack.Contact.read(world, target, out))
                && Blocks.base(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) == target;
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
    static FieldWork.Job harvest(World world, FieldMachine field, FieldWork.Job ordinary) {
        boolean crops = field.crops();
        if (field.specimen() && HarvestLoot.specimen(ordinary.at().block()) && FieldWork.solidCell(world, ordinary.at())) {
            return new FieldWork.Job(ordinary.at(), "Lift", ordinary.cost(), ordinary.seconds(), ordinary.drops());
        }
        boolean filtered = false;
        for (var socket : field.sockets()) {
            if (!socket.harvest()) continue;
            if (!crops) {
                // In Dig a crop filter can share a Heart with Yield. Only an explicit
                // Specimen takes priority there. Keep Harvest's intact Terrain lift.
                if (field.digDepth() > 0 && field.yieldLevel() > 0) return ordinary;
                var at = ordinary.at();
                if (!FieldWork.solidCell(world, at)) return ordinary;
                if (Item.getAssetMap().getAsset(at.block().getId()) == null
                        || FieldWork.material(new ItemStack(at.block().getId())) != at.block()) {
                    return null;
                }
                return new FieldWork.Job(at, "Lift", ordinary.cost(), ordinary.seconds(), ordinary.drops());
            }
            // Several heads may name different crops. Any matching head can collect this cell.
            if (HarvestCrops.matches(HarvestCrops.selected(socket.module()), ordinary.at().block())) {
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
    static int lift(World world, FieldMachine field, FieldWork.Job job, FieldDrops.Tray tray) {
        var at = job.at();
        if (field.kind() != FieldMachine.Kind.BREAKER || field.crops() || !at.unchanged(world)
                || !FieldWork.solidCell(world, at) || !room(field, job)
                || !Blocks.place(world, at.x(), at.y(), at.z(), "air", Direction.UP)) {
            return 0;
        }
        tray.give(at, new ItemStack(at.block().getId()));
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
                if (kind == Extra.HEART) {
                    lines.add("Heart · " + Splicing.count(module.contents));
                    module.contents.stream().distinct().forEach(id -> lines.add(java.util.Collections.frequency(module.contents, id)
                        + " × " + effects(kind(id))));
                } else if (kind != null && Integer.bitCount(kind.effects()) > 1) {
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
                } else if (module != null && module.provides(kind, Extra.FLUID, world.getTick()) && module.pump != null) {
                    lines.add(module.pump.drain ? "Pump out separated fluid" : "Draw processing liquid");
                    lines.add(module.pump.amount() + " / " + module.pump.capacity() + " mB · up to " + FLOW + " mB/t from adjacent tanks");
                    if (module.pump.field == null) {
                        lines.add("Use the Infinite Wrench to reverse the pump");
                    }
                } else if (module.provides(kind, Extra.HARVEST, world.getTick())) {
                    lines.add("Crops · " + HarvestCrops.name(HarvestCrops.selected(module)) + " · press F to choose");
                    lines.add("Terrain · lift exposed blocks intact");
                }
            } else {
                var block = Blocks.withoutState(Blocks.type(world, x, y, z));
                var kind = kind(block == null ? null : block.getId());
                var host = ModulePlacement.processor(world, x, y, z, outward(world, x, y, z).opposite());
                if (kind != null && host != null && host.accepts(kind) && !host.hasRoom(kind)) {
                    lines.add("Inactive · needs " + kind.slots() + (kind.slots() == 1 ? " slot" : " slots")
                            + " · " + host.slotsUsed() + " / " + host.moduleLimit() + " in use");
                    lines.add("Remove a fitting to make room");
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
        copy.builder = builder;
        copy.exchange = exchange;
        copy.includeLiquid = includeLiquid;
        copy.crop = crop;
        copy.contents = contents;
        copy.heart = heart;
        copy.integrated = integrated;
        copy.high = high;
        copy.pending = pending;
        copy.queued = queued;
        return copy;
    }
}
