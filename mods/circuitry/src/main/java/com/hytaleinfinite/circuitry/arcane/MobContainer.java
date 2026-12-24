package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.companion.Growth;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Portable and stationary capture share the same permission, damage and imprint rules. */
public final class MobContainer extends SimpleInstantInteraction {
    public static final String ITEM = "Circuitry_Mob_Container";
    public static final String INTELLIGENCE = "Circuitry_Unholy_Intelligence";
    private static final String ROLE = "CircuitryMobRole";
    private static final String WIDTH = "CircuitryMobWidth";
    private static final String HEIGHT = "CircuitryMobHeight";
    private static final String PRICE = "CircuitryMobSouls";

    public static final BuilderCodec<MobContainer> CODEC = BuilderCodec
        .builder(MobContainer.class, MobContainer::new, SimpleInstantInteraction.CODEC)
        .documentation("Capture a mob imprint for a cage controller.").build();

    public record Imprint(String role, int width, int height, int price, @Nullable MobTraits traits) {
        public Imprint(String role, int width, int height, int price) { this(role, width, height, price, null); }

        public ItemStack item() {
            var empty = new ItemStack(ITEM);
            var display = new ItemDisplayMetadata(Message.join(empty.getItem().getTranslationMessage(), Message.raw(" · " + role)),
                Message.translation("circuitry.soul.sample").param("size", dimensions()).param("price", price));
            var sample = empty.withMetadata(ROLE, Codec.STRING, role).withMetadata(WIDTH, Codec.INTEGER, width)
                .withMetadata(HEIGHT, Codec.INTEGER, height).withMetadata(PRICE, Codec.INTEGER, price)
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
            return traits == null ? sample : sample.withMetadata(MobTraits.KEY, MobTraits.CODEC, traits);
        }

        public String dimensions() { return width + " × " + height + " × " + width; }
    }

    static boolean allowed(@Nullable String role) {
        if (role == null || role.isBlank() || role.length() > 128 || NPCPlugin.get() == null || !NPCPlugin.get().hasRoleName(role)) {
            return false;
        }
        String key = role.toLowerCase(Locale.ROOT);
        if (key.startsWith("test_") || key.startsWith("debug")) return false;
        var plugin = NPCPlugin.get();
        var builder = plugin.tryGetCachedValidRole(plugin.getIndex(role));
        return builder != null && builder.isSpawnable();
    }

    @Nullable public static Imprint sample(@Nullable ItemStack item) {
        if (ItemStack.isEmpty(item) || !ITEM.equals(item.getItemId()) || item.getQuantity() != 1) return null;
        try {
            String role = item.getFromMetadataOrNull(ROLE, Codec.STRING);
            Integer w = item.getFromMetadataOrNull(WIDTH, Codec.INTEGER);
            Integer h = item.getFromMetadataOrNull(HEIGHT, Codec.INTEGER);
            Integer p = item.getFromMetadataOrNull(PRICE, Codec.INTEGER);
            if (!allowed(role) || w == null || w <= 0 || w > 16 || h == null || h <= 0 || h > 16
                    || p == null || p <= 0 || p > 1_000) return null;
            return new Imprint(role, w, h, p, item.getFromMetadataOrNull(MobTraits.KEY, MobTraits.CODEC));
        } catch (RuntimeException malformed) {
            // Invalid metadata must leave the carrier intact without stopping the world's machine tick.
            return null;
        }
    }

    static boolean empty(ItemStack stack) {
        return emptyCarriers(stack) && stack.getQuantity() == 1;
    }

    @SuppressWarnings("deprecation") // No specimen or custom metadata can be mistaken for a new carrier.
    public static boolean emptyCarriers(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && ITEM.equals(stack.getItemId()) && stack.getQuantity() <= 16
            && (stack.getMetadata() == null || stack.getMetadata().isEmpty());
    }

    /** Reserve a separate slot for a single sample. Never merge it into an existing imprint. */
    private static boolean receive(Ref<EntityStore> user, ItemStack result, boolean simulate) {
        if (!user.isValid()) return false;
        var inventory = InventoryComponent.getCombined(user.getStore(), user, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            if (!ItemStack.isEmpty(inventory.getItemStack(slot))
                    || !inventory.canAddItemStackToSlot(slot, result, false, true)) continue;
            return simulate || inventory.addItemStackToSlot(slot, result, false, true).succeeded();
        }
        return false;
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                      @Nonnull CooldownHandler cooldown) {
        var commands = context.getCommandBuffer();
        var ref = context.getEntity();
        context.getState().state = InteractionState.Failed;
        int grid = context.getTargetChunkGridNetworkId();
        var held = context.getHeldItem();
        if (type != InteractionType.Secondary || commands == null || ref == null || !emptyCarriers(held)
            || grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
        var player = commands.getComponent(ref, PlayerRef.getComponentType());
        var bar = commands.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (player == null || bar == null || bar.getActiveSlot() < 0 || bar.getInventory() != context.getHeldItemContainer()
                || bar.getActiveSlot() != context.getHeldItemSlot()) return;
        var world = commands.getExternalData().getWorld();
        short slot = bar.getActiveSlot();
        world.execute(() -> {
            if (ref.equals(ChargeStations.live(world, player)) && bar.getActiveSlot() == slot
                    && ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == bar
                    && held.equals(bar.getInventory().getItemStack(slot))
                    && !capture(world, player)) player.sendMessage(Message.translation("circuitry.soul.noSample"));
        });
        context.getState().state = InteractionState.Finished;
    }

    public static boolean capture(World world, PlayerRef player) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        if (ref == null) return false;
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0) return false;
        short slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        var held = hand.getItemStack(slot);
        if (!emptyCarriers(held)) return false;
        var look = TargetUtil.getLook(ref, store);
        var direction = look.getDirection();
        if (!look.getPosition().isFinite() || !direction.isFinite() || direction.lengthSquared() < 1e-8) return false;
        var hit = FieldRay.aim(world, ref, look.getPosition(), direction, 5);
        var target = hit.target();
        if (target == null) return false;
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean crouching = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        var result = take(world, target, player.getUuid(), ref, held, !crouching, () -> {
            if (!ref.equals(ChargeStations.live(world, player))
                    || store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) != bar
                    || bar.getInventory() != hand || bar.getActiveSlot() != slot || !held.equals(hand.getItemStack(slot))) return false;
            var current = TargetUtil.getLook(ref, store);
            var aim = current.getDirection();
            return current.getPosition().isFinite() && aim.isFinite() && aim.lengthSquared() >= 1e-8
                && target.equals(FieldRay.aim(world, ref, current.getPosition(), aim, 5).target());
        });
        if (result == null) return false;
        boolean stacked = held.getQuantity() > 1;
        var next = stacked ? held.withQuantity(held.getQuantity() - 1) : result;
        if (!Equipment.replace(hand, slot, held, next)) return false;
        // A damage or inventory listener may occupy the last slot after the accepted hit.
        if (stacked && (!ref.equals(ChargeStations.live(world, player)) || !receive(ref, result, false))) {
            DroppedItems.drop(world, hit.end().x, hit.end().y, hit.end().z, result);
        }
        ChargeStations.sound(world, "Transfer", hit.end().x, hit.end().y, hit.end().z, .65f, .8f);
        return true;
    }

    private static boolean capturable(World world, Ref<EntityStore> target) {
        var store = world.getEntityStore().getStore();
        return target.isValid() && target.getStore() == store && store.getComponent(target, Player.getComponentType()) == null
            && store.getComponent(target, DeathComponent.getComponentType()) == null
            && store.getComponent(target, Invulnerable.getComponentType()) == null
            && (MountPlugin.getInstance() == null || store.getComponent(target, MountedByComponent.getComponentType()) == null
                && store.getComponent(target, MountedComponent.getComponentType()) == null);
    }

    @Nullable static ItemStack take(World world, Ref<EntityStore> target, UUID owner, @Nullable Ref<EntityStore> user,
                                   @Nullable ItemStack carrier, boolean distill, BooleanSupplier authorized) {
        if (!capturable(world, target)) return null;
        var store = world.getEntityStore().getStore();
        var npc = store.getComponent(target, NPCComponent.getComponentType());
        var bounds = store.getComponent(target, BoundingBox.getComponentType());
        var stats = store.getComponent(target, EntityStatMap.getComponentType());
        var body = store.getComponent(target, TransformComponent.getComponentType());
        if (npc == null || npc.isReserved() || npc.isDespawning() || npc.getRole() == null || npc.getRole().isRoleChangeRequested()
                || npc.getRole().isInvulnerable() || !allowed(npc.getRoleName()) || bounds == null || stats == null
                || body == null || !body.getPosition().isFinite()) return null;
        var at = new Vector3d(body.getPosition());
        int x = (int) Math.floor(at.x), y = (int) Math.floor(at.y), z = (int) Math.floor(at.z);
        var block = Blocks.type(world, x, y, z);
        if (block == null) return null;
        boolean automatic = carrier == null;
        var age = Growth.of(target);
        if (age != null && age.companion() && (automatic || !age.owned(owner))) return null;
        var role = npc.getRole();
        var name = npc.getRoleName();
        var decision = MachinePermissions.check(new MachinePermissions.Contact(world, owner, x, y, z, Direction.DOWN,
            MachinePermissions.Kind.ATTACK, automatic ? SoulMachine.BEACON : ITEM, block,
            automatic ? ItemStack.EMPTY : carrier, name));
        if (decision == MachinePermissions.Decision.DENY
                || automatic && name.startsWith("Tamed_") && decision != MachinePermissions.Decision.ALLOW) return null;
        // The claim callback may move or replace the animal, disarm the beacon or change the hand.
        if (!capturable(world, target) || !authorized.getAsBoolean() || Growth.of(target) != age
                || store.getComponent(target, NPCComponent.getComponentType()) != npc || npc.getRole() != role
                || !name.equals(npc.getRoleName()) || npc.isReserved() || npc.isDespawning()
                || role.isRoleChangeRequested() || role.isInvulnerable()
                || store.getComponent(target, TransformComponent.getComponentType()) != body || !at.equals(body.getPosition())
                || store.getComponent(target, EntityStatMap.getComponentType()) != stats
                || store.getComponent(target, BoundingBox.getComponentType()) != bounds || Blocks.type(world, x, y, z) != block)
            return null;
        var hp = stats.get(DefaultEntityStatTypes.getHealth());
        if (hp == null || !(hp.get() > 0) || !Float.isFinite(hp.getMax())) return null;
        var box = bounds.getBoundingBox();
        int width = Math.clamp(Math.round(2 * Math.max(box.max.x - box.min.x, box.max.z - box.min.z) + .5), 1, 16);
        int height = Math.clamp(Math.round(box.max.y - box.min.y + .5), 1, 16);
        int price = Math.clamp(Math.round(Math.sqrt(hp.getMax())), 1, 1000);
        String controller = npc.getActiveMotionControllerName();
        boolean flying = controller != null && controller.toLowerCase(Locale.ROOT).contains("fly")
            || role.hasMotionController("Fly") || role.hasMotionController("Flying");
        ItemStack result = flying && distill ? new ItemStack(INTELLIGENCE)
            : new Imprint(name, width, height, price, MobTraits.capture(target, stats)).item();
        if (carrier != null && carrier.getQuantity() > 1 && (user == null || !receive(user, result, true))) return null;
        // Respect the normal attack filters. A protected or surviving creature never produces a sample.
        if (!Creatures.hurt(world, target, "Physical", hp.getMax() * 4, user)
            || target.isValid() && store.getComponent(target, DeathComponent.getComponentType()) == null && hp.get() > 0) return null;
        return result;
    }
}
