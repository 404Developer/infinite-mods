package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.protocol.BlockUpdate;
import com.hypixel.hytale.protocol.ComponentUpdate;
import com.hypixel.hytale.protocol.ComponentUpdateType;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.IntangibleUpdate;
import com.hypixel.hytale.protocol.ItemUpdate;
import com.hypixel.hytale.protocol.ModelParticle;
import com.hypixel.hytale.protocol.ModelTransform;
import com.hypixel.hytale.protocol.ModelUpdate;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.PropUpdate;
import com.hypixel.hytale.protocol.TransformUpdate;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Matrix3d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/**
 * Private models in front of a reader. Reserve ordinary network numbers but never register entities
 * with the store, add items or send the projection to other players. Motion changes only transforms.
 */
final class GuideProjection {
    static final List<String> BUTTONS = List.of("ModelOpen", "ModelBook", "ModelBack", "ModelNext",
        "ModelPlay", "ModelFrame", "ModelLeft", "ModelRight", "ModelTilt", "ModelZoom", "ModelSpeed", "ModelHome");
    private static final String BACKDROP = "Kinetic_Guide_Backdrop";
    private static final int[] PITCH = {18, 45, 80, 0, -25};
    private static final double[] ZOOM = {1, 1.3, .75};
    private static final double[] SPEED = {1, .5, .25, 2};
    private static final String[] RATES = {"1× speed", "½ speed", "¼ speed", "2× speed"};
    private final GuideBook.Lesson lesson;
    private final PlayerRef reader;
    private final World world;
    private final Map<String, Integer> numbers = new HashMap<>();
    private Map<Integer, Pose> visible = Map.of();
    private int step;
    private boolean paused;
    private int turn, tilt, zoom, speed;
    private long lastTick;
    private boolean dirty = true;
    private double elapsed;
    private Camera previous;

    GuideProjection(World world, PlayerRef reader, GuideBook.Lesson lesson, int step) {
        this.world = world;
        this.reader = reader;
        this.lesson = lesson;
        this.step = step;
        lastTick = world.getTick();
    }

    static boolean enabled(GuideBook.Lesson lesson) {
        return KineticSettings.current().guideFrameRate() > 0 && GuideScene.supports(lesson.key());
    }

    int step() { return step; }

    void click(String button) {
        switch (button) {
            case "ModelPlay" -> paused = !paused;
            case "ModelFrame" -> {
                elapsed += .25;
                paused = true;
            }
            case "ModelBack", "ModelNext" -> {
                step = Math.floorMod(step + ("ModelBack".equals(button) ? -1 : 1), 3);
                elapsed = 0;
            }
            case "ModelLeft" -> turn = Math.floorMod(turn - 1, 12);
            case "ModelRight" -> turn = (turn + 1) % 12;
            case "ModelTilt" -> tilt = (tilt + 1) % PITCH.length;
            case "ModelZoom" -> zoom = (zoom + 1) % ZOOM.length;
            case "ModelSpeed" -> speed = (speed + 1) % SPEED.length;
            case "ModelHome" -> {
                tilt = turn = zoom = speed = 0;
                elapsed = 0;
                paused = false;
            }
            default -> { return; }
        }
        dirty = true;
        lastTick = world.getTick();
    }

    void show(BlockScreen.View view) {
        var focus = lesson.steps().get(step);
        view.text("#ModelName", lesson.title());
        view.text("#ModelStep", "STEP " + (step + 1) + " / 3     " + focus.caption());
        view.slots("#ModelIcon", List.of(new ItemStack(focus.item())));
        view.text("#ModelPlayLabel", paused ? "Play" : "Pause");
        view.text("#ModelSpeedLabel", RATES[speed]);
        view.text("#ModelZoomLabel", "Zoom " + Math.round(ZOOM[zoom] * 100) + "%");
        view.text("#ModelTiltLabel", "Tilt " + PITCH[tilt] + "°");
    }

    void tick(BlockScreen.View view) {
        int fps = KineticSettings.current().guideFrameRate();
        if (fps == 0) {
            clear();
            view.text("#ModelCue", "3D lessons are disabled on this server.");
            return;
        }
        long now = world.getTick();
        int tps = Math.max(1, world.getTps());
        if (!dirty && now - lastTick < Math.ceilDiv(tps, fps)) return;
        if (!paused) elapsed += SPEED[speed] * (now - lastTick) / tps;
        lastTick = now;
        var camera = camera();
        if (paused && !dirty && camera != null && camera.equals(previous)) return;
        dirty = false;
        previous = camera;
        if (camera == null) {
            clear();
            view.text("#ModelCue", "Face some open space and try again.");
            return;
        }
        var frame = GuideScene.frame(lesson, step, elapsed);
        view.text("#ModelCue", frame.cue());
        var poses = new HashMap<Integer, Pose>();
        if (ModelAsset.getAssetMap().getAsset(BACKDROP) != null) {
            int id = numbers.computeIfAbsent(BACKDROP, ignored -> world.getEntityStore().takeNextNetworkId());
            poses.put(id, camera.backdrop());
        }
        for (var piece : frame.pieces()) {
            int id = numbers.computeIfAbsent(piece.name(), ignored -> world.getEntityStore().takeNextNetworkId());
            poses.put(id, camera.pose(piece));
        }
        update(poses);
    }

    private record Camera(Vector3d center, Quaterniond facing, Quaterniond orientation, double distance, double unit) {
        Pose backdrop() {
            // Maintain one camera-facing sprite behind the deepest part, even at full zoom.
            var at = new Vector3d(0, 0, -.75 * distance).rotate(facing).add(center);
            return new Pose(BACKDROP, -1, (float) (1.75 * distance), at, facing.getEulerAnglesYXZ(new Vector3d()));
        }

        Pose pose(GuideScene.Piece piece) {
            var turn = new Quaterniond(orientation).mul(piece.rotation());
            // A held rail has a deliberately short silhouette. The placed model meets its neighbours.
            int block = piece.block();
            var at = new Vector3d(piece.center()).rotate(orientation);
            double size = unit * piece.size();
            float scale = (float) size;
            if (block <= BlockType.EMPTY_ID) {
                // Only dropped items pivot about the bottom of the mesh.
                at.add(new Vector3d(0, -.5 * piece.size(), 0).rotate(turn));
                scale = ItemDisplays.blockScale(size);
            }
            return new Pose(piece.item(), block, scale, at.mul(unit).add(center), turn.getEulerAnglesYXZ(new Vector3d()));
        }
    }

    private Camera camera() {
        var ref = reader.getReference();
        if (ref == null || !ref.isValid()) return null;
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (head == null || eye == null) return null;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite() || !eye.isFinite()) return null;
        // Fit the rear plane in front of nearby scenery. Scaling both layers with distance
        // preserves their size on screen, even when reading the guide against a wall.
        double distance = .68;
        var block = WorkshopAim.trace(world, eye, look, 3);
        if (block != null) {
            var point = BlockHit.of(world, block, eye, look);
            distance = Math.min(distance, .48 * eye.distance(block.x + .5 + point.x(),
                block.y + .5 + point.y(), block.z + .5 + point.z()));
        }
        if (distance < .24) return null;
        var right = new Vector3d(look).cross(0, 1, 0);
        if (right.lengthSquared() < 1e-8) right.set(1, 0, 0).rotateY(head.getRotation().yaw());
        right.normalize();
        var up = new Vector3d(right).cross(look).normalize();
        var basis = new Matrix3d(right, up, new Vector3d(look).negate());
        var facing = new Quaterniond().setFromNormalized(basis);
        var orientation = new Quaterniond(facing)
            .rotateX(Math.toRadians(PITCH[tilt])).rotateY(Math.toRadians(-25 + 30 * turn));
        double unit = distance * ZOOM[zoom] * switch (lesson.key()) {
            case "freeform" -> .072;
            case "wind", "lift", "piston", "rope", "pause", "bearing" -> .08;
            case "gantry", "garden", "road", "tend", "sequence", "bond" -> .1;
            default -> .12;
        };
        return new Camera(eye.fma(distance, look), facing, orientation, distance, unit);
    }

    private record Pose(String item, int block, float scale, Vector3d at, Vector3d angles) {
        boolean placed() { return block > BlockType.EMPTY_ID; }

        EntityUpdate update(int number, Pose before) {
            var changes = new ArrayList<ComponentUpdate>(4);
            if (before == null) {
                changes.add(new PropUpdate());
                changes.add(new IntangibleUpdate());
            }
            ComponentUpdateType[] remove = null;
            if (before != null && before.placed() != placed()) {
                remove = new ComponentUpdateType[]{before.placed() ? ComponentUpdateType.Block : ComponentUpdateType.Item};
            }
            if (before == null || !item.equals(before.item) || block != before.block || scale != before.scale) {
                if (BACKDROP.equals(item)) {
                    // Block props draw partial alpha as solid. Keep the transparent anchor private
                    // and scale only its one blended particle. Removing the model clears it too.
                    var model = Model.createUnitScaleModel(ModelAsset.getAssetMap().getAsset(item)).toPacket();
                    var tint = new ModelParticle(model.particles[0]);
                    tint.scale = scale;
                    model.particles = new ModelParticle[]{tint};
                    changes.add(new ModelUpdate(model, 1));
                } else if (placed()) {
                    changes.add(new BlockUpdate(block, scale));
                } else {
                    var model = new ItemStack(item);
                    model.setOverrideDroppedItemAnimation(true);
                    changes.add(new ItemUpdate(model.toPacket(), scale));
                }
            }
            var facing = new Direction((float) angles.y, (float) angles.x, (float) angles.z);
            changes.add(new TransformUpdate(new ModelTransform(new Position(at.x, at.y, at.z), facing, facing)));
            return new EntityUpdate(number, remove, changes.toArray(ComponentUpdate[]::new));
        }
    }

    private void update(Map<Integer, Pose> poses) {
        var changes = new ArrayList<EntityUpdate>();
        poses.forEach((number, next) -> {
            var before = visible.get(number);
            if (!next.equals(before)) changes.add(next.update(number, before));
        });
        int[] removed = visible.keySet().stream().filter(id -> !poses.containsKey(id)).mapToInt(Integer::intValue).toArray();
        visible = poses;
        if (changes.isEmpty() && removed.length == 0) return;
        reader.getPacketHandler().writeNoCache(new EntityUpdates(removed, changes.toArray(EntityUpdate[]::new)));
    }

    void clear() {
        if (visible.isEmpty()) return;
        var ref = reader.getReference();
        if (reader.isValid() && ref != null && ref.isValid() && ref.getStore().getExternalData().getWorld() == world) {
            update(Map.of());
        } else {
            visible = Map.of();
        }
    }
}
