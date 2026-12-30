package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.BlockPos.*;

/** The liquid and charge readings follow the pack being viewed, including an inner pack. */
final class PackGauges {
    private PackGauges() {}

    /** One pair of non-pickable, unlabelled models per fitted placement. The actual fittings stay inside. */
    static final class Badges {
        private long shownRevision = -1;
        private Direction facing;
        private int count;

        void update(ItemDisplays displays, World world, long pos, PlacedPack owner) {
            var rotation = Blocks.rotation(world,x(pos),y(pos),z(pos));
            var front = Direction.SOUTH.toWorld(rotation);
            if (shownRevision==owner.cargoRevision() && facing==front && live(displays,world,pos)) return;
            facing = front;
            shownRevision = owner.cargoRevision();
            var bag = Pack.read(owner.slot().get());
            var badges = new ArrayList<ItemDisplays.Shown>(2);
            if (bag!=null) {
                var left = Direction.EAST.toWorld(rotation);
                badge(badges,bag,Fitting.TANK,pos,left,front);
                badge(badges,bag,Fitting.CELL,pos,left.opposite(),front);
            }
            count = badges.size();
            // An empty replacement at the same position must also clear the previous pair.
            displays.show(world,pos,badges.toArray(ItemDisplays.Shown[]::new));
        }

        private boolean live(ItemDisplays displays, World world, long pos) {
            for (int i=0; i<count; i++) if (displays.live(world,pos,i)==null) return false;
            return true;
        }

        private void badge(List<ItemDisplays.Shown> badges, Pack bag, Fitting type, long pos,
                           Direction side, Direction front) {
            short slot = type.index(bag.sockets());
            if (slot<0) return;
            var fitting = bag.sockets().getItemStack(slot);
            // Place the small plate on the outer wall of each canvas pocket. Never copy any metadata.
            var at = new Vector3d(x(pos)+.5+side.dx*.36+front.dx*.25, y(pos)+.08,
                z(pos)+.5+side.dz*.36+front.dz*.25);
            var yaw = (float)Math.atan2(-front.dx,-front.dz);
            badges.add(new ItemDisplays.Shown(new ItemStack(fitting.getItemId()),at,yaw,.32f));
        }
    }

    /** Reserve a single lit notch for trace amounts and all ten for full. */
    static int notches(long stored, int capacity) {
        if (stored <= 0 || capacity <= 0) return 0;
        if (stored >= capacity) return 10;
        return Math.clamp(stored * 10 / capacity, 1, 9);
    }

    static void draw(BlockScreen.View view, Pack bag) {
        draw(view, "#PackLiquid", PackUnit.of(bag,Fitting.TANK));
        draw(view, "#PackPower", PackUnit.of(bag,Fitting.CELL));
    }

    private static void draw(BlockScreen.View view, String key, PackUnit unit) {
        view.visible(key+"Gauge", unit != null);
        if (unit == null) return;
        view.text(key, unit.stored + (unit.tank() ? " mB" : " E"));
        int count = notches(unit.stored, unit.capacity());
        for (int i=0; i<10; i++) view.visible(key+i, i<count);
    }
}
