package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A selection belongs to one scroll, so changing hotbar slots never completes the wrong drawing. */
public final class SurveyInteraction extends SimpleInstantInteraction {
    private static final com.hypixel.hytale.logger.HytaleLogger LOGGER = com.hypixel.hytale.logger.HytaleLogger.forEnclosingClass();
    static final String ID = "Kinetic_Survey";
    static final BuilderCodec<SurveyInteraction> CODEC = BuilderCodec
        .builder(SurveyInteraction.class, SurveyInteraction::new, SimpleInstantInteraction.CODEC)
        .documentation("Mark two opposite corners on a blueprint. Crouch to clear the scroll.").build();
    static final String CORNER = "KineticCorner";
    static final String WORLD = "KineticSurveyWorld";

    private static Message message(String id) {
        return Message.translation("kinetic.blueprint." + id);
    }

    @Override
    public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var buffer = context.getCommandBuffer();
        if (buffer == null || type != InteractionType.Secondary) return;
        try {
            int grid = context.getTargetChunkGridNetworkId();
            if (grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
            if (aim(buffer.getExternalData().getWorld(), buffer, context)) context.getState().state = InteractionState.Finished;
        } catch (RuntimeException | LinkageError error) {
            LOGGER.atSevere().withCause(error).log("Survey aim failed");
        }
    }

    public static boolean aim(World world, CommandBuffer<EntityStore> buffer, InteractionContext context) {
        var ref = context.getEntity();
        var held = context.getHeldItem();
        if (ref == null || !ref.isValid() || ItemStack.isEmpty(held) || !BlueprintPlan.ITEM.equals(held.getItemId())) return false;
        var motion = buffer.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean clear = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        var target = clear ? SurveyBox.point(world, ref, "1") : SurveyBox.aim(world, ref, held);
        return target != null && use(world, buffer, context, held, target);
    }

    public static boolean use(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                              @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (ref == null || hand == null || slot < 0 || slot >= hand.getCapacity()
                || ItemStack.isEmpty(held) || !BlueprintPlan.ITEM.equals(held.getItemId()) || held.getQuantity() != 1
                || !held.equals(hand.getItemStack(slot)) || !BlueprintPlan.loaded(world, block.x, block.y, block.z)) return false;
        PlayerRef player = buffer.getComponent(ref, PlayerRef.getComponentType());
        var eye = BlockHit.eye(buffer, ref);
        var center = new Vector3d(block.x + .5, block.y + .5, block.z + .5);
        if (player == null || eye == null || !SurveyBox.reachable(eye, block)) return false;
        var motion = buffer.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean clear = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        var selection = clear ? null : SurveyBox.read(world, held);
        if (selection != null) {
            var scan = new SurveyScan(selection.first(), block);
            if (scan.large()) {
                boolean started = SurveyTasks.begin(world, player, scan, () -> {
                    if (!ref.isValid()) return false;
                    var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                    return bar != null && bar.getInventory() == hand && bar.getActiveSlot() == slot
                        && held.equals(hand.getItemStack(slot));
                }, result -> {
                    var choice = complete(held, result);
                    if (choice.stack == held || hand.replaceItemStackInSlot(slot, held, choice.stack).succeeded())
                        player.sendMessage(choice.feedback);
                });
                player.sendMessage(message(started ? "scanning" : "surveyBusy"));
                return true;
            }
        }
        Selection choice = select(world, held, block, clear);
        if (choice.stack != held) {
            if (!hand.replaceItemStackInSlot(slot, held, choice.stack).succeeded()) return false;
            context.setHeldItem(choice.stack);
            if (!clear) {
                ParticleUtil.spawnParticleEffect(BlueprintPreview.OUTLINE, center, List.of(ref), buffer);
            }
        }
        player.sendMessage(choice.feedback);
        return true;
    }

    record Selection(ItemStack stack, Message feedback) {}

    static Selection select(World world, ItemStack held, Vector3i block, boolean clear) {
        if (clear) {
            ItemStack reset = clean(held);
            return new Selection(reset.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(
                reset.getItem().getTranslationMessage(), reset.getItem().getDescriptionTranslationMessage())), message("cleared"));
        }
        if (hasDrawing(held)) {
            BlueprintPlan plan = BlueprintPlan.read(held);
            return new Selection(held, plan == null ? message("invalid") : Message.raw(summary(plan)));
        }
        Long corner;
        String dimension;
        try {
            corner = held.getFromMetadataOrNull(CORNER, Codec.LONG);
            dimension = held.getFromMetadataOrNull(WORLD, Codec.STRING);
        } catch (RuntimeException invalid) {
            return new Selection(held, message("invalid"));
        }
        String here = world.getWorldConfig().getUuid().toString();
        if (corner == null) {
            long pos = BlockPos.pack(block.x, block.y, block.z);
            ItemStack marked = held.withMetadata(CORNER, Codec.LONG, pos).withMetadata(WORLD, Codec.STRING, here);
            var name = Message.join(held.getItem().getTranslationMessage(), Message.raw(" · " + BlockPos.toString(pos)));
            var display = new ItemDisplayMetadata(name, message("selection"));
            return new Selection(marked.withMetadata(ItemDisplayMetadata.KEYED_CODEC, display),
                message("first").param("pos", BlockPos.toString(pos)));
        }
        if (!here.equals(dimension)) return new Selection(held, message("world"));
        Vector3i first = new Vector3i(BlockPos.x(corner), BlockPos.y(corner), BlockPos.z(corner));
        return complete(held, BlueprintPlan.survey(world, first, block));
    }

    private static Selection complete(ItemStack held, BlueprintPlan.Survey result) {
        var plan = result.plan();
        if (plan == null) {
            var error = message(result.error());
            if (result.error().equals("unsupported")) error = error.param("pos", BlockPos.toString(result.position()));
            return new Selection(held, error);
        }
        var saved = message("saved").param("size", plan.dimensions()).param("count", plan.cells().size());
        if (result.omitted() > 0) saved = Message.join(saved, Message.raw(" "),
            message("omitted").param("count", result.omitted()).param("pos", BlockPos.toString(result.position())));
        return new Selection(finish(held, plan), saved);
    }

    static ItemStack finish(ItemStack held, BlueprintPlan plan) {
        return title(plan.write(clean(held)), plan, "");
    }

    static ItemStack title(ItemStack held, BlueprintPlan plan, String label) {
        var name = label.isBlank() ? Message.join(held.getItem().getTranslationMessage(), Message.raw(" · " + plan.dimensions()))
            : Message.raw(label + " · " + plan.dimensions());
        var description = Message.join(Message.raw(summary(plan) + "\n"), message("instructions"));
        return held.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(name, description));
    }

    private static String summary(BlueprintPlan plan) {
        var text = new StringBuilder(plan.dimensions()).append(" · ").append(plan.cells().size());
        var costs = plan.costs();
        int shown = 0;
        for (var row : costs.entrySet()) {
            if (++shown > 8) {
                text.append("\n+ ").append(costs.size() - 8).append(" more materials");
                break;
            }
            text.append('\n').append(Format.items(new ItemStack(row.getKey(), row.getValue())));
        }
        return text.toString();
    }

    @SuppressWarnings("deprecation")
    static boolean blank(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !BlueprintPlan.ITEM.equals(stack.getItemId())) return false;
        var data = stack.getMetadata();
        return data == null || !data.containsKey(BlueprintPlan.KEY) && !data.containsKey(CORNER);
    }

    @SuppressWarnings("deprecation") // Distinguish a damaged drawing from an unwritten scroll.
    static boolean hasDrawing(ItemStack stack) {
        var data = stack.getMetadata();
        return data != null && data.containsKey(BlueprintPlan.KEY);
    }

    @SuppressWarnings("deprecation") // Remove only the survey fields. Leave unrelated marks on this same item.
    private static ItemStack clean(ItemStack stack) {
        var data = stack.getMetadata();
        if (data == null) return stack;
        var copy = data.clone();
        copy.remove(CORNER);
        copy.remove(SurveyBox.END);
        copy.remove(SurveyBox.FACE);
        copy.remove(SurveyBox.DISTANCE);
        copy.remove(WORLD);
        copy.remove(BlueprintPlan.KEY);
        copy.remove(BlueprintPose.ORIENTATION);
        copy.remove(BlueprintPose.ANCHOR);
        copy.remove(BlueprintPose.WORLD);
        return stack.withMetadata(copy);
    }
}
