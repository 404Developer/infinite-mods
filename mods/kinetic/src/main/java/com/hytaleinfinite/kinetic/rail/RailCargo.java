package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.mobile.CargoPage;
import com.hytaleinfinite.kinetic.mobile.MobileAccess;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Keep access with the physical cargo that was clicked, even as the wagon crosses rail joints. */
record RailCargo(World world, Wagon wagon, RailSeat target, WagonBody body,
                 RailWorkshopCargo cargo) implements CargoPage.Manifest {
    static boolean tank(String id) { return MobileWorkshop.TANK.equals(id) || KineticTank.BLOCK.equals(id); }

    static boolean accessible(String id) {
        return tank(id) || MobileWorkshop.CHEST.equals(id) || RailWorkshopCargo.ordinary(id) && BlockMotion.activeStorage(id) == null;
    }

    static boolean use(World world, Ref<EntityStore> actor, Wagon car, RailSeat target,
                       CommandBuffer<EntityStore> entities, InteractionContext context) {
        if (target.part() == null || car.workshop == null || !accessible(target.id())) return false;
        var first = car.workshop.hold(target.part());
        if (first == null) return false;
        var manifest = new RailCargo(world, car, target, car.body, car.workshop);
        if (first.tank()) {
            if (manifest.center() == null || !MobileAccess.useTank(entities, context, first)) return false;
            manifest.changed();
            return true;
        }
        // Let the interaction command buffer flush before sending a page.
        world.execute(() -> {
            if (!actor.isValid() || actor.getStore() != world.getEntityStore().getStore() || manifest.center() == null) return;
            var store = actor.getStore();
            var ref = store.getComponent(actor, PlayerRef.getComponentType());
            var player = store.getComponent(actor, Player.getComponentType());
            if (ref == null || player == null || !actor.equals(ref.getReference())) return;
            long pos = car.displayPos;
            var at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            var page = CargoPage.aboard(ref, world, at, manifest, car.holds(), first);
            if (page != null) player.getPageManager().openCustomPage(actor, store, page);
        });
        return true;
    }

    @Override @Nullable public Vector3d center() {
        long pos = wagon.displayPos;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.car != wagon || wagon.body != body || wagon.workshop != cargo
            || wagon.derailed || body == null || body.standing != 0
            || wagon.fromGate && GateTransit.views(world).hidden(wagon)) return null;
        var frame = WagonPose.loadedBody(world, pos, wagon);
        var part = target.part();
        return frame == null || part == null ? null : frame.center(part.dx(), part.dy(), part.dz(), body.forward());
    }

    @Override public void changed() {
        long pos = wagon.displayPos;
        var rail = Railways.at(world, pos);
        if (rail != null && rail.car == wagon && wagon.workshop == cargo) Railways.changed(world, pos, rail);
    }
}
