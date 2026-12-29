package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Common checks for a temporary bed and for returning an animal to solid, dry ground. */
final class WildsSite {
    private WildsSite() {}

    static Vector3i at(long p) { return new Vector3i(x(p), y(p), z(p)); }

    static boolean near(World world, PlayerRef actor, long p) {
        var ref = actor.getReference();
        if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) return false;
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x(p)+.5, y(p)+.5, z(p)+.5) <= 36
            && ref.getStore().getComponent(ref, DeathComponent.getComponentType()) == null;
    }

    static boolean permits(Carry carry, long p, MachinePermissions.Kind kind, ItemStack item, String role) {
        var world = carry.world();
        var block = Blocks.type(world, x(p), y(p), z(p));
        if (block == null || !near(world, carry.player(), p)) return false;
        for (var side : Direction.ALL) {
            var contact = new MachinePermissions.Contact(world, carry.player().getUuid(), x(p), y(p), z(p), side, kind,
                item.getItemId(), block, item, role);
            if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return false;
        }
        return block == Blocks.type(world, x(p), y(p), z(p)) && near(world, carry.player(), p);
    }

    static boolean column(World w, int x, int y, int z, int height, boolean mat) {
        if (Fluids.fluid(w, x, y-1, z) != null) return false;
        boolean solid = false;
        for (var b : Blocks.boxes(w, x, y-1, z)) {
            if (b.min.x <= .01 && b.max.x >= .99 && b.min.z <= .01 && b.max.z >= .99
                    && Math.abs(b.max.y - 1) < .001) solid = true;
        }
        if (!solid) return false;
        for (int i = 0; i < height; i++) {
            var block = Blocks.type(w, x, y+i, z);
            if (block == null || Fluids.fluid(w, x, y+i, z) != null) return false;
            if (i == 0 && mat) {
                if (!Fitting.BEDROLL.id.equals(block.getId())) return false;
            } else if (!BlockType.EMPTY_KEY.equals(block.getId())) return false;
        }
        return true;
    }

    static boolean vacant(World world, int x, int y, int z, int width, int height, int length) {
        return Creatures.touching(world, new Vector3d(x, y, z), new Vector3d(x+width, y+height, z+length)).isEmpty();
    }
}
