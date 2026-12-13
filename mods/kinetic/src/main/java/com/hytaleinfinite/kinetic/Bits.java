package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3d;

/**
 * Bits of things thrown about as a machine works at them, as a mixer stirs or crushing wheels
 * crush: a particle system each machine has of its own, coloured as what it works at.
 */
public final class Bits {
    /** How far from where bits are thrown players see them, in blocks. */
    public static final double RANGE = 40;
    /** The colour of bits of a thing that isn't a block with a colour of its own. */
    private static final Color PLAIN = new Color((byte) 0xd8, (byte) 0xc0, (byte) 0x90);

    private Bits() {}

    /** Throws bits of a thing about at a place, with a machine's particle system. */
    public static void spawn(@Nonnull World world, @Nonnull String system, @Nonnull Vector3d at, @Nonnull ItemStack stack) {
        List<Ref<EntityStore>> near = near(world, at);
        if (!near.isEmpty()) {
            ParticleUtil.spawnParticleEffect(system, at, 0, 0, 0, 1, tint(stack), near, world.getEntityStore().getStore());
        }
    }

    /** The colour of bits of a thing: its block's, if it's a block with one; otherwise a plain one. */
    @Nonnull
    public static Color tint(@Nonnull ItemStack stack) {
        Item item = stack.getItem();
        if (item != null && item.hasBlockType()) {
            BlockType block = BlockType.getAssetMap().getAsset(item.getBlockId());
            Color color = block == null ? null : block.getParticleColor();
            if (color != null) {
                return color;
            }
        }
        return PLAIN;
    }

    /** The players near enough a place to see bits thrown there. */
    @Nonnull
    public static List<Ref<EntityStore>> near(@Nonnull World world, @Nonnull Vector3d at) {
        List<Ref<EntityStore>> near = new ArrayList<>();
        for (PlayerRef player : world.getPlayerRefs()) {
            Ref<EntityStore> ref = player.getReference();
            Transform transform = player.getTransform();
            Vector3d where = transform == null ? null : transform.getPosition();
            if (ref != null && ref.isValid() && where != null && where.distanceSquared(at) < RANGE * RANGE) {
                near.add(ref);
            }
        }
        return near;
    }
}
