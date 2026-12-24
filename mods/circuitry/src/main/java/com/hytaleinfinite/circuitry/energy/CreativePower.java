package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.CreativeReserve;
import com.hytaleinfinite.circuitry.ui.CreativePowerPage;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Creative test supply with opt-in loads on individual faces. */
public final class CreativePower implements Component<ChunkStore>, ItemPorts {
    public static final String BLOCK = "Circuitry_Creative_Power_Source";
    private static final int ALL_SIDES = EnergyCable.SIDE_SETS - 1;
    private static ComponentType<ChunkStore, CreativePower> type;
    public static final BuilderCodec<CreativePower> CODEC = BuilderCodec.builder(CreativePower.class, CreativePower::new)
        .documentation("Supplies power to creative builds.")
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (s, v) -> s.closed = v & ALL_SIDES, s -> s.closed)
        .documentation("Faces turned off with a wrench.").add()
        .append(new KeyedCodec<>("Inputs", Codec.INTEGER), (s, v) -> s.inputs = v & ALL_SIDES, s -> s.inputs)
        .documentation("Faces set to absorb incoming power.").add()
        .append(new KeyedCodec<>("Socket", SimpleItemContainer.CODEC), (s, v) -> Containers.copy(v, s.socket), s -> s.socket)
        .documentation("Equipment, a Phase Crystal or a stored stack.").add()
        .append(new KeyedCodec<>("SocketBuffer", Codec.BOOLEAN), (s, v) -> s.buffer = v, s -> s.buffer)
        .documentation("Accept normal stacks while every player here is in Creative.").add()
        .append(new KeyedCodec<>("OutputLimit", Codec.LONG), CreativePower::setOutputLimit, CreativePower::outputLimit)
        .documentation("Combined output budget per tick. Existing sources remain unlimited.").add().build();

    private int closed;
    private int inputs;
    private long limit = Long.MAX_VALUE;
    private final SimpleItemContainer socket = new SimpleItemContainer((short) 1);
    private final EnergyHistory history = new EnergyHistory();
    private long tick = Long.MIN_VALUE;
    private int speed, deposits;
    private long sent, absorbed, charged;
    private boolean supplying, buffer;
    private long socketVersion;
    private static final ThreadLocal<Boolean> CHECKING = new ThreadLocal<>();

    public static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryMatchReserve", CreativeReserve.class, CreativeReserve.CODEC);
        type = plugin.getChunkStoreRegistry().registerComponent(CreativePower.class, "CircuitryCreativePower", CODEC);
        CarriedComponent.register(BLOCK, type);
        ItemLookup.registerComponent(type);
        SignalReadings.register(BLOCK, (world, x, y, z, kind) -> {
            if (kind != SignalReadings.Kind.ITEMS) return null;
            var source = at(world, x, y, z);
            return source != null && source.buffer && source.port(world, x, y, z, null).canExtract()
                ? SignalReadings.inventory(source.socket) : null;
        });
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, CreativePowerPage.class, BLOCK, CreativePowerPage::open);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(type, s -> Containers.stacks(s.socket), true) {});
        EnergyLookup.registerProvider((world, x, y, z, side) -> {
            CreativePower source = at(world, x, y, z);
            return source == null || side != null && !source.open(side) ? null : new Port(world, x, y, z, source, side);
        });
        Inspector.register(CreativePower::inspect);
        WrenchInteraction.register(CreativePower::wrench);
    }

    public static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Placing());
        BlockTracker sources = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(sources);
        WorldTicks.register(world -> tick(world, sources.positions(world)));
    }

    @Nullable
    public static CreativePower at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /** Pause in an empty world, during a player transfer, or whenever a player leaves Creative. */
    public static boolean enabled(World world) {
        var players = world.getPlayerRefs();
        for (PlayerRef player : players) {
            var ref = player.getReference();
            if (!player.isValid() || ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world
                || !Creatures.isCreative(ref.getStore(), ref)) {
                return false;
            }
        }
        return !players.isEmpty();
    }

    public boolean open(Direction side) {
        return (closed & EnergyCable.bit(side)) == 0;
    }

    public SideMode mode(Direction side) {
        return !open(side) ? SideMode.OFF : (inputs & EnergyCable.bit(side)) == 0 ? SideMode.EXPORT : SideMode.IMPORT;
    }

    public long outputLimit() { return limit; }
    public void setOutputLimit(long amount) { limit = amount < 0 ? Long.MAX_VALUE : amount; }
    public SimpleItemContainer socket() { return socket; }
    public boolean accepts(ItemStack item) { return buffer ? ChargingSocket.storable(item) : ChargingSocket.accepts(item); }
    public boolean buffer() { return buffer; }
    public long socketVersion() { return socketVersion; }
    public boolean changeSocket(long expected) {
        if (expected != socketVersion || !socket.isEmpty()) return false;
        buffer = !buffer;
        socketVersion++;
        return true;
    }
    public EnergyHistory history() { return history; }
    public float inPerTick() { return history.perTick(true, absorbed, EnergyHistory.add(sent, charged)); }
    public float outPerTick() { return history.perTick(false, absorbed, EnergyHistory.add(sent, charged)); }

    @Nullable
    private static Ref<EntityStore> editor(World world, UUID user) {
        for (var player : world.getPlayerRefs()) {
            if (!user.equals(player.getUuid())) continue;
            var ref = ChargeStations.live(world, player);
            return ref != null && Creatures.isCreative(ref.getStore(), ref) ? ref : null;
        }
        return null;
    }

    public static boolean allowed(World world, int x, int y, int z, Direction face, @Nullable UUID user) {
        if (CHECKING.get() != null) return false;
        var actor = user == null ? null : editor(world, user);
        if (user != null && actor == null) return false;
        if (!MachinePermissions.registered()) return true;
        var target = Blocks.type(world, x, y, z);
        CHECKING.set(true);
        try {
            return target != null && MachinePermissions.check(new MachinePermissions.Contact(world, user, x, y, z, face,
                MachinePermissions.Kind.USE, BLOCK, target, ItemStack.EMPTY, "")) != MachinePermissions.Decision.DENY
                && target == Blocks.type(world, x, y, z)
                && (user == null || actor.equals(editor(world, user)));
        } finally {
            CHECKING.remove();
        }
    }

    @Override @Nullable public ItemPort port(@Nullable Direction side) { return null; }
    @Override public ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        long expected = socketVersion;
        return new ChargingSocket(socket, () -> {
            if (expected != socketVersion || at(world, x, y, z) != this || !enabled(world)) return false;
            var before = socket.getItemStack((short) 0);
            return allowed(world, x, y, z, side == null ? Direction.DOWN : side, null)
                && at(world, x, y, z) == this && expected == socketVersion
                && before == socket.getItemStack((short) 0) && enabled(world);
        }, false, buffer);
    }

    private void begin(World world) {
        if (tick == world.getTick()) return;
        if (tick != Long.MIN_VALUE) history.tick(speed, 0, absorbed, EnergyHistory.add(sent, charged), deposits);
        tick = world.getTick();
        speed = world.getTps();
        sent = absorbed = charged = 0;
        deposits = 0;
    }

    private long remaining(World world) {
        return limit == Long.MAX_VALUE || tick != world.getTick() ? limit : Math.max(0, limit - sent);
    }

    private void receive(World world, long amount) {
        begin(world);
        absorbed = EnergyHistory.add(absorbed, amount);
        deposits++;
    }

    /** No stored charge. Every pull, including simulation through a retained port, checks the live block and world. */
    private record Port(World world, int x, int y, int z, CreativePower source, @Nullable Direction side) implements EnergyStorage {
        private boolean active(int mask) {
            int requested = side == null ? ALL_SIDES : EnergyCable.bit(side);
            return (requested & ~source.closed & mask) != 0 && at(world, x, y, z) == source && enabled(world);
        }

        @Override public boolean canInsert() { return active(source.inputs); }
        @Override public long insert(long amount, boolean simulate) {
            if (amount <= 0 || !canInsert()) return 0;
            if (!simulate) source.receive(world, amount);
            return amount;
        }
        @Override public long getAmount() { return 0; }
        @Override public long getCapacity() { return 0; }

        @Override
        public boolean canExtract() {
            return active(~source.inputs);
        }

        @Override
        public long extract(long amount, boolean simulate) {
            if (amount <= 0 || !canExtract() || source.supplying) return 0;
            long given = Math.min(amount, source.remaining(world));
            if (!simulate && given > 0) {
                source.begin(world);
                source.sent = EnergyHistory.add(source.sent, given);
            }
            return given;
        }
    }

    private static void tick(World world, long[] positions) {
        if (positions.length == 0) {
            return;
        }
        boolean active = enabled(world);
        String state = active ? "On" : Blocks.DEFAULT_STATE;
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            CreativePower source = at(world, x, y, z);
            if (source == null) {
                continue;
            }
            if (!state.equals(Blocks.state(world, x, y, z))) {
                Blocks.setState(world, x, y, z, state);
                EnergyNetworks.of(world).refresh(x, y, z);
            }
            source.begin(world);
            if (active) {
                var held = source.socket.getItemStack((short) 0);
                if (!ItemStack.isEmpty(held)) {
                    if (Battery.CRYSTAL.equals(held.getItemId())) source.receive(world, Battery.CRYSTAL_INPUT);
                    else {
                        source.charged = ChargingSocket.charge(source.socket, Long.MAX_VALUE);
                        if (source.charged > 0) BlockEntities.markChanged(world, x, y, z);
                    }
                }
                if (source.closed != ALL_SIDES) {
                    source.supplying = true;
                    try { source.supply(world, x, y, z); }
                    finally { source.supplying = false; }
                }
            }
        }
    }

    /** Each consumer or cable sets its own intake limit. Offer once per multi-block controller. */
    private void supply(World world, int x, int y, int z) {
        var served = new LongOpenHashSet(Direction.ALL.length);
        int start = limit == Long.MAX_VALUE ? 0 : Math.floorMod(tick, Direction.ALL.length);
        for (int i = 0; i < Direction.ALL.length; i++) {
            long budget = remaining(world);
            if (budget == 0) return;
            Direction side = Direction.ALL[(i + start) % Direction.ALL.length];
            if (!open(side) || (inputs & EnergyCable.bit(side)) != 0) {
                continue;
            }
            int nx = x + side.dx, ny = y + side.dy, nz = z + side.dz;
            EnergyStorage target = EnergyLookup.find(world, nx, ny, nz, side.opposite());
            if (target != null && target.canInsert() && served.add(Blocks.base(world, nx, ny, nz))) {
                long moved = target.insert(budget, false);
                if (moved > 0) sent = EnergyHistory.add(sent, moved);
            }
        }
    }

    private static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        Player user = buffer.getComponent(player, Player.getComponentType());
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        if (user == null || user.getGameMode() != GameMode.Creative || ref == null) {
            return false;
        }
        BlockHit hit = BlockHit.of(world, buffer, player, block);
        var movement = buffer.getComponent(player, MovementStatesComponent.getComponentType());
        boolean reverse = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        SideMode mode = hit == null ? null : adjust(world, block.x, block.y, block.z, hit, reverse, ref.getUuid());
        if (mode == null) {
            return false;
        }
        ref.sendMessage(Message.translation(mode == SideMode.EXPORT ? "infinite.wrench.export"
            : mode == SideMode.IMPORT ? "circuitry.creative.absorb" : "infinite.wrench.off"));
        return true;
    }

    /** A cable can also turn a neighbouring output back on after its arm has retracted. */
    @Nullable
    public static SideMode adjust(World world, int x, int y, int z, BlockHit hit) {
        return adjust(world, x, y, z, hit, false);
    }

    @Nullable
    public static SideMode adjust(World world, int x, int y, int z, BlockHit hit, boolean reverse) {
        return adjust(world, x, y, z, hit, reverse, null);
    }

    @Nullable
    private static SideMode adjust(World world, int x, int y, int z, BlockHit hit, boolean reverse, @Nullable UUID user) {
        Direction side = hit.face();
        if (EnergyCable.of(Blocks.type(world, x, y, z)) != null) {
            Direction end = WrenchInteraction.nearestEnd(hit, d -> at(world, x + d.dx, y + d.dy, z + d.dz) != null
                || BlockSides.canSet(world, x + d.dx, y + d.dy, z + d.dz));
            if (end == null) {
                return null;
            }
            return toggle(world, x + end.dx, y + end.dy, z + end.dz, end.opposite(), reverse, user);
        }
        return toggle(world, x, y, z, side, reverse, user);
    }

    @Nullable
    private static SideMode toggle(World world, int x, int y, int z, Direction side, boolean reverse, @Nullable UUID user) {
        CreativePower source = at(world, x, y, z);
        if (source == null || !allowed(world, x, y, z, side, user) || at(world, x, y, z) != source) return null;
        int bit = EnergyCable.bit(side);
        if (reverse) {
            source.inputs ^= bit;
            source.closed &= ~bit;
        } else {
            source.closed ^= bit;
        }
        BlockEntities.markChanged(world, x, y, z);
        EnergyNetworks.of(world).refresh(x, y, z);
        return source.mode(side);
    }

    public void nextSide(World world, int x, int y, int z, Direction side, UUID user) {
        if (at(world, x, y, z) != this) return;
        // Export → absorb → off → export. Closing with a wrench still retains direction.
        boolean reverse = mode(side) == SideMode.EXPORT || !open(side) && (inputs & EnergyCable.bit(side)) != 0;
        toggle(world, x, y, z, side, reverse, user);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        CreativePower source = at(world, x, y, z);
        if (source == null) {
            return;
        }
        lines.add(!enabled(world) ? "Paused · All players must be in Creative"
            : source.limit == Long.MAX_VALUE ? "Unlimited creative power" : "Output limit " + source.limit + " E/t");
        lines.add(source.buffer ? "Buffer · all faces accept and return one stack"
            : "Open to charge equipment, limit export or inspect power history");
        StringJoiner sides = new StringJoiner(", ");
        StringJoiner loads = new StringJoiner(", ");
        for (Direction side : Direction.ALL) {
            if (source.open(side)) {
                ((source.inputs & EnergyCable.bit(side)) == 0 ? sides : loads).add(side.name());
            }
        }
        lines.add((source.closed | source.inputs) == 0 ? "Exports on every side"
            : sides.length() == 0 ? "All outputs off" : "Exports on " + sides);
        if (loads.length() > 0) lines.add("Absorbs on " + loads);
    }

    /** A source recovered from a test build is still restricted to Creative placement. */
    private static final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placing() { super(PlaceBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            ItemStack held = event.getItemInHand();
            if (event.isCancelled() || held == null || !BLOCK.equals(held.getBlockKey())) {
                return;
            }
            Player player = chunk.getComponent(index, Player.getComponentType());
            if (player == null || player.getGameMode() != GameMode.Creative) {
                event.setCancelled(true);
                var pos = event.getTargetBlock();
                if (pos != null && event.getChunkGrid().isMainChunkGrid()) {
                    Blocks.resend(store.getExternalData().getWorld(), pos.x, pos.y, pos.z);
                }
            }
        }
    }

    @Override
    public CreativePower clone() {
        CreativePower copy = new CreativePower();
        copy.closed = closed;
        copy.inputs = inputs;
        copy.limit = limit;
        copy.buffer = buffer;
        Containers.copy(socket, copy.socket);
        return copy;
    }
}
