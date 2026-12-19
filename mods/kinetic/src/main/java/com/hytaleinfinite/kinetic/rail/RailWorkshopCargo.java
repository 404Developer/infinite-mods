package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.FunnelTransit;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.machine.ShaftTool;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.TrainJobs;
import com.hytaleinfinite.kinetic.power.EnclosedDrives;
import com.hytaleinfinite.kinetic.power.HandCrank;
import com.hytaleinfinite.kinetic.power.HandCranks;
import com.hytaleinfinite.kinetic.rail.WagonBody.Part;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** One wagon's work heads and cargo, indexed in the axes of its original glued body. */
public final class RailWorkshopCargo {
    static final String BURNER = "Kinetic_Burner";

    private static final class Mount {
        static final BuilderCodec<Mount> CODEC = BuilderCodec.builder(Mount.class, Mount::new)
            .append(new KeyedCodec<>("Offset", Codec.LONG), (m, v) -> m.offset = v, m -> m.offset)
            .documentation("Local position of the attachment above the chassis.").add()
            .append(new KeyedCodec<>("Block", Codec.STRING), (m, v) -> m.id = v, m -> m.id)
            .documentation("Stationary block belonging to this attachment.").add()
            .append(new KeyedCodec<>("ShaftTool", ShaftTool.CODEC), (m, v) -> m.shaft = v, m -> m.shaft)
            .documentation("A standard shaft machine, including settings and any contents.").add()
            .append(new KeyedCodec<>("Tool", MobileTool.CODEC), (m, v) -> m.tool = v, m -> m.tool)
            .documentation("Work head settings and completed visit.").add()
            .append(new KeyedCodec<>("Burner", Burner.CODEC), (m, v) -> m.burner = v, m -> m.burner)
            .documentation("Ember finch, fuel and headwear while on the train.").add()
            .append(new KeyedCodec<>("Production", CarriedProduction.CODEC), (m, v) -> m.production = v, m -> m.production)
            .documentation("A detached machine with its working stock.").add()
            .append(new KeyedCodec<>("Bench", RailBench.CODEC), (m, v) -> m.bench = v, m -> m.bench)
            .documentation("Workbench tier, materials and processing state.").add()
            .append(new KeyedCodec<>("Control", MountedControl.CODEC), (m, v) -> m.control = v, m -> m.control)
            .documentation("Detached controls and instrument settings for the duration of a trip.").add()
            .append(new KeyedCodec<>("Funnel", BeltGate.CODEC), (m, v) -> m.funnel = v, m -> m.funnel)
            .documentation("A carried funnel's direction, filter and batch settings.").add()
            .append(new KeyedCodec<>("TankSection", KineticTank.CODEC), (m, v) -> m.hold = MobileHold.carriedTank(v),
                m -> m.hold == null ? null : m.hold.section())
            .documentation("One detached fluid tank section with its own contents and shutter setting.").add()
            .append(new KeyedCodec<>("Hold", MobileHold.CODEC), (m, v) -> {
                if (m.hold != null) throw new IllegalArgumentException("Wagon entry has two holds");
                m.hold = v;
            }, m -> m.hold != null && (m.hold.ordinary() || m.hold.section() != null) ? null : m.hold)
            .documentation("Chest or tank with its transfer direction and contents.").add()
            .append(new KeyedCodec<>("Box", SimpleItemContainer.CODEC), (m, v) -> {
                if (m.hold != null) throw new IllegalArgumentException("Wagon entry has two inventories");
                m.hold = MobileHold.carriedBox(v);
            }, m -> m.hold == null ? null : m.hold.boxSnapshot())
            .documentation("A closed storage block with its original slots.").add()
            .append(new KeyedCodec<>("ToolboxShell", Toolbox.CODEC), (m, v) -> m.toolbox = v, m -> m.toolbox)
            .documentation("Toolbox finish, label, automation and link identity, separate from the cargo slots.").add()
            .append(new KeyedCodec<>("StorageSetting", Codec.INTEGER), (m, v) -> m.setting = v, m -> m.setting)
            .documentation("The local configuration of a carried inventory, a vault section's axis or a door spring.").add()
            .build();

        @Nullable private Toolbox toolbox;
        private int setting;
        private long offset;
        private String id = "";
        @Nullable private Burner burner;
        @Nullable private CarriedProduction production;
        @Nullable private RailBench bench;
        @Nullable private MountedControl control;
        @Nullable private BeltGate funnel;
        @Nullable private MobileTool tool;
        @Nullable private ShaftTool shaft;
        @Nullable private MobileHold hold;

        private Mount() {}

        Mount(long offset, String id, @Nullable MobileTool tool, @Nullable MobileHold hold) {
            this.offset = offset;
            this.id = id;
            this.tool = tool;
            this.hold = hold;
        }

        boolean valid() {
            if (!WagonBody.inside(BlockPos.x(offset), BlockPos.y(offset), BlockPos.z(offset))) return false;
            if (production != null || CarriedProduction.handles(id))
                return production != null && production.matches(id) && bench == null && hold == null && shaft == null
                    && tool == null && control == null && funnel == null && burner == null && toolbox == null;
            if (KineticTank.BLOCK.equals(id) || hold != null && hold.section() != null)
                return KineticTank.BLOCK.equals(id) && hold != null && hold.section() != null && bench == null
                    && shaft == null && tool == null && control == null && funnel == null && burner == null && toolbox == null;
            if (bench != null || WagonFurniture.bench(id)) return bench != null && bench.valid(id) && shaft == null
                && tool == null && hold == null && control == null && funnel == null && burner == null && toolbox == null;
            if (toolbox != null || Toolbox.TINTS.containsValue(id)) {
                if (toolbox == null || !toolbox.shellFor(id) || hold == null || !hold.ordinary() || burner != null) return false;
            }
            if (shaft != null || MountedMachines.standard(id)) return shaft != null && shaft.matches(id)
                && tool == null && hold == null && control == null && funnel == null && burner == null;
            if (burner != null || BURNER.equals(id)) return burner != null && BURNER.equals(id)
                && tool == null && hold == null && control == null && funnel == null;
            if (CoachFittings.handles(id)) return tool == null && hold == null && control == null && funnel == null
                && CoachFittings.valid(id, setting);
            if (Gadgets.DOOR.equals(id)) return tool == null && hold == null && control == null
                && funnel == null && setting >= 0 && setting <= 2;
            if (control != null) return tool == null && hold == null && funnel == null && control.matches(id);
            if (funnel != null) return tool == null && hold == null && FunnelTransit.matches(id, funnel);
            if (tool != null) return hold == null && MobileWorkshop.tool(id);
            if (hold != null && hold.ordinary()) {
                int capacity = BlockMotion.storageCapacity(BlockType.getAssetMap().getAsset(id));
                var device = BlockMotion.activeStorage(id);
                return capacity > 0 && capacity == hold.slots() && (device == null || device.validSetting(setting));
            }
            return hold != null && (hold.tank() ? MobileWorkshop.TANK : MobileWorkshop.CHEST).equals(id)
                && (hold.tank() ? hold.contents().isEmpty() : hold.amount() == 0);
        }

        Mount copy() {
            var copy = new Mount(offset, id, tool == null ? null : tool.clone(), hold == null ? null : hold.clone());
            copy.setting = setting;
            copy.production = production == null ? null : production.copy();
            copy.bench = bench == null ? null : bench.copy();
            copy.toolbox = toolbox == null ? null : toolbox.clone();
            copy.burner = burner == null ? null : burner.clone();
            copy.control = control == null ? null : control.copy();
            copy.shaft = shaft == null ? null : shaft.copy();
            copy.funnel = funnel == null ? null : funnel.clone();
            return copy;
        }
    }

    static final BuilderCodec<RailWorkshopCargo> CODEC = BuilderCodec.builder(RailWorkshopCargo.class, RailWorkshopCargo::new)
        .documentation("Equipment carried on this wagon's glued body.")
        .append(new KeyedCodec<>("Mounts", new ArrayCodec<>(Mount.CODEC, n -> {
            if (n > WagonBody.LIMIT) throw new IllegalArgumentException("Too many workshop attachments");
            return new Mount[n];
        })), RailWorkshopCargo::read, c -> c.mounts.values().toArray(Mount[]::new))
        .documentation("One entry per work head, portable interface, chest or tank.").add()
        .build();

    private final Long2ObjectLinkedOpenHashMap<Mount> mounts = new Long2ObjectLinkedOpenHashMap<>();
    private List<MobileHold> holds = List.of();
    private final List<Burner> burners = new ArrayList<>();
    private final List<Mount> buttons = new ArrayList<>();
    private final List<Mount> processors = new ArrayList<>();
    private final List<HandCrank> cranks = new ArrayList<>();
    private boolean hasMachines;
    private final List<Station> stations = new ArrayList<>();
    private WagonBody solvedBody;
    private DriveRules solvedRules;
    private int signalTime;

    private RailWorkshopCargo() {}

    private void read(Mount[] saved) {
        var cargo = new ArrayList<MobileHold>();
        for (var m : saved) {
            if (m == null || !m.valid() || mounts.putIfAbsent(m.offset, m) != null) {
                throw new IllegalArgumentException("Invalid or duplicate wagon attachment");
            }
            if (m.toolbox != null && !m.hold.protectDrawers()) throw new IllegalArgumentException("Invalid toolbox drawers");
            if (m.hold != null && BlockMotion.activeStorage(m.id) == null) cargo.add(m.hold);
            if (m.burner != null) burners.add(m.burner);
            if (m.production != null && m.production.crank() != null) cranks.add(m.production.crank());
            if (m.production != null && (CarriedProduction.MILL.equals(m.id) || CarriedProduction.MIXER.equals(m.id)
                    || CarriedProduction.PRESS.equals(m.id))) hasMachines = true;
            if (m.bench != null && RailBench.processing(m.id)) processors.add(m);
            var control = SignalFittings.control(m.id);
            if (control != null && control.pulse() > 0) buttons.add(m);
        }
        holds = List.copyOf(cargo);
    }

    RailWorkshopCargo copy() {
        var copy = new RailWorkshopCargo();
        copy.signalTime = signalTime;
        copy.read(mounts.values().stream().map(Mount::copy).toArray(Mount[]::new));
        return copy;
    }

    @Nullable public static RailWorkshopCargo aboard(@Nullable Wagon wagon) {
        return wagon == null || wagon.spacer || wagon.body == null ? null : wagon.workshop;
    }

    @Nullable public static RailWorkshopCargo aboard(@Nullable Rail rail) {
        return rail == null ? null : aboard(rail.car);
    }

    /** Stable order for both work supplies and station transfers. */
    public List<MobileHold> holds() { return holds; }

    @Nullable public MobileHold hold(Part part) {
        var m = mounts.get(part.local());
        return m != null && m.id.equals(part.id()) ? m.hold : null;
    }

    @Nullable CarriedProduction production(Part part) {
        var m = mounts.get(part.local());
        return m != null && m.id.equals(part.id()) ? m.production : null;
    }

    void driveChanged() { solvedBody = null; }

    @Nullable public Burner burner(Part part) {
        var m = mounts.get(part.local());
        return m != null && m.id.equals(part.id()) ? m.burner : null;
    }

    /** Onboard lamps use the six face neighbours of their glued body, independent of train heading. */
    private boolean supplied(Mount target) {
        return target.id.endsWith("_Strip_Light") && powered(target);
    }

    private boolean powered(Mount target) {
        for (var face : Direction.ALL) {
            var m = mounts.get(BlockPos.offset(target.offset, face));
            if (m != null && m.setting > 0 && SignalFittings.control(m.id) != null) return true;
        }
        return false;
    }

    public boolean active(Part part) {
        var m = mounts.get(part.local());
        return m != null && m.id.equals(part.id()) && CoachFittings.handles(m.id) && (m.setting > 0 || supplied(m));
    }

    int pitch(Part part) {
        var m = mounts.get(part.local());
        return m == null || !m.id.equals(part.id()) ? -1 : m.setting;
    }

    boolean operate(Part part) {
        var m = mounts.get(part.local());
        if (m == null || !m.id.equals(part.id()) || !CoachFittings.handles(m.id) || supplied(m)) return false;
        var voice = SignalFittings.voice(m.id);
        if (voice != null) {
            m.setting = (m.setting + 1) % (voice.highest() + 1);
            return true;
        }
        var control = SignalFittings.control(m.id);
        if (control != null && control.pulse() > 0) {
            if (m.setting > 0) return false;
            m.setting = control.pulse();
        } else m.setting = 1 - m.setting;
        return true;
    }

    private boolean pulse(World world) {
        if (buttons.isEmpty()) return false;
        int tps = Math.max(1, world.getTps());
        signalTime += 20;
        int elapsed = signalTime / tps;
        signalTime %= tps;
        if (elapsed == 0) return false;
        boolean changed = false;
        for (var button : buttons) if (button.setting > 0) {
            button.setting = Math.max(0, button.setting - elapsed);
            changed = true;
        }
        return changed;
    }

    private record Station(Mount head, @Nullable Mount basin, @Nullable Burner burner, KineticBlock drive, float rpm) {}

    /** A body has a fixed layout until disassembly. Solve in its own coordinates, never at the hidden cells. */
    private void solve(World world, WagonBody body) {
        solvedBody = body;
        solvedRules = DriveRules.current();
        stations.clear();
        var input = new ArrayList<KineticNetworks.MountedPart>();
        var solid = new LongOpenHashSet();
        for (var part : body.parts()) {
            for (long p : WagonFurniture.shape(part.id(), part.rotation()))
                solid.add(BlockPos.offset(part.local(), BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)));
            if (EnclosedDrives.transmission(BlockType.getAssetMap().getAsset(part.id()))) {
                input.add(new KineticNetworks.MountedPart(part.local(), part.id(), part.rotation(), null));
                continue;
            }
            var m = mounts.get(part.local());
            if (m == null || m.production == null || m.production.basin() != null) continue;
            input.add(new KineticNetworks.MountedPart(m.offset, m.id, part.rotation(), m.production.motor()));
        }
        var speeds = KineticNetworks.of(world).mountedDrive(input);
        for (var piece : input) {
            long pos = piece.position();
            float rpm = speeds.get(pos);
            var head = mounts.get(pos);
            if (rpm == 0 || head == null || head.production == null || piece.source() != null
                    || head.production.crank() != null) continue;
            var drive = KineticBlock.of(BlockType.getAssetMap().getAsset(piece.block()));
            if (drive == null) continue;
            if (CarriedProduction.MILL.equals(head.id)) {
                stations.add(new Station(head, null, null, drive, rpm));
                continue;
            }
            if (solid.contains(BlockPos.offset(pos, Direction.DOWN))) continue;
            var bowl = mounts.get(BlockPos.offset(pos, 0, -2, 0));
            if (bowl == null || bowl.production == null || bowl.production.basin() == null) continue;
            var heater = mounts.get(BlockPos.offset(bowl.offset, Direction.DOWN));
            stations.add(new Station(head, bowl, heater == null ? null : heater.burner, drive, rpm));
        }
    }

    boolean advance(World world, @Nullable WagonBody body) {
        boolean changed = pulse(world);
        for (var crank : cranks) if (HandCranks.releaseMounted(world, crank)) driveChanged();
        if (hasMachines && body != null && body.standing == 0) {
            if (solvedBody != body || solvedRules != DriveRules.current()) solve(world, body);
            for (var station : stations) {
                if (powered(station.head) || station.basin != null && powered(station.basin)) continue;
                var basin = station.basin == null ? null : station.basin.production.basin();
                changed |= station.head.production.advance(basin, station.burner,
                    station.drive, station.rpm, 1f / Math.max(1, world.getTps()), (world.getTick() + station.head.offset) % 5 == 0);
            }
        }
        for (var m : processors) changed |= m.bench.advance(world, m.id);
        for (var burner : burners) {
            if (burner.fixed() || burner.left() <= 0) continue;
            burner.burn(1f / Math.max(1, world.getTps()));
            changed = true;
        }
        return changed;
    }

    String benchModel(Part part) {
        var mount = mounts.get(part.local());
        return mount == null || mount.bench == null ? part.id() : mount.bench.model(part.id());
    }

    @Nullable MountedControl control(Part part) {
        var m = mounts.get(part.local());
        return m != null && m.id.equals(part.id()) ? m.control : null;
    }

    boolean pass(World world, long pos, Direction front, Part part, BlockMotion.ActiveStorage device, List<MobileHold> stores) {
        var mount = mounts.get(part.local());
        return mount != null && mount.hold != null && mount.id.equals(part.id())
            && mount.hold.pass(world, pos, front, mount.setting, device, stores);
    }

    @Nullable BeltGate funnel(Part part) {
        var m = mounts.get(part.local());
        return m != null && m.id.equals(part.id()) ? m.funnel : null;
    }

    @Nullable public MobileTool tool(Part part) {
        var m = mounts.get(part.local());
        if (m == null || !m.id.equals(part.id())) return null;
        return m.shaft == null ? m.tool : m.shaft.head();
    }

    /** Retire cached valves only on the real break. Inspection of rail contents is side-effect free. */
    static List<ItemStack> breakDrops(Rail rail) {
        var drops = rail.contents();
        var cargo = aboard(rail);
        if (cargo != null) cargo.retire();
        if (rail.car != null && rail.car.chest != null) TrainJobs.retireHold(rail.car.chest);
        return drops;
    }

    void retire() {
        for (var mount : mounts.values()) {
            if (mount.hold != null) TrainJobs.retireHold(mount.hold);
        }
    }

    /** A break pays the shell once. The sealed tank replaces its plain building item. */
    static List<ItemStack> drops(Wagon car) { return drops(car, null); }

    static List<ItemStack> drops(Wagon car, @Nullable java.util.BitSet selected) {
        if (car.body == null || car.spacer) return List.of();
        var drops = new ArrayList<ItemStack>(car.body.parts().size());
        int index = 0;
        for (var part : car.body.parts()) {
            if (selected != null && !selected.get(index++)) continue;
            var hold = car.workshop == null ? null : car.workshop.hold(part);
            var mount = car.workshop == null ? null : car.workshop.mounts.get(part.local());
            if (hold != null && mount != null && mount.toolbox != null) {
                drops.addAll(mount.toolbox.loadedDrops(hold.boxSnapshot()));
            } else if (hold != null && hold.tank()) {
                drops.add(hold.sealed());
            } else {
                drops.add(part.item());
                if (hold != null) drops.addAll(hold.contents());
                if (mount != null && mount.shaft != null) drops.addAll(mount.shaft.contents());
                if (mount != null && mount.production != null) drops.addAll(mount.production.contents());
                if (mount != null && mount.bench != null) mount.bench.drops(drops);
                if (mount != null && mount.control != null && mount.control.instrument() != null) {
                    var display = mount.control.instrument().displayItem();
                    if (display != null) drops.add(display);
                }
            }
        }
        return drops;
    }

    static boolean ordinary(String id) {
        return BlockMotion.storageCapacity(BlockType.getAssetMap().getAsset(id)) > 0;
    }

    static boolean attachment(String id) {
        return MobileWorkshop.attachment(id) || MountedMachines.standard(id) || MountedControl.handles(id) || FunnelTransit.funnel(id)
            || CarriedProduction.handles(id) || WagonFurniture.bench(id) || CoachFittings.handles(id) || Gadgets.DOOR.equals(id)
            || KineticTank.BLOCK.equals(id) || BURNER.equals(id) || ordinary(id);
    }

    /** Refuse a mismatched manifest before changing a single cell. */
    static boolean matches(WagonBody body, @Nullable RailWorkshopCargo cargo) {
        int count = 0;
        for (var part : body.parts()) {
            if (!attachment(part.id())) continue;
            var mount = cargo == null ? null : cargo.mounts.get(part.local());
            // Older bodies carried plain tier-one crafting tables without a mount.
            if (mount == null && WagonFurniture.bench(part.id()) && !RailBench.processing(part.id())) continue;
            if (mount == null || !mount.id.equals(part.id())) return false;
            count++;
        }
        return count == (cargo == null ? 0 : cargo.mounts.size());
    }

    /** Lives only during one synchronous exchange. Each outstanding entry still belongs to the wagon. */
    static final class Transfer {
        private record Locked(MobileHold original, boolean loaded) {}
        private final Long2ObjectLinkedOpenHashMap<Mount> pending = new Long2ObjectLinkedOpenHashMap<>();
        private final Long2ObjectLinkedOpenHashMap<Locked> locked = new Long2ObjectLinkedOpenHashMap<>();

        private final java.util.Map<Long, Long> destinations = new java.util.HashMap<>();

        Transfer(@Nullable RailWorkshopCargo cargo, WagonBody body, long[] positions, java.util.BitSet omitted) {
            if (cargo == null) return;
            pending.putAll(cargo.mounts);
            for (int i = 0; i < body.layout.size(); i++) {
                if (omitted.get(i)) continue;
                var mounted = cargo.control(body.layout.get(i));
                if (mounted != null) destinations.put(mounted.origin(), positions[i]);
            }
        }

        /** Reserve before removing the real block, including when undoing a failed set-down. */
        boolean take(World world, long pos, Part part) {
            String id = part.id();
            if (!attachment(id)) return true;
            long key = part.local();
            if (CarriedProduction.handles(id)) {
                if (pending.containsKey(key)) return true;
                var mount = new Mount(key, id, null, null);
                mount.production = CarriedProduction.capture(world, pos, id);
                if (mount.production == null) return false;
                pending.put(key, mount);
                return true;
            }
            if (WagonFurniture.bench(id)) {
                var existing = pending.get(key);
                if (existing != null) return existing.bench != null && existing.bench.lift(world, pos);
                var mount = new Mount(key, id, null, null);
                mount.bench = RailBench.capture(world, pos, id);
                if (mount.bench == null || !mount.bench.lift(world, pos)) return false;
                pending.put(key, mount);
                return true;
            }
            if (KineticTank.BLOCK.equals(id)) {
                if (pending.containsKey(key)) return true;
                var section = KineticTank.lift(world, pos);
                if (section == null) return false;
                pending.put(key, new Mount(key, id, null, MobileHold.carriedTank(section)));
                return true;
            }
            if (BURNER.equals(id)) {
                if (pending.containsKey(key)) return true;
                var burner = Burners.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                if (burner == null) return false;
                var mount = new Mount(key, id, null, null);
                mount.burner = burner.clone();
                pending.put(key, mount);
                return true;
            }
            if (CoachFittings.handles(id)) {
                if (pending.containsKey(key)) return true;
                var mount = new Mount(key, id, null, null);
                mount.setting = CoachFittings.capture(world, pos, id);
                if (!mount.valid()) return false;
                pending.put(key, mount);
                return true;
            }
            if (Gadgets.DOOR.equals(id)) {
                if (pending.containsKey(key)) return true;
                var mount = new Mount(key, id, null, null);
                mount.setting = WorkshopDoor.travelMode(world, pos);
                if (!mount.valid()) return false;
                pending.put(key, mount);
                return true;
            }
            if (ordinary(id)) {
                var slots = BlockMotion.storage(world, pos);
                if (slots == null) return false;
                if (pending.containsKey(key)) return slots.isEmpty();
                var mount = new Mount(key, id, null, MobileHold.carriedBox(slots));
                mount.setting = BlockMotion.storageSetting(world, pos);
                if (Toolbox.TINTS.containsValue(id)) {
                    mount.toolbox = Toolbox.shellAt(world, pos);
                    if (!mount.hold.protectDrawers()) return false;
                }
                if (!mount.valid()) return false;
                pending.put(key, mount);
                slots.clear();
                BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                return true;
            }
            if (MountedControl.handles(id)) {
                if (pending.containsKey(key)) return true;
                var control = MountedControl.capture(world, pos);
                if (control == null || !control.matches(id) || !control.lift(world, pos)) return false;
                var mount = new Mount(key, id, null, null);
                mount.control = control;
                pending.put(key, mount);
                return true;
            }
            if (FunnelTransit.funnel(id)) {
                if (pending.containsKey(key)) return true;
                var gate = FunnelTransit.at(world, pos);
                if (!FunnelTransit.matches(id, gate)) return false;
                var mount = new Mount(key, id, null, null);
                mount.funnel = gate.clone();
                pending.put(key, mount);
                return true;
            }
            if (MountedMachines.standard(id)) {
                if (pending.containsKey(key)) return true;
                var source = ShaftTool.capture(world, pos, id);
                if (source == null) return false;
                var mount = new Mount(key, id, null, null);
                mount.shaft = source;
                pending.put(key, mount);
                return true;
            }
            if (MobileWorkshop.tool(id)) {
                if (pending.containsKey(key)) return true;
                var source = MobileTool.at(world, pos);
                if (source == null) return false;
                pending.put(key, new Mount(key, id, source.clone(), null));
            } else {
                var source = MobileHold.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                // A failed placement may have created a bare shell before its component was available.
                if (source == null) return pending.containsKey(key);
                boolean loaded = !pending.containsKey(key);
                if (source.tank() != MobileWorkshop.TANK.equals(id) || !loaded && source.filled()) {
                    return false;
                }
                var saved = TrainJobs.captureHold(world, pos);
                if (saved == null) return false;
                var mount = new Mount(key, id, null, saved);
                if (!mount.valid()) {
                    TrainJobs.cancelHold(world, pos);
                    return false;
                }
                locked.put(key, new Locked(source, loaded));
                if (loaded) pending.put(key, mount);
            }
            return true;
        }

        /** Reuse an unchanged source only on failure. A newly created component receives a copy. */
        boolean put(World world, long pos, Part part) {
            long key = part.local();
            var entry = pending.get(key);
            if (entry == null) return true;
            if (entry.hold != null && entry.hold.section() != null) {
                if (!entry.hold.section().land(world, pos)) return false;
            } else if (entry.hold != null && entry.hold.ordinary()) {
                var slots = BlockMotion.storage(world, pos);
                if (slots == null || !slots.isEmpty() || slots.getCapacity() != entry.hold.slots()) return false;
                if (!BlockMotion.restoreStorageSetting(world, pos, entry.setting)) return false;
                if (entry.toolbox != null && !entry.toolbox.restoreShell(world, pos)) return false;
                Containers.copy(entry.hold.boxSnapshot(), slots);
                BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            } else if (entry.hold != null) {
                var lease = locked.get(key);
                boolean kept = lease != null
                    && MobileHold.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == lease.original;
                if (kept) {
                    TrainJobs.cancelHold(world, pos);
                }
                // A shell left by a failed set-down may still need its first delivery.
                if ((!kept || !lease.loaded) && !TrainJobs.restoreHold(world, pos, entry.hold)) {
                    return false;
                }
            } else if (entry.shaft != null) {
                if (!entry.shaft.restore(world, pos)) return false;
            } else if (entry.production != null) {
                if (!entry.production.restore(world, pos)) return false;
            } else if (entry.bench != null) {
                if (!entry.bench.restore(world, pos)) return false;
            } else if (entry.burner != null) {
                var burner = Burners.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                if (burner == null) return false;
                burner.restore(entry.burner);
                BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            } else if (CoachFittings.handles(entry.id)) {
                if (!CoachFittings.restore(world, pos, entry.id, entry.setting)) return false;
            } else if (Gadgets.DOOR.equals(entry.id)) {
                if (!WorkshopDoor.lower(world, pos, entry.setting)) return false;
            } else if (entry.control != null) {
                if (!entry.control.restoreMoved(world, pos, destinations)) return false;
            } else if (entry.funnel != null) {
                if (!FunnelTransit.restore(world, pos, entry.funnel)) return false;
            } else if (!TrainJobs.restoreTool(world, pos, entry.tool)) {
                return false;
            }
            pending.remove(key);
            return true;
        }

        /** Invalidate only ports that left the wagon. An interrupted exchange can leave some aboard. */
        void recovered() { pending.clear(); }

        void commit(Wagon car, WagonBody body) {
            RailWorkshopCargo cargo = null;
            if (!pending.isEmpty()) {
                // Rollback runs backwards. Keep the original order for supply and docking priority.
                var ordered = new Mount[pending.size()];
                int index = 0;
                for (var part : body.layout) {
                    var mount = pending.get(part.local());
                    if (mount != null) ordered[index++] = mount;
                }
                cargo = new RailWorkshopCargo();
                cargo.read(ordered);
            }
            if (car.workshop != null) {
                for (var previous : car.workshop.mounts.values()) {
                    if (previous.hold != null && pending.get(previous.offset) != previous) {
                        TrainJobs.retireHold(previous.hold);
                    }
                }
            }
            car.workshop = cargo;
        }
    }
}
