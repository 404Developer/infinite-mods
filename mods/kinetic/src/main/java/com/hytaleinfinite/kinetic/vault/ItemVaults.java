package com.hytaleinfinite.kinetic.vault;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ParcelHandlers;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrays;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Assemble complete square sections only, with no controller inventory to redistribute. */
public final class ItemVaults extends BlockTracker {
    static final class Changes {
        boolean rebuild;
        final Set<VaultGroup> draw = new LinkedHashSet<>();
    }

    private final WorldCache<Changes> changes = new WorldCache<>();

    private ItemVaults() {
        super(ItemVault.type);
    }

    public static void setup(JavaPlugin plugin) {
        ItemVault.type = plugin.getChunkStoreRegistry().registerComponent(ItemVault.class, "KineticItemVault", ItemVault.CODEC);
        ItemLookup.registerComponent(ItemVault.type);
        ParcelHandlers.registerStorage(ItemVault.BLOCK, (world, pos) -> {
            var vault = ItemVault.at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            return vault == null ? null : vault.reading();
        });
        BlockMotion.registerStorage(ItemVault.BLOCK, ItemVault.SLOTS, new BlockMotion.StockStorage() {
            @Override public boolean detached(World world, long pos) { return Bonds.detached(world, pos); }


            @Override public boolean available(World world, int x, int y, int z) {
                var section = ItemVault.at(world, x, y, z);
                return section != null && !section.across && section.capacity() == ItemVault.SLOTS;
            }

            @Override
            public ItemContainer slots(World world, int x, int y, int z) {
                var section = ItemVault.at(world, x, y, z);
                return section == null ? null : section.localSlots();
            }

            @Override
            public int setting(World world, int x, int y, int z) {
                var section = ItemVault.at(world, x, y, z);
                return section != null && section.across ? 1 : 0;
            }

            @Override
            public boolean restore(World world, int x, int y, int z, int setting) {
                var section = ItemVault.at(world, x, y, z);
                return section != null && !section.removed && (setting == 0 || setting == 1)
                    && (section.across == (setting == 1) || turn(world, x, y, z));
            }
        });
        Inspector.register(ItemVaults::inspect);
        SignalReadings.register(ItemVault.BLOCK, (world, x, y, z, kind) -> {
            ItemVault section = ItemVault.at(world, x, y, z);
            return kind == SignalReadings.Kind.ITEMS && section != null ? section.reading() : null;
        });
        WrenchInteraction.register((world, buffer, player, pos) -> turn(world, pos.x, pos.y, pos.z));
    }

    public static void start(JavaPlugin plugin) {
        ItemVaults vaults = new ItemVaults();
        plugin.getEntityStoreRegistry().registerSystem(new VaultPlacement());
        plugin.getChunkStoreRegistry().registerSystem(vaults);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(ItemVault.type, ItemVault::contents) {});
        WorldTicks.register(vaults::tick);
    }

    public static boolean turn(World world, int x, int y, int z) {
        ItemVault section = ItemVault.at(world, x, y, z);
        if (section == null) {
            return false;
        }
        if (section.group != null) {
            section.group.split();
        }
        section.across = !section.across;
        section.front = front(world, section);
        section.changed();
        return true;
    }

    private static Direction front(World world, ItemVault section) {
        long pos = section.pos;
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        Direction result = Direction.of(Blocks.rotate(rotation, section.across ? 1 : 0, 0, section.across ? 0 : 1));
        return result != null && result.dy == 0 ? result : Direction.SOUTH;
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                              @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        var at = BlockEntities.position(ref, buffer);
        ItemVault section = buffer.getComponent(ref, ItemVault.type);
        if (at == null || section == null) {
            return;
        }
        section.pos = BlockPos.pack(at.x, at.y, at.z);
        section.info = buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        section.removed = false;
        changes.computeIfAbsent(buffer.getExternalData().getWorld(), unused -> new Changes()).rebuild = true;
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                               @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        ItemVault section = buffer.getComponent(ref, ItemVault.type);
        if (section != null) {
            if (section.group != null) {
                section.group.split();
            }
            section.removed = true;
            section.info = null;
        }
    }

    private void tick(World world) {
        Changes edits = changes.get(world);
        if (edits == null) {
            return;
        }
        if (edits.rebuild) {
            edits.rebuild = false;
            edits.draw.clear();
            assemble(world, edits);
        }
        if (!edits.draw.isEmpty()) {
            var redraw = List.copyOf(edits.draw);
            edits.draw.clear();
            for (VaultGroup group : redraw) {
                for (ItemVault section : group.sections) {
                    if (section.group == group) {
                        long pos = section.pos;
                        Blocks.setState(world, x(pos), y(pos), z(pos), group.state(section));
                    }
                }
            }
        }
    }

    private void assemble(World world, Changes edits) {
        long[] positions = positions(world);
        LongArrays.quickSort(positions, (a, b) -> {
            int dy = Integer.compare(y(a), y(b));
            int dx = Integer.compare(x(a), x(b));
            return dy != 0 ? dy : dx != 0 ? dx : Integer.compare(z(a), z(b));
        });
        var free = new Long2ObjectOpenHashMap<ItemVault>(positions.length);
        for (long pos : positions) {
            ItemVault section = ItemVault.at(world, x(pos), y(pos), z(pos));
            if (section != null && !section.removed) {
                section.front = front(world, section);
                free.put(pos, section);
            }
        }
        // Form wide vaults first so an extra section protruding at one end cannot steal a row.
        for (int width = 3; width >= 1; width--) {
            for (long pos : positions) {
                ItemVault first = free.get(pos);
                if (first == null) {
                    continue;
                }
                Direction axis = first.axis();
                int length = 0;
                while (length < width * 3 && complete(free, pos, axis, width, length)) {
                    length++;
                }
                if (length == 0) {
                    continue;
                }
                List<ItemVault> members = new ArrayList<>(width * width * length);
                for (int slice = 0; slice < length; slice++) {
                    for (int row = 0; row < width; row++) {
                        for (int col = 0; col < width; col++) {
                            members.add(free.remove(at(pos, axis, col, row, slice)));
                        }
                    }
                }
                new VaultGroup(members, width, length, edits);
            }
        }
    }

    private static boolean complete(Long2ObjectOpenHashMap<ItemVault> free, long start, Direction axis, int width, int slice) {
        for (int row = 0; row < width; row++) {
            for (int col = 0; col < width; col++) {
                ItemVault section = free.get(at(start, axis, col, row, slice));
                if (section == null || section.axis() != axis) {
                    return false;
                }
            }
        }
        return true;
    }

    private static long at(long start, Direction axis, int col, int row, int slice) {
        return BlockPos.offset(start, axis.dx * slice + axis.dz * col, row, axis.dz * slice + axis.dx * col);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        ItemVault section = ItemVault.at(world, x, y, z);
        if (section == null) {
            return;
        }
        List<ItemVault> members = section.group == null ? List.of(section) : section.group.sections;
        Map<String, ItemStack> sample = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        int slots = 0;
        for (ItemVault member : members) {
            for (ItemStack stack : member.contents()) {
                slots++;
                sample.putIfAbsent(stack.getItemId(), stack);
                counts.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
            }
        }
        lines.add("Vault " + section.width() + " × " + section.width() + " × " + section.length()
            + (section.axis() == Direction.EAST ? " · East–West" : " · North–South"));
        var reading = section.reading();
        lines.add(slots + " / " + section.capacity() + " slots · " + reading.percent() + "% full · signal " + reading.level());
        int shown = 0;
        for (var entry : sample.entrySet()) {
            if (++shown > 3) {
                lines.add("+" + (sample.size() - 3) + " other item types");
                break;
            }
            lines.add(Format.number(counts.get(entry.getKey())) + " " + Format.name(entry.getValue().getItem(), I18nModule.DEFAULT_LANGUAGE));
        }
        if (slots == 0) {
            lines.add("Feed or empty through pipes, chutes or funnels");
        }
    }
}
