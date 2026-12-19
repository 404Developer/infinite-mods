package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.blueprint.BlueprintMaterials;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Survey before writing so an overlay or connected brush never expands into its own output. */
final class LandscapeStroke {
    private static final ToolPlan.Block AIR = new ToolPlan.Block(BlockType.EMPTY, RotationTuple.NONE);
    private final GadgetHand hand;
    private final LandscapeBrush brush;
    private final long anchor;
    private final ToolPlan.Block source;
    private final Direction face;
    private final ToolPlan.Block ink;
    private final long seed;
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    private final LongOpenHashSet seen = new LongOpenHashSet();
    private final LongOpenHashSet floor = new LongOpenHashSet();
    private final List<ToolPlan.Edit> edits = new ArrayList<>();
    private int scanned, index, changed, skipped;
    private boolean surveyed;

    private LandscapeStroke(GadgetHand hand, LandscapeBrush brush, long pos, ToolPlan.Block source,
                            Direction face, ToolPlan.Block ink) {
        this.hand = hand;
        this.brush = brush;
        this.anchor = pos;
        this.source = source;
        this.face = face;
        this.ink = ink;
        this.seed = hand.world().getTick() * 0x9e3779b97f4a7c15L;
        if (brush.connected()) {
            queue.enqueue(pos);
            seen.add(pos);
        }
    }

    private static final String SAMPLE = "LandscapeSample", FACING = "LandscapeFacing";

    private static String pinnedId(ItemStack staff) {
        try {
            var id = staff.getFromMetadataOrNull(SAMPLE, Codec.STRING);
            return id == null ? "" : id;
        } catch (RuntimeException malformed) {
            return "";
        }
    }

    static boolean pinned(ItemStack staff) { return !pinnedId(staff).isEmpty(); }

    /** Sample a real material and its orientation, never a live component, owner or inventory. */
    static boolean pick(GadgetHand hand) {
        if (!hand.valid() || !hand.creative()) return false;
        var text = new KineticText(hand.player());
        var world = hand.world();
        var at = WorkshopAim.survey(world, hand.ref(), 128);
        String id = "";
        int facing = 0;
        if (at != null) {
            var block = ToolPlan.block(world, Blocks.origin(world, at.x, at.y, at.z));
            var type = block == null ? null : Masonry.stock(block.type());
            if (type == null || block.empty() || !material(type.getId())) {
                hand.tell(text.ui("landscape.sample"));
                return false;
            }
            var chosen = new ToolPlan.Block(type, block.rotation());
            if (!pinned(hand.tool()) || !chosen.equals(sample(hand))) {
                id = type.getId();
                facing = block.rotation().index();
            }
        } else if (!pinned(hand.tool())) {
            hand.tell(text.ui("landscape.aim"));
            return false;
        }
        var staff = hand.tool().withMetadata(SAMPLE, Codec.STRING, id).withMetadata(FACING, Codec.INTEGER, facing);
        if (!hand.valid() || !hand.bar().replaceItemStackInSlot(hand.slot(), hand.tool(), staff).succeeded()) return false;
        hand.tell(id.isEmpty() ? text.ui("landscape.released")
            : text.ui("landscape.pinned", GadgetSettings.name(id, hand.player().getLanguage())));
        return true;
    }

    @Nullable
    static ToolPlan.Block sample(GadgetHand hand) {
        String chosen = pinnedId(hand.tool());
        if (!chosen.isEmpty()) {
            try {
                var index = hand.tool().getFromMetadataOrNull(FACING, Codec.INTEGER);
                if (index == null || index < 0 || index >= RotationTuple.VALUES.length || !material(chosen)) return null;
                return new ToolPlan.Block(BlockType.getAssetMap().getAsset(chosen), RotationTuple.VALUES[index]);
            } catch (RuntimeException malformed) {
                return null;
            }
        }
        var sample = hand.bar().getItemStack((short) ((hand.slot() + 1) % hand.bar().getCapacity()));
        if (ItemStack.isEmpty(sample)) return null;
        String id = sample.getItemId();
        return material(id) ? new ToolPlan.Block(BlockType.getAssetMap().getAsset(id), RotationTuple.NONE) : null;
    }

    private static boolean material(String id) {
        return ToolSafety.buildable(id) || BlueprintMaterials.landscape(id);
    }

    @Nullable
    static LandscapeStroke aim(GadgetHand hand) {
        if (!hand.creative() || !hand.valid() || !LandscapePage.ITEM.equals(hand.tool().getItemId())) return null;
        var at = WorkshopAim.survey(hand.world(), hand.ref(), 128);
        if (at == null) {
            hand.tell(new KineticText(hand.player()).ui("landscape.aim"));
            return null;
        }
        var hit = BlockHit.of(hand.world(), hand.ref().getStore(), hand.ref(), at);
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var base = ToolPlan.block(hand.world(), pos);
        if (hit == null || base == null || base.empty()) return null;
        var brush = LandscapeBrush.read(hand.tool());
        var ink = brush.action() == LandscapeBrush.CLEAR ? AIR : sample(hand);
        if (ink == null) {
            hand.tell(new KineticText(hand.player()).ui("landscape.sample"));
            return null;
        }
        return new LandscapeStroke(hand, brush, pos, base, hit.face(), ink);
    }

    private boolean near(long pos) {
        return Math.abs(BlockPos.x(pos) - BlockPos.x(anchor)) <= 33
            && Math.abs(BlockPos.y(pos) - BlockPos.y(anchor)) <= 33
            && Math.abs(BlockPos.z(pos) - BlockPos.z(anchor)) <= 33;
    }

    private boolean valid() {
        if (!hand.valid() || !ink.empty() && !ink.equals(sample(hand))) return false;
        var eye = BlockHit.eye(hand.ref().getStore(), hand.ref());
        if (eye == null || !eye.isFinite()) return false;
        double x = Math.max(0, Math.abs(eye.x - BlockPos.x(anchor) - .5) - .5);
        double y = Math.max(0, Math.abs(eye.y - BlockPos.y(anchor) - .5) - .5);
        double z = Math.max(0, Math.abs(eye.z - BlockPos.z(anchor) - .5) - .5);
        return x * x + y * y + z * z <= 128 * 128;
    }

    /** Bound both world lookups and event dispatch even on a completely empty 32-cube. */
    boolean step() {
        if (!valid()) return false;
        long start = System.nanoTime();
        if (!surveyed) {
            for (int count = 0; count < 768; count++) {
                if (brush.connected() ? queue.isEmpty() : scanned == brush.width() * brush.depth() * brush.height()) {
                    surveyed = true;
                    break;
                }
                long pos = brush.connected() ? queue.dequeueLong() : brush.cell(anchor, face, scanned++);
                if (near(pos) && brush.inside(anchor, face, pos)) inspect(pos);
                if (count % 32 == 31 && System.nanoTime() - start >= 2_000_000) return true;
            }
            if (!surveyed) return true;
        }
        for (int count = 0; index < edits.size() && count < 128; count++) {
            if (!valid()) return false;
            var edit = edits.get(index++);
            var world = hand.world();
            var at = edit.at();
            var cover = edit.before().empty() ? null : BlockMotion.printSurface(world, edit.pos());
            var change = new PrinterEdit(edit, cover);
            if (allowed(edit, change) && permitted(edit) && valid() && allowed(edit, change)
                    && change.write(world, at.x, at.y, at.z, true)) changed++;
            else skipped++;
            if (System.nanoTime() - start >= 2_000_000) break;
        }
        if (index < edits.size()) return true;
        var labels = new KineticText(hand.player());
        hand.tell(brush.label(labels) + "  ·  " + labels.ui("landscape.changed", changed)
            + (skipped == 0 ? "" : "  ·  " + labels.ui("landscape.skipped", skipped)));
        if (changed > 0) Gadgets.sound(hand.world(), anchor, "Shift");
        return false;
    }

    private boolean permitted(ToolPlan.Edit edit) {
        if (!ToolEdits.permission(hand, edit)) return false;
        var world = hand.world();
        var at = edit.at();
        if (!edit.before().empty()) {
            for (long cell : Blocks.spaces(world, at.x, at.y, at.z)) {
                if (cell == edit.pos()) continue;
                var prior = ToolPlan.block(world, cell);
                if (prior == null || !ToolEdits.permission(hand, new ToolPlan.Edit(cell, prior, AIR))) return false;
            }
        }
        var next = edit.after();
        return next.empty() || BlueprintMaterials.landscapeCells(edit.pos(), next.type(), next.rotation(),
            cell -> cell == edit.pos() || ToolEdits.permission(hand, new ToolPlan.Edit(cell, AIR, next)));
    }

    /** Recheck the final support and the original cell after protection handlers have run. */
    private boolean allowed(ToolPlan.Edit edit, PrinterEdit change) {
        var world = hand.world();
        var rules = world.getGameplayConfig().getWorldConfig();
        var at = edit.at();
        if (Fluids.fluid(world, at.x, at.y, at.z) != null) return false;
        boolean large = !edit.before().empty() && Blocks.spaces(world, at.x, at.y, at.z).length > 1;
        if (large ? !ToolSafety.decoration(world, edit) : !change.allowed(world)) return false;
        if (!edit.before().empty() && (!rules.isBlockBreakingAllowed(edit.before().type())
                || !rules.isBlockGatheringAllowed() || Blocks.origin(world, at.x, at.y, at.z) != edit.pos())) return false;
        var next = edit.after();
        return next.empty() || BlueprintMaterials.supported(world, edit.pos(), next.id(), next.rotation());
    }

    private boolean connected(long pos, ToolPlan.Block block) {
        if (!brush.connected()) return true;
        if (block.type() != source.type()) return false;
        if (brush.shape() == LandscapeBrush.SURFACE) {
            var outside = ToolPlan.block(hand.world(), BlockPos.offset(pos, face));
            if (outside == null || !outside.empty()) return false;
        }
        for (Direction side : Direction.ALL) {
            if (brush.shape() == LandscapeBrush.SURFACE && (side == face || side == face.opposite())) continue;
            long next = BlockPos.offset(pos, side);
            if (near(next) && brush.inside(anchor, face, next) && seen.add(next)) queue.enqueue(next);
        }
        return true;
    }

    private void inspect(long pos) {
        var block = ToolPlan.block(hand.world(), pos);
        if (block == null || !connected(pos, block)) return;
        switch (brush.action()) {
            case LandscapeBrush.PLACE, LandscapeBrush.FILL -> {
                if (brush.connected()) outside(pos, face);
                else if (block.empty()) propose(pos, block, ink);
            }
            case LandscapeBrush.REPLACE, LandscapeBrush.CLEAR -> {
                if (!block.empty()) propose(pos, block, ink);
            }
            case LandscapeBrush.OVERLAY -> {
                if (!block.empty()) outside(pos, Direction.UP);
            }
            case LandscapeBrush.FLATTEN -> {
                // Boxes, spheres and cylinders visit each column from its bottom up.
                int dy = BlockPos.y(pos) - BlockPos.y(anchor);
                long column = BlockPos.offset(pos, 0, -dy, 0);
                if (dy > 0) {
                    if (!block.empty()) propose(pos, block, AIR);
                } else if (brush.connected()) {
                    if (!floor.add(column)) return;
                    for (int i = dy + 1; i <= 0; i++) {
                        long p = BlockPos.offset(column, 0, i, 0);
                        var next = ToolPlan.block(hand.world(), p);
                        if (next == null || !next.empty()) break;
                        propose(p, next, ink);
                    }
                } else if (!block.empty()) floor.add(column);
                else if (floor.contains(column)) propose(pos, block, ink);
            }
            default -> throw new IllegalStateException();
        }
    }

    private void outside(long pos, Direction normal) {
        long next = BlockPos.offset(pos, normal);
        if (!near(next)) return;
        var block = ToolPlan.block(hand.world(), next);
        if (block != null && block.empty()) propose(next, block, ink);
    }

    private void propose(long pos, ToolPlan.Block block, ToolPlan.Block after) {
        if (!brush.paint(pos, seed) || block.type() == after.type()) return;
        if (!block.empty() && !material(Blocks.withoutState(block.type()).getId())) {
            skipped++;
            return;
        }
        edits.add(new ToolPlan.Edit(pos, block, after));
    }
}
