package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.spawning.SpawnTestResult;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine.State;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import org.joml.Vector3d;

/** Manual livestock batches only. There is no path from an item or client string to an arbitrary NPC role. */
public final class Habitat {
    public static final List<String> SPECIES = List.of("Chicken", "Rabbit", "Sheep");
    public static final int COST = 12_000;
    public static final int LOCAL_LIMIT = 6;
    private static final Map<World, Long> NEXT = Collections.synchronizedMap(new WeakHashMap<>());

    private Habitat() {}

    public static boolean clear(World world, int x, int y, int z) {
        return BlockMotion.clear(world, BlockPos.pack(x, y + 1, z))
            && BlockMotion.clear(world, BlockPos.pack(x, y + 2, z));
    }

    private static boolean attended(World world, ArcaneMachine hatchery, Vector3d pad) {
        for (var player : world.getPlayerRefs()) {
            if (!hatchery.owner(player.getUuid())) continue;
            var ref = ChargeStations.live(world, player);
            var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            return body != null && body.getPosition().distanceSquared(pad) <= 16 * 16;
        }
        return false;
    }

    static State hatch(World world, ArcaneMachine machine, int x, int y, int z) {
        var config = world.getWorldConfig();
        if (!config.isSpawningNPC() || config.isAllNPCFrozen()) return State.DISABLED;
        var plugin = NPCPlugin.get();
        String species = machine.species();
        if (plugin == null || !plugin.hasRoleName(species)) return State.DISABLED;
        var pad = new Vector3d(x + .5, y + 1.01, z + .5);
        if (!attended(world, machine, pad)) return State.NO_PLAYER;
        if (NEXT.getOrDefault(world, 0L) > world.getTick()) return State.COOLING;
        if (!clear(world, x, y, z)) return State.OCCUPIED;
        var store = world.getEntityStore().getStore();
        int count = 0;
        for (var ref : Creatures.touching(world, new Vector3d(pad).sub(12, 8, 12), new Vector3d(pad).add(12, 8, 12))) {
            if (ref.isValid() && store.getComponent(ref, NPCComponent.getComponentType()) != null
                    && ++count >= LOCAL_LIMIT) return State.TOO_MANY;
        }
        var result = plugin.spawnNPCWithSpaceValidation(store, species, null, pad, new Rotation3f());
        if (result != SpawnTestResult.TEST_OK) return State.OCCUPIED;
        NEXT.put(world, (long) world.getTick() + Math.max(1, world.getTps()));
        return State.DONE;
    }
}
