package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A mounted handset is persistent. An operator is a live, exclusive claim in one world. */
public final class RemoteStand {
    record Station(long pos, Instrument machine, short slot) {}
    private final Map<Ref<EntityStore>, Station> users = new HashMap<>();

    @Nullable
    public static String use(World world, Ref<EntityStore> ref, Vector3i pos, boolean crouch) {
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || !Instruments.STAND.equals(Instruments.block(world, pos.x, pos.y, pos.z))) return null;
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var stand = Instrument.at(world, pos.x, pos.y, pos.z);
        if (stand == null || bar == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) return null;
        short slot = bar.getActiveSlot();
        var here = new Station(pack(pos.x, pos.y, pos.z), stand, slot);
        var controls = Radio.spectrum(world).stands;
        if (!nearby(world, ref, here)) return null;
        var held = bar.getInventory().getItemStack(slot);
        if (stand.displayItem == null) {
            if (!RemoteControl.isHandset(held)) return "Hold a Remote Control to mount it";
            return ItemPlacard.transfer(world, pos, false, bar.getInventory(), slot, stand) == ItemPlacard.Action.MOUNTED
                ? "Remote mounted · F empty-handed to operate" : null;
        }
        if (stand.output > 0) {
            if (!here.equals(controls.users.get(ref))) return "Stand in use";
            controls.release(world, ref);
            return "Released the controls";
        }
        if (!ItemStack.isEmpty(held)) return "Use an empty hand";
        if (crouch) {
            return ItemPlacard.transfer(world, pos, true, bar.getInventory(), slot, stand) == ItemPlacard.Action.TAKEN
                ? "Took the remote" : null;
        }
        if (!RemoteControl.isHandset(stand.displayItem)) return null;
        controls.release(world, ref);
        controls.users.put(ref, here);
        stand.output = 15;
        InstrumentUse.click(world, pos.x, pos.y, pos.z);
        return "Operating · Arrows and Page Up / Down · F to stop";
    }

    private void release(World world, Ref<EntityStore> user) {
        Station prior = users.remove(user);
        if (prior != null) prior.machine.output = 0;
        Radio.spectrum(world).keys.release(user);
    }

    @Nullable Station station(Ref<EntityStore> user) { return users.get(user); }

    private static boolean nearby(World world, Ref<EntityStore> ref, Station here) {
        if (!ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return false;
        var store = ref.getStore();
        var viewer = store.getComponent(ref, PlayerRef.getComponentType());
        var player = store.getComponent(ref, Player.getComponentType());
        var where = store.getComponent(ref, TransformComponent.getComponentType());
        long pos = here.pos;
        return viewer != null && viewer.isValid() && ref.equals(viewer.getReference()) && player != null
            && player.getPageManager().getCustomPage() == null && store.getComponent(ref, DeathComponent.getComponentType()) == null
            && where != null && where.getPosition().distanceSquared(x(pos) + .5, y(pos) + .5, z(pos) + .5) <= 36
            && Instrument.at(world, x(pos), y(pos), z(pos)) == here.machine;
    }

    void check(World world) {
        if (users.isEmpty()) return;
        var it = users.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            var here = entry.getValue();
            var ref = entry.getKey();
            if (nearby(world, ref, here) && RemoteControl.isHandset(here.machine.displayItem)) {
                var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                if (bar != null && bar.getActiveSlot() == here.slot && ItemStack.isEmpty(bar.getInventory().getItemStack(here.slot))) continue;
            }
            here.machine.output = 0;
            Radio.spectrum(world).keys.release(ref);
            it.remove();
        }
    }

    static void show(ItemDisplays displays, World world, long pos, Direction front, ItemStack remote) {
        var at = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .97, BlockPos.z(pos) + .5);
        displays.show(world, pos, new ItemDisplays.Shown(remote, at, (float) Math.atan2(-front.dx, -front.dz),
            (float) (Math.PI / 2), .75f));
    }
}
