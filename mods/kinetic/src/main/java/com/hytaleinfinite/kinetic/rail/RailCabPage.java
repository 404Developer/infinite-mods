package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** The dashboard belongs to one mount session. Even a late packet cannot move a replacement car. */
final class RailCabPage extends BlockScreen {
    private static final List<String> BUTTONS = List.of("ReverseFast", "Reverse", "Brake", "Forward", "ForwardFast",
        "Whistle");
    private final RailRide ride;
    private volatile boolean hidden;

    RailCabPage(PlayerRef player, World world, RailRide ride) {
        super(player, world, new Vector3i(BlockPos.x(ride.pos), BlockPos.y(ride.pos), BlockPos.z(ride.pos)),
            "Pages/Infinite/Kinetic_Train_Controls.ui");
        this.ride = ride;
    }

    @Override
    protected boolean isThere() {
        if (hidden || ride.dashboard != this || !ride.valid() || !ride.driver || !ride.wagon.manual) return false;
        var rail = Railways.at(world, ride.pos);
        return rail != null && rail.car == ride.wagon;
    }

    @Override
    protected List<String> buttons() { return BUTTONS; }

    @Override
    protected void click(@Nonnull String button) {
        if ("Whistle".equals(button)) {
            if (world.getTick() >= ride.nextWhistle) {
                ride.nextWhistle = world.getTick() + Math.max(1, world.getTps());
                Railways.sound(world, ride.pos, "Whistle");
            }
            return;
        }
        int request = BUTTONS.indexOf(button) - 2;
        if (request < -2 || request > 2 || request == ride.throttle) return;
        if (request == 0 && ride.speed > 0 && world.getTick() >= ride.nextBrake) {
            ride.nextBrake = world.getTick() + Math.max(1, world.getTps() / 2);
            Railways.sound(world, ride.pos, "Brake");
        }
        ride.throttle = request;
    }

    @Override
    protected void show(@Nonnull View view) {
        for (int i = 0; i < 5; i++) view.visible("#Selected" + i, i == ride.throttle + 2);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        var car = ride.wagon;
        view.text("#Speed", Format.number(ride.speed) + " b/s");
        var heading = ride.throttle == 0 && car.phase == 0 && ride.direction < 0 ? car.in : car.out;
        view.text("#Direction", heading.name());
        String status;
        if (!car.status.isEmpty()) status = car.status;
        else if (ride.throttle == 0) status = car.phase == 0 ? "Parked · Esc to look around" : "Braking";
        else if (ride.direction != Integer.signum(ride.throttle)) status = "Braking to change direction";
        else status = (ride.direction > 0 ? "Forward" : "Reverse")
            + (Math.abs(ride.throttle) == 2 ? " · Fast" : " · Cruise") + " · Exit keeps rolling";
        view.text("#Status", status.length() > 42 ? status.substring(0, 41) + "…" : status);
    }

    boolean hidden() { return hidden; }

    @Override
    protected void closeButton() {
        if (isThere()) RailRiders.depart(ride);
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        hidden = true;
        super.onDismiss(ref, store);
    }
}
