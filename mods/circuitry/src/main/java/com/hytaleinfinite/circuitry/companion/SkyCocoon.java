package com.hytaleinfinite.circuitry.companion;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.spawning.SpawnTestResult;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.FieldContacts;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The shell is the paid input. It can hatch once after twenty loaded minutes beside water. */
public final class SkyCocoon implements Component<ChunkStore> {
    public static final String ID = "Circuitry_Sky_Cocoon";
    public static final int SECONDS = 1_200;
    public static final BuilderCodec<SkyCocoon> CODEC = BuilderCodec.builder(SkyCocoon.class, SkyCocoon::new)
        .append(new KeyedCodec<>("Keeper", Codec.UUID_STRING), (c, v) -> c.keeper = v, c -> c.keeper).add()
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (c, v) -> c.world = v, c -> c.world).add()
        .append(new KeyedCodec<>("Site", Codec.LONG), (c, v) -> c.site = v, c -> c.site).add()
        .append(new KeyedCodec<>("Seconds", Codec.INTEGER), (c, v) -> c.seconds = Math.clamp(v, 0, SECONDS), c -> c.seconds).add()
        .append(new KeyedCodec<>("Spent", Codec.BOOLEAN), (c, v) -> c.spent = v, c -> c.spent).add()
        .afterDecode(c -> { if (c.keeper == null || c.world == null) c.seconds = 0; }).build();
    private static ComponentType<ChunkStore, SkyCocoon> type;
    private UUID keeper, world;
    private long site;
    private int seconds;
    private boolean spent, busy;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(SkyCocoon.class, "CircuitrySkyCocoon", CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryCocoonUse", Use.class, Use.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryBlossomUse", GildedBlossom.class, GildedBlossom.CODEC);
        Growth.setup(plugin);
        Inspector.register((w, x, y, z, lines) -> {
            var nest = at(w, x, y, z);
            if (nest != null) lines.add(nest.status(w, x, y, z));
        });
    }

    public static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Placement());
        Growth.start(plugin);
        var tracker = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(w -> {
            int rate = Math.max(1, w.getTps());
            for (long pos : tracker.positions(w)) {
                if ((w.getTick() + Long.hashCode(pos)) % rate != 0) continue;
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var nest = at(w, x, y, z);
                if (nest == null || nest.busy || nest.spent || !nest.here(w, x, y, z)) continue;
                var section = Blocks.sectionRef(w, x, y, z);
                if (section == null || section.getStore().getComponent(section, ChunkStore.REGISTRY.getNonTickingComponentType()) != null) continue;
                nest.tick(w, x, y, z);
            }
        });
    }

    @Nullable public static SkyCocoon at(World w, int x, int y, int z) {
        return BlockEntities.get(type, w, x, y, z);
    }

    public int seconds() { return seconds; }

    private boolean here(World w, int x, int y, int z) {
        return keeper != null && w.getWorldConfig().getUuid().equals(world) && site == BlockPos.pack(x, y, z);
    }

    private static boolean wet(World w, int x, int y, int z) {
        for (var side : Direction.values()) {
            if ("Water".equals(WorldLiquids.liquid(Fluids.fluid(w, x + side.dx, y + side.dy, z + side.dz)))) return true;
        }
        return false;
    }

    private String status(World w, int x, int y, int z) {
        if (spent) return "Empty shell";
        if (!here(w, x, y, z)) return "Press F to tend the Sky Cocoon";
        if (!wet(w, x, y, z)) return "Drying · place water against one side · " + seconds + " s";
        if (seconds == SECONDS) return "Ready · keeper in this world, spawning enabled and clear air above";
        return "Soaking · " + (SECONDS - seconds) + " s left";
    }

    private static boolean near(World w, PlayerRef player, int x, int y, int z) {
        var ref = ChargeStations.live(w, player);
        var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    /** Also gives an automatically placed, unclaimed shell its keeper. */
    public static boolean tend(World w, PlayerRef player, int x, int y, int z) {
        if (!w.isInThread() || !near(w, player, x, y, z)) return false;
        var nest = at(w, x, y, z);
        var block = Blocks.type(w, x, y, z);
        if (nest == null || nest.spent || nest.busy || block == null || !ID.equals(Blocks.withoutState(block).getId())
                || nest.here(w, x, y, z) && !player.getUuid().equals(nest.keeper)) return false;
        nest.busy = true;
        try {
            if (MachinePermissions.check(new MachinePermissions.Contact(w, player.getUuid(), x, y, z, Direction.DOWN,
                    MachinePermissions.Kind.USE, ID, block, ItemStack.EMPTY, ID)) == MachinePermissions.Decision.DENY
                    || at(w, x, y, z) != nest || Blocks.type(w, x, y, z) != block || !near(w, player, x, y, z)) return false;
            if (!nest.here(w, x, y, z)) {
                nest.keeper = player.getUuid();
                nest.world = w.getWorldConfig().getUuid();
                nest.site = BlockPos.pack(x, y, z);
                nest.seconds = 0;
                BlockEntities.markChanged(w, x, y, z);
            }
            return true;
        } finally {
            nest.busy = false;
        }
    }

    private void tick(World w, int x, int y, int z) {
        int previous = seconds;
        seconds = wet(w, x, y, z) ? Math.min(SECONDS, seconds + 1) : Math.max(0, seconds - 1);
        int phase = seconds / (SECONDS / 4);
        String state = phase == 0 ? Blocks.DEFAULT_STATE : "Stage" + phase;
        if (!state.equals(Blocks.state(w, x, y, z))) Blocks.setState(w, x, y, z, state);
        if (previous != seconds) BlockEntities.markChanged(w, x, y, z);
        if (seconds != SECONDS || !w.getWorldConfig().isSpawningNPC() || w.getWorldConfig().isAllNPCFrozen()) return;
        for (var player : w.getPlayerRefs()) if (keeper.equals(player.getUuid())) {
            busy = true;
            try { hatch(w, player, x, y, z); } finally { busy = false; }
            return;
        }
    }

    private void hatch(World w, PlayerRef player, int x, int y, int z) {
        var actor = ChargeStations.live(w, player);
        var block = Blocks.type(w, x, y, z);
        var npc = NPCPlugin.get();
        if (actor == null || block == null || !ID.equals(Blocks.withoutState(block).getId())
                || npc == null || !npc.hasRoleName(Growth.BIRD)) return;
        var feet = new Vector3d(x + .5, y + 1.01, z + .5);
        if (!Growth.clear(w, feet, null, keeper, ID, true, false)) return;
        var token = new ItemStack(ID);
        if (MachinePermissions.check(new MachinePermissions.Contact(w, keeper, x, y, z, Direction.DOWN,
                MachinePermissions.Kind.BREAK, ID, block, token, Growth.BIRD)) == MachinePermissions.Decision.DENY
                || !actor.equals(ChargeStations.live(w, player)) || at(w, x, y, z) != this) return;
        var pos = new Vector3i(x, y, z);
        var event = new BreakBlockEvent(w.getChunkStore(), token, new Vector3i(pos), block);
        BlockBreaks.consult(actor, event);
        var section = Blocks.sectionRef(w, x, y, z);
        if (event.isCancelled() || event.getChunkGrid() != w.getChunkStore() || event.getBlockType() != block
                || !pos.equals(event.getTargetBlock()) || !token.equals(event.getItemInHand()) || section == null
                || !actor.equals(ChargeStations.live(w, player)) || at(w, x, y, z) != this || Blocks.type(w, x, y, z) != block
                || !w.getWorldConfig().isSpawningNPC() || w.getWorldConfig().isAllNPCFrozen() || !wet(w, x, y, z)
                || !Growth.clear(w, feet, null, keeper, ID, false, false)) return;
        var store = w.getEntityStore().getStore();
        var child = new AtomicReference<Ref<EntityStore>>();
        boolean removed = false;
        spent = true;
        try {
            var result = npc.spawnNPCWithSpaceValidation(store, Growth.BIRD, null, feet, new Rotation3f(),
                (body, ref, entities) -> {
                    child.set(ref);
                    Growth.hatch(ref, keeper);
                });
            var bird = child.get();
            if (result != SpawnTestResult.TEST_OK || bird == null || !bird.isValid() || Growth.of(bird) == null
                    || at(w, x, y, z) != this || Blocks.type(w, x, y, z) != block || !section.isValid()
                    || !wet(w, x, y, z) || !w.getWorldConfig().isSpawningNPC() || w.getWorldConfig().isAllNPCFrozen()) return;
            removed = BlockOperations.setBlock(w.getChunkStore(), section, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK);
        } finally {
            if (!removed) {
                var bird = child.get();
                if (bird != null && bird.isValid()) store.removeEntity(bird, RemoveReason.REMOVE);
                spent = false;
            }
        }
    }

    private static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commands, @Nonnull PlaceBlockEvent event) {
            var held = event.getItemInHand();
            if (event.isCancelled() || FieldContacts.placing(event) || ItemStack.isEmpty(held) || !ID.equals(held.getItemId())
                    || !event.getChunkGrid().isMainChunkGrid() || event.getTargetBlock() == null) return;
            var player = chunk.getComponent(i, PlayerRef.getComponentType());
            var pos = new Vector3i(event.getTargetBlock());
            var w = store.getExternalData().getWorld();
            w.execute(() -> {
                if (player != null && !event.isCancelled() && pos.equals(event.getTargetBlock()) && event.getChunkGrid() == w.getChunkStore())
                    tend(w, player, pos.x, pos.y, pos.z);
            });
        }
    }

    public static final class Use extends BlockInteraction {
        public static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Start incubation beside water or check remaining time.").build();
        @Override protected boolean interact(@Nonnull World w, @Nonnull CommandBuffer<EntityStore> commands,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i pos) {
            var player = commands.getComponent(context.getEntity(), PlayerRef.getComponentType());
            if (player == null || !tend(w, player, pos.x, pos.y, pos.z)) return false;
            var nest = at(w, pos.x, pos.y, pos.z);
            if (nest != null) player.sendMessage(Message.raw(nest.status(w, pos.x, pos.y, pos.z)));
            return true;
        }
    }

    @Override public SkyCocoon clone() {
        var copy = new SkyCocoon();
        copy.keeper = keeper;
        copy.world = world;
        copy.site = site;
        copy.seconds = seconds;
        copy.spent = spent;
        return copy;
    }
}
