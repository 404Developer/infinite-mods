package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;

import static com.hytaleinfinite.circuitry.transmission.Transmission.*;

/** Validate the same installed endpoints after the last claim callback. A world edit may
 * precede the next assembly or signal sample. Section counters cover that interval too. */
final class DroneGuard {
    private final World world;
    private final long pos;
    private final DroneStation pad;
    private final Links links;
    private final List<DroneExchange.Peer> peers;
    private final long active, ticket;
    private final int channel;
    private final boolean direct;
    private final String filter;
    private final Map<BlockSection, Short> sections = new IdentityHashMap<>();

    private DroneGuard(World world, long pos, DroneStation pad) {
        this.world = world;
        this.pos = pos;
        this.pad = pad;
        links = pad.links.copy();
        peers = List.copyOf(pad.remotes);
        active = pad.active;
        ticket = pad.ticket;
        channel = pad.address();
        direct = pad.direct();
        filter = pad.filter();
        watchInputs(pos);
        for (long part : Assemblies.parts(world, pos)) watch(part);
        if (pad.fittings != null) for (long mount : pad.fittings.mountPositions()) watchInputs(mount);
    }

    private void watchInputs(long origin) {
        watch(origin);
        for (var side : Direction.ALL) watch(BlockPos.offset(origin, side));
    }

    private void watch(long cell) {
        var section = Blocks.section(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
        if (section != null) sections.putIfAbsent(section, section.getLocalChangeCounter());
    }

    private boolean current() {
        if (pad.interrupted || !world.isAlive() || station(world, pos) != pad || !ready(world, pos)
                || !pad.stowed() || paused(world, pos, pad) || pad.active != active || pad.ticket != ticket
                || pad.address() != channel || pad.direct() != direct || !filter.equals(pad.filter())
                || !links.matches(pad.links) || !peers.equals(pad.remotes)
                || pad.fittings == null || !pad.fittings.sameStation(world, pos)) return false;
        for (var entry : sections.entrySet()) {
            if (entry.getKey().getLocalChangeCounter() != entry.getValue()) return false;
        }
        return true;
    }

    private boolean finish() {
        if (current()) return true;
        pad.interrupted = true;
        // Withdraw this tick's previous offer. A detached component must not publish
        // another snapshot or operate on behalf of a replacement at its coordinates.
        DroneExchange.close(world, pos, pad, false);
        if (world.isAlive() && station(world, pos) == pad) changed(world, pos);
        return false;
    }

    /** Native use and policy handlers may try to operate the same control recursively. */
    static boolean edit(DroneStation pad, BooleanSupplier check) {
        if (pad.checking || pad.interrupted) return false;
        pad.checking = true;
        try {
            return check.getAsBoolean();
        } finally {
            pad.checking = false;
        }
    }

    static boolean permitted(World world, long pos, DroneStation pad, UUID actor) {
        return permitted(world, pos, pos, pad, actor, 0, null);
    }

    static boolean permitted(World world, long hit, long pos, DroneStation pad, UUID actor,
                             long to, @Nullable DroneStation other) {
        if (pad.checking || pad.interrupted || other != null && (other.checking || other.interrupted)) return false;
        if (!MachinePermissions.registered()) return true;
        var first = new DroneGuard(world, pos, pad);
        var second = other == null ? null : new DroneGuard(world, to, other);
        pad.checking = true;
        if (other != null) other.checking = true;
        boolean allowed;
        try {
            allowed = LinkMarks.permitted(world, hit, pos, actor, STATION)
                && (other == null || LinkMarks.permitted(world, to, to, actor, STATION));
        } finally {
            pad.checking = false;
            if (other != null) other.checking = false;
        }
        boolean current = first.finish();
        if (second != null) current &= second.finish();
        return current && allowed;
    }
}
