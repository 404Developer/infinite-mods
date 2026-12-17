package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import java.util.Set;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Snap mechanical parts to one another. Crouching preserves the requested manual placement. */
public final class MotionPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private static final Set<String> PARTS = Set.of(PISTON, STICKY, GANTRY, CARRIAGE, POLE, CHASSIS, STICKER, CONTACT,
        MobileWorkshop.CAR, CONTROL);

    MotionPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, KineticPlacement.class));
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var item = event.getItemInHand();
        Vector3i at = event.getTargetBlock();
        if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || item == null || at == null) {
            return;
        }
        String name = item.getBlockKey();
        if (name == null || !PARTS.contains(name) && !MobileWorkshop.tool(name)) {
            return;
        }
        var movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        var head = chunk.getComponent(index, HeadRotation.getComponentType());
        if (states != null && states.crouching || head == null) {
            return;
        }
        var look = head.getDirection();
        Direction toward = Direction.UP;
        double best = -1;
        for (Direction d : Direction.ALL) {
            double score = -(look.x() * d.dx + look.y() * d.dy + look.z() * d.dz);
            if (score > best) {
                best = score;
                toward = d;
            }
        }
        event.setRotation(align(store.getExternalData().getWorld(), at, name, toward));
    }

    /** A piston finds rear poles first, then selects a perpendicular shaft without turning its nose away. */
    public static RotationTuple align(World world, Vector3i at, String name, Direction toward) {
        long pos = BlockPos.pack(at.x, at.y, at.z);
        Direction front = toward;
        if (CONTROL.equals(name)) {
            // Aim the button toward the player when looking straight at the support. At an
            // angle, prefer an exposed drive face, then a nearby structure over empty air.
            Direction mount = null;
            for (Direction side : Direction.ALL) {
                long near = BlockPos.offset(pos, side);
                String other = id(world, near);
                if (other.isEmpty() || empty(world, near)) continue;
                if (side == toward.opposite()) return turn(toward);
                if (isActuator(other) || GANTRY.equals(other) || CARRIAGE.equals(other)
                        || CHASSIS.equals(other) || MobileWorkshop.CAR.equals(other)) {
                    mount = side.opposite();
                } else if (mount == null) {
                    mount = side.opposite();
                }
            }
            return turn(mount == null ? toward : mount);
        }
        if (CONTACT.equals(name)) {
            for (Direction side : Direction.ALL) {
                long near = BlockPos.offset(pos, side);
                if (CONTACT.equals(id(world, near)) && facing(world, near) == side.opposite()) return turn(side);
            }
            return turn(toward);
        }
        if (MobileWorkshop.socket(name)) {
            for (Direction side : Direction.ALL) {
                long other = offset(pos, side, 2);
                if (name.equals(id(world, other)) && facing(world, other) == side.opposite()
                    && empty(world, BlockPos.offset(pos, side))) {
                    return turn(side);
                }
            }
        }
        int axle = -1;
        boolean behind = false;
        for (Direction side : Direction.ALL) {
            long near = BlockPos.offset(pos, side);
            String other = id(world, near);
            if (other.isEmpty() || empty(world, near)) {
                continue;
            }
            Direction face = facing(world, near);
            if (STICKER.equals(name) && (isPart(other) || CARRIAGE.equals(other) || MobileWorkshop.CAR.equals(other)
                || CHASSIS.equals(other) || ADHESIVE.equals(other))) {
                return turn(side);
            }
            if ((CARRIAGE.equals(name) || MobileWorkshop.CAR.equals(name)) && GANTRY.equals(other) && face.axis() != side.axis()) {
                return turn(side.opposite());
            }
            if (POLE.equals(name) && (POLE.equals(other) || PISTON.equals(other) || STICKY.equals(other))
                && face.axis() == side.axis()) {
                return turn(face);
            }
            if (CHASSIS.equals(name)) {
                if (CHASSIS.equals(other) && face.axis() != side.axis()) {
                    return turn(face);
                }
                if (PULLEY.equals(other) && side == Direction.UP || (isPart(other) || CARRIAGE.equals(other) || MobileWorkshop.CAR.equals(other)
                    || PISTON.equals(other) || STICKY.equals(other)) && face == side.opposite()) {
                    return turn(side.opposite());
                }
            }
            if (GANTRY.equals(name) && GANTRY.equals(other) && face.axis() == side.axis()) {
                return turn(face);
            }
            if (!GANTRY.equals(name) && !PISTON.equals(name) && !STICKY.equals(name)) {
                continue;
            }
            if (POLE.equals(other) && face.axis() == side.axis() && !GANTRY.equals(name)) {
                front = side.opposite();
                behind = true;
            }
            var block = KineticBlock.of(Blocks.type(world, at.x + side.dx, at.y + side.dy, at.z + side.dz));
            if (block != null) {
                Direction shaft = block.front(Blocks.rotation(world, at.x + side.dx, at.y + side.dy, at.z + side.dz));
                if (shaft != null && shaft.axis() == side.axis() && block.shape().connectsAt(shaft == side.opposite())) {
                    axle = side.axis();
                }
            }
        }
        if (GANTRY.equals(name) && axle >= 0) {
            return turn(switch (axle) {
                case 0 -> Direction.EAST;
                case 1 -> Direction.UP;
                default -> Direction.SOUTH;
            });
        }
        if (PISTON.equals(name) || STICKY.equals(name)) {
            if (!behind && axle == front.axis()) {
                front = axle == 2 ? Direction.EAST : Direction.SOUTH;
            }
            if (axle < 0 || axle == front.axis()) {
                axle = front.axis() == 0 ? 2 : 0;
            }
            for (RotationTuple rotation : RotationTuple.VALUES) {
                Direction shaft = Direction.of(Blocks.rotate(rotation, 1, 0, 0));
                if (shaft.axis() == axle && shaft.sign() > 0 && Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == front) {
                    return rotation;
                }
            }
        }
        return turn(front);
    }

    private static RotationTuple turn(Direction face) {
        return RotationTuple.get(Blocks.rotationFacing(face));
    }
}
