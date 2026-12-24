package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.PlacementSupport;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.blueprint.BlueprintGhosts;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Place a shaft at the end of a run or use a reusable casing on the drive under the cursor. */
public final class DriveFittings extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private static final String SHAFT = "Kinetic_Shaft";
    private static final Set<String> SHAFTS = Set.of(SHAFT, "Kinetic_Encased_Shaft");
    private static final Set<String> RUNS = Set.of(SHAFT, LinearMotion.GANTRY, LinearMotion.POLE);
    private static final Set<String> SAILS = Set.of("Kinetic_Sail", "Kinetic_Sail_Frame");
    private static final Set<String> PANELS = Set.of(Instruments.BOARD, Instruments.TUBE,
        "Kinetic_Cladding_Bars", "Kinetic_Cladding_Panel");
    private static final Set<String> FLOORS = Set.of("Kinetic_Market_Cloth", "Kinetic_Harvester",
        "Kinetic_Cladding_Step", "Kinetic_Cladding_Block");
    private static final Set<String> ROWS = Set.of("Kinetic_Drill", "Kinetic_Mechanical_Saw", "Kinetic_Deployer",
        "Kinetic_Mobile_Drill", "Kinetic_Mobile_Saw", "Kinetic_Mobile_Deployer", "Kinetic_Mobile_Roller",
        "Kinetic_Mobile_Plough", "Kinetic_Mobile_Harvester");
    private static final Set<String> GEARS = Set.of("Kinetic_Cogwheel", "Kinetic_Large_Cogwheel",
        "Kinetic_Encased_Cogwheel", "Kinetic_Encased_Large_Cogwheel");
    private static final Set<String> BARE = Set.of(SHAFT, "Kinetic_Cogwheel", "Kinetic_Large_Cogwheel");
    private static final Set<String> CASINGS = Set.of("Kinetic_Riveted_Casing", "Kinetic_Steel_Casing",
        "Kinetic_Verdigris_Casing", "Kinetic_Porcelain_Casing", "Kinetic_Gilt_Casing", "Kinetic_Lacquer_Casing");

    DriveFittings() { super(PlaceBlockEvent.class); }

    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return Set.of(new SystemDependency<>(Order.AFTER, BeltBuilder.ShaftPlacing.class),
            new SystemDependency<>(Order.BEFORE, KineticPlacement.class));
    }

    @Override
    public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    static boolean casing(String id) { return CASINGS.contains(id); }
    static boolean brace(String id) {
        return id.endsWith("_Brace") && casing(id.substring(0, id.length() - 6) + "_Casing");
    }
    private static final String WOOD = "Kinetic_Wooden_Bracket";
    private static final String METAL = "Kinetic_Metal_Bracket";
    private static boolean bracket(String id) { return WOOD.equals(id) || METAL.equals(id); }

    private static boolean girder(String id) {
        return id.endsWith("_Girder") && casing(id.substring(0, id.length() - 7) + "_Casing");
    }
    static boolean fitting(String id) { return casing(id) || brace(id) || girder(id) || bracket(id); }
    static boolean material(String id) { return extendsLine(id) || fitting(id); }

    private static boolean ladder(String id) {
        return id.startsWith("Furniture_") && id.endsWith("_Ladder")
            || id.startsWith("Kinetic_") && (id.endsWith("_Ladder") || id.endsWith("_Scaffold"));
    }

    private static boolean extendsLine(String id) {
        return RUNS.contains(id) || girder(id) || SAILS.contains(id) || ROWS.contains(id) || PANELS.contains(id)
            || FLOORS.contains(id) || RailRiders.passengerSeat(id) || ladder(id) || LinearMotion.CONTACT.equals(id);
    }

    private static boolean joins(String held, String id) {
        if (SHAFT.equals(held)) return SHAFTS.contains(id);
        if (girder(held)) return girder(id);
        return SAILS.contains(held) ? SAILS.contains(id) : held.equals(id);
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var stack = event.getItemInHand();
        var target = event.getTargetBlock();
        if (event.isCancelled() || KineticPlacement.planned(event) || !event.getChunkGrid().isMainChunkGrid()
                || target == null || ItemStack.isEmpty(stack)) return;
        if (GEARS.contains(stack.getItemId()) || SHAFTS.contains(stack.getItemId()) || LinearMotion.GANTRY.equals(stack.getItemId())) {
            // A drag or alternate building mode can still reach native placement directly.
            var player = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player != null) BlueprintGhosts.placingDrive(store, player, target);
            if (GEARS.contains(stack.getItemId())) return;
        }
        if (!material(stack.getItemId())) return;
        var world = store.getExternalData().getWorld();
        var viewer = chunk.getComponent(index, PlayerRef.getComponentType());
        var hand = viewer == null ? null : GadgetHand.read(world, viewer);
        if (hand == null || hand.crouch() || !hand.ref().equals(chunk.getReferenceTo(index))
                || !stack.getItemId().equals(hand.tool().getItemId())) return;
        var at = KineticPlacement.clicked(world, buffer, hand.ref(), target);
        if (at == null || !GadgetHand.visible(world, hand.ref(), at)) return;
        var anchor = ToolPlan.block(world, BlockPos.pack(at.x, at.y, at.z));
        if (anchor == null || anchor.empty()) return;
        if (extendsLine(stack.getItemId()) && !(girder(stack.getItemId()) && SHAFT.equals(anchor.id()))) {
            if (KineticSettings.current().placementRange() == 0) return;
            if (!joins(stack.getItemId(), anchor.id())) return;
            var end = extension(hand, at, anchor);
            if (end == null) {
                // Leave a blocked axial run to the ordinary placement rules for the clicked face.
                if (RUNS.contains(stack.getItemId())) return;
                event.setCancelled(true);
            } else {
                // Keep the native placement, charge and permission checks, including creative mode.
                if (!target.equals(end.at())) Blocks.resend(world, target.x, target.y, target.z);
                KineticPlacement.align(event, end.at(), end.rotation());
                return;
            }
        } else {
            boolean pipe = FluidPipe.BLOCK.equals(anchor.id());
            if (girder(stack.getItemId())) {
                if (!SHAFT.equals(anchor.id()) || Blocks.rotate(anchor.rotation(), 0, 1, 0).y != 0) return;
            } else if (!pipe && (brace(stack.getItemId()) || !BARE.contains(anchor.id()))) return;
            event.setCancelled(true);
            Gadgets.use(world, viewer, at, false);
        }
        Blocks.resend(world, target.x, target.y, target.z);
    }

    record End(Vector3i anchor, Vector3i at, RotationTuple rotation, @Nullable Direction step, Direction face) {}

    @Nullable
    private static End extension(GadgetHand hand, Vector3i at, ToolPlan.Block anchor) {
        var world = hand.world();
        var ref = hand.ref();
        var hit = BlockHit.of(world, ref.getStore(), ref, at);
        String held = hand.tool().getItemId();
        var placed = BlockType.getAssetMap().getAsset(held);
        boolean beam = girder(held);
        boolean axial = RUNS.contains(held) || beam;
        boolean ladder = ladder(held);
        boolean floor = FLOORS.contains(held) || RailRiders.passengerSeat(held);
        boolean panel = PANELS.contains(held);
        boolean contact = LinearMotion.CONTACT.equals(held);
        var front = Direction.of(panel || beam ? Blocks.rotate(anchor.rotation(), 0, 0, 1) : Blocks.rotate(anchor.rotation(), 0, 1, 0));
        if (hit == null || placed == null) return null;
        // Aiming through the open center of a scaffold can miss every box. A centered
        // fallback has no preferred vertical end and must not extend down by tie order.
        if (ladder && hit.face().dy == 0 && hit.y() == 0) return null;
        var preferred = contact ? front : WrenchInteraction.nearestEnd(hit, d ->
            ladder ? d.dy != 0 : floor ? d.dy == 0 : axial == (d.axis() == front.axis())
            && (!Instruments.TUBE.equals(held) || d.dy == 0));
        var turn = contact ? RotationTuple.get(Blocks.rotationFacing(front.opposite())) : anchor.rotation();
        if (preferred == null) return null;
        int range = KineticSettings.current().placementRange();
        int attempts = RUNS.contains(held) ? 2 : 1;
        for (int attempt = 0; attempt < attempts; attempt++) {
            var step = attempt == 0 ? preferred : preferred.opposite();
            var cursor = new Vector3i(at);
            for (int n = 1; n <= range; n++) {
                cursor.add(step.dx, step.dy, step.dz);
                if (!ToolPlan.loaded(world, cursor.x, cursor.y, cursor.z)) break;
                long pos = BlockPos.pack(cursor.x, cursor.y, cursor.z);
                var next = ToolPlan.block(world, pos);
                if (next == null) break;
                if (next.empty()) {
                    if (!BlockMotion.clear(world, pos) || !PlacementSupport.valid(world, pos, placed, turn)
                            || KineticPlacement.decide(world, placed, cursor,
                                turn, null, null, true).refusal() != null) break;
                    return new End(at, cursor, turn, step, hit.face());
                }
                if (contact || !joins(held, next.id())) break;
                if ((floor || ladder) && !next.rotation().equals(turn)) break;
                var nextFront = Direction.of(panel || beam ? Blocks.rotate(next.rotation(), 0, 0, 1) : Blocks.rotate(next.rotation(), 0, 1, 0));
                if (front.axis() != nextFront.axis() || (panel || ROWS.contains(held)) && front != nextFront) break;
            }
        }
        return null;
    }

    /** Show automatic shaft and gear alignments only where the server chooses the orientation. */
    @Nullable
    private static End guided(GadgetHand hand, Vector3i at, BlockType held) {
        var ref = hand.ref();
        var world = hand.world();
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (head == null || eye == null) return null;
        var look = new Vector3d(head.getDirection());
        var hit = BlockHit.of(world, at, eye, look);
        if (hit == null) return null;
        var face = hit.face();
        var to = new Vector3i(at).add(face.dx, face.dy, face.dz);
        var fit = KineticPlacement.decide(world, held, to, null, eye, look, false);
        if (fit.refusal() != null || fit.rotation() == null) return null;
        var p = fit.target() == null ? to : fit.target();
        var pos = BlockPos.pack(p.x, p.y, p.z);
        if (!ToolPlan.loaded(world, p.x, p.y, p.z) || !BlockMotion.clear(world, pos)
                || !PlacementSupport.valid(world, pos, held, fit.rotation())) return null;
        // Diagonal meshes do not have a single cardinal arrow. Their model marks the exact spot.
        return new End(at, p, fit.rotation(), Direction.of(new Vector3i(p).sub(at)), face);
    }

    @Nullable
    static End fit(GadgetHand hand, boolean drivesOnly) {
        var world = hand.world();
        var id = hand.tool().getItemId();
        boolean line = extendsLine(id);
        var type = id.startsWith("Kinetic_") && hand.tool().getItem().hasBlockType()
            ? BlockType.getAssetMap().getAsset(id) : null;
        boolean guided = type != null && KineticBlock.of(type) != null;
        if (!line && !guided) return null;
        var at = WorkshopAim.find(world, hand.ref(), 8);
        if (at == null || !GadgetHand.visible(world, hand.ref(), at)) return null;
        var anchor = ToolPlan.block(world, BlockPos.pack(at.x, at.y, at.z));
        if (anchor == null || anchor.empty()) return null;
        boolean matched = line && joins(id, anchor.id());
        if (drivesOnly && !(GEARS.contains(id) && GEARS.contains(anchor.id())
                || SHAFTS.contains(id) && SHAFTS.contains(anchor.id())
                || LinearMotion.GANTRY.equals(id) && matched)) return null;
        var end = matched ? extension(hand, at, anchor) : null;
        if (end == null && guided && (!matched || RUNS.contains(id))) end = guided(hand, at, type);
        return end;
    }

    /** The same endpoint and rotation used by the placement event. Never reserve or charge a preview. */
    @Nullable
    public static BlueprintGhosts.Preview preview(World world, PlayerRef player, boolean mark) {
        var hand = GadgetHand.read(world, player, true);
        if (hand == null || hand.crouch()) return null;
        var id = hand.tool().getItemId();
        var end = fit(hand, false);
        if (end == null) return null;
        var p = end.at();
        if (mark) {
            var centre = new Vector3d(p.x + .5, p.y + .5, p.z + .5);
            var audience = List.of(hand.ref());
            ParticleUtil.spawnParticleEffect("Kinetic_Blueprint_Outline", centre, audience, hand.ref().getStore());
            if (end.step() != null) arrow(hand, end, centre);
        }
        return new BlueprintGhosts.Preview(p.x, p.y, p.z, id, end.rotation());
    }

    private static void arrow(GadgetHand hand, End end, Vector3d centre) {
        // Keep the arrow on the visible side of the joint between old and new parts.
        var step = end.step();
        var face = end.face().axis() != step.axis() ? end.face() : step.dy == 0 ? Direction.UP : Direction.SOUTH;
        var joint = new Vector3d(centre).add(.58 * face.dx - .5 * step.dx, .58 * face.dy - .5 * step.dy,
            .58 * face.dz - .5 * step.dz);
        String way = step.name().charAt(0) + step.name().substring(1).toLowerCase(java.util.Locale.ROOT);
        ParticleUtil.spawnParticleEffect("Kinetic_Placement_" + way, joint, List.of(hand.ref()), hand.ref().getStore());
    }

    /** A direction change can switch the animation between the click and the deferred action. */
    static boolean sameDrive(ToolPlan.Block expected, ToolPlan.Block live) {
        return BARE.contains(expected.id()) && expected.id().equals(live.id()) && expected.rotation().equals(live.rotation())
            && GearAxles.fitting(expected.type()).equals(GearAxles.fitting(live.type()))
            && GearAxles.of(expected.type()) == GearAxles.of(live.type());
    }

    static boolean handle(GadgetHand hand, GadgetHand.Aim aim, ToolPlan.Block drive, boolean primary) {
        String tool = hand.tool().getItemId();
        boolean fit = fitting(tool);
        var world = hand.world();
        var at = aim.block();
        FluidPipe.Cover cover = null;
        if (FluidPipe.BLOCK.equals(drive.id())) {
            if (girder(tool) || hand.crouch() || !fit && !(primary && WrenchInteraction.ID.equals(tool))) return false;
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            if (pipe == null) return true;
            if (pipe.cover() != FluidPipe.Cover.NONE) {
                if (fit) return true;
                cover = FluidPipe.Cover.NONE;
            } else {
                if (!fit) cover = FluidPipe.Cover.WINDOW;
                else if (WOOD.equals(tool)) cover = FluidPipe.Cover.WOOD_BRACE;
                else if (METAL.equals(tool) || brace(tool)) cover = FluidPipe.Cover.BRACE;
                else cover = FluidPipe.Cover.CASE;
                if (cover != FluidPipe.Cover.CASE && !MechanicalPumps.straight(world, at.x, at.y, at.z)) {
                    if (fit) hand.tell("A brace needs two opposite connections.");
                    return fit;
                }
            }
        } else {
            if (!fit && !(WrenchInteraction.ID.equals(tool) && hand.crouch() && GearAxles.fitted(drive.type()))) return false;
            if (fit && (brace(tool) || hand.crouch() || !BARE.contains(drive.id()))) return true;
            if (girder(tool) && (!SHAFT.equals(drive.id()) || Blocks.rotate(drive.rotation(), 0, 1, 0).y != 0)) return true;
        }
        if (!safe(hand, aim, drive, fit)) return true;
        var ref = hand.ref();
        if (fit) {
            var event = new PlaceBlockEvent(world.getChunkStore(), hand.tool(), new Vector3i(at), drive.rotation());
            LiveMirror.generated(ref, event);
            if (event.isCancelled() || !at.equals(event.getTargetBlock())
                    || !drive.rotation().equals(event.getRotation()) || !hand.tool().equals(event.getItemInHand())) return true;
        } else {
            var event = new BreakBlockEvent(world.getChunkStore(), hand.tool(), new Vector3i(at), drive.type());
            ref.getStore().invoke(ref, event);
            if (event.isCancelled() || !at.equals(event.getTargetBlock())
                    || drive.type() != event.getBlockType() || !hand.tool().equals(event.getItemInHand())) return true;
        }
        if (!safe(hand, aim, drive, fit)) return true;
        if (cover != null) {
            if (MechanicalPumps.fit(world, at.x, at.y, at.z, cover)) {
                Gadgets.sound(world, aim.pos(), "Shift");
                hand.tell(switch (cover) {
                    case CASE -> "Casing fitted. Existing branches locked.";
                    case BRACE, WOOD_BRACE -> "Bracket fitted. Side connections blocked.";
                    case WINDOW -> "Sight glass fitted.";
                    case NONE -> "Pipe fitting removed.";
                });
            }
            return true;
        }
        var reverse = KineticAnimation.REVERSE_STATE;
        String state = Blocks.state(world, at.x, at.y, at.z).startsWith(reverse) ? reverse : "";
        if (fit && bracket(tool)) {
            state += "FittedBracket_" + (WOOD.equals(tool) ? "Wooden" : "Metal");
        } else if (fit && girder(tool)) {
            String finish = tool.substring("Kinetic_".length(), tool.length() - "_Girder".length());
            String up = Blocks.rotate(drive.rotation(), 1, 0, 0).y != 0 ? "X" : "Z";
            state += "FittedGirder_" + finish + "_" + up;
        } else if (fit) {
            String finish = tool.substring("Kinetic_".length(), tool.length() - "_Casing".length());
            state += "Fitted" + (finish.equals("Riveted") ? "" : finish);
            if (!SHAFT.equals(drive.id())) {
                Direction front = Direction.of(Blocks.rotate(drive.rotation(), 0, 1, 0));
                if (front == null) return true;
                var sockets = GearAxles.of(drive.type());
                if (sockets == GearAxles.FIXED) sockets = KineticPlacement.sockets(world, at, front);
                state += sockets.variant();
            }
        }
        if (Blocks.setState(world, at.x, at.y, at.z, state.isEmpty() ? Blocks.DEFAULT_STATE : state)) {
            KineticNetworks.of(world).controlChanged(at.x, at.y, at.z);
            Gadgets.sound(world, aim.pos(), "Shift");
            hand.tell(fit ? "Cover fitted · Crouch and wrench to remove." : "Cover removed.");
        }
        return true;
    }

    private static boolean safe(GadgetHand hand, GadgetHand.Aim aim, ToolPlan.Block drive, boolean fit) {
        var world = hand.world();
        var at = aim.block();
        var rules = world.getGameplayConfig().getWorldConfig();
        var net = KineticNetworks.of(world);
        return hand.valid() && (fit ? rules.isBlockPlacementAllowed() : rules.isBlockBreakingAllowed(drive.type()))
            && drive.equals(ToolPlan.block(world, aim.pos())) && BlockMotion.intact(world, aim.pos())
            && !net.isSwept(at.x, at.y, at.z) && !net.isCarried(at.x, at.y, at.z) && net.carrying(at.x, at.y, at.z) == null
            && GadgetHand.visible(world, hand.ref(), at);
    }
}
