package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.energy.CarriedPower;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.instruments.BellTravel;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import com.hytaleinfinite.kinetic.instruments.VeilBell;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MovingContacts;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.Arrays;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Keep part order stable while a wagon changes rail cells, including during a native grid handoff. */
final class WagonBodyView {
    private final BlockProp[] parts;
    private final WagonToolView[] tools;
    private final String[] filled;
    private final Vector3d[] offsets;
    private final boolean[] seats;
    private final boolean[] interactive;
    private final int[] rotations;
    private final Rotation3f[] orientations = new Rotation3f[RotationTuple.VALUES.length];
    private final Vector3d center = new Vector3d();
    private ItemDisplays samples;
    WagonBody body;
    private WagonPose pose;
    @Nullable private CarriageGrid grid;
    boolean seen;

    WagonBodyView(int size) {
        parts = new BlockProp[size];
        Arrays.setAll(parts, i -> new BlockProp());
        tools = new WagonToolView[size];
        filled = new String[size];
        offsets = new Vector3d[size];
        Arrays.setAll(offsets, i -> new Vector3d());
        seats = new boolean[size];
        interactive = new boolean[size];
        rotations = new int[size];
    }

    int size() { return parts.length; }

    @Nullable
    Ref<EntityStore> live(World world, int i) {
        if (grid != null && grid.part(i) != null) return grid.part(i);
        return tools[i] == null ? parts[i].live(world) : tools[i].live(world);
    }

    /** The entity's model X and Z axes are opposite the placed block's. Leave the working +Y axis intact. */
    static int visualRotation(int rotation) {
        RotationTuple part = RotationTuple.get(rotation);
        return RotationTuple.of(part.yaw().add(Rotation.ofDegrees(180)),
            part.pitch().toInverse(), part.roll().toInverse()).index();
    }

    private void bind(World world, int i, WagonBody.Part block) {
        if (samples != null) samples.show(world, i);
        String id = block.id();
        seats[i] = RailRiders.coachSeat(id);
        interactive[i] = RailCargo.accessible(id) || CoachFittings.handles(id);
        if (tools[i] != null && !tools[i].id.equals(id)) {
            tools[i].remove(world);
            tools[i] = null;
        }
        if (tools[i] == null && MobileWorkshop.tool(id)) {
            parts[i].remove(world);
            tools[i] = new WagonToolView(id);
        }
        filled[i] = null;
        if (MobileWorkshop.cargo(id)) {
            var type = BlockType.getAssetMap().getAsset(id);
            var full = type == null ? null : type.getBlockForState("Full");
            if (full != null) filled[i] = full.getId();
        }
        boolean turn = seats[i] && RailSeat.FRONT != Direction.SOUTH || MobileWorkshop.attachment(id)
            || CarriedProduction.handles(id) || CarriedPower.handles(id) || CoachFittings.shift(id);
        rotations[i] = turn ? visualRotation(block.rotation()) : block.rotation();
    }

    private void layout(World world, WagonBody next, WagonPose at) {
        var blocks = next.parts();
        // Rotate the three axes once per carriage and reuse the offsets through each bend.
        var basis = new WagonPose(0, 0, 0, at.dx(), at.dz(), at.pitch());
        var x = basis.center(1, 0, 0, next.forward());
        var y = basis.center(0, 1, 0, next.forward());
        var z = basis.center(0, 0, 1, next.forward());
        Arrays.fill(orientations, null);
        for (int i = 0; i < parts.length; i++) {
            var block = blocks.get(i);
            if (body != next) bind(world, i, block);
            int rotation = rotations[i];
            if (orientations[rotation] == null) {
                orientations[rotation] = at.rotation(next.forward(), RotationTuple.get(rotation));
            }
            offsets[i].set(x).mul(block.dx()).fma(block.dy(), y).fma(block.dz(), z);
        }
        body = next;
    }

    boolean update(World world, Long2ByteOpenHashMap sections, Wagon wagon, WagonPose at) {
        boolean rebuilt = body != wagon.body;
        boolean moved = rebuilt || !at.equals(pose);
        boolean travelling = pose != null && (at.x() != pose.x() || at.y() != pose.y() || at.z() != pose.z());
        // Moving on a straight needs only a translation, even for a full 2,048-block carriage.
        if (rebuilt || pose == null || pose.dx() != at.dx() || pose.dz() != at.dz() || pose.pitch() != at.pitch()) {
            layout(world, wagon.body, at);
        }
        if (rebuilt) {
            if (grid != null) grid.remove();
            grid = CarriageGrid.begin(world, body, at);
        }
        if (grid != null && !grid.update(world, body, at)) grid = null;
        // An interrupted update must retry all transforms even if the train has since stopped.
        pose = null;
        var blocks = body.parts();
        boolean visible = false;
        for (int i = 0; i < parts.length; i++) {
            var prop = parts[i];
            if (grid != null && grid.part(i) != null) {
                if (prop.live(world) != null) prop.remove(world);
                visible = true;
                continue;
            }
            center.set(offsets[i]).add(at.x(), at.y(), at.z());
            if (!WagonDisplays.loaded(world, center, sections)) {
                // Only the part beyond a loaded edge goes away. The rest keep their entity IDs.
                remove(world, i);
                continue;
            }
            if (travelling) {
                var p = blocks.get(i);
                var model = wagon.workshop != null && RailBench.processing(p.id()) ? wagon.workshop.benchModel(p) : p.id();
                MovingFire.show(world, model, p.local(), center);
            }
            if (LinearMotion.CONTACT.equals(blocks.get(i).id()) && wagon.workshop != null) {
                var mount = wagon.workshop.control(blocks.get(i));
                if (mount != null) {
                    var face = Blocks.rotate(RotationTuple.get(rotations[i]), 0, 1, 0);
                    var normal = at.center(face.x, face.y, face.z, body.forward()).sub(at.x(), at.y(), at.z());
                    MovingContacts.aboard(world, mount, center, normal);
                }
            }
            var part = blocks.get(i);
            if (wagon.workshop != null && (Instruments.PLACARD.equals(part.id()) || Instruments.STAND.equals(part.id()))) {
                var mount = wagon.workshop.control(part);
                var item = mount == null || mount.instrument() == null ? null : mount.instrument().displayItem();
                if (item != null) {
                    boolean stand = Instruments.STAND.equals(part.id());
                    var rotation = orientations[rotations[i]];
                    var front = rotation.transform(new Vector3d(0, 0, -1));
                    var anchor = stand ? rotation.transform(new Vector3d(0, .47, 0)).add(center)
                        : new Vector3d(center).fma(-.16, front);
                    float yaw = (float) Math.atan2(-front.x, -front.z);
                    float pitch = (float) (stand ? Math.PI / 2 : Math.asin(Math.clamp(front.y, -1, 1)));
                    if (samples == null) samples = new ItemDisplays();
                    samples.show(world, i, new ItemDisplays.Shown(item, anchor, yaw, pitch, stand ? .75f : .72f));
                }
            }
            boolean chutePart = CarriedProduction.isChute(part.id());
            if (wagon.workshop != null && chutePart) {
                var machine = wagon.workshop.production(part);
                var chute = machine == null ? null : machine.chute();
                if (chute != null && chute.cover() == Chute.Cover.WINDOW && !chute.isEmpty()) {
                    var anchor = at.center(part.dx(), part.dy() - .5 + chute.windowHeight(), part.dz(), body.forward());
                    if (samples == null) samples = new ItemDisplays();
                    samples.show(world, i, new ItemDisplays.Shown(chute.items(), anchor, .6f + (float) at.turn(body.forward()), .48f));
                } else if (samples != null) samples.show(world, i);
            }
            if (wagon.workshop != null && CarriedProduction.CRAFTER.equals(part.id())) {
                var sample = wagon.workshop.crafting(part);
                if (sample == null) {
                    if (samples != null) samples.show(world, i);
                } else {
                    var p = sample.at();
                    var anchor = at.center(p.x - .5, p.y - .5, p.z - .5, body.forward());
                    var face = MechanicalCrafters.front(RotationTuple.get(part.rotation()));
                    var normal = at.center(face.dx, 0, face.dz, body.forward()).sub(at.x(), at.y(), at.z());
                    float yaw = (float) Math.atan2(-normal.x, -normal.z);
                    float pitch = sample.pitch() + (float) Math.asin(Math.clamp(normal.y, -1, 1));
                    if (samples == null) samples = new ItemDisplays();
                    samples.show(world, i, new ItemDisplays.Shown(sample.item(), anchor, yaw, pitch, sample.scale()));
                }
            }
            if (Instruments.isBell(blocks.get(i).id()) && wagon.workshop != null) {
                var mount = wagon.workshop.control(blocks.get(i));
                if (mount != null && mount.instrument() != null && Instruments.VEIL.equals(blocks.get(i).id()))
                    VeilBell.carried(world, mount.instrument(), center);
                if (mount != null && mount.instrument() != null && BellTravel.sample(world, mount.instrument(), center)) {
                    var track = Railways.at(world, wagon.displayPos);
                    if (track != null && track.car == wagon) Railways.changed(world, wagon.displayPos, track);
                }
            }
            boolean door = TrainDoors.panel(blocks.get(i).id());
            if (!moved && !seats[i] && !interactive[i] && !door && !chutePart && !RailBench.processing(blocks.get(i).id())
                && !KineticTank.BLOCK.equals(blocks.get(i).id()) && tools[i] == null && filled[i] == null && prop.live(world) != null) {
                visible = true;
                continue;
            }
            var block = blocks.get(i);
            var turn = orientations[rotations[i]];
            if (tools[i] != null) {
                var tool = wagon.workshop == null ? null : wagon.workshop.tool(block);
                visible |= tools[i].update(world, tool, travelling, center, turn);
                continue;
            }
            String id = seats[i] ? RailRiders.visual(world, wagon, block) : block.id();
            if (door) id = TrainDoors.model(wagon, block);
            else if (wagon.workshop != null && WagonFurniture.bench(id)) id = wagon.workshop.benchModel(block);
            else if (interactive[i] && CoachFittings.handles(id)) id = CoachFittings.model(wagon, block);
            if ((chutePart || CarriedProduction.BASIN.equals(id) || CarriedProduction.CRAFTER.equals(id)) && wagon.workshop != null) {
                var machine = wagon.workshop.production(block);
                if (machine != null) id = machine.model();
            }
            if (KineticTank.BLOCK.equals(id) && wagon.workshop != null) {
                var hold = wagon.workshop.hold(block);
                var base = BlockType.getAssetMap().getAsset(id);
                if (hold != null && hold.section() != null && base != null) {
                    var state = base.getBlockForState(hold.section().carriedState());
                    if (state != null) id = state.getId();
                }
            }
            if (RailWorkshopCargo.BURNER.equals(id) && wagon.workshop != null) {
                var burner = wagon.workshop.burner(block);
                var base = BlockType.getAssetMap().getAsset(id);
                var state = burner == null || base == null ? null : base.getBlockForState(Burners.state(burner));
                if (state != null) id = state.getId();
            }
            if (filled[i] != null && wagon.workshop != null) {
                var hold = wagon.workshop.hold(block);
                if (hold != null && hold.filled()) id = filled[i];
            }
            if (!move(world, prop, id, center, turn)) continue;
            if (seats[i] || interactive[i]) RailSeatTargets.attach(world, wagon, block, prop);
            visible = true;
        }
        pose = at;
        return visible;
    }

    /** Keep the same network entity and interaction target through panel, passenger and fill changes. */
    private static boolean changeState(Ref<EntityStore> ref, BlockEntity model, String id) {
        var types = BlockType.getAssetMap();
        var base = Blocks.withoutState(types.getAsset(model.getBlockTypeKey()));
        var next = types.getAsset(id);
        if (base == null || next == null || next.isUnknown()
            || !base.getId().equals(Blocks.withoutState(next).getId())) return false;
        var store = ref.getStore();
        // A state update can refresh the native box. The rotated target belongs to the carriage.
        var before = store.getComponent(ref, BoundingBox.getComponentType());
        var bounds = before == null ? null : new Box(before.getBoundingBox());
        model.setBlockTypeKey(id, ref, store);
        var after = store.getComponent(ref, BoundingBox.getComponentType());
        if (bounds != null && after != null) after.setBoundingBox(bounds);
        var physics = model.getSimplePhysicsProvider();
        if (physics != null) {
            physics.setProvideCharacterCollisions(false);
            physics.setMoveOutOfSolid(false);
            physics.setComputeYaw(false);
            physics.setComputePitch(false);
            physics.setGravity(0, model.createBoundingBoxComponent());
            physics.setResting(true);
        }
        return true;
    }

    /** BlockProp handles spawning and physics. Keep the full transform on a slope, including roll. */
    static boolean move(World world, BlockProp prop, String id, Vector3d center, Rotation3f turn) {
        var ref = prop.live(world);
        var model = ref == null ? null : ref.getStore().getComponent(ref, BlockEntity.getComponentType());
        if (model == null || !id.equals(model.getBlockTypeKey()) && !changeState(ref, model, id)) {
            if (!prop.move(world, id, RotationTuple.NONE_INDEX, center, turn.yaw())) return false;
            ref = prop.live(world);
        }
        var transform = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (transform == null) {
            prop.remove(world);
            return false;
        }
        if (!transform.getPosition().equals(center)) transform.setPosition(center);
        if (!transform.getRotation().equals(turn)) transform.setRotation(turn);
        return true;
    }

    private void remove(World world, int i) {
        if (samples != null) samples.show(world, i);
        if (tools[i] == null) parts[i].remove(world);
        else tools[i].remove(world);
    }

    void remove(World world) {
        if (grid != null) {
            grid.remove();
            grid = null;
        }
        if (samples != null) {
            samples.keep(world, new long[0]);
            samples = null;
        }
        for (int i = 0; i < parts.length; i++) remove(world, i);
    }
}
