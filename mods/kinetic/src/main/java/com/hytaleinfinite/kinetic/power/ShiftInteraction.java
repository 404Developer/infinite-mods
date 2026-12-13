package com.hytaleinfinite.kinetic.power;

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
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The hand lever on a clutch or gearshift. */
public final class ShiftInteraction extends BlockInteraction {
    public static final String ID = "Kinetic_Shift";
    public static final BuilderCodec<ShiftInteraction> CODEC = BuilderCodec
        .builder(ShiftInteraction.class, ShiftInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Flips the switch on a clutch or gearshift.")
        .build();

    @Override
    protected boolean interact(
        @Nonnull World world,
        @Nonnull CommandBuffer<EntityStore> commandBuffer,
        @Nonnull InteractionContext context,
        @Nullable ItemStack held,
        @Nonnull Vector3i block
    ) {
        return use(world, block.x, block.y, block.z);
    }

    /** The switch follows the line while driven. With no signal the handle still works by hand. */
    public static void signal(World world, int x, int y, int z, int previous, int level) {
        boolean high = level > 0;
        if ((!high && previous == 0) || KineticNetworks.isShifted(Blocks.type(world, x, y, z)) == high) {
            return;
        }
        if (KineticNetworks.of(world).setShifted(x, y, z, high)) {
            sound(world, x, y, z, !high);
        }
    }

    public static boolean use(@Nonnull World world, int x, int y, int z) {
        if (SignalInputs.level(world, x, y, z) > 0) {
            return false;
        }
        boolean shifted = KineticNetworks.isShifted(Blocks.type(world, x, y, z));
        if (!KineticNetworks.of(world).setShifted(x, y, z, !shifted)) {
            return false;
        }
        sound(world, x, y, z, shifted);
        return true;
    }

    static void sound(World world, int x, int y, int z, boolean engaged) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(engaged ? "SFX_Kinetic_Engage" : "SFX_Kinetic_Shift", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + 0.5, y + 0.5, z + 0.5, world.getEntityStore().getStore());
        }
    }
}
