package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A noncollectible projection. Inventory, permissions and terrain are checked again on arrival. */
record PrintFlight(int index, ItemStack item, Vector3d from, Vector3d to, int duration, double rise, float yaw) {
    static PrintFlight fire(int index, String material, int x, int y, int z, Vector3i target, int interval) {
        var start = new Vector3d(x + .5, y + .96, z + .5);
        var end = new Vector3d(target.x + .5, target.y + .5, target.z + .5);
        double distance = start.distance(end);
        // Leave at least one recovery tick. A negative countdown would stall this job indefinitely.
        int duration = Math.min(interval - 1, Math.clamp(3 + (int) (distance / 4), 3, 13));
        float yaw = (float) Math.atan2(start.x - end.x, start.z - end.z);
        return new PrintFlight(index, new ItemStack(material), start, end, duration,
            Math.min(7, .48 + .065 * distance + .03 * duration * duration), yaw);
    }

    Vector3d point(double t) {
        return new Vector3d(from).lerp(to, t).add(0, 4 * rise * t * (1 - t), 0);
    }

    private static final String HEAD = "Kinetic_Print_Head";

    /** The bore points along the initial tangent, independent of the projectile's later descent. */
    ItemDisplays.Shown head(double recoil) {
        var direction = new Vector3d(to).sub(from).add(0, 4 * rise, 0);
        float pitch = (float) Math.atan2(direction.y, Math.hypot(direction.x, direction.z));
        var pivot = new Vector3d(from);
        if (direction.lengthSquared() > 1e-10) pivot.sub(direction.normalize(.075 * recoil));
        return new ItemDisplays.Shown(new ItemStack(HEAD), pivot, yaw, pitch, 1);
    }

    void show(World world, ItemDisplays displays, long pos, int remaining) {
        double t = Math.clamp((duration - remaining + .5) / duration, 0, 1);
        var at = point(t);
        var nozzle = head((1 - t) * (1 - t));
        if (!BlueprintPlan.loaded(world, (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z))) {
            displays.show(world, pos, nozzle);
            return;
        }
        double dy = to.y - from.y + 4 * rise * (1 - 2 * t);
        float pitch = (float) Math.atan2(dy, Math.hypot(to.x - from.x, to.z - from.z));
        displays.show(world, pos, nozzle, new ItemDisplays.Shown(item, at, yaw, pitch, .8f));
    }
}
