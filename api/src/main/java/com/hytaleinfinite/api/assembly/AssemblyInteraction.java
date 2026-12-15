package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockSoundEvent;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocksound.config.BlockSoundSet;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * "Infinite_Assembly": uses a machine that's built from parts (see {@link Assembly}), by itself or
 * by any part that's built into it. Once it's built that opens its screen. Until then it shows the
 * player where its parts go; and if they have one of those in hand, it puts that in.
 */
public final class AssemblyInteraction extends BlockInteraction {
    public static final String ID = "Infinite_Assembly";

    public static final BuilderCodec<AssemblyInteraction> CODEC = BuilderCodec
        .builder(AssemblyInteraction.class, AssemblyInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Opens the screen of a machine that's built from parts; or, until it's built, shows where its parts go, and puts in one that's held.")
        .build();

    /** What it tells the player, in infinite.lang. */
    private static final String MESSAGES = "infinite.assembly.";

    /** How far a player reaches from where they stand, to each side and up. */
    private static final double HALF_WIDTH = 0.3;
    private static final double HEIGHT = 1.8;

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        return use(world, commandBuffer, context, held, block);
    }

    /** Does what this interaction does. Returns whether anything came of it. */
    public static boolean use(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        Ref<EntityStore> entity = context.getEntity();
        PlayerRef player = entity == null ? null : commandBuffer.getComponent(entity, PlayerRef.getComponentType());
        long pos = Blocks.base(world, block.x, block.y, block.z);
        Vector3i machine = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        Assembly assembly = Assembly.of(Blocks.type(world, machine.x, machine.y, machine.z));
        if (player == null || assembly == null) {
            return false;
        }
        Assemblies assemblies = Assemblies.of(world);
        if (assemblies.isBuilt(machine.x, machine.y, machine.z)) {
            return Assemblies.isReady(world, machine.x, machine.y, machine.z)
                && BlockScreen.open(assembly.screen(), entity, commandBuffer.getStore(), world, machine);
        }
        assemblies.showTo(player, pos);
        List<Assemblies.Missing> missing = assemblies.missing(machine.x, machine.y, machine.z);
        String part = AssemblyOutlines.blockOf(held);
        List<Assemblies.Missing> fitting = missing.stream().filter(m -> m.accepts(part)).toList();
        if (part != null && held != null && !fitting.isEmpty()) {
            String problem = putIn(world, commandBuffer, entity, context, held, part, fitting);
            if (problem != null) {
                player.sendMessage(Message.translation(MESSAGES + problem));
            }
            return problem == null;
        }
        if (!missing.isEmpty()) {
            player.sendMessage(Message.translation(MESSAGES + "needs")
                .param("parts", Assemblies.list(missing, player.getLanguage(), true)));
            if (!missing.stream().allMatch(Assemblies.Missing::clear)) {
                player.sendMessage(Message.translation(MESSAGES + "inTheWay"));
            }
        }
        return true;
    }

    /** Puts a part that a player holds in the first place there is for it; returns what stops it, or null if it's in. */
    @Nullable
    private static String putIn(
        World world,
        CommandBuffer<EntityStore> commandBuffer,
        Ref<EntityStore> entity,
        InteractionContext context,
        ItemStack held,
        String part,
        List<Assemblies.Missing> places
    ) {
        String problem = null;
        for (Assemblies.Missing place : places) {
            int x = BlockPos.x(place.pos());
            int y = BlockPos.y(place.pos());
            int z = BlockPos.z(place.pos());
            if (!place.clear()) {
                problem = problem == null ? "inTheWay" : problem;
                continue;
            }
            if (isStoodIn(world, commandBuffer, x, y, z)) {
                problem = "standing";
                continue;
            }
            // As if they'd placed it themselves, so that whatever keeps them from that keeps them from this.
            PlaceBlockEvent event = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(x, y, z), RotationTuple.NONE);
            commandBuffer.invoke(entity, event);
            // A compatible part keeps its own identity through placement, folding and harvesting.
            if (event.isCancelled() || event.getTargetBlock() == null || !event.getTargetBlock().equals(x, y, z)
                    || !Blocks.isClear(Blocks.type(world, x, y, z)) || !Blocks.place(world, x, y, z, part, Direction.UP)) {
                problem = problem == null ? "inTheWay" : problem;
                continue;
            }
            if (!take(commandBuffer, entity, context, held)) {
                Blocks.place(world, x, y, z, "air", Direction.UP);
                return "changed";
            }
            playPlaced(commandBuffer, part, x, y, z);
            return null;
        }
        return problem;
    }

    /** Whether any player's where a block would be. */
    private static boolean isStoodIn(World world, CommandBuffer<EntityStore> commandBuffer, int x, int y, int z) {
        for (PlayerRef player : world.getPlayerRefs()) {
            Ref<EntityStore> entity = player.getReference();
            TransformComponent transform = entity == null || !entity.isValid()
                ? null
                : commandBuffer.getComponent(entity, TransformComponent.getComponentType());
            if (transform == null) {
                continue;
            }
            Vector3d feet = transform.getPosition();
            if (feet.x > x - HALF_WIDTH && feet.x < x + 1 + HALF_WIDTH && feet.z > z - HALF_WIDTH && feet.z < z + 1 + HALF_WIDTH
                && feet.y > y - HEIGHT && feet.y < y + 1) {
                return true;
            }
        }
        return false;
    }

    private static void playPlaced(CommandBuffer<EntityStore> commandBuffer, String block, int x, int y, int z) {
        BlockType type = BlockType.getAssetMap().getAsset(block);
        BlockSoundSet sounds = type == null ? null : BlockSoundSet.getAssetMap().getAsset(type.getBlockSoundSetIndex());
        if (sounds != null && sounds.getSoundEventIndices().containsKey(BlockSoundEvent.Build)) {
            SoundUtil.playSoundEvent3d(
                sounds.getSoundEventIndices().getInt(BlockSoundEvent.Build), SoundCategory.SFX, x + 0.5, y + 0.5, z + 0.5, commandBuffer);
        }
    }

    /** Only the same item in the original slot can pay for the part. */
    private static boolean take(CommandBuffer<EntityStore> commandBuffer, Ref<EntityStore> entity,
                                InteractionContext context, ItemStack held) {
        Player player = commandBuffer.getComponent(entity, Player.getComponentType());
        if (player != null && player.getGameMode() == GameMode.Creative) {
            return true;
        }
        ItemContainer hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (hand == null || !hand.removeItemStackFromSlot(slot, held, 1).succeeded()) {
            return false;
        }
        context.setHeldItem(hand.getItemStack(slot));
        return true;
    }
}
