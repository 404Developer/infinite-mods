package com.hytaleinfinite.circuitry.monitor;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

public final class ReaderInteraction extends BlockInteraction {
    static final BuilderCodec<ReaderInteraction> CODEC = BuilderCodec.builder(ReaderInteraction.class,
        ReaderInteraction::new, SimpleBlockInteraction.CODEC).documentation("Select the next supported measurement.").build();

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        MachineReader reader = MachineReader.at(world, block.x, block.y, block.z);
        if (reader == null || context.getEntity() == null) {
            return false;
        }
        PlayerRef player = buffer.getComponent(context.getEntity(), PlayerRef.getComponentType());
        if (player == null) {
            return false;
        }
        Kind mode = reader.cycle(world, block.x, block.y, block.z);
        Reading value = reader.reading();
        if (value == null) {
            player.sendMessage(Message.translation("circuitry.reader.unlinked"));
        } else {
            String key = mode == Kind.AUTO ? "circuitry.reader.auto" : "circuitry.reader.selected";
            String kind = "circuitry.reader." + value.kind().name().toLowerCase(Locale.ROOT);
            player.sendMessage(Message.translation(key).param("kind", Message.translation(kind))
                .param("percent", value.percent()).param("level", value.level()));
        }
        return true;
    }
}
