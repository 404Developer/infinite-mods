package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Keep the seat API and pivot asset used by Kinetic's moving seats and overhead chains. */
public final class PassengerMount {
    private static final ItemStack PIVOT = new ItemStack("Kinetic_Seat_Pivot", 1);
    private final com.hytaleinfinite.api.entity.PassengerMount seat;

    private PassengerMount(com.hytaleinfinite.api.entity.PassengerMount seat) { this.seat = seat; }

    public static boolean interrupted(Ref<EntityStore> ref) {
        return com.hytaleinfinite.api.entity.PassengerMount.interrupted(ref);
    }

    public static boolean available(World world, Ref<EntityStore> ref) {
        return available(world, ref, false);
    }

    public static boolean available(World world, Ref<EntityStore> ref, boolean allowCreature) {
        return com.hytaleinfinite.api.entity.PassengerMount.available(world, ref, allowCreature);
    }

    @Nullable
    public static PassengerMount attach(World world, Ref<EntityStore> rider, Vector3d feet, float yaw) {
        return attach(world, rider, feet, yaw, false);
    }

    @Nullable
    public static PassengerMount attach(World world, Ref<EntityStore> rider, Vector3d feet, float yaw, boolean allowCreature) {
        var seat = com.hytaleinfinite.api.entity.PassengerMount.attach(world, rider, feet, yaw, PIVOT, allowCreature);
        return seat == null ? null : new PassengerMount(seat);
    }

    public boolean valid() { return seat.valid(); }
    public boolean crouched() { return seat.crouched(); }
    public void follow(Vector3d feet, float heading) { seat.follow(feet, heading); }
    public boolean release(boolean disembark) { return seat.release(disembark); }
}
