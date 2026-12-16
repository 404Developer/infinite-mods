package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import java.util.BitSet;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** One viewer's proposed locations. Actual placement always checks the live world again. */
final class BlueprintPreview {
    static final String OUTLINE = "Kinetic_Blueprint_Outline";
    private static final String OBSTRUCTION = "Infinite_Outline_In_The_Way";
    private static final int REFRESH = 36;
    private static final int BATCH = Math.ceilDiv(4 * BlueprintPlan.MAX_BLOCKS, REFRESH);

    final PlayerRef viewer;
    final BlueprintPlan layout;
    final BitSet present = new BitSet();
    private final Vector3i origin;
    private int age;
    private int lastObstruction = -4;

    BlueprintPreview(PlayerRef viewer, BlueprintPlan layout, int x, int y, int z) {
        this.viewer = viewer;
        this.layout = layout;
        origin = new Vector3i(x, y, z);
    }

    /** Authorization ends with this visit. It is never reconstructed from a saved player identifier. */
    @Nullable
    static Ref<EntityStore> nearby(World world, PlayerRef player, int x, int y, int z, int range) {
        var ref = player.getReference();
        var store = world.getEntityStore().getStore();
        if (ref == null || !ref.isValid() || ref.getStore() != store
                || store.getComponent(ref, PlayerRef.getComponentType()) != player
                || store.getComponent(ref, Player.getComponentType()) == null
                || store.getComponent(ref, DeathComponent.getComponentType()) != null) return null;
        var transform = store.getComponent(ref, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= range * range
            ? ref : null;
    }

    Vector3i target(int index) {
        var cell = layout.cells().get(index);
        return new Vector3i(origin).add(cell.x(), cell.y(), cell.z());
    }

    boolean matches(World world, int index, Vector3i at) {
        var cell = layout.cells().get(index);
        var type = Blocks.type(world, at.x, at.y, at.z);
        return type != null && type.getId().equals(cell.item())
            && (type.getVariantRotation() == VariantRotation.None
                || Blocks.rotation(world, at.x, at.y, at.z).equals(cell.rotation()));
    }

    /** Existing matching blocks cost nothing. Never promise permission until the live placement event. */
    String scan(World world) {
        present.clear();
        String problem = "";
        for (int i = 0; i < layout.cells().size(); i++) {
            var at = target(i);
            if (!BlueprintPlan.loaded(world, at.x, at.y, at.z)) {
                problem = "Keep the full site loaded";
            } else if (matches(world, i, at)) {
                present.set(i);
            } else if (Blocks.type(world, at.x, at.y, at.z) != BlockType.EMPTY
                    || Fluids.fluid(world, at.x, at.y, at.z) != null) {
                if (problem.isEmpty()) problem = "Blocked at " + coordinates(at);
            }
        }
        if (!problem.isEmpty()) lastObstruction = age;
        return problem;
    }

    /** Repeated clicks on an obstructed site cannot trigger a full scan every packet. */
    boolean canRecheck() {
        return age - lastObstruction >= 4;
    }

    static String coordinates(Vector3i at) {
        return at.x + ", " + at.y + ", " + at.z;
    }

    /** Spread large drawings across frames. Only the player who pressed Preview gets the outlines. */
    boolean show(World world, Ref<EntityStore> player) {
        int first = (age % REFRESH) * BATCH;
        for (int i = first; i < Math.min(first + BATCH, layout.cells().size()); i++) {
            var at = target(i);
            if (!BlueprintPlan.loaded(world, at.x, at.y, at.z)) continue;
            present.set(i, matches(world, i, at));
            if (present.get(i)) continue;
            boolean clear = BlockMotion.clear(world, BlockPos.pack(at.x, at.y, at.z));
            ParticleUtil.spawnParticleEffect(clear ? OUTLINE : OBSTRUCTION,
                new Vector3d(at.x + .5, at.y + .5, at.z + .5), List.of(player), player.getStore());
        }
        return ++age < 12 * REFRESH;
    }
}
