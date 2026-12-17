package com.hytaleinfinite.api.command;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractWorldCommand;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;

/** /infinite: tools for players, pack makers and testing. */
public final class InfiniteCommand extends AbstractCommandCollection {
    public InfiniteCommand() {
        super("infinite", "Infinite mods: inspect blocks and test machines.");
        addSubCommand(new Inspect());
        addSubCommand(new Place());
    }

    /** /infinite inspect x y z: what the Infinite mods know about a block. */
    private static final class Inspect extends AbstractWorldCommand {
        private final RequiredArg<Integer> x = withRequiredArg("x", "Block X", ArgTypes.INTEGER);
        private final RequiredArg<Integer> y = withRequiredArg("y", "Block Y", ArgTypes.INTEGER);
        private final RequiredArg<Integer> z = withRequiredArg("z", "Block Z", ArgTypes.INTEGER);

        Inspect() {
            super("inspect", "Shows what Infinite mods know about a block: speed, stress, stored energy.");
            requireNoPermission();
        }

        @Override
        protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            int bx = context.get(x);
            int by = context.get(y);
            int bz = context.get(z);
            world.execute(() -> {
                BlockType type = Blocks.type(world, bx, by, bz);
                String name = type == null ? "(not loaded)" : type.getId();
                context.sendMessage(Message.raw("[Infinite] " + bx + " " + by + " " + bz + ": " + name));
                List<String> lines = Inspector.inspect(world, bx, by, bz);
                for (String line : lines) {
                    context.sendMessage(Inspector.message("[Infinite]   ", line));
                }
            });
        }
    }

    /** /infinite place block x y z [facing]: puts a block with its model's +Y pointing the given way. */
    private static final class Place extends AbstractWorldCommand {
        private final RequiredArg<String> block = withRequiredArg("block", "Block id", ArgTypes.STRING);
        private final RequiredArg<Integer> x = withRequiredArg("x", "Block X", ArgTypes.INTEGER);
        private final RequiredArg<Integer> y = withRequiredArg("y", "Block Y", ArgTypes.INTEGER);
        private final RequiredArg<Integer> z = withRequiredArg("z", "Block Z", ArgTypes.INTEGER);
        private final OptionalArg<String> facing =
            withOptionalArg("facing", "Where the block's top points: up, down, north, south, east or west", ArgTypes.STRING);

        Place() {
            super("place", "Places a block facing a given way (for building test setups).");
        }

        @Override
        protected void execute(@Nonnull CommandContext context, @Nonnull World world, @Nonnull Store<EntityStore> store) {
            String id = context.get(block);
            int bx = context.get(x);
            int by = context.get(y);
            int bz = context.get(z);
            String face = context.provided(facing) ? context.get(facing) : "up";
            Direction direction;
            try {
                direction = Direction.valueOf(face.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                context.sendMessage(Message.raw("[Infinite] Unknown facing: " + face));
                return;
            }
            if (!"air".equalsIgnoreCase(id) && BlockType.getAssetMap().getAsset(id) == null) {
                context.sendMessage(Message.raw("[Infinite] Unknown block: " + id));
                return;
            }
            Direction facingWay = direction;
            world.getChunkStore().getChunkSectionReferenceAtBlockAsync(bx, by, bz).thenAccept(section -> world.execute(() -> {
                WorldChunk chunk = world.getChunkStore().getChunkComponent(
                    ChunkUtil.indexChunkFromBlock(bx, bz), WorldChunk.getComponentType());
                if (chunk != null && !chunk.shouldKeepLoaded()) {
                    chunk.addKeepLoaded();
                }
                boolean placed = Blocks.place(world, bx, by, bz, id, facingWay);
                context.sendMessage(Message.raw("[Infinite] " + (placed ? "Placed " : "Could not place ") + id
                    + " at " + bx + " " + by + " " + bz + " facing " + face.toLowerCase(Locale.ROOT)));
            }));
        }
    }
}
