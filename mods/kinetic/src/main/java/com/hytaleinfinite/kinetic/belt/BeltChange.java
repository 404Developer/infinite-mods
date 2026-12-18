package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3i;

/** A complete before/after image. A positive balance costs parts and a negative one returns them. */
public record BeltChange(Map<Long, Part> before, Map<Long, Part> after, int belts, int shafts, String refusal) {
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static final Part EMPTY = new Part("air", RotationTuple.NONE, null, -1);
    private static final String INCOMPLETE = "Load the whole belt before changing it.";
    private static final String OCCUPIED = "Leave the next space clear or line up a matching shaft or belt end.";

    public record Part(String id, RotationTuple rotation, BeltPath path, int index, String finish) {
        Part(String id, RotationTuple rotation, BeltPath path, int index) {
            this(id, rotation, path, index, "");
        }

        Part with(String style) { return new Part(id, rotation, path, index, style); }
        boolean head() { return index == 0; }
        public boolean empty() { return "air".equals(id); }
    }

    private static BeltChange refuse(String issue) {
        return new BeltChange(Map.of(), Map.of(), 0, 0, issue);
    }

    private static Vector3i point(BeltPath p, int i) {
        return new Vector3i(p.x() + i * p.dx(), p.y() + i * p.dy(), p.z() + i * p.dz());
    }

    private static BeltPath slice(BeltPath p, int first, int count) {
        var a = point(p, first);
        return new BeltPath(a.x, a.y, a.z, p.dx(), p.dy(), p.dz(), count, p.shaft());
    }

    private static Belt belt(World w, long pos) {
        return Belts.at(w, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static BeltPath path(World w, Vector3i at, Belt b) {
        return b == null || b.gone || b.length() > 256 ? null : b.path(w, at.x, at.y, at.z);
    }

    private static boolean collect(World w, BeltPath p, Map<Long, Part> before, Set<Long> shafts) {
        for (int i = 0; i < p.length(); i++) {
            var at = point(p, i);
            var b = Belts.at(w, at.x, at.y, at.z);
            var type = Blocks.withoutState(Blocks.type(w, at.x, at.y, at.z));
            if (type == null || !p.equals(path(w, at, b)) || b.index() != i || !type.getId().equals(BeltBuilder.id(p, b.kind()))
                    || (i == 0) != (b.kind() == Belt.Kind.START) || (i == p.length() - 1) != (b.kind() == Belt.Kind.END)
                    || i != 0 && !b.things.isEmpty()) return false;
            var part = new Part(type.getId(), Blocks.rotation(w, at.x, at.y, at.z), p, i, BeltFinish.read(w, at.x, at.y, at.z));
            if (before.put(p.block(i), part) != null) return false;
            if (b.kind().hasShaft()) shafts.add(p.block(i));
        }
        return true;
    }

    private static void line(Map<Long, Part> after, Set<Long> shafts, BeltPath p) {
        RotationTuple rotation = BeltBuilder.rotation(p);
        for (int i = 0; i < p.length(); i++) {
            Belt.Kind kind = i == 0 ? Belt.Kind.START : i == p.length() - 1 ? Belt.Kind.END
                : shafts.contains(p.block(i)) ? Belt.Kind.PULLEY : Belt.Kind.MIDDLE;
            if (kind.hasShaft()) shafts.add(p.block(i));
            after.put(p.block(i), new Part(BeltBuilder.id(p, kind), rotation, p, i));
        }
    }

    private static boolean fits(BeltPath path) {
        int bound = BeltBuilder.longest();
        return path.length() <= bound && point(path, 0).distanceSquared(point(path, path.length() - 1)) < (long) bound * bound;
    }

    /** Fit a single paid connector to the exact shafts specified in a drawing. */
    public static BeltChange connect(World world, BeltPath p, java.util.BitSet pulleys) {
        if (!fits(p) || !p.equals(BeltBuilder.plan(world, point(p, 0), point(p, p.length() - 1)).path()))
            return refuse(OCCUPIED);
        var before = new LinkedHashMap<Long, Part>();
        var after = new LinkedHashMap<Long, Part>();
        var shafts = new HashSet<Long>();
        for (int i = 0; i < p.length(); i++) {
            var at = point(p, i);
            long pos = p.block(i);
            if (pulleys.get(i)) {
                if (BeltBuilder.shaft(world, at) != p.shaft()) return refuse(OCCUPIED);
                shafts.add(pos);
                before.put(pos, new Part(Belts.SHAFT, Blocks.rotation(world, at.x, at.y, at.z), null, -1));
            } else {
                if (Blocks.type(world, at.x, at.y, at.z) != BlockType.EMPTY) return refuse(OCCUPIED);
                before.put(pos, EMPTY);
            }
        }
        line(after, shafts, p);
        return new BeltChange(before, after, 1, 0, null);
    }

    public static BeltChange plan(World world, Vector3i at, boolean extend) {
        Belt block = Belts.at(world, at.x, at.y, at.z);
        BeltPath p = path(world, at, block);
        Map<Long, Part> before = new LinkedHashMap<>(), after = new LinkedHashMap<>();
        Set<Long> axles = new HashSet<>();
        if (p == null || !collect(world, p, before, axles)) return refuse(INCOMPLETE);
        int start = axles.size();
        int i = block.index(), n = p.length(), step = i == 0 ? -1 : 1;
        boolean end = i == 0 || i == n - 1;
        if (extend) {
            if (!end) return refuse("Use a belt on either end to extend it.");
            var next = point(p, i + step);
            long pos = p.block(i + step);
            if (next.y < 0 || BlockPos.y(pos) != next.y || BlockPos.x(pos) != next.x || BlockPos.z(pos) != next.z
                    || Blocks.sectionRef(world, next.x, next.y, next.z) == null) return refuse(INCOMPLETE);
            var type = Blocks.type(world, next.x, next.y, next.z);
            var other = belt(world, pos);
            var q = path(world, next, other);
            if (q != null) {
                int tip = other.index();
                if (q.shaft() != p.shaft() || tip != 0 && tip != q.length() - 1
                        || q.block(tip == 0 ? 1 : tip - 1) != p.block(i + 2 * step)) return refuse(OCCUPIED);
                if (!collect(world, q, before, axles)) return refuse(INCOMPLETE);
                start = axles.size(); // The other belt already owns every shaft it contributes.
            } else if (type == BlockType.EMPTY && !KineticPlacement.isInWheel(world, next)) {
                before.put(pos, EMPTY);
                axles.remove(p.block(i)); // slide the end shaft into empty space
            } else if (BeltBuilder.shaft(world, next) == p.shaft() && !GearAxles.fitted(type)) {
                before.put(pos, new Part(Belts.SHAFT, Blocks.rotation(world, next.x, next.y, next.z), null, -1));
                start++;
                axles.add(pos);
            } else return refuse(OCCUPIED);
            int extra = q == null ? 1 : q.length();
            BeltPath longer = slice(p, i == 0 ? -extra : 0, n + extra);
            if (!fits(longer)) return refuse("The combined belt exceeds the length limit of " + BeltBuilder.longest() + ".");
            var network = KineticNetworks.of(world);
            if (!before.get(pos).empty() && BeltBuilder.turning(world, network, at) * BeltBuilder.turning(world, network, next) < 0)
                return refuse("The shafts turn in opposite directions.");
            line(after, axles, longer);
        } else if (block.kind() == Belt.Kind.PULLEY) {
            axles.remove(p.block(i));
            line(after, axles, p);
        } else if (end) {
            if (n == 2) {
                after.put(p.block(0), loose(p));
                after.put(p.block(1), loose(p));
            } else {
                if (axles.contains(p.block(i - step))) after.put(p.block(i), loose(p));
                else {
                    after.put(p.block(i), EMPTY);
                    axles.remove(p.block(i));
                }
                line(after, axles, slice(p, i == 0 ? 1 : 0, n - 1));
            }
        } else {
            if (n < 4) return refuse("A split needs at least two blocks on each side.");
            int cut = Math.min(i + 1, n - 2);
            line(after, axles, slice(p, 0, cut));
            line(after, axles, slice(p, cut, n - cut));
        }
        if (!before.keySet().equals(after.keySet())) return refuse(INCOMPLETE);
        String colour = BeltFinish.colour(before.get(p.block(i)).finish());
        after.replaceAll((pos, part) -> part.path() == null ? part
            : part.with(BeltFinish.combine(colour, BeltFinish.cover(before.get(pos).finish()))));
        return new BeltChange(Map.copyOf(before), Map.copyOf(after), count(after) - count(before), axles.size() - start, null);
    }

    public static boolean cased(World world, Vector3i at) {
        return BeltFinish.cover(BeltFinish.read(world, at.x, at.y, at.z)).startsWith("Case");
    }

    public static BeltChange decorate(World world, Vector3i at, String colour) {
        var p = path(world, at, Belts.at(world, at.x, at.y, at.z));
        Map<Long, Part> before = new LinkedHashMap<>(), after = new LinkedHashMap<>();
        if (p == null || !collect(world, p, before, new HashSet<>())) return refuse(INCOMPLETE);
        if (colour.startsWith("Case")) {
            if (p.slopes() || !p.carries()) return refuse("A casing fits a level, upright belt.");
            long pos = BlockPos.pack(at.x, at.y, at.z);
            var part = before.get(pos);
            String cover = "Case".equals(colour) ? "" : colour;
            var finish = BeltFinish.combine(BeltFinish.colour(part.finish()), cover);
            return new BeltChange(Map.of(pos, part), Map.of(pos, part.with(finish)), 0, 0, null);
        }
        before.forEach((pos, part) -> after.put(pos, part.with(BeltFinish.combine(colour, BeltFinish.cover(part.finish())))));
        return new BeltChange(Map.copyOf(before), Map.copyOf(after), 0, 0, null);
    }

    public boolean decorate(World world) {
        var attempted = new ArrayList<Long>();
        boolean complete = false;
        try {
            for (var entry : after.entrySet()) {
                long pos = entry.getKey();
                if (!matches(world, pos, before.get(pos), true)) return false;
                attempted.add(pos);
                if (!BeltFinish.set(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), entry.getValue().finish())) return false;
            }
            complete = true;
            return true;
        } finally {
            if (!complete) for (long pos : attempted.reversed()) {
                BeltFinish.set(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), before.get(pos).finish());
            }
        }
    }

    private static Part loose(BeltPath p) {
        return new Part(Belts.SHAFT, RotationTuple.VALUES[Blocks.rotationFacing(p.shaft())], null, -1);
    }

    private static int count(Map<Long, Part> parts) {
        return (int) parts.values().stream().filter(Part::head).count();
    }

    /** Keep world positions even when the adjoining run was built in the opposite direction. */
    private boolean cargo(World world, Map<Long, List<BeltThing>> old, Map<Long, List<BeltThing>> moved) {
        for (var entry : before.entrySet()) {
            Part source = entry.getValue();
            if (!source.head()) continue;
            var p = source.path();
            var b = belt(world, entry.getKey());
            if (b == null) return false;
            old.put(entry.getKey(), List.copyOf(b.things));
            for (var t : b.things) {
                if (t.waits > 0 || t.grippedUntil > world.getTick()) return false;
                int i = Math.clamp(t.block(), 0, p.length() - 1);
                Part target = after.get(p.block(i));
                if (target == null || target.path() == null) return false;
                var q = target.path();
                boolean flip = p.dx() != q.dx() || p.dy() != q.dy() || p.dz() != q.dz();
                var copy = t.copy();
                double offset = Math.clamp(t.at - i, 0.00001, 0.99999);
                copy.at = target.index() + (flip ? 1 - offset : offset);
                if (flip) copy.aside = -copy.aside;
                copy.done = t.done == i ? target.index() : -1;
                copy.cameAt = target.index();
                copy.cameThrough = t.cameAt == i ? t.cameThrough : null;
                moved.computeIfAbsent(q.block(0), k -> new ArrayList<>()).add(copy);
            }
        }
        return true;
    }

    private static void load(World world, Map<Long, Part> parts, Map<Long, List<BeltThing>> items) {
        for (var entry : parts.entrySet()) {
            if (!entry.getValue().head()) continue;
            var b = belt(world, entry.getKey());
            if (b == null) continue;
            b.things.clear();
            for (var t : items.getOrDefault(entry.getKey(), List.of())) b.add(t);
            Belts.changed(world, point(entry.getValue().path(), 0));
        }
    }

    private static boolean matches(World w, long pos, Part part, boolean checkPath) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.withoutState(Blocks.type(w, x, y, z));
        if (part.empty()) return type == BlockType.EMPTY;
        if (type == null || !type.getId().equals(part.id()) || !part.rotation().equals(Blocks.rotation(w, x, y, z))) return false;
        if (part.path() == null || !checkPath) return true;
        Belt b = belt(w, pos);
        return b != null && !b.gone && part.finish().equals(BeltFinish.read(w, x, y, z)) && b.index() == part.index() && part.path().equals(b.path(w, x, y, z));
    }

    private static boolean write(World w, long pos, Part part) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Belt b = belt(w, pos);
        if (!matches(w, pos, part, false)) {
            if (b != null) b.gone = true;
            try {
                var type = Blocks.withoutState(Blocks.type(w, x, y, z));
                boolean rotated = type != null && type.getId().equals(part.id()) && Blocks.reorient(w, x, y, z, part.rotation());
                if (!rotated && !Blocks.place(w, x, y, z, part.id(), part.rotation()) || !matches(w, pos, part, false)) return false;
            } finally {
                if (b != null && belt(w, pos) == b) b.gone = false;
            }
        }
        if (part.path() != null) {
            b = belt(w, pos);
            if (b == null) return false;
            b.join(part.index(), part.path().length());
            b.gone = false;
            if (!BeltFinish.set(w, x, y, z, part.finish())) return false;
            Belts.changed(w, new Vector3i(x, y, z));
        }
        KineticNetworks.of(w).markDirtyAround(x, y, z);
        return matches(w, pos, part, true);
    }

    /** Called on the world thread after the complete plan has passed permissions and payment. */
    public boolean apply(World world) {
        if (refusal != null) return false;
        Map<Long, List<BeltThing>> old = new LinkedHashMap<>(), moved = new LinkedHashMap<>();
        if (!cargo(world, old, moved)) return false;
        var attempted = new ArrayList<Long>();
        boolean complete = false;
        try {
            for (var entry : after.entrySet()) {
                long pos = entry.getKey();
                if (!matches(world, pos, before.get(pos), true)) return false;
                attempted.add(pos);
                if (!write(world, pos, entry.getValue())) {
                    LOGGER.atWarning().log("Belt write failed at %s for %s", BlockPos.toString(pos), entry.getValue());
                    return false;
                }
            }
            load(world, after, moved);
            complete = true;
            return true;
        } finally {
            if (!complete) {
                for (long pos : attempted.reversed()) {
                    if (!write(world, pos, before.get(pos))) LOGGER.atSevere().log("Cannot restore belt at %s", BlockPos.toString(pos));
                }
                load(world, before, old);
            }
        }
    }
}
