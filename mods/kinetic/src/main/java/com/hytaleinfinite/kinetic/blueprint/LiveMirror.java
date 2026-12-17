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
    private static final int RADIUS = 10;
    private final Map<PlayerRef, Link> links = new HashMap<>();
    private final List<Edit> pending = new ArrayList<>();
    private boolean generated;

    @Override public LiveMirror clone() { return new LiveMirror(); }

    private record Link(BlueprintStation station, Vector3i at, int[] settings, boolean diagonal, Vector3i pivot) {
        boolean active(World world, PlayerRef player) {
            return station == BlueprintStation.at(world, at.x, at.y, at.z) && !station.running()
                && Arrays.equals(settings, station.settings())
                && BlueprintPreview.nearby(world, player, at.x, at.y, at.z, BlueprintStation.REACH) != null;
        }

        boolean within(Vector3i p) {
            return p.distanceSquared(pivot) <= RADIUS * RADIUS && p.distanceSquared(at) <= 16 * 16;
        }

        void mark(World world, PlayerRef player) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid()) return;
            int mode = station.axis();
            for (int i = -3; i <= 3; i++) {
                for (int line = 1; line <= 2; line++) {
                    if (i == 0 ? line != 1 : mode == 4 || (line & mode) == 0) continue;
                    int x = pivot.x + (line == 2 || diagonal ? i : 0);
                    int z = pivot.z + (line == 1 ? i : diagonal ? -i : 0);
                    if (BlueprintPlan.loaded(world, x, pivot.y, z)) {
                        ParticleUtil.spawnParticleEffect(BlueprintPreview.OUTLINE,
                            new Vector3d(x + .5, pivot.y + .5, z + .5), List.of(ref), ref.getStore());
                    }
                }
            }
        }
    }

    private record Edit(PlayerRef player, Link link, Vector3i at, String item, PlaceBlockEvent event) {}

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
        if (pivot.distanceSquared(at) > 16 * 16 || !BlueprintPlan.loaded(world, pivot.x, pivot.y, pivot.z)) {
            player.sendMessage(Message.translation("kinetic.blueprint.pivot"));
            return;
        }
        var link = new Link(station, at, settings, diagonal, pivot);
        sessions.links.put(player, link);
        link.mark(world, player);
        player.sendMessage(Message.translation("kinetic.blueprint.link")
            .param("pos", BlueprintPreview.coordinates(pivot)).param("range", RADIUS));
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

    static final class Observe extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Observe() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var state = store.getResource(type);
            if (state.generated || state.links.isEmpty() || event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) return;
            var viewer = chunk.getComponent(index, PlayerRef.getComponentType());
            var link = state.links.get(viewer);
            var point = event.getTargetBlock();
            var stack = event.getItemInHand();
            var world = store.getExternalData().getWorld();
            if (link == null || point == null || !link.within(point) || !BlueprintStation.supply(stack)
                    || Blocks.type(world, point.x, point.y, point.z) != BlockType.EMPTY
                    || state.pending.size() >= 64) return;
            state.pending.add(new Edit(viewer, link, new Vector3i(point), stack.getItemId(), event));
        }
    }

    /** Check the final event and the new source block only after the original placement has returned. */
    void tick(World world) {
        links.entrySet().removeIf(entry -> !entry.getValue().active(world, entry.getKey()));
        if (world.getTick() % 36 == 0) links.forEach((viewer, link) -> link.mark(world, viewer));
        if (pending.isEmpty()) return;
        var edits = List.copyOf(pending);
        pending.clear();
        for (var edit : edits) {
            if (edit.event.isCancelled() || !edit.at.equals(edit.event.getTargetBlock())
                    || links.get(edit.player) != edit.link || !unchanged(world, edit)) continue;
            apply(world, edit);
        }
    }

    private boolean unchanged(World world, Edit edit) {
        var p = edit.at;
        var block = Blocks.type(world, p.x, p.y, p.z);
        var station = edit.link.at;
        return block != null && edit.item.equals(block.getId()) && links.get(edit.player) == edit.link
            && edit.link.active(world, edit.player) && SignalInputs.level(world, station.x, station.y, station.z) == 0;
    }

    /** Coordinates are relative to a block-centred pivot. One cell on an axis is never charged twice. */
    static List<BlueprintPlan.Cell> copies(BlueprintPlan.Cell source, int mode, boolean diagonal) {
        if (mode == 4) {
            var first = source.quarter(1);
            var second = first.quarter(1);
            return List.of(first, second, second.quarter(1));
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
        for (var copy : copies(cell, edit.link.station.axis(), edit.link.diagonal)) {
            var target = new Vector3i(pivot).add(copy.x(), copy.y(), copy.z());
            if (target.equals(p)) continue;
            if (!edit.link.within(target) || !BlueprintPlan.loaded(world, target.x, target.y, target.z)
                    || BlueprintPreview.nearby(world, edit.player, target.x, target.y, target.z, 24) == null) {
                edit.player.sendMessage(Message.translation("kinetic.blueprint.far"));
                return;
            }
            var present = Blocks.type(world, target.x, target.y, target.z);
            if (present != null && edit.item.equals(present.getId())
                    && (present.getVariantRotation() == VariantRotation.None
                        || Blocks.rotation(world, target.x, target.y, target.z).equals(copy.rotation()))) continue;
            if (!BlockMotion.clear(world, BlockPos.pack(target.x, target.y, target.z))) {
                edit.player.sendMessage(Message.translation("kinetic.blueprint.blocked")
                    .param("pos", BlueprintPreview.coordinates(target)));
                return;
            }
            destinations.putIfAbsent(target, copy);
        }
        if (destinations.isEmpty()) return;
        var slots = new ArrayList<Short>();
        for (short i = 0; i < stock.getCapacity() && slots.size() < destinations.size(); i++) {
            var held = stock.getItemStack(i);
            if (ItemStack.isEmpty(held) || !edit.item.equals(held.getItemId()) || !BlueprintStation.supply(held)) continue;
            for (int n = 0; n < held.getQuantity() && slots.size() < destinations.size(); n++) slots.add(i);
        }
        if (slots.size() < destinations.size()) {
            edit.player.sendMessage(Message.translation("kinetic.blueprint.short").param("count", destinations.size()));
            return;
        }
        int paid = 0;
        for (var dest : destinations.entrySet()) {
            short slot = slots.get(paid);
            var held = stock.getItemStack(slot);
            if (ItemStack.isEmpty(held) || !edit.item.equals(held.getItemId())
                    || !BuilderEdits.place(world, edit.player, dest.getKey(), dest.getValue().rotation(), stock,
                        slot, false, () -> unchanged(world, edit))) {
                edit.player.sendMessage(Message.translation("kinetic.blueprint.blocked")
                    .param("pos", BlueprintPreview.coordinates(dest.getKey())));
                break;
            }
            paid++;
        }
        if (paid > 0) BlueprintPlacement.sound(world, p.x, p.y, p.z);
    }
}
