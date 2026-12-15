package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.UUID;
import javax.annotation.Nonnull;

/** Channel belongs to the handset, including after handing it to another player. */
public class RemoteControl extends SimpleInstantInteraction {
    public static final String ITEM = "Kinetic_Remote_Control";
    private static final String CHANNEL = "KineticChannel";

    public static final BuilderCodec<RemoteControl> CODEC = BuilderCodec
        .builder(RemoteControl.class, RemoteControl::new, SimpleInstantInteraction.CODEC)
        .documentation("Send a pulse from the player's server position.").build();

    public static final class Tune extends RemoteControl {
        public static final BuilderCodec<Tune> CODEC = BuilderCodec
            .builder(Tune.class, Tune::new, SimpleInstantInteraction.CODEC)
            .documentation("Tune the held remote control.").build();
    }

    public static int channel(ItemStack stack) {
        var value = stack.getFromMetadataOrNull(CHANNEL, Codec.INTEGER);
        return value == null ? 1 : Math.clamp(value, 1, Instrument.CHANNELS);
    }

    public static ItemStack tuned(ItemStack stack, int channel) {
        int selected = Math.clamp(channel, 1, Instrument.CHANNELS);
        var title = Message.join(stack.getItem().getTranslationMessage(), Message.raw(" · Channel " + selected));
        var display = new ItemDisplayMetadata(title, stack.getItem().getDescriptionTranslationMessage());
        return stack.withMetadata(CHANNEL, Codec.INTEGER, selected).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    static boolean tune(InteractionContext context, PlayerRef player, int channel) {
        var hand = context.getHeldItemContainer();
        var held = context.getHeldItem();
        short slot = context.getHeldItemSlot();
        if (hand == null || slot < 0 || slot >= hand.getCapacity() || ItemStack.isEmpty(held)
            || !ITEM.equals(held.getItemId()) || !held.equals(hand.getItemStack(slot))) {
            return false;
        }
        if (channel(held) != channel) {
            ItemStack next = tuned(held, channel);
            if (!hand.replaceItemStackInSlot(slot, held, next).succeeded()) {
                return false;
            }
            context.setHeldItem(next);
        }
        player.sendMessage(Message.raw("Remote tuned to channel " + channel + " · Left click to send"));
        return true;
    }

    public static void press(World world, long position, UUID player, ItemStack held) {
        if (!ItemStack.isEmpty(held) && ITEM.equals(held.getItemId())) {
            Radio.press(world, position, player, channel(held));
        }
    }

    // The native press gesture is the success branch. Wait for the server to validate the held slot.
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        var entities = context.getCommandBuffer();
        var entity = context.getEntity();
        var held = context.getHeldItem();
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        context.getState().state = InteractionState.Failed;
        if (entity == null || entities == null || ItemStack.isEmpty(held) || !ITEM.equals(held.getItemId())
            || hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) {
            return;
        }
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || transform == null) {
            return;
        }
        World world = entities.getExternalData().getWorld();
        var at = transform.getPosition();
        int x = (int) Math.floor(at.x()), y = (int) Math.floor(at.y()), z = (int) Math.floor(at.z());
        if (this instanceof Tune) {
            int next = Instrument.tune(channel(held), InstrumentUse.crouching(entities, entity));
            if (!tune(context, player, next)) {
                return;
            }
        } else {
            press(world, BlockPos.pack(x, y, z), player.getUuid(), held);
        }
        InstrumentUse.click(world, x, y, z);
        context.getState().state = InteractionState.Finished;
    }
}
