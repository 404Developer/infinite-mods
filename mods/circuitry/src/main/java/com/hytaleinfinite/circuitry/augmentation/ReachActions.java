package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.BlockWindow;
import com.hypixel.hytale.server.core.event.events.player.PlayerInputActionEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.PlaceBlockInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.none.PlaceModeSelectInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A rebindable reach action for targets outside the client's ordinary use prompt. */
public final class ReachActions {
    private static final double BASE = 5;
    private long nextUse;
    private BlockWindow window;

    void depart() {
        nextUse = 0;
        window = null;
    }

    static void setup(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Secondary());
        plugin.getEventRegistry().registerGlobal(PlayerInputActionEvent.Started.class, event -> {
            if (!"Circuitry_Reach".equals(event.getActionId())) return;
            var ref = event.getPlayerRef();
            var player = event.getPlayerRefComponent();
            if (ref == null || !ref.isValid() || player == null) return;
            var world = ref.getStore().getExternalData().getWorld();
            world.execute(() -> {
                if (!ref.equals(ChargeStations.live(world, player))) return;
                var states = Pushing.states(ref.getStore(), ref);
                activate(world, player, states != null && states.crouching);
            });
        });
    }

    private static double blocks(AugmentProfile profile) {
        return BASE * (profile.active(Implant.REACH) ? 1.3 : 1) * (profile.active(Implant.DISTANT) ? 2 : 1);
    }

    private static double entities(AugmentProfile profile) {
        return profile.active(Implant.LUNGE) ? BASE * 1.3 : BASE;
    }

    @Nullable
    private static ItemStack held(Ref<EntityStore> ref) {
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        return bar == null || bar.getActiveSlot() < 0 ? null : bar.getInventory().getItemStack(bar.getActiveSlot());
    }

    @Nullable
    private static FieldRay aim(World world, Ref<EntityStore> ref, AugmentProfile profile) {
        var look = TargetUtil.getLook(ref, ref.getStore());
        var eye = look.getPosition();
        var dir = look.getDirection();
        var tool = held(ref);
        double blockReach = blocks(profile) + FieldTools.reachBonus(tool);
        double entityReach = entities(profile) + FieldTools.entityBonus(tool);
        double range = Math.max(blockReach, entityReach);
        if (range <= BASE || !eye.isFinite() || !dir.isFinite() || dir.lengthSquared() < 1e-8) return null;
        var hit = FieldRay.interact(world, ref, eye, dir, range);
        double limit = hit.target() == null ? blockReach : entityReach;
        if (limit <= BASE || hit.end().distanceSquared(eye) > limit * limit) return null;
        return hit;
    }

    /** Resolve a target only from this player's server-side eye ray. */
    public static boolean activate(World world, PlayerRef player, boolean place) {
        if (!world.isInThread()) return false;
        var ref = ChargeStations.live(world, player);
        if (ref == null) return false;
        var profile = Augmentations.profile(player);
        if (profile == null && FieldTools.entityBonus(held(ref)) > 0) profile = ref.getStore().ensureAndGetComponent(ref, ImplantEffects.type);
        if (profile == null || world.getTick() < profile.reach.nextUse) return false;
        var store = ref.getStore();
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var actor = store.getComponent(ref, Player.getComponentType());
        if (body == null || body.isSectionLoadPending() || actor.getPageManager().getCustomPage() != null
                || !actor.getWindowManager().getWindows().isEmpty()) return false;
        var hit = aim(world, ref, profile);
        if (hit == null || hit.target() == null && hit.block() == null) return false;
        profile.reach.nextUse = world.getTick() + Math.max(1, world.getTps() / 5);
        if (hit.target() != null) return !place && ReachedUse.entity(world, ref, hit.target());
        var raw = hit.block();
        long base = Blocks.origin(world, raw.x, raw.y, raw.z);
        var at = new Vector3i(BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        var block = Blocks.type(world, at.x, at.y, at.z);
        if (block == null || block == BlockType.EMPTY || block.isUnknown()) return false;
        var use = block.getInteractions() == null ? null : block.getInteractions().get(InteractionType.Use);
        if (place || use == null) return place(world, ref, hit);
        double distance = blocks(profile) + FieldTools.reachBonus(held(ref));
        if (!ReachedUse.block(world, ref, raw, at, block, use, distance)) return false;
        for (var open : actor.getWindowManager().getWindows()) {
            if (open instanceof BlockWindow window && window.getX() == at.x && window.getY() == at.y && window.getZ() == at.z) {
                window.setMaxDistance(Math.max(window.getMaxDistance(), distance + 2));
                profile.reach.window = window;
            }
        }
        return true;
    }

    /** The normal window still owns the inventory. Losing sight or reach ends its temporary extension. */
    void checkWindow(World world, Ref<EntityStore> ref, AugmentProfile profile) {
        if (window == null) return;
        var manager = ref.getStore().getComponent(ref, Player.getComponentType()).getWindowManager();
        if (manager.getWindow(window.getId()) == window) {
            var hit = aim(world, ref, profile);
            if (hit != null && hit.block() != null && window.validate(ref, ref.getStore())) {
                var raw = hit.block();
                if (Blocks.origin(world, raw.x, raw.y, raw.z) == BlockPos.pack(window.getX(), window.getY(), window.getZ())) return;
            }
            manager.closeWindow(ref, window.getId(), ref.getStore());
        }
        window = null;
    }

    /** A block-bearing item can have its own secondary ability. Don't turn that into placement. */
    private static boolean building(World world, RootInteraction root) {
        return root != null && root.getOperationMax() > 0 && world.getGameplayConfig().getWorldConfig().isRootInteractionAllowed(root)
            && ("Block_Secondary".equals(root.getId()) || root.getOperation(0) instanceof PlaceBlockInteraction
                || root.getOperation(0) instanceof PlaceModeSelectInteraction);
    }

    private static boolean place(World world, Ref<EntityStore> ref, FieldRay hit) {
        var store = ref.getStore();
        var hand = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (hand == null || hand.getActiveSlot() < 0 || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return false;
        var stack = hand.getInventory().getItemStack(hand.getActiveSlot());
        if (ItemStack.isEmpty(stack) || !stack.getItem().hasBlockType() || stack.isBroken()) return false;
        var manager = store.getComponent(ref, InteractionModule.get().getInteractionManagerComponent());
        if (manager == null) return false;
        var context = InteractionContext.forInteraction(manager, ref, InteractionType.Secondary, store);
        var id = context.getRootInteractionId(InteractionType.Secondary);
        var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
        if (context.getHeldItemContainer() != hand.getInventory() || !building(world, root)
                || !manager.canRun(InteractionType.Secondary, root)) return false;
        var type = BlockType.getAssetMap().getAsset(stack.getBlockKey());
        if (type == null || type.isUnknown() || type == BlockType.EMPTY || hit.face().equals(0, 0, 0)) return false;
        var at = new Vector3i(hit.block()).add(hit.face());
        var section = Blocks.sectionRef(world, at.x, at.y, at.z);
        if (section == null || Blocks.type(world, at.x, at.y, at.z) != BlockType.EMPTY
                || Fluids.fluid(world, at.x, at.y, at.z) != null) return false;
        var look = TargetUtil.getLook(ref, store).getDirection();
        int angle = Math.abs(look.x()) > Math.abs(look.z()) ? (look.x() > 0 ? 270 : 90) : (look.z() > 0 ? 180 : 0);
        var settings = type.getPlacementSettings();
        var face = hit.face();
        String override = settings == null ? null : face.y > 0 ? settings.getFloorPlacementOverrideBlockId()
            : face.y < 0 ? settings.getCeilingPlacementOverrideBlockId() : settings.getWallPlacementOverrideBlockId();
        if (override != null) {
            if (!BlockPlaceUtils.canPlaceBlock(type, override)) return false;
            type = BlockType.getAssetMap().getAsset(override);
            if (type == null || type.isUnknown() || type == BlockType.EMPTY) return false;
            if (face.y == 0) angle = face.x > 0 ? 90 : face.x < 0 ? 270 : face.z > 0 ? 0 : 180;
        }
        var offset = type.getRotationYawPlacementOffset();
        if (offset != null) angle = (angle + offset.getDegrees()) % 360;
        var turn = switch (type.getVariantRotation()) {
            case None -> RotationTuple.NONE;
            case Pipe, DoublePipe -> RotationTuple.get(Blocks.rotationFacing(Direction.of(face)));
            default -> RotationTuple.of(Rotation.ofDegrees(angle), Rotation.None, Rotation.None);
        };
        var rotation = new BlockRotation(turn.yaw().toPacket(), turn.pitch().toPacket(), turn.roll().toPacket());
        return BlockPlaceUtils.placeBlock(ref, stack, type.getId(), hand.getInventory(), face, at,
            rotation, hand.getActiveSlot(), true, section, world.getChunkStore().getStore(), store, false, false, false);
    }

    /** Keep the native action at normal distance. Recheck a distant miss once the entity iteration ends. */
    static final class Secondary extends EntityEventSystem<EntityStore, InteractionChainStartEvent> {
        Secondary() { super(InteractionChainStartEvent.class); }
        @Override @Nonnull public Query<EntityStore> getQuery() { return ImplantEffects.type; }
        @Override @Nonnull public Set<Dependency<EntityStore>> getDependencies() { return RootDependency.lastSet(); }

        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull InteractionChainStartEvent event) {
            if (event.isCancelled() || event.getType() != InteractionType.Secondary) return;
            var profile = chunk.getComponent(i, ImplantEffects.type);
            if (blocks(profile) <= BASE) return;
            var ref = chunk.getReferenceTo(i);
            var context = event.getContext();
            if (context == null || !ref.equals(context.getEntity())) return;
            int grid = context.getTargetChunkGridNetworkId();
            if (grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
            var player = store.getComponent(ref, PlayerRef.getComponentType());
            var actor = store.getComponent(ref, Player.getComponentType());
            var stack = context.getHeldItem();
            var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            if (player == null || actor == null || actor.getGameMode() != GameMode.Adventure || bar == null
                    || context.getHeldItemContainer() != bar.getInventory() || context.getHeldItemSlot() != bar.getActiveSlot()
                    || ItemStack.isEmpty(stack) || !stack.getItem().hasBlockType()) return;
            var world = store.getExternalData().getWorld();
            if (!building(world, event.getChain().getInitialRootInteraction())) return;
            var hit = aim(world, ref, profile);
            var eye = TargetUtil.getLook(ref, store).getPosition();
            double normal = stack.getItem().getInteractionConfig().getUseDistance(actor.getGameMode());
            if (hit == null || hit.block() == null || hit.end().distanceSquared(eye) <= normal * normal) return;
            event.setCancelled(true);
            var slot = bar.getActiveSlot();
            world.execute(() -> {
                if (!ref.equals(ChargeStations.live(world, player)) || profile != Augmentations.profile(player)
                        || bar != store.getComponent(ref, InventoryComponent.Hotbar.getComponentType())
                        || slot != bar.getActiveSlot() || !stack.equals(bar.getInventory().getItemStack(slot))) return;
                var again = aim(world, ref, profile);
                if (again != null && hit.block().equals(again.block()) && hit.face().equals(again.face())) activate(world, player, true);
            });
        }
    }
}
