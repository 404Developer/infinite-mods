package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Capture the active slot on input and verify it again before any delayed action. */
record GadgetHand(World world, PlayerRef player, Ref<EntityStore> ref, ItemContainer bar, short slot,
                  ItemStack tool, boolean creative, boolean crouch) {
    private static final int REACH = 8;

    @Nullable
    static GadgetHand read(World world, PlayerRef player) {
        return read(world, player, false);
    }

    @Nullable
    static GadgetHand read(World world, PlayerRef player, boolean forPreview) {
        if (!world.isInThread() || !player.isValid()) return null;
        var ref = player.getReference();
        var store = world.getEntityStore().getStore();
        if (ref == null || !ref.isValid() || ref.getStore() != store
                || store.getComponent(ref, PlayerRef.getComponentType()) != player
                || store.getComponent(ref, DeathComponent.getComponentType()) != null) return null;
        var body = store.getComponent(ref, Player.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (body == null || hotbar == null || hotbar.getActiveSlot() < 0
                || hotbar.getActiveSlot() >= hotbar.getInventory().getCapacity()) return null;
        short slot = hotbar.getActiveSlot();
        var bar = hotbar.getInventory();
        var tool = bar.getItemStack(slot);
        if (ItemStack.isEmpty(tool) || !forPreview && tool.getQuantity() != 1 && !DriveFittings.material(tool.getItemId())
                && !com.hytaleinfinite.kinetic.belt.BeltBuilder.ITEM.equals(tool.getItemId()) && !PowerPaint.sample(tool.getItemId())
                && !BeltTools.swatch(tool)) return null;
        var movement = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var states = movement == null ? null : movement.getMovementStates();
        return new GadgetHand(world, player, ref, bar, slot, tool, body.getGameMode() == GameMode.Creative,
            states != null && states.crouching);
    }

    boolean valid() {
        return equals(read(world, player));
    }

    ItemContainer inventory() {
        return InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
    }

    void tell(String message) {
        player.sendMessage(Message.raw(message));
    }

    /** A genuine face hit (including the top of a low floor) or an unobstructed ray to the requested cell. */
    static boolean visible(World world, Ref<EntityStore> ref, Vector3i at) {
        Vector3d eye = BlockHit.eye(ref.getStore(), ref);
        if (eye == null || !ToolPlan.loaded(world, at.x, at.y, at.z)) return false;
        var toward = new Vector3d(at.x + .5, at.y + .5, at.z + .5).sub(eye);
        if (toward.lengthSquared() > REACH * REACH) return false;
        var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
        var hit = head == null ? null : WorkshopAim.trace(world, eye, new Vector3d(head.getDirection()), REACH);
        if (same(world, at, hit)) return true;
        if (same(world, at, WorkshopAim.trace(world, eye, toward, REACH))) return true;
        // From a shallow angle the centre ray can pass through the next floor tile.
        for (Direction side : Direction.ALL) {
            if (toward.dot(side.dx, side.dy, side.dz) < -.5 && same(world, at, WorkshopAim.trace(world, eye,
                    new Vector3d(toward).add(.499 * side.dx, .499 * side.dy, .499 * side.dz), REACH))) return true;
        }
        return false;
    }

    private static boolean same(World world, Vector3i at, @Nullable Vector3i hit) {
        return hit != null && (hit.equals(at) || Blocks.origin(world, at.x, at.y, at.z)
            == Blocks.origin(world, hit.x, hit.y, hit.z));
    }

    @Nullable
    Aim aim(Vector3i at) {
        if (!visible(world, ref, at)) return null;
        var eye = BlockHit.eye(ref.getStore(), ref);
        var hit = BlockHit.of(world, ref.getStore(), ref, at);
        if (eye == null || hit == null) return null;
        double dx = at.x + .5 - eye.x, dz = at.z + .5 - eye.z;
        Direction forward = Math.abs(dx) > Math.abs(dz) ? dx < 0 ? Direction.WEST : Direction.EAST
            : dz < 0 ? Direction.NORTH : Direction.SOUTH;
        return new Aim(BlockPos.pack(at.x, at.y, at.z), hit.face(), forward, null);
    }

    record Aim(long pos, Direction face, Direction forward, @Nullable Direction chosen) {
        Vector3i block() { return new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)); }
    }
}
