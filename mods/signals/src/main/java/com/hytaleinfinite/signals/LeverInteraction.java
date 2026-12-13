package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class LeverInteraction extends BlockInteraction {
    public static final String ID = "Signals_Switch";
    public static final BuilderCodec<LeverInteraction> CODEC = BuilderCodec
        .builder(LeverInteraction.class, LeverInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Changes a signal lever between off and on.")
        .build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        return use(world, block.x, block.y, block.z);
    }

    public static boolean use(World world, int x, int y, int z) {
        SignalPart part = SignalPart.of(Blocks.type(world, x, y, z));
        if (part == null || !part.lever) {
            return false;
        }
        boolean on = !SignalNetwork.ON.equals(Blocks.state(world, x, y, z));
        if (!Blocks.setState(world, x, y, z, on ? SignalNetwork.ON : Blocks.DEFAULT_STATE)) {
            return false;
        }
        SignalNetwork.of(world).changed(BlockPos.pack(x, y, z));
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(on ? "SFX_Signals_On" : "SFX_Signals_Off", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
        return true;
    }
}
