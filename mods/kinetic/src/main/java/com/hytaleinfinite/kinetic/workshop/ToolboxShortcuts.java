package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.joml.Vector3i;

/** A player's shortcuts only see loaded boxes within refill range. */
final class ToolboxShortcuts {
    private static final String WHEEL = "Kinetic_Toolbox_Wheel";

    private ToolboxShortcuts() {}

    static void setup(JavaPlugin plugin) {
        plugin.getEventRegistry().registerGlobal(PlayerInputActionEvent.Started.class, ToolboxShortcuts::event);
    }

    private static void event(PlayerInputActionEvent event) {
        if (!WHEEL.equals(event.getActionId())) return;
        var ref = event.getPlayerRef();
        var player = event.getPlayerRefComponent();
        if (player == null || ref == null || !ref.isValid()) return;
        var world = ref.getStore().getExternalData().getWorld();
        if (world.isInThread()) wheel(world, player, ref);
        else world.execute(() -> wheel(world, player, ref));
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
            player.sendMessage(Message.translation("server.kinetic.toolbox.none"));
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
            if (!present(world, actor)) return false;
            var store = actor.getStore();
            var manager = store.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
            var block = Blocks.type(world, pos.x, pos.y, pos.z);
            if (manager == null || block == null || block.isUnknown()) return false;
            var context = InteractionContext.forInteraction(manager, actor, InteractionType.Use, store);
            var event = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Use, context, new Vector3i(pos), block);
            store.invoke(actor, event);
            return !event.isCancelled() && pos.equals(event.getTargetBlock()) && block == Blocks.type(world, pos.x, pos.y, pos.z)
                && present(world, actor);
        }
    }

    private static List<Nearby> nearby(World world, Ref<EntityStore> actor) {
        var result = new ArrayList<Nearby>();
        var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        if (body == null) return result;
        var at = body.getPosition();
        for (long key : WorkshopKit.boxes.positions(world)) {
            int x = BlockPos.x(key), y = BlockPos.y(key), z = BlockPos.z(key);
            double distance = at.distanceSquared(x + .5, y + .5, z + .5);
            if (distance > ToolboxLinks.RANGE * ToolboxLinks.RANGE) continue;
            var box = Toolbox.at(world, x, y, z);
            if (box != null && !box.item.isEmpty()) result.add(new Nearby(new Vector3i(x, y, z), box, distance));
        }
        result.sort(Comparator.comparingDouble(Nearby::distance)
            .thenComparingLong(entry -> BlockPos.pack(entry.pos.x, entry.pos.y, entry.pos.z)));
        return result;
    }
}
