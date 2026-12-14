package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** An output on every face. Only the item type is remembered, never a copy of a filled container. */
public final class SupplyCrate implements Component<ChunkStore> {
    private static final String BLOCK = "Kinetic_Creative_Supply_Crate";
    private static ComponentType<ChunkStore, SupplyCrate> type;
    public static final BuilderCodec<SupplyCrate> CODEC = BuilderCodec.builder(SupplyCrate.class, SupplyCrate::new)
        .documentation("An unlimited item source for creative builds.")
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), SupplyCrate::sample, c -> c.sample)
        .documentation("The item to supply. Empty turns off the source.").add()
        .build();

    @Nullable private ItemStack sample;
    private long movingUntil;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(SupplyCrate.class, "KineticSupplyCrate", CODEC);
        ItemLookup.registerProvider((world, x, y, z, side) -> {
            SupplyCrate crate = at(world, x, y, z);
            return crate == null ? null : new Source(crate, world, x, y, z);
        });
        Inspector.register((world, x, y, z, lines) -> {
            SupplyCrate crate = at(world, x, y, z);
            if (crate != null) {
                lines.add(crate.sample == null ? "Choose a supply with F" : "Supplies: " + Format.items(crate.sample));
                if (!enabled(world)) {
                    lines.add("Paused · All players must be in Creative");
                }
            }
        });
    }

    @Nullable
    public static SupplyCrate at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable public ItemStack sample() { return sample; }

    public boolean supplying(World world) { return sample != null && world.getTick() < movingUntil; }

    private void sample(@Nullable ItemStack stack) {
        sample = ItemStack.isEmpty(stack) ? null : new ItemStack(stack.getItemId(), 1);
    }

    public static boolean creative(World world, PlayerRef player) {
        var ref = player.getReference();
        return player.isValid() && ref != null && ref.isValid() && ref.getStore().getExternalData().getWorld() == world
            && Creatures.isCreative(ref.getStore(), ref);
    }

    public void configure(World world, PlayerRef player, @Nullable ItemStack stack) {
        if (creative(world, player)) {
            sample(stack);
        }
    }

    /** Automation has no player of its own. Pause it in empty worlds and mixed game modes. */
    public static boolean enabled(World world) {
        var players = world.getPlayerRefs();
        for (PlayerRef player : players) {
            if (!creative(world, player)) {
                return false;
            }
        }
        return !players.isEmpty();
    }

    private record Source(SupplyCrate crate, World world, int x, int y, int z) implements ItemPort {
        @Override public boolean canInsert() { return false; }
        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) { return 0; }

        @Override public boolean canExtract() {
            return crate.sample != null && at(world, x, y, z) == crate && enabled(world);
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            // Check even a cached port and even on simulation, including after a change of game mode.
            if (max <= 0 || !canExtract()) {
                return null;
            }
            ItemStack sample = crate.sample;
            int size = sample.getItem() == null ? 0 : sample.getItem().getMaxStack();
            if (size <= 0 || !filter.test(sample.withQuantity(size))) {
                return null;
            }
            if (!simulate) {
                crate.movingUntil = world.getTick() + 16;
            }
            return sample.withQuantity(Math.min(max, size));
        }
    }

    /** A crate obtained by breaking a test rig must not be placeable in survival. */
    public static final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        public Placing() { super(PlaceBlockEvent.class); }

        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            ItemStack held = event.getItemInHand();
            if (event.isCancelled() || held == null || !BLOCK.equals(held.getBlockKey())) {
                return;
            }
            Player player = chunk.getComponent(index, Player.getComponentType());
            if (player == null || player.getGameMode() != GameMode.Creative) {
                event.setCancelled(true);
                var pos = event.getTargetBlock();
                if (pos != null && event.getChunkGrid().isMainChunkGrid()) {
                    Blocks.resend(store.getExternalData().getWorld(), pos.x, pos.y, pos.z);
                }
            }
        }
    }

    @Override public SupplyCrate clone() {
        SupplyCrate copy = new SupplyCrate();
        copy.sample = sample;
        return copy;
    }
}
