package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class PipeInteraction extends BlockInteraction {
    static final String ID = "Circuitry_Route";
    static final BuilderCodec<PipeInteraction> CODEC = BuilderCodec
        .builder(PipeInteraction.class, PipeInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Sets the direction of a pipe end or the outputs of a splitter.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        PlayerRef player = entity == null ? null : buffer.getComponent(entity, PlayerRef.getComponentType());
        BlockHit hit = player == null ? null : BlockHit.of(world, buffer, entity, block);
        if (hit == null) {
            return false;
        }
        String result = use(world, block.x, block.y, block.z, hit);
        if (result == null) {
            return false;
        }
        player.sendMessage(Message.translation("circuitry.routing." + result));
        click(world, block);
        return true;
    }

    private static void click(World world, Vector3i block) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Route", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, block.x + .5, block.y + .5, block.z + .5,
                world.getEntityStore().getStore());
        }
    }

    /** Click the arm near an inventory. A pipe with a single inventory is usable from anywhere. */
    @Nullable
    public static String use(World world, int x, int y, int z, BlockHit hit) {
        long pos = BlockPos.pack(x, y, z);
        ItemSplitter splitter = ItemSplitter.at(world, x, y, z);
        if (splitter != null) {
            Direction face = hit.face();
            if (face.axis() == 1) {
                splitter.cycle();
                Transport.changed(world, pos);
                return splitter.mode().name().toLowerCase(Locale.ROOT);
            }
            splitter.setOutput(face, !splitter.output(face));
            Transport.changed(world, pos);
            return splitter.output(face) ? "output" : "input";
        }
        ItemPipe pipe = ItemPipe.at(world, x, y, z);
        if (pipe == null) {
            return null;
        }
        Direction chosen = null;
        ItemFilter.End inventory = null;
        double best = -Double.MAX_VALUE;
        for (Direction d : Direction.ALL) {
            double distance = hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz;
            if (!pipe.open(d) || distance < best || distance == best && d != hit.face()) {
                continue;
            }
            ItemFilter.End end = ItemFilter.resolve(world, BlockPos.offset(pos, d), d.opposite());
            if (end != null) {
                chosen = d;
                inventory = end;
                best = distance;
            }
        }
        if (chosen == null) {
            return "none";
        }
        long base = inventory.base();
        ItemSplitter other = ItemSplitter.at(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        boolean pull = !pipe.pulls(chosen);
        if (other != null && inventory.side().axis() != 1) {
            other.setOutput(inventory.side(), pull);
            Transport.changed(world, base);
        } else if (pull && !inventory.port().canExtract()) {
            return "insertOnly";
        }
        pipe.pull ^= ItemPipe.bit(chosen);
        pipe.wake();
        Transport.changed(world, pos);
        return pull ? "pull" : "deliver";
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        ItemPipe pipe = ItemPipe.at(world, block.x, block.y, block.z);
        if (pipe == null) {
            return false;
        }
        var hit = BlockHit.of(world, buffer, player, block);
        PlayerRef ref = buffer.getComponent(player, PlayerRef.getComponentType());
        if (hit == null || ref == null) {
            return false;
        }
        Direction side = hit.face();
        for (Direction d : Direction.ALL) {
            if (hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz > .21) {
                side = d;
                break;
            }
        }
        boolean open = toggleConnection(world, block.x, block.y, block.z, side);
        ref.sendMessage(Message.translation("circuitry.routing." + (open ? "open" : "closed")));
        click(world, block);
        return true;
    }

    public static boolean toggleConnection(World world, int x, int y, int z, Direction face) {
        ItemPipe pipe = ItemPipe.at(world, x, y, z);
        if (pipe == null) {
            return false;
        }
        pipe.closed ^= ItemPipe.bit(face);
        pipe.wake();
        long pos = BlockPos.pack(x, y, z);
        Transport.changed(world, pos);
        // The other side of a cut pipe joint can also reconnect it.
        long next = BlockPos.offset(pos, face);
        ItemPipe adjacent = ItemPipe.at(world, BlockPos.x(next), BlockPos.y(next), BlockPos.z(next));
        if (adjacent != null) {
            if (!adjacent.open(face.opposite())) {
                pipe.closed &= ~ItemPipe.bit(face);
            }
            adjacent.closed &= ~ItemPipe.bit(face.opposite());
            Transport.changed(world, next);
        }
        return pipe.open(face);
    }
}
