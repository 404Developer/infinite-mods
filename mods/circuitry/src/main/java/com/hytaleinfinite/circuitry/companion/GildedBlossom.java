package com.hytaleinfinite.circuitry.companion;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.NPCMountComponent;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementConfig;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.Interactable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.physics.component.PhysicsValues;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.RoleChangeSystem;
import com.hytaleinfinite.api.entity.PassengerMount;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Consume a blossom to tend a young animal. The same bloom serves as a reusable mount whistle. */
public final class GildedBlossom extends SimpleInstantInteraction {
    public static final String ID = "Circuitry_Gilded_Blossom";
    public static final BuilderCodec<GildedBlossom> CODEC = BuilderCodec
        .builder(GildedBlossom.class, GildedBlossom::new, SimpleInstantInteraction.CODEC)
        .documentation("Pause or resume growth, feed a young animal or ride a mature companion.").build();

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }
    @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                      @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var actor = context.getEntity();
        var commands = context.getCommandBuffer();
        var held = context.getHeldItem();
        int grid = context.getTargetChunkGridNetworkId();
        if (type != InteractionType.Secondary || actor == null || commands == null || ItemStack.isEmpty(held)
                || !ID.equals(held.getItemId()) || grid != InteractionContext.INVALID_TARGET_CHUNK_GRID
                && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
        var player = commands.getComponent(actor, PlayerRef.getComponentType());
        var bar = commands.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        short slot = context.getHeldItemSlot();
        if (player == null || bar == null || slot < 0 || slot != bar.getActiveSlot()
                || bar.getInventory() != context.getHeldItemContainer()) return;
        var w = commands.getExternalData().getWorld();
        w.execute(() -> {
            if (actor.equals(ChargeStations.live(w, player)) && actor.getStore().getComponent(actor,
                    InventoryComponent.Hotbar.getComponentType()) == bar && bar.getActiveSlot() == slot
                    && held.equals(bar.getInventory().getItemStack(slot)) && !use(w, player))
                player.sendMessage(Message.translation("circuitry.sky.noTarget"));
        });
        context.getState().state = InteractionState.Finished;
    }

    @Nullable private static Ref<EntityStore> aimed(World w, Ref<EntityStore> actor) {
        var eye = TargetUtil.getLook(actor, actor.getStore());
        var direction = eye.getDirection();
        if (!eye.getPosition().isFinite() || !direction.isFinite() || direction.lengthSquared() < 1e-8) return null;
        return FieldRay.aim(w, actor, eye.getPosition(), direction, 5).target();
    }

    public static boolean use(World w, PlayerRef player) {
        var actor = w.isInThread() ? ChargeStations.live(w, player) : null;
        if (actor == null || !PassengerMount.available(w, actor)) return false;
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var user = store.getComponent(actor, Player.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0 || user == null) return false;
        var mode = user.getGameMode();
        short slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        var held = hand.getItemStack(slot);
        if (ItemStack.isEmpty(held) || !held.isValid() || !ID.equals(held.getItemId())) return false;
        var target = aimed(w, actor);
        if (target == null || !target.isValid() || target.getStore() != store) return false;
        var npc = store.getComponent(target, NPCComponent.getComponentType());
        var body = store.getComponent(target, TransformComponent.getComponentType());
        if (!Growth.available(target, npc) || body == null || !body.getPosition().isFinite()) return false;
        String role = npc.getRoleName();
        var age = Growth.of(target);
        if (age == null ? !Growth.livestock(role) : !age.owned(player.getUuid()) || !age.matches(role)
                || !age.companion() && !Growth.livestock(role)) return false;
        var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
        boolean feed = motion != null && motion.getMovementStates().crouching;
        if (feed && age != null && !age.mature() && (age.paused() || age.seconds() >= Growth.SECONDS)) return false;
        var point = new Vector3d(body.getPosition());
        int x = (int) Math.floor(point.x), y = (int) Math.floor(point.y), z = (int) Math.floor(point.z);
        var block = Blocks.type(w, x, y, z);
        if (block == null) return false;
        var permission = MachinePermissions.check(new MachinePermissions.Contact(w, player.getUuid(), x, y, z, Direction.DOWN,
            MachinePermissions.Kind.USE, ID, block, held, role));
        if (permission == MachinePermissions.Decision.DENY
                || role.startsWith("Tamed_") && permission != MachinePermissions.Decision.ALLOW
                || !actor.equals(ChargeStations.live(w, player)) || !PassengerMount.available(w, actor)
                || store.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) != bar || bar.getInventory() != hand
                || bar.getActiveSlot() != slot || !held.equals(hand.getItemStack(slot)) || user.getGameMode() != mode
                || !valid(w, target, age, npc, role, body, point) || !target.equals(aimed(w, actor))) return false;
        if (age != null && age.mature()) return Growth.BIRD.equals(role) && mount(w, player, actor, target, npc);
        boolean paid = mode != GameMode.Creative;
        if (paid && !hand.removeItemStackFromSlot(slot, held, 1).succeeded()) return false;
        if (!valid(w, target, age, npc, role, body, point) || !actor.equals(ChargeStations.live(w, player))) {
            if (paid) DroppedItems.drop(w, point.x, point.y, point.z, held.withQuantity(1));
            return false;
        }
        var result = Growth.tend(target, role, player.getUuid(), feed);
        player.sendMessage(Message.translation(result.paused() ? "circuitry.sky.paused" : "circuitry.sky.growing")
            .param("seconds", (int) Math.ceil(Growth.SECONDS - result.seconds())));
        return true;
    }

    private static boolean valid(World w, Ref<EntityStore> target, @Nullable Growth age, NPCComponent npc,
                                 String role, TransformComponent body, Vector3d point) {
        var store = w.getEntityStore().getStore();
        return target.isValid() && target.getStore() == store && Growth.of(target) == age
            && store.getComponent(target, NPCComponent.getComponentType()) == npc
            && Growth.available(target, npc) && role.equals(npc.getRoleName())
            && store.getComponent(target, TransformComponent.getComponentType()) == body && point.equals(body.getPosition());
    }

    /** Use the server's own NPC rider, dismount, disconnect and movement restoration systems. */
    private static boolean mount(World world, PlayerRef player, Ref<EntityStore> actor, Ref<EntityStore> target, NPCComponent npc) {
        var store = actor.getStore();
        var plugin = NPCPlugin.get();
        var settings = MovementConfig.getAssetMap().getAsset("Circuitry_Sky_Mount");
        var movement = store.getComponent(actor, MovementManager.getComponentType());
        var physics = store.getComponent(actor, PhysicsValues.getComponentType());
        var network = store.getComponent(target, NetworkId.getComponentType());
        var user = store.getComponent(actor, Player.getComponentType());
        if (plugin == null || !plugin.hasRoleName("Empty_Role") || MountPlugin.getInstance() == null
                || settings == null || movement == null || physics == null || network == null || user == null
                || world.getWorldConfig().isAllNPCFrozen()) return false;
        var seat = new NPCMountComponent();
        seat.setOriginalRoleName(npc.getRoleName());
        seat.setOwnerPlayerRef(player);
        seat.setAnchorNodeName("Chest");
        // The passive role can lack this marker. The native mounting system removes it on attaching.
        store.ensureComponent(target, Interactable.getComponentType());
        store.addComponent(target, NPCMountComponent.getComponentType(), seat);
        // The native role change re-adds the NPC, then the server assigns its rider and network ID.
        RoleChangeSystem.requestRoleChange(target, npc.getRole(), plugin.getIndex("Empty_Role"), false, store);
        return true;
    }

    static boolean flight(World world, Ref<EntityStore> target, Growth age) {
        if (MountPlugin.getInstance() == null || !age.companion()) return false;
        var store = target.getStore();
        var seat = store.getComponent(target, NPCMountComponent.getComponentType());
        var player = seat == null ? null : seat.getOwnerPlayerRef();
        if (player == null || !age.owned(player.getUuid())) return false;
        var actor = ChargeStations.live(world, player);
        if (actor == null) return false;
        var network = store.getComponent(target, NetworkId.getComponentType());
        var user = store.getComponent(actor, Player.getComponentType());
        if (network == null || user.getMountEntityId() <= 0 || user.getMountEntityId() != network.getId()) return false;
        var settings = MovementConfig.getAssetMap().getAsset("Circuitry_Sky_Mount");
        var movement = store.getComponent(actor, MovementManager.getComponentType());
        var physics = store.getComponent(actor, PhysicsValues.getComponentType());
        if (settings == null || movement == null || physics == null) return false;
        movement.setDefaultSettings(settings, physics, user.getGameMode());
        movement.applyDefaultSettings();
        movement.update(player.getPacketHandler());
        return true;
    }
}
