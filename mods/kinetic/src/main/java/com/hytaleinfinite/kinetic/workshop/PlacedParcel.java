package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A parcel on the floor owns the same sealed item as the sender. Breaking it tears the wrapper. */
public final class PlacedParcel implements Component<ChunkStore> {
    static final String PREFIX = "Kinetic_Placed_";
    static ComponentType<ChunkStore, PlacedParcel> type;
    public static final BuilderCodec<PlacedParcel> CODEC = BuilderCodec.builder(PlacedParcel.class, PlacedParcel::new)
        .documentation("A shipment set down between deliveries.")
        .append(new KeyedCodec<>("Shipment", ItemStack.CODEC), (p, v) -> {
            // Its item definitions can be unavailable when the world is opened.
            if (Parcel.box(v) && v.getQuantity() == 1) p.box = v;
        }, p -> p.box).documentation("Original sealed parcel with its routing and order details.").add()
        .build();

    @Nullable private ItemStack box;

    @Override @Nonnull public PlacedParcel clone() {
        var copy = new PlacedParcel();
        copy.box = box;
        return copy;
    }

    @Nullable public static PlacedParcel at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public static final int HEALTH = 5;

    /** A parcel uses native block damage, so cracks and repairs follow the same health value. */
    public static float health(World world, int x, int y, int z) {
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null || at(world, x, y, z) == null) return 0;
        var health = world.getChunkStore().getStore().getComponent(section,
            BlockHealthModule.get().getBlockHealthSectionComponentType());
        return health == null ? HEALTH : HEALTH * health.getHealth(x & 31, y & 31, z & 31);
    }

    @Nullable public ItemStack item() { return box; }
    List<ItemStack> spill() {
        if (box == null) return List.of();
        var items = Parcel.contents(box);
        return items.isEmpty() ? List.of(box) : items;
    }

    private static boolean valid(ItemStack item) {
        return Parcel.box(item) && item.getQuantity() == 1 && !Parcel.contents(item).isEmpty();
    }

    static String block(ItemStack item) {
        return PREFIX + item.getItemId().substring("Kinetic_".length());
    }

    private static boolean bind(World world, int x, int y, int z, ItemStack item) {
        var parcel = at(world, x, y, z);
        if (parcel == null || parcel.box != null) return false;
        parcel.box = item;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static boolean place(World world, PlayerRef player, short slot, ItemStack item) {
        if (!world.isInThread() || !valid(item)) return false;
        var ref = WorkshopKit.live(world, player);
        if (ref == null || WorkshopKit.crouching(ref.getStore(), ref)) return false;
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var wall = WorkshopAim.find(world, ref, 6);
        if (hotbar == null || slot < 0 || slot >= hotbar.getInventory().getCapacity() || wall == null) return false;
        var hand = new WorkshopUse.Hand(world, player, hotbar.getInventory(), slot, item, false, false, null);
        return MountedTool.place(hand, wall, block(item), false, PlacedParcel::bind);
    }

    public static final class Use extends BlockInteraction {
        static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Pick up or push a shipment with an empty hand.").build();

        @Override protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            var ref = context.getEntity();
            var player = ref == null ? null : entities.getComponent(ref, PlayerRef.getComponentType());
            if (player == null || !ItemStack.isEmpty(held)) return false;
            var target = new Vector3i(block);
            boolean push = WorkshopKit.crouching(entities, ref);
            world.execute(() -> PlacedParcel.handle(world, player, target, push));
            return true;
        }
    }

    public static boolean handle(World world, PlayerRef player, Vector3i at, boolean push) {
        if (!world.isInThread()) return false;
        var ref = WorkshopKit.live(world, player);
        if (ref == null || push != WorkshopKit.crouching(ref.getStore(), ref) || !WorkshopAim.visible(world, ref, at)) return false;
        var source = at(world, at.x, at.y, at.z);
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (source == null || source.box == null || hotbar == null) return false;
        var parcel = source.box;
        var bar = hotbar.getInventory();
        short slot = hotbar.getActiveSlot();
        if (slot < 0 || slot >= bar.getCapacity() || !ItemStack.isEmpty(bar.getItemStack(slot))) return false;
        var type = Blocks.type(world, at.x, at.y, at.z);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (type == null || !type.getId().equals(block(parcel)) || !rules.isBlockGatheringAllowed()
            || !rules.isBlockBreakingAllowed(type)) return false;
        var removal = new BreakBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(at), type);
        ref.getStore().invoke(ref, removal);
        if (ref != WorkshopKit.live(world, player) || removal.isCancelled() || !at.equals(removal.getTargetBlock())
            || removal.getBlockType() != type || !ItemStack.isEmpty(removal.getItemInHand())) return false;
        var target = new Vector3i(at);
        if (push) {
            var eye = BlockHit.eye(ref.getStore(), ref);
            if (eye == null || !rules.isBlockPlacementAllowed()) return false;
            double dx = at.x + .5 - eye.x, dz = at.z + .5 - eye.z;
            if (Math.abs(dx) > Math.abs(dz)) target.x += dx < 0 ? -1 : 1;
            else target.z += dz < 0 ? -1 : 1;
            long key = BlockPos.pack(target.x, target.y, target.z);
            if (!BlockMotion.clear(world, key)) return false;
            var unit = new ItemStack(type.getId());
            var place = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(target), RotationTuple.NONE);
            LiveMirror.generated(ref, place);
            if (place.isCancelled() || !target.equals(place.getTargetBlock()) || !unit.equals(place.getItemInHand())
                || !RotationTuple.NONE.equals(place.getRotation()) || !BlockMotion.clear(world, key)) return false;
        }
        if (ref != WorkshopKit.live(world, player) || source != at(world, at.x, at.y, at.z) || source.box != parcel
            || hotbar.getActiveSlot() != slot || !ItemStack.isEmpty(bar.getItemStack(slot))
            || push != WorkshopKit.crouching(ref.getStore(), ref) || !WorkshopAim.visible(world, ref, at)) return false;
        // Detach before removing the block so the break listener cannot spill the same shipment.
        source.box = null;
        if (!Blocks.place(world, at.x, at.y, at.z, "air", Direction.UP)) {
            source.box = parcel;
            return false;
        }
        if (push && put(world, target, parcel)) return true;
        if (push && put(world, at, parcel)) return false;
        if (push || !bar.addItemStackToSlot(slot, parcel, true, true).succeeded())
            DroppedItems.scatter(world, at.x, at.y, at.z, List.of(parcel));
        return true;
    }

    static boolean put(World world, Vector3i pos, ItemStack parcel) {
        if (!BlockMotion.clear(world, BlockPos.pack(pos.x, pos.y, pos.z))
            || !Blocks.place(world, pos.x, pos.y, pos.z, block(parcel), RotationTuple.NONE)) return false;
        if (bind(world, pos.x, pos.y, pos.z, parcel)) return true;
        var placed = at(world, pos.x, pos.y, pos.z);
        if (placed != null && placed.box == null) Blocks.place(world, pos.x, pos.y, pos.z, "air", Direction.UP);
        return false;
    }
}
