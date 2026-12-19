package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.GroundMaterials;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Immutable per-click proposal. Equality includes the original blocks, orientation, payment and exact coordinates. */
record ToolPlan(long anchor, Block target, List<Edit> edits) {
    private static final Block AIR = new Block(BlockType.EMPTY, RotationTuple.NONE);

    record Block(BlockType type, RotationTuple rotation) {
        boolean empty() { return type == BlockType.EMPTY; }
        String id() {
            // Reverse animation and open axle ends are states of the same refundable part.
            if (type.isState()) {
                var base = Blocks.withoutState(type);
                if (base != null && Gadgets.wrenchable(base.getId())) return base.getId();
            }
            return type.getId();
        }
    }

    record Edit(long pos, Block before, Block after) {
        Vector3i at() { return new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)); }
        boolean rotate() { return before.type == after.type; }
        boolean door() { return Gadgets.DOOR.equals(before.id()); }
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
        return (!terrain || GroundMaterials.terrain(id)) && ToolSafety.buildable(id, terrain);
    }

    @Nullable
    static ToolPlan prepare(GadgetHand hand, GadgetHand.Aim aim, GadgetSettings settings) {
        var world = hand.world();
        long pos = aim.pos();
        Block target = block(world, pos);
        if (target == null || target.empty()) return null;
        var edits = new ArrayList<Edit>();
        if (WrenchInteraction.ID.equals(settings.id())) {
            if (!Gadgets.wrenchable(target.id())) return null;
            if (hand.crouch() && com.hytaleinfinite.kinetic.freight.MarketCloth.ID.equals(target.id())) {
                var cloth = com.hytaleinfinite.kinetic.freight.StockMarket.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                if (cloth == null || !cloth.editable(hand.player().getUuid())) {
                    hand.tell("Only the owner can collect this Market Cloth with a wrench.");
                    return null;
                }
            }
            if (Gadgets.DOOR.equals(target.id())) {
                if (!hand.crouch()) {
                    hand.tell("Right-click to change door mode. Crouch and left-click to collect a closed panel.");
                    return null;
                }
                // Keep the visible hit for reach checks, but remove and refund only the lower block.
                pos = Blocks.origin(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                target = block(world, pos);
                if (target == null || !Gadgets.DOOR.equals(target.id())) return null;
            }
            if (aim.chosen() != null && hand.crouch()) return null;
            var rotation = hand.crouch() ? null : aim.chosen() != null
                ? WrenchParts.orient(target, aim.chosen()) : WrenchParts.turn(target, aim.face());
            if (aim.chosen() != null && (rotation == null || rotation.equals(target.rotation()))) return null;
            if (rotation == null && !hand.crouch()) {
                hand.tell("This fitting has no turn. Crouch and left-click with the wrench to collect it.");
                return null;
            }
            Block next = hand.crouch() ? AIR : new Block(target.type, rotation);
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
                if (!GroundMaterials.terrain(target.id())) {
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
            var labels = new KineticText(hand.player());
            hand.tell(settings.label(labels) + " · " + labels.ui("tools.nothing"));
            return null;
        }
        for (var edit : edits) {
            boolean pickup = WrenchInteraction.ID.equals(settings.id()) && edit.after().empty() && edits.size() == 1;
            if (!ToolSafety.allowed(world, edit, pickup)) {
                if (pickup && edit.door()) {
                    hand.tell("Close and unpower the door row. Check both halves for attachments and obstructions.");
                    return null;
                }
                if (pickup && "Kinetic_Music_Box".equals(edit.before().id())) {
                    hand.tell("Check supports and permissions. Take out the cylinder and close the Music Box before pickup.");
                    return null;
                }
                hand.tell("Protected, occupied or unsupported at " + BlockPos.toString(edit.pos)
                    + (Gadgets.wrenchable(target.id()) ? ". Check fluids, moving parts and supports." : "."));
                return null;
            }
        }
        return new ToolPlan(pos, target, List.copyOf(edits));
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
                    if (GroundMaterials.terrain(below.id())) edits.add(new Edit(at, current, next));
                    continue;
                }
                if (!GroundMaterials.terrain(current.id())) continue;
                if (settings.mode() == 2 && GroundMaterials.terrain(above.id())) {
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

    String label(GadgetHand hand, GadgetSettings settings, KineticText labels) {
        if (!WrenchInteraction.ID.equals(settings.id())) return settings.label(labels);
        return labels.ui(hand.crouch() ? "tools.dismantle" : "tools.rotate",
            GadgetSettings.name(target.id(), hand.player().getLanguage()));
    }

    String description(GadgetHand hand, GadgetSettings settings, KineticText labels) {
        int cost = count();
        int removed = (int) edits.stream().filter(Edit::yields).count();
        return label(hand, settings, labels)
            + (cost == 0 ? "" : " · " + labels.ui(hand.creative() ? "tools.place" : "tools.pay",
                cost + " " + GadgetSettings.name(material(), hand.player().getLanguage())))
            + (removed == 0 ? "" : " · " + labels.ui("tools.remove", removed));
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
