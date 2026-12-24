package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.RefineryTaint;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Opt-in fission effects. A front narrows as it travels, faster through solid terrain. */
final class FissionFront {
    static final int CORE = 7, RIM = 3;

    private record Event(long origin, int size, int reach, boolean extended, Set<Ref<EntityStore>> hit,
                         RefineryTaint refineries) {}
    private record Lane(double heading, int lift, double slope) {}

    private final Event event;
    private final long center;
    private final int radius, travel;
    @Nullable private final Lane lane;
    private final boolean weakened, scatter;
    private double absorbed;
    private int hardHits;
    private int untilFire = fireInterval();

    private FissionFront(Event event, long center, int radius, int travel, @Nullable Lane lane, boolean weakened, boolean scatter) {
        this.event = event;
        this.center = center;
        this.radius = radius;
        this.travel = travel;
        this.lane = lane;
        this.weakened = weakened;
        this.scatter = scatter;
        hardHits = radius;
    }

    static void start(World world, long pos, int size, boolean extended, @Nullable UUID igniter) {
        int range = extended ? BlastWave.extendedReach(size) : size + RIM;
        var event = new Event(pos, size, range, extended, new HashSet<>(), new RefineryTaint(igniter, pos, extended ? range : size));
        var core = new FissionFront(event, pos, extended ? size + CORE : size, 0, null, false, false);
        core.shock(world);
        if (extended) BlastWave.enqueue(world, core);
        else BlastWave.start(world, pos, size, BlastWave::allowed, event.refineries);
    }

    long center() { return center; }
    RefineryTaint refineries() { return event.refineries; }
    int radius() { return radius; }
    boolean travelling() { return travel != 0; }
    boolean scatter() { return scatter; }

    boolean inRange(int x, int y, int z) {
        return inRange(event.origin, event.reach, x, y, z);
    }

    static boolean inRange(long origin, int reach, int x, int y, int z) {
        int dx = x - BlockPos.x(origin), dy = y - BlockPos.y(origin), dz = z - BlockPos.z(origin);
        return dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    void advance(World world) {
        if (scatter) return;
        if (lane != null) {
            boolean slow = weakened || absorbed > 3.0 * radius * radius * radius;
            int next = radius - (slow ? 2 : 1);
            // The last front throws hot debris ahead. Keep this final pass inside the warned distance.
            if (next < 2) branch(world, lane, Math.min(3 * radius, event.reach - travel), slow, true);
            else branch(world, lane, next, slow, false);
            return;
        }
        int count = 3 + event.size / 2;
        double spacing = Math.TAU / count;
        var random = ThreadLocalRandom.current();
        int variation = event.size / 2;
        for (int i = 0; i < count; i++) {
            var direction = i == 0 ? new Lane(0, 0, 0)
                : new Lane(spacing * (i + random.nextDouble(-.22, .22)), random.nextInt(-variation, variation + 1),
                    random.nextDouble(-.075, .075));
            branch(world, direction, event.size - 1, false, false);
        }
    }

    private void branch(World world, Lane direction, int next, boolean slow, boolean tail) {
        if (next < 1) return;
        // Stop at the edge of loaded land or a claim. Do not skip across a protected strip.
        double dx = Math.cos(direction.heading), dz = Math.sin(direction.heading);
        int ox = BlockPos.x(event.origin), oy = BlockPos.y(event.origin), oz = BlockPos.z(event.origin);
        if (!travelling() && direction.lift != 0) {
            int step = Integer.signum(direction.lift);
            for (int i = step; i != direction.lift + step; i += step) if (!open(world, ox, oy + i, oz)) return;
        }
        long pos = center;
        for (int distance = travel + 1; distance <= travel + next; distance++) {
            int x = ox + (int) Math.round(distance * dx), z = oz + (int) Math.round(distance * dz);
            int y = oy + direction.lift + (int) Math.round(distance * direction.slope);
            if (!inRange(x, y, z)) break;
            if (!open(world, x, y, z)) return;
            pos = BlockPos.pack(x, y, z);
        }
        BlastWave.enqueue(world, new FissionFront(event, pos, next, travel + next, direction, slow, tail));
    }

    private static boolean open(World world, int x, int y, int z) {
        if (y < 1 || y >= ChunkUtil.HEIGHT) return false;
        var block = Blocks.type(world, x, y, z);
        return block != null && !block.isUnknown() && BlastWave.permits(world, x, y, z, block, null, Kind.BREAK, "");
    }

    /** A wave may reach the same actor from several directions. Charge one hit to the entire event. */
    void shock(World world) {
        int range = radius + RIM;
        var origin = new Vector3d(BlockPos.x(center) + .5, BlockPos.y(center) + .5, BlockPos.z(center) + .5);
        var store = world.getEntityStore().getStore();
        for (var ref : Creatures.touching(world, new Vector3d(origin).sub(range, range, range),
                new Vector3d(origin).add(range, range, range))) {
            if (!ref.isValid() || event.hit.contains(ref) || store.getComponent(ref, PendingTeleport.getComponentType()) != null
                    || store.getComponent(ref, Teleport.getComponentType()) != null) continue;
            var player = store.getComponent(ref, Player.getComponentType());
            if (player != null && (!world.getWorldConfig().isPvpEnabled() || player.hasSpawnProtection())) continue;
            var body = store.getComponent(ref, TransformComponent.getComponentType());
            if (body == null) continue;
            var at = body.getPosition();
            double distance = at.distance(origin);
            if (!(distance < range)) continue;
            int x = (int) Math.floor(at.x), y = (int) Math.floor(at.y), z = (int) Math.floor(at.z);
            var block = Blocks.type(world, x, y, z);
            if (block == null || !inRange(x, y, z) || !BlastWave.permits(world, x, y, z, block, null, Kind.ATTACK, "")) continue;
            event.hit.add(ref);
            double hit = radius * 8 * (1 - distance / range);
            if (event.extended && distance < radius) {
                double fraction = distance / radius;
                hit = Math.max(hit, Math.min(1024, radius * radius / Math.max(.05, fraction * fraction)));
            }
            Creatures.hurt(world, ref, "Explosion", (float) hit);
        }
    }

    /** True means the blast must leave this cell alone or has handled it without dropping an item. */
    boolean intercept(World world, int x, int y, int z, BlockType block, int distance2) {
        int edge = radius * radius;
        if (scatter || distance2 > edge || distance2 > edge * .7 && ThreadLocalRandom.current().nextDouble() < distance2 / (double) edge - .7) {
            scorch(world, x, y, z, block);
            return true;
        }
        double strength = BlockBreaking.hardness(block);
        if (strength > (travelling() ? radius * 3 : 200) && hardHits-- <= 0) return true;
        absorbed += strength;
        if (block.getBlockEntity() == null) return false;
        var device = FissionPlants.charge(world, x, y, z);
        if (device == null) return false;
        if (device.fuse() == 0 && BlastWave.permits(world, x, y, z, block, null, Kind.USE, "")
                && FissionPlants.charge(world, x, y, z) == device) {
            device.arm();
            BlockEntities.markChanged(world, x, y, z);
        }
        return true;
    }

    private void scorch(World world, int x, int y, int z, BlockType block) {
        if (block.getBlockEntity() != null || block.getBench() != null) return;
        String product = scorched(block.getId());
        if (product == null || !singleCell(product) || BlockModule.getBlockEntity(world, x, y, z) != null
                || Blocks.spaces(world, x, y, z).length != 1 || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || !BlastWave.permits(world, x, y, z, block, null, Kind.PLACE, product)
                || Blocks.type(world, x, y, z) != block) return;
        if (!Blocks.place(world, x, y, z, product, Direction.UP) || product.equals("air")
                || !inRange(x, y + 1, z) || --untilFire > 0) return;
        untilFire = fireInterval();
        FissionFlames.ignite(world, x, y + 1, z, product, event.origin, event.reach);
    }

    private static boolean singleCell(String product) {
        if (product.equals("air")) return true;
        var next = BlockType.getAssetMap().getAsset(product);
        if (next == null || next.isUnknown() || next.getBlockEntity() != null || next.getBench() != null) return false;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(next.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

    // A random interval averaging 33 eligible cells keeps scattered fires sparse and caps long dry streaks.
    private static int fireInterval() { return ThreadLocalRandom.current().nextInt(1, 66); }

    static boolean foliage(String id) {
        return id.startsWith("Plant_Leaves_") || id.startsWith("Plant_Sapling_") || id.startsWith("Plant_Grass_");
    }

    @Nullable
    private String scorched(String id) {
        var random = ThreadLocalRandom.current();
        if (id.startsWith("Wood_") && id.endsWith("_Trunk")) return random.nextInt(5) == 0 ? "Rock_Magma_Cooled" : "Rock_Basalt";
        if (foliage(id)) {
            if (!scatter || random.nextDouble() < .4) return "air";
            return id.startsWith("Plant_Leaves_") ? "Wood_Burnt_Roots" : "Plant_Bush_Dead";
        }
        return switch (id) {
            case "Soil_Grass", "Soil_Grass_Dry", "Soil_Grass_Burnt", "Soil_Grass_Wet" ->
                scatter ? "Soil_Dirt" : random.nextBoolean() ? "Soil_Dirt_Burnt" : "Rock_Volcanic";
            case "Soil_Dirt" -> "Soil_Dirt_Burnt";
            case "Rock_Stone", "Rock_Slate", "Rock_Shale", "Rock_Limestone", "Rock_Granite" ->
                scatter && random.nextBoolean() ? "Rock_Volcanic" : "Rock_Magma_Cooled";
            case "Soil_Sand", "Soil_Sand_Red", "Soil_Sand_Ashen", "Rock_Sandstone", "Rock_Sandstone_Red" ->
                BlockType.getAssetMap().getAsset("Kinetic_Clear_Glass") == null
                ? "Glass_Test_White" : "Kinetic_Clear_Glass";
            default -> null;
        };
    }
}
