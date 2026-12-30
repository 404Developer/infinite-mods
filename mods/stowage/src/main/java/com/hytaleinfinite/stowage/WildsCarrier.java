package com.hytaleinfinite.stowage;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Capture is a native unload. A release loads the saved holder, retaining its UUID, role and stats. */
final class WildsCarrier {
    private static final Set<String> PASSIVE = Set.of("Bunny", "Rabbit", "Chicken", "Cow", "Pig", "Sheep", "Goat", "Mouse", "Squirrel");
    private static final Set<String> HOSTILE = Set.of("Spider", "Spider_Cave", "Scorpion", "Rat", "Bear_Grizzly");
    private static final System.Logger LOG = System.getLogger(WildsCarrier.class.getName());
    private static boolean busy;
    private WildsCarrier() {}

    static boolean supported(String role, boolean advanced) {
        return role != null && (PASSIVE.contains(role) || advanced && HOSTILE.contains(role));
    }

    private static Ref<EntityStore> aim(PlayerRef player) {
        var actor = player.getReference();
        if (actor == null || !actor.isValid()) return null;
        var target = TargetUtil.getTargetEntity(actor, 5f, actor.getStore());
        if (target == null || !target.isValid()) return null;
        // Entity targeting can see through a block on some interaction paths.
        var wall = TargetUtil.getTargetBlock(actor, 5, actor.getStore());
        var body = actor.getStore().getComponent(target, TransformComponent.getComponentType());
        var eyes = TargetUtil.getLook(actor, actor.getStore()).getPosition();
        if (body == null || wall != null && eyes.distance(wall.x+.5,wall.y+.5,wall.z+.5)+.3 < eyes.distance(body.getPosition())) return null;
        return target;
    }

    private static boolean allowed(Ref<EntityStore> target, boolean advanced) {
        if (target == null || !target.isValid()) return false;
        var store = target.getStore();
        var npc = store.getComponent(target, NPCComponent.getComponentType());
        if (npc == null || !supported(npc.getRoleName(), advanced) || npc.getRole() == null || npc.isReserved()
                || npc.isDespawning() || npc.getRole().isRoleChangeRequested() || npc.getRole().isInvulnerable()
                || store.getComponent(target, Player.getComponentType()) != null || store.getComponent(target, PlayerRef.getComponentType()) != null
                || store.getComponent(target, DeathComponent.getComponentType()) != null || store.getComponent(target, Invulnerable.getComponentType()) != null
                || store.getComponent(target, MountedByComponent.getComponentType()) != null
                || store.getComponent(target, MountedComponent.getComponentType()) != null) return false;
        for (var type : InventoryComponent.EVERYTHING) {
            var inventory = store.getComponent(target, type);
            if (inventory == null) continue;
            var contents = inventory.getInventory();
            if (!contents.isEmpty() || contents.getCapacity() > 0 && (inventory instanceof InventoryComponent.Storage
                    || inventory instanceof InventoryComponent.Backpack)) return false;
        }
        var stats = store.getComponent(target, EntityStatMap.getComponentType());
        var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        return hp != null && hp.get() > 0 && fits(store.getComponent(target, BoundingBox.getComponentType()));
    }

    private static boolean fits(BoundingBox bounds) {
        if (bounds == null) return false;
        var box = bounds.getBoundingBox();
        return box.min.x > -1.45 && box.max.x < 1.45 && box.min.z > -1.45 && box.max.z < 1.45
            && box.min.y >= -.05 && box.max.y < 2.9;
    }

    static synchronized String act(Carry carry, Slot slot, ItemStack shell, Pack bag, boolean recovery) {
        var mark = WildsMark.on(bag, Fitting.CARRIER);
        if (busy || !bag.fitted(Fitting.CARRIER.id) || !current(carry, slot, shell)) return "Choose an active carried Creature Carrier.";
        if (recovery && (mark == null || !Wilds.operator(carry.player()))) return "No recovery permission.";
        busy = true;
        try {
            return mark == null ? take(carry, slot, shell, bag) : release(carry, slot, shell, bag, mark, recovery);
        } catch (IOException | RuntimeException bad) {
            LOG.log(System.Logger.Level.ERROR, "Carrier operation stopped for pack " + bag.id(), bad);
            return "Carrier data unavailable. Keep the pack and contact an operator.";
        } finally {
            busy = false;
        }
    }

    private static boolean current(Carry carry, Slot slot, ItemStack shell) {
        var live = Carry.of(carry.world(), carry.player());
        return live != null && slot.parent() == null && slot.equals(live.pack()) && slot.get() == shell;
    }

    private static String take(Carry carry, Slot slot, ItemStack shell, Pack bag) throws IOException {
        boolean advanced = bag.fitted(Fitting.CARRIER.upgrade);
        var player = carry.player();
        var w = carry.world();
        var target = aim(player);
        if (!allowed(target, advanced)) {
            if (target != null && target.isValid()) {
                var npc = target.getStore().getComponent(target, NPCComponent.getComponentType());
                var bounds = target.getStore().getComponent(target, BoundingBox.getComponentType());
                if (npc != null && supported(npc.getRoleName(), advanced) && bounds != null && !fits(bounds))
                    return "This animal is too large for the carrier's 3 by 3 release area.";
            }
            return "Aim at an eligible wild animal within five blocks. Check the carrier grade.";
        }
        var store = target.getStore();
        var npc = store.getComponent(target, NPCComponent.getComponentType());
        var id = store.getComponent(target, UUIDComponent.getComponentType());
        var body = store.getComponent(target, TransformComponent.getComponentType());
        var pos = new Vector3d(body.getPosition());
        var role = npc.getRoleName();
        if (id == null || !pos.isFinite()) return "No persistent creature identity.";
        long at = pack((int)Math.floor(pos.x), (int)Math.floor(pos.y), (int)Math.floor(pos.z));
        var module = bag.sockets().getItemStack(Fitting.CARRIER.index(bag.sockets()));
        if (!WildsSite.permits(carry, at, Kind.ATTACK, module, role) || !WildsSite.permits(carry, at, Kind.USE, module, role)
                || !current(carry, slot, shell) || !allowed(target, advanced) || !target.equals(aim(player))
                || store.getComponent(target, NPCComponent.getComponentType()) != npc || !role.equals(npc.getRoleName())
                || store.getComponent(target, TransformComponent.getComponentType()) != body || !pos.equals(body.getPosition())
                || store.getComponent(target, UUIDComponent.getComponentType()) != id) return "Target moved or capture denied.";
        var previous = WildsArchive.read(id.getUuid());
        if (previous != null && !previous.containsKey("Released")) return "This creature already has a live receipt.";
        var mark = new WildsMark(bag.id(), player.getUuid(), w.getWorldConfig().getUuid(), id.getUuid(), role,
            UUID.randomUUID().getLeastSignificantBits());
        var data = EntityStore.REGISTRY.getEntityCodec().encode(store.copySerializableEntity(target), new ExtraInfo()).asDocument();
        if (WildsArchive.unpack(mark, data) == null) return "This animal has data the carrier cannot safely preserve.";
        var next = WildsMark.write(bag, shell, Fitting.CARRIER, mark);
        if (next == null || !current(carry, slot, shell)) return "Pack changed. No capture.";
        var record = WildsArchive.document(mark, data);
        // Reserve before removing the live entity. A failed pack write restores the original holder.
        WildsArchive.claim(mark, record);
        var holder = store.removeEntity(target, RemoveReason.UNLOAD);
        if (holder == null || target.isValid()) {
            WildsArchive.spent(mark);
            return "Could not unload that animal.";
        }
        boolean stored = false;
        try {
            WildsArchive.write(mark.serial(), record);
            stored = current(carry, slot, shell) && slot.replace(shell, next);
        } finally {
            if (!stored) {
                WildsArchive.claim(mark, record);
                var restored = store.addEntity(holder, AddReason.LOAD);
                if (restored != null && restored.isValid()) WildsArchive.spent(mark);
                else throw new IOException("Capture rollback requires inspection for " + mark.serial());
            }
        }
        return stored ? "Carrying " + role.replace('_',' ') + "." : "Pack changed. Creature returned.";
    }

    private static boolean room(World w, Vector3i p) {
        for (int x = p.x-1; x <= p.x+1; x++) for (int z = p.z-1; z <= p.z+1; z++) {
            if (!WildsSite.column(w, x, p.y, z, 3, false)) return false;
        }
        return WildsSite.vacant(w, p.x-1, p.y, p.z-1, 3, 3, 3);
    }

    /**
     * A server may stop between restoring the native holder and retiring its receipt.
     * Only the live, targeted original proves an ambiguous claim safe to retire. An
     * unloaded animal, a matching species or an empty release site proves nothing.
     */
    private static boolean witnessed(Carry carry, Slot slot, ItemStack shell, Pack bag, WildsMark mark) {
        var player = carry.player();
        var world = carry.world();
        var original = world.getEntityStore().getRefFromUUID(mark.serial());
        if (original == null || !original.isValid() || !original.equals(aim(player))) return false;
        var store = original.getStore();
        var body = store.getComponent(original, TransformComponent.getComponentType());
        var npc = store.getComponent(original, NPCComponent.getComponentType());
        if (npc == null || !mark.occupant().equals(npc.getRoleName()) || body == null) return false;
        var pos = new Vector3d(body.getPosition());
        var module = bag.sockets().getItemStack(Fitting.CARRIER.index(bag.sockets()));
        long at = pack((int)Math.floor(pos.x), (int)Math.floor(pos.y), (int)Math.floor(pos.z));
        return pos.isFinite() && WildsSite.permits(carry, at, Kind.USE, module, mark.occupant())
            && current(carry, slot, shell) && Wilds.operator(player) && original.isValid()
            && original.equals(world.getEntityStore().getRefFromUUID(mark.serial())) && original.equals(aim(player))
            && store.getComponent(original, NPCComponent.getComponentType()) == npc && mark.occupant().equals(npc.getRoleName())
            && store.getComponent(original, TransformComponent.getComponentType()) == body && pos.equals(body.getPosition());
    }

    private static String release(Carry carry, Slot slot, ItemStack shell, Pack bag, WildsMark mark, boolean operator) throws IOException {
        var player = carry.player();
        var w = carry.world();
        if (!mark.owner().equals(player.getUuid()) && !operator) return "Only the original keeper can release this animal.";
        if (!mark.world().equals(w.getWorldConfig().getUuid())) return "Return to the world where the creature was caught.";
        var record = WildsArchive.read(mark.serial());
        var next = WildsMark.write(bag, shell, Fitting.CARRIER, null);
        if (next == null || record == null) return "Receipt unavailable. Ask an operator to check the archive.";
        boolean same = record.getString("Receipt").getValue().equals(mark.token());
        if (same && (record.containsKey("Claimed") || w.getEntityStore().getRefFromUUID(mark.serial()) != null && operator)) {
            if (!operator || !witnessed(carry, slot, shell, bag, mark))
                return "Receipt locked. An operator must target the live original at a permitted site.";
            if (!record.containsKey("Released")) WildsArchive.spent(mark);
            LOG.log(System.Logger.Level.INFO, "Operator " + player.getUuid() + " confirmed live carrier " + mark.serial());
            return slot.replace(shell, next) ? "Original creature confirmed. Receipt retired."
                : "Pack changed. The retired receipt can be cleared.";
        }
        if (record.containsKey("Released") || !same) {
            if (operator && slot.replace(shell, next)) {
                LOG.log(System.Logger.Level.INFO, "Operator " + player.getUuid() + " cleared stale carrier " + mark.serial());
                return "Retired receipt cleared. No creature created.";
            }
            return "Receipt already retired. An operator can clear it.";
        }
        var actor = player.getReference();
        var floor = TargetUtil.getTargetBlock(actor, 5, actor.getStore());
        if (floor == null) return "Look at solid ground within five blocks.";
        var p = new Vector3i(floor).add(0, 1, 0);
        if (!room(w, p)) return "Leave a clear, dry 3 by 3 area, three blocks high.";
        var module = bag.sockets().getItemStack(Fitting.CARRIER.index(bag.sockets()));
        for (int x = p.x-1; x <= p.x+1; x++) for (int z = p.z-1; z <= p.z+1; z++) {
            if (!WildsSite.permits(carry, pack(x, p.y, z), Kind.PLACE, module, mark.occupant())) return "Release denied at this site.";
        }
        var entity = w.getEntityStore();
        if (!current(carry, slot, shell) || !floor.equals(TargetUtil.getTargetBlock(actor, 5, actor.getStore()))
                || !room(w,p) || entity.getRefFromUUID(mark.serial()) != null || !NPCPlugin.get().hasRoleName(mark.occupant())
                || operator && !Wilds.operator(player)) return "Release site, pack or authority changed.";
        var holder = WildsArchive.unpack(mark, record.getDocument("Entity"));
        if (holder == null) return "Creature data no longer compatible. Keep this receipt.";
        var feet = new Vector3d(p.x+.5, p.y+.05, p.z+.5);
        holder.getComponent(TransformComponent.getComponentType()).teleportPosition(feet);
        holder.getComponent(NPCComponent.getComponentType()).setLeashPoint(new Vector3d(feet));
        WildsArchive.claim(mark, record);
        var ref = entity.getStore().addEntity(holder, AddReason.LOAD);
        if (ref == null || !ref.isValid()) {
            if (entity.getRefFromUUID(mark.serial()) == null) WildsArchive.write(mark.serial(), record);
            return "Release rejected. Keep the receipt.";
        }
        if (!ref.equals(entity.getRefFromUUID(mark.serial()))) {
            entity.getStore().removeEntity(ref, RemoveReason.UNLOAD);
            WildsArchive.write(mark.serial(), record);
            return "Could not preserve the creature identity.";
        }
        WildsArchive.spent(mark);
        if (operator) LOG.log(System.Logger.Level.INFO, "Operator " + player.getUuid() + " released " + mark.serial() + " for " + mark.owner());
        return slot.replace(shell, next) ? "Released " + mark.occupant().replace('_',' ') + "."
            : "Released. An operator can clear the retired receipt.";
    }
}
