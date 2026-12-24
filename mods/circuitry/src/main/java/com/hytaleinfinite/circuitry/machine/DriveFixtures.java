package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.VariantRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticShape;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Disconnected rotary parts. The network may lag a world edit until the next tick, so both
 * the solver and the physical neighbours must agree that a drive stands alone. */
final class DriveFixtures {
    static final String CREATIVE_MOTOR = "Kinetic_Creative_Motor";

    private DriveFixtures() {}

    static boolean candidate(String id) { return KineticBlock.stock(id) != null; }

    /** The other endpoint of a bond may be a perfectly ordinary block. */
    static boolean attached(World world, long pos, BlockType neighbour) {
        var site = KineticBlock.stock(Blocks.withoutState(neighbour).getId());
        return site != null && !site.clear(world, pos);
    }

    static boolean suspended(String id) {
        return KineticBlock.stock(id) instanceof KineticBlock.StockMachine machine && machine.suspended();
    }

    static boolean angled(BlockType raw) {
        var block = Blocks.withoutState(raw);
        if (block == null || !(KineticBlock.stock(block.getId()) instanceof KineticBlock.StockMachine)) return false;
        var part = KineticBlock.of(block);
        return part != null && !part.wide() && (part.alignToShaft() || block.getVariantRotation() == VariantRotation.Pipe
            || block.getVariantRotation() == VariantRotation.DoublePipe);
    }

    static boolean supported(BlockType raw, BlockType block) {
        var site = KineticBlock.stock(block.getId());
        // Never infer a safe setting from a state prefix. Stopped drives can keep their
        // last animation direction, and a machine may have its own specific idle pose.
        String state = raw.getCurrentInteractionState();
        if (raw.isState() && !KineticAnimation.REVERSE_STATE.equals(state)
                && !(site instanceof KineticBlock.StockMachine device && state != null && device.idleState(state))) return false;
        var part = KineticBlock.of(block);
        // A sail template can be carried. Only the stock provider can admit a loose panel.
        // Actual motion and the loaded neighbours are rechecked in mount().
        if (part == null || part.carried() && (raw.isState() || !(site instanceof KineticBlock.StockMachine))
                || part.isSource() && !CREATIVE_MOTOR.equals(block.getId())
                || !part.links().isEmpty() || part.sweepRadius() > 1
                || block.getMaterial() != BlockMaterial.Solid || block.getBlockEntity() == null
                || Assembly.of(block) != null || AssemblyPart.of(block) != null
                || !FieldWork.single(block) || !HarvestLoot.specimen(block)) return false;
        if (site instanceof KineticBlock.StockMachine device) return device.supports(block);
        return !part.overhead() && part.axis() == Direction.UP && block.getBlockEntity().getArchetype().count() == 1
            && BlockMotion.registered(block.getId()) && BlockMotion.fitting(block.getId()) == null;
    }

    @Nullable
    static FieldMount mount(World world, Cell at, BlockType block, @Nullable FieldMount mount) {
        if (mount == null) return null;
        var site = KineticBlock.stock(block.getId());
        var drive = KineticBlock.of(block);
        var networks = KineticNetworks.of(world);
        if (site == null || drive == null || !site.clear(world, at.pos())
                || networks.isCarried(at.x(), at.y(), at.z()) || networks.carrying(at.x(), at.y(), at.z()) != null
                || KineticPlacement.isInWheel(world, new Vector3i(at.x(), at.y(), at.z()))) return null;
        for (var support : mount.supports()) {
            if (!site.clear(world, support.pos())) return null;
            if (support.block() == BlockType.EMPTY && (networks.isSwept(support.x(), support.y(), support.z())
                    || networks.isCarried(support.x(), support.y(), support.z())
                    || KineticPlacement.isInWheel(world, new Vector3i(support.x(), support.y(), support.z())))) return null;
        }
        boolean placing = at.block() == BlockType.EMPTY;
        if (placing && networks.node(at.x(), at.y(), at.z()) != null) return null;
        var contacts = new ArrayList<>(mount.supports());
        // A diagonal neighbour can mesh without either gear being visible to the face scan.
        // A wide rim also needs an empty, approved ring around its vertical shaft.
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 1; dy++) {
            if (dx == 0 && dz == 0 && dy == 0) continue;
            long next = BlockPos.offset(at.pos(), dx, dy, dz);
            var other = FieldWork.block(world, next);
            if (other == null || other.isUnknown() || KineticBlock.of(other) != null) return null;
            if (dy != 0 || !drive.wide()) continue;
            var rim = Cell.read(world, next, other);
            if (other != BlockType.EMPTY || rim.fluid() != null || !FieldFixtures.noData(world, rim.x(), rim.y(), rim.z())
                    || !BlockMotion.clear(world, next) || !site.clear(world, next)
                    || networks.isSwept(rim.x(), rim.y(), rim.z()) || networks.isCarried(rim.x(), rim.y(), rim.z())
                    || placing && KineticPlacement.isInWheel(world, new Vector3i(rim.x(), rim.y(), rim.z()))) return null;
            contacts.add(rim);
        }
        var turn = mount.turn();
        if (site instanceof KineticBlock.StockMachine device) {
            if (placing && angled(block) && drive.axis() == Direction.UP
                    && (drive.carried() || drive.shape() == KineticShape.BACK || drive.shape() == KineticShape.FACE)) {
                turn = RotationTuple.get(Blocks.rotationFacing(mount.front()));
            }
            if (!FieldMount.valid(world, at.pos(), block, turn)) return null;
            if (placing) {
                var planned = KineticPlacement.decide(world, block, new Vector3i(at.x(), at.y(), at.z()), turn, null, null, true);
                if (planned.refusal() != null || planned.target() != null
                        || planned.rotation() != null && !planned.rotation().equals(turn)) return null;
            }
            // A wide water wheel samples the twelve flows outside its physical rim.
            if (drive.wide()) for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                if ((Math.abs(dx) == 2) == (Math.abs(dz) == 2)) continue;
                long p = BlockPos.offset(at.pos(), dx, 0, dz);
                if (FieldWork.block(world, p) != BlockType.EMPTY) return null;
                var edge = Cell.read(world, p, BlockType.EMPTY);
                if (edge.fluid() != null || !FieldFixtures.noData(world, edge.x(), edge.y(), edge.z())
                        || !BlockMotion.clear(world, p) || !site.clear(world, p) || networks.isSwept(edge.x(), edge.y(), edge.z())
                        || networks.isCarried(edge.x(), edge.y(), edge.z())) return null;
                contacts.add(edge);
            }
            if (device.pairsAcrossGap()) for (var side : Direction.ALL) {
                var other = FieldWork.block(world, BlockPos.offset(BlockPos.offset(at.pos(), side), side));
                if (other == null || other.isUnknown() || block == Blocks.withoutState(other)) return null;
            }
            if (device.collectsDrops()) {
                // Some idle machines collect loose items without a motor. Include the
                // intake in both the claim and final recheck and keep overhead tools clear.
                long above = BlockPos.offset(at.pos(), Direction.UP);
                var intake = Cell.read(world, above, FieldWork.block(world, above));
                var work = FieldWork.block(world, BlockPos.offset(above, Direction.UP));
                if (intake.block() != BlockType.EMPTY || intake.fluid() != null || work == null || work.isUnknown()
                        || KineticBlock.of(work) != null || !site.clear(world, above)
                        || !FieldFixtures.noData(world, intake.x(), intake.y(), intake.z()) || !BlockMotion.clear(world, above)
                        || !DroppedItems.within(world, new Vector3d(at.x(), at.y() + .5, at.z()),
                            new Vector3d(at.x() + 1, at.y() + 1.3, at.z() + 1)).isEmpty()) return null;
                contacts.add(intake);
            }
        }
        return new FieldMount(mount.front(), turn, List.copyOf(contacts));
    }

    /** Bind the actual installer without granting permission to break unattended on a future drive fault. */
    static void bind(World world, Cell at, String id, @Nullable UUID owner) {
        var part = BlockEntities.get(KineticBlock.getComponentType(), world, at.x(), at.y(), at.z());
        if (owner != null && part != null && part.builder() == null
                && FieldWork.block(world, at.pos()) == BlockType.getAssetMap().getAsset(id)) {
            part.installed(owner, null);
            if (KineticBlock.stock(id) instanceof KineticBlock.StockMachine device) device.installed(world, at.pos(), owner);
            BlockEntities.markChanged(world, at.x(), at.y(), at.z());
        }
    }

    static boolean idle(World world, Cell at, Ref<ChunkStore> ref, @Nullable UUID builder) {
        var node = KineticNetworks.of(world).node(at.x(), at.y(), at.z());
        if (builder == null || node == null || node.network().size() != 1
                || node.network().blocks().getLong(0) != at.pos()) return false;
        var part = ref.getStore().getComponent(ref, KineticBlock.getComponentType());
        var base = Blocks.withoutState(at.block());
        var model = KineticBlock.of(base);
        // MachineFixtures has already checked the native stamp when present. A generated
        // or stripped drive with neither stamp cannot be attributed to the machine owner.
        if (part == null || model == null || part.builder() == null && at.placement() == null
                || part.builder() != null && !builder.equals(part.builder())) return false;
        if (CREATIVE_MOTOR.equals(base.getId())) {
            // A factory motor spins even by itself. Only an unloaded shaft at its original
            // speed is recoverable. RotaryStock also checks the actual saved speed and torque.
            if (!MachineFixtures.creative(world, builder) || node.network().status() != KineticNetworks.Status.RUNNING
                    || node.speed() != model.speed() || node.network().stress() != 0) return false;
        } else if (node.isTurning() || node.network().status() != KineticNetworks.Status.IDLE) return false;
        var expected = (KineticBlock) model.clone();
        if (part.builder() != null) {
            String site = world.getWorldConfig().getUuid() + "/" + at.pos() + "/" + base.getId() + "/" + at.rotation().index();
            expected.installed(builder, part.approved(site) ? site : null);
        }
        if (!KineticBlock.CODEC.encode(expected, new ExtraInfo()).equals(KineticBlock.CODEC.encode(part, new ExtraInfo()))) return false;
        return !(KineticBlock.stock(base.getId()) instanceof KineticBlock.StockMachine device)
            || device.pristine(world, at.pos(), builder);
    }
}
