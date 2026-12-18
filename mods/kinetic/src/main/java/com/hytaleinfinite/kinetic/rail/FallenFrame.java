package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A persistent target under the displayed coach. It has no rail item or recipe of its own. */
final class FallenFrame {
    private static final String ID = "Kinetic_Derailed_Frame";

    private FallenFrame() {}

    static boolean remove(World world, long pos, Rail source) {
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        var car = source.car;
        source.car = null;
        // The normal break listener sees an empty rail. The saved frame is transferred only once.
        if (!Blocks.place(world, x(pos), y(pos), z(pos), ID, rotation)) {
            source.car = car;
            Railways.changed(world, pos, source);
            return false;
        }
        var target = Railways.at(world, pos);
        if (target == null || !target.wreck()) {
            // Never destroy freight if a world plugin removed the replacement component.
            source.car = car;
            var drops = RailWorkshopCargo.breakDrops(source);
            source.car = null;
            DroppedItems.scatter(world, x(pos), y(pos), z(pos), drops);
            return true;
        }
        target.receive(source, car);
        Railways.changed(world, pos, target);
        return true;
    }

    /** Clear the temporary target only after the entire consist is safe on new track. */
    static void clear(World world, long pos, Rail rail) {
        if (rail.wreck() && !rail.occupied() && Railways.at(world, pos) == rail) {
            Blocks.place(world, x(pos), y(pos), z(pos), "air", com.hytaleinfinite.api.world.Direction.UP);
        }
    }
}
