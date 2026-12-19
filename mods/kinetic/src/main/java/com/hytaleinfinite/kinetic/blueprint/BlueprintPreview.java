package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.building.Masonry;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.gadgets.PrinterEdit;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** One viewer's proposed locations. Actual placement always checks the live world again. */
final class BlueprintPreview {
    static final String OUTLINE = "Kinetic_Blueprint_Outline";
    private static final String OBSTRUCTION = "Infinite_Outline_In_The_Way";
    private static final int REFRESH = 36;
    private static final int BATCH = 32;

    private static final java.util.concurrent.atomic.AtomicLong sequence = new java.util.concurrent.atomic.AtomicLong();
    final long order = sequence.incrementAndGet();
    @Nullable PlayerRef viewer;
    @Nullable PrintOrder authorization;
    final BlueprintPlan layout;
    final BitSet present = new BitSet();
    final BitSet skipped = new BitSet();
    final BitSet built = new BitSet();
    private final Map<Integer, PrintChange> replacements = new HashMap<>();
    private final BlueprintStation.Mode mode;
    final boolean dismantle;
    @Nullable final AirPlan air;
    private boolean scanned, checkingAir, checkingSite;
    boolean confirming;
    private int offset;
    private String problem = "";
    private final Vector3i origin;
    private int age;
    private int lastObstruction = -4;

    BlueprintPreview(@Nullable PlayerRef viewer, BlueprintPlan layout, int x, int y, int z, BlueprintStation.Mode mode) {
        this(viewer, layout, x, y, z, mode, false);
    }

    BlueprintPreview(@Nullable PlayerRef viewer, BlueprintPlan layout, int x, int y, int z, BlueprintStation.Mode mode,
                     boolean dismantle) {
        this.mode = mode;
        this.dismantle = mode.destructive() && dismantle;
        this.viewer = viewer;
        this.layout = layout;
        origin = new Vector3i(x, y, z);
        air = mode == BlueprintStation.Mode.EXACT ? new AirPlan(layout, origin, this.dismantle) : null;
    }

    /** Authorization ends with this visit. It is never reconstructed from a saved player identifier. */
    @Nullable
    static Ref<EntityStore> nearby(World world, PlayerRef player, int x, int y, int z, int range) {
        var ref = owner(world, player);
        if (ref == null) return null;
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= range * range
            ? ref : null;
    }

    /** Online checks must use the original living operator in this world. */
    @Nullable
    static Ref<EntityStore> owner(World world, @Nullable PlayerRef player) {
        if (player == null) return null;
        var ref = player.getReference();
        var store = world.getEntityStore().getStore();
        if (ref == null || !ref.isValid() || ref.getStore() != store
                || store.getComponent(ref, PlayerRef.getComponentType()) != player
                || store.getComponent(ref, Player.getComponentType()) == null
                || store.getComponent(ref, DeathComponent.getComponentType()) != null) return null;
        return store.getComponent(ref, TransformComponent.getComponentType()) == null ? null : ref;
    }

    Vector3i targetOrigin() { return new Vector3i(origin); }

    Vector3i target(int index) {
        var cell = layout.cells().get(index);
        return new Vector3i(origin).add(cell.x(), cell.y(), cell.z());
    }

    boolean matches(World world, int index, Vector3i at) {
        var cell = layout.cells().get(index);
        if (cell.water()) {
            var fluid = Fluids.fluid(world, at.x, at.y, at.z);
            return fluid != null && cell.item().equals(fluid.getId()) && Fluids.level(world, at.x, at.y, at.z) > 0;
        }
        if (cell.mount()) return PlanDisplays.matches(world, cell, at);
        if (cell.belt() != null) return cell.belt().matches(world, at);
        var type = Masonry.stock(Blocks.type(world, at.x, at.y, at.z));
        var shape = Footprint.of(type, cell.rotation());
        return shape != null && type.getId().equals(cell.item()) && shape.complete(world, at.x, at.y, at.z)
            && (Blocks.joining(type) || type.getVariantRotation() == VariantRotation.None && !BlueprintMaterials.machine(cell.item())
                || Blocks.rotation(world, at.x, at.y, at.z).equals(cell.rotation()));
    }

    private static boolean fits(World world, BlueprintPlan.Cell cell, Vector3i at) {
        if (cell.water()) return PlanWater.available(cell.item());
        var type = BlockType.getAssetMap().getAsset(cell.item());
        var shape = Footprint.of(type, cell.rotation());
        return shape != null && shape.clear(world, at.x, at.y, at.z, type, cell.rotation(), false);
    }

    boolean ignore(World world, int index, Vector3i at) {
        if (layout.cells().get(index).belt() != null || layout.cells().get(index).mount()
                || mode != BlueprintStation.Mode.FILL && mode != BlueprintStation.Mode.SOLID) return false;
        var existing = Blocks.type(world, at.x, at.y, at.z);
        if (existing == null || existing == BlockType.EMPTY || PrinterEdit.soft(world, at)) return false;
        if (mode == BlueprintStation.Mode.FILL || layout.cells().get(index).water()) return true;
        var planned = BlockType.getAssetMap().getAsset(layout.cells().get(index).item());
        return planned == null || !existing.isCubeDrawType() || !planned.isCubeDrawType();
    }

    boolean unchanged(World world, int index, Vector3i at) {
        var before = replacements.get(index);
        return before == null || before.matches(world, at);
    }

    boolean replacement(World world, int index, Vector3i at) {
        var before = replacements.get(index);
        return before != null && before.matches(world, at);
    }

    PrintChange[] changes() {
        var result = new java.util.ArrayList<PrintChange>(replacements.size());
        replacements.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> result.add(e.getValue()));
        if (air != null) result.addAll(air.remaining());
        return result.toArray(PrintChange[]::new);
    }

    boolean resume(PrintChange[] changes) {
        for (var change : changes) {
            if (change == null || !change.valid()) return false;
            if (change.index < 0) {
                if (air == null || !air.resume(change)) return false;
            } else if (mode == BlueprintStation.Mode.STRICT || change.index >= layout.cells().size()
                    || replacements.putIfAbsent((int) change.index, change) != null) return false;
        }
        if (air != null) air.loaded();
        return true;
    }

    boolean checking() { return checkingSite || checkingAir; }

    String advanceCheck(World world) {
        if (checkingSite) return checkSite(world);
        if (checkingAir && air != null) {
            air.scan(world);
            checkingAir = air.checking();
            problem = air.issue();
            if (!checkingAir) {
                age = 0;
                lastObstruction = problem.isEmpty() ? -4 : 0;
            }
        }
        return problem;
    }

    String confirmation() {
        if (air != null) return air.issue().isEmpty()
            ? "Clear " + air.count() + " · Replace " + replacements.size() + " · Print to confirm" : air.issue();
        return replacements.isEmpty() ? "Preview · Print to confirm"
            : "Replace " + replacements.size() + " blocks · Print to confirm";
    }

    /** Existing matching blocks cost nothing. Never promise permission until the live placement event. */
    String scan(World world) {
        present.clear();
        problem = "";
        offset = 0;
        return checkSite(world);
    }

    private String checkSite(World world) {
        int end = Math.min(offset + KineticSettings.current().printerCheckBudget(), layout.cells().size());
        for (int i = offset; i < end; i++) {
            var at = target(i);
            if (!BlueprintPlan.loaded(world, at.x, at.y, at.z)) {
                problem = "Keep the full site loaded";
            } else if (matches(world, i, at)) {
                present.set(i);
            } else if (layout.cells().get(i).mount()) {
                if (!PlanDisplays.clear(world, layout.cells().get(i), at, true) && problem.isEmpty())
                    problem = PlanDisplays.occupied(layout.cells().get(i)) + coordinates(at);
            } else if (layout.cells().get(i).connector()) {
                if (!layout.cells().get(i).belt().clear(world, at, true) && problem.isEmpty())
                    problem = "Blocked belt at " + coordinates(at);
            } else if (ignore(world, i, at)) {
                present.set(i);
            } else if (!fits(world, layout.cells().get(i), at)) {
                if (problem.isEmpty()) problem = "Blocked footprint at " + coordinates(at);
            } else if (Blocks.type(world, at.x, at.y, at.z) != BlockType.EMPTY || Fluids.fluid(world, at.x, at.y, at.z) != null) {
                var cell = layout.cells().get(i);
                var edit = mode.destructive() || mode == BlueprintStation.Mode.FILL && PrinterEdit.soft(world, at)
                    ? PrinterEdit.prepare(world, BlockPos.pack(at.x, at.y, at.z), cell.item(), cell.rotation(), true, dismantle) : null;
                if (edit == null || !edit.allowed(world)) {
                    if (problem.isEmpty()) problem = "Blocked at " + coordinates(at);
                } else if (!scanned) {
                    replacements.put(i, PrintChange.capture(i, world, at));
                } else if (!replacement(world, i, at)) {
                    if (problem.isEmpty()) problem = "Site changed · Preview again";
                }
            }
        }
        offset = end;
        checkingSite = offset < layout.cells().size();
        if (checkingSite) return "Checking site · " + offset + " / " + layout.cells().size();
        if (air != null && problem.isEmpty()) {
            if (!scanned) air.scan(world);
            checkingAir = air.checking();
            problem = air.issue();
        }
        scanned = true;
        if (!problem.isEmpty() && !checking()) lastObstruction = age;
        return problem;
    }

    /** Repeated clicks on an obstructed site cannot trigger a full scan every packet. */
    boolean canRecheck() {
        return !checking() && age - lastObstruction >= 4;
    }

    static String coordinates(Vector3i at) {
        return at.x + ", " + at.y + ", " + at.z;
    }

    /** Spread large drawings across frames. Only the player who pressed Preview gets the outlines. */
    boolean show(World world, Ref<EntityStore> player) {
        int frames = Math.max(REFRESH, Math.ceilDiv(layout.cells().size(), BATCH));
        int first = (age % frames) * BATCH;
        for (int i = first; i < Math.min(first + BATCH, layout.cells().size()); i++) {
            var at = target(i);
            if (!BlueprintPlan.loaded(world, at.x, at.y, at.z)) continue;
            present.set(i, matches(world, i, at) || ignore(world, i, at));
            if (present.get(i)) continue;
            boolean clear = BlockMotion.clear(world, BlockPos.pack(at.x, at.y, at.z));
            ParticleUtil.spawnParticleEffect(clear ? OUTLINE : OBSTRUCTION,
                new Vector3d(at.x + .5, at.y + .5, at.z + .5), List.of(player), player.getStore());
        }
        if (air != null && air.count() > 0) {
            int start = (age % Math.max(REFRESH, Math.ceilDiv(air.count(), BATCH))) * BATCH;
            for (int i = start; i < Math.min(start + BATCH, air.count()); i++) {
                var p = air.position(i);
                if (BlueprintPlan.loaded(world, p.x, p.y, p.z)) ParticleUtil.spawnParticleEffect(OBSTRUCTION,
                    new Vector3d(p.x + .5, p.y + .5, p.z + .5), List.of(player), player.getStore());
            }
        }
        return ++age < Math.max(12 * REFRESH, 2 * frames) || checking();
    }
}
