package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hytaleinfinite.kinetic.gadgets.PrinterEdit;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Opt-in building, scoped to the current player, world and unchanged mirror. Never persists on disk. */
public final class LiveMirror implements Resource<EntityStore> {
    static ResourceType<EntityStore, LiveMirror> type;
    public static int range() { return KineticSettings.current().mirrorRange(); }
    private final Map<PlayerRef, Link> links = new HashMap<>();
    private final List<Edit> pending = new ArrayList<>();
    private final List<Removal> removals = new ArrayList<>();
    private boolean generated;

    @Override public LiveMirror clone() { return new LiveMirror(); }

    private record Link(BlueprintStation station, Vector3i at, int[] settings, boolean diagonal, Vector3i pivot,
                        SymmetryCompass.Mark compass) {
        static Link portable(SymmetryCompass.Mark mark) {
            return new Link(null, null, null, mark.diagonal(), mark.pivot(), mark);
        }

        int mode() { return compass == null ? station.axis() : compass.planes(); }
        boolean vertical() { return compass != null && compass.horizontal(); }

        boolean active(World world, PlayerRef player) {
            if (compass != null) return compass.equals(SymmetryCompass.find(world, player));
            return station == BlueprintStation.at(world, at.x, at.y, at.z) && !station.running()
                && Arrays.equals(settings, station.settings())
                && BlueprintPreview.nearby(world, player, pivot.x, pivot.y, pivot.z, range()) != null;
        }

        boolean enabled(World world, PlayerRef player) {
            var sessions = world.getEntityStore().getStore().getResource(type);
            var linked = sessions.links.get(player);
            return (compass != null ? linked == null : this == linked) && active(world, player)
                && (station == null || SignalInputs.level(world, at.x, at.y, at.z) == 0);
        }

        List<BlueprintPlan.Cell> copies(BlueprintPlan.Cell source) {
            var horizontal = LiveMirror.copies(source, mode(), diagonal);
            if (!vertical()) return horizontal;
            var all = new ArrayList<>(horizontal);
            all.add(source.flipHeight());
            for (var copy : horizontal) all.add(copy.flipHeight());
            return all;
        }

        boolean within(Vector3i p) {
            return p.distanceSquared(pivot) <= range() * range();
        }

        void mark(World world, PlayerRef player) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid()) return;
            int mode = mode();
            if (vertical()) {
                for (int dx : new int[]{-2, 2}) for (int dz : new int[]{-2, 2}) {
                    if (!BlueprintPlan.loaded(world, pivot.x + dx, pivot.y, pivot.z + dz)) continue;
                    ParticleUtil.spawnParticleEffect(BlueprintPreview.OUTLINE,
                        new Vector3d(pivot.x + .5 + dx, pivot.y + .5, pivot.z + .5 + dz), List.of(ref), ref.getStore());
                }
            }
            for (int i = -3; i <= 3; i++) {
                boolean eight = mode == SymmetryCompass.EIGHTFOLD;
                for (int line = 1; line <= (eight ? 4 : 2); line++) {
                    if (i == 0 ? line != 1 : !eight && (mode == 4 || (line & mode) == 0)) continue;
                    boolean slanted = diagonal || line > 2;
                    int x = pivot.x + (line == 2 || slanted ? i : 0);
                    int z = pivot.z + (line % 2 == 1 ? i : slanted ? -i : 0);
                    if (BlueprintPlan.loaded(world, x, pivot.y, z)) {
                        ParticleUtil.spawnParticleEffect(BlueprintPreview.OUTLINE,
                            new Vector3d(x + .5, pivot.y + .5, z + .5), List.of(ref), ref.getStore());
                    }
                }
            }
        }
    }

    private record Edit(PlayerRef player, Link link, Vector3i at, String item, PlaceBlockEvent event) {}

    static boolean busy(World world, BlueprintStation station) {
        var sessions = world.getEntityStore().getStore().getResource(type);
        return sessions.links.values().stream().anyMatch(link -> link.station == station)
            || sessions.pending.stream().anyMatch(edit -> edit.link.station == station)
            || sessions.removals.stream().anyMatch(removal -> removal.link.station == station);
    }

    public static boolean linked(World world, PlayerRef player, BlueprintStation station, boolean diagonal) {
        var link = world.getEntityStore().getStore().getResource(type).links.get(player);
        return link != null && link.station == station && link.diagonal == diagonal;
    }

    static void toggle(World world, PlayerRef player, BlueprintStation station, Vector3i at, boolean diagonal) {
        if (!station.symmetry()) return;
        var sessions = world.getEntityStore().getStore().getResource(type);
        var old = sessions.links.remove(player);
        if (old != null && old.station == station && old.diagonal == diagonal) {
            player.sendMessage(Message.translation("kinetic.blueprint.unlink"));
            return;
        }
        var settings = station.settings();
        var pivot = new Vector3i(at).add(settings[2], settings[3], settings[4]);
        if (pivot.distanceSquared(at) > range() * range() || !BlueprintPlan.loaded(world, pivot.x, pivot.y, pivot.z)
                || BlueprintPreview.nearby(world, player, pivot.x, pivot.y, pivot.z, range()) == null) {
            player.sendMessage(Message.translation("kinetic.blueprint.pivot").param("range", range()));
            return;
        }
        var link = new Link(station, at, settings, diagonal, pivot, null);
        sessions.links.put(player, link);
        link.mark(world, player);
        player.sendMessage(Message.translation("kinetic.blueprint.link")
            .param("pos", BlueprintPreview.coordinates(pivot)).param("range", range()));
    }

    /** Generated placements are permission checks, never a physical use of the held item. */
    public static boolean generating(Store<EntityStore> store) {
        return store.getResource(type).generated;
    }

    /** Our own printer strokes and reflected placements still raise protection events, without echoing. */
    public static void generated(Ref<EntityStore> player, PlaceBlockEvent event) {
        var state = player.getStore().getResource(type);
        boolean before = state.generated;
        state.generated = true;
        try {
            com.hytaleinfinite.api.kinetic.KineticPlacement.planned(player, event);
        } finally {
            state.generated = before;
        }
    }

    public static void handheld(World world, PlayerRef player) {
        world.getEntityStore().getStore().getResource(type).links.remove(player);
    }

    private Link link(World world, PlayerRef player) {
        var linked = links.get(player);
        if (linked != null) return linked;
        var mark = SymmetryCompass.find(world, player);
        return mark == null ? null : Link.portable(mark);
    }

    private record Removal(PlayerRef player, Link link, Vector3i origin, BreakBlockEvent event,
                           ItemStack held, List<PrinterEdit> targets) {
        boolean valid(World world) {
            return !event.isCancelled() && origin.equals(event.getTargetBlock())
                && java.util.Objects.equals(held, event.getItemInHand())
                && BlueprintPreview.nearby(world, player, origin.x, origin.y, origin.z, 12) != null
                && Blocks.type(world, origin.x, origin.y, origin.z) == BlockType.EMPTY
                && link.enabled(world, player);
        }

        void apply(World world) {
            if (!valid(world)) return;
            var actor = player.getReference();
            boolean creative = BuilderEdits.creative(world, player);
            for (var target : targets) {
                if (!valid(world) || !actor.isValid()) break;
                if (!target.allowed(world) || !target.permitBreak(world, actor, held == null ? ItemStack.EMPTY : held)) continue;
                if (!valid(world) || creative != BuilderEdits.creative(world, player) || !target.allowed(world)) break;
                target.breakMatching(world, creative);
            }
        }
    }

    /** Capture matching cells before damage resolves. A preliminary or cancelled event cannot remove any copies. */
    static final class ObserveBreak extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        ObserveBreak() { super(BreakBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            var state = store.getResource(type);
            if (state.generated || com.hytaleinfinite.api.world.BlockBreaks.consulting(event) || state.removals.size() >= 64 || event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
            var at = event.getTargetBlock();
            var viewer = chunk.getComponent(index, PlayerRef.getComponentType());
            if (at == null || viewer == null) return;
            var world = store.getExternalData().getWorld();
            var link = state.link(world, viewer);
            if (link == null || link.compass == null || !link.compass.breaking() || !link.within(at)) return;
            var original = event.getBlockType();
            var base = Blocks.withoutState(original);
            if (base == null || !BuilderEdits.material(base.getId()) || original != Blocks.type(world, at.x, at.y, at.z)
                    || BlueprintPreview.nearby(world, viewer, at.x, at.y, at.z, 12) == null) return;
            var pivot = link.pivot;
            var cell = new BlueprintPlan.Cell(at.x - pivot.x, at.y - pivot.y, at.z - pivot.z, base.getId(),
                Blocks.rotation(world, at.x, at.y, at.z));
            var targets = new LinkedHashMap<Vector3i, PrinterEdit>();
            for (var copy : link.copies(cell)) {
                var target = new Vector3i(pivot).add(copy.x(), copy.y(), copy.z());
                if (at.equals(target) || targets.containsKey(target) || !link.within(target)
                        || !BlueprintPlan.loaded(world, target.x, target.y, target.z)) continue;
                var match = PrinterEdit.matching(world, target, base, copy.rotation());
                if (match != null) targets.put(target, match);
            }
            if (!targets.isEmpty()) state.removals.add(new Removal(viewer, link, new Vector3i(at), event,
                event.getItemInHand(), List.copyOf(targets.values())));
        }
    }

    static final class Observe extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Observe() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var state = store.getResource(type);
            if (state.generated || event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
            var viewer = chunk.getComponent(index, PlayerRef.getComponentType());
            var point = event.getTargetBlock();
            var stack = event.getItemInHand();
            var world = store.getExternalData().getWorld();
            if (viewer == null || point == null) return;
            var link = state.link(world, viewer);
            if (link == null || !link.within(point) || !BuilderEdits.supply(stack)
                    || Blocks.type(world, point.x, point.y, point.z) != BlockType.EMPTY
                    || state.pending.size() >= 64) return;
            state.pending.add(new Edit(viewer, link, new Vector3i(point), stack.getItemId(), event));
        }
    }

    /** Check the final event and the new source block only after the original placement has returned. */
    void tick(World world) {
        links.entrySet().removeIf(entry -> !entry.getValue().active(world, entry.getKey()));
        if (world.getTick() % 36 == 0) {
            for (var viewer : world.getPlayerRefs()) {
                var current = link(world, viewer);
                if (current != null) current.mark(world, viewer);
            }
        }
        if (!removals.isEmpty()) {
            var batch = List.copyOf(removals);
            removals.clear();
            generated = true;
            try {
                for (var removal : batch) removal.apply(world);
            } finally {
                generated = false;
            }
        }
        if (pending.isEmpty()) return;
        var edits = List.copyOf(pending);
        pending.clear();
        for (var edit : edits) {
            if (edit.event.isCancelled() || !edit.at.equals(edit.event.getTargetBlock())
                    || !unchanged(world, edit)) continue;
            apply(world, edit);
        }
    }

    private boolean unchanged(World world, Edit edit) {
        var p = edit.at;
        var block = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
        return block != null && edit.item.equals(block.getId()) && edit.link.enabled(world, edit.player);
    }

    /** Coordinates are relative to a block-centred pivot. One cell on an axis is never charged twice. */
    static List<BlueprintPlan.Cell> copies(BlueprintPlan.Cell source, int mode, boolean diagonal) {
        if (mode == 0) return List.of();
        if (mode == 4 || mode == SymmetryCompass.EIGHTFOLD) {
            var first = source.quarter(1);
            var second = first.quarter(1);
            var third = second.quarter(1);
            if (mode == 4) return List.of(first, second, third);
            // The four turns of the original and of one vertical reflection stay at the same height.
            var mirror = source.reflect(1, 1, 1);
            var next = mirror.quarter(1);
            var opposite = next.quarter(1);
            return List.of(first, second, third, mirror, next, opposite, opposite.quarter(1));
        }
        var x = source.reflect(1, 1, 1);
        var z = source.reflect(2, 1, 1);
        if (diagonal) {
            x = x.quarter(1);
            z = z.quarter(1);
        }
        return switch (mode) {
            case 1 -> List.of(x);
            case 2 -> List.of(z);
            default -> List.of(x, z, source.quarter(1).quarter(1));
        };
    }

    private void apply(World world, Edit edit) {
        var viewer = edit.player.getReference();
        if (viewer == null || !viewer.isValid()) return;
        var stock = InventoryComponent.getCombined(viewer.getStore(), viewer, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var p = edit.at;
        var pivot = edit.link.pivot;
        var cell = new BlueprintPlan.Cell(p.x - pivot.x, p.y - pivot.y, p.z - pivot.z, edit.item,
            Blocks.rotation(world, p.x, p.y, p.z));
        var destinations = new LinkedHashMap<Vector3i, BlueprintPlan.Cell>();
        Vector3i blocked = null;
        for (var copy : edit.link.copies(cell)) {
            var target = new Vector3i(pivot).add(copy.x(), copy.y(), copy.z());
            if (target.equals(p)) continue;
            if (!edit.link.within(target) || !BlueprintPlan.loaded(world, target.x, target.y, target.z)) {
                blocked = target;
                continue;
            }
            var present = Blocks.withoutState(Blocks.type(world, target.x, target.y, target.z));
            if (present != null && edit.item.equals(present.getId())
                    && (present.getVariantRotation() == VariantRotation.None
                        || Blocks.rotation(world, target.x, target.y, target.z).equals(copy.rotation()))) continue;
            if (!BlockMotion.clear(world, BlockPos.pack(target.x, target.y, target.z))) {
                blocked = target;
                continue;
            }
            destinations.putIfAbsent(target, copy);
        }
        boolean creative = BuilderEdits.creative(world, edit.player);
        int paid = 0;
        for (var dest : destinations.entrySet()) {
            short slot = -1;
            if (!creative) {
                for (short i = 0; i < stock.getCapacity(); i++) {
                    var held = stock.getItemStack(i);
                    if (!ItemStack.isEmpty(held) && edit.item.equals(held.getItemId()) && BuilderEdits.supply(held)) {
                        slot = i;
                        break;
                    }
                }
                if (slot < 0) {
                    edit.player.sendMessage(Message.translation("kinetic.blueprint.short").param("count", destinations.size() - paid));
                    break;
                }
            }
            if (!BuilderEdits.attempt(world, edit.player, dest.getKey(), dest.getValue().rotation(), stock,
                    slot, false, creative ? new ItemStack(edit.item) : null, () -> unchanged(world, edit))) {
                blocked = dest.getKey();
                continue;
            }
            paid++;
        }
        if (blocked != null) edit.player.sendMessage(Message.translation("kinetic.blueprint.blocked")
            .param("pos", BlueprintPreview.coordinates(blocked)));
        if (paid > 0) BlueprintPlacement.sound(world, p.x, p.y, p.z);
    }
}
