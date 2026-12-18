package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones.Action;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Read a held guide. The player's own sight line can choose a lesson, never edit a block. */
public final class FieldGuide extends SimpleInstantInteraction {
    public static final String ITEM = "Kinetic_Field_Guide";
    public static final String ID = "Kinetic_Read_Guide";
    public static final BuilderCodec<FieldGuide> CODEC = BuilderCodec
        .builder(FieldGuide.class, FieldGuide::new, SimpleInstantInteraction.CODEC)
        .documentation("Open the field guide at a nearby machine or the saved page.").build();

    public static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register(ID, FieldGuide.class, CODEC);
    }

    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var buffer = context.getCommandBuffer();
        var ref = context.getEntity();
        if (type != InteractionType.Secondary && type != InteractionType.Primary || buffer == null || ref == null || !ref.isValid()) return;
        var world = buffer.getExternalData().getWorld();
        var reader = buffer.getComponent(ref, PlayerRef.getComponentType());
        if (reader != null && ref.equals(reader.getReference()) && open(world, reader, context, type == InteractionType.Primary)) {
            context.getState().state = InteractionState.Finished;
        }
    }

    @Nullable
    static InventoryComponent.Hotbar hand(World world, PlayerRef reader) {
        var ref = reader.getReference();
        if (!world.isInThread() || ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world
            || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null) return null;
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) return null;
        var item = bar.getInventory().getItemStack(bar.getActiveSlot());
        return !ItemStack.isEmpty(item) && item.getQuantity() == 1 && ITEM.equals(item.getItemId()) ? bar : null;
    }

    private static String target(World world, Ref<EntityStore> ref, PlayerRef reader) {
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (head == null || eye == null) return "";
        var pos = WorkshopAim.trace(world, eye, new Vector3d(head.getDirection()), 6);
        if (pos == null) return "";
        var block = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
        if (block != null) MilestoneTracker.inspect(world, reader, pos, block.getId());
        return block == null ? "" : block.getId();
    }

    public static boolean open(World world, PlayerRef reader) {
        return open(world, reader, null, false);
    }

    public static boolean recipes(World world, PlayerRef reader) {
        return open(world, reader, null, true);
    }

    private static boolean open(World world, PlayerRef reader, @Nullable InteractionContext context, boolean recipes) {
        var bar = hand(world, reader);
        if (bar == null) return false;
        var held = bar.getInventory().getItemStack(bar.getActiveSlot());
        if (context != null && (context.getHeldItemContainer() != bar.getInventory()
            || context.getHeldItemSlot() != bar.getActiveSlot() || !held.equals(context.getHeldItem()))) return false;
        var ref = reader.getReference();
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player == null || player.getPageManager().getCustomPage() != null) return false;
        var page = new GuidePage(reader, world, bar, target(world, ref, reader), recipes);
        player.getPageManager().openCustomPage(ref, ref.getStore(), page);
        MilestoneTracker.action(reader, Action.READ);
        page.turnSound();
        return true;
    }
}
