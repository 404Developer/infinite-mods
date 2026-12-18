package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MouseButtonState;
import com.hypixel.hytale.protocol.MouseButtonType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerMouseButtonEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.gadgets.WrenchPage;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.joml.Vector3i;

/** A player's shortcuts only see loaded boxes within refill range. */
final class ToolboxShortcuts {
    private static final String WHEEL = "Kinetic_Toolbox_Wheel";
    private static final String PICK = "Kinetic_Toolbox_Pick";

    private ToolboxShortcuts() {}

    static void setup(JavaPlugin plugin) {
        plugin.getEventRegistry().registerGlobal(PlayerInputActionEvent.Started.class, ToolboxShortcuts::event);
        plugin.getEventRegistry().registerGlobal(PlayerInputActionEvent.Completed.class, ToolboxShortcuts::event);
        plugin.getEventRegistry().registerGlobal(PlayerInputActionEvent.Canceled.class, ToolboxShortcuts::event);
        plugin.getEventRegistry().register(PlayerMouseButtonEvent.class, ToolboxShortcuts::mouse);
    }

    private static void event(PlayerInputActionEvent event) {
        boolean pick = PICK.equals(event.getActionId());
        if (!pick && !WHEEL.equals(event.getActionId())) return;
        var trigger = event.getTrigger();
        if (pick && trigger != InputActionTrigger.Started) return;
        var ref = event.getPlayerRef();
        var player = event.getPlayerRefComponent();
        if (player == null || ref == null || !ref.isValid()) return;
        var world = ref.getStore().getExternalData().getWorld();
        Runnable action = () -> {
            if (pick) pick(world, player, ref, null);
            else if (!WrenchPage.shortcut(world, player, ref, trigger)
                    && !CompassWheel.shortcut(world, player, ref, trigger) && trigger == InputActionTrigger.Started)
                wheel(world, player, ref);
        };
        if (world.isInThread()) action.run();
        else world.execute(action);
    }

    private static void mouse(PlayerMouseButtonEvent event) {
        var button = event.getMouseButton();
        if (event.isCancelled() || button == null || button.mouseButtonType != MouseButtonType.Middle
                || button.state != MouseButtonState.Pressed || event.getTargetBlock() == null) return;
        var ref = event.getPlayerRef();
        var player = event.getPlayerRefComponent();
        if (player == null || ref == null || !ref.isValid()) return;
        var target = new Vector3i(event.getTargetBlock());
        var world = ref.getStore().getExternalData().getWorld();
        if (!world.isInThread()) world.execute(() -> {
            if (!event.isCancelled()) pick(world, player, ref, target);
        });
        else if (pick(world, player, ref, target)) event.setCancelled(true);
    }

    /** Only adventure players need stock to pick a block. Derive the item from the server ray. */
    private static boolean pick(World world, PlayerRef player, Ref<EntityStore> actor, Vector3i target) {
        if (!actor.equals(WorkshopKit.live(world, player)) || WorkshopKit.boxes == null) return false;
        var store = actor.getStore();
        var body = store.getComponent(actor, Player.getComponentType());
        var hotbar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var session = WorkshopKit.session(store, actor);
        if (body.getGameMode() != GameMode.Adventure || body.getPageManager().getCustomPage() != null
                || hotbar == null || world.getTick() < session.nextToolbox) return false;
        var at = WorkshopAim.find(world, actor, WorkshopAim.REACH);
        if (at == null || target != null && !target.equals(at)) return false;
        session.nextToolbox = world.getTick() + Math.max(2, world.getTps() / 5);
        var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        if (block == null || block.isUnknown() || block.getItem() == null) return false;
        var sample = new ItemStack(block.getItem().getId());
        var bar = hotbar.getInventory();
        var links = store.getComponent(actor, ToolboxLinks.type);
        short best = -1;
        for (short i = 0; i < bar.getCapacity(); i++) {
            if (links != null && links.linked(i)) continue;
            var here = bar.getItemStack(i);
            if (ItemStack.isEmpty(here)) {
                if (best < 0 || hotbar.getActiveSlot() == i) best = i;
            } else if (Toolbox.same(here, sample)) {
                best = i;
                break;
            }
        }
        if (best < 0) return false;
        short slot = best;
        for (var entry : nearby(world, actor)) {
            var box = entry.box();
            if (box.find(sample, false) < 0 || !entry.allowed(world, actor)) continue;
            int drawer = box.find(sample, false);
            if (drawer < 0 || !actor.equals(WorkshopKit.live(world, player))) continue;
            int moved = box.supply(drawer, bar, slot, sample.getItem().getMaxStack(), () ->
                actor.equals(WorkshopKit.live(world, player)) && entry.present(world, actor)
                && store.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) == hotbar
                && hotbar.getInventory() == bar && (links == null || !links.linked(slot)));
            if (moved > 0) {
                var pos = entry.pos();
                ToolboxUse.changed(world, box, pos.x, pos.y, pos.z);
                if (actor.equals(WorkshopKit.live(world, player))
                    && store.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) == hotbar)
                    hotbar.setActiveSlot((byte) slot, actor, store);
                return true;
            }
        }
        return false;
    }

    private static void wheel(World world, PlayerRef player, Ref<EntityStore> actor) {
        if (!actor.equals(WorkshopKit.live(world, player)) || WorkshopKit.boxes == null) return;
        var store = actor.getStore();
        var pages = store.getComponent(actor, Player.getComponentType()).getPageManager();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var session = WorkshopKit.session(store, actor);
        if (bar == null || pages.getCustomPage() != null || world.getTick() < session.nextToolbox) return;
        session.nextToolbox = world.getTick() + Math.max(2, world.getTps() / 4);
        var options = new ArrayList<Nearby>();
        for (var nearby : nearby(world, actor)) {
            if (nearby.allowed(world, actor)) options.add(nearby);
            if (options.size() == 8) break;
            if (!actor.equals(WorkshopKit.live(world, player))) return;
        }
        if (options.isEmpty()) {
            player.sendMessage(Message.translation("kinetic.toolbox.none").param("range", ToolboxLinks.range()));
            return;
        }
        if (actor.equals(WorkshopKit.live(world, player)) && pages.getCustomPage() == null)
            pages.openCustomPage(actor, store, new ToolboxWheel(player, world, actor, bar, options));
    }

    record Nearby(Vector3i pos, Toolbox box, double distance) {
        boolean present(World world, Ref<EntityStore> actor) {
            return actor.isValid() && actor.getStore() == world.getEntityStore().getStore() && ToolboxPage.near(actor, pos)
                && Toolbox.at(world, pos.x, pos.y, pos.z) == box;
        }

        boolean allowed(World world, Ref<EntityStore> actor) {
            return ToolboxShortcuts.allowed(world, actor, pos, box);
        }
    }

    /** Recheck an open drawer or saved link against the same use hook as the wheel. */
    static boolean allowed(World world, Ref<EntityStore> actor, Vector3i pos, Toolbox box) {
        if (!actor.isValid() || actor.getStore() != world.getEntityStore().getStore()
                || !ToolboxPage.near(actor, pos) || Toolbox.at(world, pos.x, pos.y, pos.z) != box) return false;
        var store = actor.getStore();
        var manager = store.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
        var block = Blocks.type(world, pos.x, pos.y, pos.z);
        if (manager == null || block == null || block.isUnknown()) return false;
        var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, store);
        var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(pos), block);
        store.invoke(actor, event);
        return !event.isCancelled() && pos.equals(event.getTargetBlock()) && event.getBlockType() == block
            && actor.isValid() && actor.getStore() == store && ToolboxPage.near(actor, pos)
            && block == Blocks.type(world, pos.x, pos.y, pos.z) && Toolbox.at(world, pos.x, pos.y, pos.z) == box;
    }

    private static List<Nearby> nearby(World world, Ref<EntityStore> actor) {
        var result = new ArrayList<Nearby>();
        var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        if (body == null) return result;
        var at = body.getPosition();
        for (long key : WorkshopKit.boxes.positions(world)) {
            int x = BlockPos.x(key), y = BlockPos.y(key), z = BlockPos.z(key);
            double distance = at.distanceSquared(x + .5, y + .5, z + .5);
            if (!ToolboxLinks.inRange(distance)) continue;
            var box = Toolbox.at(world, x, y, z);
            if (box != null && !box.item.isEmpty()) result.add(new Nearby(new Vector3i(x, y, z), box, distance));
        }
        result.sort(Comparator.comparingDouble(Nearby::distance)
            .thenComparingLong(entry -> BlockPos.pack(entry.pos.x, entry.pos.y, entry.pos.z)));
        return result;
    }
}
