package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Non-persistent views of a wheel's spans, tracer links and hook. No parcel data goes to these entities. */
public final class ChainDisplays {
    public static final String SPAN = "Kinetic_Conveyor_Span";
    public static final String LINK = "Kinetic_Conveyor_Link";
    public static final String HOOK = "Kinetic_Conveyor_Hook";
    public static final String LARGE = "Kinetic_Conveyor_Large_Hook";
    public static final String LOAD = "Kinetic_Conveyor_Load_Hook";
    private static final ItemDisplays DISPLAYS = new ItemDisplays();
    static final double RADIUS = 10.0 / 32;
    private static final double BEND = Math.PI * RADIUS;

    private int layout = -1;
    private final long[] built = new long[4];
    private long position;
    private int spans;
    private Shown[] parts;
    private int slots;
    private ItemStack marker;
    private final java.util.Map<String, ItemStack> crates = new java.util.HashMap<>();
    private double travel;
    private float rate;
    private String variant;
    private long changed;
    private KineticNetworks.Node drive;

    static void keep(World world, long[] positions) {
        DISPLAYS.keep(world, positions);
    }

    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z).stream().filter(s -> !ItemStack.isEmpty(s)).toList();
    }

    static double step(World world, float rpm) {
        return Math.abs(rpm) / (18.0 * Math.max(1, world.getTps()));
    }

    /** Follow both tangent runs and the two semicircles around the wheels without jumping at a seam. */
    private Shown tracer(Site at, int side, double offset) {
        double length = at.node().length(side), half = length + BEND, lap = half * 2;
        double position = (travel + offset) % lap;
        if (position < 0) position += lap;
        boolean returning = position >= half;
        if (returning) position -= half;
        double angle = Math.max(0, position - length) / RADIUS;
        double along = Math.min(length, position) + RADIUS * Math.sin(angle);
        double across = RADIUS * Math.cos(angle);
        var span = at.node().spans[side];
        Vector3d point = span.point(at, returning ? length - along : along, returning ? -across : across);
        if (marker == null) marker = new ItemStack(LINK, 1);
        return new Shown(marker, point, span.yaw() + (float) angle, angle == 0 ? span.pitch() : 0, 2f);
    }

    private void assemble(Site at, int mask) {
        layout = mask;
        System.arraycopy(at.node().links, 0, built, 0, built.length);
        position = at.pos();
        int size = 0;
        for (int i = 0; i < 4; i++) {
            if ((mask & 1 << i) != 0) size += at.node().spans[i].pieces();
        }
        slots = Math.max(at.node().capacity(), at.node().loadCount());
        parts = new Shown[size + Integer.bitCount(mask) * 2 + slots];
        spans = 0;
        ItemStack link = new ItemStack(SPAN, 1);
        for (int i = 0; i < 4; i++) {
            if ((mask & 1 << i) == 0) continue;
            var span = at.node().spans[i];
            // Split the sub-block remainder between the two hubs, keeping the eyes of each
            // one-block model aligned with the next and preserving the distance between strands.
            double first = .5 + (span.length() - span.pieces()) * .5;
            for (int j = 0; j < span.pieces(); j++) {
                parts[spans++] = new Shown(link, span.point(at, first + j, 0), span.yaw(), span.pitch(), 2f);
            }
        }
    }

    @Nullable
    public static Vector3d hook(World world, int x, int y, int z) {
        var c = ChainNode.at(world, x, y, z);
        return c == null || c.hooks.isEmpty() ? null
            : attachment(new Site(world, BlockPos.pack(x, y, z), c), c.hooks.getFirst());
    }

    private static Vector3d attachment(Site at, ChainHook hook) {
        if (hook.exit < 0 || at.node().spans[hook.exit] == null) {
            double angle = at.node().visuals.travel / RADIUS;
            return new Vector3d(at.x() + .5 + Math.sin(angle) * RADIUS, at.y() + 20.0 / 32,
                at.z() + .5 + Math.cos(angle) * RADIUS);
        }
        double across = hook.strand < 0 ? -RADIUS : RADIUS;
        return at.node().spans[hook.exit].point(at, hook.distance, across);
    }

    void draw(Site at, int visible, String state) {
        var c = at.node();
        int available = visible;
        for (int i = 0; i < 4; i++) if (c.links[i] <= 0) visible &= ~(1 << i);
        boolean rebuilt = visible != layout || position != at.pos() || !java.util.Arrays.equals(c.links, built);
        if (rebuilt || c.loadCount() > slots) assemble(at, visible);
        if (c.rpm != 0) travel += Math.copySign(step(at.world(), c.rpm), c.rpm);
        if (rebuilt || c.rpm != 0) {
            int cursor = spans;
            for (int i = 0; i < 4; i++) {
                if ((visible & 1 << i) == 0) continue;
                parts[cursor++] = tracer(at, i, 0);
                parts[cursor++] = tracer(at, i, c.length(i) + BEND);
            }
        }
        int cursor = parts.length - slots;
        boolean docked = false;
        for (var hook : c.hooks) {
            if (hook.exit < 0) {
                if (docked) continue;
                docked = true; // Staged hooks share the same waiting point. Draw it only once.
            } else if ((available & 1 << hook.exit) == 0) continue;
            Vector3d point = attachment(at, hook);
            if (Blocks.sectionRef(at.world(), (int) Math.floor(point.x), (int) Math.floor(point.y), (int) Math.floor(point.z)) != null) {
                String id = Parcel.reinforced(hook.cargo) ? LARGE : Parcel.box(hook.cargo) ? HOOK : LOAD;
                var crate = crates.computeIfAbsent(id, key -> new ItemStack(key, 1));
                // The clevis stays on the link. The item's built-in half-turn puts its +X tray on -X.
                float yaw = hook.exit < 0 ? (float) (travel / RADIUS % Math.TAU + Math.PI / 2)
                    : c.spans[hook.exit].yaw() + (hook.strand < 0 ? (float) Math.PI : 0);
                parts[cursor++] = new Shown(crate, point, yaw, 2f);
            }
        }
        java.util.Arrays.fill(parts, cursor, parts.length, null);
        DISPLAYS.show(at.world(), at.pos(), parts);
        rotate(at, state);
    }

    /** A brass clamp marks the actual pickup point. The moving clip is cosmetic, never cargo. */
    void station(Site tray, @Nullable ChainStop stop) {
        if (stop == null) {
            DISPLAYS.show(tray.world(), tray.pos());
            return;
        }
        if (marker == null) marker = new ItemStack(LINK, 1);
        var top = stop.point();
        var deck = new Vector3d(tray.x() + .5, tray.y() + .65, tray.z() + .5);
        float angle = (float) Math.atan2(top.x - deck.x, top.z - deck.z);
        var clamp = new Shown(marker, top, angle, 2.4f);
        int phase = Math.max(tray.node().stroke, tray.node().sendStroke);
        if (phase == 0) {
            DISPLAYS.show(tray.world(), tray.pos(), clamp);
            return;
        }
        double u = Math.sin(phase * Math.PI / ChainLine.STROKE);
        DISPLAYS.show(tray.world(), tray.pos(), clamp, new Shown(marker, deck.lerp(top, u * u), angle, 2f));
    }

    private void rotate(Site at, String state) {
        World world = at.world();
        int x = at.x(), y = at.y(), z = at.z();
        float speed = state.equals("Running") || state.equals("RunningBack") ? at.node().rpm : 0;
        if (speed == 0) {
            rate = 0;
            drive = null;
            return;
        }
        var shaft = KineticNetworks.of(world).node(x, y, z);
        String current = Blocks.state(world, x, y, z);
        if (speed != rate || drive != shaft || !current.equals(variant)) {
            changed = world.getTick();
            rate = speed;
            drive = shaft;
            variant = current;
        }
        long age = world.getTick() - changed;
        if (age != 0 && age != 3 && age != 9 && age % 60 != 30) return;
        var animations = BlockAnimationModule.get();
        if (animations == null) return;
        float phase = shaft != null && shaft.isTurning()
            ? KineticAnimation.frame(shaft, Direction.UP, 0, speed < 0, false, KineticAnimation.seconds())
            : (float) ((((speed > 0 ? travel : -travel) * 18) % 60 + 60) % 60);
        if (animations.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, Math.abs(speed) / 60, phase)
            && BlockAnimations.afterChange(world, x, y, z)) {
            animations.setBlockAnimationPhase(world.getChunkStore(), x, y, z, phase);
            BlockAnimations.afterChange(world, x, y, z);
        }
    }
}
