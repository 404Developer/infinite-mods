package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** A world shares one bounded, round-robin queue. Only a matching loaded palette incurs a cell scan. */
public final class Resonance {
    private static final String FIX = "CircuitrySurveyFix";
    private static final String DOMAIN = "CircuitrySurveyWorld";
    private static final String SEARCH = "CircuitrySurveyJob";
    private static final int RANGE = 128;
    private static ResourceType<EntityStore, Queue> queues;

    private Resonance() {}

    static void setup(JavaPlugin plugin) {
        queues = plugin.getEntityStoreRegistry().registerResource(Queue.class, Queue::new);
        WorldTicks.register(world -> world.getEntityStore().getStore().getResource(queues).tick(world));
    }

    @Nullable
    public static Long fix(ItemStack stack, World world) {
        return world.getName().equals(stack.getFromMetadataOrNull(DOMAIN, Codec.STRING))
            ? stack.getFromMetadataOrNull(FIX, Codec.LONG) : null;
    }

    public static boolean use(World world, PlayerRef player, boolean rescan, @Nullable InteractionContext context) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        if (ref == null) return false;
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (bar == null || body == null || bar.getActiveSlot() < 0) return false;
        var inventory = bar.getInventory();
        short slot = bar.getActiveSlot();
        var held = inventory.getItemStack(slot);
        if (ItemStack.isEmpty(held) || context != null && (context.getHeldItemContainer() != inventory
                || context.getHeldItemSlot() != slot || !held.equals(context.getHeldItem()))) return false;
        var kind = Equipment.of(held);
        boolean plain = Prospector.ITEM.equals(held.getItemId());
        if (!plain && (kind == null || !kind.resonator())) return false;
        var jobs = ref.getStore().getResource(queues);
        var id = player.getUuid();
        if (jobs.pending.containsKey(id) || jobs.until.getOrDefault(id, 0L) > world.getTick()) return false;
        if (!plain && !rescan && held.getFromMetadataOrNull(FIX, Codec.LONG) != null) {
            var savedWorld = held.getFromMetadataOrNull(DOMAIN, Codec.STRING);
            if (savedWorld != null && !savedWorld.isBlank() && !world.getName().equals(savedWorld)) {
                player.sendMessage(Message.translation("circuitry.prospect.away").param("world", savedWorld));
                jobs.until.put(id, world.getTick() + Math.ceilDiv(world.getTps(), 2));
                return true;
            }
        }
        Long destination = plain || rescan ? null : fix(held, world);
        long cost = Equipment.operatingCost(held, destination != null ? 100 : 1_000);
        var paid = held;
        if (!plain) {
            long energy = Equipment.energy(held);
            if (energy < cost) {
                player.sendMessage(Message.translation("circuitry.prospect.charge").param("cost", cost));
                return false;
            }
            paid = Equipment.charged(held, energy - cost);
            if (destination == null) {
                paid = paid.withMetadata(SEARCH, Codec.STRING, UUID.randomUUID().toString())
                    .withMetadata(FIX, null).withMetadata(DOMAIN, null);
            }
            if (!Equipment.replace(inventory, slot, held, paid)) return false;
            if (context != null) context.setHeldItem(paid);
        }
        int ticks = Math.max(1, world.getTps());
        jobs.until.put(id, world.getTick() + (plain ? ticks : destination == null ? 5 * ticks : Math.ceilDiv(ticks, 2)));
        if (destination != null) {
            point(player, paid, body.getPosition(), destination);
        } else {
            jobs.pending.put(id, new Search(world, player, slot, paid, body.getPosition()));
            player.sendMessage(Message.translation("circuitry.prospect.search"));
        }
        return true;
    }

    public static boolean detects(Equipment kind, String block) {
        String metal = Deposits.candidate(block);
        return switch (kind) {
            case CRYSTAL -> block.startsWith("Rock_Crystal_") || "RedCrystal".equals(metal) || "BlueCrystal".equals(metal);
            case SILVER -> "Silver".equals(metal) || "Cobalt".equals(metal) || "Prisma".equals(metal);
            case DEEP -> "Adamantite".equals(metal) || "Mithril".equals(metal) || "Onyxium".equals(metal);
            case OIL -> "Circuitry_Oil_Sand".equals(block);
            case NODE -> block.startsWith(Deposits.NODE) && metal != null;
            default -> false;
        };
    }

    public static final class Queue implements Resource<EntityStore> {
        private final LinkedHashMap<UUID, Search> pending = new LinkedHashMap<>();
        private final Map<UUID, Long> until = new HashMap<>();
        private final long[] mask = new long[ChunkUtil.SIZE_BLOCKS / Long.SIZE];
        private final IntOpenHashSet candidates = new IntOpenHashSet();

        private void tick(World world) {
            until.values().removeIf(deadline -> deadline <= world.getTick());
            int masks = 8;
            for (int i = 0; i < 96 && masks > 0 && !pending.isEmpty(); i++) {
                var job = pending.pollFirstEntry();
                var search = job.getValue();
                if (search.done()) {
                    search.deliver(world);
                } else {
                    if (search.advance(world, candidates, mask)) masks--;
                    pending.put(job.getKey(), search);
                }
            }
        }

        @Override public Queue clone() { return new Queue(); }
    }

    private record Region(int x, int y, int z, double minimum) {}

    private static double distanceTo(double value, int min) {
        double d = value - Math.clamp(value, min + .5, min + ChunkUtil.SIZE_MASK + .5);
        return d * d;
    }

    private static final class Search {
        private final List<Region> regions = new ArrayList<>();
        private final double x, y, z;
        private final PlayerRef player;
        private final short slot;
        private final Equipment kind;
        private final String filter, token;
        private int cursor;
        private double nearest;
        private long target;

        Search(World world, PlayerRef player, short slot, ItemStack tool, Vector3d at) {
            this.player = player;
            this.slot = slot;
            kind = Equipment.of(tool);
            filter = Prospector.selected(tool);
            token = tool.getFromMetadataOrNull(SEARCH, Codec.STRING);
            // The basic Prospector retains its seam search around a block. Charged instruments
            // search the full loaded column and rank results by actual distance to the operator.
            x = kind == null ? Math.floor(at.x) + .5 : at.x;
            y = kind == null ? Math.floor(at.y) + .5 : at.y;
            z = kind == null ? Math.floor(at.z) + .5 : at.z;
            nearest = kind == null ? RANGE * RANGE + 1 : Double.POSITIVE_INFINITY;
            int align = ~ChunkUtil.SIZE_MASK;
            var grid = world.getChunkStore();
            for (int sx = ((int) Math.floor(x) - RANGE) & align; sx <= x + RANGE; sx += ChunkUtil.SIZE) {
                for (int sz = ((int) Math.floor(z) - RANGE) & align; sz <= z + RANGE; sz += ChunkUtil.SIZE) {
                    double horizontal = distanceTo(x, sx) + distanceTo(z, sz);
                    if (horizontal > RANGE * RANGE) continue;
                    int cx = ChunkUtil.chunkCoordinate(sx), cz = ChunkUtil.chunkCoordinate(sz);
                    // BlockPos stores a signed 12-bit height. Skip missing columns without requesting a chunk.
                    int low = Math.max(ChunkUtil.chunkCoordinate(-2048), grid.lowestLoadedSectionBelow(cx, cz, Integer.MAX_VALUE));
                    int high = Math.min(ChunkUtil.chunkCoordinate(2047), grid.highestLoadedSectionAbove(cx, cz, Integer.MIN_VALUE));
                    for (int section = low; section <= high; section++) {
                        int sy = section * ChunkUtil.SIZE;
                        double minimum = horizontal + distanceTo(y, sy);
                        if (minimum < nearest) regions.add(new Region(sx, sy, sz, minimum));
                    }
                }
            }
            regions.sort(Comparator.comparingDouble(Region::minimum));
        }

        boolean done() {
            return cursor >= regions.size() || regions.get(cursor).minimum() >= nearest;
        }

        boolean advance(World world, IntOpenHashSet candidates, long[] mask) {
            Region region = regions.get(cursor++);
            boolean scanned = false;
            // Source liquids live in their own palette, including in sections made entirely of air.
            if (kind == Equipment.OIL) {
                var ref = Blocks.sectionRef(world, region.x, region.y, region.z);
                var fluids = ref == null ? null : world.getChunkStore().getStore().getComponent(ref, FluidSection.getComponentType());
                if (fluids != null && !fluids.isEmpty()) {
                    int oil = Fluid.getAssetMap().getIndex(WorldLiquids.sourceId("CrudeOil"));
                    Arrays.fill(mask, 0L);
                    fluids.mask(id -> id == oil, mask);
                    scan(world, region, mask);
                    scanned = true;
                }
            }
            var section = Blocks.section(world, region.x, region.y, region.z);
            if (section == null || section.isSolidAir()) return scanned;
            candidates.clear();
            for (var it = section.values().iterator(); it.hasNext();) {
                int id = it.nextInt();
                var type = BlockType.getAssetMap().getAsset(id);
                if (type == null) continue;
                String block = type.getId();
                if (kind == null) {
                    String metal = Deposits.candidate(block);
                    if (metal == null || !filter.isEmpty() && !filter.equals(metal)) continue;
                } else if (!detects(kind, block)) continue;
                candidates.add(id);
            }
            if (candidates.isEmpty()) return scanned;
            Arrays.fill(mask, 0L);
            section.mask(candidates::contains, mask);
            scan(world, region, mask);
            return true;
        }

        private void scan(World world, Region region, long[] mask) {
            for (int word = 0; word < mask.length; word++) {
                for (long bits = mask[word]; bits != 0; bits &= bits - 1) {
                    int index = word * Long.SIZE + Long.numberOfTrailingZeros(bits);
                    int bx = region.x + ChunkUtil.xFromIndex(index);
                    int by = region.y + ChunkUtil.yFromIndex(index);
                    int bz = region.z + ChunkUtil.zFromIndex(index);
                    double dx = bx + .5 - x, dy = by + .5 - y, dz = bz + .5 - z;
                    double horizontal = dx * dx + dz * dz;
                    if (horizontal > RANGE * RANGE) continue;
                    double distance = horizontal + dy * dy;
                    if (distance >= nearest) continue;
                    long pos = BlockPos.pack(bx, by, bz);
                    if (kind == null && Deposits.check(p -> Deposits.read(world, p), pos, Deposits.read(world, pos))
                            != Deposits.Match.DEPOSIT) continue;
                    nearest = distance;
                    target = pos;
                }
            }
        }

        /** Require one and only one copy of the paid instrument, even if it moved or was recharged. */
        private short instrument(ItemContainer inventory) {
            short found = -1;
            for (short i = 0; i < inventory.getCapacity(); i++) {
                var stack = inventory.getItemStack(i);
                if (!ItemStack.isEmpty(stack) && Equipment.of(stack) == kind
                        && token.equals(stack.getFromMetadataOrNull(SEARCH, Codec.STRING))) {
                    if (found >= 0 || stack.getQuantity() != 1) return -1;
                    found = i;
                }
            }
            return found;
        }

        void deliver(World world) {
            var ref = ChargeStations.live(world, player);
            if (ref == null) return;
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (bar == null || body == null) return;
            var items = kind == null ? bar.getInventory()
                : InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            short index = kind == null ? slot : instrument(items);
            if (index < 0 || index >= items.getCapacity()) return;
            var held = items.getItemStack(index);
            if (ItemStack.isEmpty(held) || kind == null && (!Prospector.ITEM.equals(held.getItemId())
                    || !filter.equals(Prospector.selected(held)))) return;
            if (!Double.isFinite(nearest) || kind == null && nearest > RANGE * RANGE) {
                if (kind != null) Equipment.replace(items, index, held, held.withMetadata(SEARCH, null));
                player.sendMessage(Message.translation("circuitry.prospect.miss"));
                return;
            }
            if (kind != null) {
                var saved = held.withMetadata(SEARCH, null).withMetadata(FIX, Codec.LONG, target)
                    .withMetadata(DOMAIN, Codec.STRING, world.getName());
                if (!Equipment.replace(items, index, held, saved)) return;
            }
            point(player, held, body.getPosition(), target);
        }
    }

    private static void point(PlayerRef player, ItemStack tool, Vector3d feet, long target) {
        int x = BlockPos.x(target), y = BlockPos.y(target), z = BlockPos.z(target);
        var direction = new Vector3d(x + .5, y + .5, z + .5).sub(feet);
        int distance = (int) Math.round(direction.length());
        player.sendMessage(Message.translation("circuitry.prospect.guide").param("tool", tool.getItem().getTranslationMessage())
            .param("x", x).param("y", y).param("z", z).param("distance", distance)
            .param("horizontal", (int) Math.round(Math.hypot(direction.x, direction.z)))
            .param("dx", x - (int) Math.floor(feet.x)).param("dy", y - (int) Math.floor(feet.y))
            .param("dz", z - (int) Math.floor(feet.z)));
        direction.y -= 1.55;
        if (direction.lengthSquared() < .01) return;
        direction.normalize();
        var center = new Vector3d(feet).add(0, 1.55, 0);
        for (int step = 0; step < 6; step++) {
            center.fma(step == 0 ? .55 : .24, direction);
            var matrix = new Matrix4f().translation((float) center.x, (float) center.y, (float) center.z)
                .scale(.028f + step * .008f).get(new float[16]);
            player.getPacketHandler().writeNoCache(new DisplayDebug(DebugShape.Cube, matrix,
                new Vector3f(.18f, .93f, 1f), 3f, (byte) DebugUtils.FLAG_NO_SOLID, null, 1f, null));
        }
    }
}
