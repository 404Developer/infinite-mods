package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;

/** One paid drilling pass uses a single node or the central seam and its two supports.
 * A player-built rig presents the original builder even if the player is absent. */
public final class DrillAccess {
    private DrillAccess() {}

    private record Sample(long position, BlockType type) {
        boolean allowed(World world, @Nullable UUID builder, String product) {
            return MachinePermissions.check(new MachinePermissions.Contact(world, builder, BlockPos.x(position),
                BlockPos.y(position), BlockPos.z(position), Direction.DOWN, MachinePermissions.Kind.USE,
                MiningMachines.DRILL, type, new ItemStack(MiningMachines.DRILL), product)) != MachinePermissions.Decision.DENY;
        }
    }

    private static List<Sample> samples(World world, MiningTargets.Site site) {
        var root = sample(world, site.pos(), site.metal(), site.node());
        if (root == null) return List.of();
        if (site.node()) return List.of(root);
        var result = new ArrayList<Sample>(3);
        result.add(root);
        for (var face : Direction.ALL) {
            var next = sample(world, BlockPos.offset(site.pos(), face), site.metal(), false);
            if (next != null) result.add(next);
            if (result.size() == 3) return result;
        }
        return List.of();
    }

    @Nullable
    private static Sample sample(World world, long pos, String product, boolean node) {
        var block = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return block != null && node == block.getId().startsWith(Deposits.NODE)
            && product.equals(Deposits.candidate(block.getId())) ? new Sample(pos, block) : null;
    }

    /** Opening snapshot for one nearby viewer. A hidden or unloaded column never authorizes drilling. */
    public record Survey(int exposed, boolean partial) {}

    private record Column(MiningTargets.Site site, List<Sample> supports) {
        boolean allowed(World world, UUID viewer) {
            for (var sample : supports) if (!sample.allowed(world, viewer, site.product())) return false;
            return !supports.isEmpty();
        }
    }

    private static boolean present(World world, PlayerRef viewer, MiningMachine drill, long pos, Direction front) {
        var actor = viewer.getReference();
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (actor == null || !actor.isValid() || actor.getStore() != world.getEntityStore().getStore()
                || actor.getStore().getComponent(actor, PlayerRef.getComponentType()) != viewer) return false;
        var transform = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64
            && MiningMachines.at(world, x, y, z) == drill && Assemblies.isReady(world, x, y, z)
            && Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1)) == front;
    }

    /** Check every candidate with the viewer's own permissions. Never borrow the rig builder's claims. */
    @Nullable
    public static Survey survey(World world, PlayerRef viewer, MiningMachine drill, long controller) {
        if (!world.isInThread() || world.getEntityStore().getStore().isProcessing()
                || drill.kind() != MiningMachine.Kind.DRILL) return null;
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        var front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        if (front == null || front.dy != 0 || !present(world, viewer, drill, controller, front)) return null;
        var base = new Sample(controller, Blocks.type(world, x, y, z));
        var actor = viewer.getReference();
        if (base.type() == null || !base.allowed(world, viewer.getUuid(), "")) return null;
        var columns = new ArrayList<Column>(9);
        boolean partial = false;
        for (int index = 0; index < 9; index++) {
            var result = MiningTargets.bore(controller, front, index, p -> Deposits.read(world, p));
            partial |= result.status() == MiningMachine.Status.UNLOADED;
            var site = result.site();
            if (site == null) continue;
            var column = new Column(site, samples(world, site));
            boolean approved = column.allowed(world, viewer.getUuid());
            for (var sample : column.supports()) {
                if (!approved) break;
                approved = MachineActor.use(world, actor, sample.position(), InteractionType.Use, new ItemStack(MiningMachines.DRILL));
            }
            if (approved) columns.add(column);
            else partial = true;
        }
        // The last approval may have closed an earlier bore or replaced a support. Complete every
        // callback before checking the snapshots and sending anything to this viewer.
        if (columns.removeIf(column -> !column.allowed(world, viewer.getUuid()))) partial = true;
        if (!base.allowed(world, viewer.getUuid(), "") || viewer.getReference() != actor
                || !present(world, viewer, drill, controller, front)) return null;
        var eye = TargetUtil.getLook(actor, actor.getStore()).getPosition();
        if (!eye.isFinite()) return null;
        int count = 0;
        for (var column : columns) {
            var site = column.site();
            var current = MiningTargets.bore(controller, front, site.index(), p -> Deposits.read(world, p));
            if (!site.equals(current.site()) || !column.supports().equals(samples(world, site))) {
                partial = true;
                continue;
            }
            int bx = BlockPos.x(site.pos());
            OreOutline.draw(viewer, eye, bx, bx, BlockPos.y(site.pos()), BlockPos.z(site.pos()), 4f);
            count++;
        }
        return new Survey(count, partial);
    }

    static boolean allowed(World world, long controller, Direction front, MiningMachine drill, MiningTargets.Site site) {
        var builder = drill.builder;
        if (builder == null && !MachinePermissions.registered()) return true;
        var contact = samples(world, site);
        if (contact.isEmpty()) return false;
        for (var sample : contact) if (!sample.allowed(world, builder, site.product())) return false;
        if (builder != null) {
            if (!MachineActor.consult(world, builder, "Deep Drill", player -> {
                for (var sample : contact) if (!MachineActor.use(world, player.getReference(), sample.position(),
                        InteractionType.Use, new ItemStack(MiningMachines.DRILL))) return false;
                return true;
            })) return false;
            for (var sample : contact) if (!sample.allowed(world, builder, site.product())) return false;
        }
        int x = BlockPos.x(controller), y = BlockPos.y(controller), z = BlockPos.z(controller);
        return MiningMachines.at(world, x, y, z) == drill && drill.builder == builder
            && Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1)) == front
            && Assemblies.isReady(world, x, y, z) && Assemblies.quality(world, controller) > 0
            && SignalInputs.level(world, x, y, z) == 0 && drill.getAmount() >= drill.nextCharge()
            && contact.equals(samples(world, site))
            && site.equals(MiningTargets.find(world, controller, front, drill, null).site());
    }
}
