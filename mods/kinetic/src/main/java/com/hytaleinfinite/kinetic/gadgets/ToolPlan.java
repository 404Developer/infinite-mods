package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Immutable per-click proposal. Equality includes the original blocks, orientation, payment and exact coordinates. */
record ToolPlan(long anchor, Block target, String label, List<Edit> edits) {
    private static final Block AIR = new Block(BlockType.EMPTY, RotationTuple.NONE);
    private static final Set<String> EARTH = Set.of("Soil_Dirt", "Soil_Grass", "Soil_Clay", "Soil_Gravel", "Soil_Sand",
        "Rock_Stone", "Rock_Granite", "Rock_Basalt", "Rock_Marble", "Rock_Slate", "Rock_Sandstone",
        "Rock_Quartzite", "Rock_Shale", "Rock_Volcanic", "Rock_Limestone", "Rock_Stone_Cobble");
    private static final Set<String> DRIVE = Set.of("Kinetic_Shaft", "Kinetic_Cogwheel", "Kinetic_Gearbox",
        "Kinetic_Encased_Shaft", "Kinetic_Encased_Cogwheel");
    private static final Set<String> TRIM = Set.of("Kinetic_Riveted_Stairs", "Kinetic_Riveted_Pillar",
        "Kinetic_Riveted_Brace", "Kinetic_Riveted_Girder", "Kinetic_Riveted_Pane", "Kinetic_Riveted_Window",
        "Kinetic_Riveted_Casing", "Kinetic_Riveted_Vent", "Kinetic_Riveted_Grate", "Kinetic_Riveted_Walkway",
        "Kinetic_Riveted_Slab", "Kinetic_Riveted_Railing", "Kinetic_Riveted_Corner_Rail");

    record Block(BlockType type, RotationTuple rotation) {
        boolean empty() { return type == BlockType.EMPTY; }
        String id() {
            // A stopped shaft can retain its reverse animation state. It still refunds one plain shaft.
            if (type.isState() && KineticAnimation.REVERSE_STATE.equals(type.getCurrentInteractionState())) {
                var base = Blocks.withoutState(type);
                if (base != null && drive(base.getId())) return base.getId();
            }
            return type.getId();
        }
    }

    record Edit(long pos, Block before, Block after) {
        Vector3i at() { return new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)); }
        boolean rotate() { return before.type == after.type; }
        boolean costs() { return !after.empty() && !rotate(); }
        boolean yields() { return !before.empty() && !rotate(); }
    }

    static boolean loaded(World world, int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        return y >= 0 && BlockPos.x(pos) == x && BlockPos.y(pos) == y && BlockPos.z(pos) == z
            && world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(y),
                ChunkUtil.chunkCoordinate(z)) && Blocks.sectionRef(world, x, y, z) != null;
    }

    @Nullable
    static Block block(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!loaded(world, x, y, z)) return null;
        var type = Blocks.type(world, x, y, z);
        if (type == null || type.isUnknown()) return null;
        return type == BlockType.EMPTY ? AIR : new Block(type, Blocks.rotation(world, x, y, z));
    }

    static boolean material(String id, boolean terrain) {
        return (!terrain || EARTH.contains(id)) && ToolSafety.buildable(id);
    }

    static boolean drive(String id) { return id != null && DRIVE.contains(id); }
    static boolean wrenchable(String id) { return id != null && (drive(id) || TRIM.contains(id)); }

    static RotationTuple turn(String id, RotationTuple old) {
        if (!drive(id) && !"Kinetic_Riveted_Pillar".equals(id)) {
            return RotationTuple.of(old.yaw().add(Rotation.Ninety), old.pitch(), old.roll());
        }
        var axis = Blocks.rotate(old, 0, 1, 0);
        var next = axis.y != 0 ? Direction.EAST : axis.x != 0 ? Direction.SOUTH : Direction.UP;
        return RotationTuple.get(Blocks.rotationFacing(next));
    }

    @Nullable
    static ToolPlan prepare(GadgetHand hand, GadgetHand.Aim aim, GadgetSettings settings) {
        var world = hand.world();
        long pos = aim.pos();
        Block target = block(world, pos);
        if (target == null || target.empty()) return null;
        var edits = new ArrayList<Edit>();
        String label = settings.label();
        if (WrenchInteraction.ID.equals(settings.id())) {
            if (!wrenchable(target.id())) return null;
            label = (hand.crouch() ? "Dismantle " : "Rotate ") + GadgetSettings.name(target.id());
            Block next = hand.crouch() ? AIR : new Block(target.type, turn(target.id(), target.rotation));
            edits.add(new Edit(pos, target, next));
        } else {
            boolean terrain = Gadgets.TERRAIN.equals(settings.id());
            String material = settings.sample().isEmpty() ? target.id() : settings.sample();
            if (!material(material, terrain)) {
                hand.tell(terrain ? "Crouch and left-click to sample plain soil or stone."
                    : "Crouch and left-click a plain building block to copy it first.");
                return null;
            }
            var next = new Block(BlockType.getAssetMap().getAsset(material),
                settings.sample().isEmpty() ? target.rotation : settings.rotation());
            if (terrain) {
                if (!EARTH.contains(target.id())) {
                    hand.tell("Point at open ground. Ores, plants and buildings are protected.");
                    return null;
                }
                if (!earth(world, pos, settings, next, edits)) {
                    hand.tell("The brush extends beyond loaded ground.");
                    return null;
                }
            } else if (Gadgets.GUIDE.equals(settings.id())) {
                for (long cell : pattern(aim, settings.mode(), settings.width())) {
                    Block old = block(world, cell);
                    if (next.equals(old)) continue;
                    if (old == null || !old.empty()) {
                        hand.tell("Guide obstructed at " + BlockPos.toString(cell) + ". Choose a clear face.");
                        return null;
                    }
                    edits.add(new Edit(cell, old, next));
                }
            } else return null;
        }
        if (edits.isEmpty()) {
            hand.tell(label + " · Nothing to change here.");
            return null;
        }
        for (var edit : edits) {
            if (!ToolSafety.allowed(world, edit)) {
                hand.tell("Protected, occupied or unsupported at " + BlockPos.toString(edit.pos)
                    + (drive(target.id()) ? ". Stop the drive and detach it first." : "."));
                return null;
            }
        }
        return new ToolPlan(pos, target, label, List.copyOf(edits));
    }

    /** The centre of the first row touches the chosen face. A floor and steps extend away from the builder. */
    static List<Long> pattern(GadgetHand.Aim aim, int mode, int width) {
        if (width < 1 || width > 7 || (width & 1) == 0 || mode < 0 || mode > 5) return List.of();
        long start = BlockPos.offset(aim.pos(), aim.face());
        var forward = aim.forward();
        var cells = new ArrayList<Long>();
        int half = width / 2;
        for (int i = 0; i < (mode == 0 ? 1 : width); i++) {
            int depth = mode == 2 || mode == 5 ? i : 0;
            int height = mode == 2 ? 0 : i;
            int span = mode >= 4 ? 0 : half;
            for (int j = -span; j <= span; j++) {
                if (mode == 3 && i > 0 && i < width - 1 && Math.abs(j) < half) continue;
                cells.add(BlockPos.offset(start, depth * forward.dx - j * forward.dz, height,
                    depth * forward.dz + j * forward.dx));
            }
        }
        return cells;
    }

    /** One layer per stroke. Level cuts bumps or fills one-deep holes to match the clicked height. */
    private static boolean earth(World world, long pos, GadgetSettings settings, Block next, List<Edit> edits) {
        int radius = settings.size();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (4 * (dx * dx + dz * dz) > settings.width() * settings.width()) continue;
                long at = BlockPos.offset(pos, dx, 0, dz), up = BlockPos.offset(at, Direction.UP);
                Block current = block(world, at), above = block(world, up);
                if (current == null || above == null) return false;
                if (settings.mode() == 2 && current.empty() && above.empty()) {
                    var below = block(world, BlockPos.offset(at, Direction.DOWN));
                    if (below == null) return false;
                    if (EARTH.contains(below.id())) edits.add(new Edit(at, current, next));
                    continue;
                }
                if (!EARTH.contains(current.id())) continue;
                if (settings.mode() == 2 && EARTH.contains(above.id())) {
                    var top = block(world, BlockPos.offset(up, Direction.UP));
                    if (top == null) return false;
                    if (top.empty()) edits.add(new Edit(up, above, AIR));
                    continue;
                }
                if (!above.empty()) continue;
                switch (settings.mode()) {
                    case 0 -> edits.add(new Edit(up, above, next));
                    case 1 -> edits.add(new Edit(at, current, AIR));
                    case 3 -> {
                        if (current.type != next.type) edits.add(new Edit(at, current, next));
                    }
                    default -> { }
                }
            }
        }
        return true;
    }

    int count() { return (int) edits.stream().filter(Edit::costs).count(); }
    String material() {
        for (var edit : edits) if (edit.costs()) return edit.after.id();
        return "";
    }

    String description(boolean creative) {
        int cost = count();
        int removed = (int) edits.stream().filter(Edit::yields).count();
        return label + (cost == 0 ? "" : " · " + (creative ? "place " : "pay ") + cost + " " + GadgetSettings.name(material()))
            + (removed == 0 ? "" : " · remove " + removed);
    }

    void draw(Ref<EntityStore> player) {
        var viewers = List.of(player);
        for (var edit : edits) {
            var at = edit.at();
            ParticleUtil.spawnParticleEffect(edit.yields() ? "Infinite_Outline_In_The_Way" : "Kinetic_Blueprint_Outline",
                new Vector3d(at.x + .5, at.y + .5, at.z + .5), viewers, player.getStore());
        }
    }
}
