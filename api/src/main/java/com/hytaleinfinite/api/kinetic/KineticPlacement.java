package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.lang.ref.WeakReference;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Places kinetic blocks where and the way a player means them to go, and keeps room for the wide
 * ones. Crouching places a block as it comes, with no help.
 *
 * <ul>
 *   <li>A block that connects at one end ({@link KineticShape#FACE} or {@link KineticShape#BACK})
 *       turns to connect to the one block beside it that connects toward it; else it faces the
 *       player, or, crouching, away. It can face any of the six ways.
 *   <li>A cog or large cog placed on a cog or large cog goes where it meshes with it: a cog beside
 *       a cog on the same axis; a cog and a large cog diagonally across their axis; two large cogs
 *       at right angles, a step apart along each one's axis. Which of the places it could go is
 *       the one on the side of the gear the player points at. Placed on a gear's axle, it goes on
 *       that axle.
 *   <li>A block a bearing carries round ({@link KineticBlock#carried()}), as a windmill's sail,
 *       faces the way the carried block it's put beside faces, if it goes on that one's plane,
 *       across its axis; or else the way the front of a bearing it's put on faces; else the player,
 *       or, crouching, away.
 *   <li>A machine that stands upright with its shaft level through it ({@link KineticBlock#axis()})
 *       turns that shaft in line with one that ends beside it.
 *   <li>A machine that works from above ({@link KineticBlock#overhead()}), put on the worktop or
 *       other {@link com.hytaleinfinite.api.item.Workplace} it would work on, goes a block higher,
 *       where it works.
 *   <li>Large cogs can sit flush against building blocks and machinery. Gear teeth still require
 *       compatible spacing. Paddles and other swept wheels keep their full clearance.
 *   <li>Two wide blocks can't share any of the blocks round them if either sweeps its corners: a
 *       water wheel's paddles fill them. Large cogs' teeth reach only partway into them, so two
 *       can share one, and at right angles they mesh there.
 *   <li>Nothing but what leaves its space clear, like a plant, can be built where blocks carried
 *       round an axis sweep through as they turn, like a windmill's sails ({@link KineticNetworks#isSwept}).
 * </ul>
 *
 * <p>Runs when a player places any block, before it's placed. {@link #decide} holds the rules, for
 * tests.
 */
public final class KineticPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    /** Messages a player gets when a block can't go where they put it, in infinite.lang. */
    public static final String NO_ROOM = "infinite.placement.noRoom";
    public static final String IN_THE_WAY = "infinite.placement.inTheWay";
    public static final String NO_MESH = "infinite.placement.noMesh";
    public static final String NO_ROOM_ABOVE = "infinite.placement.noRoomAbove";
    public static final String WHEELS_MEET = "infinite.placement.wheelsMeet";
    public static final String SWEPT = "infinite.placement.swept";

    private static final ScopedValue<PlaceBlockEvent> PLANNED = ScopedValue.newInstance();
    private static final ScopedValue<Vector3i> DIRECT = ScopedValue.newInstance();

    /** Keep the selected orientation through our placement helpers. The ordinary player event still
     * reaches protection listeners and the kinetic clearance checks, including for a remote printer. */
    public static void planned(Ref<EntityStore> player, PlaceBlockEvent event) {
        ScopedValue.where(PLANNED, event).run(() -> player.getStore().invoke(player, event));
    }

    /** Native placement creates its own event around the supplied vector. Keep the resolved
     * position and rotation for that call only, even if a listener places another block nearby. */
    public static void planned(Vector3i target, Runnable placement) {
        ScopedValue.where(DIRECT, target).run(placement);
    }

    private static final ThreadLocal<WeakReference<PlaceBlockEvent>> ALIGNED = new ThreadLocal<>();

    /** An earlier helper already chose the final position and orientation for this event.
     * Other placement listeners still see the original event, including clearance and permissions. */
    public static void align(PlaceBlockEvent event, Vector3i target, RotationTuple rotation) {
        event.setTargetBlock(target);
        event.setRotation(rotation);
        ALIGNED.set(new WeakReference<>(event));
    }

    public static boolean planned(PlaceBlockEvent event) {
        var aligned = ALIGNED.get();
        return PLANNED.isBound() && PLANNED.get() == event || aligned != null && aligned.get() == event
            || DIRECT.isBound() && DIRECT.get() == event.getTargetBlock();
    }

    /** How far from the middle of a gear's face, across its axis, its axle reaches. */
    private static final double AXLE = 0.2;
    /** Where a player's eyes are above their feet when their model doesn't say. */
    private static final double EYE_HEIGHT = 1.6;
    /** What a player hears when a block can't go where they put it: the game's own error sound. */
    public static final String REFUSED_SOUND = "SFX_Creative_Play_Error";

    public KineticPlacement() {
        super(PlaceBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return PlayerRef.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        ItemStack item = event.getItemInHand();
        String key = item == null ? null : item.getBlockKey();
        BlockType held = key == null ? null : BlockType.getAssetMap().getAsset(key);
        Vector3i target = event.getTargetBlock();
        if (held == null || target == null) {
            return;
        }
        Vector3d eye = null;
        Vector3d look = null;
        TransformComponent transform = chunk.getComponent(index, TransformComponent.getComponentType());
        HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
        if (transform != null && head != null) {
            ModelComponent modelComponent = chunk.getComponent(index, ModelComponent.getComponentType());
            Model model = modelComponent == null ? null : modelComponent.getModel();
            eye = new Vector3d(transform.getPosition());
            eye.y += model == null ? EYE_HEIGHT : model.getEyeHeight();
            look = new Vector3d(head.getDirection());
        }
        MovementStatesComponent movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
        MovementStates states = movement == null ? null : movement.getMovementStates();
        boolean crouching = states != null && states.crouching;

        World world = store.getExternalData().getWorld();
        Placement placement = planned(event)
            ? decide(world, held, target, event.getRotation(), null, null, true)
            : decide(world, held, target, event.getRotation(), eye, look, crouching);
        if (placement.refusal() != null || placement.target() != null) {
            // The player's game may already show the block where they put it: send that spot again.
            Blocks.resend(world, target.x, target.y, target.z);
        }
        if (placement.refusal() != null) {
            event.setCancelled(true);
            PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player != null) {
                player.sendMessage(Message.translation(placement.refusal()));
                SoundUtil.playSoundEvent2dToPlayer(player, REFUSED_SOUND, SoundCategory.UI);
            }
            return;
        }
        if (placement.target() != null) {
            event.setTargetBlock(placement.target());
        }
        if (placement.rotation() != null) {
            event.setRotation(placement.rotation());
        }
    }

    /**
     * What placing a block should do.
     *
     * @param target where to place it instead; null to place it where the player put it
     * @param rotation how to turn it instead; null to keep the game's
     * @param refusal why it can't be placed (a translation key), or null if it can
     */
    public record Placement(@Nullable Vector3i target, @Nullable RotationTuple rotation, @Nullable String refusal) {
        static Placement refuse(String why) {
            return new Placement(null, null, why);
        }
    }

    /**
     * Where and how a block of type {@code held} goes when a player places it at {@code target},
     * turned by {@code rotation} as the game chose.
     *
     * @param eye where the player's eyes are, or null if not known
     * @param look which way the player looks, or null if not known
     * @param crouching whether the player is crouching: no help, and a one-ended block faces away
     */
    @Nonnull
    public static Placement decide(@Nonnull World world, @Nonnull BlockType held, @Nonnull Vector3i target,
                                   @Nullable RotationTuple rotation, @Nullable Vector3d eye, @Nullable Vector3d look,
                                   boolean crouching) {
        KineticBlock block = KineticBlock.of(held);
        Vector3i at = target;
        RotationTuple turned = null; // the game's way
        if (block != null && block.directionalWork()) {
            Clicked clicked = crouching || eye == null || look == null ? null : firstSurface(world, target, eye, look);
            Direction shaft = clicked == null ? Direction.UP : clicked.normal();
            if (!crouching && ItemLookup.isWorkplace(world, target.x - shaft.dx, target.y - shaft.dy, target.z - shaft.dz)) {
                at = new Vector3i(target).add(shaft.dx, shaft.dy, shaft.dz);
                turned = RotationTuple.get(Blocks.rotationFacing(shaft));
            } else if (look != null) {
                // Point the hand along the player's gaze. A single attached drive takes priority
                // unless crouching. Printed builds supply a rotation but no gaze and keep it.
                Direction front = crouching ? nearest(look.x, look.y, look.z).opposite()
                    : facing(world, KineticShape.FACE, target, look, false);
                turned = RotationTuple.get(Blocks.rotationFacing(front));
            }
        } else if (block != null && block.overhead() && !crouching && ItemLookup.isWorkplace(world, target.x, target.y - 1, target.z)) {
            at = new Vector3i(target.x, target.y + 1, target.z);
        }
        if (block != null && block.uprightShaft() && look != null && nearest(look.x, look.y, look.z) == Direction.DOWN && !crouching) {
            // Look down for the table even if the player places it against a horizontal shaft.
            RotationTuple flat = rotation != null && block.front(rotation) == Direction.UP
                ? rotation : RotationTuple.get(Blocks.rotationFacing(Direction.UP));
            RotationTuple aligned = linedUp(world, block.drive(flat), at, flat);
            turned = aligned == null ? flat : aligned;
        } else if (block != null && block.axis() != Direction.UP) {
            turned = crouching || rotation == null ? null : linedUp(world, block, at, rotation);
        } else if (block != null && block.carried()) {
            Direction front = crouching ? null : carriedFacing(world, target, eye, look);
            if (front == null && look != null) {
                Direction looking = nearest(look.x, look.y, look.z);
                front = crouching ? looking : looking.opposite();
            }
            turned = front == null ? null : RotationTuple.get(Blocks.rotationFacing(front));
        } else if (block != null && !block.directionalWork()) {
            Direction front = null;
            switch (block.shape()) {
                case SHAFT -> {
                    if (!crouching && block.crankshaft() && (rotation == null || look != null)) front = crankAxis(world, at, look);
                }
                case FACE, BACK -> front = facing(world, block.shape(), target, look, crouching);
                case BACK_COG -> {
                    if (block.alignToShaft()) front = facing(world, KineticShape.BACK, target, look, crouching);
                }
                case CHAIN, ADJUSTABLE_CHAIN -> {
                    if (!crouching) {
                        front = chainAxis(world, at, look);
                    }
                }
                case CLUTCH, GEARSHIFT, SEQUENCER -> {
                    if (!crouching) {
                        front = shaftAxis(world, at, look);
                    }
                }
                case COG, LARGE_COG -> {
                    if (!crouching && block.shape() == KineticShape.LARGE_COG) {
                        Direction shaft = beside(world, at, -1, KineticShape.CONTROLLER);
                        if (shaft != null) {
                            front = shaft.dx == 0 ? Direction.EAST : Direction.SOUTH;
                            break;
                        }
                    }
                    if (!crouching && eye != null && look != null) {
                        Spot spot = gearSpot(world, block.shape(), target, eye, look);
                        if (spot != null) {
                            at = spot.at();
                            front = spot.front();
                        }
                    }
                }
                case GEARBOX -> {
                    if (!crouching && look != null) {
                        front = gearboxAxis(world, at, rotation == null ? null : block.front(rotation));
                    }
                }
                default -> {}
            }
            // Leave a chosen mesh, signed face or explicitly printed rotation alone.
            if (front == null && !crouching && look != null
                    && (block.shape() == KineticShape.SHAFT || block.shape() == KineticShape.COG
                        || block.shape() == KineticShape.LARGE_COG)
                    && (held.getVariantRotation() == VariantRotation.Pipe || held.getVariantRotation() == VariantRotation.DoublePipe)) {
                Direction axis = shaftAxis(world, at, null);
                if (axis != null && (rotation == null || block.front(rotation).axis() != axis.axis())) front = axis;
            }
            turned = front == null ? null : RotationTuple.get(Blocks.rotationFacing(front));
        }
        BlockType existing = Blocks.type(world, at.x, at.y, at.z);
        if (Blocks.reservedPart(existing)) {
            return Placement.refuse(IN_THE_WAY);
        }
        if (!at.equals(target) && !Blocks.isClear(existing)) {
            return Placement.refuse(block.directionalWork() && at.y <= target.y ? IN_THE_WAY
                : block.overhead() ? NO_ROOM_ABOVE : NO_MESH);
        }
        RotationTuple placed = turned != null ? turned : rotation;
        String refusal = room(world, block, at, block == null || placed == null ? null : block.front(placed), !Blocks.isClear(held));
        if (refusal != null) {
            return Placement.refuse(refusal);
        }
        return new Placement(at.equals(target) ? null : at, turned, null);
    }

    /**
     * How a machine with its shaft lying level through it turns: a quarter round from the game's
     * way, if that lines its shaft up with one that ends beside it and the game's way doesn't. Null
     * to keep the game's.
     */
    @Nullable
    private static RotationTuple linedUp(World world, KineticBlock block, Vector3i at, RotationTuple rotation) {
        Direction front = block.front(rotation);
        if (front == null || front.axis() == Direction.UP.axis()) {
            return null;
        }
        if (block.shape() == KineticShape.CONTROLLER) {
            Direction cog = beside(world, at, 1, KineticShape.LARGE_COG);
            if (cog != null) {
                return cog.axis() == front.axis()
                    ? RotationTuple.of(rotation.yaw().add(Rotation.Ninety), rotation.pitch(), rotation.roll()) : null;
            }
        }
        boolean across = false;
        for (Direction d : Direction.ALL) {
            if (d.axis() == Direction.UP.axis() || !connectsFrom(world, at, d)) {
                continue;
            }
            if (d.axis() == front.axis()) {
                return null;
            }
            across = true;
        }
        return across ? RotationTuple.of(rotation.yaw().add(Rotation.Ninety), rotation.pitch(), rotation.roll()) : null;
    }

    @Nullable
    private static Direction beside(World world, Vector3i at, int dy, KineticShape shape) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, at.x, at.y + dy, at.z));
        return block == null || block.shape() != shape ? null : frontOf(world, block, at.x, at.y + dy, at.z);
    }

    /** Prefer a neighbouring shaft along the wall. Crouching bypasses the suggestion for an axial drive. */
    @Nullable
    private static Direction crankAxis(World world, Vector3i at, @Nullable Vector3d look) {
        Direction normal = null;
        for (Direction d : Direction.ALL) {
            int x = at.x + d.dx, y = at.y + d.dy, z = at.z + d.dz;
            KineticBlock other = KineticBlock.of(Blocks.type(world, x, y, z));
            if (other != null && other.crank() && frontOf(world, other, x, y, z) == d.opposite()) {
                normal = d;
                break;
            }
        }
        if (normal == null) return null;
        for (Direction d : Direction.ALL) {
            if (d.axis() != normal.axis() && connectsFrom(world, at, d)) return positive(d.axis());
        }
        if (normal.dy != 0) return look != null && Math.abs(look.z) > Math.abs(look.x) ? Direction.SOUTH : Direction.EAST;
        return normal.dx == 0 ? Direction.EAST : Direction.SOUTH;
    }

    /** Follow an attached shaft first. Placing beside a chain drive copies its shaft axis. */
    @Nullable
    private static Direction chainAxis(World world, Vector3i at, @Nullable Vector3d look) {
        Direction axis = shaftAxis(world, at, null);
        if (axis != null) {
            return axis;
        }
        for (Direction d : Direction.ALL) {
            int x = at.x + d.dx, y = at.y + d.dy, z = at.z + d.dz;
            KineticBlock other = KineticBlock.of(Blocks.type(world, x, y, z));
            if (other == null || !other.shape().isChain()) {
                continue;
            }
            Direction front = frontOf(world, other, x, y, z);
            if (front != null && front.axis() != d.axis()) {
                if (axis != null && axis.axis() != front.axis()) {
                    axis = null;
                    break;
                }
                axis = positive(front.axis());
            }
        }
        return axis != null || look == null ? axis : positive(nearest(look.x, look.y, look.z).axis());
    }

    /** The gearbox's four ports are in the plane perpendicular to its front. */
    @Nullable
    private static Direction gearboxAxis(World world, Vector3i at, @Nullable Direction proposed) {
        int ports = 0;
        for (Direction d : Direction.ALL) {
            if (connectsFrom(world, at, d)) ports |= 1 << d.axis();
        }
        if (ports == 0 || ports == 7 || proposed != null && (ports & (1 << proposed.axis())) == 0) return null;
        if ((ports & (1 << Direction.UP.axis())) == 0) return Direction.UP;
        return (ports & (1 << Direction.EAST.axis())) == 0 ? Direction.EAST : Direction.SOUTH;
    }

    /** Align a transmission with either or both neighbours on one line. At a crossing, aim it. */
    @Nullable
    private static Direction shaftAxis(World world, Vector3i at, @Nullable Vector3d look) {
        Direction along = null;
        for (Direction d : Direction.ALL) {
            if (connectsFrom(world, at, d)) {
                if (along != null && along.axis() != d.axis()) {
                    along = null;
                    break;
                }
                along = d;
            }
        }
        if (along == null && look != null) {
            along = nearest(look.x, look.y, look.z);
        }
        return along == null ? null : positive(along.axis());
    }

    /** Fitting a cover retains connected shafts and caps only the exposed ends. */
    public static GearAxles sockets(World world, Vector3i at, Direction front) {
        boolean a = connectsFrom(world, at, front);
        boolean b = connectsFrom(world, at, front.opposite());
        return a ? b ? GearAxles.BOTH : GearAxles.FRONT : b ? GearAxles.BACK : GearAxles.CLOSED;
    }

    /** Whether the block beside this spot, the way {@code d}, connects toward it as a shaft would. */
    private static boolean connectsFrom(World world, Vector3i at, Direction d) {
        int x = at.x + d.dx;
        int y = at.y + d.dy;
        int z = at.z + d.dz;
        BlockType type = Blocks.type(world, x, y, z);
        KineticBlock other = KineticBlock.of(type);
        if (other != null && other.uprightShaft()) {
            other = other.drive(Blocks.rotation(world, x, y, z));
        }
        Direction front = frontOf(world, other, x, y, z);
        return front != null && KineticNetworks.connectsThrough(other.shape(), front, d.opposite())
            && GearAxles.of(type).allows(front == d.opposite());
    }

    /**
     * Which way a block that connects at one end faces: toward the one block beside it that
     * connects toward it (a face block's front, a back block's back), unless the player crouches;
     * else toward the player, or away from them crouching. Null to keep the game's.
     */
    @Nullable
    private static Direction facing(World world, KineticShape shape, Vector3i at, @Nullable Vector3d look, boolean crouching) {
        if (!crouching) {
            Direction toward = null;
            int found = 0;
            for (Direction d : Direction.ALL) {
                if (connectsFrom(world, at, d)) {
                    toward = d;
                    found++;
                }
            }
            if (found == 1) {
                return shape == KineticShape.BACK ? toward.opposite() : toward;
            }
        }
        if (look == null) {
            return null;
        }
        Direction looking = nearest(look.x, look.y, look.z);
        return crouching ? looking : looking.opposite();
    }

    /**
     * Which way a carried block put at {@code at} faces to go with what it's put beside: the block
     * the player clicked, if it's one it goes with, else the first beside it that is; null if none.
     */
    @Nullable
    private static Direction carriedFacing(World world, Vector3i at, @Nullable Vector3d eye, @Nullable Vector3d look) {
        Clicked clicked = eye == null || look == null ? null : firstSurface(world, at, eye, look);
        if (clicked != null) {
            Direction front = carriedFront(world, clicked.x(), clicked.y(), clicked.z(), clicked.normal());
            if (front != null) {
                return front;
            }
        }
        for (Direction d : Direction.ALL) {
            Direction front = carriedFront(world, at.x + d.dx, at.y + d.dy, at.z + d.dz, d.opposite());
            if (front != null) {
                return front;
            }
        }
        return null;
    }

    /**
     * Which way a carried block put beside the block at x, y, z, the way {@code toward} from it,
     * faces to go with it: the way that block faces, if it's a carried block and this goes on its
     * plane, or if its front faces this way and connects nothing there, as a windmill bearing's;
     * null if it goes with neither.
     */
    @Nullable
    private static Direction carriedFront(World world, int x, int y, int z, Direction toward) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        Direction front = frontOf(world, block, x, y, z);
        if (front == null) {
            return null;
        }
        if (block.carried()) {
            return front.axis() != toward.axis() ? front : null;
        }
        return front == toward && !KineticNetworks.connectsThrough(block.shape(), front, front) ? front : null;
    }

    /** Where a gear goes to mesh with the gear the player put it on, and its front. */
    private record Spot(Vector3i at, Direction front) {}

    /**
     * Where a cog or large cog placed on a gear meshes with it, on the side of it the player points
     * at; null if the player didn't put it on a gear (or put it on its axle, which goes as it comes,
     * on that axle).
     */
    @Nullable
    private static Spot gearSpot(World world, KineticShape held, Vector3i target, Vector3d eye, Vector3d look) {
        Clicked clicked = firstSurface(world, target, eye, look);
        if (clicked == null) {
            return null;
        }
        KineticBlock gear = KineticBlock.of(Blocks.type(world, clicked.x(), clicked.y(), clicked.z()));
        Direction gearFront = frontOf(world, gear, clicked.x(), clicked.y(), clicked.z());
        if (gearFront == null || !gear.shape().isGear()) {
            return null;
        }
        int axis = gearFront.axis();
        Direction normal = clicked.normal();
        boolean onFace = normal.axis() == axis;
        double[] hit = hit(clicked, onFace, eye, look);
        int u = (axis + 1) % 3;
        int v = (axis + 2) % 3;
        Direction along = positive(axis);
        if (onFace && Math.abs(hit[u]) < AXLE && Math.abs(hit[v]) < AXLE) {
            return new Spot(target, along); // on its axle
        }
        boolean largeHeld = held == KineticShape.LARGE_COG;
        boolean largeClicked = gear.shape() == KineticShape.LARGE_COG;
        int[] step = new int[3];
        Direction front = along;
        if (!largeHeld && !largeClicked) {
            // Beside it, on the same axis: the side clicked, or on its face the side pointed at.
            Direction side = onFace ? strongest(hit, u, v) : normal;
            step[side.axis()] = side.sign();
        } else if (largeHeld != largeClicked) {
            // Diagonally across the axis: toward the side clicked, and the half of it pointed at.
            step[u] = !onFace && normal.axis() == u ? normal.sign() : sign(hit[u]);
            step[v] = !onFace && normal.axis() == v ? normal.sign() : sign(hit[v]);
        } else {
            // Two large cogs at right angles: a step across the clicked one's axis, toward the side
            // pointed at, and a step along it, toward the player; the new one's axis is the step
            // across.
            Direction across = onFace ? strongest(hit, u, v) : normal;
            int side = onFace ? normal.sign() : sign(eye.get(axis) - (coordinate(clicked, axis) + 0.5));
            step[across.axis()] = across.sign();
            step[axis] = side;
            front = positive(across.axis());
        }
        return new Spot(new Vector3i(clicked.x() + step[0], clicked.y() + step[1], clicked.z() + step[2]), front);
    }

    /** The block a player clicked, who's placing one at {@code target}; null if that can't be told. */
    @Nullable
    public static Vector3i clicked(
        @Nonnull World world,
        @Nonnull ComponentAccessor<EntityStore> entities,
        @Nonnull Ref<EntityStore> player,
        @Nonnull Vector3i target
    ) {
        Vector3d eye = BlockHit.eye(entities, player);
        HeadRotation head = entities.getComponent(player, HeadRotation.getComponentType());
        return eye == null || head == null ? null : clicked(world, target, eye, new Vector3d(head.getDirection()));
    }

    /** Resolve a placement ray against the surfaces beside the intended position. */
    @Nullable
    public static Vector3i clicked(@Nonnull World world, @Nonnull Vector3i target, @Nonnull Vector3d eye, @Nonnull Vector3d look) {
        Clicked clicked = firstSurface(world, target, eye, look);
        return clicked == null ? null : new Vector3i(clicked.x(), clicked.y(), clicked.z());
    }

    /**
     * Whether something put here would stand in the wheel of a wide block beside it, or where blocks
     * carried round an axis sweep through.
     */
    public static boolean isInWheel(@Nonnull World world, @Nonnull Vector3i at) {
        return room(world, null, at, null, true) != null;
    }

    /** The block a player clicked to place a block at {@code target}, and the face of it toward the target. */
    private record Clicked(int x, int y, int z, Direction normal) {}

    /**
     * The block the player clicked: of the blocks beside the target, the first their line of sight
     * passes into. Null if it passes into none of them.
     */
    @Nullable
    private static Clicked firstSurface(World world, Vector3i target, Vector3d eye, Vector3d look) {
        Clicked best = null;
        double nearest = Double.MAX_VALUE;
        for (Direction d : Direction.ALL) {
            int x = target.x + d.dx;
            int y = target.y + d.dy;
            int z = target.z + d.dz;
            BlockType type = Blocks.type(world, x, y, z);
            if (type == null || Blocks.isClear(type)) {
                continue;
            }
            // A fitted frame can be entirely open, or carry only a small part of a machine.
            // Keep the full snap area for gears and other assisted attachments.
            double t = Double.MAX_VALUE;
            if (type.getInteractionHitboxTypeIndex() == type.getHitboxTypeIndex()
                    || Assembly.of(type) != null || AssemblyPart.of(type) != null) {
                for (Box box : Blocks.boxes(world, x, y, z)) {
                    double hit = entry(eye, look, x, y, z, box);
                    if (hit >= 0) {
                        t = Math.min(t, hit);
                    }
                }
            } else {
                t = entry(eye, look, x, y, z, Box.UNIT);
            }
            if (t >= 0 && t < nearest) {
                nearest = t;
                best = new Clicked(x, y, z, d.opposite());
            }
        }
        return best;
    }

    /**
     * How far along the line of sight it enters the block at x, y, z, in multiples of {@code look};
     * 0 if the eye is inside it, and -1 if the line misses it.
     */
    private static double entry(Vector3d eye, Vector3d look, int x, int y, int z, Box box) {
        double near = 0;
        double far = Double.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            double o = eye.get(i) - (i == 0 ? x : i == 1 ? y : z);
            double d = look.get(i);
            if (Math.abs(d) < 1.0e-9) {
                if (o < box.min.get(i) || o > box.max.get(i)) {
                    return -1;
                }
                continue;
            }
            double t1 = (box.min.get(i) - o) / d;
            double t2 = (box.max.get(i) - o) / d;
            near = Math.max(near, Math.min(t1, t2));
            far = Math.min(far, Math.max(t1, t2));
            if (near > far) {
                return -1;
            }
        }
        return near;
    }

    /**
     * Where the line of sight meets the clicked gear, from its middle, each way between -0.5 and
     * 0.5: for a click on the gear's face, on the plane through its middle, where its disc is; for
     * a click on its side, on that side.
     */
    private static double[] hit(Clicked clicked, boolean onFace, Vector3d eye, Vector3d look) {
        double[] hit = new double[3];
        int across = clicked.normal().axis();
        double d = look.get(across);
        if (Math.abs(d) < 1.0e-9) {
            return hit;
        }
        double plane = coordinate(clicked, across) + 0.5 + (onFace ? 0 : 0.5 * clicked.normal().sign());
        double t = (plane - eye.get(across)) / d;
        for (int i = 0; i < 3; i++) {
            double at = eye.get(i) + t * look.get(i) - (coordinate(clicked, i) + 0.5);
            hit[i] = Math.max(-0.5, Math.min(0.5, at));
        }
        return hit;
    }

    private static int coordinate(Clicked clicked, int axis) {
        return switch (axis) {
            case 0 -> clicked.x();
            case 1 -> clicked.y();
            default -> clicked.z();
        };
    }

    /**
     * Whether there's room for a block here: if it's {@code solid}, nothing carried round an axis
     * sweeps through it; if it's wide, the blocks it reaches across its axis are clear, cogs
     * and shafts aside at the corners; and it isn't inside the wheel of a wide block beside it,
     * unless it's a cog or shaft at one of that block's corners (see {@link #fitsCorner}). Null if
     * there is, else why not.
     */
    @Nullable
    private static String room(World world, @Nullable KineticBlock block, Vector3i at, @Nullable Direction front, boolean solid) {
        if (solid && KineticNetworks.of(world).isSwept(at.x, at.y, at.z)) {
            return SWEPT; // blocks carried round an axis turn through it
        }
        if (block != null && block.wide() && front != null) {
            int axis = front.axis();
            int radius = block.sweepRadius();
            for (int[] d : ring(axis, radius)) {
                BlockType type = Blocks.type(world, at.x + d[0], at.y + d[1], at.z + d[2]);
                if (Blocks.isClear(type)) {
                    continue;
                }
                int steps = Math.abs(d[0]) + Math.abs(d[1]) + Math.abs(d[2]);
                KineticBlock there = KineticBlock.of(type);
                if (steps == 1 && d[1] == -1 && there != null && KineticNetworks.couples(there.shape(),
                        frontOf(world, there, at.x, at.y - 1, at.z), block.shape(), front)) {
                    continue;
                }
                if (block.shape() == KineticShape.LARGE_COG
                        && besideCog(there, steps, d[1])) continue;
                if (steps == 2 * radius && !block.sweepsCorners()
                    && fitsCorner(there, frontOf(world, there, at.x + d[0], at.y + d[1], at.z + d[2]), axis)) {
                    continue;
                }
                return NO_ROOM;
            }
        }
        int reach = KineticBlock.MAX_SWEEP_RADIUS;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    int steps = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
                    if (steps == 0 || dx != 0 && dy != 0 && dz != 0) {
                        continue;
                    }
                    int x = at.x + dx;
                    int y = at.y + dy;
                    int z = at.z + dz;
                    KineticBlock other = KineticBlock.of(Blocks.type(world, x, y, z));
                    if (steps == 1 && block != null && block.paddles() && other != null && other.paddles()) {
                        var axle = frontOf(world, other, x, y, z);
                        if (front == null || axle == null || axle.axis() != front.axis()
                                || dx * front.dx + dy * front.dy + dz * front.dz == 0) return WHEELS_MEET;
                    }
                    if (other == null || Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))) > other.sweepRadius()) {
                        continue;
                    }
                    Direction otherFront = frontOf(world, other, x, y, z);
                    if (otherFront == null || new int[] {dx, dy, dz}[otherFront.axis()] != 0) {
                        continue; // not across its axis: clear of its wheel
                    }
                    if (steps == 1 && dy == 1 && block != null
                            && KineticNetworks.couples(block.shape(), front, other.shape(), otherFront)) {
                        continue;
                    }
                    if (other.shape() == KineticShape.LARGE_COG
                            && besideCog(block, steps, -dy)) continue;
                    if (steps == 2 * other.sweepRadius() && !other.sweepsCorners() && fitsCorner(block, front, otherFront.axis())) {
                        continue; // a cog or shaft at its corner, clear of its wheel
                    }
                    return IN_THE_WAY;
                }
            }
        }
        if (block != null && block.wide() && front != null && wheelsMeet(world, block, at, front.axis())) {
            return WHEELS_MEET;
        }
        return null;
    }

    /**
     * Whether a wide block's wheel here, across {@code axis}, would run into another wide block's:
     * if either sweeps its corners, the two can't share any of the blocks round them.
     */
    private static boolean wheelsMeet(World world, KineticBlock block, Vector3i at, int axis) {
        int radius = block.sweepRadius();
        int reach = radius + KineticBlock.MAX_SWEEP_RADIUS;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dy = -reach; dy <= reach; dy++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    // Even a wheel at right angles cannot reach us from farther along our axle.
                    int along = axis == 0 ? dx : axis == 1 ? dy : dz;
                    if (Math.abs(along) > KineticBlock.MAX_SWEEP_RADIUS) {
                        continue;
                    }
                    int x = at.x + dx;
                    int y = at.y + dy;
                    int z = at.z + dz;
                    KineticBlock other = KineticBlock.of(Blocks.type(world, x, y, z));
                    if (other == null || !other.wide() || !block.sweepsCorners() && !other.sweepsCorners()) {
                        continue;
                    }
                    Direction otherFront = frontOf(world, other, x, y, z);
                    if (otherFront != null && sweepsMeet(new int[] {dx, dy, dz}, axis, radius, otherFront.axis(), other.sweepRadius())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Wheels reach across their axles but occupy just one block along them. */
    private static boolean sweepsMeet(int[] d, int axis, int radius, int otherAxis, int otherRadius) {
        for (int i = 0; i < 3; i++) {
            int reach = (i == axis ? 0 : radius) + (i == otherAxis ? 0 : otherRadius);
            if (Math.abs(d[i]) > reach) {
                return false;
            }
        }
        return true;
    }

    /** All blocks a wheel sweeps across this axis except its centre. */
    private static int[][] ring(int axis, int radius) {
        int[][] out = new int[4 * radius * (radius + 1)][];
        int n = 0;
        for (int a = -radius; a <= radius; a++) {
            for (int b = -radius; b <= radius; b++) {
                if (a == 0 && b == 0) {
                    continue;
                }
                int[] d = new int[3];
                d[(axis + 1) % 3] = a;
                d[(axis + 2) % 3] = b;
                out[n++] = d;
            }
        }
        return out;
    }

    /** Apply the same rule whichever neighbour was placed first. A controller directly below a
     * large cog has already had its coupling checked. Ordinary blocks have no meshing surface. */
    private static boolean besideCog(@Nullable KineticBlock neighbour, int steps, int dy) {
        if (neighbour == null) return true;
        // The four rim cells exclude other gears on every axis. Diagonal gear centres
        // remain available, including a second large cog. Paddles retain their sweep.
        if (neighbour.shape().isGear()) return steps == 2;
        if (neighbour.wide()) return false;
        return neighbour.shape() != KineticShape.CONTROLLER || dy != -1 || steps != 1;
    }

    /**
     * Whether a block can stand at a corner of a wide block whose wheel turns about {@code axis}: a
     * cog or a shaft, with no gauge, is thin enough to, whichever way it lies; a machine with a cog
     * round it only if it turns about the same axis, its cog meeting the wheel's teeth.
     */
    private static boolean fitsCorner(@Nullable KineticBlock block, @Nullable Direction front, int axis) {
        if (block == null || block.wide() || block.gauge() != KineticBlock.Gauge.NONE) {
            return false;
        }
        return switch (block.shape()) {
            case COG -> true;
            case SHAFT -> block.axis() == Direction.UP; // Not a machine with a shaft through it.
            case BACK_COG, FACE_COG -> front != null && front.axis() == axis;
            default -> false;
        };
    }

    /** Which way the front of the kinetic block here points; null if it's none. */
    @Nullable
    private static Direction frontOf(World world, @Nullable KineticBlock block, int x, int y, int z) {
        return block == null ? null : block.front(Blocks.rotation(world, x, y, z));
    }

    private static Direction positive(int axis) {
        return Direction.of(axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0);
    }

    /** The way along {@code u} or {@code v} that a point leans furthest. */
    private static Direction strongest(double[] hit, int u, int v) {
        int axis = Math.abs(hit[u]) >= Math.abs(hit[v]) ? u : v;
        int s = sign(hit[axis]);
        return Direction.of(axis == 0 ? s : 0, axis == 1 ? s : 0, axis == 2 ? s : 0);
    }

    /** The face a direction points most nearly toward. */
    static Direction nearest(double x, double y, double z) {
        double ax = Math.abs(x);
        double ay = Math.abs(y);
        double az = Math.abs(z);
        if (ax >= ay && ax >= az) {
            return x >= 0 ? Direction.EAST : Direction.WEST;
        }
        if (ay >= az) {
            return y >= 0 ? Direction.UP : Direction.DOWN;
        }
        return z >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private static int sign(double value) {
        return value < 0 ? -1 : 1;
    }
}
