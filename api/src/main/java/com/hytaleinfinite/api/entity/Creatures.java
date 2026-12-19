package com.hytaleinfinite.api.entity;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Players and creatures (not dropped items): finding those in a place, and hurting them. Call on the world's thread. */
public final class Creatures {
    /** The game's cause of damage for blows, taken for a cause it doesn't know. */
    private static final String PHYSICAL = "Physical";
    /** How far past a box to look for those who may reach into it: their size. */
    private static final double REACH = 2;

    private Creatures() {}

    /** The players and creatures any part of whom is in a box. */
    @Nonnull
    public static List<Ref<EntityStore>> touching(@Nonnull World world, @Nonnull Vector3d min, @Nonnull Vector3d max) {
        EntityModule entities = EntityModule.get();
        if (entities == null) {
            return List.of();
        }
        Store<EntityStore> store = world.getEntityStore().getStore();
        Vector3d low = new Vector3d(min).sub(REACH, REACH, REACH);
        Vector3d high = new Vector3d(max).add(REACH, REACH, REACH);
        List<Ref<EntityStore>> near = new ArrayList<>();
        store.getResource(entities.getPlayerSpatialResourceType()).getSpatialStructure().collectBox(low, high, near);
        store.getResource(entities.getEntitySpatialResourceType()).getSpatialStructure().collectBox(low, high, near);
        Set<Ref<EntityStore>> found = new LinkedHashSet<>();
        for (Ref<EntityStore> ref : near) {
            if (ref.isValid() && (store.getComponent(ref, Player.getComponentType()) != null || store.getComponent(ref, NPCComponent.getComponentType()) != null)
                && isIn(store, ref, min, max)) {
                found.add(ref);
            }
        }
        return List.copyOf(found);
    }

    /** Whether any part of a player or creature is in a box. */
    public static boolean isIn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull Vector3d min, @Nonnull Vector3d max) {
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            return false;
        }
        Vector3d at = transform.getPosition();
        BoundingBox bounds = store.getComponent(ref, BoundingBox.getComponentType());
        Box box = bounds == null ? null : bounds.getBoundingBox();
        return at.x + (box == null ? 0 : box.max.x) > min.x && at.x + (box == null ? 0 : box.min.x) < max.x
            && at.y + (box == null ? 0 : box.max.y) > min.y && at.y + (box == null ? 0 : box.min.y) < max.y
            && at.z + (box == null ? 0 : box.max.z) > min.z && at.z + (box == null ? 0 : box.min.z) < max.z;
    }

    /**
     * Moves a player or creature to a place at once, facing as they were: here at once, and by the
     * game's own teleport, which a player's game follows too. New in 0.5.
     */
    public static void put(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull Vector3d at) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        TransformComponent transform = ref.isValid() ? store.getComponent(ref, TransformComponent.getComponentType()) : null;
        if (transform == null) {
            return;
        }
        Rotation3f facing = transform.getRotation();
        transform.teleportPosition(at);
        boolean player = store.getComponent(ref, Player.getComponentType()) != null;
        store.putComponent(ref, Teleport.getComponentType(), player ? Teleport.createForPlayer(at, facing) : new Teleport(at, facing));
    }

    /** Whether someone is a player in creative mode, whom nothing in the world hurts. */
    public static boolean isCreative(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        Player player = store.getComponent(ref, Player.getComponentType());
        return player != null && player.getGameMode() == GameMode.Creative;
    }

    /**
     * Hurts a player or creature by {@code amount} of health (a player has 100), as one of the
     * game's or a mod's damage causes, by its id (or as a blow, if there's no such cause): its death
     * message says what killed them. Players in creative mode aren't hurt. Returns whether they were.
     */
    public static boolean hurt(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull String cause, float amount) {
        return hurt(world, ref, cause, amount, null);
    }

    /** Attribute a mechanical blow to its builder and honour the normal damage filter before charging a use. */
    public static boolean hurt(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull String cause, float amount,
                               @Nullable Ref<EntityStore> source) {
        return hurt(world, ref, cause, amount, source, null);
    }

    public static boolean hurt(World world, Ref<EntityStore> ref, String cause, float amount,
                               @Nullable Ref<EntityStore> source, @Nullable Consumer<Damage> prepare) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        if (!ref.isValid() || amount <= 0 || isCreative(store, ref)) {
            return false;
        }
        DamageCause kind = DamageCause.getAssetMap().getAsset(cause);
        if (kind == null) {
            kind = DamageCause.getAssetMap().getAsset(PHYSICAL);
        }
        if (kind == null) {
            return false;
        }
        if (source != null && (!source.isValid() || source.getStore() != store)) return false;
        var hit = new Damage(source == null ? Damage.NULL_SOURCE : new Damage.EntitySource(source), kind, amount);
        if (prepare != null) prepare.accept(hit);
        DamageSystems.executeDamage(ref, store, hit);
        return !hit.isCancelled() && hit.getAmount() > 0;
    }
}
