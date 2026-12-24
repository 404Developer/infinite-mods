package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.SuspendedRider;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Snapshot bounds on the departure thread. Inspect the destination only on its own thread. */
public record RiftLanding(Vector3d min, Vector3d max) {
    /** A passenger acts as themselves. Items and wildlife travel under the operator's authority. */
    record Access(UUID user, ItemStack hand, String product) {
        Access(UUID player) { this(player, ItemStack.EMPTY, "Travel"); }

        boolean permitted(World world, long pos) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var block = Blocks.type(world, x, y, z);
            return block != null && !block.isUnknown() && (!MachinePermissions.registered()
                || MachinePermissions.check(new MachinePermissions.Contact(world, user, x, y, z, Direction.DOWN,
                    MachinePermissions.Kind.USE, Accelerators.RIFT, block, hand, product)) != MachinePermissions.Decision.DENY);
        }

        boolean use(World world, long pos) {
            return permitted(world, pos) && MachineActor.consult(world, user, "Field Rift", actor ->
                MachineActor.use(world, actor.getReference(), pos, InteractionType.Use, new ItemStack(Accelerators.RIFT)))
                && permitted(world, pos);
        }
    }

    public static RiftLanding traveller(Ref<EntityStore> ref) {
        var bounds = ref.getStore().getComponent(ref, BoundingBox.getComponentType());
        var size = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
        float scale = size == null ? 1 : size.getScale();
        // Model changes and physical bounds can arrive on different ticks. Respect both.
        var min = new Vector3d(-.32, 0, -.32).mul(scale);
        var max = new Vector3d(.32, 1.9, .32).mul(scale);
        if (bounds != null) {
            min.min(bounds.getBoundingBox().min);
            max.max(bounds.getBoundingBox().max);
        }
        return new RiftLanding(min, max);
    }

    /** Only a player can travel through an implant gateway. Include their entire footprint,
     * including the floor under the outer edges of an enlarged traveller. */
    public CompletableFuture<Vector3d> gateway(World world, long home, UUID passenger) {
        int x = BlockPos.x(home), y = BlockPos.y(home), z = BlockPos.z(home);
        if (!min.isFinite() || !max.isFinite() || min.distanceSquared(max) > 64 || y < 1
                || min.y < 0 || max.y <= 0 || max.x <= min.x || max.z <= min.z) return CompletableFuture.completedFuture(null);
        var grid = world.getChunkStore();
        var sections = new ArrayList<CompletableFuture<?>>();
        for (int bx : new int[]{(int) Math.floor(x + .5 + min.x), (int) Math.floor(x + .5 + max.x)}) {
            for (int bz : new int[]{(int) Math.floor(z + .5 + min.z), (int) Math.floor(z + .5 + max.z)}) {
                sections.add(grid.getChunkSectionReferenceAtBlockAsync(bx, y - 1, bz));
                sections.add(grid.getChunkSectionReferenceAtBlockAsync(bx, (int) Math.floor(y + max.y), bz));
            }
        }
        return CompletableFuture.allOf(sections.toArray(CompletableFuture[]::new)).thenApplyAsync(loaded -> {
            var feet = safe(world, x, y, z);
            if (feet == null) return null;
            for (int bx = (int) Math.floor(feet.x + min.x); bx < feet.x + max.x; bx++) {
                for (int bz = (int) Math.floor(feet.z + min.z); bz < feet.z + max.z; bz++) {
                    for (int by = y - 1; by < feet.y + max.y; by++) {
                        if (!access(world, bx, by, bz, passenger)) return null;
                    }
                }
            }
            return feet;
        }, world);
    }

    public static boolean access(World world, int x, int y, int z, UUID passenger) {
        var target = Blocks.type(world, x, y, z);
        return target != null && !target.isUnknown() && (!MachinePermissions.registered()
            || MachinePermissions.check(new MachinePermissions.Contact(world, passenger, x, y, z, Direction.DOWN,
                MachinePermissions.Kind.USE, Augmentations.AUGMENTATION, target, ItemStack.EMPTY, "Gateway"))
                != MachinePermissions.Decision.DENY);
    }

    /** Prefer the projected coordinates. Only a traveller can survey new terrain. The first
     * usable surface goes through approval once, so a claim veto cannot redirect a crossing. */
    CompletableFuture<Vector3d> arrive(World world, long origin, RiftRealm realm) {
        int scale = realm == RiftRealm.THERMAL ? 8 : 1;
        int x = Math.floorDiv(BlockPos.x(origin), scale), z = Math.floorDiv(BlockPos.z(origin), scale);
        var landing = column(world, x, z);
        // Check the original four neighbours first, then the corners. Probe longer stretches
        // of ocean at doubling distances. At most 25 columns, requested one at a time.
        for (int stride = ChunkUtil.SIZE; stride <= 16 * ChunkUtil.SIZE; stride *= 2) {
            for (var dir : Direction.ALL) {
                if (dir.dy == 0) landing = fallback(landing, world, x + dir.dx * stride, z + dir.dz * stride);
            }
            if (stride == ChunkUtil.SIZE) {
                for (int dx : new int[]{-stride, stride}) for (int dz : new int[]{-stride, stride}) {
                    landing = fallback(landing, world, x + dx, z + dz);
                }
            }
        }
        return landing;
    }

    private CompletableFuture<Vector3d> fallback(CompletableFuture<Vector3d> previous, World world, int x, int z) {
        // Each column completes on its own world thread. Stop immediately on a usable site.
        return previous.thenCompose(at -> at != null || !world.isAlive()
            ? CompletableFuture.completedFuture(at) : column(world, x, z));
    }

    /** The two native region generators use the original vertical terrain range. */
    @SuppressWarnings("deprecation")
    private CompletableFuture<Vector3d> column(World world, int x, int z) {
        var grid = world.getChunkStore();
        var sections = new ArrayList<CompletableFuture<?>>();
        for (int y = 0; y < ChunkUtil.HEIGHT; y += ChunkUtil.SIZE) {
            sections.add(grid.getChunkSectionReferenceAtBlockAsync(x, y, z));
        }
        return CompletableFuture.allOf(sections.toArray(CompletableFuture[]::new)).thenApplyAsync(ignored -> {
            var blocks = new BlockSection[sections.size()];
            for (int i = 0; i < blocks.length; i++) {
                blocks[i] = Blocks.section(world, x, i * ChunkUtil.SIZE, z);
                if (blocks[i] == null) return null;
            }
            var types = BlockType.getAssetMap();
            int west = Math.floorDiv(x, ChunkUtil.SIZE) * ChunkUtil.SIZE;
            int north = Math.floorDiv(z, ChunkUtil.SIZE) * ChunkUtil.SIZE;
            int cx = Math.clamp(x, west + 9, west + ChunkUtil.SIZE - 10);
            int cz = Math.clamp(z, north + 9, north + ChunkUtil.SIZE - 10);
            for (int r = 0; r <= 8; r++) {
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    int bx = cx + dx, bz = cz + dz;
                    for (int y = ChunkUtil.HEIGHT - 1; y > 0; y--) {
                        var floor = types.getAsset(blocks[(y - 1) / ChunkUtil.SIZE].get(bx, y - 1, bz));
                        if (floor == null || Blocks.isClear(floor)) continue;
                        var at = safe(world, bx, y, bz);
                        if (at != null) return at;
                        break;
                    }
                }
            }
            return null;
        }, world);
    }

    /** A dismantled gate must not strand the traveller. Only the original world's spawn is a fallback. */
    CompletableFuture<Vector3d> home(World world, long origin, UUID player) {
        var grid = world.getChunkStore();
        int x = BlockPos.x(origin), y = BlockPos.y(origin), z = BlockPos.z(origin);
        var sections = new ArrayList<CompletableFuture<?>>();
        for (int dx : new int[]{-2, 2}) for (int dy : new int[]{-1, 4}) for (int dz : new int[]{-2, 2}) {
            sections.add(grid.getChunkSectionReferenceAtBlockAsync(x + dx, y + dy, z + dz));
        }
        return CompletableFuture.allOf(sections.toArray(CompletableFuture[]::new)).thenComposeAsync(ignored -> {
            var gate = Accelerators.rift(world, origin);
            if (gate == null || gate.collapsed()) {
                var spawn = world.getWorldConfig().getSpawnProvider();
                if (spawn == null) return CompletableFuture.completedFuture(null);
                return spawn.getSpawnPointAsync(world, player).thenComposeAsync(point -> {
                    if (point == null || !point.getPosition().isFinite()) return CompletableFuture.completedFuture(null);
                    var at = point.getPosition();
                    int sx = (int) Math.floor(at.x), sy = (int) Math.floor(at.y), sz = (int) Math.floor(at.z);
                    return CompletableFuture.allOf(grid.getChunkSectionReferenceAtBlockAsync(sx, sy - 2, sz),
                        grid.getChunkSectionReferenceAtBlockAsync(sx, sy + 4, sz)).thenApplyAsync(loaded -> {
                            for (int dy : new int[]{0, 1, -1}) {
                                var feet = safe(world, sx, sy + dy, sz);
                                if (feet != null) return feet;
                            }
                            return null;
                        }, world);
                }, world);
            }
            if (!gate.enabled(world, origin) || !new Access(player).use(world, origin)
                    || !gate.enabled(world, origin)) return CompletableFuture.completedFuture(null);
            for (var dir : Direction.ALL) {
                if (dir.dy != 0) continue;
                var at = safe(world, x + dir.dx, y, z + dir.dz);
                if (at != null) return CompletableFuture.completedFuture(at);
            }
            return CompletableFuture.completedFuture(null);
        }, world);
    }

    @Nullable Vector3d receive(World world, long marker, boolean drop) {
        // A dropped stack may have its origin at its centre instead of its feet.
        return safe(world, BlockPos.x(marker), BlockPos.y(marker), BlockPos.z(marker), drop ? .125 - min.y : 0);
    }

    /** Revalidate the actual surveyed position after native events. Never reroute around a refused landing. */
    boolean approve(World world, Vector3d at, Access traveller) {
        int x = (int) Math.floor(at.x), y = (int) Math.floor(at.y + min.y), z = (int) Math.floor(at.z);
        if (!traveller.use(world, BlockPos.pack(x, y, z))
                || !at.equals(safe(world, x, y, z, at.y - y))) return false;
        if (!MachinePermissions.registered()) return true;
        for (int bx = (int) Math.floor(at.x + min.x); bx < at.x + max.x; bx++) {
            for (int bz = (int) Math.floor(at.z + min.z); bz < at.z + max.z; bz++) {
                for (int by = y - 1; by < at.y + max.y; by++) {
                    if (!traveller.permitted(world, BlockPos.pack(bx, by, bz))) return false;
                }
            }
        }
        return true;
    }

    /** A local arrival may use an already loaded, dry and unoccupied site. The caller checks claims. */
    @Nullable public Vector3d loaded(World world, int x, int y, int z) {
        if (!min.isFinite() || !max.isFinite() || min.distanceSquared(max) > 64 || y < 1
                || min.y < 0 || max.y <= 0 || max.x <= min.x || max.z <= min.z) return null;
        return safe(world, x, y, z);
    }

    @Nullable private Vector3d safe(World world, int x, int y, int z) {
        return safe(world, x, y, z, 0);
    }

    private static boolean harmful(BlockType block) {
        var interactions = block.getInteractions();
        return block.isUnknown() || block.getDamageToEntities() > 0
            || interactions != null && (interactions.containsKey(InteractionType.Collision)
                || interactions.containsKey(InteractionType.CollisionEnter));
    }

    private static boolean supported(World world, int x, int y, int z) {
        var floor = Blocks.type(world, x, y, z);
        if (floor == null || Blocks.isClear(floor) || harmful(floor)
                || Fluids.level(world, x, y, z) != 0) return false;
        for (var box : Blocks.boxes(world, x, y, z)) {
            if (box.min.x <= .5 && box.min.z <= .5 && box.max.x >= .5 && box.max.z >= .5 && box.max.y == 1) {
                return true;
            }
        }
        return false;
    }

    @Nullable private Vector3d safe(World world, int x, int y, int z, double lift) {
        if (!supported(world, x, y - 1, z)) return null;
        var feet = new Vector3d(x + .5, y + lift, z + .5);
        if (!SuspendedRider.clear(world, feet, feet, min, max)) return null;
        var low = new Vector3d(feet).add(min);
        var high = new Vector3d(feet).add(max);
        for (int bx = (int) Math.floor(low.x); bx < high.x; bx++) {
            for (int bz = (int) Math.floor(low.z); bz < high.z; bz++) {
                if ((bx != x || bz != z) && !supported(world, bx, y - 1, bz)) return null;
                for (int by = (int) Math.floor(low.y); by < high.y; by++) {
                    var block = Blocks.type(world, bx, by, bz);
                    if (block == null || !Blocks.isClear(block) || harmful(block)
                            || Accelerators.RIFT.equals(Blocks.withoutState(block).getId())
                            || Fluids.level(world, bx, by, bz) != 0) return null;
                }
            }
        }
        return Creatures.touching(world, low, high).isEmpty() ? feet : null;
    }
}
