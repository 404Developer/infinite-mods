package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryActiveSlotRequestEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** An editable pair of corners before a survey is committed to a scroll. */
record SurveyBox(Vector3i first, @Nullable Vector3i last, int face) {
    static int reach() { return KineticSettings.current().surveyReach(); }

    static boolean within(double distanceSquared) {
        int range = reach();
        return distanceSquared >= 0 && distanceSquared <= range * range;
    }

    static final String END = "KineticOppositeCorner";
    static final String FACE = "KineticSurveyFace";
    static final List<String> FACES = List.of("X+", "Y+", "Z+", "X−", "Y−", "Z−");

    @Nullable
    static SurveyBox read(World world, ItemStack item) {
        if (SurveyInteraction.hasDrawing(item)) return null;
        try {
            var a = item.getFromMetadataOrNull(SurveyInteraction.CORNER, Codec.LONG);
            if (a == null || !world.getWorldConfig().getUuid().toString().equals(
                item.getFromMetadataOrNull(SurveyInteraction.WORLD, Codec.STRING))) return null;
            var b = item.getFromMetadataOrNull(END, Codec.LONG);
            var side = item.getFromMetadataOrNull(FACE, Codec.INTEGER);
            return new SurveyBox(unpack(a), b == null ? null : unpack(b), side == null ? 0 : Math.floorMod(side, 6));
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static Vector3i unpack(long pos) {
        return new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static long pack(Vector3i at) { return BlockPos.pack(at.x, at.y, at.z); }

    String describe() {
        return BlockPos.toString(pack(first)) + (last == null ? "    ·    Choose the other corner"
            : "    to    " + BlockPos.toString(pack(last)) + "    ·    " + (1 + Math.abs(first.x - last.x))
                + " × " + (1 + Math.abs(first.y - last.y)) + " × " + (1 + Math.abs(first.z - last.z)));
    }

    ItemStack write(World world, ItemStack held) {
        var marked = held.withMetadata(SurveyInteraction.CORNER, Codec.LONG, pack(first))
            .withMetadata(SurveyInteraction.WORLD, Codec.STRING, world.getWorldConfig().getUuid().toString())
            .withMetadata(FACE, Codec.INTEGER, face);
        if (last != null) marked = marked.withMetadata(END, Codec.LONG, pack(last));
        return marked.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(
            Message.join(held.getItem().getTranslationMessage(), Message.raw(" · " + FACES.get(face))),
            Message.raw(describe() + "\nLeft-click to edit or save. Crouch and scroll to resize.")));
    }

    @Nullable
    static Vector3i point(World world, Ref<EntityStore> actor, String input) {
        var eye = BlockHit.eye(actor.getStore(), actor);
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        if (eye == null || head == null) return null;
        String[] parts = input.split("[ ,]+", 4);
        try {
            Vector3i at;
            if (parts.length == 3) {
                at = new Vector3i(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
                if (!within(eye.distanceSquared(at.x + .5, at.y + .5, at.z + .5))) return null;
            } else {
                int distance = input.isBlank() ? 8 : Integer.parseInt(input);
                if (distance < 1 || distance > reach()) return null;
                var target = new Vector3d(head.getDirection()).mul(distance).add(eye).floor();
                if (!target.isFinite()) return null;
                at = new Vector3i((int) target.x, (int) target.y, (int) target.z);
            }
            return BlueprintPlan.loaded(world, at.x, at.y, at.z) ? at : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    @Nullable
    SurveyBox shift(World world, Ref<EntityStore> actor, int change) {
        if (last == null) return null;
        int axis = face % 3, sign = face < 3 ? 1 : -1;
        var a = new Vector3i(first);
        var b = new Vector3i(last);
        var move = sign * (a.get(axis) - b.get(axis)) > 0 ? a : b;
        if (change < 0 && a.get(axis) == b.get(axis)) return null;
        move.setComponent(axis, move.get(axis) + sign * change);
        var eye = BlockHit.eye(actor.getStore(), actor);
        return eye != null && within(eye.distanceSquared(move.x + .5, move.y + .5, move.z + .5))
            && BlueprintPlan.loaded(world, move.x, move.y, move.z) ? new SurveyBox(a, b, face) : null;
    }

    static final class Wheel extends EntityEventSystem<EntityStore, InventoryActiveSlotRequestEvent> {
        Wheel() { super(InventoryActiveSlotRequestEvent.class); }
        @Override public Query<EntityStore> getQuery() { return InventoryComponent.Hotbar.getComponentType(); }
        @Override public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InventoryActiveSlotRequestEvent event) {
            if (event.isCancelled() || !event.isClientRequest()
                || event.getInventorySectionId() != InventoryComponent.HOTBAR_SECTION_ID) return;
            var bar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
            int before = event.getPreviousSlot(), after = event.getNewSlot(), size = bar.getInventory().getCapacity();
            if (before < 0 || before >= size || after < 0 || after >= size || before != bar.getActiveSlot()) return;
            int delta = Math.floorMod(after - before, size);
            if (delta != 1 && delta != size - 1) return;
            var held = bar.getInventory().getItemStack((short) before);
            if (ItemStack.isEmpty(held) || held.getQuantity() != 1 || !BlueprintPlan.ITEM.equals(held.getItemId())) return;
            var motion = chunk.getComponent(index, MovementStatesComponent.getComponentType());
            var player = chunk.getComponent(index, Player.getComponentType());
            var viewer = chunk.getComponent(index, PlayerRef.getComponentType());
            if (player == null || viewer == null || player.getPageManager().getCustomPage() != null
                || motion == null || motion.getMovementStates() == null || !motion.getMovementStates().crouching) return;
            var world = store.getExternalData().getWorld();
            var box = read(world, held);
            if (box == null || box.last == null) return;
            event.setCancelled(true);
            var next = box.shift(world, chunk.getReferenceTo(index), delta == 1 ? -1 : 1);
            if (next != null && bar.getInventory().replaceItemStackInSlot((short) before, held, next.write(world, held)).succeeded()) {
                viewer.sendMessage(Message.raw(FACES.get(box.face) + "    " + next.describe()));
            }
        }
    }
}
