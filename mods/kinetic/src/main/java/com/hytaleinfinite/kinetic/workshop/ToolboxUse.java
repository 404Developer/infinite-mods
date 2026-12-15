package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A builder can take one drawer at a time or keep several hotbar slots supplied. */
public final class ToolboxUse extends BlockInteraction {
    public static final BuilderCodec<ToolboxUse> CODEC = BuilderCodec
        .builder(ToolboxUse.class, ToolboxUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Store, take or link a drawer to the active hotbar slot.").build();

    private static final int RANGE = 10;
    private static final int LID_TICKS = 12;

    private record Link(int x, int y, int z, Object identity, ItemStack item) {}

    static final class Selection {
        final Map<Short, Link> links = new TreeMap<>();
        private Object last;
        private int drawer = -1;

        int selected(Toolbox box, boolean advance) {
            if (last != box.identity) {
                drawer = -1;
                last = box.identity;
            }
            if (advance || box.first(drawer) == null) {
                drawer = box.next(drawer);
            }
            return drawer;
        }

        void restock(World world, Ref<EntityStore> ref, ItemContainer bar) {
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (body == null) {
                return;
            }
            var at = body.getPosition();
            var entries = links.entrySet().iterator();
            while (entries.hasNext()) {
                var entry = entries.next();
                short slot = entry.getKey();
                Link link = entry.getValue();
                if (slot < 0 || slot >= bar.getCapacity()) {
                    entries.remove();
                    continue;
                }
                var held = bar.getItemStack(slot);
                if (!ItemStack.isEmpty(held) && !Toolbox.same(held, link.item)) {
                    entries.remove();
                    continue;
                }
                if (!(at.distanceSquared(link.x + .5, link.y + .5, link.z + .5) <= RANGE * RANGE)) {
                    continue;
                }
                var box = Toolbox.at(world, link.x, link.y, link.z);
                if (box == null || box.identity != link.identity) {
                    entries.remove();
                    continue;
                }
                int target = Math.ceilDiv(link.item.getItem().getMaxStack(), 2);
                if (!ItemStack.isEmpty(held) && held.getQuantity() >= target) {
                    continue;
                }
                int drawer = box.find(link.item, false);
                if (box.supply(drawer, bar, slot, target, () -> ref.isValid()
                    && Toolbox.at(world, link.x, link.y, link.z) == box) > 0) {
                    changed(world, box, link.x, link.y, link.z);
                }
            }
        }
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var entity = context.getEntity();
        var player = entity == null ? null : entities.getComponent(entity, PlayerRef.getComponentType());
        return player != null && use(world, player, block, WorkshopKit.crouching(entities, entity), context);
    }

    public static boolean use(World world, PlayerRef player, Vector3i block, boolean crouching) {
        return use(world, player, block, crouching, null);
    }

    private static boolean use(World world, PlayerRef player, Vector3i block, boolean crouching,
                               @Nullable InteractionContext context) {
        var ref = world.isInThread() ? WorkshopKit.live(world, player) : null;
        if (ref == null || !WorkshopAim.visible(world, ref, block)) {
            return false;
        }
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var box = Toolbox.at(world, block.x, block.y, block.z);
        if (bar == null || box == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) {
            return false;
        }
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var held = items.getItemStack(slot);
        boolean empty = ItemStack.isEmpty(held);
        if (context != null && (empty ? !ItemStack.isEmpty(context.getHeldItem())
            : context.getHeldItemContainer() != items || context.getHeldItemSlot() != slot || !held.equals(context.getHeldItem()))) {
            return false;
        }
        var selection = WorkshopKit.session(store, ref).selection;
        int drawer = selection.selected(box, false);
        if (crouching) {
            var prior = selection.links.get(slot);
            if (prior != null && prior.identity == box.identity) {
                selection.links.remove(slot);
                player.sendMessage(message("unlinked").param("slot", slot + 1));
                return true;
            }
            ItemStack sample = empty ? box.first(drawer) : held;
            if (ItemStack.isEmpty(sample) || box.find(sample, false) < 0) {
                player.sendMessage(message("supply"));
                return false;
            }
            selection.links.put(slot, new Link(block.x, block.y, block.z, box.identity, sample.withQuantity(1)));
            player.sendMessage(message("linked").param("slot", slot + 1).param("item", sample.getItem().getTranslationMessage()));
            box.openTicks = Math.max(LID_TICKS, world.getTps());
            return true;
        }
        int moved;
        ItemStack sample;
        // Inventory listeners can remove a block or switch the active slot between two stack moves.
        BooleanSupplier available = () -> bar.getActiveSlot() == slot && bar.getInventory() == items
            && ref.equals(WorkshopKit.live(world, player)) && Toolbox.at(world, block.x, block.y, block.z) == box;
        if (empty) {
            sample = box.first(drawer);
            moved = box.supply(drawer, items, slot, Integer.MAX_VALUE, available);
        } else {
            sample = held;
            boolean creative = store.getComponent(ref, Player.getComponentType()).getGameMode() == GameMode.Creative;
            moved = creative ? box.store(held, false) : box.deposit(items, slot, available);
        }
        if (moved == 0) {
            player.sendMessage(message(empty ? "empty" : "full"));
            return false;
        }
        // A deliberate manual transfer replaces the old automatic choice for this slot.
        selection.links.remove(slot);
        if (!empty) {
            selection.drawer = box.find(held, false);
        }
        changed(world, box, block.x, block.y, block.z);
        if (context != null && context.getHeldItemContainer() == items && context.getHeldItemSlot() == slot) {
            context.setHeldItem(items.getItemStack(slot));
        }
        player.sendMessage(message(empty ? "took" : "stored").param("stack", Format.items(sample.withQuantity(moved))));
        return true;
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> ref, Vector3i block) {
        var box = Toolbox.at(world, block.x, block.y, block.z);
        var player = entities.getComponent(ref, PlayerRef.getComponentType());
        if (box == null || player == null || !ref.equals(WorkshopKit.live(world, player))
            || !WorkshopAim.visible(world, ref, block)) {
            return false;
        }
        if (WorkshopKit.crouching(entities, ref)) {
            String way = switch (box.cycle()) {
                case BOTH -> "both";
                case OFF -> "off";
                case IMPORT -> "in";
                case EXPORT -> "out";
            };
            BlockEntities.markChanged(world, block.x, block.y, block.z);
            player.sendMessage(message(way));
        } else {
            int selected = WorkshopKit.session(entities, ref).selection.selected(box, true);
            player.sendMessage(selected < 0 ? message("empty") : message("drawer").param("drawer", box.label(selected)));
        }
        box.openTicks = Math.max(LID_TICKS, world.getTps());
        return true;
    }

    private static Message message(String key) {
        return Message.translation("kinetic.toolbox." + key);
    }

    private static void changed(World world, Toolbox box, int x, int y, int z) {
        box.openTicks = Math.max(LID_TICKS, world.getTps());
        BlockEntities.markChanged(world, x, y, z);
    }

    /** Let an in-flight closing stroke finish even if a second builder arrives. */
    static void animate(World world, BlockTracker tracker) {
        for (long pos : tracker.positions(world)) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var box = Toolbox.at(world, x, y, z);
            if (box == null) {
                continue;
            }
            String state = Blocks.state(world, x, y, z);
            if (box.closingTicks > 0) {
                if (--box.closingTicks == 0) {
                    Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
                }
            } else if (box.openTicks > 0) {
                box.openTicks--;
                if (!"Open".equals(state) && Blocks.setState(world, x, y, z, "Open")) {
                    WorkshopKit.sound(world, "Toolbox_Open", x + .5, y + .6, z + .5);
                }
            } else if ("Open".equals(state)) {
                if (Blocks.setState(world, x, y, z, "Closing")) {
                    box.closingTicks = LID_TICKS;
                    WorkshopKit.sound(world, "Toolbox_Close", x + .5, y + .6, z + .5);
                }
            } else if ("Closing".equals(state)) {
                Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
            }
        }
    }
}
