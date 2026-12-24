package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.companionblockspawner.CompanionBlockSpawnerPlugin;
import com.hypixel.hytale.builtin.companionblockspawner.CompanionSpawnerMarkerReference;
import com.hypixel.hytale.builtin.deployables.DeployablesPlugin;
import com.hypixel.hytale.builtin.deployables.component.DeployableOwnerComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.attitude.Attitude;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentDisplayName;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.flock.FlockMembership;
import com.hypixel.hytale.server.flock.FlockPlugin;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.components.SpawnMarkerReference;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.hypixel.hytale.server.npc.role.support.WorldSupport;
import com.hypixel.hytale.server.spawning.SpawningPlugin;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.accelerator.RiftTransit;
import com.hytaleinfinite.circuitry.companion.Growth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Per-site protection, consent checks and damage cadence shared by the opt-in machine hazards. */
public final class MachineContact {
    public enum Area {
        RIFT(Accelerators.RIFT, .25, "circuitry.accelerator.contactNear"),
        ROLLERS("Circuitry_Pulverizer", .5, "circuitry.pulverizer.contactNear");

        private final String action, notice;
        private final double interval;

        Area(String action, double interval, String notice) {
            this.action = action;
            this.interval = interval;
            this.notice = notice;
        }
    }

    private final Area area;
    private final Map<UUID, Double> recent = new HashMap<>();
    private final Set<UUID> warned = new HashSet<>();
    private double elapsed, nextNotice;

    public MachineContact(Area area) { this.area = area; }

    /** A live owner, exact site and fresh permissions are required for each physical hit. */
    public void tick(World world, long pos, UUID owner, BooleanSupplier active) {
        var actor = FieldImpact.actor(world, owner);
        if (actor == null) {
            warned.clear();
            return;
        }
        elapsed += 1.0 / Math.max(1, world.getTps());
        if (elapsed >= nextNotice) {
            nextNotice = elapsed + .25;
            warn(world, pos);
        }
        recent.values().removeIf(expiry -> expiry <= elapsed);
        if (!active.getAsBoolean()) return;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var low = new Vector3d(x - .05, area == Area.ROLLERS ? y + .78 : y, z - .05);
        var high = new Vector3d(x + 1.05, y + 1.15, z + 1.05);
        for (var target : Creatures.touching(world, low, high)) {
            if (!target.isValid()) continue;
            var id = target.getStore().getComponent(target, UUIDComponent.getComponentType());
            if (id == null || recent.containsKey(id.getUuid())) continue;
            String role = eligible(world, pos, actor, target);
            if (role == null) continue;
            recent.put(id.getUuid(), elapsed + area.interval);
            if (!active.getAsBoolean() || !attack(world, pos, owner, role)
                    || !FieldImpact.use(world, pos, owner, area.action, role)
                    || !attack(world, pos, owner, role)
                    || !active.getAsBoolean() || !actor.equals(FieldImpact.actor(world, owner))
                    || !role.equals(eligible(world, pos, actor, target))
                    || target.getStore().getComponent(target, UUIDComponent.getComponentType()) != id) continue;
            var stats = target.getStore().getComponent(target, EntityStatMap.getComponentType());
            var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            if (hp == null || !(hp.get() > 0) || !Float.isFinite(hp.getMax())) continue;
            // Own contact is a volunteered environmental hazard. Every other hit has an accountable source.
            float damage = area == Area.ROLLERS ? 1 : Math.clamp(hp.getMax() * 4, 100f, 1_000_000f);
            Creatures.hurt(world, target, "Physical", damage, target.equals(actor) ? null : actor);
        }
    }

    private boolean attack(World world, long pos, UUID owner, String role) {
        return FieldImpact.permitted(world, pos, pos, owner, Kind.ATTACK, area.action, role)
            && (area == Area.RIFT || FieldImpact.permitted(world, pos, BlockPos.offset(pos, 0, 1, 0),
                owner, Kind.ATTACK, area.action, role));
    }

    private void warn(World world, long pos) {
        var centre = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        var nearby = new HashSet<UUID>();
        for (var viewer : world.getPlayerRefs()) {
            var ref = viewer.getReference();
            if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) continue;
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (body == null || body.getPosition().distanceSquared(centre) > 64) continue;
            nearby.add(viewer.getUuid());
            if (warned.add(viewer.getUuid())) viewer.sendMessage(Message.translation(area.notice)
                .param("point", BlockPos.toString(pos)));
        }
        warned.retainAll(nearby);
    }

    @Nullable private String eligible(World world, long pos, Ref<EntityStore> actor, Ref<EntityStore> target) {
        var store = world.getEntityStore().getStore();
        if (!target.isValid() || target.getStore() != store
                || store.getComponent(target, Invulnerable.getComponentType()) != null
                || store.getComponent(target, DeathComponent.getComponentType()) != null) return null;
        var body = store.getComponent(target, TransformComponent.getComponentType());
        if (body == null || body.isSectionLoadPending() || !body.getPosition().isFinite()) return null;
        var feet = body.getPosition();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        // An overlapping arm or a spectator in the next cell does not count as a step.
        if (Math.floor(feet.x) != x || Math.floor(feet.z) != z) return null;
        if (area == Area.ROLLERS) {
            // The model has a 0.8281-high centre and a full-block rim.
            if (feet.y < y + .80 || feet.y > y + 1.05 || feet.distanceSquared(x + .5, y + 1, z + .5) > .7) return null;
        } else if (Math.floor(feet.y) != y) return null;
        var player = store.getComponent(target, Player.getComponentType());
        if (player != null) {
            if (player.getGameMode() != GameMode.Adventure || player.hasSpawnProtection() || !RiftTransit.available(target)
                    || !target.equals(actor) && !world.getWorldConfig().isPvpEnabled()) return null;
            return target.equals(actor) ? "Owner" : "Player";
        }
        if (Growth.of(target) != null || !unowned(world, target)) return null;
        for (var type : InventoryComponent.EVERYTHING) {
            if (loaded(store.getComponent(target, type))) return null;
        }
        // Hytale's EVERYTHING group covers hotbar, storage, utility, armour and backpack only.
        if (loaded(store.getComponent(target, InventoryComponent.Tool.getComponentType()))
                || loaded(store.getComponent(target, InventoryComponent.AbilitySlots.getComponentType()))
                || loaded(store.getComponent(target, InventoryComponent.RuneBag.getComponentType()))) return null;
        return store.getComponent(target, NPCComponent.getComponentType()).getRoleName();
    }

    private static boolean loaded(@Nullable InventoryComponent items) {
        return items != null && (items.getInventory() == null || !items.getInventory().isEmpty());
    }

    private static boolean unowned(World world, Ref<EntityStore> ref) {
        if (unclaimed(world, ref) == null) return false;
        var npc = ref.getStore().getComponent(ref, NPCComponent.getComponentType());
        return npc != null && ref.getStore().getComponent(ref, ItemComponent.getComponentType()) == null
            && wild(world, ref, npc, true);
    }

    @Nullable public static UUIDComponent unclaimed(World world, Ref<EntityStore> ref) {
        if (!ref.isValid() || ref.getStore() != world.getEntityStore().getStore() || PassengerMount.interrupted(ref)) return null;
        var store = ref.getStore();
        var identity = store.getComponent(ref, UUIDComponent.getComponentType());
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        if (identity == null || body == null || body.isSectionLoadPending() || !body.getPosition().isFinite()
                || store.getComponent(ref, Player.getComponentType()) != null
                || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) != null
                || store.getComponent(ref, Invulnerable.getComponentType()) != null
                || DeployablesPlugin.get() != null && store.getComponent(ref, DeployableOwnerComponent.getComponentType()) != null) return null;
        return identity;
    }

    public static boolean wild(World world, Ref<EntityStore> ref, NPCComponent npc, boolean hostile) {
        var store = ref.getStore();
        if (!PassengerMount.available(world, ref, true) || npc.isPlayingDespawnAnim() || npc.getRoleName() == null
                || npc.getRole() == null || npc.getRole().isRoleChangeRequested() || npc.getRole().isInvulnerable()
                || store.getComponent(ref, PersistentDisplayName.getComponentType()) != null
                || store.getComponent(ref, Nameplate.getComponentType()) != null
                || SpawningPlugin.get() != null && store.getComponent(ref, SpawnMarkerReference.getComponentType()) != null
                || CompanionBlockSpawnerPlugin.get() != null
                    && store.getComponent(ref, CompanionSpawnerMarkerReference.getComponentType()) != null) return false;
        var role = npc.getRoleName().toLowerCase(Locale.ROOT);
        if (role.contains("tamed") || role.contains("companion") || role.startsWith("pet_")) return false;
        var plugin = NPCPlugin.get();
        if (plugin == null || !plugin.hasRoleName(npc.getRoleName())) return false;
        var builder = plugin.tryGetCachedValidRole(plugin.getIndex(npc.getRoleName()));
        var senses = store.getComponent(ref, WorldSupport.getComponentType());
        if (builder == null || !builder.isSpawnable() || senses == null) return false;
        var attitude = senses.getDefaultPlayerAttitude();
        if (attitude != Attitude.NEUTRAL && attitude != Attitude.IGNORE
                && !(hostile && attitude == Attitude.HOSTILE)) return false;
        var flock = FlockPlugin.get() == null ? null : store.getComponent(ref, FlockMembership.getComponentType());
        if (flock != null && (flock.getFlockId() != null || flock.getFlockRef() != null)) return false;
        // Rebinding marks can describe an absent owner. Active marks can point into the old world's store.
        var marks = store.getComponent(ref, MarkedEntitySupport.getComponentType());
        if (marks != null) for (int i = 0; i < marks.getMarkedEntitySlotCount(); i++) {
            if (marks.hasMarkedEntityInSlot(i) || marks.isRebindSlot(i)) return false;
        }
        return true;
    }
}
