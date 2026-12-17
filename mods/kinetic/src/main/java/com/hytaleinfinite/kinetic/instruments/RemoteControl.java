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
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.UUID;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Channel belongs to the handset, including after handing it to another player. */
public class RemoteControl extends SimpleInstantInteraction {
    public static final String ITEM = "Kinetic_Remote_Control";
    public static final int KEYS = 6;
    private static final String CHANNEL = "KineticChannel";
    private static final String ACTIVE = "KineticKey";
    private static final String LABEL = "KineticLabel";

    public static final BuilderCodec<RemoteControl> CODEC = BuilderCodec
        .builder(RemoteControl.class, RemoteControl::new, SimpleInstantInteraction.CODEC)
        .documentation("Send a pulse from the player's server position.").build();

    public static final class Tune extends RemoteControl {
        public static final BuilderCodec<Tune> CODEC = BuilderCodec
            .builder(Tune.class, Tune::new, SimpleInstantInteraction.CODEC)
            .documentation("Tune the held remote control.").build();
    }

    public static int active(ItemStack stack) {
        var key = stack.getFromMetadataOrNull(ACTIVE, Codec.INTEGER);
        return key == null ? 0 : Math.clamp(key, 0, KEYS - 1);
    }

    public static int channel(ItemStack stack) {
        return channel(stack, active(stack));
    }

    /** Key A retains the original channel field so pre-existing handsets keep their tuning. */
    private static String field(int key) {
        return key == 0 ? CHANNEL : CHANNEL + key;
    }

    public static int channel(ItemStack stack, int key) {
        java.util.Objects.checkIndex(key, KEYS);
        var value = stack.getFromMetadataOrNull(field(key), Codec.INTEGER);
        return value == null ? key + 1 : Math.clamp(value, 1, Instrument.CHANNELS);
    }

    public static Frequency frequency(ItemStack stack, int key) {
        java.util.Objects.checkIndex(key, KEYS);
        var pair = Frequency.read(stack.getFromMetadataOrNull(field(key) + "Pair", Codec.STRING));
        return pair == null ? Frequency.numbered(channel(stack, key)) : pair;
    }

    static String keyName(int key) {
        return Character.toString('A' + key);
    }

    public static String label(ItemStack stack, int key) {
        java.util.Objects.checkIndex(key, KEYS);
        String name = stack.getFromMetadataOrNull(LABEL + key, Codec.STRING);
        return name == null ? "" : clean(name);
    }

    private static String clean(String name) {
        String raw = name.substring(0, Math.min(12, name.length()));
        return raw.replaceAll("[^a-zA-Z0-9 .+-]", "").strip();
    }

    public static ItemStack named(ItemStack stack, String name) {
        return describe(stack.withMetadata(LABEL + active(stack), Codec.STRING, clean(name)));
    }

    public static ItemStack select(ItemStack stack, int key) {
        java.util.Objects.checkIndex(key, KEYS);
        return describe(stack.withMetadata(ACTIVE, Codec.INTEGER, key));
    }

    public static ItemStack tuned(ItemStack stack, int channel) {
        return tuned(stack, Frequency.numbered(channel));
    }

    public static ItemStack tuned(ItemStack stack, Frequency frequency) {
        String field = field(active(stack));
        var next = stack.withMetadata(field + "Pair", Codec.STRING, frequency.paired() ? frequency.code() : "");
        if (!frequency.paired()) next = next.withMetadata(field, Codec.INTEGER, frequency.number());
        return describe(next);
    }

    private static ItemStack describe(ItemStack stack) {
        int key = active(stack);
        String name = label(stack, key);
        String suffix = keyName(key) + (name.isEmpty() ? "" : " " + name) + " · " + frequency(stack, key).label();
        var title = Message.join(stack.getItem().getTranslationMessage(), Message.raw(" · " + suffix));
        var display = new ItemDisplayMetadata(title, stack.getItem().getDescriptionTranslationMessage());
        return stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    static boolean tune(InteractionContext context, PlayerRef player, Frequency frequency) {
        var hand = context.getHeldItemContainer();
        var held = context.getHeldItem();
        short slot = context.getHeldItemSlot();
        if (hand == null || slot < 0 || slot >= hand.getCapacity() || !isHandset(held)
            || !held.equals(hand.getItemStack(slot))) {
            return false;
        }
        if (!frequency(held, active(held)).equals(frequency)) {
            ItemStack next = tuned(held, frequency);
            if (!hand.replaceItemStackInSlot(slot, held, next).succeeded()) {
                return false;
            }
            context.setHeldItem(next);
        }
        player.sendMessage(Message.raw("Key " + keyName(active(held)) + " · " + frequency.label() + " · Left click to send"));
        return true;
    }

    public static void press(World world, long position, UUID player, ItemStack held) {
        if (isHandset(held)) {
            send(world, position, player, held, active(held));
        }
    }

    static boolean send(World world, long position, UUID player, ItemStack held, int key) {
        return isHandset(held) && key >= 0 && key < KEYS
            && Radio.press(world, position, player, frequency(held, key));
    }

    static boolean isHandset(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && ITEM.equals(stack.getItemId()) && stack.getQuantity() == 1;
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
        if (entity == null || entities == null || !isHandset(held)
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
            if (InstrumentUse.crouching(entities, entity)) {
                var next = select(held, (active(held) + 1) % KEYS);
                if (!hand.replaceItemStackInSlot(slot, held, next).succeeded()) {
                    return;
                }
                context.setHeldItem(next);
            } else if (!BlockScreen.open(ITEM, entity, entities.getStore(), world, new Vector3i(x, y, z))) {
                return;
            }
        } else if (!send(world, BlockPos.pack(x, y, z), player.getUuid(), held, active(held))) {
            return;
        }
        InstrumentUse.click(world, x, y, z);
        context.getState().state = InteractionState.Finished;
    }
}
