package com.hytaleinfinite.api.interaction;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;

/** Physical item and block actions available to a stationary or travelling mechanical hand.
 * Register by item ID, by the item's Secondary interaction root, or by target block ID.
 * The machine owns payment and returns. No player inventory or network session is required. */
public final class MachineUse {
    /** OPERATION uses the fully qualified class name of a single Secondary operation. */
    public enum Trigger { ITEM, SECONDARY, OPERATION, BLOCK }
    public enum Cost { KEEP, WEAR, CONSUME }

    /** The supply is one complete item including its metadata, or ItemStack.EMPTY. */
    public record Site(World world, int x, int y, int z, Direction direction, BlockType target, ItemStack supply) {
        public long position() { return BlockPos.pack(x, y, z); }
    }

    /** Use a stable key that identifies the effect and any target settings relevant to permission. */
    public record Offer(String key, String description, Cost cost, @Nullable ItemStack result) {
        public Offer {
            validate(key);
            Objects.requireNonNull(description);
            Objects.requireNonNull(cost);
            if (result != null && (ItemStack.isEmpty(result) || !result.isValid()
                    || result.getQuantity() > result.getItem().getMaxStack()))
                throw new IllegalArgumentException("Invalid mechanical hand return");
        }
    }

    public interface Handler {
        /** Read-only. Return null to pass to another handler or the ordinary hand behaviour. */
        @Nullable Offer preview(Site site);

        /** Called once after a fresh matching preview, permission checks and space for any return.
         * Change only the approved site. Leave it untouched on failure. */
        boolean use(Site site, Offer offer, @Nullable UUID builder);
    }

    /** The registration's identity is part of the pending stroke. Replacing it cancels that stroke. */
    public static final class Binding {
        private final String id;
        private final Trigger trigger;
        private final Set<String> keys;
        private final Handler handler;

        private Binding(String id, Trigger trigger, Set<String> keys, Handler handler) {
            validate(id);
            this.id = id;
            this.trigger = Objects.requireNonNull(trigger);
            this.keys = Set.copyOf(keys);
            this.handler = Objects.requireNonNull(handler);
        }

        private boolean matches(@Nullable ItemStack stack, @Nullable BlockType block) {
            if (trigger == Trigger.BLOCK) {
                var base = Blocks.withoutState(block);
                return base != null && keys.contains(base.getId());
            }
            if (ItemStack.isEmpty(stack)) return false;
            if (trigger == Trigger.ITEM) return keys.contains(stack.getItemId());
            if (trigger == Trigger.OPERATION) {
                var operation = operation(stack);
                return operation != null && keys.contains(operation.getClass().getName());
            }
            var actions = stack.getItem().getInteractions();
            String root = actions == null ? null : actions.get(InteractionType.Secondary);
            return root != null && keys.contains(root) && RootInteraction.getAssetMap().getAsset(root) != null;
        }
    }

    public record Match(Binding binding, Offer offer, ItemStack unit) {
        public String key() { return binding.id + "/" + offer.key(); }

        public boolean use(World world, int x, int y, int z, Direction direction, BlockType target, @Nullable UUID builder) {
            return world.isInThread() && ACTIONS.contains(binding)
                && binding.handler.use(new Site(world, x, y, z, direction, target, unit), offer, builder);
        }
    }

    private static final List<Binding> ACTIONS = new CopyOnWriteArrayList<>();

    private MachineUse() {}

    private static void validate(String key) {
        if (key.isBlank() || key.length() > 128 || key.indexOf('\t') >= 0 || key.indexOf('/') >= 0)
            throw new IllegalArgumentException("Invalid mechanical hand action key");
    }

    /** Run the returned handle on plugin shutdown. */
    public static synchronized Runnable register(String id, Trigger trigger, Set<String> keys, Handler handler) {
        var binding = new Binding(id, trigger, keys, handler);
        for (var other : ACTIONS) if (other.id.equals(id)) throw new IllegalArgumentException("Duplicate action " + id);
        ACTIONS.add(binding);
        return () -> ACTIONS.remove(binding);
    }

    @Nullable
    public static Interaction operation(ItemStack supply) {
        if (ItemStack.isEmpty(supply) || supply.getItem() == null) return null;
        var actions = supply.getItem().getInteractions();
        String use = actions == null ? null : actions.get(InteractionType.Secondary);
        var root = use == null ? null : RootInteraction.getAssetMap().getAsset(use);
        if (root == null || root.getInteractionIds() == null || root.getInteractionIds().length != 1) return null;
        return Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
    }

    public static boolean acceptsEmpty(BlockType target) {
        for (var binding : ACTIONS) if (binding.trigger == Trigger.BLOCK && binding.matches(null, target)) return true;
        return false;
    }

    public static boolean accepts(ItemStack supply) {
        for (var binding : ACTIONS) if (binding.trigger != Trigger.BLOCK && binding.matches(supply, null)) return true;
        return false;
    }

    @Nullable
    public static Match find(World world, int x, int y, int z, Direction direction, BlockType block, @Nullable ItemStack hand) {
        if (!world.isInThread()) return null;
        for (var binding : ACTIONS) {
            if (!binding.matches(hand, block)) continue;
            var unit = ItemStack.isEmpty(hand) ? ItemStack.EMPTY : hand.withQuantity(1);
            var offer = binding.handler.preview(new Site(world, x, y, z, direction, block, unit));
            if (offer == null || offer.cost() != Cost.KEEP && ItemStack.isEmpty(unit)
                    || offer.cost() == Cost.WEAR && (unit.getMaxDurability() <= 0 || unit.isBroken())) continue;
            return new Match(binding, offer, unit);
        }
        return null;
    }
}
