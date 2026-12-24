package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/** A local signal source. Its first sample after loading always checks the actual occupants. */
public final class PressurePlate implements Component<ChunkStore> {
    public static final List<String> IDS = List.of("Enamel", "Graphite", "Hazard", "Marine", "Violet", "Jade")
        .stream().map(theme -> "Circuitry_" + theme + "_Pressure_Plate").toList();
    private static final SignalOutputs.Output OFF = new SignalOutputs.Output(0, null, 0, Direction.DOWN);
    private static final SignalOutputs.Output ON = new SignalOutputs.Output(SignalInputs.MAX, null, 0, Direction.DOWN);
    private static ComponentType<ChunkStore, PressurePlate> type;

    private long sampled = -1;
    private double remaining;

    public static void setup(JavaPlugin plugin) {
        var codec = BuilderCodec.builder(PressurePlate.class, PressurePlate::new)
            .documentation("A floor switch operated by players and creatures.").build();
        type = plugin.getChunkStoreRegistry().registerComponent(PressurePlate.class, "CircuitryPressurePlate", codec);
        plugin.getEntityStoreRegistry().registerSystem(new Placement());
        for (String id : IDS) {
            SignalOutputs.register(id, PressurePlate::sample);
            BlockMotion.registerFloorFitting(id, (world, pos) -> {
                var plate = BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                return plate == null || plate.remaining > 0 ? null : CarriedComponent.capture(world, pos, type, null);
            });
        }
        Inspector.register((world, x, y, z, lines) -> {
            var plate = BlockEntities.get(type, world, x, y, z);
            if (plate != null) lines.add(plate.remaining > 0 ? "Pressed · signal 15" : "Step here to send a signal");
        });
    }

    private static boolean supported(World world, int x, int y, int z, BlockType plate) {
        return BlockMotion.canStand(world, BlockPos.pack(x, y, z), plate, RotationTuple.NONE);
    }

    private static SignalOutputs.Output sample(World world, int x, int y, int z) {
        var section = Blocks.sectionRef(world, x, y, z);
        var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
        if (section == null || !section.isValid() || section.getStore().getComponent(section, sleeping) != null) return OFF;
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        if (ref == null || !ref.isValid() || ref.getStore().getComponent(ref, sleeping) != null) return OFF;
        var plate = ref.getStore().getComponent(ref, type);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (plate == null || block == null || !IDS.contains(block.getId()) || !supported(world, x, y, z, block)) return OFF;
        long tick = world.getTick();
        if (plate.sampled >= 0) plate.remaining -= Math.max(0, tick - plate.sampled) / (double) Math.max(1, world.getTps());
        plate.sampled = tick;
        if (plate.remaining > 1e-9) return ON;
        // Trigger immediately, then check once per second while depressed. Never sample dropped stacks.
        boolean down = !Creatures.touching(world, new Vector3d(x + .0625, y, z + .0625),
            new Vector3d(x + .9375, y + .25, z + .9375)).isEmpty();
        plate.remaining = down ? 1 : 0;
        String state = down ? "Pressed" : Blocks.DEFAULT_STATE;
        if (!state.equals(Blocks.state(world, x, y, z))) Blocks.setState(world, x, y, z, state);
        return down ? ON : OFF;
    }

    /** Reject unsupported placement before charging a hand or machine. The model also declares
     * its full floor to native physics so later removal of the support releases the plate. */
    private static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }

        @Override @Nonnull public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var hand = event.getItemInHand();
            if (event.isCancelled() || ItemStack.isEmpty(hand) || !IDS.contains(hand.getItemId())) return;
            var world = store.getExternalData().getWorld();
            var p = event.getTargetBlock();
            var block = BlockType.getAssetMap().getAsset(hand.getItemId());
            if (p == null || event.getChunkGrid() != world.getChunkStore() || block == null
                    || Blocks.rotate(event.getRotation(), 0, 1, 0).y != 1 || !supported(world, p.x, p.y, p.z, block)) {
                event.setCancelled(true);
                if (p != null && event.getChunkGrid() == world.getChunkStore()) Blocks.resend(world, p.x, p.y, p.z);
            }
        }
    }

    @Override @Nonnull public PressurePlate clone() { return new PressurePlate(); }
}
