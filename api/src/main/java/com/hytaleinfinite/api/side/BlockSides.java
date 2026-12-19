package com.hytaleinfinite.api.side;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.codec.codecs.map.EnumMapCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "InfiniteSides": lets players set what each side of a block does with energy: take it in, give it
 * out, both, or neither. They do it with a wrench (see {@link WrenchInteraction}), or on the block's
 * screen if it has one. A block lists what its sides do to begin with; one it leaves out is off:
 *
 * <pre>{@code
 * "InfiniteSides": {
 *   "Energy": { "Down": "Import", "North": "Import", "South": "Import", "West": "Import", "East": "Import", "Up": "Export" }
 * }
 * }</pre>
 *
 * <p>Those are its model's own sides, which turn with it. The methods here take the world's. A
 * block that lists none lets energy through every side, as it pleases.
 *
 * <p>{@link EnergyLookup} keeps every block to its sides, so a block needs nothing more than this.
 * Call on the world's thread.
 */
public final class BlockSides implements Component<ChunkStore> {
    public static final String ID = "InfiniteSides";

    private static final Codec<Map<Direction, SideMode>> MODES = new EnumMapCodec<>(
        Direction.class,
        EnumCodec.EnumStyle.CAMEL_CASE,
        new EnumCodec<>(SideMode.class, EnumCodec.EnumStyle.CAMEL_CASE),
        () -> new EnumMap<>(Direction.class),
        false
    );

    public static final BuilderCodec<BlockSides> CODEC = BuilderCodec.builder(BlockSides.class, BlockSides::new)
        .documentation("Lets players set what each side of a block takes in and gives out.")
        .append(new KeyedCodec<>("Energy", MODES), (s, v) -> s.energy = copy(v), s -> s.energy)
        .documentation("What each side of its model does with energy: Import, Export, Both or Off. A side that's left out is off.")
        .add()
        .build();

    private static ComponentType<ChunkStore, BlockSides> componentType;

    private EnumMap<Direction, SideMode> energy = new EnumMap<>(Direction.class);

    public BlockSides() {}

    /** From the API plugin's setup. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        componentType = plugin.getChunkStoreRegistry().registerComponent(BlockSides.class, ID, CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(WrenchRay.ID, WrenchRay.class, WrenchRay.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(WrenchInteraction.ID, WrenchInteraction.class, WrenchInteraction.CODEC);
        Inspector.register(BlockSides::inspect);
    }

    @Nonnull
    public static ComponentType<ChunkStore, BlockSides> getComponentType() {
        return componentType;
    }

    /** Whether players can set what the sides of a block do. */
    public static boolean canSet(@Nonnull World world, int x, int y, int z) {
        return owner(world, x, y, z) != null;
    }

    /** Checks a physical endpoint even when its cable arm has retracted. */
    public static boolean canSet(@Nonnull World world, int x, int y, int z, @Nonnull Direction side) {
        return canSet(world, x, y, z) && EnergyLookup.forWrench(world, x, y, z, side) != null;
    }

    @Nullable
    private static Vector3i owner(World world, int x, int y, int z) {
        if (componentType == null) return null;
        Vector3i host = EnergyLookup.sideHost(world, x, y, z);
        return host != null && Blocks.template(Blocks.type(world, host.x, host.y, host.z), componentType) != null
            ? host : null;
    }

    /**
     * What a side of a block does with energy; null if players can't set its sides, and energy goes
     * through them as the block pleases.
     */
    @Nullable
    public static SideMode energy(@Nonnull World world, int x, int y, int z, @Nonnull Direction side) {
        Vector3i host = owner(world, x, y, z);
        if (host == null) {
            return null;
        }
        int bx = host.x, by = host.y, bz = host.z;
        BlockSides sides = BlockEntities.get(componentType, world, bx, by, bz);
        if (sides == null) {
            // Asleep, with no player near; or placed before its type had sides to set.
            sides = Blocks.template(Blocks.type(world, bx, by, bz), componentType);
        }
        return sides == null ? null : sides.energy(own(world, bx, by, bz, side));
    }

    /** Port mode in model coordinates, also usable on a detached machine. */
    public SideMode energy(Direction local) {
        return energy.getOrDefault(local, SideMode.OFF);
    }

    /**
     * Sets what a side of a block does with energy. Returns false if players can't set its sides.
     * Call it from a world tick, an interaction or {@code world.execute}, not from a block system: a
     * block placed before its type had sides to set is given them here.
     */
    public static boolean setEnergy(@Nonnull World world, int x, int y, int z, @Nonnull Direction side, @Nonnull SideMode mode) {
        Vector3i host = owner(world, x, y, z);
        if (host == null) {
            return false;
        }
        int bx = host.x, by = host.y, bz = host.z;
        BlockSides sides = BlockEntities.get(componentType, world, bx, by, bz);
        if (sides == null) {
            sides = add(world, bx, by, bz);
            if (sides == null) {
                return false;
            }
        }
        if (sides.energy.put(own(world, bx, by, bz, side), mode) != mode) {
            BlockEntities.markChanged(world, bx, by, bz);
            EnergyNetworks.of(world).refreshSides(bx, by, bz);
        }
        return true;
    }

    /**
     * Sets a side of a block to do the next thing it can with energy: import, then export, then
     * both, then nothing, and round again. One that never takes energy in, or never gives any out,
     * skips those it can't do. Returns what it does now, or null if players can't set its sides.
     */
    @Nullable
    public static SideMode nextEnergy(@Nonnull World world, int x, int y, int z, @Nonnull Direction side) {
        SideMode mode = energy(world, x, y, z, side);
        EnergyStorage storage = mode == null ? null : EnergyLookup.forWrench(world, x, y, z, side);
        if (mode == null || storage == null) {
            return null;
        }
        mode = mode.next(storage.canInsert(), storage.canExtract(), true);
        return setEnergy(world, x, y, z, side, mode) ? mode : null;
    }

    /** The side of a block's model that faces this way. */
    private static Direction own(World world, int x, int y, int z, Direction side) {
        RotationTuple rotation = Blocks.rotation(world, x, y, z);
        for (Direction own : Direction.ALL) {
            if (Direction.of(Blocks.rotate(rotation, own.dx, own.dy, own.dz)) == side) {
                return own;
            }
        }
        return side;
    }

    /** Gives a block placed before its type had sides to set what its type lists now. */
    @Nullable
    private static BlockSides add(World world, int x, int y, int z) {
        BlockSides template = Blocks.template(Blocks.type(world, x, y, z), componentType);
        Ref<ChunkStore> entity = BlockModule.getBlockEntity(world, x, y, z);
        if (template == null || entity == null || !entity.isValid()) {
            return null;
        }
        BlockSides sides = new BlockSides(template);
        world.getChunkStore().getStore().addComponent(entity, componentType, sides);
        return sides;
    }

    /** Tells the probe what each side does. */
    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        if (!canSet(world, x, y, z)) {
            return;
        }
        Map<SideMode, StringBuilder> sides = new EnumMap<>(SideMode.class);
        for (Direction side : Direction.ALL) {
            SideMode mode = energy(world, x, y, z, side);
            StringBuilder line = mode == null ? null : sides.computeIfAbsent(mode, m -> new StringBuilder());
            if (line != null) {
                line.append(line.isEmpty() ? "" : ", ").append(name(side));
            }
        }
        sides.forEach((mode, line) -> lines.add(name(mode) + ": " + (sides.size() == 1 ? "every side" : line)));
    }

    private static String name(SideMode mode) {
        return switch (mode) {
            case IMPORT -> "Import";
            case EXPORT -> "Export";
            case BOTH -> "In and out";
            case OFF -> "Off";
        };
    }

    private static String name(Direction side) {
        return switch (side) {
            case DOWN -> "bottom";
            case UP -> "top";
            case NORTH -> "north";
            case SOUTH -> "south";
            case WEST -> "west";
            case EAST -> "east";
        };
    }

    private BlockSides(BlockSides other) {
        energy = new EnumMap<>(other.energy);
    }

    private static EnumMap<Direction, SideMode> copy(Map<Direction, SideMode> modes) {
        EnumMap<Direction, SideMode> copy = new EnumMap<>(Direction.class);
        copy.putAll(modes);
        return copy;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new BlockSides(this);
    }
}
