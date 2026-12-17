package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** Key transitions, independent of one-shot handset taps. A held frequency follows its operator. */
final class RemoteKeys {
    private static final String PREFIX = "Kinetic_Remote_";
    private final Map<Ref<EntityStore>, Press> active = new HashMap<>();

    private record Grip(short slot, ItemStack handset, @Nullable RemoteStand.Station station) {}

    void release(Ref<EntityStore> ref) { active.remove(ref); }
    private static final class Press {
        final Grip grip;
        int down;
        int edge;
        Press(Grip grip) { this.grip = grip; }
    }

    static void setup(JavaPlugin plugin) {
        var events = plugin.getEventRegistry();
        events.registerGlobal(PlayerInputActionEvent.Started.class, RemoteKeys::event);
        events.registerGlobal(PlayerInputActionEvent.Completed.class, RemoteKeys::event);
        events.registerGlobal(PlayerInputActionEvent.Canceled.class, RemoteKeys::event);
    }

    private static void event(PlayerInputActionEvent event) {
        var id = event.getActionId();
        if (id == null || !id.startsWith(PREFIX) || id.length() != PREFIX.length() + 1) return;
        int key = id.charAt(PREFIX.length()) - 'A';
        if (key < 0 || key >= RemoteControl.KEYS) return;
        var ref = event.getPlayerRef();
        var viewer = event.getPlayerRefComponent();
        if (viewer == null || ref == null || !ref.isValid()) return;
        var world = ref.getStore().getExternalData().getWorld();
        var trigger = event.getTrigger();
        if (world.isInThread()) change(world, viewer, ref, key, trigger);
        else world.execute(() -> change(world, viewer, ref, key, trigger));
    }

    private static void change(World world, PlayerRef viewer, Ref<EntityStore> ref, int key, InputActionTrigger trigger) {
        var store = world.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore() != store || store.getComponent(ref, PlayerRef.getComponentType()) != viewer) return;
        var holds = Radio.spectrum(world).keys.active;
        var press = holds.get(ref);
        int mask = 1 << key;
        if (trigger == InputActionTrigger.Started) {
            var grip = grip(ref);
            if (grip == null) {
                holds.remove(ref);
                return;
            }
            if (press == null || !press.grip.equals(grip)) {
                press = new Press(grip);
                holds.put(ref, press);
            }
            // Repeated key-down notifications cannot turn one hold into a stream of clicks.
            if ((press.down & mask) == 0) press.edge |= mask;
            press.down |= mask;
        } else if (press != null) {
            press.down &= ~mask;
            if (trigger == InputActionTrigger.Canceled) press.edge &= ~mask;
            if ((press.down | press.edge) == 0) holds.remove(ref);
        }
    }

    @Nullable
    private static Grip grip(Ref<EntityStore> ref) {
        if (!ref.isValid()) return null;
        var store = ref.getStore();
        var viewer = store.getComponent(ref, PlayerRef.getComponentType());
        var player = store.getComponent(ref, Player.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (viewer == null || !viewer.isValid() || !ref.equals(viewer.getReference()) || player == null
                || store.getComponent(ref, DeathComponent.getComponentType()) != null
                || player.getPageManager().getCustomPage() != null || bar == null
                || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) return null;
        var stack = bar.getInventory().getItemStack(bar.getActiveSlot());
        if (ItemStack.isEmpty(stack)) {
            var station = Radio.spectrum(store.getExternalData().getWorld()).stands.station(ref);
            if (station != null && station.slot() == bar.getActiveSlot() && RemoteControl.isHandset(station.machine().displayItem)) {
                return new Grip(station.slot(), station.machine().displayItem, station);
            }
        }
        return RemoteControl.isHandset(stack) ? new Grip(bar.getActiveSlot(), stack, null) : null;
    }

    void sample(World world, Radio frame) {
        var store = world.getEntityStore().getStore();
        if (active.isEmpty()) return;
        var iterator = active.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var ref = entry.getKey();
            var press = entry.getValue();
            if (!ref.isValid() || ref.getStore() != store || !press.grip.equals(grip(ref))) {
                iterator.remove();
                continue;
            }
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null || !body.getPosition().isFinite()) {
                iterator.remove();
                continue;
            }
            var p = body.getPosition();
            long origin = press.grip.station != null ? press.grip.station.pos() : BlockPos.pack((int) Math.floor(p.x()), (int) Math.floor(p.y()), (int) Math.floor(p.z()));
            int mask = press.down | press.edge;
            for (int key = 0; key < RemoteControl.KEYS; ++key) {
                if ((mask & 1 << key) != 0) frame.send(origin, RemoteControl.frequency(press.grip.handset(), key), 15);
            }
            press.edge = 0;
            if (press.down == 0) iterator.remove();
        }
    }
}
