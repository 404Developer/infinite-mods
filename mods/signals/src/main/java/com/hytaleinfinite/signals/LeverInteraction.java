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
        .documentation("Operates a switch or changes the setting of a signal plate.")
        .build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        return use(world, block.x, block.y, block.z);
    }

    public static boolean use(World world, int x, int y, int z) {
        if (SignalFixtures.use(world, x, y, z)) {
            return true;
        }
        SignalLogic logic = SignalLogic.at(world, x, y, z);
        if (logic != null) {
            return logic.configure(world, x, y, z);
        }
        SignalPart part = SignalPart.of(Blocks.type(world, x, y, z));
        if (part != null && part.selector()) {
            return SignalPart.select(world, x, y, z);
        }
        if (part == null || !part.source()) {
            return SurfaceWires.reshape(world, x, y, z) != null;
        }
        if (part.button) {
            return SignalTimer.press(world, x, y, z);
        }
        String state = Blocks.state(world, x, y, z);
        boolean on = !SwitchAppearance.powered(state);
        if (!Blocks.setState(world, x, y, z, SwitchAppearance.move(state, on))) {
            return false;
        }
        SignalNetwork.of(world).changed(BlockPos.pack(x, y, z));
        sound(world, x, y, z, on ? "On" : "Off");
        return true;
    }

    static void sound(World world, int x, int y, int z, String event) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Signals_" + event, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
    }
}
