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
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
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
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.StringJoiner;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Unlimited output on each open face while everyone in the world is in Creative. */
public final class CreativePower implements Component<ChunkStore> {
    private static final String BLOCK = "Circuitry_Creative_Power_Source";
    private static final int ALL_SIDES = EnergyCable.SIDE_SETS - 1;
    private static ComponentType<ChunkStore, CreativePower> type;
    public static final BuilderCodec<CreativePower> CODEC = BuilderCodec.builder(CreativePower.class, CreativePower::new)
        .documentation("Supplies power to creative builds.")
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (s, v) -> s.closed = v & ALL_SIDES, s -> s.closed)
        .documentation("Output faces turned off with a wrench.").add().build();

    private int closed;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(CreativePower.class, "CircuitryCreativePower", CODEC);
        CarriedComponent.register(BLOCK, type);
        EnergyLookup.registerProvider((world, x, y, z, side) -> {
            CreativePower source = at(world, x, y, z);
            return source == null || side != null && !source.open(side) ? null : new Output(world, x, y, z, source, side);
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

    /** No stored charge. Every pull, including simulation through a retained port, checks the live block and world. */
    private record Output(World world, int x, int y, int z, CreativePower source, @Nullable Direction side) implements EnergyStorage {
        @Override public boolean canInsert() { return false; }
        @Override public long insert(long amount, boolean simulate) { return 0; }
        @Override public long getAmount() { return 0; }
        @Override public long getCapacity() { return 0; }

        @Override
        public boolean canExtract() {
            return (side == null ? source.closed != ALL_SIDES : source.open(side))
                && at(world, x, y, z) == source && enabled(world);
        }

        @Override
        public long extract(long amount, boolean simulate) {
            return amount > 0 && canExtract() ? amount : 0;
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
            if (active && source.closed != ALL_SIDES) {
                source.supply(world, x, y, z);
            }
        }
    }

    /** Each consumer or cable sets its own intake limit. Offer once per multi-block controller. */
    private void supply(World world, int x, int y, int z) {
        var served = new LongOpenHashSet(Direction.ALL.length);
        for (Direction side : Direction.ALL) {
            if (!open(side)) {
                continue;
            }
            int nx = x + side.dx, ny = y + side.dy, nz = z + side.dz;
            EnergyStorage target = EnergyLookup.find(world, nx, ny, nz, side.opposite());
            if (target != null && target.canInsert() && served.add(Blocks.base(world, nx, ny, nz))) {
                target.insert(Long.MAX_VALUE, false);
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
        SideMode mode = hit == null ? null : adjust(world, block.x, block.y, block.z, hit);
        if (mode == null) {
            return false;
        }
        ref.sendMessage(Message.translation(mode == SideMode.EXPORT ? "infinite.wrench.export" : "infinite.wrench.off"));
        return true;
    }

    /** A cable can also turn a neighbouring output back on after its arm has retracted. */
    @Nullable
    public static SideMode adjust(World world, int x, int y, int z, BlockHit hit) {
        Direction side = hit.face();
        if (EnergyCable.of(Blocks.type(world, x, y, z)) != null) {
            Direction end = WrenchInteraction.nearestEnd(hit, d -> at(world, x + d.dx, y + d.dy, z + d.dz) != null
                || BlockSides.canSet(world, x + d.dx, y + d.dy, z + d.dz));
            if (end == null) {
                return null;
            }
            return toggle(world, x + end.dx, y + end.dy, z + end.dz, end.opposite());
        }
        return toggle(world, x, y, z, side);
    }

    @Nullable
    private static SideMode toggle(World world, int x, int y, int z, Direction side) {
        CreativePower source = at(world, x, y, z);
        if (source == null) {
            return null;
        }
        source.closed ^= EnergyCable.bit(side);
        BlockEntities.markChanged(world, x, y, z);
        EnergyNetworks.of(world).refresh(x, y, z);
        return source.open(side) ? SideMode.EXPORT : SideMode.OFF;
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        CreativePower source = at(world, x, y, z);
        if (source == null) {
            return;
        }
        lines.add(enabled(world) ? "Unlimited creative power" : "Paused · All players must be in Creative");
        StringJoiner sides = new StringJoiner(", ");
        for (Direction side : Direction.ALL) {
            if (source.open(side)) {
                sides.add(side.name());
            }
        }
        lines.add(source.closed == 0 ? "Exports on every side" : source.closed == ALL_SIDES ? "All outputs off" : "Exports on " + sides);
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
        return copy;
    }
}
