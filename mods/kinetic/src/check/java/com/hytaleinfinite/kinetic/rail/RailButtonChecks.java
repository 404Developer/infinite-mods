package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bson.BsonDocument;
import org.joml.Vector3d;

/** Standalone ray checks against the generated Train Controls asset, run from the repository root. */
public final class RailButtonChecks {
    private static final Path SHAPE = Path.of(
        "mods/kinetic/src/main/resources/Server/Item/Block/Hitboxes/Infinite/Kinetic_Train_Controls.json");
    private static final List<Cap> KEYS = List.of(new Cap(RailButtons.REVERSE, 10, 29, -3, 4),
        new Cap(RailButtons.BRAKE, 0, 29, -3, 4), new Cap(RailButtons.AHEAD, -10, 29, -3, 4),
        new Cap(RailButtons.HORN, 0, 32, 9, 6));
    private record Cap(RailButtons button, int x, int top, int z, int halfWidth) {}

    private final Box[] pieces;
    private int rays;

    private RailButtonChecks(Box[] pieces) { this.pieces = pieces; }

    public static void main(String[] args) throws IOException {
        var json = BsonDocument.parse(Files.readString(args.length == 0 ? SHAPE : Path.of(args[0])));
        var pieces = json.getArray("Boxes").stream().map(value -> {
            var box = value.asDocument();
            return new Box(point(box.getDocument("Min")), point(box.getDocument("Max")));
        }).toArray(Box[]::new);
        if (pieces.length != 10) throw new AssertionError("Expected ten solid console parts");
        var checks = new RailButtonChecks(pieces);
        for (int heading = 0; heading < 8; heading++) {
            float yaw = (float) (heading * Math.PI / 4);
            for (int slope = -1; slope <= 1; slope++) {
                float grade = (float) (slope * Math.PI / 4);
                checks.pose(new Rotation3f(grade, yaw, 0));
                if (slope != 0) checks.pose(new Rotation3f(0, yaw, grade));
            }
        }
        System.out.println("Train control checks passed (" + checks.rays + " rays)");
    }

    private static Vector3d point(BsonDocument p) {
        return new Vector3d(p.getNumber("X").doubleValue(), p.getNumber("Y").doubleValue(), p.getNumber("Z").doubleValue());
    }

    /** Convert model coordinates to the prop basis without sharing the runtime's inverse ray transform. */
    private static Vector3d world(RailSeatMotion motion, double x, double y, double z) {
        var pose = motion.current();
        return pose.turn.transform(new Vector3d(-x, y - 16, -z).div(32)).add(pose.center);
    }

    private void pose(Rotation3f turn) {
        var center = new Vector3d(114.375, 172.25, -139.75);
        var motion = new RailSeatMotion(1, center, turn);
        var operator = world(motion, 0, 52, -44);
        var bounds = RailSeatSight.bounds(turn, true);
        for (var key : KEYS) {
            // Sample the entire top including the bevel, with the switch up and depressed.
            for (int i = -key.halfWidth; i < key.halfWidth; i++) {
                for (int j = -5; j < 5; j++) {
                    var surface = world(motion, key.x + i + .5, key.top, key.z + j + .5);
                    var local = surface.sub(center, new Vector3d());
                    if (!bounds.containsPosition(local.x, local.y, local.z)) {
                        throw new AssertionError(key.button + " outside native target bounds at " + turn);
                    }
                    ray(motion, 1, operator, surface, key.button);
                    ray(motion, 1, operator, world(motion, key.x + i + .5, key.top - 1, key.z + j + .5), key.button);
                }
            }
            // The exposed front is reachable even below the top face of the key.
            if (key.button != RailButtons.HORN) {
                ray(motion, 1, world(motion, key.x, 27, -48), world(motion, key.x, 27, -8), key.button);
            }
            for (int side : new int[]{-1, 1}) {
                ray(motion, 1, world(motion, side * 36, 52, -26),
                    world(motion, key.x + side * (key.halfWidth - .25), key.top, key.z), key.button);
                if (key.button == RailButtons.HORN) {
                    ray(motion, 1, world(motion, side * 30.4, 48, 0), world(motion, side * 5.5, 31, 9), key.button);
                }
                // A train moving at full speed travels just over half a key depth in one frame.
                // A centred press must not catch the low lip of the instruments behind it.
                var moving = new RailSeatMotion(1, center, turn);
                for (int speed : new int[]{1, 2}) {
                    moving.move(2, world(motion, 0, 16, side * speed * 32d / 12), turn);
                    ray(moving, 2, operator, world(motion, key.x, key.top, key.z), key.button);
                }
            }
        }
        for (int side : new int[]{-1, 1}) {
            // Top faces of the gauge and throttle are deliberately inert.
            ray(motion, 1, operator, world(motion, side * 10.5, side > 0 ? 30 : 32, 8), null);
            vertical(motion, side * 5, 25, -3, 1, null);
            vertical(motion, side * 14.5, 29, -3, 1, side > 0 ? RailButtons.REVERSE : RailButtons.AHEAD);
        }
        ray(motion, 1, operator, world(motion, 0, 21, -10), null);
        vertical(motion, 0, 29, -3, 5.99, RailButtons.BRAKE);
        vertical(motion, 0, 29, -3, 6.01, null);

        // One tick of sideways movement puts the previous frame's red switch ray in the seam.
        var eye = world(motion, 10, 52, -3);
        var red = world(motion, 10, 29, -3);
        motion.move(2, world(motion, 5, 16, 0), turn);
        ray(motion, 2, eye, red, RailButtons.REVERSE);
        ray(motion, 2 + RailSeatMotion.TICKS, eye, red, null);
        // If a new button is directly under the pointer, that exact hit takes priority.
        var direct = new RailSeatMotion(1, center, turn);
        direct.move(2, world(direct, 10, 16, 0), turn);
        ray(direct, 2, eye, red, RailButtons.BRAKE);
    }

    private void vertical(RailSeatMotion motion, double x, double y, double z, double distance, RailButtons button) {
        ray(motion, 1, world(motion, x, y + distance * 32, z), world(motion, x, y, z), button);
    }

    private void ray(RailSeatMotion motion, long tick, Vector3d eye, Vector3d target, RailButtons expected) {
        // The native head clamps pitch just short of vertical. Use a true plumb line for
        // those geometric boundary checks, and the player's actual sightline elsewhere.
        var direction = target.sub(eye, new Vector3d());
        if (direction.x != 0 || direction.z != 0) {
            var head = new HeadRotation(Rotation3f.lookAt(eye, target));
            direction.set(head.getDirection());
        }
        var look = new RailSeatSight(eye, direction.normalize());
        var aim = look.aim(motion, tick, true, pieces);
        var actual = aim == null ? null : RailButtons.at(aim.hit().part());
        if (expected != actual) {
            throw new AssertionError("Expected " + expected + " got " + actual + " from " + eye + " to " + target
                + " at " + motion.current().turn + " tick " + tick);
        }
        rays++;
    }
}
