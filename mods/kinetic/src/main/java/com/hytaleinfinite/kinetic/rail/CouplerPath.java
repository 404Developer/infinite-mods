package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import java.util.Arrays;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Telescope steel sections between exposed sockets. Spare spans carry hinges, with one
 * brass lock on the middle hinge or the middle of the central span. */
final class CouplerPath {
    static final double REACH = 8 / 32.0;
    // A lock, two catches and enough pairs of 22-pixel sections to span five blocks.
    private static final int REEL_PAIRS = 4;
    static final int REEL_SLOTS = 3 + 2 * REEL_PAIRS;

    private static final class Models {
        static final ItemStack BAR = new ItemStack("Kinetic_Coupler_Bar", 1);
        static final ItemStack SLEEVE = new ItemStack("Kinetic_Coupler_Sleeve", 1);
        static final ItemStack JOINT = new ItemStack("Kinetic_Coupler_Joint", 1);
        static final ItemStack LOCK = new ItemStack("Kinetic_Coupler_Lock", 1);
        static final ItemStack HOOK = new ItemStack("Kinetic_Coupler_Hook", 1);
        static final ItemStack STANDARD = new ItemStack("Kinetic_Standard_Coupler_Lock", 1);
        static final ItemStack WIDE = new ItemStack("Kinetic_Wide_Coupler_Lock", 1);
    }

    private final Vector3d[] pins;
    private final double[] distance;
    private final int pitches;
    private final double middle, length;

    static int slots(int pitches) {
        return 3 * pitches + (pitches > 1 ? 2 : 0);
    }

    CouplerPath(Vector3d[] centers, Vector3d[] sockets, boolean buffers) {
        pins = buffers ? sockets : centers.clone();
        pitches = pins.length - 1;
        if (!buffers) {
            // Aim the ends through the swivel sockets. Back the bars into the frames along the
            // span to leave room to telescope, even when two bogies face across a sharp corner.
            pins[0] = new Vector3d(centers[0]).sub(centers[1]).normalize(REACH).add(sockets[0]);
            pins[pitches] = new Vector3d(centers[pitches]).sub(centers[pitches - 1]).normalize(REACH).add(sockets[1]);
        }
        distance = new double[pins.length];
        for (int i = 1; i <= pitches; i++) {
            distance[i] = distance[i - 1] + pins[i - 1].distance(pins[i]);
        }
        length = distance[pitches];
        middle = (distance[pitches / 2] + distance[(pitches + 1) / 2]) * .5;
    }

    boolean valid() {
        for (int i = 1; i <= pitches; i++) {
            double step = distance[i] - distance[i - 1];
            if (!(step > 0 && step <= 2)) return false;
        }
        return true;
    }

    /** A straight pull has exactly two sockets. The fixed-length steel sections telescope
     * into the frames as their gap closes. Keep three pixels of overlap between sections
     * and retire one only after its end is behind the buffer. */
    boolean reel(Shown[] parts, int gauge, double progress) {
        if (pitches != 1 || !(length >= 1 - 1e-6 && length <= 5 + 1e-6)) return false;
        double tip = REACH + (middle - REACH) * smooth(progress / .2);
        double caught = smooth((progress - .2) / .25);
        double lift = 4 / 32.0 * smooth((length - 1) / .45);
        parts[2] = pose(lockModel(gauge), tip, lift);
        parts[3] = caught == 1 ? null : hook(tip, false, caught, gauge == 0);
        parts[4] = caught == 1 ? null : hook(length - tip, true, caught, false);
        for (int i = 0; i < REEL_PAIRS; i++) {
            int slot = i == 0 ? 0 : 3 + 2 * i;
            double s = tip - REACH - i * 19 / 32.0;
            boolean bar = i % 2 == 0;
            parts[slot] = s < 0 ? null : pose(bar ? Models.BAR : Models.SLEEVE, s, 0);
            parts[slot + 1] = s < 0 ? null : pose(bar ? Models.SLEEVE : Models.BAR, length - s, 0);
        }
        return true;
    }

    /** Long frames leave two pixels of clearance per reserved axle cell. At rest the
     * housing alone fills the joint. Only extend rods into a gap beyond the housing. */
    boolean buffers(Shown[] parts, int gauge, Vector3d[] centers, int occupied, double progress,
                    double extension, double latched) {
        // At full reach the four clear rails are joined by the inset at each long buffer.
        double reach = CartWorks.couplingRange(gauge) - 1 + occupied * 2 / 32.0;
        if (pitches != 1 || !(length >= 0 && length <= reach + 1e-6)) return false;
        Arrays.fill(parts, null);
        boolean pulling = progress < 1;
        double tip = middle * (pulling ? smooth(progress / .2) : extension);
        // Tuck the hooks before the midpoint on the shorter two-rail approach.
        // Otherwise both hook tips linger inside the raised lock for a display frame.
        double caught = pulling ? smooth((progress - .2) / .2) : latched;
        double lift = 4 / 32.0 * (pulling ? smooth((length - occupied * 2 / 32.0) / .45) : 1 - latched);
        // Average the two outward tangents. Across a bend the tips may overlap or
        // nearly coincide, so taking the gap as the latch axis could turn it sideways.
        var axis = new Vector3d(pins[0]).sub(centers[0]).normalize()
            .add(new Vector3d(centers[1]).sub(pins[1]).normalize());
        if (axis.lengthSquared() < 1e-8) axis.set(centers[1]).sub(centers[0]);
        parts[2] = pose(lockModel(gauge), point(tip), axis, lift);
        if (length <= 10 / 32.0 || new Vector3d(pins[1]).sub(pins[0]).dot(axis) <= 0) return true;
        if (caught < 1) {
            parts[3] = hook(tip, false, caught, false);
            parts[4] = hook(length - tip, true, caught, false);
        }
        // Nest the last section at the buffer. Even when nearly closed it cannot
        // retract far enough to leave a contact through the nearest axle.
        for (int i = 0; i < REEL_PAIRS; i++) {
            double run = tip - i * 19 / 32.0;
            if (run <= (i == 0 ? 5 : 2) / 32.0) break;
            int slot = i == 0 ? 0 : 3 + 2 * i;
            double s = Math.max(0, run - 10 / 32.0);
            boolean bar = i % 2 == 0;
            parts[slot] = pose(bar ? Models.BAR : Models.SLEEVE, s, 0);
            parts[slot + 1] = pose(bar ? Models.SLEEVE : Models.BAR, length - s, 0);
        }
        return true;
    }

    private static double smooth(double x) {
        double t = Math.clamp(x, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static ItemStack lockModel(int gauge) {
        return gauge == 0 ? Models.LOCK : gauge == 1 ? Models.STANDARD : Models.WIDE;
    }

    void place(Shown[] parts, int gauge, double extension, double latched) {
        for (int i = 0; i < pitches; i++) {
            double a = distance[i], b = distance[i + 1];
            // Both rods are 22 pixels long. Leave about two pixels nested on a diagonal,
            // with the spare length sliding inside the sleeve on tighter bends.
            double inset = Math.max(8 / 32.0, (b - a) * .5 - 10 / 32.0);
            parts[2 * i] = section(Models.BAR, a + inset, extension);
            parts[2 * i + 1] = section(Models.SLEEVE, b - inset, extension);
            if (i != 0 && 2 * i != pitches) {
                parts[2 * pitches + i - 1] = section(Models.JOINT, a, extension);
            }
        }
        // Wider frames meet end to end. Their jaws catch the exposed outer cheeks on both sides.
        ItemStack lock = pitches > 1 ? Models.LOCK : lockModel(gauge);
        int slot = 3 * pitches - 1;
        parts[slot] = pose(lock, middle * extension, (1 - latched) * 4 / 32.0);
        if (pitches > 1) {
            // Each tip travels with its own half. The two catches fold inside the closed housing.
            parts[slot + 1] = latched == 1 ? null : hook(middle * extension, false, latched, true);
            parts[slot + 2] = latched == 1 ? null : hook(length - (length - middle) * extension, true, latched, false);
        } else if (parts.length > slot + 1) {
            Arrays.fill(parts, slot + 1, parts.length, null);
        }
    }

    /** Swing around the transverse pin three pixels aft of the casting centre. Mirroring both
     * yaw and grade puts the opposing claw on the other side of the bar, pointing inwards. */
    private Shown hook(double s, boolean reverse, double latched, boolean outside) {
        Shown tip = pose(Models.HOOK, s, 0);
        double yaw = tip.yaw(), pitch = tip.pitch();
        if (reverse) {
            yaw += yaw > 0 ? -Math.PI : Math.PI;
            pitch = -pitch;
        }
        double angle = (1 - latched) * Math.toRadians(52);
        double cheek = outside ? 2.75 + 3.75 * (1 - latched) : 2.75;
        // The reel catches tuck into the six-pixel central housing before the latch drops.
        double tuck = pitches == 1 ? latched : 0;
        cheek += (1.5 - cheek) * tuck;
        var offset = new Vector3d(cheek, 1 + 3 * tuck + 3 * Math.sin(angle), 3 * (1 - Math.cos(angle)))
            .div(32).rotateX(pitch).rotateY(yaw);
        return new Shown(Models.HOOK, offset.add(tip.at()), (float) yaw, (float) (pitch + angle), 2f);
    }

    /** The left and right assemblies slide out of their respective frames without stretching. */
    @Nullable
    private Shown section(ItemStack model, double target, double extension) {
        double shift = target < middle ? -middle : length - middle;
        double s = target + shift * (1 - extension);
        return s < 0 || s > length ? null : pose(model, s, 0);
    }

    private Shown pose(ItemStack model, double s, double lift) {
        Vector3d center = point(s);
        // Sample either side of the pin. The hinge bisects a bend, the rods align with each span.
        Vector3d axis = point(Math.min(length, s + .125)).sub(point(Math.max(0, s - .125)));
        return pose(model, center, axis, lift);
    }

    private static Shown pose(ItemStack model, Vector3d center, Vector3d axis, double lift) {
        double horizontal = Math.hypot(axis.x, axis.z);
        double yaw = axis.x == 0 ? (axis.z > 0 ? Math.PI : 0) : Math.atan2(-axis.x, -axis.z);
        double pitch = Math.atan2(axis.y, horizontal);
        if (lift != 0 && horizontal > 0) {
            double back = -lift * Math.sin(pitch) / horizontal;
            center.add(axis.x * back, lift * Math.cos(pitch), axis.z * back);
        }
        return new Shown(model, center, (float) yaw, (float) pitch, 2f);
    }

    private Vector3d point(double s) {
        int i = Arrays.binarySearch(distance, s);
        if (i >= 0) return new Vector3d(pins[i]);
        int end = -i - 1;
        double t = (s - distance[end - 1]) / (distance[end] - distance[end - 1]);
        return new Vector3d(pins[end - 1]).lerp(pins[end], t);
    }
}
