package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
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
import com.hytaleinfinite.kinetic.KineticText;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
import org.joml.Vector3i;

/** An editable pair of corners before a survey is committed to a scroll. */
record SurveyBox(Vector3i first, @Nullable Vector3i last, int face) {
    static int reach() { return KineticSettings.current().surveyReach(); }

    static boolean within(double distanceSquared) {
        int range = reach();
        return distanceSquared >= 0 && distanceSquared <= range * range;
    }

    static boolean reachable(Vector3d eye, Vector3i cell) {
        return within(eye.distanceSquared(Math.clamp(eye.x, cell.x, cell.x + 1.),
            Math.clamp(eye.y, cell.y, cell.y + 1.), Math.clamp(eye.z, cell.z, cell.z + 1.)));
    }

    static final String END = "KineticOppositeCorner";
    static final String FACE = "KineticSurveyFace";
    static final String DISTANCE = "KineticSurveyDistance";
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

    private String coordinates() {
        return BlockPos.toString(pack(first)) + (last == null ? "" : "    →    " + BlockPos.toString(pack(last))
            + "    ·    " + (1 + Math.abs(first.x - last.x))
            + " × " + (1 + Math.abs(first.y - last.y)) + " × " + (1 + Math.abs(first.z - last.z)));
    }

    String describe(KineticText labels) {
        return coordinates() + (last == null ? "    ·    " + labels.ui("drawing.other") : "");
    }

    ItemStack write(World world, ItemStack held) {
        var marked = held.withMetadata(SurveyInteraction.CORNER, Codec.LONG, pack(first))
            .withMetadata(SurveyInteraction.WORLD, Codec.STRING, world.getWorldConfig().getUuid().toString())
            .withMetadata(FACE, Codec.INTEGER, face);
        if (last != null) marked = marked.withMetadata(END, Codec.LONG, pack(last));
        return marked.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(
            Message.join(held.getItem().getTranslationMessage(), Message.raw(" · " + FACES.get(face))),
            Message.join(Message.raw(coordinates()), last == null
                ? Message.join(Message.raw("    ·    "), Message.translation("kinetic.customUI.drawing.other"))
                : Message.raw(""), Message.raw("\n"), Message.translation("kinetic.customUI.drawing.edit"))));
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

    /** Select the entry face, or the exit face for a builder standing inside the box. */
    private int looking(Ref<EntityStore> actor) {
        var eye = BlockHit.eye(actor.getStore(), actor);
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        if (last == null || eye == null || head == null) return face;
        var ray = head.getDirection();
        double enter = Double.NEGATIVE_INFINITY, exit = Double.POSITIVE_INFINITY;
        int near = face, far = face;
        for (int axis = 0; axis < 3; axis++) {
            double min = Math.min(first.get(axis), last.get(axis)), max = Math.max(first.get(axis), last.get(axis)) + 1.;
            double origin = eye.get(axis), speed = ray.get(axis);
            if (Math.abs(speed) < 1e-7) {
                if (origin < min || origin > max) return face;
                continue;
            }
            double a = (min - origin) / speed, b = (max - origin) / speed;
            if (Math.min(a, b) > enter) {
                enter = Math.min(a, b);
                near = axis + (speed > 0 ? 3 : 0);
            }
            if (Math.max(a, b) < exit) {
                exit = Math.max(a, b);
                far = axis + (speed < 0 ? 3 : 0);
            }
        }
        return exit < 0 || enter > exit ? face : enter >= 0 ? near : far;
    }

    /** Two short-lived wireframes, private to the person holding the scroll. */
    void outline(World world, PlayerRef viewer, Ref<EntityStore> actor, ItemStack scroll, boolean editing) {
        var eye = BlockHit.eye(actor.getStore(), actor);
        if (eye == null || !reachable(eye, first)) return;
        var end = last == null ? aim(world, actor, scroll) : last;
        if (end == null || !reachable(eye, end)) end = first;
        var center = new Vector3f();
        var span = new Vector3f();
        for (int axis = 0; axis < 3; axis++) {
            center.setComponent(axis, (first.get(axis) + end.get(axis) + 1) * .5f);
            span.setComponent(axis, Math.abs(first.get(axis) - end.get(axis)) + 1.02f);
        }
        float duration = 6f / Math.max(1, world.getTps());
        wireframe(viewer, center, span, new Vector3f(.1f, .85f, 1), duration);
        if (last == null) return;
        int side = editing ? face : looking(actor);
        int axis = side % 3;
        center.setComponent(axis, center.get(axis) + (side < 3 ? .5f : -.5f) * span.get(axis));
        span.setComponent(axis, .035f);
        wireframe(viewer, center, span, new Vector3f(1, .72f, .12f), duration);
    }

    private static void wireframe(PlayerRef viewer, Vector3f center, Vector3f span, Vector3f color, float duration) {
        var matrix = new Matrix4f().translation(center).scale(span).get(new float[16]);
        viewer.getPacketHandler().writeNoCache(new DisplayDebug(DebugShape.Cube, matrix, color, duration,
            (byte) DebugUtils.FLAG_NO_SOLID, null, 1f, null));
    }

    @Nullable
    static Vector3i aim(World world, Ref<EntityStore> actor, ItemStack scroll) {
        int distance = distance(scroll);
        if (distance > 0) return point(world, actor, Integer.toString(distance));
        var hit = com.hytaleinfinite.kinetic.workshop.WorkshopAim.survey(world, actor, reach());
        return hit == null ? point(world, actor, Integer.toString(Math.min(8, reach()))) : hit;
    }

    private static int distance(ItemStack scroll) {
        try {
            var distance = scroll.getFromMetadataOrNull(DISTANCE, Codec.INTEGER);
            return distance == null ? 0 : Math.clamp(distance, 0, reach());
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    static void outlineAim(World world, PlayerRef viewer, Ref<EntityStore> actor, ItemStack scroll) {
        if (distance(scroll) == 0) return;
        var target = aim(world, actor, scroll);
        if (target == null) return;
        wireframe(viewer, new Vector3f(target.x + .5f, target.y + .5f, target.z + .5f), new Vector3f(1.02f),
            new Vector3f(.1f, .85f, 1), 6f / Math.max(1, world.getTps()));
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
            if (box == null && !SurveyInteraction.blank(held)) return;
            event.setCancelled(true);
            if (box == null || box.last == null) {
                int distance = distance(held);
                int next = Math.clamp(distance + (delta == 1 ? -1 : 1), 0, reach());
                if (bar.getInventory().replaceItemStackInSlot((short) before, held, held.withMetadata(DISTANCE, Codec.INTEGER, next)).succeeded())
                    viewer.sendMessage(next == 0 ? Message.translation("kinetic.customUI.drawing.target")
                        : Message.translation("kinetic.customUI.drawing.air").param("value", next));
                return;
            }
            var actor = chunk.getReferenceTo(index);
            var aimed = new SurveyBox(box.first, box.last, box.looking(actor));
            var next = aimed.shift(world, actor, delta == 1 ? -1 : 1);
            if (next != null && bar.getInventory().replaceItemStackInSlot((short) before, held, next.write(world, held)).succeeded()) {
                viewer.sendMessage(Message.raw(FACES.get(next.face) + "    " + next.describe(new KineticText(viewer))));
            }
        }
    }
}
