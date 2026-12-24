package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The settled input selects a shared block state. The client animates the warning lens. */
public final class IndustrialLights {
    public static final String PANEL = "Circuitry_Industrial_Light";
    public static final String HANGING = "Circuitry_Hanging_Light";
    public static final String WARNING = "Circuitry_Warning_Beacon";
    public static final String STATUS = "Circuitry_Status_Beacon";

    private IndustrialLights() {}

    public static final class Lamp implements Component<ChunkStore> {
        @Override
        public Lamp clone() { return new Lamp(); }
    }

    public static Query<ChunkStore> setup(JavaPlugin plugin) {
        var type = plugin.getChunkStoreRegistry().registerComponent(Lamp.class, "CircuitryLight",
            BuilderCodec.builder(Lamp.class, Lamp::new).build());
        var fixtures = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
        plugin.getChunkStoreRegistry().registerSystem(new ResetUnwired(fixtures));
        for (String id : List.of(PANEL, WARNING, STATUS, HANGING)) {
            SignalInputs.register(id, (world, x, y, z, before, after) ->
                Blocks.setState(world, x, y, z, state(id, after)));
        }
        Inspector.register(IndustrialLights::inspect);
        return fixtures;
    }

    public static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Placement());
    }

    private static boolean light(@Nullable String id) {
        return PANEL.equals(id) || WARNING.equals(id) || STATUS.equals(id) || HANGING.equals(id);
    }

    /** Wall strips stand upright. On a horizontal mount the strip follows the player's view. */
    public static RotationTuple rotation(Direction support, double x, double z) {
        if (support.dy != 0) {
            Direction along = Math.abs(x) > Math.abs(z) ? Direction.EAST : Direction.SOUTH;
            for (var rotation : RotationTuple.VALUES) {
                if (Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == support.opposite()
                        && Direction.of(Blocks.rotate(rotation, 0, 0, 1)) == along) {
                    return rotation;
                }
            }
        }
        return ModulePlacement.rotation(support);
    }

    private static String state(String id, int level) {
        if (level <= 0) {
            return Blocks.DEFAULT_STATE;
        }
        return switch (id) {
            case PANEL, HANGING -> "White";
            case WARNING -> "Flashing";
            case STATUS -> level <= 5 ? "Red" : level <= 10 ? "Amber" : "Green";
            default -> Blocks.DEFAULT_STATE;
        };
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (base == null || !light(base.getId())) {
            return;
        }
        String id = base.getId();
        int level = SignalInputs.level(world, x, y, z);
        String mode = level == 0 ? "Off" : WARNING.equals(id) ? "Flashing amber" : state(id, level);
        lines.add("Light · " + mode);
        if (STATUS.equals(id)) {
            lines.add("1–5 red · 6–10 amber · 11–15 green");
        }
        if (!SignalInputs.hasDriver()) {
            lines.add("No signal provider installed");
        }
    }

    /** A world reopened without a wiring mod must not retain an old lit state indefinitely. */
    private static final class ResetUnwired extends RefSystem<ChunkStore> {
        private final Query<ChunkStore> query;

        ResetUnwired(Query<ChunkStore> query) { this.query = query; }

        @Nonnull
        @Override
        public Query<ChunkStore> getQuery() { return query; }

        @Override
        public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                                  @Nonnull CommandBuffer<ChunkStore> buffer) {
            if (SignalInputs.hasDriver()) {
                return; // A live driver delivers the settled input upon first loading this block.
            }
            var pos = BlockEntities.position(ref, buffer);
            if (pos == null) {
                return;
            }
            World world = buffer.getExternalData().getWorld();
            world.execute(() -> {
                var base = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
                if (base != null && light(base.getId()) && !SignalInputs.hasDriver()) {
                    Blocks.setState(world, pos.x, pos.y, pos.z, Blocks.DEFAULT_STATE);
                }
            });
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                                   @Nonnull CommandBuffer<ChunkStore> buffer) {}
    }

    /** A fixture's local +Y points away from the clicked face, keeping wall strips upright. */
    private static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) {
                return;
            }
            var item = event.getItemInHand();
            var target = event.getTargetBlock();
            if (target == null || item == null || !light(item.getBlockKey()) && !HangarDoors.ID.equals(item.getBlockKey())) {
                return;
            }
            World world = store.getExternalData().getWorld();
            if (FieldContacts.placing(event)) return;
            var hit = KineticPlacement.clicked(world, buffer, chunk.getReferenceTo(index), target);
            Direction support = hit == null ? null : Direction.of(hit.x - target.x, hit.y - target.y, hit.z - target.z);
            if (support != null) {
                var head = chunk.getComponent(index, HeadRotation.getComponentType());
                var look = head == null ? null : head.getDirection();
                event.setRotation(look == null ? ModulePlacement.rotation(support)
                    : HangarDoors.ID.equals(item.getBlockKey()) ? HangarDoors.rotation(support, look.x(), look.y(), look.z())
                    : rotation(support, look.x(), look.z()));
            }
        }
    }
}
