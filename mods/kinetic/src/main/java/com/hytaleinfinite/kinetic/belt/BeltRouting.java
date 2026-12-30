package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.StockTransfer;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.ui.RoutingPage;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** A funnel faces its supply or destination. Belt traffic meets the lip exactly once at the centre. */
public final class BeltRouting {
    private BeltRouting() {}

    public static void setup(JavaPlugin plugin) {
        BeltGate.type = plugin.getChunkStoreRegistry().registerComponent(BeltGate.class, "KineticBeltGate", BeltGate.CODEC);
        var stock = new IdleStock<>(BeltGate.type) {
            @Override public boolean clear(World world, long pos) { return !FunnelTransit.inMotion(world, pos); }
            @Override protected boolean idle(World world, long pos, BeltGate gate) {
                return gate.idle(world);
            }
        };
        for (String id : List.of("Kinetic_Belt_Tunnel", "Kinetic_Sorting_Tunnel", "Kinetic_Funnel",
                "Kinetic_Filtered_Funnel")) stock.register(id);
        plugin.getCodecRegistry(Interaction.CODEC).register(GateInteraction.ID, GateInteraction.class, GateInteraction.CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, RoutingPage.class, RoutingPage.ID, RoutingPage::open);
        com.hytaleinfinite.api.ui.BlockScreen.register(RoutingPage.ID, RoutingPage::open);
        WrenchInteraction.register(GateInteraction::wrench);
        SignalInputs.register("Kinetic_Funnel");
        SignalInputs.register("Kinetic_Filtered_Funnel");
        ItemLookup.registerProvider(BeltRouting::inlet);
        FunnelTransit.setup();
        Inspector.register(BeltRouting::inspect);
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker tracker = new BlockTracker(BeltGate.type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        plugin.getEntityStoreRegistry().registerSystem(new GatePlacement());
        WorldTicks.register(world -> tick(world, tracker));
    }

    static Direction socket(World world, int x, int y, int z) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
    }

    static Direction travel(Belts.Ride ride) {
        return ride != null && !ride.path().slopes() ? along(ride) : null;
    }

    private static Direction along(Belts.Ride ride) {
        if (ride == null) {
            return null;
        }
        int way = ride.way();
        return way == 0 ? null : way > 0 ? ride.path().ahead() : ride.path().ahead().opposite();
    }

    static int ticks(World world, int steps) {
        return Math.max(1, (world.getTps() * steps + 19) / 20);
    }

    private static void tick(World world, BlockTracker tracker) {
        long[] positions = tracker.positions(world);
        Arrays.sort(positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            BeltGate gate = BeltGate.at(world, x, y, z);
            if (gate == null) {
                continue;
            }
            gate.expire(world);
            // The moving frame services the visible lip. Its masked block cannot
            // simultaneously move a second stack at the original coordinates.
            if (gate.funnel() && FunnelTransit.inMotion(world, pos)) continue;
            Belts.Ride ride = Belts.ride(world, x, y - 1, z);
            gate.travel = gate.funnel() ? along(ride) : travel(ride);
            if (gate.funnel()) {
                Direction target = socket(world, x, y, z);
                gate.powered = SignalInputs.level(world, x, y, z) > 0;
                gate.feeding = switch (gate.flow()) {
                    case FEED -> true;
                    case COLLECT -> false;
                    case AUTO -> target == Direction.UP || gate.travel == target.opposite();
                };
                if (gate.powered) {
                    gate.ready = 0;
                } else {
                    funnel(world, x, y, z, gate, target, ride);
                }
            }
            String state = gate.powered ? "Paused" : gate.feeding ? "Feed" : Blocks.DEFAULT_STATE;
            if (gate.moving(world) && !gate.powered) {
                state = gate.feeding ? "Sending" : "Receiving";
            }
            if (!gate.funnel() && gate.windows() != 0) {
                state = "Open" + gate.windows() + (gate.moving(world) ? "Receiving" : "");
            }
            if (gate.funnel() && ride != null) {
                Direction target = socket(world, x, y, z);
                if (target != null && target.dy == 0) {
                    String shape = gate.retracted() ? "Retracted"
                        : gate.travel == null || gate.travel.axis() != target.axis() ? "Extended"
                        : gate.feeding ? "Pushing" : "Pulling";
                    state = Blocks.DEFAULT_STATE.equals(state) ? shape : shape + state;
                }
            }
            Blocks.setState(world, x, y, z, state);
        }
    }

    static void pulse(World world, int x, int y, int z, BeltGate gate) {
        if (!gate.moving(world)) {
            int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Flap", -1);
            if (sound >= 0) {
                SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .25, z + .5,
                    world.getEntityStore().getStore());
            }
        }
        gate.movingUntil = world.getTick() + ticks(world, 6);
    }

    private static ItemPort inventory(World world, int x, int y, int z, Direction target) {
        int bx = x + target.dx, by = y + target.dy, bz = z + target.dz;
        if (Belts.at(world, bx, by, bz) != null || BeltGate.at(world, bx, by, bz) != null) {
            return null;
        }
        return ItemLookup.find(world, bx, by, bz, target.opposite());
    }

    /** Check the actual socket and its exposed side, without simulating a transfer or reading stacks. */
    @javax.annotation.Nullable
    public static String warning(World world, int x, int y, int z) {
        var gate = BeltGate.at(world, x, y, z);
        if (gate == null || gate.powered) return null;
        if (!gate.funnel()) return gate.travel == null ? "Needs a running level belt below" : null;
        var face = socket(world, x, y, z);
        var port = inventory(world, x, y, z, face);
        if (port == null) return "Attach an inventory on " + face;
        if (gate.feeding && !port.canExtract()) return "Check the item output on " + face;
        if (!gate.feeding && !port.canInsert()) return "Check the item input on " + face;
        return null;
    }

    /** The same collecting lip can be fed by a belt end, an arm or another item outlet. */
    static ItemPort inlet(World world, int x, int y, int z, Direction side) {
        var gate = BeltGate.at(world, x, y, z);
        if (gate == null || !gate.funnel() || FunnelTransit.inMotion(world, BlockPos.pack(x, y, z))) return null;
        var target = socket(world, x, y, z);
        if (side == target || target == null) return null;
        return new Inlet(world, x, y, z, gate, target);
    }

    private record Inlet(World world, int x, int y, int z, BeltGate gate, Direction target) implements ItemPort {
        private ItemPort backing() {
            if (!world.isInThread() || gate.transferring || BeltGate.at(world, x, y, z) != gate || socket(world, x, y, z) != target
                    || FunnelTransit.inMotion(world, BlockPos.pack(x, y, z))
                    || gate.flow() == BeltGate.Flow.FEED || gate.flow() == BeltGate.Flow.AUTO
                        && (target == Direction.UP || along(Belts.ride(world, x, y - 1, z)) == target.opposite())
                    || SignalInputs.level(world, x, y, z) > 0) return null;
            return inventory(world, x, y, z, target);
        }

        @Override public int minimumInsert() { return gate.exact() ? gate.amount() : 1; }

        @Override public long storageBase(long adjacentBase) {
            long base = Blocks.base(world, x + target.dx, y + target.dy, z + target.dz);
            var receiver = backing();
            if (receiver == null) return base;
            // A pass-through filter can lead back to this gate even though the adjacent
            // block is not itself a funnel. Protect probes as well as actual deliveries.
            gate.transferring = true;
            try { return receiver.storageBase(base); }
            finally { gate.transferring = false; }
        }

        @Override public Object storageKey(long adjacentBase) {
            long base = Blocks.base(world, x + target.dx, y + target.dy, z + target.dz);
            var receiver = backing();
            if (receiver == null) return base;
            gate.transferring = true;
            try { return receiver.storageKey(base); }
            finally { gate.transferring = false; }
        }

        @Override public int previewInsertFrom(@Nonnull ItemPort source, @Nonnull ItemStack stack) {
            var receiver = backing();
            if (receiver == null || !receiver.canInsert()) return 0;
            return receive(world, gate, receiver, stack, true, source);
        }

        @Override public boolean canInsert() {
            var receiver = backing();
            if (receiver == null) return false;
            gate.transferring = true;
            try { return receiver.canInsert(); }
            finally { gate.transferring = false; }
        }

        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
            var receiver = backing();
            if (receiver == null || !receiver.canInsert()) return 0;
            int moved = receive(world, gate, receiver, stack, simulate);
            if (!simulate && moved > 0) pulse(world, x, y, z, gate);
            return moved;
        }

        @Override public ItemStack extract(int max, @Nonnull Predicate<ItemStack> allowed, boolean simulate) { return null; }
        @Override public boolean canExtract() { return false; }
    }

    /** Passive delivery never spends an extraction cycle. A plain lip accepts the entire offer. */
    static int receive(World world, BeltGate gate, ItemPort receiver, ItemStack stack, boolean simulate) {
        return receive(world, gate, receiver, stack, simulate, null);
    }

    private static int receive(World world, BeltGate gate, ItemPort receiver, ItemStack stack, boolean simulate, ItemPort source) {
        if (gate.transferring || ItemStack.isEmpty(stack) || !gate.accepts(null, stack)) return 0;
        int size = gate.kind() == BeltGate.Kind.FUNNEL ? stack.getQuantity() : Math.min(gate.amount(), stack.getQuantity());
        if (gate.exact() && size < gate.amount()) return 0;
        gate.transferring = true;
        try {
            var offer = stack.withQuantity(size);
            int space = Math.min(size, source == null ? receiver.insert(offer, true) : receiver.previewInsertFrom(source, offer));
            if (space <= 0 || gate.exact() && space < size) return 0;
            if (simulate) return space;
            int moved = receiver.insert(stack.withQuantity(space), false);
            gate.passed(world, stack, moved);
            return moved;
        } finally {
            gate.transferring = false;
        }
    }

    private static void funnel(World world, int x, int y, int z, BeltGate gate, Direction target, Belts.Ride ride) {
        if (ride != null && (gate.travel == null || !gate.feeding || target == Direction.DOWN)) {
            return;
        }
        ItemPort backing = inventory(world, x, y, z, target);
        if (backing == null) {
            return;
        }
        ItemPort surface = target == Direction.DOWN ? null
            : ItemLookup.find(world, x, y - 1, z, Direction.UP);
        boolean open = surface == null && ride == null;
        boolean extracting = gate.feeding || surface != null && surface.canExtract();
        if (extracting && world.getTick() < gate.ready) return;
        boolean moved;
        if (gate.feeding) {
            if (!backing.canExtract()) {
                return;
            }
            if (open && !DroppedItems.within(world, new Vector3d(x, y - .15, z), new Vector3d(x + 1, y + 1, z + 1)).isEmpty()) {
                return;
            }
            moved = transfer(gate, backing, surface, world, x, y, z);
        } else if (extracting) {
            moved = transfer(gate, surface, backing, world, x, y, z);
        } else {
            moved = FunnelTransit.collect(world, gate, backing, x, y, z, target);
        }
        if (moved) {
            pulse(world, x, y, z, gate);
            if (extracting) gate.ready = world.getTick() + ticks(world, 8);
        }
    }

    /** Probe both ends before removal. Never take an exact batch unless the entire load fits. */
    static boolean transfer(BeltGate gate, ItemPort source, ItemPort destination, World world, int x, int y, int z) {
        int limit = gate.amount();
        if (gate.samples().isEmpty()) source = source.outputsOnly();
        ItemStack offered = source.extract(limit, s -> gate.accepts(null, s) && (!gate.exact() || s.getQuantity() >= limit), true);
        if (ItemStack.isEmpty(offered) || gate.exact() && offered.getQuantity() < limit) {
            return false;
        }
        int fits = destination == null ? offered.getQuantity() : destination.insert(offered, true);
        if (fits <= 0 || gate.exact() && fits < limit) {
            return false;
        }
        ItemStack taken = source.extract(Math.min(fits, offered.getQuantity()), s -> s.isStackableWith(offered)
            && (!gate.exact() || s.getQuantity() >= limit), false);
        if (ItemStack.isEmpty(taken)) {
            return false;
        }
        int sent = destination == null ? 0 : destination.insert(taken, false);
        if (sent < taken.getQuantity()) {
            ItemStack rest = taken.withQuantity(taken.getQuantity() - sent);
            int returned = destination == null ? 0 : StockTransfer.insert(source, rest, false);
            if (returned < rest.getQuantity()) {
                DroppedItems.drop(world, x + .5, y + .25, z + .5, rest.withQuantity(rest.getQuantity() - returned));
            }
        }
        gate.passed(world, taken, destination == null ? taken.getQuantity() : sent);
        return sent > 0 || destination == null;
    }

    /** True holds the load at this centre. A miss at a side funnel simply travels onward. */
    static boolean stop(World world, long pos, BeltPath path, int way, BeltGate gate, BeltThing thing) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos) + 1, z = BlockPos.z(pos);
        Direction travel = way > 0 ? path.ahead() : path.ahead().opposite();
        if (!gate.funnel()) {
            ItemStack before = thing.items;
            boolean wait = Tunnels.route(world, x, y, z, gate, thing, travel);
            // A partially successful split may park its remainder for another pass.
            int pending = wait && !ItemStack.isEmpty(thing.items) ? thing.items.getQuantity() : 0;
            gate.passed(world, before, before.getQuantity() - pending);
            return wait;
        }
        Direction socket = socket(world, x, y, z);
        if (gate.feeding || socket == travel.opposite() || FunnelTransit.inMotion(world, BlockPos.pack(x, y, z))) {
            return false;
        }
        boolean blocking = socket == travel;
        if (gate.powered || !gate.accepts(null, thing.items)) {
            return blocking;
        }
        ItemPort receiver = inventory(world, x, y, z, socket);
        if (receiver == null || !receiver.canInsert()) {
            return blocking;
        }
        int size = thing.items.getQuantity();
        int requested = gate.exact() ? gate.amount() : size;
        if (requested > size) {
            return blocking;
        }
        ItemStack load = thing.items.withQuantity(requested);
        if (gate.exact() && receiver.insert(load, true) < requested) {
            return blocking;
        }
        int moved = receiver.insert(load, false);
        if (moved > 0) {
            gate.passed(world, load, moved);
            thing.items = moved == size ? ItemStack.EMPTY : thing.items.withQuantity(size - moved);
            pulse(world, x, y, z, gate);
        }
        return blocking && moved < size;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        BeltGate gate = BeltGate.at(world, x, y, z);
        if (gate == null) {
            return;
        }
        if (gate.funnel()) {
            if (gate.kind() == BeltGate.Kind.FILTERED) {
                var sample = gate.samples().getItemStack((short) 0);
                String name = ItemStack.isEmpty(sample) ? "Any item"
                    : RoutingTools.card(sample) ? HandlingFilter.read(sample).describe() : Format.items(sample);
                lines.add((gate.exact() ? "Exactly " : "Up to ") + gate.amount() + " · " + name);
            }
            lines.add((gate.feeding ? "From " : "Into ") + socket(world, x, y, z) + (gate.powered ? " · Paused" : ""));
            if (Belts.ride(world, x, y - 1, z) != null && socket(world, x, y, z).dy == 0) {
                lines.add((gate.retracted() ? "Retracted" : "Extended") + " · Crouch and right-click with a wrench to adjust");
            }
        } else {
            lines.add(gate.travel == null ? "Needs a running level belt below" : "Belt moves " + gate.travel);
            lines.add("Open windows · " + Integer.bitCount(gate.windows()) + "/4 · Right-click a side with a wrench");
            if (gate.kind() == BeltGate.Kind.SORTER) {
                lines.add("Routing " + gate.mode());
            }
        }
    }
}
