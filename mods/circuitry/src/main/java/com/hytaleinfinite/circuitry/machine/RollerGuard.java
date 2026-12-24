package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** A saved authorization applies only to this Pulverizer at the site its builder approved. */
public final class RollerGuard {
    static final String ID = "Circuitry_Pulverizer";
    static final BuilderCodec<RollerGuard> CODEC = BuilderCodec.builder(RollerGuard.class, RollerGuard::new)
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (g, v) -> g.owner = v, g -> g.owner).add()
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (g, v) -> g.worldId = v, g -> g.worldId).add()
        .append(new KeyedCodec<>("Base", Codec.LONG), (g, v) -> g.base = v, g -> g.base).add()
        .build();

    private UUID owner, worldId;
    private long base = Long.MIN_VALUE;
    private final MachineContact hazard = new MachineContact(MachineContact.Area.ROLLERS);

    private RollerGuard() {}
    private RollerGuard(UUID owner, UUID worldId, long base) {
        this.owner = owner;
        this.worldId = worldId;
        this.base = base;
    }

    RollerGuard copy() { return new RollerGuard(owner, worldId, base); }

    private boolean matches(World world, long pos, PoweredMachine machine) {
        return machine.rollers == this && machine.pulverizer() && base == pos && owner != null
            && owner.equals(machine.builder) && worldId != null && worldId.equals(world.getWorldConfig().getUuid());
    }

    static boolean exposed(World world, long pos, PoweredMachine machine) {
        return machine.rollers != null && machine.rollers.matches(world, pos, machine);
    }

    private static boolean installed(World world, long pos, PoweredMachine machine) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var host = Blocks.withoutState(Blocks.type(world, x, y, z));
        return host != null && ID.equals(host.getId()) && machine.pulverizer()
            && PoweredMachines.at(world, x, y, z) == machine && Assemblies.isReady(world, x, y, z);
    }

    void tick(World world, long pos, PoweredMachine machine) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!matches(world, pos, machine)) {
            machine.rollers = null;
            BlockEntities.markChanged(world, x, y, z);
            return;
        }
        // A paused job can retain both progress and the Working animation. Demand a real working tick.
        hazard.tick(world, pos, owner, () -> machine.grinding() && matches(world, pos, machine)
            && installed(world, pos, machine) && !machine.gated() && SignalInputs.level(world, x, y, z) == 0);
    }

    /** The warning belongs to one page and one machine. Closing or replacing either cancels it. */
    public static final class Control {
        private PoweredMachine pending;
        private long after, expires;

        public String label(World world, long pos, PoweredMachine machine) {
            if (exposed(world, pos, machine)) return "exposed";
            if (pending == machine && world.getTick() < expires) return "confirm";
            return "guard";
        }

        private static boolean nearby(World world, long pos, PlayerRef user) {
            var actor = ChargeStations.live(world, user);
            if (actor == null) return false;
            var body = actor.getStore().getComponent(actor, TransformComponent.getComponentType());
            return body != null && !body.isSectionLoadPending() && body.getPosition().distanceSquared(
                BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5) <= 64;
        }

        public String click(World world, long pos, PoweredMachine machine, PlayerRef user, BooleanSupplier viewing) {
            var previous = pending;
            pending = null;
            if (!world.isInThread() || !installed(world, pos, machine)) return "denied";
            if (machine.builder == null) return "legacy";
            var builder = user.getUuid();
            var before = machine.rollers;
            boolean exposed = exposed(world, pos, machine);
            if (!builder.equals(machine.builder) || !viewing.getAsBoolean() || !nearby(world, pos, user)
                    || !FieldImpact.use(world, pos, builder, ID, exposed ? "Cover rollers" : "Expose rollers")
                    || !viewing.getAsBoolean() || !nearby(world, pos, user) || !installed(world, pos, machine)
                    || !builder.equals(machine.builder) || before != machine.rollers) return "denied";
            long now = world.getTick();
            if (exposed) {
                machine.rollers = null;
            } else if (previous != machine || now >= expires || now < after) {
                pending = machine;
                if (previous != machine || now >= expires) {
                    after = now + Math.max(2, world.getTps() / 4);
                    expires = now + 5L * world.getTps();
                }
                return "warn";
            } else {
                machine.rollers = new RollerGuard(builder, world.getWorldConfig().getUuid(), pos);
            }
            BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            return exposed ? "closed" : "opened";
        }
    }
}
