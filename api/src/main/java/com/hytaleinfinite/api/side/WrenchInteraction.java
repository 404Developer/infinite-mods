package com.hytaleinfinite.api.side;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * "Infinite_Wrench": sets what the side of a block that a player uses it on does (see
 * {@link BlockSides}): import, export, both or nothing, each in turn. Used on a cable, it sets the
 * side of the block that the cable runs to.
 */
public final class WrenchInteraction extends BlockInteraction {
    public static final String ID = "Infinite_Wrench";

    public static final BuilderCodec<WrenchInteraction> CODEC = BuilderCodec
        .builder(WrenchInteraction.class, WrenchInteraction::new, SimpleBlockInteraction.CODEC)
        .append(new KeyedCodec<>("Turn", Codec.BOOLEAN), (i, v) -> i.turn = v, i -> i.turn)
        .documentation("Use the physical turn or pickup action independently from machine settings.").add()
        .append(new KeyedCodec<>("Menu", Codec.BOOLEAN), (i, v) -> i.menu = v, i -> i.menu)
        .documentation("Open the direction selector for supported parts.").add()
        .documentation("Turns a machine or sets what the selected side of a block does.")
        .build();

    /** Something more that a wrench does, to a mod's own blocks. */
    @FunctionalInterface
    public interface Use {
        /** A player uses a wrench on a block. Returns whether anything came of it: not if it's none of this one's. */
        boolean use(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> player, @Nonnull Vector3i block);
    }

    /** What it tells the player, in infinite.lang. */
    private static final String MESSAGES = "infinite.wrench.";
    private static final List<Use> USES = new CopyOnWriteArrayList<>();
    private static final List<Use> TURNS = new CopyOnWriteArrayList<>();
    private static final ConcurrentHashMap<String, Part> PARTS = new ConcurrentHashMap<>();
    private static final List<Use> MENUS = new CopyOnWriteArrayList<>();
    private boolean turn;
    private boolean menu;

    /** A single-cell fitting that drops its base item. Cargo requires a removal observer. The
     * physical action still checks occupancy, attachments, item recovery and player events.
     * A custom turn must preserve the mounting face. Return null for pickup only. */
    public interface Part {
        @Nullable RotationTuple turn(BlockType type, RotationTuple before);
        void changed(World world, long pos);
        /** Pickup routes removal drops to a player. Other edits must leave occupied parts alone. */
        default boolean canRemove(World world, long pos, boolean pickup) { return true; }
    }

    public static void registerPart(@Nonnull String id, @Nonnull Part part) {
        PARTS.put(id, part);
        Registrations.undo(() -> PARTS.remove(id, part));
    }

    @Nullable
    public static Part part(String id) {
        return id == null ? null : PARTS.get(id);
    }

    public static void registerMenu(@Nonnull Use use) {
        Registrations.add(MENUS, use);
    }

    public static void registerTurn(@Nonnull Use use) {
        Registrations.add(TURNS, use);
    }

    public static void register(@Nonnull Use use) {
        Registrations.add(USES, use);
    }

    @Override
    public boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        Ref<EntityStore> entity = context.getEntity();
        PlayerRef player = entity == null ? null : commandBuffer.getComponent(entity, PlayerRef.getComponentType());
        BlockHit hit = player == null ? null : BlockHit.of(world, commandBuffer, entity, block);
        if (hit == null) {
            return false;
        }
        for (Use use : menu ? MENUS : turn ? TURNS : USES) {
            if (use.use(world, commandBuffer, entity, block)) {
                return true;
            }
        }
        if (turn || menu) return false;
        SideMode mode = use(world, block.x, block.y, block.z, hit);
        if (mode != null) {
            player.sendMessage(Message.translation(MESSAGES + switch (mode) {
                case IMPORT -> "import";
                case EXPORT -> "export";
                case BOTH -> "both";
                case OFF -> "off";
            }));
            return true;
        }
        if (EnergyCable.of(Blocks.type(world, block.x, block.y, block.z)) != null) {
            player.sendMessage(Message.translation(MESSAGES + "nothing"));
        }
        return false;
    }

    /** Uses a wrench on a block; returns what the side it set does now, or null if there's none to set. */
    @Nullable
    public static SideMode use(@Nonnull World world, int x, int y, int z, @Nonnull BlockHit hit) {
        if (BlockSides.canSet(world, x, y, z)) {
            return BlockSides.nextEnergy(world, x, y, z, hit.face());
        }
        if (EnergyCable.of(Blocks.type(world, x, y, z)) == null) {
            return null;
        }
        Direction end = nearestEnd(hit, d -> BlockSides.canSet(world, x + d.dx, y + d.dy, z + d.dz, d.opposite()));
        return end == null ? null : BlockSides.nextEnergy(world, x + end.dx, y + end.dy, z + end.dz, end.opposite());
    }

    /** Pick the end nearest the click. Include compatible neighbours even when their arm is retracted. */
    @Nullable
    public static Direction nearestEnd(@Nonnull BlockHit hit, @Nonnull Predicate<Direction> available) {
        Direction end = null;
        double most = -Double.MAX_VALUE;
        for (Direction d : Direction.ALL) {
            double toward = hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz;
            if ((toward > most || toward == most && d == hit.face()) && available.test(d)) {
                most = toward;
                end = d;
            }
        }
        return end;
    }
}
