package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;

/** Physical pieces of one display slot. The same native contacts follow the prop through bends,
 * inclines and reversals. A slot always carries the same model for the lifetime of a link. */
final class CouplerContacts {
    private static final Box[] BAR = {box(0, 2, 2, 11)};
    private static final Box[] SLEEVE = {box(0, 3, 3, 11)};
    private static final Box[] JOINT = {box(0, 4, 4, 5)};
    private static final Box[] LOCK = {box(0, 6, 5, 5)};
    private static final Box[] HOOK = {box(0, 1.5, 3, 5)};
    private static final Box[] STANDARD = jaws(30);
    private static final Box[] WIDE = jaws(40);

    // The displayed shaft pivots through its centre. Platform shapes measure Y from the base.
    private static Box box(double x, double dx, double dy, double dz) {
        return new Box((x - dx) / 32, .5 - dy / 32, -dz / 32, (x + dx) / 32, .5 + dy / 32, dz / 32);
    }

    // Leave the air above and below the slender tie clear, even on a three-block-wide chassis.
    private static Box[] jaws(double reach) {
        return new Box[]{box(0, 3, 5, 5), box(0, reach, 1, 1),
            box(-reach - 2.5, 2.5, 5, 5), box(reach + 2.5, 2.5, 5, 5)};
    }

    private final Box[] shape;
    private final RailPlatforms.Contact[] contacts;
    private Shown last;
    private WagonPose pose;

    CouplerContacts(Shown part) {
        shape = switch (part.item().getItemId()) {
            case "Kinetic_Coupler_Bar" -> BAR;
            case "Kinetic_Coupler_Sleeve" -> SLEEVE;
            case "Kinetic_Coupler_Joint" -> JOINT;
            case "Kinetic_Coupler_Lock" -> LOCK;
            case "Kinetic_Coupler_Hook" -> HOOK;
            case "Kinetic_Standard_Coupler_Lock" -> STANDARD;
            case "Kinetic_Wide_Coupler_Lock" -> WIDE;
            default -> throw new IllegalArgumentException(part.item().getItemId());
        };
        contacts = new RailPlatforms.Contact[shape.length];
        for (int i = 0; i < contacts.length; i++) contacts[i] = new RailPlatforms.Contact();
    }

    void move(World world, Shown part) {
        if (part != last) {
            var p = part.at();
            pose = new WagonPose(p.x, p.y, p.z, -Math.sin(part.yaw()), -Math.cos(part.yaw()), part.pitch());
            last = part;
        }
        for (int i = 0; i < contacts.length; i++) {
            contacts[i].move(world, pose, Direction.NORTH, shape[i]);
        }
    }

    void collect(World world, List<Ref<EntityStore>> refs) {
        for (var contact : contacts) contact.collect(world, refs);
    }

    void remove(World world) {
        for (var contact : contacts) contact.remove(world);
    }
}
