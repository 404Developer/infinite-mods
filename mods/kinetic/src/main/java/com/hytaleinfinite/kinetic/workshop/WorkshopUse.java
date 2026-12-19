package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.blueprint.ScrollPage;
import com.hytaleinfinite.kinetic.gadgets.LandscapePage;
import com.hytaleinfinite.kinetic.blueprint.SymmetryCompass;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mixing.EmberCage;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A successful server transaction triggers the tool's hand animation. */
public final class WorkshopUse extends SimpleInstantInteraction {
    public static final BuilderCodec<WorkshopUse> CODEC = BuilderCodec
        .builder(WorkshopUse.class, WorkshopUse::new, SimpleInstantInteraction.CODEC)
        .documentation("Use the selected workshop tool along the player's line of sight.").build();

    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();

    record Hand(World world, PlayerRef player, ItemContainer bar, short slot, ItemStack item,
                boolean creative, boolean crouch, @Nullable InteractionContext context) {
        Hand detached() { return new Hand(world, player, bar, slot, item, creative, crouch, null); }

        boolean holding() {
            var ref = WorkshopKit.live(world, player);
            var hotbar = ref == null ? null : ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            if (hotbar == null) return false;
            if (hotbar.getInventory() == bar) return hotbar.getActiveSlot() == slot && item.equals(bar.getItemStack(slot));
            var utility = ref.getStore().getComponent(ref, InventoryComponent.Utility.getComponentType());
            return WorkshopKit.GRIP.equals(item.getItemId()) && utility != null && utility.getInventory() == bar
                && utility.getActiveSlot() == slot && item.equals(bar.getItemStack(slot));
        }

        boolean fail(String key) {
            player.sendMessage(Message.translation("kinetic.workshop." + key));
            return false;
        }

        boolean replace(ItemStack next) {
            boolean changed = ItemStack.isEmpty(next)
                ? item.equals(bar.getItemStack(slot)) && bar.removeItemStackFromSlot(slot, item, 1, true, true).succeeded()
                : WorkshopKit.replace(bar, slot, item, next);
            if (!changed) {
                return false;
            }
            sync();
            return true;
        }

        void sync() {
            if (context != null) {
                context.setHeldItem(bar.getItemStack(slot));
            }
        }

        void feedback(Vector3i target, String sound, @Nullable String particle, double height) {
            double x = target.x + .5, y = target.y + height, z = target.z + .5;
            WorkshopKit.sound(world, sound, x, y, z);
            if (particle != null) {
                WorkshopKit.particles(world, particle, new Vector3d(x, y, z));
            }
        }
    }

    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var entities = context.getCommandBuffer();
        var ref = context.getEntity();
        boolean freehand = type == InteractionType.Primary;
        if (entities == null || ref == null || !ref.isValid() || !freehand && type != InteractionType.Secondary) {
            return;
        }
        try {
            int grid = context.getTargetChunkGridNetworkId();
            if (grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) {
                return;
            }
            var player = entities.getComponent(ref, PlayerRef.getComponentType());
            var world = entities.getExternalData().getWorld();
            if (player != null && ref.equals(WorkshopKit.live(world, player)) && activate(world, player, context, freehand, false)) {
                context.getState().state = InteractionState.Finished;
            }
        } catch (RuntimeException | LinkageError error) {
            LOGGER.atSevere().withCause(error).log("Workshop tool failed");
        }
    }

    private static boolean primary(Hand hand) {
        if (WorkshopKit.CARDBOARD_SWORD.equals(hand.item().getItemId())) return GripStrike.swing(hand);
        if (WorkshopKit.GRIP.equals(hand.item().getItemId())) return GripStrike.use(hand);
        return EmberCage.ID.equals(hand.item().getItemId()) ? SpiritCatching.capture(hand) : HandPolish.polish(hand);
    }

    public static boolean activate(World world, PlayerRef player) {
        return activate(world, player, null, false, false);
    }

    /** Primary tool actions target a workpiece or creature along the player's sight line. */
    public static boolean primary(World world, PlayerRef player) {
        return activate(world, player, null, true, false);
    }

    public static boolean utility(World world, PlayerRef player) {
        return utility(world, player, false);
    }

    static boolean utility(World world, PlayerRef player, boolean primary) {
        return activate(world, player, null, primary, true);
    }

    private static boolean activate(World world, PlayerRef player, @Nullable InteractionContext context,
                                    boolean freehand, boolean offhand) {
        var ref = world.isInThread() ? WorkshopKit.live(world, player) : null;
        if (ref == null) {
            return false;
        }
        var store = ref.getStore();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null || hotbar.getActiveSlot() < 0 || hotbar.getActiveSlot() >= hotbar.getInventory().getCapacity()) {
            return false;
        }
        short slot = hotbar.getActiveSlot();
        var bar = hotbar.getInventory();
        if (offhand || context != null && context.getHeldItemContainer() != bar) {
            var utility = store.getComponent(ref, InventoryComponent.Utility.getComponentType());
            if (utility == null) return false;
            bar = utility.getInventory();
            slot = utility.getActiveSlot();
            if (slot < 0 || slot >= bar.getCapacity() || !ExtensionGrip.grip(bar.getItemStack(slot))) return false;
        }
        var held = bar.getItemStack(slot);
        if (ItemStack.isEmpty(held) || held.getQuantity() != 1 && !CasingWork.FINISHES.containsKey(held.getItemId()) && !CopperWork.WAX.equals(held.getItemId())
                || context != null && (context.getHeldItemSlot() != slot
            || context.getHeldItemContainer() != bar || !held.equals(context.getHeldItem()))) {
            return false;
        }
        String id = held.getItemId();
        if (LandscapePage.ITEM.equals(id)) return LandscapePage.use(world, player, context, freehand);
        if (ScrollPage.ITEM.equals(id)) return freehand && ScrollPage.open(player, world, context);
        boolean primaryOnly = EmberCage.ID.equals(id) || WorkshopKit.CARDBOARD_SWORD.equals(id);
        if (primaryOnly && !freehand || freehand && !primaryOnly && !WorkshopKit.CLOTH.equals(id)
                && !WorkshopKit.GRIP.equals(id) && !WorkshopKit.CLIPBOARD.equals(id) && !SymmetryCompass.ID.equals(id)) return false;
        int span = switch (id) {
            case SymmetryCompass.ID -> world.getTps() / 4;
            case WorkshopKit.GRIP, WorkshopKit.CARDBOARD_SWORD, WorkshopKit.CLIPBOARD, EmberCage.ID, Backtank.COPPER, Backtank.ADAMANTITE -> world.getTps() / 2;
            case CopperWork.WAX, WorkshopKit.CLOTH, WorkshopKit.HELMET, DivingSuit.HELMET -> world.getTps();
            default -> CasingWork.FINISHES.containsKey(id) ? world.getTps() / 4 : -1;
        };
        var session = WorkshopKit.session(store, ref);
        if (span < 0 || world.getTick() < session.nextUse) {
            return false;
        }
        session.nextUse = world.getTick() + Math.max(1, span);
        boolean creative = store.getComponent(ref, Player.getComponentType()).getGameMode() == GameMode.Creative;
        var hand = new Hand(world, player, bar, slot, held, creative, WorkshopKit.crouching(store, ref), context);
        if (SymmetryCompass.ID.equals(id)) {
            var aim = freehand || hand.crouch() ? null : WorkshopAim.survey(world, ref, LiveMirror.range());
            var change = SymmetryCompass.adjust(world, held, aim, freehand, hand.crouch(), new KineticText(player));
            if (change.item() != held) {
                if (!hand.replace(change.item())) return false;
                LiveMirror.handheld(world, player);
            }
            player.sendMessage(Message.raw(change.message()));
            return true;
        }
        if (freehand && !WorkshopKit.CLIPBOARD.equals(id)) {
            if (context == null) return primary(hand);
            // Both actions may remove an entity. Recheck the active tool outside the entity iteration.
            var detached = hand.detached();
            world.execute(() -> primary(detached));
            return true;
        }
        var target = WorkshopAim.find(world, ref, id.equals(WorkshopKit.GRIP) ? ExtensionGrip.reach(ref) : 6);
        if (target == null) {
            if (id.equals(WorkshopKit.CLIPBOARD)) return !freehand && ClipboardPage.open(hand);
            return hand.fail(switch (id) {
                case WorkshopKit.GRIP -> "reach";
                case Backtank.COPPER, Backtank.ADAMANTITE -> "blocked";
                case WorkshopKit.HELMET, DivingSuit.HELMET -> "turn";
                case CopperWork.WAX -> "finish";
                default -> CasingWork.FINISHES.containsKey(id) ? "strip" : "polish";
            });
        }
        return switch (id) {
            case Backtank.COPPER, Backtank.ADAMANTITE -> Backtank.place(hand, target);
            case WorkshopKit.HELMET, DivingSuit.HELMET -> Headgear.fill(hand, target);
            case WorkshopKit.GRIP -> ExtensionGrip.use(hand, target);
            case CopperWork.WAX -> CopperWork.use(hand, target);
            case WorkshopKit.CLOTH -> CopperWork.surface(Blocks.type(world, target.x, target.y, target.z))
                ? CopperWork.use(hand, target) : DepotTools.polish(hand, target);
            case WorkshopKit.CLIPBOARD -> ControlNotes.use(hand, target, freehand);
            default -> CasingWork.use(hand, target);
        };
    }
}
