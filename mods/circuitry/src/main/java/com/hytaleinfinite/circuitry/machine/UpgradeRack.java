package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.MachineModule.Extra;
import com.hytaleinfinite.circuitry.machine.MachineModule.Upgrade;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongArrays;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

/** A fitting belongs to the single face its foot touches. Follow extenders outward from a built controller. */
public final class UpgradeRack {
    public static final long BANK_CAPACITY = 2_500_000;
    public static final long BANK_TRANSFER = 1_000;
    private int speed, efficiency, capacitors, processing, yield, synergy, acceptors, burst, hunter, quarry, used, limit;
    private int bankExtenders;
    private boolean fluid, specimen, harvest, paused;
    private final LongOpenHashSet mounts = new LongOpenHashSet(4);
    private long[] pads = LongArrays.EMPTY_ARRAY;

    /** Only these extenders actually opened a branch in this scan. */
    long[] pads() { return pads; }

    static UpgradeRack previewGenerator(World world, long base) {
        return scan(world, base, 2, 30, null, Scan.VERIFY);
    }
    private record Fitting(long pos, Upgrade kind, MachineModule module) {}
    private List<Socket> sockets = List.of();
    private enum Scan { APPLY, RECORD, VERIFY }

    /** Keep the active field program independent of the number and directions of its arms. */
    record Socket(long pos, Upgrade kind, @Nullable MachineModule module, List<String> parts, long revision,
                  boolean range, boolean harvest, boolean pump, @Nullable String crop) {
        private static boolean gives(Upgrade kind, List<String> parts, Upgrade effect) {
            return MachineModule.includes(kind, effect)
                || parts.stream().anyMatch(id -> MachineModule.includes(MachineModule.kind(id), effect));
        }

        static Socket read(World world, @Nullable FieldMachine field, Fitting fitting) {
            var kind = fitting.kind();
            long pos = fitting.pos();
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var module = fitting.module() != null ? fitting.module() : MachineModule.at(world, x, y, z);
            var parts = kind == Extra.HEART && module != null ? List.copyOf(module.contents) : List.<String>of();
            boolean range = field != null && gives(kind, parts, Extra.RANGE);
            boolean harvest = field != null && field.kind() == FieldMachine.Kind.BREAKER && gives(kind, parts, Extra.HARVEST);
            boolean pump = field != null && field.kind() == FieldMachine.Kind.FERTILIZER && gives(kind, parts, Extra.FLUID);
            if ((range || harvest || pump) && (module == null
                    || ModulePlacement.field(world, x, y, z, MachineModule.outward(world, x, y, z).opposite()) != field)) {
                range = harvest = pump = false;
            }
            return new Socket(pos, kind, module, parts, module == null ? 0 : module.revision(),
                range, harvest, pump, harvest ? HarvestCrops.selected(module) : null);
        }
    }

    List<Socket> sockets() { return sockets; }

    /** Consult the current slot allocation again without triggering another permission
     * event or rebinding a live control while its first event is being handled. */
    private boolean same(UpgradeRack current) {
        return limit == current.limit && mounts.equals(current.mounts) && sockets.equals(current.sockets);
    }

    boolean stillFitted(World world, long pos, FieldMachine field) {
        return same(field(world, pos, field, Scan.VERIFY));
    }

    /** Drone delivery authorization may invoke plugins between fitting and dispatch.
     * Recheck the recorded sockets without rebinding controls or re-entering their policies. */
    public static UpgradeRack station(World world, long pos) {
        return scan(world, pos, 2, 30, null, Scan.RECORD);
    }

    public boolean sameStation(World world, long pos) {
        return same(scan(world, pos, 2, 30, null, Scan.VERIFY));
    }

    public boolean sameOptics(World world, long pos) {
        return same(scan(world, pos, 1, 29, null, Scan.VERIFY));
    }

    private UpgradeRack() {}

    /** Retain even a rack full of Bank Hearts and the physical extenders supplying its sockets. */
    public static long maxStorageBonus(int sockets) {
        if (sockets == 0) return 0;
        int extenders = sockets <= 14 ? 3 : 7;
        return BANK_CAPACITY * (Splicing.LIMIT * sockets + extenders);
    }

    public int speed() { return speed; }
    public int efficiency() { return efficiency; }
    public int capacitors() { return capacitors; }
    public int yield() { return yield; }
    int processing() { return processing; }
    public boolean specimen() { return specimen; }
    public boolean harvest() { return harvest; }
    public int synergy() { return synergy; }
    public int acceptors() { return acceptors; }
    public int bankExtenders() { return bankExtenders; }
    public long capacityBonus() {
        return MachineModule.EXTRA_CAPACITY * capacitors + 500_000L * acceptors + BANK_CAPACITY * bankExtenders;
    }
    public long transferBonus() {
        return MachineModule.EXTRA_INPUT * capacitors + 5_000L * acceptors + BANK_TRANSFER * bankExtenders;
    }
    public int burst() { return burst; }
    public int hunter() { return hunter; }
    public int quarry() { return quarry; }
    public int used() { return used; }
    public int limit() { return limit; }
    public boolean fluid() { return fluid; }
    public boolean paused() { return paused; }
    /** Original installation sites let a saved job distinguish a late section from a removed fitting. */
    public long[] mountPositions() { return mounts.toLongArray(); }

    public static boolean awaitingMount(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        return block == null || MachineModule.kind(block.getId()) == Extra.HEART && MachineModule.at(world, x, y, z) == null;
    }
    public double speedFactor() { return 1 + speed * .5 + synergy * .75; }
    public double costFactor() {
        int delta = speed - efficiency;
        return speedFactor() * (5 + Math.max(0, delta)) / (5 + Math.max(0, -delta));
    }

    static boolean extendsRack(Upgrade kind) {
        return kind == Extra.EXTENDER || kind == Extra.BANK;
    }

    /** A protected route includes each physical fitting, any frame it touches and the controller. */
    public record Contact(long pos, Direction face, BlockType block, int rotation, @Nullable Ref<ChunkStore> entity,
                          @Nullable MachineModule fitting, long revision) {
        @Nullable
        static Contact read(World world, long pos, Direction face) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var block = Blocks.type(world, x, y, z);
            if (block == null || block.isUnknown() || Blocks.isClear(block)) return null;
            var fitting = MachineModule.at(world, x, y, z);
            return new Contact(pos, face, block, Blocks.rotation(world, x, y, z).index(),
                BlockModule.getBlockEntity(world, x, y, z), fitting, fitting == null ? 0 : fitting.revision());
        }
    }

    /** Capture the same route used for slot allocation. A bend changes the direction of the next contact. */
    @Nullable
    public static List<Contact> contacts(World world, long pos, long base) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (MachineModule.at(world, x, y, z) == null) return null;
        Direction face = MachineModule.outward(world, x, y, z).opposite();
        var mount = Contact.read(world, pos, face);
        if (mount == null) return null;
        var path = new ArrayList<Contact>();
        path.add(mount);
        Long found = controller(world, BlockPos.offset(pos, face), path, face);
        return found != null && found == base ? path : null;
    }

    /** Read the physical path behind a fitting with its own component. The caller checks
     * the controller separately, so its working/idle display is not part of the path. */
    @Nullable
    static List<Contact> branch(World world, long support, Direction face, long base) {
        var path = new ArrayList<Contact>();
        Long found = controller(world, support, path, face);
        if (found == null || found != base || path.isEmpty()) return null;
        path.removeLast();
        return List.copyOf(path);
    }

    /** Resolve a chain of up to seven extenders. Invalid rings and unloaded neighbours have no host. */
    static Long controller(World world, long support) {
        return controller(world, support, null, null);
    }

    @Nullable
    private static Long controller(World world, long support, @Nullable List<Contact> path, @Nullable Direction face) {
        for (int depth = 0; depth <= 7; depth++) {
            int x = BlockPos.x(support), y = BlockPos.y(support), z = BlockPos.z(support);
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (block == null || Blocks.isClear(block)) return null;
            if (path != null) {
                var contact = Contact.read(world, support, face);
                if (contact == null) return null;
                path.add(contact);
            }
            if (!extendsRack(MachineModule.kind(block.getId()))) {
                long base = Blocks.base(world, x, y, z);
                if (!Assemblies.isReady(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base))) return null;
                if (path != null && base != support) {
                    var host = Contact.read(world, base, face);
                    if (host == null) return null;
                    path.add(host);
                }
                return base;
            }
            face = MachineModule.outward(world, x, y, z).opposite();
            support = BlockPos.offset(support, face);
        }
        return null;
    }

    static boolean accepts(World world, long support, Upgrade kind) {
        Long base = controller(world, support);
        if (base == null) return false;
        int x = BlockPos.x(base), y = BlockPos.y(base), z = BlockPos.z(base);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null) return false;
        var processor = PoweredMachines.at(world, x, y, z);
        var pad = Blocks.withoutState(Blocks.type(world, BlockPos.x(support), BlockPos.y(support), BlockPos.z(support)));
        boolean extended = pad != null && extendsRack(MachineModule.kind(pad.getId()));
        if (processor != null) return (extended || kind == Extra.ACCEPTOR) && processor.accepts(kind);
        if (extended) {
            var field = FieldMachines.at(world, x, y, z);
            if (field != null && field.kind() != FieldMachine.Kind.CUTTER && ModulePlacement.accepts(field, kind)) return true;
        }
        if (kind == Extra.CONTROL || kind == Extra.INVENTORY) {
            return MachineSlots.at(world, base) != null;
        }
        // Standard direct drives use the marked sockets. Off-machine sockets belong to the extenders.
        if (!extended && MachineModule.chillerCompatible(kind) && switch (block.getId()) {
            case "Circuitry_Industrial_Chiller", "Circuitry_Large_Generator", "Circuitry_Lava_Generator",
                "Circuitry_Bio_Generator", "Circuitry_Large_Battery" -> true;
            default -> false;
        }) return false;
        boolean general = MachineModule.driveCompatible(kind) || extendsRack(kind)
            || kind == Extra.SYNERGY || kind == Extra.ACCEPTOR || kind == Extra.HEART || kind == Extra.BURST;
        boolean harvest = kind == Extra.SPECIMEN || MachineModule.includes(kind, Extra.YIELD)
            && !MachineModule.includes(kind, Extra.PROCESSING);
        return switch (block.getId()) {
            case "Circuitry_Large_Battery", "Circuitry_High_Capacity_Battery" ->
                kind == MachineModule.Kind.CAPACITOR || kind == Extra.ACCEPTOR || extendsRack(kind) || kind == Extra.HEART;
            case "Circuitry_Mining_Laser" -> general || harvest || kind == Extra.QUARRY || kind == Extra.HUNTER
                || MachineModule.includes(kind, Extra.HARVEST);
            case "Circuitry_Drone_Station" -> general || kind == Extra.FLUID;
            case "Circuitry_Block_Breaker" -> general || harvest || kind == Extra.QUARRY;
            case "Circuitry_Block_Placer", "Circuitry_Fertilizer" -> general;
            case "Circuitry_Industrial_Chiller" -> general || MachineModule.chillerCompatible(kind);
            case "Circuitry_Large_Generator", "Circuitry_Lava_Generator", "Circuitry_Bio_Generator" -> general;
            default -> false;
        };
    }

    /** Recheck the sending installation after any receiving claim, before touching the host. */
    public static long guardedInsert(EnergyStorage receiver, long amount, BooleanSupplier ready) {
        if (amount <= 0 || !ready.getAsBoolean()) return 0;
        return receiver.receive(amount, (n, deposit) -> ready.getAsBoolean() ? deposit.applyAsLong(n) : 0);
    }

    static EnergyStorage port(World world, int x, int y, int z, Direction face) {
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        var kind = block == null ? null : MachineModule.kind(block.getId());
        if (kind != Extra.ACCEPTOR && kind != Extra.HEART) return null;
        var module = MachineModule.at(world, x, y, z);
        if (module == null || !module.powerSocket(world.getTick())) return null;
        Direction out = MachineModule.outward(world, x, y, z);
        if (face != null && face != out) return null;
        long pos = BlockPos.offset(BlockPos.pack(x, y, z), out.opposite());
        if (!accepts(world, pos, Extra.ACCEPTOR)) return null;
        long base = controller(world, pos);
        var host = EnergyLookup.find(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base), null);
        if (host == null) return null;
        long socket = BlockPos.pack(x, y, z);
        return new EnergyStorage() {
            private boolean attached() {
                return module.powerSocket(world.getTick()) && MachineModule.at(world, x, y, z) == module
                    && MachineModule.outward(world, x, y, z) == out
                    && Long.valueOf(base).equals(controller(world, pos))
                    && host.getCapacity() > 0;
            }

            private boolean allowed() {
                // A claim hook may detach or replace either end of this connection.
                return attached() && module.acceptsPower(world, socket, base) && attached();
            }

            private long transfer(long amount, boolean simulate, boolean incoming, @Nullable Delivery payment) {
                long tick = world.getTick();
                if (amount <= 0 || module.available(tick) <= 0 || !allowed()) return 0;
                long limit = Math.min(amount, module.available(tick));
                if (limit <= 0) return 0;
                long moved;
                if (payment != null) {
                    moved = payment.deliver(limit, n -> attached() && module.available(tick) >= n ? host.insert(n, false) : 0);
                } else moved = incoming ? host.insert(limit, simulate) : host.extract(limit, simulate);
                if (!simulate && moved > 0) module.receive(tick, moved);
                return moved;
            }

            @Override public long receive(long amount, Delivery payment) { return transfer(amount, false, true, payment); }
            @Override public long insert(long amount, boolean simulate) { return transfer(amount, simulate, true, null); }
            @Override public long extract(long amount, boolean simulate) { return transfer(amount, simulate, false, null); }
            @Override public long getAmount() { return allowed() ? host.getAmount() : 0; }
            @Override public long getCapacity() { return allowed() ? host.getCapacity() : 0; }
            @Override public boolean canInsert() { return allowed() && host.canInsert(); }
            @Override public boolean canExtract() { return allowed() && host.canExtract(); }
        };
    }

    public static UpgradeRack scan(World world, long controller, int baseSlots, int maximum) {
        return scan(world, controller, baseSlots, maximum, null, Scan.APPLY);
    }

    public static UpgradeRack optics(World world, long controller) {
        return scan(world, controller, 1, 29, null, Scan.RECORD);
    }

    static UpgradeRack field(World world, long controller, FieldMachine field) {
        return field(world, controller, field, Scan.RECORD);
    }

    private static UpgradeRack field(World world, long controller, FieldMachine field, Scan mode) {
        return scan(world, controller, field.kind() == FieldMachine.Kind.BREAKER ? 4 : 1, field.maxSockets(), field, mode);
    }

    private static UpgradeRack scan(World world, long controller, int baseSlots, int maximum,
                                    @Nullable FieldMachine field, Scan mode) {
        boolean bind = mode != Scan.VERIFY;
        var rack = new UpgradeRack();
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        int bonus = Cores.bonusSlots(world, x, y, z);
        rack.limit = Math.min(maximum, baseSlots + bonus);
        if (!Assemblies.isReady(world, x, y, z)) return rack;
        var fittings = new ArrayList<Fitting>();
        var supports = new LongArrayList();
        supports.add(controller);
        for (long part : Assemblies.parts(world, controller)) supports.add(part);
        int extenders = 0;
        for (int i = 0; i < supports.size(); i++) {
            long support = supports.getLong(i);
            for (Direction face : Direction.ALL) {
                long pos = BlockPos.offset(support, face);
                int bx = BlockPos.x(pos), by = BlockPos.y(pos), bz = BlockPos.z(pos);
                var block = Blocks.withoutState(Blocks.type(world, bx, by, bz));
                var kind = block == null ? null : MachineModule.kind(block.getId());
                if (kind == null || MachineModule.outward(world, bx, by, bz) != face || !rack.mounts.add(pos)) continue;
                if (extendsRack(kind)) {
                    if (extenders < Math.min(7, 1 + bonus + (maximum <= 14 ? 2 : 0))) {
                        extenders++;
                        if (kind == Extra.BANK) rack.bankExtenders++;
                        rack.limit = Math.min(maximum, baseSlots + 4 * extenders + bonus);
                        supports.add(pos);
                    }
                } else {
                    boolean terminal = kind == Extra.CONTROL || kind == Extra.INVENTORY;
                    var module = kind == Extra.HEART || kind == Extra.ACCEPTOR || terminal
                        ? MachineModule.at(world, bx, by, bz) : null;
                    if (terminal && module == null) continue;
                    if (terminal && bind) module.unbind();
                    if (kind == Extra.HEART && (module == null || module.contents.isEmpty())) continue;
                    fittings.add(new Fitting(pos, kind, module));
                }
            }
        }
        if (extenders > 0) {
            rack.pads = new long[extenders];
            supports.getElements(supports.size() - extenders, rack.pads, 0, extenders);
        }
        if (mode != Scan.APPLY && !fittings.isEmpty()) rack.sockets = new ArrayList<>(fittings.size());
        for (var fitting : fittings) {
            var kind = fitting.kind();
            if (rack.used + kind.slots() > rack.limit) continue;
            rack.used += kind.slots();
            rack.add(kind);
            if (mode != Scan.APPLY) rack.sockets.add(Socket.read(world, field, fitting));
            if (kind == Extra.CONTROL || kind == Extra.INVENTORY) {
                if (bind) rack.paused |= fitting.module().bind(world, fitting.pos(), controller, rack, kind);
            } else if (fitting.module() != null) {
                if (bind) fitting.module().enableSocket(world.getTick(), kind);
                for (String id : fitting.module().contents) rack.add(MachineModule.kind(id));
            }
        }
        return rack;
    }

    private void add(Upgrade fitting) {
        if (MachineModule.speed(fitting)) speed++;
        if (MachineModule.efficiency(fitting)) efficiency++;
        if (MachineModule.capacitor(fitting)) capacitors++;
        if (MachineModule.includes(fitting, Extra.YIELD)) yield++;
        if (MachineModule.includes(fitting, Extra.PROCESSING)) processing++;
        if (MachineModule.includes(fitting, Extra.FLUID)) fluid = true;
        if (fitting == Extra.SYNERGY) synergy++;
        if (fitting == Extra.ACCEPTOR) acceptors++;
        // A spliced Bank contributes power only. Only the physical pass can add more sockets.
        if (fitting == Extra.BANK) bankExtenders++;
        if (fitting == Extra.BURST) burst++;
        if (fitting == Extra.HUNTER) hunter++;
        if (fitting == Extra.SPECIMEN) specimen = true;
        if (MachineModule.includes(fitting, Extra.HARVEST)) harvest = true;
        if (fitting == Extra.QUARRY) quarry++;
    }
}
