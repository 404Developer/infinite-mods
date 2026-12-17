package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.ui.AttributePage;
import javax.annotation.Nonnull;
import com.hytaleinfinite.kinetic.freight.Parcel;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.handling.Handling.*;

/** Selections travel with the tool, including when a second player borrows it. */
public class RoutingTools extends BlockInteraction {
    private static final String DIMENSION = "HandlingWorld";
    private static final String MARK = "HandlingMark";
    private static final BuilderCodec<RoutingTools> CODEC = BuilderCodec
        .builder(RoutingTools.class, RoutingTools::new, SimpleBlockInteraction.CODEC)
        .documentation("Remember the top port of a handling target.").build();

    public static final class Sample extends RoutingTools {
        private static final BuilderCodec<Sample> CODEC = BuilderCodec
            .builder(Sample.class, Sample::new, SimpleBlockInteraction.CODEC)
            .documentation("Sample a stored item without removing it.").build();
    }

    static void register(JavaPlugin plugin) {
        var interactions = plugin.getCodecRegistry(Interaction.CODEC);
        interactions.register("KineticRoute", RoutingTools.class, CODEC);
        interactions.register("KineticRouteClear", Clear.class, Clear.CODEC);
        interactions.register("KineticFilter", Sample.class, Sample.CODEC);
        interactions.register("KineticFilterMode", Mode.class, Mode.CODEC);
    }

    public static boolean card(@Nullable ItemStack stack) {
        return writable(stack) || !ItemStack.isEmpty(stack) && Parcel.TAG.equals(stack.getItemId());
    }

    private static boolean writable(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (FILTER.equals(stack.getItemId()) || ATTRIBUTE.equals(stack.getItemId()));
    }

    static boolean crouching(CommandBuffer<EntityStore> entities, Ref<EntityStore> entity) {
        var motion = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    static PlayerRef player(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        if (entity == null || Blocks.sectionRef(world, at.x, at.y, at.z) == null) {
            return null;
        }
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (transform == null || !(transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 144)) {
            return null;
        }
        return entities.getComponent(entity, PlayerRef.getComponentType());
    }

    static boolean current(InteractionContext context, ItemStack held) {
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        return hand != null && slot >= 0 && slot < hand.getCapacity()
            && !ItemStack.isEmpty(held) && held.equals(hand.getItemStack(slot));
    }

    private static boolean update(InteractionContext context, PlayerRef player, ItemStack held, ItemStack next, String text) {
        if (!current(context, held) || !context.getHeldItemContainer()
            .replaceItemStackInSlot(context.getHeldItemSlot(), held, next).succeeded()) {
            return false;
        }
        context.setHeldItem(next);
        player.sendMessage(Message.raw(text));
        return true;
    }

    private static ItemStack titled(ItemStack tool, String setting) {
        var title = Message.join(tool.getItem().getTranslationMessage(), Message.raw(" · " + setting));
        var display = new ItemDisplayMetadata(title, tool.getItem().getDescriptionTranslationMessage());
        return tool.withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    public static ItemStack write(ItemStack card, HandlingFilter filter) {
        return titled(card.withMetadata(HandlingFilter.KEY, HandlingFilter.CODEC, filter), filter.describe());
    }

    public static ItemStack mark(World world, ItemStack tool, long pos) {
        return titled(tool.withMetadata(DIMENSION, Codec.STRING, world.getWorldConfig().getUuid().toString())
            .withMetadata(MARK, Codec.LONG, pos), BlockPos.toString(pos));
    }

    @Nullable
    public static HandlingFilter sample(World world, long pos, HandlingFilter rule) {
        var port = Handling.target(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), Direction.UP);
        if (port == null || !port.canExtract()) {
            return null;
        }
        var stack = port.extract(1, rule::canSample, true);
        return ItemStack.isEmpty(stack) ? null : rule.sample(stack);
    }

    static String apply(Station at, ItemStack tool, boolean delivery) {
        var h = at.unit();
        if (card(tool)) {
            var rule = HandlingFilter.read(tool);
            if (!rule.ready()) {
                return rule.describe();
            }
            h.filter = rule;
            at.save();
            return "Filter copied · " + rule.describe();
        }
        if (HATCH.equals(at.id())) {
            return "The hatch feeds the inventory directly behind it";
        }
        String dimension = tool.getFromMetadataOrNull(DIMENSION, Codec.STRING);
        Long mark = tool.getFromMetadataOrNull(MARK, Codec.LONG);
        if (dimension == null || dimension.isEmpty() || mark == null) {
            if (EJECTOR.equals(at.id())) {
                return Ejector.aim(at, BlockPos.offset(at.pos(), at.front().dx * 3, 0, at.front().dz * 3));
            }
            if (h.stage != HandlingUnit.Stage.IDLE) {
                return "Crouch + F empty to stop the arm first";
            }
            h.inputs.clear();
            h.outputs.clear();
            h.lastInput = h.lastOutput = -1;
            at.save();
            return "Ports cleared · Mark storage then use F for pickup or crouch + F for delivery";
        }
        if (!dimension.equals(at.world().getWorldConfig().getUuid().toString())) {
            return "That mark belongs to another world";
        }
        return ARM.equals(at.id()) ? MechanicalArm.select(at, mark, delivery) : Ejector.aim(at, mark);
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var player = player(world, entities, context.getEntity(), at);
        if (player == null || !current(context, held)) {
            return false;
        }
        long pos = BlockPos.pack(at.x, at.y, at.z);
        if (this instanceof Sample && writable(held)) {
            var rule = HandlingFilter.read(held);
            if (crouching(entities, context.getEntity())) {
                rule = rule.clear();
            } else if (rule.samples().size() == HandlingFilter.LIMIT) {
                player.sendMessage(Message.raw("Card full · Crouch + left click a block to clear"));
                return true;
            } else {
                rule = sample(world, pos, rule);
            }
            if (rule == null) {
                player.sendMessage(Message.raw("No new sample · Try a stocked depot or chest"));
                return true;
            }
            return update(context, player, held, write(held, rule), rule.describe());
        }
        if (!(this instanceof Sample) && WAND.equals(held.getItemId())) {
            return markLanding(world, context, player, held, at);
        }
        return false;
    }

    /** A landing needs only a loaded block. An arm checks the chosen role when the mark is applied. */
    public static boolean markLanding(World world, InteractionContext context, PlayerRef player, ItemStack held, Vector3i at) {
        if (ItemStack.isEmpty(held) || !WAND.equals(held.getItemId()) || Blocks.sectionRef(world, at.x, at.y, at.z) == null) {
            return false;
        }
        long pos = BlockPos.pack(at.x, at.y, at.z);
        String hint = target(world, at.x, at.y, at.z, Direction.UP) == null
            ? " · F on an ejector to set the landing" : " · F for pickup or landing, crouch + F for delivery";
        return update(context, player, held, mark(world, held, pos), "Marked " + BlockPos.toString(pos) + hint);
    }

    public static class Mode extends SimpleInstantInteraction {
        private static final BuilderCodec<Mode> CODEC = BuilderCodec.builder(Mode.class, Mode::new, SimpleInstantInteraction.CODEC)
            .documentation("Change a filter card in hand.").build();

        @Override
        protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                @Nonnull CooldownHandler cooldown) {
            context.getState().state = InteractionState.Failed;
            var entities = context.getCommandBuffer();
            var entity = context.getEntity();
            var held = context.getHeldItem();
            if (entities == null || entity == null || !current(context, held)) {
                return;
            }
            var player = entities.getComponent(entity, PlayerRef.getComponentType());
            if (player == null) {
                return;
            }
            boolean changed = false;
            if (this instanceof Clear && WAND.equals(held.getItemId())) {
                var next = held.withMetadata(DIMENSION, Codec.STRING, "").withMetadata(MARK, Codec.LONG, 0L);
                changed = update(context, player, held, titled(next, "Unmarked"), "Mark cleared · F resets the machine's route");
            } else if (!(this instanceof Clear) && ATTRIBUTE.equals(held.getItemId()) && !crouching(entities, entity)) {
                changed = AttributePage.open(player, entities.getExternalData().getWorld(), context);
            } else if (!(this instanceof Clear) && FILTER.equals(held.getItemId()) && crouching(entities, entity)) {
                changed = AttributePage.openList(player, entities.getExternalData().getWorld(), context);
            } else if (!(this instanceof Clear) && writable(held)) {
                var rule = HandlingFilter.read(held).change(crouching(entities, entity));
                changed = update(context, player, held, write(held, rule), rule.describe());
            }
            if (changed) {
                context.getState().state = InteractionState.Finished;
            }
        }
    }

    public static final class Clear extends Mode {
        private static final BuilderCodec<Clear> CODEC = BuilderCodec.builder(Clear.class, Clear::new, SimpleInstantInteraction.CODEC)
            .documentation("Clear the destination on a routing wand.").build();
    }
}
