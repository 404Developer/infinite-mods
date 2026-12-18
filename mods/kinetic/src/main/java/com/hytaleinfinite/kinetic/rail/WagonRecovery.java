package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.BitSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** An explicit station choice after a blocked lowering. The confirmation belongs to this exact layout. */
record WagonRecovery(long pivot, Wagon owner, WagonBody body, int turns, BitSet blocked) {
    @Nullable static WagonRecovery preview(World world, long pos, Rail rail) {
        var car = rail.car;
        if (car == null || !car.parked || car.spacer || !WagonAssembly.ready(world)) return null;
        if (car.body == null && car.buddy != 0) {
            var train = Train.find(world, pos, rail);
            var mate = train == null ? null : train.buddy(car);
            if (mate == null) return null;
            car = mate.wagon();
            pos = mate.pos();
        }
        var layout = car.body;
        if (layout == null || layout.standing != 0 || !RailWorkshopCargo.matches(layout, car.workshop)) return null;
        int turns = layout.turns(car.bodyFacing());
        int n = layout.layout.size();
        var blocked = new BitSet(n);
        var available = new LongOpenHashSet();
        long[][] occupied = new long[n][];
        for (int i = 0; i < n; i++) {
            var part = layout.layout.get(i);
            long origin = part.at(pos, turns);
            var shape = WagonFurniture.shape(part.id(), part.turned(turns));
            occupied[i] = new long[shape.length];
            for (int j = 0; j < shape.length; j++) {
                long shift = shape[j];
                long p = offset(origin, x(shift), y(shift), z(shift));
                occupied[i][j] = p;
                var type = Blocks.type(world, x(p), y(p), z(p));
                if (type == null || type.isUnknown() || Fluids.fluid(world, x(p), y(p), z(p)) != null
                    || BlockMotion.occupied(world, p)) return null;
                if (type == BlockType.EMPTY || BlockMotion.surface(world, p) != null) continue;
                // An unavailable section, creature, liquid or unsafe mechanism is never a recovery target.
                if (type.getMaterial() != BlockMaterial.Solid || !BlockMotion.intact(world, p)) return null;
                blocked.set(i);
            }
            if (!blocked.get(i)) for (long p : occupied[i]) available.add(p);
        }
        if (blocked.isEmpty()) return null;
        // A dependent fitting or inventory cannot be installed onto the obstructing block.
        boolean changed;
        do {
            changed = false;
            for (int i = 0; i < n; i++) {
                if (blocked.get(i)) continue;
                var part = layout.layout.get(i);
                var type = BlockType.getAssetMap().getAsset(part.id());
                long origin = part.at(pos, turns);
                if (type == null || type.isUnknown()) return null;
                boolean fits = !BlockMotion.fixture(type) || BlockMotion.backed(type,
                    RotationTuple.get(part.turned(turns)), origin, available::contains);
                if (BlockMotion.storageTemplate(type) != null || WagonFurniture.accepts(type) && type.hasSupport()) {
                    for (long p : occupied[i]) if (y(p) == y(origin) && !available.contains(offset(p, Direction.DOWN))) fits = false;
                }
                if (!fits) {
                    for (long p : occupied[i]) available.remove(p);
                    blocked.set(i);
                    changed = true;
                }
            }
        } while (changed);
        return new WagonRecovery(pos, car, layout, turns, blocked);
    }

    int recover(World world, long pos, Rail rail, PlayerRef player) {
        if (!equals(preview(world, pos, rail))) return -4;
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()) return -4;
        var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || !pose.getPosition().isFinite()) return -4;
        var at = pose.getPosition();
        var drops = RailWorkshopCargo.drops(owner, blocked);
        if (drops.isEmpty()) return -4;
        int n = CarriageAssembly.attach(world, pos, true, this);
        if (n > 0) DroppedItems.scatter(world, (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z), drops);
        return n;
    }

    /** Preserve each surviving face, including separate groups on opposite sides of a missing block. */
    int glue(World world, long[] positions, int[] edges) {
        int[] indices = new int[body.glued()];
        long[] kept = new long[indices.length];
        int size = 0;
        for (int i = 0; i < indices.length; i++) {
            if (blocked.get(i)) continue;
            indices[i] = size;
            kept[size++] = positions[i];
        }
        int[] filtered = new int[edges.length];
        int length = 0;
        for (int i = 0; i < edges.length; i += 2) {
            int a = edges[i], b = edges[i + 1];
            if (blocked.get(a) || blocked.get(b)) continue;
            filtered[length++] = indices[a];
            filtered[length++] = indices[b];
        }
        return length == 0 ? 0 : Bonds.restore(world, Arrays.copyOf(kept, size), Arrays.copyOf(filtered, length));
    }
}
