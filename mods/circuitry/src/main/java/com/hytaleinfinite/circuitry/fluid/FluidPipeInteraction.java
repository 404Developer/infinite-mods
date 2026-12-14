package com.hytaleinfinite.circuitry.fluid;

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
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Use a pipe end to choose the source. Use a wrench on any arm to disconnect or rejoin it. */
public final class FluidPipeInteraction extends BlockInteraction {
    static final String ID = "Circuitry_Fluid_Route";
    static final BuilderCodec<FluidPipeInteraction> CODEC = BuilderCodec
        .builder(FluidPipeInteraction.class, FluidPipeInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Sets the direction of a fluid pipe end.").build();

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
        player.sendMessage(Message.translation("circuitry.fluidRouting." + result));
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

    /** Use the nearest connected port, so a pipe with just one can be used anywhere. */
    @Nullable
    public static String use(World world, int x, int y, int z, BlockHit hit) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null) {
            return null;
        }
        Direction side = null;
        FluidPort port = null;
        double best = -Double.MAX_VALUE;
        for (Direction d : Direction.ALL) {
            double toward = hit.x() * d.dx + hit.y() * d.dy + hit.z() * d.dz;
            if (!pipe.open(d) || toward < best || toward == best && d != hit.face()) {
                continue;
            }
            FluidPort candidate = FluidLookup.find(world, x + d.dx, y + d.dy, z + d.dz, d.opposite());
            if (candidate != null) {
                side = d;
                port = candidate;
                best = toward;
            }
        }
        if (side == null) {
            return "none";
        }
        if (!pipe.pulls(side) && !port.canExtract()) {
            return "insertOnly";
        }
        pipe.togglePull(side);
        FluidTransport.changed(world, x, y, z);
        return pipe.pulls(side) ? "pull" : "deliver";
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> player, Vector3i block) {
        if (FluidPipe.at(world, block.x, block.y, block.z) == null) {
            return false;
        }
        BlockHit hit = BlockHit.of(world, buffer, player, block);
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

    /** Either end can reopen a joint, including one closed before its other pipe was placed. */
    public static boolean toggleConnection(World world, int x, int y, int z, Direction face) {
        FluidPipe pipe = FluidPipe.at(world, x, y, z);
        if (pipe == null) {
            return false;
        }
        int nx = x + face.dx, ny = y + face.dy, nz = z + face.dz;
        FluidPipe other = FluidPipe.at(world, nx, ny, nz);
        boolean open = !pipe.open(face);
        if (other != null && !other.open(face.opposite())) {
            other.setOpen(face.opposite(), true);
            FluidTransport.changed(world, nx, ny, nz);
            open = true;
        }
        pipe.setOpen(face, open);
        FluidTransport.changed(world, x, y, z);
        return open;
    }
}
