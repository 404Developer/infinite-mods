package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.machine.PlacedBlockTracker;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One shared growth meter. A seed has no cable port and can never deliver its stored light as power. */
public final class PrismSeed implements Component<ChunkStore> {
    private static final int STAGE = 16_384;
    private static final int FLAGS = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
        | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER;
    private static final Direction[] FACES = {Direction.UP, Direction.NORTH, Direction.SOUTH,
        Direction.EAST, Direction.WEST, Direction.DOWN};
    private static final BuilderCodec<PrismSeed> CODEC = BuilderCodec.builder(PrismSeed.class, PrismSeed::new)
        .documentation("A substrate for purple crystals.")
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (s, v) -> s.builder = v, s -> s.builder)
        .documentation("Identity for passive growth. Unbound seeds need a beam.").add()
        .append(new KeyedCodec<>("Light", Codec.INTEGER), (s, v) -> s.light = Math.clamp(v, 0, STAGE - 1), s -> s.light)
        .documentation("Work toward the next crystal stage.").add()
        .build();
    private static ComponentType<ChunkStore, PrismSeed> type;
    private UUID builder;
    private int light;
    private boolean growing;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(PrismSeed.class, "CircuitryPrismSeed", CODEC);
        SignalReadings.register(BeamMaterials.SEED, (world, x, y, z, kind) -> {
            var seed = kind == SignalReadings.Kind.PROGRESS ? BlockEntities.get(type, world, x, y, z) : null;
            return seed == null ? null : new SignalReadings.Reading(kind, seed.light, STAGE);
        });
        Inspector.register((world, x, y, z, lines) -> {
            var seed = BlockEntities.get(type, world, x, y, z);
            if (seed == null) return;
            lines.add("Crystal growth · " + (100 * seed.light / STAGE) + "% · "
                + (seed.builder == null ? "Needs a beam" : "Passive or beam"));
            lines.add("Keep a face clear and dry · harvest large purple crystals");
        });
    }

    static void start(JavaPlugin plugin) {
        var tracker = new PlacedBlockTracker<>(type, Set.of(BeamMaterials.SEED)) {
            @Override protected void installed(PrismSeed seed, ItemStack stack, UUID builder) {
                seed.builder = builder;
            }
        };
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> {
            int interval = 8 * Math.max(1, world.getTps());
            for (long pos : tracker.positions(world)) {
                // Distribute passive work across ticks. Never accumulate catch-up work while unloaded.
                if (Math.floorMod(world.getTick() + Long.hashCode(pos), interval) != 0) continue;
                var seed = at(world, pos);
                if (seed != null && seed.builder != null) {
                    seed.advance(world, pos, pos, seed.builder, STAGE / 16, BeamMaterials.SEED, () -> true);
                }
            }
        });
    }

    @Nullable
    static PrismSeed at(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return type == null || !BeamMaterials.seed(Blocks.type(world, x, y, z))
            ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Override public PrismSeed clone() {
        var copy = new PrismSeed();
        copy.builder = builder;
        copy.light = light;
        return copy;
    }

    long advance(World world, long source, long pos, UUID owner, long offer, String action, BooleanSupplier valid) {
        return advance(world, source, pos, owner, offer, action, valid, null);
    }

    long advance(World world, long source, long pos, UUID owner, long offer, String action,
                 BooleanSupplier valid, @Nullable MiningMachine payer) {
        if (growing || offer <= 0 || owner == null || !world.isInThread()) return 0;
        growing = true;
        try {
            int increment = (int) Math.min(STAGE - light, offer);
            var contact = new Contact(world, pos, owner, action);
            if (!contact.permitsSeed()) return 0;
            // Prefer an exposed face away from the emitter. A mature crystal intercepts the beam.
            var near = incident(source, pos);
            Growth growth = null;
            for (var face : FACES) {
                if (face != near && (growth = contact.inspect(face)) != null) break;
            }
            if (growth == null && near != null) growth = contact.inspect(near);
            if (growth == null || !valid.getAsBoolean()) return 0;
            if (light + increment == STAGE && !approve(contact, growth, valid)) return 0;
            // The final claim can change either end. Re-read the site without calling any more policies.
            if (at(world, pos) != this || !growth.equals(contact.survey(growth.face))) return 0;
            var step = growth;
            return payer == null ? apply(contact, step, increment) : payer.pulse(increment, () -> apply(contact, step, increment));
        } finally {
            growing = false;
        }
    }

    @Nullable
    private static Direction incident(long source, long pos) {
        Direction near = null;
        int best = 0;
        for (var face : FACES) {
            int projection = (BlockPos.x(source) - BlockPos.x(pos)) * face.dx
                + (BlockPos.y(source) - BlockPos.y(pos)) * face.dy + (BlockPos.z(source) - BlockPos.z(pos)) * face.dz;
            if (projection > best) {
                best = projection;
                near = face;
            }
        }
        return near;
    }

    private record Growth(long pos, Direction face, Ref<ChunkStore> ref, short revision,
                          BlockType old, RotationTuple turn, String next) {
        boolean approved(World world, PlayerRef actor, String action) {
            var ref = actor.getReference();
            var store = world.getEntityStore().getStore();
            if (ref == null || !ref.isValid() || ref.getStore() != store) return false;
            var grid = world.getChunkStore();
            var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (old != BlockType.EMPTY) {
                var tool = new ItemStack(action);
                var remove = new BreakBlockEvent(grid, tool, new Vector3i(at), old);
                if (!QuarryGround.checkBreak(world, pos, () -> {
                    com.hytaleinfinite.api.world.BlockBreaks.consult(ref, remove);
                    return !remove.isCancelled() && remove.getChunkGrid() == grid && at.equals(remove.getTargetBlock())
                        && remove.getBlockType() == old && tool.equals(remove.getItemInHand());
                }) || !ref.isValid() || ref != actor.getReference()) return false;
            }
            var hand = new ItemStack(next);
            var place = new PlaceBlockEvent(grid, hand, new Vector3i(at), turn);
            store.invoke(ref, place);
            return ref.isValid() && ref == actor.getReference() && !place.isCancelled() && grid == place.getChunkGrid()
                && at.equals(place.getTargetBlock()) && turn.equals(place.getRotation()) && hand.equals(place.getItemInHand());
        }
    }

    private boolean approve(Contact contact, Growth growth, BooleanSupplier valid) {
        var world = contact.world;
        return MachineActor.consult(world, contact.owner, "Prism Seed", actor -> growth.approved(world, actor, contact.action))
            && at(world, contact.seed) == this && contact.permitsSeed()
            && growth.equals(contact.inspect(growth.face)) && valid.getAsBoolean();
    }

    private int apply(Contact contact, Growth growth, int increment) {
        if (light + increment == STAGE) {
            if (!grow(contact.world, growth)) return 0;
            light = 0;
        } else {
            light += increment;
        }
        long pos = contact.seed;
        BlockEntities.markChanged(contact.world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return increment;
    }

    private static boolean grow(World world, Growth growth) {
        int id = BlockType.getAssetMap().getIndex(growth.next);
        var block = BlockType.getAssetMap().getAsset(id);
        long pos = growth.pos;
        if (block == null || block.isUnknown() || !growth.next.equals(block.getId())) return false;
        if (!BlockOperations.setBlock(world.getChunkStore(), growth.ref, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
                id, block, growth.turn.index(), FillerBlockUtil.NO_FILLER, FLAGS)) return false;
        QuarryGround.protect(world, pos);
        return true;
    }

    private record Contact(World world, long seed, UUID owner, String action) {
        boolean permitsSeed() {
            var block = Blocks.type(world, BlockPos.x(seed), BlockPos.y(seed), BlockPos.z(seed));
            return BeamMaterials.seed(block) && world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                && allows(seed, Direction.UP, Kind.USE, block, BeamMaterials.SEED);
        }

        boolean allows(long pos, Direction face, Kind kind, BlockType target, String product) {
            if (!MachinePermissions.registered()) return true;
            var hand = new ItemStack(kind == Kind.PLACE ? product : action);
            var check = new MachinePermissions.Contact(world, owner, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos),
                face, kind, action, target, hand, product);
            return MachinePermissions.check(check) != MachinePermissions.Decision.DENY;
        }

        @Nullable Growth inspect(Direction face) {
            var growth = survey(face);
            if (growth == null || growth.old != BlockType.EMPTY && !allows(growth.pos, face, Kind.BREAK, growth.old, growth.next)
                    || !allows(growth.pos, face, Kind.PLACE, growth.old, growth.next)) return null;
            return growth;
        }

        @Nullable Growth survey(Direction face) {
            long pos = BlockPos.offset(seed, face);
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (y < 1 || y >= ChunkUtil.HEIGHT) return null;
            var ref = Blocks.sectionRef(world, x, y, z);
            if (ref == null) return null;
            var store = ref.getStore();
            var section = store.getComponent(ref, BlockSection.getComponentType());
            int index = ChunkUtil.indexBlock(x, y, z);
            if (section == null || section.getFiller(index) != FillerBlockUtil.NO_FILLER) return null;
            var old = BlockType.getAssetMap().getAsset(section.get(index));
            String next = old == BlockType.EMPTY ? BeamMaterials.SMALL
                : old == null ? null : switch (old.getId()) {
                    case BeamMaterials.SMALL -> BeamMaterials.MEDIUM;
                    case BeamMaterials.MEDIUM -> BeamMaterials.LARGE;
                    default -> null;
                };
            if (next == null || old.isUnknown() || Fluids.level(world, x, y, z) != 0
                    || BlockMotion.occupied(world, pos) || Assemblies.parts(world, pos).length != 0) return null;
            var data = store.getComponent(ref, BlockComponentSection.getComponentType());
            if (data != null && data.hasBlockComponents(index) || BlockModule.getBlockEntity(world, x, y, z) != null) return null;
            RotationTuple turn = RotationTuple.get(Blocks.rotationFacing(face));
            if (old != BlockType.EMPTY) {
                turn = section.getRotation(x, y, z);
                var rules = world.getGameplayConfig().getWorldConfig();
                if (Direction.UP.toWorld(turn) != face || !rules.isBlockGatheringAllowed()
                        || !rules.isBlockBreakingAllowed(old)) return null;
            }
            return new Growth(pos, face, ref, section.getLocalChangeCounter(), old, turn, next);
        }
    }
}
