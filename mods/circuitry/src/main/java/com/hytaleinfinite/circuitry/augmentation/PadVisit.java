package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.accelerator.RiftTransit;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** One hands-free visit per approach. The pad never moves the wearer or starts a fitting. */
final class PadVisit {
    private static final WorldCache<Map<UUID, PadVisit>> VISITORS = new WorldCache<>();
    private static final double HEIGHT = .3125; // top of the assembled controller hitbox
    private static final double RADIUS_SQUARED = .45 * .45;

    private final Vector3d previous = new Vector3d();
    private long seen = Long.MIN_VALUE;
    private long rearm;
    private Lab candidate;
    private int still;

    private PadVisit() {}

    /** The tracker already sorts the loaded stations. Only a player directly over one needs a block read. */
    static void tick(World world, long[] stations) {
        if (stations.length == 0 || world.getPlayerRefs().isEmpty()) {
            VISITORS.remove(world);
            return;
        }
        var visits = VISITORS.computeIfAbsent(world, w -> new HashMap<>());
        long now = world.getTick();
        for (var visitor : world.getPlayerRefs()) {
            var ref = ChargeStations.live(world, visitor);
            if (ref == null) continue;
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (body == null || body.isSectionLoadPending() || !body.getPosition().isFinite()) continue;
            visits.computeIfAbsent(visitor.getUuid(), k -> new PadVisit())
                .observe(world, stations, visitor, ref, body.getPosition(), now);
        }
        visits.values().removeIf(visit -> visit.seen != now);
    }

    private void observe(World world, long[] stations, PlayerRef visitor, Ref<EntityStore> ref, Vector3d feet, long now) {
        int x = (int) Math.floor(feet.x), y = (int) Math.floor(feet.y), z = (int) Math.floor(feet.z);
        long pos = BlockPos.pack(x, y, z);
        double distance = previous.distanceSquared(feet);
        boolean approach = seen == now - 1 && now >= rearm && distance <= 1.5 * 1.5
            && !centered(previous, x, y, z);
        previous.set(feet);
        seen = now;
        if (!centered(feet, x, y, z) || Arrays.binarySearch(stations, pos) < 0) {
            candidate = null;
            return;
        }
        // A denied, crouching or already occupied visit is spent too. No retries under a stationary player.
        rearm = now + Math.max(1, (world.getTps() * 3 + 3) / 4) + 1;
        if (!approach && candidate == null) return;
        var lab = Augmentations.at(world, x, y, z);
        if (!ready(world, ref, pos, lab)) {
            candidate = null;
            return;
        }
        if (approach) {
            candidate = lab;
            still = 0;
            return;
        }
        if (lab != candidate) {
            candidate = null;
            return;
        }
        // A brief pause distinguishes stepping into the rig from running through it.
        still = distance > .02 * .02 ? 0 : still + 1;
        if (still < Math.max(2, (world.getTps() + 7) / 8)) return;
        candidate = null;
        var type = Blocks.type(world, x, y, z);
        var contact = new MachinePermissions.Contact(world, visitor.getUuid(), x, y, z, Direction.DOWN,
            MachinePermissions.Kind.USE, Augmentations.AUGMENTATION, type, ItemStack.EMPTY, "");
        if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY
                || !MachineActor.use(world, ref, pos, InteractionType.Use, ItemStack.EMPTY)
                || ChargeStations.live(world, visitor) != ref || Augmentations.at(world, x, y, z) != lab
                || !ready(world, ref, pos, lab) || MachinePermissions.check(contact) == MachinePermissions.Decision.DENY) return;
        BlockScreen.open(Augmentations.AUGMENTATION, ref, ref.getStore(), world, new Vector3i(x, y, z));
    }

    private static boolean centered(Vector3d feet, int x, int y, int z) {
        double dx = feet.x - x - .5, dz = feet.z - z - .5;
        return Math.abs(feet.y - y - HEIGHT) < .08 && dx * dx + dz * dz < RADIUS_SQUARED;
    }

    private static boolean ready(World world, Ref<EntityStore> ref, long pos, Lab lab) {
        if (lab == null || lab.research() || lab.busy() || !RiftTransit.available(ref)) return false;
        var store = ref.getStore();
        var states = Pushing.states(store, ref);
        if (states == null || !states.onGround || states.flying || states.crouching
                || store.getComponent(ref, Player.getComponentType()).getPageManager().getActiveServersidePage() != null) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        return block != null && Augmentations.AUGMENTATION.equals(block.getId())
            && centered(store.getComponent(ref, TransformComponent.getComponentType()).getPosition(), x, y, z)
            && Assemblies.isReady(world, x, y, z) && Assemblies.quality(world, pos) > 0
            && SignalInputs.level(world, x, y, z) == 0;
    }
}
