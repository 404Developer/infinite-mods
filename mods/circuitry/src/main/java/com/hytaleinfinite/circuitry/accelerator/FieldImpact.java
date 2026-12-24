package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.machine.WorkBlocks;
import com.hytaleinfinite.circuitry.mining.BeamMaterials;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Permission and distance checks for escaped particles and collision radiation. */
public final class FieldImpact {
    private FieldImpact() {}

    @Nullable
    public static Ref<EntityStore> actor(World world, @Nullable UUID player) {
        if (player == null) return null;
        for (var candidate : world.getPlayerRefs()) {
            if (player.equals(candidate.getUuid())) return ChargeStations.live(world, candidate);
        }
        return null;
    }

    public static boolean permitted(World world, long origin, long pos, UUID owner, Kind kind, String action, String product) {
        if (!MachinePermissions.registered()) return true;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var target = Blocks.type(world, x, y, z);
        if (target == null) return false;
        int dx = x - BlockPos.x(origin), dy = y - BlockPos.y(origin), dz = z - BlockPos.z(origin);
        var face = Math.abs(dy) >= Math.max(Math.abs(dx), Math.abs(dz)) ? (dy > 0 ? Direction.UP : Direction.DOWN)
            : Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST)
            : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        return MachinePermissions.check(new MachinePermissions.Contact(world, owner, x, y, z, face, kind,
            action, target, new ItemStack(action), product)) != MachinePermissions.Decision.DENY;
    }

    /** Opening up a destructive control is a real use, including redirects and late claim changes. */
    public static boolean use(World world, long pos, UUID owner, String action, String product) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        var player = actor(world, owner);
        if (player == null || type == null || !permitted(world, pos, pos, owner, Kind.USE, action, product)) return false;
        return MachineActor.use(world, player, pos, InteractionType.Use, null)
            && player.equals(actor(world, owner)) && Blocks.type(world, x, y, z) == type
            && permitted(world, pos, pos, owner, Kind.USE, action, product);
    }

    /** Velocity is integral. Round the health cost up only after the native damage filter accepts the hit. */
    static int hit(World world, long source, long cell, UUID owner, Ref<EntityStore> player,
                   Ref<EntityStore> victim, int speed, BooleanSupplier current) {
        if (!victim.isValid() || victim.equals(player) || victim.getStore() != player.getStore()
                || !player.equals(actor(world, owner))) return 0;
        var store = victim.getStore();
        boolean pvp = store.getComponent(victim, Player.getComponentType()) != null;
        if (pvp && !world.getWorldConfig().isPvpEnabled()) return 0;
        var body = store.getComponent(victim, TransformComponent.getComponentType());
        if (body == null || !body.getPosition().isFinite()) return 0;
        var feet = new Vector3d(body.getPosition());
        long bottom = BlockPos.pack((int) Math.floor(feet.x), (int) Math.floor(feet.y), (int) Math.floor(feet.z));
        if (!permitted(world, source, cell, owner, Kind.ATTACK, Accelerators.ID, "")
                || cell != bottom && !permitted(world, source, bottom, owner, Kind.ATTACK, Accelerators.ID, "")
                || !current.getAsBoolean() || !victim.isValid() || !player.equals(actor(world, owner))
                || pvp && !world.getWorldConfig().isPvpEnabled()
                || body != store.getComponent(victim, TransformComponent.getComponentType())
                || !feet.equals(body.getPosition())) return 0;
        var stats = store.getComponent(victim, EntityStatMap.getComponentType());
        var hp = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        if (hp == null || !Float.isFinite(hp.get()) || hp.get() <= 0) return 0;
        int cost = Math.min(speed, (int) Math.ceil(hp.get()));
        return Creatures.hurt(world, victim, "Physical", speed, player) ? cost : 0;
    }

    @Nullable
    static BlockSection safe(World world, long pos, BlockType block) {
        if (!WorkBlocks.ordinary(block) || !EquipmentWork.plain(world, pos, block)
                || EquipmentWork.supportsNeighbour(world, pos, block) || Assemblies.parts(world, pos).length != 0) return null;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var ref = Blocks.sectionRef(world, x, y, z);
        if (ref == null) return null;
        var data = ref.getStore().getComponent(ref, BlockComponentSection.getComponentType());
        if (data != null && data.hasBlockComponents(ChunkUtil.indexBlock(x, y, z))) return null;
        return ref.getStore().getComponent(ref, BlockSection.getComponentType());
    }

    static boolean allowed(World world, long source, long pos, @Nullable UUID owner, BlockType material,
                           String action, BooleanSupplier current) {
        var player = actor(world, owner);
        if (player == null || !current.getAsBoolean()) return false;
        var cells = safe(world, pos, material);
        if (cells == null) return false;
        short revision = cells.getLocalChangeCounter();
        return permitted(world, source, pos, owner, Kind.BREAK, action, "")
            && player.equals(actor(world, owner)) && current.getAsBoolean() && cells.getLocalChangeCounter() == revision
            && breakEvent(world, player, pos, material, action)
            && permitted(world, source, pos, owner, Kind.BREAK, action, "")
            && player.equals(actor(world, owner)) && current.getAsBoolean() && cells.getLocalChangeCounter() == revision
            && safe(world, pos, material) == cells;
    }

    /** The temporary owner identity is only for native protection events. A present player's
     * failed live check must never fall through to a second, unattended attempt. */
    static boolean remotePull(World world, long source, long pos, UUID owner, BlockType material, BooleanSupplier current) {
        var cells = safe(world, pos, material);
        if (cells == null || owner == null) return false;
        short revision = cells.getLocalChangeCounter();
        String action = Accelerators.RIFT;
        BooleanSupplier eligible = () -> permitted(world, source, source, owner, Kind.USE, action, "Unattended pull")
            && permitted(world, source, pos, owner, Kind.BREAK, action, "")
            && current.getAsBoolean() && cells.getLocalChangeCounter() == revision && safe(world, pos, material) == cells;
        if (!eligible.getAsBoolean() || present(world, owner)) return false;
        boolean granted = MachineActor.consult(world, owner, "Black hole", identity -> {
            var ref = identity.getReference();
            return ref != null && MachineActor.use(world, ref, source, InteractionType.Use, new ItemStack(action))
                && eligible.getAsBoolean() && ref.isValid() && identity.getReference() == ref
                && breakEvent(world, ref, pos, material, action) && ref.isValid() && identity.getReference() == ref
                && ref.getStore().getComponent(ref, PlayerRef.getComponentType()) == identity;
        });
        return granted && eligible.getAsBoolean() && !present(world, owner);
    }

    private static boolean present(World world, UUID owner) {
        for (var player : world.getPlayerRefs()) if (owner.equals(player.getUuid())) return true;
        return false;
    }

    private static boolean breakEvent(World world, Ref<EntityStore> player, long pos, BlockType material, String action) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var tool = new ItemStack(action);
        var event = new BreakBlockEvent(world.getChunkStore(), tool, new Vector3i(x, y, z), material);
        BlockBreaks.consult(player, event);
        return !event.isCancelled() && event.getChunkGrid() == world.getChunkStore() && event.getBlockType() == material
            && new Vector3i(x, y, z).equals(event.getTargetBlock()) && tool.equals(event.getItemInHand());
    }

    static int strike(World world, long source, long pos, BlockType block, @Nullable UUID owner, int speed,
                      String action, BooleanSupplier current) {
        float hardness = BlockBreaking.hardness(block);
        if (hardness < 0 || speed <= hardness || !allowed(world, source, pos, owner, block, action, current)) return speed;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return BlockBreaking.shatter(world, x, y, z) && Blocks.type(world, x, y, z) != block
            ? Math.max(1, (int) Math.ceil(hardness)) : speed;
    }

    static Vector3d centre(long pos) {
        return new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
    }

    static void effect(World world, long pos) {
        if (!world.getPlayerRefs().isEmpty()) {
            ParticleUtil.spawnParticleEffect("Circuitry_Field_Impact", centre(pos), world.getEntityStore().getStore());
        }
    }

    /** Six axial rays make a simple collector cage useful. Spread the remainder over a spherical spiral. */
    static void radiate(World world, long pos, long impact) {
        effect(world, pos);
        int count = 1 + (int) (Math.sqrt(impact) / 2);
        int range = Math.max(1, count / 3);
        long energy = (long) Math.min(Integer.MAX_VALUE, 10d * impact * impact) / count;
        int i = 0;
        for (var direction : Direction.ALL) {
            if (i >= count) return;
            cast(world, pos, direction.dx, direction.dy, direction.dz, range, energy);
            i++;
        }
        double step = Math.PI * (3 - Math.sqrt(5));
        for (int k = 0; k < count - i; k++) {
            double height = (2 * k + 1d) / (count - i) - 1;
            double radius = Math.sqrt(1 - height * height);
            cast(world, pos, radius * Math.cos(step * k), height, radius * Math.sin(step * k), range, energy);
        }
    }

    static boolean cast(World world, long pos, double dx, double dy, double dz, int range, long energy) {
        long last = pos;
        for (double d = .55; d <= range + .001; d += .3) {
            long at = BlockPos.offset(pos, (int) Math.round(d * dx), (int) Math.round(d * dy), (int) Math.round(d * dz));
            if (at == last) continue;
            last = at;
            var type = Blocks.type(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
            if (type == null) break;
            if (type == BlockType.EMPTY || BeamMaterials.passes(type)) continue;
            var id = Accelerators.idAt(world, at);
            if (Accelerators.track(id) || Accelerators.MOTOR.equals(id)) continue;
            if (Accelerators.ABSORBER.equals(id)) {
                var absorber = Accelerators.power(world, at);
                if (absorber != null && absorber.catchRay(world, at, energy)) return true;
            }
            break;
        }
        return false;
    }
}
