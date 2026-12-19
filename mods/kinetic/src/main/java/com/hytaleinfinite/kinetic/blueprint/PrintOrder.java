package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.Base64;
import java.util.BitSet;
import java.util.UUID;
import javax.annotation.Nullable;

/** Exact material and site records allow a confirmed order to recheck the live terrain after reload. */
final class PrintOrder {
    static final BuilderCodec<PrintOrder> CODEC = BuilderCodec.builder(PrintOrder.class, PrintOrder::new)
        .append(new KeyedCodec<>("Operator", Codec.UUID_STRING), (o, v) -> o.operator = v, o -> o.operator)
        .documentation("The operator who confirmed this order and its site permissions.").add()
        .append(new KeyedCodec<>("Layout", Codec.STRING), (o, v) -> o.key = v.length() == 64 ? v : "", o -> o.key)
        .documentation("Drawing, destination, orientation and world.").add()
        .append(new KeyedCodec<>("Fill", Codec.BOOLEAN), (o, v) -> o.fill = v, o -> o.fill)
        .documentation("Leave occupied sites alone.").add()
        .append(new KeyedCodec<>("Mode", Codec.STRING), (o, v) -> o.mode = v, o -> o.mode)
        .documentation("Which obstructions the operator chose to replace.").add()
        .append(new KeyedCodec<>("Dismantle", Codec.BOOLEAN), (o, v) -> o.dismantle = v, o -> o.dismantle)
        .documentation("Allows removing eligible empty equipment in this confirmed order only.").add()
        .append(new KeyedCodec<>("Changes", new ArrayCodec<>(PrintChange.CODEC, n -> {
            if (n > BlueprintStation.MAX_LAYOUT + AirPlan.MAX_REMOVALS) throw new IllegalArgumentException("Too many changes");
            return new PrintChange[n];
        })), (o, v) -> o.changes = v, o -> o.changes)
        .documentation("Original block and fluid states for replacements and unfilled spaces.").add()
        .append(new KeyedCodec<>("Paused", Codec.BOOLEAN), (o, v) -> o.paused = v, o -> o.paused)
        .documentation("An operator pause survives the reload.").add()
        .append(new KeyedCodec<>("Approved", Codec.STRING), (o, v) -> o.approved = bits(v), o -> encode(o.approved))
        .documentation("Drawing cells that passed the original operator's placement checks.").add()
        .append(new KeyedCodec<>("Removals", Codec.STRING), (o, v) -> o.removals = bits(v), o -> encode(o.removals))
        .documentation("Remaining blank cells that passed the original operator's removal checks.").add()
        .append(new KeyedCodec<>("Built", Codec.STRING), (o, v) -> o.built = bits(v), o -> encode(o.built))
        .documentation("Cells placed by this order that may be joined when finished.").add()
        .append(new KeyedCodec<>("Skipped", Codec.STRING), (o, v) -> o.skipped = bits(v), o -> encode(o.skipped))
        .documentation("Missing supplies to report at completion.").add().build();

    private UUID operator;
    private BitSet approved = new BitSet(), removals = new BitSet();
    private int reviewIndex;
    private int reviewAir;
    private int reviewingBelt = -1, nextSegment;
    String key = "";
    private boolean fill;
    boolean paused, dismantle;
    private String mode = "";
    private PrintChange[] changes = {};
    private BitSet built = new BitSet(), skipped = new BitSet();

    private PrintOrder() {}

    PrintOrder(PlayerRef viewer, String key, BlueprintStation.Mode mode, boolean dismantle) {
        this.dismantle = mode.destructive() && dismantle;
        operator = viewer.getUuid();
        this.key = key;
        this.fill = mode == BlueprintStation.Mode.FILL;
        this.mode = mode.name();
    }

    static String encode(BitSet cells) {
        return Base64.getEncoder().encodeToString(cells.toByteArray());
    }

    static BitSet bits(String data) {
        try {
            if (data.length() <= 4 * Math.ceilDiv(BlueprintStation.MAX_LAYOUT, 24)) {
                var value = BitSet.valueOf(Base64.getDecoder().decode(data));
                if (value.length() <= BlueprintStation.MAX_LAYOUT) return value;
            }
        } catch (IllegalArgumentException invalid) {
            // Malformed marks must never grant permission to join an existing block.
        }
        return new BitSet();
    }

    BlueprintStation.Mode mode() {
        if (mode.isEmpty()) return fill ? BlueprintStation.Mode.FILL : BlueprintStation.Mode.STRICT;
        return BlueprintStation.Mode.valueOf(mode);
    }

    boolean valid() {
        if (operator == null || key.isEmpty()) return false;
        try { return mode() != null; }
        catch (IllegalArgumentException invalid) { return false; }
    }

    @Nullable
    PlayerRef operator(World world) {
        var ref = MachineOwners.player(world, operator);
        return ref == null ? null : ref.getStore().getComponent(ref, PlayerRef.getComponentType());
    }

    UUID builder() { return operator; }
    boolean approved(int index) { return approved.get(index); }
    boolean removal(int index) { return removals.get(index); }

    void installed(World world, String id, org.joml.Vector3i at) {
        MachineOwners.printed(world, id, at, operator);
        com.hytaleinfinite.kinetic.freight.StockTuning.printed(world, id, at, operator);
    }

    /** Limit hook dispatch per tick even for a large drawing. A denial never authorizes a later write. */
    boolean review(World world, BlueprintStation station, BlueprintPreview job, int cursor) {
        var actor = BlueprintPreview.owner(world, job.viewer);
        if (actor == null || !operator.equals(job.viewer.getUuid())
                || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
        var sheet = station.inventory().getItemStack((short) 0);
        int budget = Math.min(32, com.hytaleinfinite.kinetic.KineticSettings.current().printerCheckBudget());
        boolean changed = false;
        var air = job.air;
        if (air != null) {
            reviewAir = Math.max(reviewAir, air.cleared);
            while (reviewAir < air.count() && budget-- > 0) {
                int i = reviewAir++;
                if (removals.get(i)) continue;
                var at = air.position(i);
                if (!BlueprintPlan.loaded(world, at.x, at.y, at.z)) continue;
                var edit = air.edit(world, i, at);
                boolean allow = edit != null && edit.allowed(world) && edit.permitBreak(world, actor, sheet);
                if (!station.stillPrinting(job) || !actor.equals(BlueprintPreview.owner(world, job.viewer))) return changed;
                if (allow) {
                    removals.set(i);
                    changed = true;
                }
            }
        }
        reviewIndex = Math.max(reviewIndex, cursor);
        while (reviewIndex < job.layout.cells().size() && budget-- > 0) {
            int i = reviewIndex++;
            if (approved.get(i) || job.present.get(i)) continue;
            var cell = job.layout.cells().get(i);
            boolean allow;
            if (cell.connector()) {
                if (reviewingBelt != i) {
                    reviewingBelt = i;
                    nextSegment = 0;
                }
                var belt = cell.belt();
                allow = belt.review(world, actor, job.target(i), nextSegment);
                if (allow && ++nextSegment < belt.path().length()) {
                    if (!station.stillPrinting(job) || !actor.equals(BlueprintPreview.owner(world, job.viewer))) return changed;
                    reviewIndex = i;
                    continue;
                }
                reviewingBelt = -1;
            } else {
                allow = BlueprintPlacement.review(world, job, i, actor, sheet);
            }
            if (!station.stillPrinting(job) || !actor.equals(BlueprintPreview.owner(world, job.viewer))) return changed;
            if (allow) {
                approved.set(i);
                changed = true;
            }
        }
        return changed;
    }

    PrintOrder saved(@Nullable BlueprintPreview job, boolean paused) {
        var copy = new PrintOrder();
        copy.operator = operator;
        copy.key = key;
        copy.fill = fill;
        copy.mode = mode;
        copy.dismantle = dismantle;
        copy.changes = job == null ? changes : job.changes();
        copy.paused = paused;
        copy.approved = (BitSet) approved.clone();
        copy.removals = job != null && job.air != null
            ? removals.get(job.air.cleared, job.air.count()) : (BitSet) removals.clone();
        copy.built = (BitSet) (job == null ? built : job.built).clone();
        copy.skipped = (BitSet) (job == null ? skipped : job.skipped).clone();
        return copy;
    }

    boolean restore(BlueprintPreview job, int progress) {
        job.built.or(built.get(0, progress));
        job.skipped.or(skipped.get(0, progress));
        if (!job.resume(changes) || approved.length() > job.layout.cells().size()
                || removals.length() > (job.air == null ? 0 : job.air.count())) return false;
        job.authorization = this;
        return true;
    }
}
