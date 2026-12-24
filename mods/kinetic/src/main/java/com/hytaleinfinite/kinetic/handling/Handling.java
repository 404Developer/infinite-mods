package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.*;

/** Workshop handling runs on each world's thread, in a fixed order even when two arms share a chest. */
public final class Handling extends BlockTracker {
    public static final String ARM = "Kinetic_Mechanical_Arm";
    public static final String EJECTOR = "Kinetic_Weighted_Ejector";
    public static final String HATCH = "Kinetic_Item_Hatch";
    public static final String FILTER = "Kinetic_Item_Filter";
    public static final String ATTRIBUTE = "Kinetic_Attribute_Filter";
    public static final String WAND = "Kinetic_Routing_Wand";

    private static final ItemDisplays DISPLAYS = new ItemDisplays();

    private Handling() { super(HandlingUnit.type); }

    /** Height above the launch block's base, shared by collision, sight line and Field Guide. */
    public static double flightHeight(int distance, int rise, double t) {
        double arch = .75 + .21 * distance + .55 * Math.abs(rise);
        return EjectorArc.PAD + (1 + rise - EjectorArc.PAD) * t + 4 * arch * t * (1 - t);
    }

    public static double flightSeconds(int distance, int rise) {
        return .45 + .07 * Math.hypot(distance, rise);
    }

    public static void setup(JavaPlugin plugin) {
        HandlingUnit.type = plugin.getChunkStoreRegistry().registerComponent(
            HandlingUnit.class, HandlingUnit.ID, HandlingUnit.CODEC);
        IdleStock.register(HandlingUnit.type, false, h -> h.stage == IDLE && h.openTicks == 0
            && h.cargo() == null && h.made.isEmpty() && h.inFlight() == 0 && !h.finished
            && h.riders == null && h.claimUntil == 0 && h.airUntil == 0, HATCH);
        HandlingUse.register(plugin);
        WrenchInteraction.register(HandlingUse::wrench);
        ItemLookup.registerProvider(Handling::port);
        ItemLookup.registerWorktops(EjectorTop::find);
        ItemLookup.registerOpen(EjectorTop::find);
        Inspector.register(Handling::inspect);
        for (String id : List.of(ARM, EJECTOR, HATCH)) {
            SignalInputs.register(id);
            SignalReadings.register(id, Handling::reading);
        }
    }

    public static void start(JavaPlugin plugin) {
        Handling handling = new Handling();
        var registry = plugin.getChunkStoreRegistry();
        var routes = new ArmRoutes();
        plugin.getEntityStoreRegistry().registerSystem(new ArmPlacement(routes));
        plugin.getEntityStoreRegistry().registerSystem(routes.new Damage());
        plugin.getEntityStoreRegistry().registerSystem(routes.new Break());
        WorldTicks.register(routes::tick);
        var placement = new EjectorPlacement();
        plugin.getEntityStoreRegistry().registerSystem(placement);
        WorldTicks.register(placement::tick);
        registry.registerSystem(handling);
        registry.registerSystem(new ScatterOnBreak<>(HandlingUnit.type, HandlingUnit::contents) {});
        WorldTicks.register(handling::tick);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                               @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        var pos = BlockEntities.position(ref, buffer);
        if (pos != null) {
            BlockFrames.of(buffer.getExternalData().getWorld()).letGo(pos.x, pos.y, pos.z);
        }
    }

    record Station(World world, int x, int y, int z, HandlingUnit unit, String id, Direction front, int vertical) {
        long pos() { return BlockPos.pack(x, y, z); }
        boolean locked() { return SignalInputs.level(world, x, y, z) > 0; }
        void save() { BlockEntities.markChanged(world, x, y, z); }
        boolean due() { return Math.floorMod(world.getTick() + x * 3L + z, 5) == 0; }
        float rpm() { return Math.abs(KineticNetworks.of(world).speed(x, y, z)); }
        void state(String value) { Blocks.setState(world, x, y, z, value); }

        void sound(String name) {
            int index = SoundEvent.getAssetMap().getIndexOrDefault(name, -1);
            if (index < 0) {
                index = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Shift", -1);
            }
            if (index >= 0) {
                SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, x + .5, y + .5, z + .5,
                    world.getEntityStore().getStore());
            }
        }
    }

    @Nullable
    static Station station(World world, int x, int y, int z) {
        if (Blocks.sectionRef(world, x, y, z) == null) {
            return null;
        }
        var unit = HandlingUnit.at(world, x, y, z);
        if (unit == null) {
            return null;
        }
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        var rotation = Blocks.rotation(world, x, y, z);
        var front = Direction.of(Blocks.rotate(rotation, 0, 0, 1));
        int vertical = Blocks.rotate(rotation, 0, 1, 0).y < 0 ? -1 : 1;
        return block == null || front == null || front.dy != 0 ? null
            : new Station(world, x, y, z, unit, block.getId(), front, vertical);
    }

    @Nullable
    static ItemPort target(World world, int x, int y, int z, Direction side) {
        if (Blocks.sectionRef(world, x, y, z) == null) {
            return null;
        }
        long base = Blocks.base(world, x, y, z);
        return Blocks.sectionRef(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)) == null
            ? null : ItemLookup.find(world, x, y, z, side);
    }

    private void tick(World world) {
        long[] positions = positions(world);
        DISPLAYS.keep(world, positions);
        Arrays.sort(positions);
        for (long pos : positions) {
            Station at = station(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (at == null) {
                DISPLAYS.show(world, pos);
                continue;
            }
            var unit = at.unit;
            boolean locked = at.locked();
            if (locked) {
                unit.status = "Paused by signal";
            }
            switch (at.id) {
                case ARM -> MechanicalArm.tick(at, locked);
                case EJECTOR -> Ejector.tick(at, locked);
                case HATCH -> {
                    if (!locked) {
                        unit.status = unit.openTicks > 0 ? "Depositing" : "Ready";
                    }
                    at.state(unit.openTicks > 0 ? "Open" : Blocks.DEFAULT_STATE);
                }
            }
            if (unit.openTicks > 0) {
                unit.openTicks--;
            }
            int n = unit.inFlight();
            if (n == 0 && unit.cargo == null) {
                DISPLAYS.show(world, pos);
                continue;
            }
            var visible = new ItemDisplays.Shown[n + (unit.cargo == null ? 0 : 1)];
            for (int i = 0; i < n; i++) visible[i] = display(at, unit.flights.get(i));
            if (unit.cargo != null) visible[n] = display(at, null);
            DISPLAYS.show(world, pos, visible);
        }
    }

    @Nullable
    private static ItemDisplays.Shown display(Station at, @Nullable EjectorFlight flight) {
        boolean arm = ARM.equals(at.id);
        Vector3d pos = arm ? MechanicalArm.position(at) : Ejector.position(at, flight);
        if (Blocks.sectionRef(at.world, (int) Math.floor(pos.x()), (int) Math.floor(pos.y()),
                (int) Math.floor(pos.z())) == null) return null;
        float angle = flight == null ? 0 : (float) (flight.progress * Math.PI * 2);
        return new ItemDisplays.Shown(flight == null ? at.unit.cargo : flight.cargo, pos, angle, arm ? .48f : .8f);
    }

    /** A spring's load is visible even on the closed launching face. Shots in mid-air have left the pad. */
    public static boolean visitPad(World world, int x, int y, int z, java.util.function.Consumer<ItemStack> see) {
        var at = station(world, x, y, z);
        if (at == null || !EJECTOR.equals(at.id)) return false;
        if (!ItemStack.isEmpty(at.unit.cargo)) see.accept(at.unit.cargo);
        return true;
    }

    public static List<ItemStack> shown(World world, int x, int y, int z) {
        // A display slot survives the item leaving it, ready for the next trip.
        return DISPLAYS.shown(world, x, y, z).stream().filter(s -> !ItemStack.isEmpty(s)).toList();
    }

    @Nullable
    public static Vector3d location(World world, int x, int y, int z) {
        var at = station(world, x, y, z);
        if (at == null || at.unit.cargo() == null) return null;
        var visible = display(at, at.unit.cargo == null ? at.unit.flights.getFirst() : null);
        return visible == null ? null : visible.at();
    }

    @Nullable
    private static ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        var at = station(world, x, y, z);
        if (at == null) {
            return null;
        }
        boolean accepts = switch (at.id) {
            case EJECTOR -> side != at.front;
            case HATCH -> side == null || side == at.front;
            default -> false;
        };
        return accepts ? new Inlet(at, side) : null;
    }

    /** Inlets bind to the loaded station so a stale port cannot write to a replacement block. */
    record Inlet(Station at, @Nullable Direction side) implements ItemPort {
        Inlet(Station at) { this(at, null); }

        private boolean live() {
            return at.world.isInThread() && Blocks.sectionRef(at.world, at.x, at.y, at.z) != null
                && HandlingUnit.at(at.world, at.x, at.y, at.z) == at.unit && !at.locked();
        }
        @Override
        public boolean canInsert() {
            return live() && (HATCH.equals(at.id) || at.unit.stage == IDLE && !EjectorTop.busy(at)
                && (side == null || side == UP || side == at.front.opposite()));
        }

        @Override public boolean canExtract() {
            return EJECTOR.equals(at.id) && side != at.front && live() && !EjectorTop.busy(at);
        }

        @Override
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            var h = at.unit;
            if (max <= 0 || !canExtract()) return null;
            if (!h.made.isEmpty()) {
                var ready = com.hytaleinfinite.api.item.ContainerPort.of(h.made).extract(max, filter, simulate);
                if (!ItemStack.isEmpty(ready)) {
                    if (!simulate) {
                        h.record(ready.getQuantity());
                        at.save();
                    }
                    return ready;
                }
            }
            if (ItemStack.isEmpty(h.cargo) || !filter.test(h.cargo)) return null;
            int count = Math.min(max, h.cargo.getQuantity());
            var result = h.cargo.withQuantity(count);
            if (!simulate) {
                h.give(count);
                EjectorTop.next(h);
                h.begin(IDLE);
                at.save();
            }
            return result;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            var h = at.unit;
            if (!canInsert() || !h.accepts(stack)) {
                return 0;
            }
            int accepted = EJECTOR.equals(at.id) ? Ejector.load(h, stack, simulate) : deposit(stack, simulate);
            if (accepted > 0 && !simulate) {
                at.save();
            }
            return accepted;
        }

        private int deposit(ItemStack stack, boolean simulate) {
            Direction back = at.front.opposite();
            int x = at.x + back.dx, z = at.z + back.dz;
            var block = Blocks.withoutState(Blocks.type(at.world, x, at.y, z));
            if (block == null || HATCH.equals(block.getId())) {
                return 0; // Hatches face an inventory directly. Two back to back must never recurse.
            }
            var rear = target(at.world, x, at.y, z, at.front);
            if (rear == null || !rear.canInsert()) {
                return 0;
            }
            int amount = rear.insert(at.unit.single ? stack.withQuantity(1) : stack, simulate);
            if (amount > 0 && !simulate) {
                if (at.unit.openTicks == 0) {
                    at.sound("SFX_Kinetic_Shift");
                }
                at.unit.openTicks = Math.max(1, Math.round(at.world.getTps() * .4f));
                at.unit.record(amount);
            }
            return amount;
        }
    }

    @Nullable
    private static SignalReadings.Reading reading(World world, int x, int y, int z, SignalReadings.Kind kind) {
        var h = HandlingUnit.at(world, x, y, z);
        if (h == null) {
            return null;
        }
        if (kind == SignalReadings.Kind.ITEMS) {
            var at = station(world, x, y, z);
            int limit = h.wholeStack() ? h.cargo == null ? 1 : h.cargo.getItem().getMaxStack() : h.batchSize();
            if (at != null && EJECTOR.equals(at.id)) {
                limit = h.cargo == null ? Math.max(1, h.launchSize()) : h.capacity(h.cargo);
            }
            int count = h.cargo == null ? 0 : h.cargo.getQuantity();
            for (var flight : h.flights) count += flight.cargo.getQuantity();
            return new SignalReadings.Reading(kind, count, Math.max(count, limit));
        }
        if (kind == SignalReadings.Kind.ACTIVITY) {
            return new SignalReadings.Reading(kind, h.stage() != IDLE || h.openTicks > 0 ? 1 : 0, 1);
        }
        return null;
    }

    static String settings(Station at) {
        var h = at.unit;
        return switch (at.id) {
            case ARM -> h.order.label + (h.wholeStack() ? " · Whole stack" : " · Up to " + h.batchSize() + " per trip");
            case EJECTOR -> "Landing " + BlockPos.toString(Ejector.landing(at)) + " · Load " + h.loadLabel();
            case HATCH -> (h.single ? "One per slot" : "Whole stacks") + " · Into " + at.front.opposite();
            default -> "";
        };
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var at = station(world, x, y, z);
        if (at == null) {
            return;
        }
        var h = at.unit;
        lines.add(h.status + (h.stage() == IDLE ? "" : " · " + Math.round(h.progress() * 100) + "%"));
        lines.add(settings(at));
        if (ARM.equals(at.id)) {
            if (h.goggles) lines.add("Fitted goggles");
            lines.add("Pickup · " + MechanicalArm.ports(at, h.inputs));
            lines.add("Delivery · " + MechanicalArm.ports(at, h.outputs));
        }
        lines.add(h.filter == null ? "Any item" : h.filter.describe());
        if (h.cargo != null) {
            String key = ARM.equals(at.id) ? "F" : "Crouch + F";
            lines.add("Carrying " + Format.items(h.cargo) + " · " + key + " empty to recover");
        }
        if (!h.flights.isEmpty()) {
            lines.add("In flight · " + h.inFlight() + " loads · Crouch + F empty to recover");
        }
        lines.add("Delivered · " + Format.number(h.delivered));
    }
}
